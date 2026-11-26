import { useEffect, useMemo, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  FileCode2,
  FolderArchive,
  Search,
  Smartphone,
} from 'lucide-react';

interface FixedFileMeta {
  id: string;
  path: string;
  filename: string;
  downloadUrl: string;
  bytes: number;
  summary: string;
}

interface IssueFix {
  id: number;
  title: string;
  files: string;
  details: string;
}

const FIXED_FILES: FixedFileMeta[] = [
  {
    id: 'main_window',
    path: 'ui/main_window.py',
    filename: 'main_window.py',
    downloadUrl: '/downloads/ui/main_window.py',
    bytes: 578118,
    summary:
      'LowCore Client v1.3.2 UI: Frosted-glass lowcore.jar update notes, 0xc000001d pre-Haswell CPU FMA3/fmod fix, Automatic Full Optimization, one-time v1.3.2 Update Changelog & Updates-tab changelog card, clean branding & full-bleed logo, reworked 2-card Content Browser with Modrinth ↗ buttons, LowCoreLoadingBar everywhere, granular Discord Rich Presence & Privacy toggles, ThinkPad T430 Event 1005 crash fix, and in-app Windows/Linux update flows.',
  },
  {
    id: 'updater',
    path: 'core/updater.py',
    filename: 'updater.py',
    downloadUrl: '/downloads/core/updater.py',
    bytes: 42490,
    summary:
      'Fully audited Windows & Linux updater: streams large downloads straight to disk (~128 KB RAM) with Content-Length truncation verification, throttled progress signals, Windows installer_exec + UTF-8/working-dir robocopy swaps, Linux ETXTBSY-safe (--remove-destination + shlex.quote + nohup) atomic swaps, stale bundled/*.jar cleanup, and strict cross-OS/root-allowlist protection.',
  },
  {
    id: 'license',
    path: 'core/license.py',
    filename: 'license.py',
    downloadUrl: '/downloads/core/license.py',
    bytes: 12977,
    summary:
      '1-use-only Premium access code enforcement preserving all 50 CODE_HASHES: permanent local ledger (config + ~/.lowcorelauncher/.consumed_codes.json + Windows Registry) plus atomic cross-PC claiming via Firebase Firestore REST or custom HTTPS endpoint.',
  },
  {
    id: 'optimization',
    path: 'core/optimization.py',
    filename: 'optimization.py',
    downloadUrl: '/downloads/core/optimization.py',
    bytes: 13833,
    summary:
      'True Multicore CPU engine setting -XX:ActiveProcessorCount, physical/logical core detection, G1GC/ZGC/JIT thread scaling (with HotSpot-safe CICompilerCount >= 2 when Multicore is OFF and 1024 MB RAM floor), Hardware Auto-Tuner profile recommendation, and OS process CPU core affinity + priority.',
  },
  {
    id: 'game_launcher',
    path: 'core/game_launcher.py',
    filename: 'game_launcher.py',
    downloadUrl: '/downloads/core/game_launcher.py',
    bytes: 17478,
    summary:
      'PyInstaller/Nuitka/Linux-symlink-safe launcher execution, OS CPU core affinity injection on the launched JVM PID, single-JAR HMAC launch handshake signing ts:nonce:tier:username, --quickPlayMultiplayer Direct Server Quick-Launch + bounded Java Server List Ping helper, modern lowcore-mc<ver>-2.0.0+mc<ver>.jar priority, and bundled/ mod injection for all 8 Fabric MC targets (1.21.1–26.3).',
  },
  {
    id: 'i18n',
    path: 'core/i18n.py',
    filename: 'i18n.py',
    downloadUrl: '/downloads/core/i18n.py',
    bytes: 174739,
    summary:
      '10-language localization (English, Spanish, Russian, Lithuanian, German, French, Portuguese, Polish, Ukrainian, Arabic) with 237 verified keys per language covering Discord Rich Presence & Privacy controls, Content Browser Read more & hover descriptions, LowCore v1.3 Update Changelog titles, Modrinth website links, compact Premium features summary, Client Launch Optimization Profiles, Auto RAM, Pro Hardware Auto-Tuner & Multicore, Direct Server Quick-Launch, Pro Modpack Kits, Spotify + Custom Discord RPC, persistent update bar & "Do not ask me again" prompt, Donations, and every tab, card, and dialog.',
  },
  {
    id: 'version',
    path: 'core/version.py',
    filename: 'version.py',
    downloadUrl: '/downloads/core/version.py',
    bytes: 519,
    summary:
      'Centralized LowCore Client version constants (APP_VERSION = "1.3.2") and UPDATE_MANIFEST_URL pointing to lowcorelauncher/LowCore-Launcher-WEBSITE-/releases/latest.',
  },
  {
    id: 'avatar_service',
    path: 'core/avatar_service.py',
    filename: 'avatar_service.py',
    downloadUrl: '/downloads/core/avatar_service.py',
    bytes: 6569,
    summary:
      'Lazy-imports requests inside _download_head(), validates PNG/JPEG/GIF/WEBP magic bytes before caching, and uses thread-unique atomic .part writes with cleanup.',
  },
  {
    id: 'instance_manager',
    path: 'core/instance_manager.py',
    filename: 'instance_manager.py',
    downloadUrl: '/downloads/core/instance_manager.py',
    bytes: 17524,
    summary:
      'Deterministic sorted instance listing in list_instances(), atomic update_instance() and set_instance_icon(), plus lazy-imported requests/xml/JavaManager inside loader prep so startup instance listing stays zero-overhead.',
  },
  {
    id: 'theme_manager',
    path: 'core/theme_manager.py',
    filename: 'theme_manager.py',
    downloadUrl: '/downloads/core/theme_manager.py',
    bytes: 27947,
    summary:
      'Translucent QDialog shell support, tightened QLineEdit & QSpinBox rules, fast solid pre-blended RGB-tinted QFrame#Card surfaces (eliminating costly QSS gradient rasterization), opaque SettingsTable / QHeaderView QSS rules, and 8 Premium [PRO] themes including 5 live animated RGB themes gated until Premium is active.',
  },
  {
    id: 'discord_rpc',
    path: 'core/discord_rpc.py',
    filename: 'discord_rpc.py',
    downloadUrl: '/downloads/core/discord_rpc.py',
    bytes: 15573,
    summary:
      'Single-threaded asyncio Discord Rich Presence worker with full user privacy toggles (master on/off with instant rpc.clear(), skin face icon, Minecraft username, MC version/loader, instance/menu activity, elapsed playtime timer), clean Windows ProactorBasePipeTransport shutdown, live Minecraft player head small_image corner badge, LowCore Client / LowCore Client PRO branding, custom supporter status lines, and live 6-second Spotify Now Playing polling.',
  },
  {
    id: 'spotify_presence',
    path: 'core/spotify_presence.py',
    filename: 'spotify_presence.py',
    downloadUrl: '/downloads/core/spotify_presence.py',
    bytes: 9494,
    summary:
      'Zero-dependency Spotify Now Playing detector for Windows (Win32 Spotify.exe + Chrome/Edge/Firefox/Brave Spotify Web Player tabs) and Linux (MPRIS via playerctl/gdbus) — no Spotify API credentials required.',
  },
  {
    id: 'full_optimizer',
    path: 'core/full_optimizer.py',
    filename: 'full_optimizer.py',
    downloadUrl: '/downloads/core/full_optimizer.py',
    bytes: 38697,
    summary:
      'Fully Optimized Mod Suite engine: atomically upgrades Vanilla instances to Fabric in instance.json, isolates mod cache by loader and exact filename (fixing sodium vs sodium-extra collisions), resolves Modrinth version_id required dependencies, and installs 30+ compatible FPS mods with zero duplicates.',
  },
  {
    id: 'importer',
    path: 'core/importer.py',
    filename: 'importer.py',
    downloadUrl: '/downloads/core/importer.py',
    bytes: 45055,
    summary:
      'Cross-launcher importer supporting Lunar Client (.lunarclient profiles, offline/<ver>, offline/multiver + versioned mods/<ver>, options.txt DataVersion fallback & runtime exclusion), Official MC Launcher, TLauncher, SKLauncher, Prism/PolyMC/MultiMC, CurseForge, Modrinth App, ATLauncher, and GDLauncher.',
  },
  {
    id: 'linux_install',
    path: 'linux/install.sh',
    filename: 'install.sh',
    downloadUrl: '/downloads/linux/install.sh',
    bytes: 2985,
    summary:
      'Linux installer bundled inside LowCoreClient-Linux.zip: auto-installs libxcb-cursor0/xcb-util-cursor if missing, installs to ~/.local/share/lowcoreclient, and creates desktop menu shortcut + lowcoreclient CLI command.',
  },
  {
    id: 'linux_workflow',
    path: 'linux/build-linux.yml',
    filename: 'build-linux.yml',
    downloadUrl: '/downloads/linux/build-linux.yml',
    bytes: 7397,
    summary:
      'GitHub Actions workflow (.github/workflows/build-linux.yml) that overlays the v1.3 modules, generates full-bleed 512x512 logo.png + logo.ico via Pillow, compiles the standalone PyQt6 Linux binary via Nuitka on ubuntu-latest, packs LowCoreClient-Linux.zip with install.sh, and auto-attaches it to tag releases.',
  },
  {
    id: 'main',
    path: 'main.py',
    filename: 'main.py',
    downloadUrl: '/downloads/main.py',
    bytes: 5110,
    summary:
      'Launcher entry point with Windows UCRT _set_FMA3_enable(0) guard (prevents 0xc000001d Illegal Instruction on pre-Haswell CPUs), faulthandler crash logging (~/.lowcorelauncher/launcher_crash.log), single-instance QLocalServer, and Nuitka/Linux-symlink-aware logo lookup.',
  },
  {
    id: 'version_downloader',
    path: 'core/version_downloader.py',
    filename: 'version_downloader.py',
    downloadUrl: '/downloads/core/version_downloader.py',
    bytes: 16768,
    summary:
      'Minecraft version, library, and asset downloader with SHA-1 asset deduplication, thread-unique temp files (fixing parallel FileNotFoundError/PermissionError races on Windows), and closed streaming HTTP responses.',
  },
  {
    id: 'auth_service',
    path: 'core/auth_service.py',
    filename: 'auth_service.py',
    downloadUrl: '/downloads/core/auth_service.py',
    bytes: 8991,
    summary:
      'Microsoft Device Code OAuth service with immediate cancel_event abort on dialog cancel and safe handling of non-JSON HTTP 5xx responses.',
  },
  {
    id: 'config',
    path: 'core/config.py',
    filename: 'config.py',
    downloadUrl: '/downloads/core/config.py',
    bytes: 5585,
    summary:
      'Thread-safe atomic JSON configuration manager using a save lock, thread-unique .tmp writes, and guaranteed temp cleanup.',
  },
  {
    id: 'java_manager',
    path: 'core/java_manager.py',
    filename: 'java_manager.py',
    downloadUrl: '/downloads/core/java_manager.py',
    bytes: 7911,
    summary:
      'Adoptium JDK manager with pre-release MC version parsing (26.1.2-rc1 -> Java 25), no permanent offline None caching, Linux +x enforcement, and guaranteed temp archive cleanup.',
  },
  {
    id: 'horizon_bridge',
    path: 'core/horizon_bridge.py',
    filename: 'horizon_bridge.py',
    downloadUrl: '/downloads/core/horizon_bridge.py',
    bytes: 11532,
    summary:
      'Horizon bridge with stdout pipe closure in finally (preventing FD leaks) and null-safe HorizonSession guards.',
  },
  {
    id: 'modrinth_service',
    path: 'core/modrinth_service.py',
    filename: 'modrinth_service.py',
    downloadUrl: '/downloads/core/modrinth_service.py',
    bytes: 7742,
    summary:
      'Modrinth API client with v1.3 User-Agent, Oculus shader loader support, and context-managed streaming downloads.',
  },
];

