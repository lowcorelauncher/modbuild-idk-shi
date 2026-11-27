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
    val mcVersions: List<McVersionEntry> = emptyList(),
    val mcVersionsLoading: Boolean = false,
    val runtimes: List<RuntimeInfo> = emptyList(),
    val hardware: HardwareRecommendation? = null,
    val isPro: Boolean = false,
    val busy: Boolean = false,
    val busyTitle: String = "",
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
    val showChangelogModal: Boolean = false,
    val showLegacyRiskyCleanupModal: Boolean = false,
    val detectedRiskyMods: List<DetectedRiskyMod> = emptyList()
)

class LowCoreViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LowCoreApp
    val store: ConfigStore = app.configStore
    val instanceMgr = InstanceManager(app, store)
    val licenseMgr = LicenseManager(app, store)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            app.taskState.collect { task ->
                _state.update {
                    it.copy(
                        busy = task.active,
                        busyTitle = task.title,
                        busyMessage = task.message,
                        busyProgress = task.progress
                    )
                }
            }
        }
        viewModelScope.launch {
            app.logs.collect { lines ->
                _state.update { it.copy(consoleLogs = lines) }
            }
        }
        refreshAll()
        loadAllMinecraftVersions()
        checkUpdatesQuietly()
    }

    fun log(line: String) {
        app.appendLog(line)
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = "") }
    }

    fun cancelActiveTask() {
        app.cancelBackgroundTask()
        _state.update { it.copy(bannerMessage = "Background task cancelled.") }
    }

    fun dismissChangelog() {
        val currentCfg = store.load()
        val needsCleanup = currentCfg.riskyModCleanupShownVersion != Version.APP_VERSION
        val updatedCfg = store.update { it.copy(changelogShownVersion = Version.APP_VERSION) }
        _state.update { it.copy(showChangelogModal = false, config = updatedCfg) }
        if (needsCleanup) {
            triggerLegacyRiskyModsScan()
        }
    }

    fun triggerLegacyRiskyModsScan() {
        viewModelScope.launch {
            val hits = withContext(Dispatchers.IO) {
                runCatching {
                    FullOptimizer.scanInstancesForRiskyMods(instanceMgr, instanceMgr.listInstances())
                }.getOrDefault(emptyList())
            }
            val cfg = store.update { it.copy(riskyModCleanupShownVersion = Version.APP_VERSION) }
            _state.update {
                it.copy(
                    config = cfg,
                    detectedRiskyMods = hits,
                    showLegacyRiskyCleanupModal = true
                )
            }
        }
    }

    fun dismissLegacyRiskyCleanup() {
        val cfg = store.update { it.copy(riskyModCleanupShownVersion = Version.APP_VERSION) }
        _state.update {
            it.copy(
                config = cfg,
                showLegacyRiskyCleanupModal = false
            )
        }
    }

    fun removeAllDetectedRiskyMods() {
        val hits = _state.value.detectedRiskyMods
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                FullOptimizer.removeDetectedRiskyMods(instanceMgr, hits)
            }
            val cfg = store.update { it.copy(riskyModCleanupShownVersion = Version.APP_VERSION) }
            log("[OPT] Removed $removed previously auto-installed server-risky mod(s).")
            _state.update {
                it.copy(
                    config = cfg,
                    showLegacyRiskyCleanupModal = false,
                    detectedRiskyMods = emptyList(),
                    installedMods = instanceMgr.listInstalledMods(cfg.activeInstanceId),
                    bannerMessage = "Removed $removed server-risky mod(s). You are now in Safe Multiplayer Mode!"
                )
            }
        }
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
        // Never auto-create a fake account: require user to sign in (Microsoft or Offline) before playing.
        if (cfg.activeAccountId.isNotBlank() && cfg.accounts.none { it.id == cfg.activeAccountId }) {
            cfg = store.update { it.copy(activeAccountId = cfg.accounts.firstOrNull()?.id.orEmpty()) }
        } else if (cfg.activeAccountId.isBlank() && cfg.accounts.isNotEmpty()) {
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
        val needsCleanup = !showCl && cfg.riskyModCleanupShownVersion != Version.APP_VERSION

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
        if (needsCleanup) {
            triggerLegacyRiskyModsScan()
        }
    }

    fun loadAllMinecraftVersions() {
        if (_state.value.mcVersionsLoading) return
        viewModelScope.launch {
            _state.update { it.copy(mcVersionsLoading = true) }
            val versions = runCatching {
                MinecraftDownloader.fetchAllVersions(store.sharedMcDir)
            }.getOrElse {
                Version.BUNDLED_MC_VERSIONS.map {
                    McVersionEntry(id = it, type = "release", hasBundledLowCore = true)
                }
            }
            _state.update { it.copy(mcVersions = versions, mcVersionsLoading = false) }
        }
    }

    // ---- Accounts ----
    fun addOfflineAccount(username: String) {
        val clean = username.trim()
        if (clean.isEmpty()) return
        val acc = AuthService.createOfflineAccount(clean)
        val cfg = store.update { c ->
            val filtered = c.accounts.filterNot { it.name.equals(acc.name, ignoreCase = true) && it.type == "offline" }
            c.copy(accounts = filtered + acc, activeAccountId = acc.id)
        }
        log("[AUTH] Added offline account: ${acc.name} (${acc.id})")
        _state.update { it.copy(config = cfg, bannerMessage = "Signed in offline as ${acc.name}") }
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

    fun runFullOptimization(instance: InstanceInfo, includeRiskyMods: Boolean = false) {
        val modeLabel = if (includeRiskyMods) "All Mods" else "Safe Multiplayer"
        app.runBackgroundTask(
            title = "Optimizing ${instance.name} ($modeLabel)",
            initialMessage = "Starting Full FPS Optimization...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            val sum = FullOptimizer.applyFullOptimization(
                store = store,
                instanceDir = instanceMgr.getInstanceDir(instance.id),
                mcVersion = instance.mcVersion,
                loader = instance.loader,
                mobileSafe = _state.value.config.mobileSafeAutoOpt,
                includeRiskyMods = includeRiskyMods,
                onProgress = { msg, cur, tot ->
                    val pct = if (tot > 0) (cur * 100 / tot) else 0
                    updateProgress(msg, pct)
                },
                onLog = { log(it) }
            )
            instanceMgr.saveInstanceMeta(instance.copy(autoOptimized = true))
            "Full Optimization ($modeLabel): +${sum.newlyAdded.size} mods, ${sum.alreadyPresent.size} kept, ${sum.tunedConfigs.size} configs tuned."
        }
    }

    fun preDownloadInstanceInBackground(instance: InstanceInfo) {
        app.runBackgroundTask(
            title = "Downloading MC ${instance.mcVersion}",
            initialMessage = "Preparing ${instance.name} in background...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            val plan = MinecraftDownloader.prepareAndDownload(
                sharedMcDir = store.sharedMcDir,
                mcVersion = instance.mcVersion,
                loader = instance.loader,
                onProgress = { msg, cur, tot ->
                    val pct = if (tot > 0) (cur * 100 / tot) else 0
                    updateProgress(msg, pct)
                },
                onLog = { log(it) }
            )
            "Minecraft ${plan.versionId} downloaded and ready to play!"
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
        val subDir = when (hit.projectType) {
            "resourcepack" -> "resourcepacks"
            "shader" -> "shaderpacks"
            else -> "mods"
        }
        val targetDir = File(instanceMgr.getInstanceDir(inst.id), subDir)
        app.runBackgroundTask(
            title = "Installing ${hit.title}",
            initialMessage = "Downloading ${hit.title}...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            updateProgress("Downloading ${hit.title}...", 35)
            val files = ModrinthService.downloadWithDependencies(
                projectId = hit.projectId,
                mcVersion = inst.mcVersion,
                loader = inst.loader,
                targetDir = targetDir,
                onProgress = { msg ->
                    log("[MODRINTH] $msg")
                    updateProgress(msg, 75)
                }
            )
            "Installed ${hit.title} (${files.size} file(s)) into $subDir/"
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
        if (!_state.value.isPro) return
        app.runBackgroundTask(
            title = "Installing Pro Kit",
            initialMessage = "Creating Pro Modpack Kit...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            val (inst, count) = instanceMgr.installProKit(
                kitId = kitId,
                onProgress = { msg, cur, tot ->
                    updateProgress(msg, if (tot > 0) cur * 100 / tot else 0)
                },
                onLog = { log(it) }
            )
            store.update { it.copy(activeInstanceId = inst.id) }
            "Installed '${inst.name}' with $count mods!"
        }
    }

    // ---- Settings & Java Runtime ----
    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val next = store.update(transform)
        _state.update { it.copy(config = next) }
    }

    fun importJavaRuntime(uri: Uri) {
        val fileName = resolveDisplayName(uri)
        app.runBackgroundTask(
            title = "Importing Java Runtime",
            initialMessage = "Extracting $fileName...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            updateProgress("Extracting $fileName...", 40)
            val rt = AndroidRuntimeEngine.importRuntimeArchive(app, store, uri, fileName) { msg ->
                updateProgress(msg, 75)
            }
            store.update { it.copy(activeRuntimeId = rt.id) }
            log("[RUNTIME] Imported Android OpenJDK ${rt.majorVersion}: ${rt.libJvmPath}")
            "Imported ${rt.name} successfully!"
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
        app.runBackgroundTask(
            title = "LowCore Update v${info.latest}",
            initialMessage = "Downloading LowCore v${info.latest} APK...",
            onCompleteBanner = { msg ->
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            Updater.downloadAndInstallApk(app, info) { pct ->
                updateProgress("Downloading APK... $pct%", pct)
            }
            "APK downloaded! Confirm install in Android prompt."
        }
    }

    // ---- Launch Minecraft Java on Android (Background-Safe Download + Launch) ----
    fun launchActiveInstance() {
        if (_state.value.busy) return
        val cfg = _state.value.config
        val inst = _state.value.instances.firstOrNull { it.id == cfg.activeInstanceId } ?: return
        val signedInAccount: Account = cfg.accounts.firstOrNull { it.id == cfg.activeAccountId }
            ?.takeIf { it.name.isNotBlank() }
            ?: run {
                _state.update {
                    it.copy(bannerMessage = "Please sign in with a Microsoft or Offline account before playing.")
                }
                return
            }
        val isPro = _state.value.isPro

        app.runBackgroundTask(
            title = "LowCore — MC ${inst.mcVersion}",
            initialMessage = "Preparing ${inst.name}...",
            onCompleteBanner = { msg ->
                refreshAll()
                _state.update { it.copy(bannerMessage = msg) }
            }
        ) { updateProgress ->
            // 1. Refresh Microsoft token if needed
            var activeAccount: Account = signedInAccount
            if (signedInAccount.type == "ms" && signedInAccount.refreshToken.isNotBlank()) {
                updateProgress("Refreshing Microsoft session...", 5)
                runCatching { AuthService.refreshMicrosoftToken(signedInAccount.refreshToken) }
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
                        includeRiskyMods = false,
                        onProgress = { msg, cur, tot ->
                            updateProgress(msg, if (tot > 0) cur * 30 / tot else 10)
                        },
                        onLog = { log(it) }
                    )
                    instanceMgr.saveInstanceMeta(inst.copy(autoOptimized = true))
                }
            }

            // 3. Download/verify Minecraft + Fabric + Libraries + Assets (safe in background!)
            val plan = MinecraftDownloader.prepareAndDownload(
                sharedMcDir = store.sharedMcDir,
                mcVersion = inst.mcVersion,
                loader = inst.loader,
                onProgress = { msg, cur, tot ->
                    val pct = 30 + (if (tot > 0) cur * 65 / tot else 0)
                    updateProgress(msg, pct.coerceIn(0, 98))
                },
                onLog = { log(it) }
            )

            // 4. Verify Android JRE 21 runtime
            val runtimes = AndroidRuntimeEngine.listInstalledRuntimes(store)
            val runtime = runtimes.firstOrNull { it.id == cfg.activeRuntimeId && it.valid }
                ?: runtimes.firstOrNull { it.valid }

            if (runtime == null) {
                log("[RUNTIME] Minecraft ${plan.versionId} files are ready! Import an Android ARM64 JRE 21 (.tar.xz) in Settings -> Java Runtime to boot the JVM.")
                return@runBackgroundTask "Game files ready! Import Android JRE 21 (.tar.xz) in Settings -> Java Runtime to start playing."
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
                app.startActivity(launchIntent)
            }
            null
        }
    }
}
