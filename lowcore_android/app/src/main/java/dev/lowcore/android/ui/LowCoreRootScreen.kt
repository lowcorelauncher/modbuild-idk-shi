package dev.lowcore.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.lowcore.android.core.*

private enum class NavTab(val label: String, val icon: ImageVector) {
    PLAY("Play", Icons.Default.PlayArrow),
    INSTANCES("Instances", Icons.Default.Layers),
    CONTENT("Content", Icons.Default.Explore),
    PREMIUM("Premium", Icons.Default.Star),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun LowCoreRootScreen(
    vm: LowCoreViewModel,
    onPickRuntimeArchive: () -> Unit
) {
    val state by vm.state.collectAsState()
    val ctx = LocalContext.current
    var activeTab by remember { mutableStateOf(NavTab.PLAY) }
    var showCreateInst by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showConsoleDialog by remember { mutableStateOf(false) }

    val palette = remember(state.config.themeName, state.isPro) {
        ThemeManager.resolve(state.config.themeName, state.isPro)
    }

    val colorScheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accent,
            background = palette.bg,
            surface = palette.cardBg,
            onPrimary = Color.White,
            onBackground = palette.text,
            onSurface = palette.text
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            background = palette.bg,
            surface = palette.cardBg,
            onPrimary = Color.White,
            onBackground = palette.text,
            onSurface = palette.text
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            containerColor = palette.bg,
            topBar = {
                TopHeaderBar(
                    palette = palette,
                    state = state,
                    onOpenAccounts = { showAccountSheet = true },
                    onOpenConsole = { showConsoleDialog = true }
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = palette.cardBg,
                    tonalElevation = 0.dp
                ) {
                    NavTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.accent,
                                selectedTextColor = palette.accent,
                                unselectedIconColor = palette.textSub,
                                unselectedTextColor = palette.textSub,
                                indicatorColor = palette.pillBg
                            )
                        )
                    }
                }
            }
        ) { innerPad ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPad)
                    .background(palette.bg)
            ) {
                // Global update banner
                val upd = state.updateInfo
                if (upd != null && upd.available) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "LowCore v${upd.latest} APK available!",
                            color = palette.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.installApkUpdate() }) {
                            Text("Update Now", color = palette.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Busy progress bar
                if (state.busy) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.cardBg)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                state.busyMessage,
                                color = palette.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text("${state.busyProgress}%", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (state.busyProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                            color = palette.accent,
                            trackColor = palette.pillBg
                        )
                    }
                }

                // Feedback banner
                if (state.bannerMessage.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .background(palette.pillBg, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            state.bannerMessage,
                            color = palette.text,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.clearBanner() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = palette.textSub, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (activeTab) {
                        NavTab.PLAY -> PlayTab(
                            palette = palette,
                            state = state,
                            vm = vm,
                            onCreateInstance = { showCreateInst = true },
                            onOpenSettings = { activeTab = NavTab.SETTINGS }
                        )
                        NavTab.INSTANCES -> InstancesTab(
                            palette = palette,
                            state = state,
                            vm = vm,
                            onCreateInstance = { showCreateInst = true }
                        )
                        NavTab.CONTENT -> ContentBrowserTab(
                            palette = palette,
                            state = state,
                            vm = vm
                        )
                        NavTab.PREMIUM -> PremiumTab(
                            palette = palette,
                            state = state,
                            vm = vm,
                            onOpenUrl = { openUrl(ctx, it) }
                        )
                        NavTab.SETTINGS -> SettingsTab(
                            palette = palette,
                            state = state,
                            vm = vm,
                            onPickRuntimeArchive = onPickRuntimeArchive,
                            onOpenUrl = { openUrl(ctx, it) }
                        )
                    }
                }
            }
        }

        if (showCreateInst) {
            CreateInstanceDialog(
                palette = palette,
                onDismiss = { showCreateInst = false },
                onCreate = { name, ver, loader ->
                    vm.createInstance(name, ver, loader)
                    showCreateInst = false
                }
            )
        }

        if (showAccountSheet) {
            AccountManagerDialog(
                palette = palette,
                state = state,
                vm = vm,
                onDismiss = { showAccountSheet = false },
                onOpenUrl = { openUrl(ctx, it) }
            )
        }

        if (showConsoleDialog) {
            ConsoleLogDialog(
                palette = palette,
                logs = state.consoleLogs,
                onCopy = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("LowCore Log", state.consoleLogs.joinToString("\n")))
                },
                onDismiss = { showConsoleDialog = false }
            )
        }

        state.selectedProjectDetail?.let { detail ->
            AlertDialog(
                onDismissRequest = { vm.closeModrinthDetail() },
                containerColor = palette.cardBg,
                title = { Text(detail.title, color = palette.text, fontWeight = FontWeight.Bold) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(detail.description, color = palette.textSub, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(detail.body.take(1500), color = palette.text, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { openUrl(ctx, detail.webUrl) }) {
                        Text("Open on Modrinth", color = palette.accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { vm.closeModrinthDetail() }) {
                        Text("Close", color = palette.textSub)
                    }
                }
            )
        }

        if (state.showChangelogModal) {
            AlertDialog(
                onDismissRequest = { vm.dismissChangelog() },
                containerColor = palette.cardBg,
                title = {
                    Text(
                        "LowCore Android v${Version.APP_VERSION}",
                        color = palette.text,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Full LowCore Client experience on Android:",
                            color = palette.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("• All 8 Fabric MC targets (1.21.1 – 26.3) with bundled lowcore.jar.", color = palette.textSub, fontSize = 12.sp)
                        Text("• Microsoft Java OAuth + Offline accounts, Modrinth Browser, and Mobile-Safe Full Optimization.", color = palette.textSub, fontSize = 12.sp)
                        Text("• Fullscreen touch controls with dedicated RShift (Mod Menu) & RCtrl (HUD Editor) buttons.", color = palette.textSub, fontSize = 12.sp)
                        Text("• All 16 Free & Pro themes, Hardware Auto-Tuner, Pro Modpack Kits, and Direct Server Quick-Launch.", color = palette.textSub, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { vm.dismissChangelog() },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        Text("Got it — Start Using LowCore", color = Color.White)
                    }
                }
            )
        }
    }
}

@Composable
private fun TopHeaderBar(
    palette: LowCoreThemePalette,
    state: UiState,
    onOpenAccounts: () -> Unit,
    onOpenConsole: () -> Unit
) {
    val activeAcc = state.config.accounts.firstOrNull { it.id == state.config.activeAccountId }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.cardBg)
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(palette.accent, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("LC", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LowCore Client", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (state.isPro) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "PRO",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(palette.accent, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text("v${Version.APP_VERSION} • Android", color = palette.textSub, fontSize = 11.sp)
        }
        IconButton(onClick = onOpenConsole) {
            Icon(Icons.Default.Terminal, contentDescription = "Console", tint = palette.textSub)
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(palette.pillBg)
                .border(1.dp, palette.border, RoundedCornerShape(20.dp))
                .clickable(onClick = onOpenAccounts)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = "https://mc-heads.net/avatar/${activeAcc?.name ?: "Steve"}/32",
                contentDescription = "Avatar",
                modifier = Modifier.size(20.dp).clip(CircleShape)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                activeAcc?.name ?: "Account",
                color = palette.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PlayTab(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel,
    onCreateInstance: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val activeInst = state.instances.firstOrNull { it.id == state.config.activeInstanceId }
    val activeRuntime = state.runtimes.firstOrNull { it.valid }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Launch Card
        CardSurface(palette) {
            Text("ACTIVE INSTANCE", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (activeInst != null) {
                Text(activeInst.name, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Minecraft ${activeInst.mcVersion} • ${activeInst.loader} • ${state.installedMods.size} mod(s)",
                    color = palette.textSub,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))

                // Quick instance switcher chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.instances.forEach { inst ->
                        val sel = inst.id == activeInst.id
                        FilterChip(
                            selected = sel,
                            onClick = { vm.selectInstance(inst.id) },
                            label = { Text("${inst.name} (${inst.mcVersion})", fontSize = 12.sp) }
                        )
                    }
                    AssistChip(
                        onClick = onCreateInstance,
                        label = { Text("+ New", fontSize = 12.sp) }
                    )
                }

                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { vm.launchActiveInstance() },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("PLAY MINECRAFT", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                }

                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { vm.runFullOptimization(activeInst) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, tint = palette.accent)
                    Spacer(Modifier.width(6.dp))
                    Text("Run Full FPS Optimization (${activeInst.mcVersion})", color = palette.text)
                }
            }
        }

        // Android Runtime Status Card
        CardSurface(palette) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (activeRuntime != null) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (activeRuntime != null) Color(0xFF22C55E) else Color(0xFFF59E0B)
                )
                Spacer(Modifier.width(8.dp))
                Text("ANDROID JAVA RUNTIME & RENDERER", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (activeRuntime != null) {
                    "Active JVM: ${activeRuntime.name}\nRenderer: ${state.config.renderer.uppercase()} • Scale: ${state.config.resolutionScale}% • RAM: ${state.config.ramMb} MB"
                } else {
                    "No Android OpenJDK 21 runtime imported yet. Tap below to import a jre21-arm64.tar.xz archive in Settings -> Java Runtime Manager."
                },
                color = palette.textSub,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onOpenSettings) {
                Text("Configure Runtime & Renderer ->", color = palette.accent, fontWeight = FontWeight.SemiBold)
            }
        }

        // Hardware Snapshot
        state.hardware?.let { hw ->
            CardSurface(palette) {
                Text("DEVICE HARDWARE PROFILE", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "RAM: ${hw.totalRamMb} MB total (${hw.availRamMb} MB free) • CPU: ${hw.cpuCores} cores\n" +
                        "Allocated: ${state.config.ramMb} MB • Multicore: ${if (state.config.multicoreEnabled) "ON" else "OFF"} • GC: ${state.config.gcMode.uppercase()}",
                    color = palette.textSub,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun InstancesTab(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel,
    onCreateInstance: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Instances & Mods", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Button(
                onClick = onCreateInstance,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Instance", color = Color.White, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(state.instances, key = { it.id }) { inst ->
                val isSelected = inst.id == state.config.activeInstanceId
                CardSurface(palette, highlighted = isSelected) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { vm.selectInstance(inst.id) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(inst.name, color = palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "MC ${inst.mcVersion} • ${inst.loader}" + if (inst.autoOptimized) " • Optimized" else "",
                                color = palette.textSub,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = { vm.runFullOptimization(inst) }) {
                            Icon(Icons.Default.Bolt, contentDescription = "Optimize", tint = palette.accent)
                        }
                        if (state.instances.size > 1) {
                            IconButton(onClick = { vm.deleteInstance(inst.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = palette.textSub)
                            }
                        }
                    }

                    if (isSelected) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = palette.border)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Installed Mods (${state.installedMods.size})",
                            color = palette.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        if (state.installedMods.isEmpty()) {
                            Text("No mods installed yet. Use Content Browser or Full Optimization.", color = palette.textSub, fontSize = 12.sp)
                        } else {
                            state.installedMods.forEach { mod ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            mod.displayName,
                                            color = if (mod.enabled) palette.text else palette.textSub,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            "${mod.version.ifBlank { mod.modId }} • ${mod.sizeBytes / 1024} KB",
                                            color = palette.textSub,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = mod.enabled,
                                        onCheckedChange = { vm.toggleMod(mod.fileName) }
                                    )
                                    if (!mod.isLowCoreBundled) {
                                        IconButton(onClick = { vm.deleteMod(mod.fileName) }) {
                                            Icon(Icons.Default.Close, contentDescription = "Remove", tint = palette.textSub, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContentBrowserTab(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel
) {
    var query by remember { mutableStateOf("") }
    var projectType by remember { mutableStateOf("mod") }

    LaunchedEffect(projectType, state.config.activeInstanceId) {
        vm.searchModrinth(query, projectType)
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Text("Modrinth Content Browser", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search mods, shaders, packs...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { vm.searchModrinth(query, projectType) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = "Search", tint = Color.White)
            }
        }
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("mod" to "Mods", "resourcepack" to "Packs", "shader" to "Shaders").forEach { (type, lbl) ->
                FilterChip(
                    selected = projectType == type,
                    onClick = { projectType = type },
                    label = { Text(lbl, fontSize = 12.sp) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        if (state.modrinthLoading) {
            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.modrinthResults, key = { it.projectId }) { hit ->
                    CardSurface(palette) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(
                                model = hit.iconUrl,
                                contentDescription = hit.title,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.pillBg)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(hit.title, color = palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("by ${hit.author} • ${hit.downloads / 1000}K DLs", color = palette.textSub, fontSize = 11.sp)
                                Text(
                                    hit.description,
                                    color = palette.textSub,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.installModrinthContent(hit) },
                                enabled = !state.busy,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("Install", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { vm.openModrinthDetail(hit.projectId) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Read more", color = palette.text, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PremiumTab(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel,
    onOpenUrl: (String) -> Unit
) {
    var codeInput by remember { mutableStateOf("") }
    var serverInput by remember(state.config.quickPlayServer) { mutableStateOf(state.config.quickPlayServer) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Redeem / Pro Status
        CardSurface(palette, highlighted = state.isPro) {
            Text(
                if (state.isPro) "LOWCORE PREMIUM — ACTIVE" else "UNLOCK LOWCORE PREMIUM",
                color = palette.accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Unlocks Pro Themes (Crimson Pro, Royal Gold, Cyber Emerald, Amethyst Glow, Chroma RGB), Hardware Auto-Tuner, Direct Server Quick-Launch, 1-Click Pro Modpack Kits, and in-game Pro perks (Custom URL Capes, Totem Counter, Crystal HUD, Pro Star NameTag).",
                color = palette.textSub,
                fontSize = 12.sp
            )
            if (!state.isPro) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    label = { Text("Access Code (LCX-XXXXX-XXXXX-XXXXX)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.redeemPremiumCode(codeInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        Text("Redeem Code", color = Color.White)
                    }
                    OutlinedButton(onClick = { onOpenUrl(Version.PATREON_URL) }) {
                        Text("Patreon", color = palette.text)
                    }
                    OutlinedButton(onClick = { onOpenUrl(Version.DISCORD_INVITE_URL) }) {
                        Text("Discord", color = palette.text)
                    }
                }
            }
        }

        // Pro Hardware Auto-Tuner
        CardSurface(palette) {
            Text("HARDWARE AUTO-TUNER & MULTICORE [PRO]", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            val hw = state.hardware
            if (hw != null) {
                Text(
                    "Detected: ${hw.totalRamMb} MB RAM • ${hw.cpuCores} CPU cores\nRecommended: ${hw.recommendedRamMb} MB RAM, ${if (hw.multicoreEnabled) "Multicore (${hw.recommendedCores} cores)" else "Single-Core"}",
                    color = palette.textSub,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.applyProHardwareAutoTune() },
                enabled = state.isPro,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Text(if (state.isPro) "Auto-Tune RAM & Multicore" else "Requires Premium", color = Color.White)
            }
        }

        // Direct Server Quick-Launch [PRO]
        CardSurface(palette) {
            Text("DIRECT SERVER QUICK-LAUNCH [PRO]", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = state.config.quickPlayEnabled,
                    enabled = state.isPro,
                    onCheckedChange = { vm.saveAndPingQuickPlay(serverInput, it) }
                )
                Spacer(Modifier.width(8.dp))
                Text("Auto-join server on Play", color = palette.text, fontSize = 13.sp)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = serverInput,
                onValueChange = { serverInput = it },
                enabled = state.isPro,
                placeholder = { Text("e.g. mcpvp.club or play.hypixel.net") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.saveAndPingQuickPlay(serverInput, state.config.quickPlayEnabled) },
                enabled = state.isPro,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Text("Save & Ping Server", color = Color.White)
            }
            state.serverPing?.let { ping ->
                Spacer(Modifier.height(6.dp))
                Text(
                    if (ping.online) "Online: ${ping.playersOnline}/${ping.playersMax} players • ${ping.latencyMs} ms"
                    else "Offline / Unreachable: ${ping.error}",
                    color = if (ping.online) Color(0xFF22C55E) else Color(0xFFEF4444),
                    fontSize = 12.sp
                )
            }
        }

        // 1-Click Pro Modpack Kits
        CardSurface(palette) {
            Text("1-CLICK PRO MODPACK KITS [PRO]", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "crystal" to "Crystal PvP (1.21.4 Fabric)",
                    "fps" to "Max FPS Low-End (1.21.1 Fabric)",
                    "smp" to "SMP Vanilla+ (1.21.11 Fabric)"
                ).forEach { (id, label) ->
                    OutlinedButton(
                        onClick = { vm.installProKit(id) },
                        enabled = state.isPro && !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(label, color = if (state.isPro) palette.text else palette.textSub)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel,
    onPickRuntimeArchive: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val cfg = state.config
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Java Runtime Manager
        CardSurface(palette) {
            Text("JAVA RUNTIME MANAGER (ANDROID JRE 21)", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Import an Android ARM64 OpenJDK 21 archive (.tar.xz or .zip) to run Fabric 1.21.1 – 26.3 natively.",
                color = palette.textSub,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            state.runtimes.forEach { rt ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = cfg.activeRuntimeId == rt.id,
                        onClick = { vm.updateConfig { it.copy(activeRuntimeId = rt.id) } }
                    )
                    Column {
                        Text(rt.name, color = palette.text, fontSize = 13.sp)
                        Text(if (rt.valid) "Valid libjvm.so" else "Missing libjvm.so", color = palette.textSub, fontSize = 11.sp)
                    }
                }
            }
            Button(
                onClick = onPickRuntimeArchive,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import JRE (.tar.xz / .zip)", color = Color.White)
            }
        }

        // Performance & Memory
        CardSurface(palette) {
            Text("MEMORY, CPU & RENDERER", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Text("Allocated RAM: ${cfg.ramMb} MB", color = palette.text, fontSize = 13.sp)
            Slider(
                value = cfg.ramMb.toFloat(),
                onValueChange = { v -> vm.updateConfig { it.copy(ramMb = v.toInt(), autoRam = false) } },
                valueRange = 768f..6144f,
                steps = 20
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Multicore Optimization", color = palette.text, fontSize = 13.sp)
                Switch(checked = cfg.multicoreEnabled, onCheckedChange = { on -> vm.updateConfig { it.copy(multicoreEnabled = on) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Mobile-Safe Auto-Optimization", color = palette.text, fontSize = 13.sp)
                Switch(checked = cfg.mobileSafeAutoOpt, onCheckedChange = { on -> vm.updateConfig { it.copy(mobileSafeAutoOpt = on) } })
            }
            Spacer(Modifier.height(8.dp))
            Text("OpenGL ES Renderer", color = palette.textSub, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("mobileglues" to "MobileGLues", "gl4es" to "GL4ES", "zink" to "Zink").forEach { (id, lbl) ->
                    FilterChip(
                        selected = cfg.renderer == id,
                        onClick = { vm.updateConfig { it.copy(renderer = id) } },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Resolution Scale: ${cfg.resolutionScale}%", color = palette.text, fontSize = 13.sp)
            Slider(
                value = cfg.resolutionScale.toFloat(),
                onValueChange = { v -> vm.updateConfig { it.copy(resolutionScale = v.toInt()) } },
                valueRange = 50f..100f
            )
            Text("Touch Controls Opacity: ${cfg.touchOpacity}%", color = palette.text, fontSize = 13.sp)
            Slider(
                value = cfg.touchOpacity.toFloat(),
                onValueChange = { v -> vm.updateConfig { it.copy(touchOpacity = v.toInt()) } },
                valueRange = 20f..100f
            )
        }

        // Theme Selector (16 Free + Pro Themes)
        CardSurface(palette) {
            Text("APPEARANCE & THEMES", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeManager.ALL_THEMES.forEach { th ->
                    val locked = th.isPro && !state.isPro
                    FilterChip(
                        selected = cfg.themeName == th.name,
                        enabled = !locked,
                        onClick = { vm.updateConfig { it.copy(themeName = th.name) } },
                        label = {
                            Text(
                                if (th.isPro) "${th.name} [PRO]" else th.name,
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }
        }

        // Updates & About
        CardSurface(palette) {
            Text("UPDATES & ABOUT", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("LowCore Client Android v${Version.APP_VERSION}", color = palette.text, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.checkUpdatesQuietly(manual = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                ) {
                    Text("Check Updates", color = Color.White, fontSize = 12.sp)
                }
                OutlinedButton(onClick = { vm.openChangelog() }) {
                    Text("Changelog", color = palette.text, fontSize = 12.sp)
                }
                OutlinedButton(onClick = { onOpenUrl(Version.DISCORD_INVITE_URL) }) {
                    Text("Discord", color = palette.text, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun CardSurface(
    palette: LowCoreThemePalette,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.cardBg, RoundedCornerShape(14.dp))
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = if (highlighted) palette.accent else palette.border,
                shape = RoundedCornerShape(14.dp)
            )
            .padding(14.dp),
        content = content
    )
}

@Composable
private fun CreateInstanceDialog(
    palette: LowCoreThemePalette,
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedVer by remember { mutableStateOf("1.21.4") }
    var selectedLoader by remember { mutableStateOf("Fabric") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text("Create Instance", color = palette.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Instance Name") },
                    placeholder = { Text("LowCore $selectedVer") },
                    singleLine = true
                )
                Text("Minecraft Version (Bundled LowCore Mod)", color = palette.textSub, fontSize = 12.sp)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Version.BUNDLED_MC_VERSIONS.forEach { ver ->
                        FilterChip(
                            selected = selectedVer == ver,
                            onClick = { selectedVer = ver },
                            label = { Text(ver, fontSize = 12.sp) }
                        )
                    }
                }
                Text("Mod Loader", color = palette.textSub, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Version.SUPPORTED_LOADERS.forEach { ld ->
                        FilterChip(
                            selected = selectedLoader == ld,
                            onClick = { selectedLoader = ld },
                            label = { Text(ld, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.ifBlank { "LowCore $selectedVer" }, selectedVer, selectedLoader) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Text("Create", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSub) }
        }
    )
}

@Composable
private fun AccountManagerDialog(
    palette: LowCoreThemePalette,
    state: UiState,
    vm: LowCoreViewModel,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var offlineName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text("Accounts", color = palette.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.config.accounts.forEach { acc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (acc.id == state.config.activeAccountId) palette.pillBg else Color.Transparent)
                            .clickable { vm.selectAccount(acc.id) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(acc.name, color = palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(if (acc.type == "ms") "Microsoft Java" else "Offline", color = palette.textSub, fontSize = 11.sp)
                        }
                        if (state.config.accounts.size > 1) {
                            IconButton(onClick = { vm.removeAccount(acc.id) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove", tint = palette.textSub, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.border)

                if (state.deviceSession != null) {
                    val s = state.deviceSession
                    Text("Code: ${s.userCode}", color = palette.accent, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(state.deviceLoginStatus, color = palette.textSub, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onOpenUrl(s.verificationUri) },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                        ) {
                            Text("Open Microsoft Login", color = Color.White, fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.cancelMicrosoftLogin() }) {
                            Text("Cancel", color = palette.textSub)
                        }
                    }
                } else {
                    Button(
                        onClick = { vm.startMicrosoftLogin() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        Text("Sign in with Microsoft (Java)", color = Color.White)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = offlineName,
                        onValueChange = { offlineName = it },
                        placeholder = { Text("Offline username") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (offlineName.isNotBlank()) {
                                vm.addOfflineAccount(offlineName)
                                offlineName = ""
                            }
                        }
                    ) {
                        Text("Add")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = palette.accent) }
        }
    )
}

@Composable
private fun ConsoleLogDialog(
    palette: LowCoreThemePalette,
    logs: List<String>,
    onCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text("Live Console & Crash Log", color = palette.text, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .background(palette.inputBg, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                items(logs) { line ->
                    Text(line, color = palette.textSub, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) { Text("Copy Log", color = palette.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = palette.textSub) }
        }
    )
}

private fun openUrl(ctx: Context, url: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
