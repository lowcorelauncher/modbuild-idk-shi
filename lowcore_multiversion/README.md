# LowCore Multi-Version Fabric Mod (MC 1.21.1 – 26.3)

LowCore is a client-side performance optimization, HUD, PvP telemetry, theme, and cosmetic mod built for Fabric across **Minecraft 1.21.1 through 26.3**.

## Supported Minecraft Targets

| Target `-PmcTarget` | Covered Versions | Mappings | Java |
|---|---|---|---|
| `1.21.1` | 1.21 – 1.21.1 | Yarn (obfuscated) | 21 |
| `1.21.4` | 1.21.4 | Yarn (obfuscated) | 21 |
| `1.21.5` | 1.21.5 | Yarn (obfuscated) | 21 |
| `1.21.8` | 1.21.6 – 1.21.8 | Yarn (obfuscated) | 21 |
| `1.21.11` | 1.21.9 – 1.21.11 | Yarn (obfuscated) | 21 |
| `26.1.2` | 26.1.2 | Official Mojang (unobfuscated) | 25 |
| `26.2` | 26.2 | Official Mojang (unobfuscated) | 25 |
| `26.3` | 26.3 | Official Mojang (unobfuscated) | 25 |

---

## Option 1: Build All `.jar` Files Automatically on GitHub (No Terminal Required)

1. Create a new repository on GitHub and upload the contents of this folder (including `.github/workflows/build.yml`).
2. Open the **Actions** tab and run **Build LowCore (.jar) for MC 1.21.1 – 26.3**.
3. Wait ~2 minutes for the matrix to finish, then scroll down to **Artifacts** and download **`lowcore-all-versions-jars`** (or pick your exact `lowcore-mcX.X.X` artifact).
4. Drop the `.jar` matching your Minecraft version + Fabric API `.jar` into your `.minecraft/mods` folder (or Modrinth / Prism / CurseForge launcher).

---

## Option 2: Build Locally with Gradle

Requires **JDK 21** (for `1.21.x`), **JDK 25** (for `26.x`), and **Gradle 9.8+**:

```bash
# Build for 1.21.11 (default)
gradle build -PmcTarget=1.21.11

# Build for 1.21.1
gradle build -PmcTarget=1.21.1

# Build for 26.3 (JDK 25)
gradle build -PmcTarget=26.3
```

Compiled `.jar` files appear in `build/libs/` (`-sources.jar` is excluded from game mods; use `lowcore-mc<ver>-2.0.0+mc<ver>.jar`).

---

## Controls & Fixes Included

- **Right Shift** — Open LowCore ClickGUI
- **Right Control** — Open HUD Layout Editor
- **Custom Fonts & Fallback** — Inter TTFs packaged under `assets/lowcore/font/` with automatic fallback to `minecraft:default`, plus an instant **Font: Inter Sans / Minecraft** switch inside the **Themes** tab.
- **Fullscreen Scaling** — Adaptive framebuffer DPI scaling keeps the ClickGUI crisp and properly sized in fullscreen, bordered, or scaled windows, plus a **Scale: Auto / Compact / 1.0x / Large** toggle in **Themes**.
- **High-Res Logo** — Uses GPU-uploaded bilinear mipmaps from the `500x500` transparent logo asset.