const RESOLVED_ISSUES: IssueFix[] = [
  {
    id: 1,
    title: 'Slow initial startup (~5s delay)',
    files: 'ui/main_window.py',
    details:
      'Removed the 3s blocking splash sequence, replaced pixel-by-pixel logo trimming with cached RGBA byte slicing, moved Microsoft avatar fetching to non-blocking background threads, and deferred version/Discord RPC init.',
  },
  {
    id: 2,
    title: 'Window controls too close to Kill Minecraft',
    files: 'ui/main_window.py',
    details:
      'Adjusted RoundedRoot window control offsets and raised the top content margin in init_ui from 20px to 42px for clear vertical separation above the header row.',
  },
  {
    id: 3,
    title: 'Toggle switch focus outline clipped on the left',
    files: 'ui/main_window.py',
    details:
      'Added explicit horizontal padding in SwitchCheckBox and ToggleSwitch paint geometries and size hints so the focus ring stays inside widget bounds.',
  },
  {
    id: 4,
    title: 'Long theme names cut off in Client Theme dropdown',
    files: 'ui/main_window.py',
    details:
      'Measured widest item width via QFontMetrics in DropdownPopup, added screen-right clamping, and updated CustomDropdown.paintEvent to right-elide long names with full tooltips.',
  },
  {
    id: 5,
    title: 'Accounts table bleed-through on fast tab switching',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Removed QGraphicsOpacityEffect fade transitions on tab and Settings page switches and forced opaque backgrounds on SettingsTable widgets, headers, and corner sections.',
  },
  {
    id: 6,
    title: 'Native white OS titlebars & dialog widget theme cascade',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Scoped FramelessDialog title bar and body stylesheets so QLineEdit, PillButton, and PlayButton keep full theme fills/borders, and converted all popups to frameless dialogs.',
  },
  {
    id: 7,
    title: 'Edit existing instances & General Settings clipping',
    files: 'core/instance_manager.py · ui/main_window.py',
    details:
      'Added EditInstanceDialog and InstanceManager.update_instance, increased main window height to 668px, and wrapped General Settings in a transparent QScrollArea.',
  },
  {
    id: 8,
    title: 'Rebrand from Launcher to LowCore Client',
    files: 'ui/main_window.py · core/discord_rpc.py · core/i18n.py',
    details:
      'Replaced user-facing LowCore Launcher titles, tray labels, update prompts, proxy notices, and Discord RPC text with LowCore Client across English, Arabic, and German.',
  },
  {
    id: 9,
    title: 'Left dashboard drawer (3-bar menu) & top-right Settings gear',
    files: 'ui/main_window.py',
    details:
      'Replaced the horizontal tab bar with an animated left SideNavDrawer toggled by a 3-horizontal-bar HeaderIconButton, and placed a quick Settings gear icon button in the top-right header next to Kill Minecraft.',
  },
  {
    id: 10,
    title: '3D Minecraft Block showcase card, expanded dashboard & vector icons',
    files: 'ui/main_window.py · core/instance_manager.py',
    details:
      'Fixed the isometric right-face cube projection across all 14 blocks, restored the Play-tab active instance showcase card without a Change Block button (kept in the 3-dots menu and New/Edit dialogs), expanded the left dashboard drawer with Instances, Accounts, Experimental, Updates, and Quick Actions, and replaced all OS emojis with crisp vector icons.',
  },
  {
    id: 11,
    title: 'Redesigned Settings menu & spacious instance names',
    files: 'ui/main_window.py',
    details:
      'Replaced the cramped 140px Settings sidebar and narrow 4-column table with a top horizontal SettingsTabBar and full-width section cards across all 7 subpages. Replaced table rows with 68px SettingsInstanceCard and 64px SettingsAccountCard rows (with 3D block pedestals/skin avatars, full-width names, metadata subtitles, and inline vector action buttons), widened the main window to 760px, expanded the Play instance selector stretch, and widened the Content Browser target dropdown to 280px.',
  },
  {
    id: 12,
    title: 'Account name visibility, Play↔Settings sync, SpinBox boxes & flash popups',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Fixed SettingsAccountCard lbl_name QSizePolicy (Preferred instead of Ignored next to addStretch) so usernames are always visible; added bidirectional active-state sync between Play dropdowns and Settings Account/Instance cards; hid QSpinBox stepper buttons (NoButtons + QSS) to eliminate the two black boxes on Width, Height, and Proxy Port; parented all card/header child badges and buttons before setVisible() and updated account switching in place so unparented top-level OS windows never flash at startup or when switching accounts.',
  },
  {
    id: 13,
    title: 'Low-RAM memory footprint optimization (66 MB -> 57.8 MB initial pass)',
    files: 'ui/main_window.py',
    details:
      'Added OS heap compaction & Windows working-set trimming after startup, dialog close, minimize, hide-to-tray, game launch, and idle ticks; deferred heavy imports (psutil, VersionDownloader, OptimizationEngine, GameLauncher, ModrinthService, JavaManager, importer, updater, DiscordRPC); lazy-loaded Leclerc assets; capped QPixmapCache, ICON_CACHE, block preview cache, threadpools, and console log buffers.',
  },
  {
    id: 14,
    title: 'Deeper RAM reduction (<30–40 MB target) & Play -> Content Browser instance sync',
    files: 'ui/main_window.py · core/avatar_service.py · core/instance_manager.py',
    details:
      'Fixed 64-bit Windows ctypes HANDLE/BOOL return types in _trim_process_memory (HeapCompact, SetProcessWorkingSetSizeEx, K32EmptyWorkingSet, ucrtbase _heapmin) so working-set trimming actually works on x64 Windows; removed startup requests/urllib3/ssl/OpenSSL loading via lazy imports (AuthService, AvatarService, InstanceManager) and a 48h local Mojang versions_cache.json; replaced 31 header letter widgets with 2 hit-tested ClickableTextLabel widgets; lazy-built all 7 Settings subpages on first visit with modal dialog deleteLater() + post-update/RPC trim; and blocked signals in refresh_instances() while updating browser_target_inst in on_instance_changed() so Play tab instance selections always sync to Content Browser.',
  },
  {
    id: 15,
    title: 'Multi-version bundled LowCore mod (bundled/), launcher-only lock & Sodium/Fabric API pairing (1.21.1–26.3)',
    files: 'core/game_launcher.py · ui/main_window.py · LauncherGuard.java',
    details:
      'Expanded core/game_launcher.py BUNDLED_MODS & _inject_bundled_mods() to inject bundled/ LowCore jars across all 8 Fabric targets (1.21.1–26.3) for PyInstaller/Nuitka/source runs, added a time-bounded HMAC-SHA256 launch handshake (LOWCORE_LAUNCH_TS/NONCE/SIG + LauncherGuard.java) so extracted .jar files refuse to boot in third-party launchers (Prism/Modrinth/Official), and kept LaunchWorker._prepare_sodium_for_version() for per-version Modrinth Fabric API + Sodium pairing.',
  },
  {
    id: 16,
    title: 'LowCore v1.1: Multicore Engine, Updates Tab, ToS & lowcore.jar Disclaimer, and First-Launch What’s New',
    files: 'core/version.py · core/optimization.py · core/game_launcher.py · ui/main_window.py',
    details:
      'Added core/optimization.py (CPU-aware G1GC/ZGC thread count & presets wired into GameLauncher and Settings -> General), elevated APP_VERSION to 1.1, added a top-level Updates tab (release check, changelog, supported MC versions 1.21.1–26.3, quick ToS/What’s New access), enforced an interactive TermsOfServiceDialog (plus lowcore.jar Disclaimer), and added a one-time First-Launch WhatsNewDialog showcasing the RShift ClickGUI preview (assets/rshift.png).',
  },
  {
    id: 17,
    title: '10 Languages (Spanish, Russian, Lithuanian, Polish, Ukrainian, French, Portuguese, German, Arabic, English) across ALL UI',
    files: 'core/i18n.py · ui/main_window.py',
    details:
      'Removed the stale embedded 27-key TRANSLATIONS dict inside ui/main_window.py that had shadowed core/i18n.py, expanded core/i18n.py to 10 languages × 157 verified keys each, added dynamic scrollable Language cards from LANGUAGE_META (fixing row-index signal lookup), and implemented full retranslate_ui() propagation across SideNavDrawer, SettingsTabBar, ContentTypeBar, InstanceShowcaseCard, Console Log controls, SettingsInstanceCard/AccountCard, and every Settings subpage & modal.',
  },
  {
    id: 18,
    title: 'Multicore performance tip, Million (M) download counts & "( Already installed )" badge + duplicate-install error',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Added the single-core vs. multicore FPS/workload guidance tip inside Settings -> General (translated in all 10 languages); updated ModItemCard download formatting from raw thousands (e.g. 281823k) to M/B notation (281.8M) with exact comma-formatted hover tooltips; and added disk + manifest scanning (fabric.mod.json IDs, filename stems, and .lowcore_content_manifest.json) to show "( Already installed )" next to the author and block duplicate installs with an error dialog.',
  },
  {
    id: 19,
    title: '1-Use-Only Access Codes (local ledger + cross-PC claim) & True Multicore CPU Affinity',
    files: 'core/license.py · core/optimization.py · core/game_launcher.py · ui/main_window.py · core/i18n.py',
    details:
      'Upgraded core/license.py so redeemed LCX codes are permanently marked consumed in launcher_config.json, ~/.lowcorelauncher/.consumed_codes.json, and Windows Registry (blocking reuse after removal), plus atomic cross-PC 1-use claiming via FIREBASE_PROJECT_ID (Firestore REST API createDocument 409 check) or LICENSE_API_URL. Upgraded OptimizationEngine and GameLauncher to add Active CPU Cores selection in Settings, inject -XX:ActiveProcessorCount, and enforce OS-level CPU core affinity (SetProcessAffinityMask / sched_setaffinity) + process priority on Minecraft.',
  },
  {
    id: 20,
    title: 'Removed access-code removal button & added in-place delta launcher self-updater',
    files: 'core/updater.py · ui/main_window.py · core/i18n.py',
    details:
      'Removed the "Remove code" button (btn_remove_license / remove_experimental_license) from Settings -> Experimental so redeemed access codes remain permanently locked once claimed. Added an incremental self-updater (core/updater.py + UpdateInstallWorker) supporting custom SHA-256 delta manifests, GitHub Release Git-tree SHA-1 diffs, Zip-Slip-guarded patch ZIPs, and frozen .exe self-swapping with clean single-instance Restart Now relaunching—so users never have to redownload the entire launcher.',
  },
  {
    id: 21,
    title: 'Renamed Experimental to Premium Features, added Donations tab & Join Discord Dashboard option',
    files: 'ui/main_window.py · core/i18n.py · core/license.py',
    details:
      'Renamed Experimental Features to Premium Features across all 10 languages (174 keys each) with crown/heart/Discord vector icons; added the 1-2-3 Discord (#paid-donations -> Patreon) steps plus the instant Patreon redirect option (skip Discord) inside both Settings -> Premium Features and the new Settings -> Donations tab; added Donations to the left Dashboard drawer; and added a Join Discord quick-action button in the left Dashboard.',
  },
  {
    id: 22,
    title: 'Impossible-to-miss update reminders (every-launch check, Play banner, header badge dot & 12h snooze)',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Removed the 6-hour startup update check skip so LowCore v1.2+ checks GitHub Releases on every launch; replaced permanent "Later" dismissal with a 12-hour snooze (update_snoozed_version / update_snoozed_until); added a glowing accent notification dot + version tooltip on the top-right Updates icon button; and added a persistent Update Available banner with an Install Update button right at the top of the Play tab (localized in all 10 languages) that stays visible even after clicking Later.',
  },
  {
    id: 23,
    title: 'Linux & Windows GitHub Actions release pipeline (.github/workflows/build-clients.yml) & OS-filtered in-place updater',
    files: 'core/version.py · core/updater.py · linux/install.sh · .github/workflows/build-clients.yml',
    details:
      'Updated UPDATE_MANIFEST_URL to lowcorelauncher/LowCore-Launcher-WEBSITE-; hardened _pick_github_assets() to ignore cross-OS archives; added staged post-exit .bat swap for frozen Windows builds using LowCoreClient-win64-patch.zip so Windows users install Setup once and update inside the launcher; preserved ELF/script +x permissions on Linux; and built LowCoreClient-Linux.zip + LowCoreClientSetup.exe + LowCoreClient-win64-patch.zip in .github/workflows/build-clients.yml.',
  },
  {
    id: 24,
    title: 'Anti-leak single-JAR Premium verification & full Pro mod + launcher suite',
    files: 'LauncherGuard.java · core/game_launcher.py · ui/main_window.py · core/theme_manager.py · core/optimization.py · core/discord_rpc.py · core/i18n.py',
    details:
      'Kept one unified ProGuard-obfuscated .jar per MC version instead of shipping a separate Premium .jar that buyers could extract and leak. core/game_launcher.py signs ts:nonce:tier:username with HMAC-SHA256 and LauncherGuard checks XOR-sealed runtime gates plus player-name binding. Added Pro perks across the mod (4 Pro themes, Chroma RGB accent, LC1 Profile Share Codes, HTTPS URL GIF/PNG capes, Totem Pop Counter HUD via LivingEntityMixin, Crystal Supply HUD, Pro Star/Chroma NameTag badge) and launcher (Crimson Pro / Royal Gold / Cyber Emerald themes, Hardware Auto-Tuner, 1-Click Pro Instance Kits, and Custom Discord RPC Status) while keeping all FPS optimizations, culling, multicore, and local capes 100% free.',
  },
  {
    id: 25,
    title: 'Free Keystrokes SPRINT/SPRINTING indicator & Pro Spotify Now Playing Discord Rich Presence',
    files: 'Modules.java · core/spotify_presence.py · core/discord_rpc.py · ui/main_window.py · core/i18n.py',
    details:
      'Added a free SPRINT / SPRINTING bar below Keystrokes (highlights in accent color whenever the sprint key is held or player.isSprinting() is active via double-tap W or Auto Sprint) across both Yarn (1.21.1–1.21.11) and Mojmap (26.x). Added zero-config Spotify Desktop & Web Player detection for Pro users formatting Discord RPC as "🎵 Listening to <Track> by <Artist> while playing LowCore MC" with automatic 6-second live song polling.',
  },
  {
    id: 26,
    title: 'Real Modrinth downloads in 1-Click Pro Modpack Kits & Direct Server Quick-Launch replacing Premium RAM section',
    files: 'ui/main_window.py · core/game_launcher.py · core/i18n.py',
    details:
      'Replaced the redundant RAM/Multicore Auto-Tuner in Settings -> Premium with Direct Server Quick-Launch & Live Ping (auto-connects via --quickPlayMultiplayer on Play and queries live player count/ping over Java Server List Ping). Upgraded all 3 Pro Modpack Kits (Crystal PvP 1.21.4, Max FPS Low-End 1.21.1, SMP Vanilla+ 1.21.11) to asynchronously download curated Fabric Modrinth mods (Sodium, Lithium, FerriteCore, Entity Culling, ImmediatelyFast, More Culling / BadOptimizations / Iris / AppleSkin, Fabric API, Mod Menu) + copy LowCore into mods/ alongside config/lowcore/config.json.',
  },
  {
    id: 27,
    title: 'Fixed Pro Kit installer crash, replaced Play-tab RAM dropdown with Client Launch Optimization Profiles, and restored Pro Hardware Auto-Tuner',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Fixed AttributeError ("MainWindow has no attribute root_dir") when clicking 1-Click Pro Modpack Kits by passing self.config.get("game_dir") cleanly to ProKitInstallerWorker. Replaced the Play-tab RAM dropdown with a new Client Launch Optimization Profile selector (Balanced Auto, Competitive PvP, Ultra FPS Low-End, Shaders & High Visuals) that dynamically tunes JVM GC pause targets and auto-calculates optimal heap when set to Auto, moved manual RAM allocation cleanly inside Settings -> General -> Multicore Engine, and kept BOTH Hardware Auto-Tuner & Multicore Optimizer AND Direct Server Quick-Launch inside Settings -> Premium.',
  },
  {
    id: 28,
    title: 'Added "Fully Optimized" full FPS mod suite (with automatic dependency resolution & zero-duplicate scan) + Lunar Client importing',
    files: 'core/full_optimizer.py · core/importer.py · ui/main_window.py · core/i18n.py',
    details:
      'Added full Lunar Client instance auto-detection and folder importing (.lunarclient/settings/game/profiles.json, profiles/, offline/<ver>/, offline/multiver + mods/<ver>/, options.txt DataVersion fallback, and runtime/JRE exclusion). Added the new "Fully Optimized" option across New Instance creation, Play tab Optimization Profiles, the Instance ... menu, and an automatic post-import prompt: scans existing mods/ via fabric.mod.json, quilt.mod.json, mods.toml, and filename tokens so already-installed FPS mods (e.g. Sodium, Lithium, FerriteCore) are NEVER duplicated, then downloads every remaining compatible optimization mod (30+ curated performance mods) alongside recursive Modrinth required dependencies and incompatibility checks.',
  },
  {
    id: 29,
    title: 'Fixed FullOptimizeProgressDialog NameError & added animated gradient/shimmer LowCoreLoadingBar',
    files: 'ui/main_window.py',
    details:
      'Replaced missing QTextEdit reference inside FullOptimizeProgressDialog with QPlainTextEdit (.appendPlainText), and built LowCoreLoadingBar (60fps interpolated fill, dual-stop theme accent gradient, sweeping specular shimmer wave, indeterminate aurora ribbon, and inline stage/percentage readout) for both the Play button launch flow and Fully Optimized mod suite installer.',
  },
  {
    id: 30,
    title: 'Crisp HiDPI menu/block icons (1x–3x native vector rendering) & balanced SideNavDrawer spacing',
    files: 'ui/main_window.py',
    details:
      'Replaced double-rasterized SmoothTransformation downscaling in _make_menu_icon and get_minecraft_block_pixmap with direct native physical-pixel vector rendering across 1x/1.25x/1.5x/2x/3x DPRs (added _make_menu_icon_pixmap and get_minecraft_block_icon), eliminating blur in QMenu actions and HiDPI paintEvent callers. Increased SideNavDrawer vertical margins, item heights, and spacing from 2px to 4px so sidebar links breathe cleanly without clipping.',
  },
  {
    id: 31,
    title: 'Added 5 live optimized Premium [PRO] RGB themes with tinted RGB backgrounds (RGB Dark Purple, RGB Dark Red, RGB Spectrum, RGB Dark Blue, RGB Dark Emerald)',
    files: 'core/theme_manager.py · ui/main_window.py',
    details:
      'Added 5 animated RGB themes gated behind Premium (PREMIUM_THEMES) in ThemeManager, featuring enriched dark purple/red/blue/emerald/obsidian backgrounds with animated diagonal RGB ambient glow washes and two-tone QFrame#Card gradients, rotating linear RGB window borders, cached offscreen shadow pixmaps (_ensure_shadow_cache), scrolling RGB Play button & loading bar waves, and zero QSS reparsing in the 85ms animation tick so performance stays fast with no lag.',
  },
  {
    id: 32,
    title: 'Compact at-a-glance Premium features summary card at top of Settings -> Premium',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Placed a tight 2-column × 3-row QGridLayout card ("WHAT YOU GET WITH PREMIUM") right at the top of Settings -> Premium above the Access Code input so buyers immediately see all 6 core perks (RGB + Pro Themes, URL GIF/PNG Capes & Pro Tag, Totem/Crystal HUDs & LC1 Codes, Server Quick-Launch, Hardware Auto-Tune & Pro Kits, Spotify & Custom Discord RPC) translated across all 10 languages without bloating the page.',
  },
  {
    id: 33,
    title: 'Every-launch update popup with "Do not ask me again" & persistent global top Update Bar',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Removed the 12-hour update prompt snooze so available updates notify on every launch until the user checks "Do not ask me again" inside the StyledMessageDialog prompt (localized across all 10 languages). Moved the Update for LowCore Client banner bar from the Play tab up into main_layout above QStackedWidget so the top bar stays visible across all tabs even when popup prompts are silenced.',
  },
  {
    id: 34,
    title: 'Fixed instance selection resetting to the first instance on restart or after refreshes',
    files: 'ui/main_window.py · core/instance_manager.py',
    details:
      'Fixed DropdownPopup._dismiss_then() to emit item_selected synchronously before closing so rapid Play/close clicks cannot drop selections; fixed LaunchWorker mutating config from a background thread (now uses account_updated signal on the UI thread); added deterministic sorted instance order in InstanceManager.list_instances(); added atomic .active_instance fallback persistence alongside config.set + .save() with case-insensitive/in-memory candidate matching in refresh_instances(); and flushed selection on launch, edit, import, and exit.',
  },
  {
    id: 35,
    title: 'Fixed launcher picking legacy LowCore-*.jar over updated Gradle .jar + auto-bundled all 8 fresh .jar builds in CI',
    files: 'core/game_launcher.py · .github/workflows/build-clients.yml',
    details:
      'Fixed _find_bundled_mod_jar() checking legacy LowCore-<ver>.jar before modern Gradle-built lowcore-mc<ver>-2.0.0+mc<ver>.jar files so updated jars always win over stale ones in bundled/. Updated .github/workflows/build-clients.yml with a build-mod-jars matrix job that compiles all 8 LowCore 2.0 jars (1.21.1–26.3) from lowcore_multiversion/ and copies them into bundled/ (removing old LowCore-*.jar files) before packaging Windows and Linux installers.',
  },
  {
    id: 36,
    title: 'Upgraded every loading indicator across the launcher to LowCoreLoadingBar',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Replaced the remaining plain QProgressBar widgets in ImportInstancesDialog (launcher scan bar & file copy progress) with LowCoreLoadingBar, and added collapsible animated LowCoreLoadingBars inside Content Browser (live Modrinth search loading & dependency downloads), Software Updates (both Settings and Updates tab check + delta download progress), and 1-Click Pro Modpack Kits.',
  },
  {
    id: 37,
    title: 'Reworked Content Browser menu + added "Open on Modrinth ↗" buttons',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Redesigned the Content Browser into a crisp two-card workspace featuring a top controls card (MODRINTH CONTENT BROWSER eyebrow, live MC version & loader badge, target instance picker, segmented Mods/Resource Packs/Shaders switcher, clearable search bar, and collapsible LowCoreLoadingBar), 76px ModItemCards with Installed pill badges and inline Modrinth ↗ buttons, plus a selection footer with an "Open on Modrinth ↗" button alongside the install CTA (localized across all 10 languages).',
  },
  {
    id: 38,
    title: 'Smooth sliding Settings tab bar indicator',
    files: 'ui/main_window.py',
    details:
      'Upgraded SettingsTabBar and SettingsTabItem with a QVariantAnimation-driven _SlidingTabIndicator overlay and animated tab pill cross-fade so clicking between tabs (e.g., General -> Accounts) smoothly glides the bottom accent bar and glow across the Settings strip.',
  },
  {
    id: 39,
    title: 'Deep RGB theme performance optimization (single-pass painting + idle/in-game pause)',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Eliminated double full-window QPainterPath alpha overdraw inside RoundedRoot by switching to pre-parsed RGB color lookup tables and a single opaque drawRoundedRect gradient pass; cached QColor stops on AnimatedButton and QPainterPath clips on LowCoreLoadingBar (throttled to 28ms + auto-stopped when hidden); replaced QSS qlineargradient on RGB QFrame#Card surfaces with pre-blended solid RGB-tinted fills; and updated _on_rgb_tick (110ms) to pause completely while Minecraft or a modal dialog is open and throttle 4x when unfocused.',
  },
  {
    id: 40,
    title: 'Removed Beta tag & upgraded taskbar icon to full-bleed assets/logo.png',
    files: 'ui/main_window.py · .github/workflows/build-clients.yml',
    details:
      'Removed the BETA header badge, "Beta" suffix from the window title and tray tooltip, and .beta from the Windows AppUserModelID; updated crop_transparent_padding to center tightly onto a full-bleed transparent square (v2 cache), expanded QIcon sizes up to 256px, enlarged header_logo to 70x70, added a native Win32 WM_SETICON/HICON override on window show so the taskbar shows the large full-bleed assets/logo.png immediately, and added a Pillow build step in build-clients.yml to regenerate full-bleed 512px logo.png and multi-res logo.ico from assets/logo.png for EXE and installer shortcuts.',
  },
  {
    id: 41,
    title: 'Automatic Full Optimization & one-time LowCore v1.3 Update Changelog',
    files: 'core/version.py · core/i18n.py · ui/main_window.py',
    details:
      'Bumped APP_VERSION to "1.3"; made Full Optimization automatic with no user prompt/toggle when creating instances, importing instances, switching launch profiles, or launching unoptimized instances in LaunchWorker (cached via .lowcore_auto_opt.json so repeat launches stay instant); defaulted launch_profile to fully_optimized; and replaced What\'s New titles/copy across all 10 languages with a one-time "LowCore v1.3 — Update Changelog" dialog (update_changelog_shown_v1_3).',
  },
  {
    id: 42,
    title: 'OS-specific GitHub release filtering in updater (Windows-only releases won\'t notify Linux)',
    files: 'core/updater.py',
    details:
      'Updated _pick_github_assets() and check_for_update() to require matching OS assets (Windows .exe/.zip vs Linux .zip/.AppImage/.deb/.tar.gz) before marking an update available, and added automatic fallback to the latest non-draft release containing matching OS assets when Latest only contains another OS\'s build.',
  },
  {
    id: 43,
    title: 'Content Browser hover full-description tooltip & clickable "Read more" Modrinth dialog',
    files: 'ui/main_window.py · core/i18n.py',
    details:
      'Added a fast 220ms HTML hover tooltip on ModItemCard displaying the mod title, author, and full untruncated description; added a clickable "Read more" button with QFontMetrics dynamic resize eliding right beside the card description (localized in all 10 languages); and built ModDescriptionDialog with ModDetailWorker (cached Modrinth /v2/project/{id} lookup), LowCoreLoadingBar, full markdown body viewer, and "Open on Modrinth ↗" link.',
  },
  {
    id: 44,
    title: 'Full updater hardening (Nuitka detection, streaming MB progress, robocopy retries, clean notes & Later-on-exit swap)',
    files: 'core/updater.py · ui/main_window.py',
    details:
      'Replaced sys.frozen-only checks with _is_compiled_binary() so Nuitka binaries never fall back to github_tree_delta source patching; added 128KB chunked streaming downloads with live MB progress and 300s read timeout for 70MB+ update packages; upgraded Windows post-exit swap to exact PID matching + retry cap + robocopy /R:5 /W:1 + --no-relaunch so clicking Later applies silently on app quit; fixed Markdown release-note stripping; sorted OS-fallback releases by highest semantic version; and retained strong worker references against PyQt6 GC.',
  },
  {
    id: 45,
    title: 'Whole-launcher bug audit across all 24 Python files (13 modules hardened)',
    files: 'main.py · ui/main_window.py · core/optimization.py · core/full_optimizer.py · core/version_downloader.py · core/auth_service.py · core/discord_rpc.py · core/game_launcher.py · core/config.py · core/java_manager.py · core/horizon_bridge.py · core/avatar_service.py · core/modrinth_service.py',
    details:
      'Fixed HotSpot JVM startup crash when Multicore is OFF (-XX:CICompilerCount >= 2); fixed Vanilla-to-Fabric upgrade silently failing in full_optimizer.py; fixed sodium vs sodium-extra mod cache/jar prefix collisions; deduplicated SHA-1 asset downloads with thread-unique temp files in version_downloader.py; made Discord RPC non-blocking with auto-reconnect; added cancel_event + sip.isdeleted guards to Microsoft sign-in; fixed active_process stale PID/blocking Quit modal/false crash-log bugs; retained strong Python references on all QRunnable workers; fixed Qt mnemonic & escaping ("Terms of Service & Disclaimer") and Updates tab right-edge clipping; fixed Linux symlink & Nuitka icon/bundled lookup; and added thread-safe config saves, avatar image validation, Java pre-release parsing, and Horizon stdout FD cleanup.',
  },
];

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

