package dev.lowcore.android.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.lowcore.android.LowCoreApp
import dev.lowcore.android.core.*
import dev.lowcore.android.game.GameActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class UiState(
    val config: AppConfig = AppConfig(),
    val instances: List<InstanceInfo> = emptyList(),
    val installedMods: List<InstalledMod> = emptyList(),
    val runtimes: List<RuntimeInfo> = emptyList(),
    val hardware: HardwareRecommendation? = null,
    val isPro: Boolean = false,
    val busy: Boolean = false,
    val busyMessage: String = "",
    val busyProgress: Int = 0,
    val consoleLogs: List<String> = listOf("[LowCore Android v${Version.APP_VERSION}] Ready."),
    val modrinthResults: List<ModrinthHit> = emptyList(),
    val modrinthLoading: Boolean = false,
    val selectedProjectDetail: ModrinthProjectDetail? = null,
    val deviceSession: DeviceCodeSession? = null,
    val deviceLoginStatus: String = "",
    val serverPing: ServerPingResult? = null,
    val updateInfo: UpdateInfo? = null,
    val bannerMessage: String = "",
    val showChangelogModal: Boolean = false
)

class LowCoreViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LowCoreApp
    val store: ConfigStore = app.configStore
    val instanceMgr = InstanceManager(app, store)
    val licenseMgr = LicenseManager(app, store)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refreshAll()
        checkUpdatesQuietly()
    }

    fun log(line: String) {
        _state.update { cur ->
            val next = (cur.consoleLogs + line).takeLast(400)
            cur.copy(consoleLogs = next)
        }
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = "") }
    }

    fun dismissChangelog() {
        store.update { it.copy(changelogShownVersion = Version.APP_VERSION) }
        _state.update { it.copy(showChangelogModal = false, config = store.load()) }
    }

    fun openChangelog() {
        _state.update { it.copy(showChangelogModal = true) }
    }

    fun refreshAll() {
        val defaultInst = instanceMgr.ensureDefaultInstance()
        val instances = instanceMgr.listInstances()
        var cfg = store.load()
        val hw = OptimizationEngine.detectHardware(app)

        if (cfg.activeInstanceId.isBlank() || instances.none { it.id == cfg.activeInstanceId }) {
            cfg = store.update { it.copy(activeInstanceId = defaultInst.id) }
        }
        if (cfg.accounts.isEmpty()) {
            val offline = AuthService.createOfflineAccount("Player")
            cfg = store.update { it.copy(accounts = listOf(offline), activeAccountId = offline.id) }
        } else if (cfg.activeAccountId.isBlank()) {
            cfg = store.update { it.copy(activeAccountId = cfg.accounts.first().id) }
        }
        if (cfg.autoRam) {
            cfg = store.update { it.copy(ramMb = hw.recommendedRamMb) }
        }

        val runtimes = AndroidRuntimeEngine.listInstalledRuntimes(store)
        if (cfg.activeRuntimeId.isBlank() && runtimes.any { it.valid }) {
            cfg = store.update { it.copy(activeRuntimeId = runtimes.first { r -> r.valid }.id) }
        }

        val mods = instanceMgr.listInstalledMods(cfg.activeInstanceId)
        val isPro = licenseMgr.isUnlocked(cfg)
        val showCl = cfg.changelogShownVersion != Version.APP_VERSION

        _state.update {
            it.copy(
                config = cfg,
                instances = instances,
                installedMods = mods,
                runtimes = runtimes,
                hardware = hw,
                isPro = isPro,
                showChangelogModal = showCl
            )
        }
    }

    // ---- Accounts ----
    fun addOfflineAccount(username: String) {
        val acc = AuthService.createOfflineAccount(username)
        val cfg = store.update { c ->
            val filtered = c.accounts.filterNot { it.name.equals(acc.name, ignoreCase = true) && it.type == "offline" }
            c.copy(accounts = filtered + acc, activeAccountId = acc.id)
        }
        log("[AUTH] Added offline account: ${acc.name} (${acc.id})")
        _state.update { it.copy(config = cfg, bannerMessage = "Switched to offline account ${acc.name}") }
    }

    fun selectAccount(accountId: String) {
        val cfg = store.update { it.copy(activeAccountId = accountId) }
        _state.update { it.copy(config = cfg) }
    }

    fun removeAccount(accountId: String) {
        val cfg = store.update { c ->
            val left = c.accounts.filterNot { it.id == accountId }
            val nextActive = if (c.activeAccountId == accountId) left.firstOrNull()?.id.orEmpty() else c.activeAccountId
            c.copy(accounts = left, activeAccountId = nextActive)
        }
        _state.update { it.copy(config = cfg) }
    }

    fun startMicrosoftLogin() {
        viewModelScope.launch {
            _state.update { it.copy(deviceLoginStatus = "Requesting Microsoft device code...") }
            runCatching { AuthService.startDeviceCodeFlow() }
                .onSuccess { session ->
                    _state.update {
                        it.copy(
                            deviceSession = session,
                            deviceLoginStatus = "Enter code ${session.userCode} at ${session.verificationUri}"
                        )
                    }
                    runCatching {
                        AuthService.pollForLogin(session) { st ->
                            _state.update { cur -> cur.copy(deviceLoginStatus = st) }
                        }
                    }.onSuccess { msAcc ->
                        val cfg = store.update { c ->
                            val filtered = c.accounts.filterNot { it.id == msAcc.id }
                            c.copy(accounts = filtered + msAcc, activeAccountId = msAcc.id)
                        }
                        log("[AUTH] Signed in Microsoft Java account: ${msAcc.name}")
                        _state.update {
                            it.copy(
                                config = cfg,
                                deviceSession = null,
                                deviceLoginStatus = "",
                                bannerMessage = "Signed in as ${msAcc.name}!"
                            )
                        }
                    }.onFailure { err ->
                        _state.update {
                            it.copy(deviceLoginStatus = "Sign-in failed: ${err.message}")
                        }
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(deviceLoginStatus = "Could not start login: ${err.message}") }
                }
        }
    }

    fun cancelMicrosoftLogin() {
        _state.update { it.copy(deviceSession = null, deviceLoginStatus = "") }
    }

    // ---- Instances & Mods ----
    fun selectInstance(instanceId: String) {
        val cfg = store.update { it.copy(activeInstanceId = instanceId) }
        val mods = instanceMgr.listInstalledMods(instanceId)
        _state.update { it.copy(config = cfg, installedMods = mods) }
    }

    fun createInstance(name: String, mcVersion: String, loader: String) {
        val inst = instanceMgr.createInstance(name, mcVersion, loader)
        val cfg = store.update { it.copy(activeInstanceId = inst.id) }
        log("[INSTANCE] Created '${inst.name}' (MC ${inst.mcVersion} ${inst.loader})")
        _state.update {
            it.copy(
                config = cfg,
                instances = instanceMgr.listInstances(),
                installedMods = instanceMgr.listInstalledMods(inst.id),
                bannerMessage = "Created instance ${inst.name}"
            )
        }
    }

    fun deleteInstance(instanceId: String) {
        instanceMgr.deleteInstance(instanceId)
        refreshAll()
        log("[INSTANCE] Deleted instance $instanceId")
    }

    fun toggleMod(fileName: String) {
        val id = _state.value.config.activeInstanceId
        instanceMgr.toggleMod(id, fileName)
        _state.update { it.copy(installedMods = instanceMgr.listInstalledMods(id)) }
    }

    fun deleteMod(fileName: String) {
        val id = _state.value.config.activeInstanceId
        instanceMgr.deleteMod(id, fileName)
        _state.update { it.copy(installedMods = instanceMgr.listInstalledMods(id)) }
    }

    fun runFullOptimization(instance: InstanceInfo) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyMessage = "Starting Full Optimization...", busyProgress = 0) }
            runCatching {
                FullOptimizer.applyFullOptimization(
                    store = store,
                    instanceDir = instanceMgr.getInstanceDir(instance.id),
                    mcVersion = instance.mcVersion,
                    loader = instance.loader,
                    mobileSafe = _state.value.config.mobileSafeAutoOpt,
                    onProgress = { msg, cur, tot ->
                        val pct = if (tot > 0) (cur * 100 / tot) else 0
                        _state.update { it.copy(busyMessage = msg, busyProgress = pct) }
                    },
                    onLog = { log(it) }
                )
            }.onSuccess { sum ->
                instanceMgr.saveInstanceMeta(instance.copy(autoOptimized = true))
                refreshAll()
                _state.update {
                    it.copy(
                        busy = false,
                        bannerMessage = "Full Optimization: +${sum.newlyAdded.size} mods, ${sum.alreadyPresent.size} kept, ${sum.tunedConfigs.size} configs tuned."
                    )
                }
            }.onFailure { err ->
                log("[OPT] Error: ${err.message}")
                _state.update { it.copy(busy = false, bannerMessage = "Optimization failed: ${err.message}") }
            }
        }
    }

    // ---- Content Browser (Modrinth) ----
    fun searchModrinth(query: String, projectType: String) {
        val activeInst = _state.value.instances.firstOrNull { it.id == _state.value.config.activeInstanceId }
        viewModelScope.launch {
            _state.update { it.copy(modrinthLoading = true) }
            val hits = ModrinthService.searchContent(
                query = query,
                mcVersion = activeInst?.mcVersion,
                loader = activeInst?.loader,
                projectType = projectType
            )
            _state.update { it.copy(modrinthResults = hits, modrinthLoading = false) }
        }
    }

    fun openModrinthDetail(projectId: String) {
        viewModelScope.launch {
            val detail = ModrinthService.getProjectDetail(projectId)
            _state.update { it.copy(selectedProjectDetail = detail) }
        }
    }

    fun closeModrinthDetail() {
        _state.update { it.copy(selectedProjectDetail = null) }
    }

    fun installModrinthContent(hit: ModrinthHit) {
        val inst = _state.value.instances.firstOrNull { it.id == _state.value.config.activeInstanceId } ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyMessage = "Installing ${hit.title}...", busyProgress = 30) }
            val subDir = when (hit.projectType) {
                "resourcepack" -> "resourcepacks"
                "shader" -> "shaderpacks"
                else -> "mods"
            }
            val targetDir = File(instanceMgr.getInstanceDir(inst.id), subDir)
            runCatching {
                ModrinthService.downloadWithDependencies(
                    projectId = hit.projectId,
                    mcVersion = inst.mcVersion,
                    loader = inst.loader,
                    targetDir = targetDir,
                    onProgress = { msg ->
                        log("[MODRINTH] $msg")
                        _state.update { it.copy(busyMessage = msg) }
                    }
                )
            }.onSuccess { files ->
                refreshAll()
                _state.update {
                    it.copy(
                        busy = false,
                        bannerMessage = "Installed ${hit.title} (${files.size} file(s)) into $subDir/"
                    )
                }
            }.onFailure { err ->
                log("[MODRINTH] Failed ${hit.title}: ${err.message}")
                _state.update { it.copy(busy = false, bannerMessage = "Install failed: ${err.message}") }
            }
        }
    }

    // ---- Premium / Pro Features ----
    fun redeemPremiumCode(code: String) {
        viewModelScope.launch {
            val (ok, msg) = licenseMgr.redeem(code)
            refreshAll()
            log("[PRO] $msg")
            _state.update { it.copy(bannerMessage = msg) }
        }
    }

    fun applyProHardwareAutoTune() {
        val hw = OptimizationEngine.detectHardware(app)
        val cfg = store.update {
            it.copy(
                ramMb = hw.recommendedRamMb,
                autoRam = false,
                multicoreEnabled = hw.multicoreEnabled,
                cpuCores = hw.recommendedCores
            )
        }
        log("[PRO] Hardware Auto-Tuner applied: ${hw.recommendedRamMb} MB RAM, ${hw.recommendedCores} cores.")
        _state.update {
            it.copy(
                config = cfg,
                hardware = hw,
                bannerMessage = "Auto-Tuned: ${hw.recommendedRamMb} MB RAM & ${if (hw.multicoreEnabled) "Multicore (${hw.recommendedCores} cores)" else "Single-Core"}"
            )
        }
    }

    fun saveAndPingQuickPlay(address: String, enabled: Boolean) {
        val cfg = store.update { it.copy(quickPlayServer = address.trim(), quickPlayEnabled = enabled) }
        _state.update { it.copy(config = cfg) }
        if (address.isNotBlank()) {
            viewModelScope.launch {
                val res = ServerPinger.ping(address.trim())
                _state.update { it.copy(serverPing = res) }
            }
        }
    }

    fun installProKit(kitId: String) {
        if (!_state.value.isPro || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyMessage = "Installing Pro Kit...", busyProgress = 0) }
            runCatching {
                instanceMgr.installProKit(
                    kitId = kitId,
                    onProgress = { msg, cur, tot ->
                        _state.update { it.copy(busyMessage = msg, busyProgress = if (tot > 0) cur * 100 / tot else 0) }
                    },
                    onLog = { log(it) }
                )
            }.onSuccess { (inst, count) ->
                store.update { it.copy(activeInstanceId = inst.id) }
                refreshAll()
                _state.update {
                    it.copy(
                        busy = false,
                        bannerMessage = "Installed '${inst.name}' with $count mods!"
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busy = false, bannerMessage = "Pro Kit error: ${err.message}") }
            }
        }
    }

    // ---- Settings & Java Runtime ----
    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val next = store.update(transform)
        _state.update { it.copy(config = next) }
    }

    fun importJavaRuntime(uri: Uri) {
        if (_state.value.busy) return
        viewModelScope.launch {
            val fileName = resolveDisplayName(uri)
            _state.update { it.copy(busy = true, busyMessage = "Importing $fileName...", busyProgress = 40) }
            runCatching {
                AndroidRuntimeEngine.importRuntimeArchive(app, store, uri, fileName) { msg ->
                    _state.update { it.copy(busyMessage = msg) }
                }
            }.onSuccess { rt ->
                store.update { it.copy(activeRuntimeId = rt.id) }
                refreshAll()
                log("[RUNTIME] Imported Android OpenJDK ${rt.majorVersion}: ${rt.libJvmPath}")
                _state.update {
                    it.copy(
                        busy = false,
                        bannerMessage = "Imported ${rt.name} successfully!"
                    )
                }
            }.onFailure { err ->
                log("[RUNTIME] Import failed: ${err.message}")
                _state.update { it.copy(busy = false, bannerMessage = "Runtime import failed: ${err.message}") }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        app.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: "jre21-arm64.tar.xz"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "jre21-arm64.tar.xz"
    }

    // ---- Updater ----
    fun checkUpdatesQuietly(manual: Boolean = false) {
        viewModelScope.launch {
            runCatching { Updater.checkForUpdate(Version.APP_VERSION) }
                .onSuccess { info ->
                    _state.update {
                        it.copy(
                            updateInfo = info,
                            bannerMessage = if (manual) {
                                if (info.available) "Update v${info.latest} available!" else "You are on the latest version (v${Version.APP_VERSION})."
                            } else it.bannerMessage
                        )
                    }
                }
                .onFailure { err ->
                    if (manual) _state.update { it.copy(bannerMessage = "Update check failed: ${err.message}") }
                }
        }
    }

    fun installApkUpdate() {
        val info = _state.value.updateInfo ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyMessage = "Downloading LowCore v${info.latest} APK...", busyProgress = 0) }
            runCatching {
                Updater.downloadAndInstallApk(app, info) { pct ->
                    _state.update { it.copy(busyProgress = pct, busyMessage = "Downloading APK... $pct%") }
                }
            }.onSuccess {
                _state.update { it.copy(busy = false, bannerMessage = "APK downloaded! Confirm install in Android prompt.") }
            }.onFailure { err ->
                _state.update { it.copy(busy = false, bannerMessage = "Update failed: ${err.message}") }
            }
        }
    }

    // ---- Launch Minecraft Java on Android ----
    fun launchActiveInstance() {
        if (_state.value.busy) return
        val cfg = _state.value.config
        val inst = _state.value.instances.firstOrNull { it.id == cfg.activeInstanceId } ?: return
        val account = cfg.accounts.firstOrNull { it.id == cfg.activeAccountId } ?: return
        val isPro = _state.value.isPro

        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyMessage = "Preparing ${inst.name}...", busyProgress = 5) }
            try {
                // 1. Refresh Microsoft token if needed
                var activeAccount = account
                if (account.type == "ms" && account.refreshToken.isNotBlank()) {
                    _state.update { it.copy(busyMessage = "Refreshing Microsoft session...") }
                    runCatching { AuthService.refreshMicrosoftToken(account.refreshToken) }
                        .onSuccess { refreshed ->
                            activeAccount = refreshed
                            store.update { c ->
                                c.copy(accounts = c.accounts.map { if (it.id == refreshed.id) refreshed else it })
                            }
                        }
                }

                // 2. Inject bundled LowCore mod & auto-optimize if first launch
                val instDir = instanceMgr.getInstanceDir(inst.id)
                instanceMgr.injectBundledLowCoreMod(inst) { log(it) }
                if (!inst.autoOptimized && inst.loader.equals("Fabric", ignoreCase = true)) {
                    log("[LAUNCH] Running automatic first-launch Full Optimization for ${inst.name}...")
                    runCatching {
                        FullOptimizer.applyFullOptimization(
                            store = store,
                            instanceDir = instDir,
                            mcVersion = inst.mcVersion,
                            loader = inst.loader,
                            mobileSafe = cfg.mobileSafeAutoOpt,
                            onProgress = { msg, cur, tot ->
                                _state.update { it.copy(busyMessage = msg, busyProgress = if (tot > 0) cur * 30 / tot else 10) }
                            },
                            onLog = { log(it) }
                        )
                        instanceMgr.saveInstanceMeta(inst.copy(autoOptimized = true))
                    }
                }

                // 3. Download/verify Minecraft + Fabric + Libraries + Assets
                val plan = MinecraftDownloader.prepareAndDownload(
                    sharedMcDir = store.sharedMcDir,
                    mcVersion = inst.mcVersion,
                    loader = inst.loader,
                    onProgress = { msg, cur, tot ->
                        val pct = 30 + (if (tot > 0) cur * 65 / tot else 0)
                        _state.update { it.copy(busyMessage = msg, busyProgress = pct.coerceIn(0, 98)) }
                    },
                    onLog = { log(it) }
                )

                // 4. Verify Android JRE 21 runtime
                val runtimes = AndroidRuntimeEngine.listInstalledRuntimes(store)
                val runtime = runtimes.firstOrNull { it.id == cfg.activeRuntimeId && it.valid }
                    ?: runtimes.firstOrNull { it.valid }

                if (runtime == null) {
                    log("[RUNTIME] Minecraft ${plan.versionId} files are ready! Import an Android ARM64 JRE 21 (.tar.xz) in Settings -> Java Runtime to boot the JVM.")
                    _state.update {
                        it.copy(
                            busy = false,
                            bannerMessage = "Game files ready! Import Android JRE 21 (.tar.xz) in Settings -> Java Runtime to start playing."
                        )
                    }
                    return@launch
                }

                // 5. Build LauncherGuard HMAC handshake + JVM & Game Args
                val handshake = AndroidRuntimeEngine.buildLaunchHandshake(isPro, activeAccount.name)
                val jvmArgs = OptimizationEngine.buildJvmArgs(
                    context = app,
                    ramMb = cfg.ramMb,
                    multicoreEnabled = cfg.multicoreEnabled,
                    cpuCores = cfg.cpuCores,
                    gcMode = cfg.gcMode,
                    javaMajor = runtime.majorVersion
                ).toMutableList()
                jvmArgs.addAll(handshake.jvmProps)
                jvmArgs.addAll(plan.extraJvmArgs)
                jvmArgs.add("-Djava.class.path=${plan.classpath.joinToString(":") { it.absolutePath }}")

                val dm = app.resources.displayMetrics
                val scale = cfg.resolutionScale.coerceIn(50, 100) / 100f
                val gameW = maxOf(640, (maxOf(dm.widthPixels, dm.heightPixels) * scale).toInt())
                val gameH = maxOf(360, (minOf(dm.widthPixels, dm.heightPixels) * scale).toInt())

                val gameArgs = AndroidRuntimeEngine.buildGameArgs(
                    plan = plan,
                    account = activeAccount,
                    instanceDir = instDir,
                    width = gameW,
                    height = gameH,
                    isPremium = isPro,
                    quickPlayServer = if (cfg.quickPlayEnabled) cfg.quickPlayServer else ""
                )

                instanceMgr.saveInstanceMeta(inst.copy(lastPlayedAt = System.currentTimeMillis()))
                log("[CLIENT] Launching ${plan.versionId} (${if (isPro) "PRO" else "FREE"}) via ${runtime.name}...")

                val launchIntent = Intent(app, GameActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(GameActivity.EXTRA_LIB_JVM, runtime.libJvmPath)
                    putExtra(GameActivity.EXTRA_RUNTIME_DIR, runtime.rootDir)
                    putExtra(GameActivity.EXTRA_MAIN_CLASS, plan.mainClass)
                    putExtra(GameActivity.EXTRA_INSTANCE_DIR, instDir.absolutePath)
                    putExtra(GameActivity.EXTRA_JVM_ARGS, jvmArgs.toTypedArray())
                    putExtra(GameActivity.EXTRA_GAME_ARGS, gameArgs.toTypedArray())
                    putExtra(GameActivity.EXTRA_ENV_KEYS, handshake.env.keys.toTypedArray())
                    putExtra(GameActivity.EXTRA_ENV_VALS, handshake.env.values.toTypedArray())
                    putExtra(GameActivity.EXTRA_RENDERER, cfg.renderer)
                    putExtra(GameActivity.EXTRA_TOUCH_OPACITY, cfg.touchOpacity)
                    putExtra(GameActivity.EXTRA_SHOW_TOUCH, cfg.showTouchControls)
                }

                withContext(Dispatchers.Main) {
                    _state.update { it.copy(busy = false, busyProgress = 100) }
                    app.startActivity(launchIntent)
                }
            } catch (e: Exception) {
                log("[LAUNCH ERROR] ${e.message}")
                _state.update { it.copy(busy = false, bannerMessage = "Launch failed: ${e.message}") }
            }
        }
    }
}
