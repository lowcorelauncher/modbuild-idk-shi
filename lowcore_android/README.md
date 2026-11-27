# LowCore Client — Android (APK)

Native Kotlin + Jetpack Compose + NDK Android port of **LowCore Client v1.3.3** with full desktop launcher feature parity.

## Included Features
- **Accounts:** Microsoft Java Edition OAuth (Device Code -> Xbox Live -> XSTS -> Minecraft Profile + token refresh) and Offline accounts with skin head avatars.
- **Instances & Mod Manager:** Isolated instances supporting all 8 LowCore Fabric versions (`1.21.1`, `1.21.4`, `1.21.5`, `1.21.8`, `1.21.11`, `26.1.2`, `26.2`, `26.3`) + automatic bundled `lowcore-mc*.jar` injection, enable/disable toggle, and mod deletion.
- **Full Optimization Engine:** Mobile-GPU-safe Full Optimization catalog (Fabric API, Sodium, Lithium, FerriteCore, EntityCulling, MoreCulling, BadOptimizations, Krypton, etc.), duplicate detection via `fabric.mod.json`, and auto-tuned FPS configs (`sodium-options.json`, `entityculling.json`, `badoptimizations.txt`, `options.txt`, `config/lowcore/config.json`).
- **Modrinth Content Browser:** Search Mods, Resource Packs, and Shaders filtered by active instance version/loader with full project description modal and 1-click SHA-1 verified recursive dependency installs.
- **Premium / Pro Tier:** Exact 50 SHA-256 access code hashes (`LCX-XXXXX-XXXXX-XXXXX`, 1-use ledger + optional Firebase/HTTPS online claiming), Hardware Auto-Tuner & Multicore Optimizer, Direct Server Quick-Launch with live Java Edition Server List Ping (SLP), 1-Click Pro Modpack Kits, and 16 Free + Pro themes.
- **Native Android Java Runtime (`lowcore_jni.c`) & Touch Controls:**
  - Exact byte-for-byte **LauncherGuard HMAC-SHA256** launch handshake (`LOWCORE_LAUNCH_*` env + `-Dlowcore.launch.*` JVM props) so official `lowcore.jar` runs in Free & Pro mode.
  - Fullscreen landscape `GameActivity` with virtual touch controls (`WASD`, Jump, Sneak, Sprint, Attack, Use, Hotbar 1–9, Inventory, F5, Chat, **RShift LowCore Mod Menu**, **RCtrl HUD Editor**, Esc, and Live Log overlay).
  - Settings -> **Java Runtime Manager** to import an Android ARM64 OpenJDK 21 runtime (`.tar.xz` or `.zip`) and pick OpenGL ES renderer (`MobileGLues` / `GL4ES` / `Zink`).
- **In-App APK Auto-Updater:** Checks `lowcorelauncher/LowCore-Launcher-WEBSITE-/releases/latest` for `.apk` assets and launches Android's package installer via `FileProvider`.

## Building `LowCoreClient-Android.apk`
### Option 1 — GitHub Actions (Recommended, Zero Local Setup)
1. Push `lowcore_android/` and `.github/workflows/build-android.yml` to your GitHub repo.
2. Go to **Actions -> Build LowCore Client (Android APK) -> Run workflow**.
3. Download **`LowCoreClient-Android.apk`** from the workflow Artifacts (or push tag `v1.3.3` to attach it directly to your GitHub Release).

### Option 2 — Local Build (Android Studio / CLI)
Requires JDK 17, Android SDK 35, NDK `26.3.11579264`, CMake `3.22.1`, and Gradle 8.9:
```bash
cd lowcore_android
gradle assembleRelease --no-daemon
```
Output APK: `app/build/outputs/apk/release/app-release.apk`