export default function App() {
  const [activeTab, setActiveTab] = useState<'android' | 'mod' | 'files' | 'fixes' | 'install'>('android');
  const [selectedId, setSelectedId] = useState<string>(FIXED_FILES[0].id);
  const [fileContents, setFileContents] = useState<Record<string, string>>({});
  const [loadingId, setLoadingId] = useState<string | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const selectedFile = useMemo(
    () => FIXED_FILES.find((f) => f.id === selectedId) ?? FIXED_FILES[0],
    [selectedId]
  );

  useEffect(() => {
    if (fileContents[selectedFile.id] !== undefined) {
      setLoadError(null);
      return;
    }

    let cancelled = false;
    setLoadingId(selectedFile.id);
    setLoadError(null);

    fetch(selectedFile.downloadUrl)
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.text();
      })
      .then((text) => {
        if (!cancelled) {
          setFileContents((prev) => ({ ...prev, [selectedFile.id]: text }));
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setLoadError(err instanceof Error ? err.message : 'Unable to load file');
        }
      })
      .finally(() => {
        if (!cancelled) setLoadingId(null);
      });

    return () => {
      cancelled = true;
    };
  }, [selectedFile, fileContents]);

  const currentText = fileContents[selectedFile.id] ?? '';

  const filteredLines = useMemo(() => {
    if (!currentText) return [];
    const lines = currentText.split('\n');
    const q = searchQuery.trim().toLowerCase();
    if (!q) {
      return lines.map((line, index) => ({ num: index + 1, text: line }));
    }
    return lines
      .map((line, index) => ({ num: index + 1, text: line }))
      .filter((entry) => entry.text.toLowerCase().includes(q));
  }, [currentText, searchQuery]);

  const totalLineCount = useMemo(
    () => (currentText ? currentText.split('\n').length : 0),
    [currentText]
  );

  async function handleCopyFile() {
    if (!currentText) return;
    try {
      await navigator.clipboard.writeText(currentText);
      setCopiedId(selectedFile.id);
      window.setTimeout(() => setCopiedId(null), 1800);
    } catch {
      // Clipboard blocked in restricted contexts; Download button remains available.
    }
  }

  return (
    <div className="min-h-screen bg-[#111214] text-[#F1F3F5] flex flex-col">
      {/* Top Navigation Bar */}
      <header className="border-b border-[#26282E] bg-[#16171A] px-6 py-3.5">
        <div className="max-w-[1360px] mx-auto flex items-center justify-between gap-8">
          <span className="text-base font-bold tracking-tight text-white whitespace-nowrap shrink-0">
            LowCore Client
          </span>

          <nav className="flex items-center gap-6 text-sm font-medium">
            <button
              type="button"
              onClick={() => setActiveTab('android')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'android'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Android APK
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('mod')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'mod'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Fabric Mod (1.21.1–26.3)
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('files')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'files'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Fixed Files
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('fixes')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'fixes'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Resolved Issues
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('install')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'install'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Install Guide
            </button>
          </nav>

          <div className="flex items-center gap-2 shrink-0 flex-wrap justify-end">
            <a
              href="/downloads/lowcore-multiversion-1.21.1-to-26.3.zip"
              download="lowcore-multiversion-1.21.1-to-26.3.zip"
              className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg bg-[#FF8822] hover:bg-[#FF9940] text-[#111214] text-xs font-bold whitespace-nowrap shrink-0 transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF8822]"
            >
              <FolderArchive className="w-4 h-4" />
              <span>Multi-Version 1.21.1–26.3 (.zip)</span>
            </a>
            <a
              href="/downloads/lowcore-1.21.11-upgraded.zip"
              download="lowcore-1.21.11-upgraded.zip"
              className="inline-flex items-center gap-2 px-3 py-2 rounded-lg border border-[#2C2F37] bg-[#1E2026] hover:border-[#FF8822] text-white text-xs font-semibold whitespace-nowrap shrink-0 transition-colors"
            >
              <FolderArchive className="w-4 h-4 text-[#FF8822]" />
              <span>1.21.11 Only (.zip)</span>
            </a>
            <a
              href="/downloads/lowcore_fixed.zip"
              download="lowcore_fixed.zip"
              className="inline-flex items-center gap-2 px-3 py-2 rounded-lg border border-[#2C2F37] bg-[#1E2026] hover:border-[#FF8822] text-white text-xs font-semibold whitespace-nowrap shrink-0 transition-colors"
            >
              <FolderArchive className="w-4 h-4 text-[#9BA1AE]" />
              <span>Launcher (.zip)</span>
            </a>
            <a
              href="/downloads/lowcore_linux_kit.zip"
              download="lowcore_linux_kit.zip"
              className="inline-flex items-center gap-2 px-3 py-2 rounded-lg border border-[#2C2F37] bg-[#1E2026] hover:border-[#FF8822] text-white text-xs font-semibold whitespace-nowrap shrink-0 transition-colors"
            >
              <FolderArchive className="w-4 h-4 text-[#9BA1AE]" />
              <span>Linux Kit (.zip)</span>
            </a>
            <a
              href="/downloads/lowcore-android-kit.zip"
              download="lowcore-android-kit.zip"
              className="inline-flex items-center gap-2 px-3 py-2 rounded-lg border border-[#FF8822]/60 bg-[#1E2026] hover:border-[#FF8822] text-white text-xs font-semibold whitespace-nowrap shrink-0 transition-colors"
            >
              <Smartphone className="w-4 h-4 text-[#FF8822]" />
              <span>Android APK Kit (.zip)</span>
            </a>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="flex-1 max-w-[1360px] w-full mx-auto px-6 py-6">
        {activeTab === 'android' && (
          <div className="space-y-5">
            <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-6 flex flex-wrap items-center justify-between gap-4">
              <div>
                <h1 className="text-lg font-bold text-white">
                  LowCore Client for Android (v1.3.2 — Native Kotlin + Compose + NDK APK)
                </h1>
                <p className="mt-1 text-sm text-[#9BA1AE] max-w-2xl">
                  Full desktop LowCore launcher parity engineered for Android 8.0+ (ARM64 / ARMv7 / x86_64): isolated Fabric instances (1.21.1–26.3), Microsoft &amp; Offline login, Modrinth browser, Automatic Full Optimization, all 16 Free + Pro themes, Pro code activation, authentic LauncherGuard HMAC handshake, in-app APK updater, and customizable on-screen touch controls.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2.5 shrink-0">
                <a
                  href="/downloads/lowcore-android-kit.zip"
                  download="lowcore-android-kit.zip"
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-[#FF8822] hover:bg-[#FF9940] text-[#111214] text-sm font-bold whitespace-nowrap shrink-0 transition-colors"
                >
                  <Download className="w-4 h-4" />
                  <span>Download Android APK Kit (.zip)</span>
                </a>
              </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">Full Desktop Feature Parity</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li><strong className="text-white">Accounts &amp; Security:</strong> Microsoft Device-Code OAuth (XBL → XSTS → MC Profile) + Offline login, plus exact desktop HMAC-SHA256 <code className="text-[#FF8822]">LauncherGuard</code> handshake so official <code className="text-[#FF8822]">lowcore.jar</code> unlocks Free &amp; Pro perks cleanly.</li>
                  <li><strong className="text-white">Optimization &amp; Modding:</strong> Automatic Full Optimization (mobile-GPU safe 31-mod stack), Modrinth Browser with recursive SHA-1 dependency downloads, isolated instances, and 1-Click Pro Modpack Kits.</li>
                  <li><strong className="text-white">Themes, Pro &amp; Updates:</strong> All 16 Free + Pro themes, all 50 SHA-256 Pro license hashes, Hardware Auto-Tuner, live Minecraft Server Pinger, and in-app GitHub Releases <code className="text-[#FF8822]">.apk</code> updater.</li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">Native Game Surface &amp; Touch HUD</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li><strong className="text-white">Isolated :game Process &amp; JNI Bridge:</strong> Native C/NDK bridge (<code className="text-[#FF8822]">liblowcore_jni.so</code>) loads <code className="text-[#FF8822]">libjvm.so</code>, binds <code className="text-[#FF8822]">ANativeWindow</code>, and streams live stdout/stderr directly into the Console.</li>
                  <li><strong className="text-white">Renderer &amp; Resolution Scaling:</strong> Switch between <code className="text-[#FF8822]">MobileGLues</code>, <code className="text-[#FF8822]">GL4ES</code>, and <code className="text-[#FF8822]">Zink</code> plus 50–100% render resolution scale and G1GC/ZGC flags.</li>
                  <li><strong className="text-white">Dedicated LowCore Touch Keys:</strong> Customizable opacity overlay with WASD, Jump, Sneak, Sprint, Attack/Use, Hotbar 1–9, F5, Chat, <strong className="text-white">RShift (LowCore Mod Menu)</strong>, and <strong className="text-white">RCtrl (HUD Editor)</strong>.</li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">Build APK (1-Click) &amp; First-Run Setup</h2>
                <ol className="space-y-1.5 text-xs text-[#C7CCD6] list-decimal list-inside">
                  <li>
                    <strong className="text-white">Compile <code className="text-[#FF8822]">LowCoreClient-Android.apk</code>:</strong> Extract <code className="text-[#FF8822]">lowcore-android-kit.zip</code> into your GitHub repo (or push <code className="text-[#FF8822]">lowcore_android/</code> + <code className="text-[#FF8822]">.github/workflows/build-android.yml</code>), open <strong className="text-white">Actions</strong>, and run <strong className="text-white">Build LowCore Android APK</strong>. It automatically compiles all 8 bundled <code className="text-[#FF8822]">lowcore-mc*.jar</code> mods and builds the APK (and attaches it to <code className="text-[#FF8822]">v*</code> GitHub Releases).
                  </li>
                  <li>
                    <strong className="text-white">Install Android JRE 21 (1-time):</strong> On your phone, open <strong className="text-white">Settings → Java Runtime Manager</strong> and import an ARM64 OpenJDK 21 <code className="text-[#FF8822]">.tar.xz</code> runtime (such as <code className="text-[#FF8822]">jre21-arm64.tar.xz</code> from <code className="text-[#FF8822]">PojavLauncherTeam/android-openjdk-build-multiarch</code>), then tap <strong className="text-white">LAUNCH</strong>.
                  </li>
                </ol>
              </div>
            </div>
          </div>
        )}
        {activeTab === 'mod' && (
          <div className="space-y-5">
            <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-6 flex flex-wrap items-center justify-between gap-4">
              <div>
                <h1 className="text-lg font-bold text-white">
                  LowCore 2.0 — Multi-Version Fabric Mod (1.21.1 – 26.3)
                </h1>
                <p className="mt-1 text-sm text-[#9BA1AE] max-w-2xl">
                  Unified multi-version Gradle project supporting Minecraft 1.21.1 through 26.3 (Yarn Java 21 adapters for 1.21.x + official unobfuscated Mojang mappings Java 25 source set for 26.1.2–26.3), with crisp text rendering, fullscreen DPI normalization, and GPU-textured logo.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2.5 shrink-0">
                <a
                  href="/downloads/lowcore-multiversion-1.21.1-to-26.3.zip"
                  download="lowcore-multiversion-1.21.1-to-26.3.zip"
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-[#FF8822] hover:bg-[#FF9940] text-[#111214] text-sm font-bold whitespace-nowrap shrink-0 transition-colors"
                >
                  <Download className="w-4 h-4" />
                  <span>Multi-Version 1.21.1–26.3 (.zip)</span>
                </a>
                <a
                  href="/downloads/lowcore-1.21.11-upgraded.zip"
                  download="lowcore-1.21.11-upgraded.zip"
                  className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg border border-[#2C2F37] bg-[#1E2026] hover:border-[#FF8822] text-white text-sm font-semibold whitespace-nowrap shrink-0 transition-colors"
                >
                  <Download className="w-4 h-4 text-[#FF8822]" />
                  <span>1.21.11 Standalone (.zip)</span>
                </a>
              </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">Fixed Critical UI Bugs</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li>
                    <strong className="text-white">No More White Square Text:</strong> Moved <code className="text-[#FF8822]">Inter-Regular.ttf</code> &amp; <code className="text-[#FF8822]">Inter-Bold.ttf</code> into <code className="text-[#FF8822]">assets/lowcore/font/</code>, wired fallback to <code className="text-[#FF8822]">minecraft:default</code>, and added a <strong className="text-white">Font</strong> toggle in Themes.
                  </li>
                  <li>
                    <strong className="text-white">Fullscreen Scaling Fixed:</strong> Normalized ClickGUI scaling relative to viewport dimensions so fullscreen windows never blow up or clip, plus a <strong className="text-white">Scale</strong> preset toggle in Themes.
                  </li>
                  <li>
                    <strong className="text-white">Crisp 500×500 Logo &amp; 28 Vector PNG Icons:</strong> Replaced all blocky pixel-loop graphics with smooth 64×64 anti-aliased vector PNG icons that dynamically tint to match every theme&apos;s accent &amp; muted colors.
                  </li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">FPS Engine &amp; Pro Perks (100% Anti-Leak)</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li><strong className="text-white">Free Forever Core FPS Engine:</strong> FastMath LUT, entity/item/block-entity culling, pre-alloc particle culling, Multi-Core engine &amp; Local PNG/GIF Capes.</li>
                  <li><strong className="text-white">Single-JAR Anti-Leak Verification:</strong> One unified obfuscated <code className="text-[#FF8822]">.jar</code> per version verifies HMAC <code className="text-[#FF8822]">ts:nonce:tier:user</code> from LowCore Client.</li>
                  <li><strong className="text-white">Unlocked Pro Mod &amp; Launcher Suite:</strong> 4 Pro Themes + Chroma RGB, <code className="text-[#FF8822]">LC1:</code> Profile Share Codes, URL Capes, Totem Pop Counter, Crystal Supply HUD, Pro Star NameTag, Hardware Auto-Tuner &amp; 1-Click Kits.</li>
                  <li><strong className="text-white">Launcher Sodium Auto-Pairing:</strong> Pairs version-matched Sodium &amp; Fabric API per MC version (<code className="text-[#FF8822]">1.21.1–26.3</code>) + bundled LowCore mod.</li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">Supported Versions &amp; .jar Build</h2>
                <p className="text-xs text-[#9BA1AE]">
                  Targets: <code className="text-[#FF8822]">1.21.1</code> · <code className="text-[#FF8822]">1.21.4</code> · <code className="text-[#FF8822]">1.21.5</code> · <code className="text-[#FF8822]">1.21.8</code> · <code className="text-[#FF8822]">1.21.11</code> · <code className="text-[#FF8822]">26.1.2</code> · <code className="text-[#FF8822]">26.2</code> · <code className="text-[#FF8822]">26.3</code>
                </p>
                <ol className="space-y-1.5 text-xs text-[#C7CCD6] list-decimal list-inside">
                  <li>
                    <strong className="text-white">1-Click GitHub Actions:</strong> Extract <code className="text-[#FF8822]">lowcore-multiversion-1.21.1-to-26.3.zip</code>, push to GitHub, open <strong className="text-white">Actions</strong>, run <strong className="text-white">Build LowCore Multi-Version Jars</strong>, and download <code className="text-[#FF8822]">lowcore-all-versions-jars</code> (all 8 <code className="text-[#FF8822]">.jar</code>s).
                  </li>
                  <li>
                    <strong className="text-white">Local Gradle:</strong> Run <code className="px-1.5 py-0.5 rounded bg-[#111214] text-white">gradle build -PmcTarget=1.21.11</code> (JDK 21 for 1.21.x, JDK 25 for 26.x).
                  </li>
                </ol>
              </div>
            </div>
          </div>
        )}
        {activeTab === 'files' && (
          <div className="grid grid-cols-1 lg:grid-cols-[290px_1fr] gap-5 items-start">
            {/* Left File Sidebar */}
            <aside className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden">
              <div className="px-4 py-3 border-b border-[#26282E] flex items-center justify-between">
                <h2 className="text-xs font-semibold uppercase tracking-wider text-[#9BA1AE]">
                  Updated Modules
                </h2>
                <span className="text-xs font-mono tabular-nums text-[#9BA1AE]">
                  {FIXED_FILES.length} files
                </span>
              </div>

              <div className="divide-y divide-[#26282E]">
                {FIXED_FILES.map((file) => {
                  const isActive = file.id === selectedFile.id;
                  return (
                    <div
                      key={file.id}
                      className={`p-3.5 transition-colors ${
                        isActive ? 'bg-[#1F2127]' : 'hover:bg-[#1A1C21]'
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => {
                          setSelectedId(file.id);
                          setSearchQuery('');
                        }}
                        className="w-full text-left cursor-pointer"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="inline-flex items-center gap-2 font-mono text-xs font-semibold text-white truncate">
                            <FileCode2
                              className={`w-4 h-4 shrink-0 ${
                                isActive ? 'text-[#FF8822]' : 'text-[#9BA1AE]'
                              }`}
                            />
                            <span className="truncate">{file.path}</span>
                          </span>
                          <span className="text-[11px] font-mono tabular-nums text-[#9BA1AE] shrink-0">
                            {formatBytes(file.bytes)}
                          </span>
                        </div>
                        <p className="mt-1.5 text-xs text-[#9BA1AE] leading-relaxed">
                          {file.summary}
                        </p>
                      </button>

                      <div className="mt-2.5 flex items-center justify-end">
                        <a
                          href={file.downloadUrl}
                          download={file.filename}
                          className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-md border border-[#2C2F37] bg-[#111214] hover:border-[#FF8822] text-xs font-medium text-[#E2E5EB] hover:text-white whitespace-nowrap shrink-0 transition-colors"
                        >
                          <Download className="w-3.5 h-3.5" />
                          <span>Download {file.filename}</span>
                        </a>
                      </div>
                    </div>
                  );
                })}
              </div>
            </aside>

            {/* Right Source Code Viewer */}
            <section className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden flex flex-col min-w-0">
              <div className="px-4 py-3 border-b border-[#26282E] flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-3 min-w-0">
                  <span className="font-mono text-sm font-semibold text-white truncate">
                    {selectedFile.path}
                  </span>
                  <span className="text-xs text-[#9BA1AE] font-mono tabular-nums whitespace-nowrap shrink-0">
                    {totalLineCount > 0
                      ? `${totalLineCount.toLocaleString()} lines · ${formatBytes(selectedFile.bytes)}`
                      : formatBytes(selectedFile.bytes)}
                  </span>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  <div className="relative">
                    <Search className="w-3.5 h-3.5 text-[#9BA1AE] absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                    <input
                      type="text"
                      value={searchQuery}
                      onChange={(e) => setSearchQuery(e.target.value)}
                      placeholder="Filter lines..."
                      aria-label="Filter lines in file"
                      className="pl-8 pr-3 py-1.5 w-44 sm:w-56 rounded-lg bg-[#111214] border border-[#2C2F37] focus:border-[#FF8822] focus:outline-none text-xs text-white placeholder-[#6B7280]"
                    />
                  </div>

                  <button
                    type="button"
                    onClick={handleCopyFile}
                    disabled={!currentText}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-[#2C2F37] bg-[#111214] hover:border-[#424754] disabled:opacity-50 text-xs font-medium text-[#E2E5EB] whitespace-nowrap shrink-0 cursor-pointer transition-colors"
                  >
                    {copiedId === selectedFile.id ? (
                      <>
                        <Check className="w-3.5 h-3.5 text-emerald-400" />
                        <span>Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3.5 h-3.5" />
                        <span>Copy File</span>
                      </>
                    )}
                  </button>

                  <a
                    href={selectedFile.downloadUrl}
                    download={selectedFile.filename}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#23262E] hover:bg-[#2E323D] text-xs font-semibold text-white whitespace-nowrap shrink-0 transition-colors"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Download</span>
                  </a>
                </div>
              </div>

              <div className="bg-[#111214] h-[68vh] overflow-auto">
                {loadingId === selectedFile.id && (
                  <div className="p-6 text-xs font-mono text-[#9BA1AE]">
                    Loading {selectedFile.path}...
                  </div>
                )}

                {loadError && (
                  <div className="p-6 text-xs text-red-400">
                    Failed to load file preview ({loadError}). You can still use the Download buttons above.
                  </div>
                )}

                {!loadingId && !loadError && filteredLines.length === 0 && (
                  <div className="p-6 text-xs text-[#9BA1AE]">
                    No lines matched &ldquo;{searchQuery}&rdquo;.
                  </div>
                )}

                {!loadingId && !loadError && filteredLines.length > 0 && (
                  <table className="w-full border-collapse font-mono text-[12px] leading-5">
                    <tbody>
                      {filteredLines.slice(0, 2500).map((entry) => (
                        <tr key={entry.num} className="hover:bg-[#181A1F]">
                          <td className="select-none text-right pr-4 pl-4 py-0.5 text-[#5E6573] tabular-nums w-14 border-r border-[#1F2127] align-top">
                            {entry.num}
                          </td>
                          <td className="pl-4 pr-4 py-0.5 text-[#E4E7EC] whitespace-pre">
                            {entry.text || ' '}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}

                {filteredLines.length > 2500 && (
                  <div className="px-4 py-3 border-t border-[#26282E] text-xs text-[#9BA1AE] bg-[#16171A]">
                    Showing first 2,500 matching lines in browser preview. Use &ldquo;Filter lines...&rdquo;, &ldquo;Copy File&rdquo;, or &ldquo;Download&rdquo; for the full {totalLineCount.toLocaleString()}-line file.
                  </div>
                )}
              </div>
            </section>
          </div>
        )}

        {activeTab === 'fixes' && (
          <div className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden">
            <div className="px-5 py-4 border-b border-[#26282E] flex items-center justify-between">
              <h1 className="text-base font-semibold text-white">
                Resolved Issues &amp; Rebrand
              </h1>
              <span className="text-xs text-[#9BA1AE] font-mono tabular-nums">
                {RESOLVED_ISSUES.length} / {RESOLVED_ISSUES.length} completed
              </span>
            </div>
            <div className="divide-y divide-[#26282E]">
              {RESOLVED_ISSUES.map((issue) => (
                <div
                  key={issue.id}
                  className="px-5 py-4 grid grid-cols-1 md:grid-cols-[44px_260px_1fr] gap-3 items-start"
                >
                  <span className="font-mono text-xs font-semibold text-[#FF8822] tabular-nums">
                    {String(issue.id).padStart(2, '0')}.
                  </span>
                  <div>
                    <div className="text-sm font-semibold text-white">
                      {issue.title}
                    </div>
                    <div className="mt-1 font-mono text-xs text-[#9BA1AE]">
                      {issue.files}
                    </div>
                  </div>
                  <p className="text-sm text-[#C7CCD6] leading-relaxed">
                    {issue.details}
                  </p>
                </div>
              ))}
            </div>
          </div>
        )}

        {activeTab === 'install' && (
          <div className="max-w-3xl border border-[#26282E] bg-[#16171A] rounded-xl p-6 space-y-5">
            <h1 className="text-lg font-semibold text-white">
              How to Apply the Fixed Files
            </h1>
            <ol className="space-y-4 text-sm text-[#D1D5DB] leading-relaxed list-decimal list-inside">
              <li>
                Click <strong className="text-white">Launcher (.zip)</strong> in the top bar (or download the eleven <code className="text-[#FF8822]">.py</code> files individually from the Fixed Files tab).
              </li>
              <li>
                Extract and overwrite the eleven matching files inside your LowCore Client project folder:
                <ul className="mt-2 ml-5 space-y-1 font-mono text-xs text-[#FF8822] list-disc">
                  <li>ui/main_window.py</li>
                  <li>core/updater.py</li>
                  <li>core/license.py</li>
                  <li>core/optimization.py</li>
                  <li>core/game_launcher.py</li>
                  <li>core/i18n.py</li>
                  <li>core/version.py</li>
                  <li>core/avatar_service.py</li>
                  <li>core/instance_manager.py</li>
                  <li>core/theme_manager.py</li>
                  <li>core/discord_rpc.py</li>
                  <li>core/spotify_presence.py</li>
                  <li>core/full_optimizer.py</li>
                  <li>core/importer.py</li>
                </ul>
              </li>
              <li>
                <strong className="text-white">Optional (Cross-PC 1-Use Codes):</strong> To prevent friends on different PCs from reusing the same <code className="text-[#FF8822]">LCX-</code> code, create a free Firebase Firestore project, set <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">FIREBASE_PROJECT_ID</code> inside <code className="text-[#FF8822]">core/license.py</code>, and paste the 1-use Firestore rule (<code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">allow create: if !exists(...)</code>; no update/delete). Same-PC 1-use blocking works automatically offline too.
              </li>
              <li>
                Drop your built LowCore mod jars into your existing <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">bundled/</code> folder (either <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">lowcore-mc&lt;ver&gt;-2.0.0.jar</code> from GitHub Actions or <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">LowCore-1_21_11.jar</code>), place your screenshot at <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">assets/rshift.png</code> for the first-launch What&apos;s New modal, keep all other files unchanged, and launch with <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">python main.py</code>.
              </li>
              <li>
                <strong className="text-white">Linux Build Kit (all-in-one):</strong> Download <code className="text-[#FF8822]">Linux Kit (.zip)</code> from the header — it bundles <code className="text-[#FF8822]">install.sh</code>, <code className="text-[#FF8822]">.github/workflows/build-linux.yml</code>, and all 15 updated v1.3 launcher files (<code className="text-[#FF8822]">ui/</code>, <code className="text-[#FF8822]">core/</code>, <code className="text-[#FF8822]">assets/rshift.png</code>). Extract into your launcher repo root so GitHub Actions builds <code className="text-[#FF8822]">LowCoreClient-Linux.zip</code> automatically on tag pushes (or workflow dispatch).
              </li>
            </ol>
          </div>
        )}
      </main>
    </div>
  );
}
