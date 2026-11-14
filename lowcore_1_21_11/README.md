# LowCore 2.0 (Fabric 1.21.11)

Upgraded, self-contained Fabric 1.21.11 client mod with full optimization engine, audited & fixed modules, and redesigned glass UI.

## What Was Upgraded & Fixed
- **Optimization Engine (`OptimizationEngine`)**:
  - **FPS Booster** *(on by default)*: Compact 16 KB L1-cached 4096-entry `FastMath` sin/cos lookup table (`MathHelperMixin`), entity distance + frustum culling (`EntityRendererMixin`, preserves players/bosses/named/glowing entities), burst particle throttling (`ParticleManagerMixin`), vignette overdraw skip (`InGameHudMixin`), and automatic unfocused background FPS limiting (`InactivityFpsLimiterMixin`).
  - **Fast Render & Fog** *(on by default)*: Entity shadow suppression + optional world distance fog removal (`FogRendererMixin`).
  - **Memory Optimizer** *(on by default)*: Cooldown-guarded JVM heap pressure monitor with manual one-click trim button.
  - **1-Click `Max FPS` Preset** button in the top menu bar.
- **Redesigned Glass UI & HUD**:
  - Clean glass panels, left accent stripes on HUD cards, search bar, favorites pinning, live FPS badge, animated toggle switches, inline Auto Text macro editor, inline Waypoints list, HSV + Alpha color picker, 14 themes, animated local PNG/GIF cape preview & drag-and-drop import, and snap-to-grid HUD Layout Editor.
- **Fixed / Working Modules (30 total)**:
  - Scoreboard HUD (1.21.11 `ScoreboardDisplaySlot.SIDEBAR`), Hitbox (native `EntityRenderDispatcher.setRenderHitboxes`), Auto Text (`sendChatCommand` / `sendChatMessage`), Zoom (scroll-wheel adjustment + smooth lerp), Fullbright (`LightmapTextureManager` + gamma clamp), Custom Crosshair, Waypoints, NameTag Badge, No Hurt Cam, View Bobbing, Target HUD, Combo/Reach, Keystrokes, CPS, Armor Status/Bar, Coordinates, Compass, Ping, Memory, Potion Effects, Death Info, Screenshot Utility, Chat Filter, Time Changer, Auto Sprint.

## Building the `.jar`

### Option A: Build Automatically on GitHub (No Local Java Needed)
1. Push this folder to a GitHub repository.
2. Open the **Actions** tab and run the **Build LowCore 1.21.11 Jar** workflow (`.github/workflows/build.yml`).
3. Download the compiled `lowcore-mc1.21.11-jar` artifact and drop the non-`-sources` `.jar` into `.minecraft/mods/` alongside **Fabric API** for `1.21.11`.

### Option B: Build Locally
Requires **JDK 21** and **Gradle 9.8.2**:
```bash
gradle build
```
Output jar: `build/libs/lowcore-2.0.0.jar` (skip `-sources.jar`).
