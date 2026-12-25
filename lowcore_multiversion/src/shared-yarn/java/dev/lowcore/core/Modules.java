package dev.lowcore.core;

import dev.lowcore.gui.GuiUtil;
import dev.lowcore.replay.ReplayEngine;
import dev.lowcore.replay.VideoScreenCapture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class Modules {
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final Item[] COOLDOWN_ITEMS = {
            Items.ENDER_PEARL, Items.WIND_CHARGE, Items.CHORUS_FRUIT, Items.SHIELD, Items.GOLDEN_APPLE
    };
    private static final String[] COOLDOWN_LABELS = {
            "Pearl", "Wind Charge", "Chorus", "Shield", "Gapple"
    };

    private static double savedGamma = Double.NaN;
    private static boolean sneakLatchPrev = false;
    private static Method cachedCooldownStackMethod;
    private static Method cachedCooldownItemMethod;
    private static boolean cooldownMethodsResolved;

    private Modules() {
    }

    public static void registerAll() {
        registerPerformance();
        registerVisuals();
        registerHud();
        registerCombat();
        registerUtility();
    }

    private static Module make(String id, String name, String desc, Category category, boolean enabled) {
        Module m = new Module(id, name, desc, category);
        m.enabled = enabled;
        return ModuleManager.register(m);
    }

    private static Module hud(Module m, int w, int h, Module.Anchor anchor, int x, int y) {
        return m.hud(w, h, anchor, x, y);
    }

    // -------------------------------------------------------------------------
    // PERFORMANCE / OPTIMIZE
    // -------------------------------------------------------------------------
    private static void registerPerformance() {
        Module fpsBoost = make("fps_booster", "FPS Booster",
                "Core FPS engine: L1 FastMath LUT, entity/item/block-entity culling, particle caps, menu/background FPS limits.",
                Category.PERFORMANCE, true);
        fpsBoost.add(Setting.bool("fastMath", "FastMath LUT", true)
                .describe("Replaces heavy sin/cos lookup with a compact 16 KB L1-cached table."));
        fpsBoost.add(Setting.bool("entityCulling", "Entity Culling", true)
                .describe("Skips rendering distant or out-of-frustum non-player entities."));
        fpsBoost.add(Setting.number("entityDistance", "Entity render distance", 48, 16, 128, 4));
        fpsBoost.add(Setting.bool("itemCulling", "Item & Decor Culling", true)
                .describe("Aggressively culls dropped items, XP orbs, item frames and armor stands at shorter range."));
        fpsBoost.add(Setting.number("itemDistance", "Item cull distance", 20, 8, 64, 4));
        fpsBoost.add(Setting.number("maxItems", "Max rendered drops", 64, 16, 256, 8)
                .describe("Caps simultaneously rendered dropped items per frame to prevent farm/loot pile lag."));
        fpsBoost.add(Setting.bool("blockEntityCulling", "Block Entity Culling", true)
                .describe("Skips rendering distant chests, signs, banners, beds and skulls (beacons kept visible)."));
        fpsBoost.add(Setting.number("blockEntityDistance", "Block entity distance", 36, 12, 96, 4));
        fpsBoost.add(Setting.bool("particleLimit", "Particle Limiter", true)
                .describe("Caps active world particles to stop explosion/rain FPS drops."));
        fpsBoost.add(Setting.number("maxParticles", "Max particles", 600, 100, 3000, 100));
        fpsBoost.add(Setting.bool("particleDistanceCull", "Particle Distance Cull", true)
                .describe("Cancels particle creation beyond range before allocation."));
        fpsBoost.add(Setting.number("particleDistance", "Particle distance", 28, 8, 64, 4));
        fpsBoost.add(Setting.bool("ambientParticleCull", "Cull Ambient Particles", true)
                .describe("Drops decorative smoke, spore, rain splash, and portal spam while keeping combat & crit particles."));
        fpsBoost.add(Setting.bool("skipVignette", "Skip Vignette Overlay", true)
                .describe("Removes dark screen-edge vignette texture overdraw."));
        fpsBoost.add(Setting.bool("unfocusedCap", "Unfocused FPS Limit", true)
                .describe("Lowers framerate cleanly when alt-tabbed to save GPU/CPU."));
        fpsBoost.add(Setting.number("unfocusedFps", "Background FPS", 15, 5, 60, 5));
        fpsBoost.add(Setting.bool("menuFpsCap", "Menu FPS Limiter", true)
                .describe("Caps title-screen FPS when no world is loaded to cut idle GPU load."));
        fpsBoost.add(Setting.number("menuFps", "Menu FPS cap", 60, 15, 120, 5));

        Module renderOpt = make("render_optimizer", "Fast Render & Fog",
                "Removes heavy fog passes, costly entity shadows, distant sign text, and optional animated texture ticks.",
                Category.PERFORMANCE, true);
        renderOpt.add(Setting.bool("noFog", "Disable World Fog", false)
                .describe("Skips fog shader calculations for cleaner visibility and faster frames."));
        renderOpt.add(Setting.bool("disableShadows", "Disable Entity Shadows", true)
                .describe("Keeps ground shadow blobs off on entities for extra FPS in crowds."));
        renderOpt.add(Setting.bool("signCulling", "Sign Distance Culling", true)
                .describe("Skips rendering distant sign & hanging-sign text beyond readable range."));
        renderOpt.add(Setting.number("signDistance", "Sign render distance", 22, 6, 48, 2));
        renderOpt.add(Setting.bool("skipAnimatedTextures", "Pause Animated Textures", false)
                .describe("Skips animated block & fluid texture uploads every tick for lower-end GPUs."));

        Module chunkOpt = make("chunk_optimizer", "Chunk & World Boost",
                "3D wall-occlusion raycasting, lightmap caching, behind-camera culling, half-rate textures, and fast biome blend.",
                Category.PERFORMANCE, true);
        chunkOpt.add(Setting.bool("behindCamCull", "Behind-Camera Cone Cull", true)
                .describe("Skips distant non-player entities and block entities completely behind your camera view."));
        chunkOpt.add(Setting.bool("wallOcclusion", "Wall Occlusion Culling", false)
                .describe("Optional budget-capped 3D raycast that hides distant mobs/chests behind solid walls (auto-paused in combat)."));
        chunkOpt.add(Setting.bool("lightmapCache", "Lightmap Update Cache", true)
                .describe("Skips redundant GPU lightmap texture uploads when sky/ambient light hasn't changed."));
        chunkOpt.add(Setting.bool("halfRateTextures", "Half-Rate Texture Ticks", true)
                .describe("Updates animated block and fluid atlases every other tick to cut GPU upload stalls."));
        chunkOpt.add(Setting.bool("hideWeather", "Suppress Weather Overdraw", false)
                .describe("Clears rain/thunder shaders client-side to eliminate storm FPS drops."));
        chunkOpt.add(Setting.bool("noShadows", "Force Entity Shadows Off", true)
                .describe("Synchronizes Minecraft's native entityShadows setting off."));
        chunkOpt.add(Setting.bool("lowBiomeBlend", "Fast Biome Blend", true)
                .describe("Reduces biome color blending radius during chunk rebuilds for faster chunk loads."));

        Module framePacer = make("frame_pacer", "Adaptive Frame Pacer",
                "PRO: Monitors real-time frametimes and dynamically tightens cull budgets during heavy PvP or chunk spikes.",
                Category.PERFORMANCE, false).premium();
        framePacer.add(Setting.number("targetFps", "Target FPS floor", 120, 60, 360, 15)
                .describe("Dynamically trims cull distances whenever FPS dips below this floor."));
        framePacer.add(Setting.number("minScale", "Min cull scale (%)", 55, 45, 95, 5)
                .describe("Lowest dynamic distance multiplier allowed under severe frame pressure."));

        Module memOpt = make("memory_optimizer", "Memory Optimizer",
                "Monitors heap pressure and clears LowCore caches without triggering GC freezes.",
                Category.PERFORMANCE, false);
        memOpt.add(Setting.number("threshold", "Trim threshold (%)", 86, 70, 95, 2));
        memOpt.add(Setting.number("cooldownSec", "Min cooldown (sec)", 30, 15, 120, 5));
        memOpt.add(Setting.action("trimNow", "Trim memory now").onChange(s -> System.gc()));

        Module multiCore = make("multi_core", "Multi-Core Engine",
                "Scales LowCore background worker threads across CPU cores for smooth HD capes, textures, and async tasks.",
                Category.PERFORMANCE, true);
        multiCore.add(Setting.number("threads", "Worker threads (0=Auto)", 0, 0, 16, 1)
                .describe("0 automatically uses available CPU cores minus 1."));
        multiCore.add(Setting.bool("asyncCosmetics", "Async HD Capes & Textures", true)
                .describe("Prepares HD cape and animated GIF frames on worker threads to avoid frame drops."));
    }

    // -------------------------------------------------------------------------
    // VISUALS
    // -------------------------------------------------------------------------
    private static void registerVisuals() {
        Module time = make("time_changer", "Time Changer",
                "Client-side time of day, independent of the server.",
                Category.VISUALS, false);
        Setting timeMode = time.add(Setting.mode("mode", "Time", 0,
                "Day", "Noon", "Sunset", "Night", "Midnight", "Custom"));
        time.add(Setting.number("custom", "Custom time", 6000, 0, 24000, 100)
                .visibleWhen(() -> timeMode.getInt() == 5)
                .describe("Tick value used when Time is set to Custom."));

        Module weather = make("no_weather", "Weather Changer",
                "Overrides client-side weather for clean visibility and steady frametimes.",
                Category.VISUALS, false);
        weather.add(Setting.mode("mode", "Weather", 0, "Clear", "Rain", "Thunder"));

        Module overlays = make("clear_overlays", "Clear Overlays",
                "Removes obstructive screen overlays like Nether portals, pumpkins, and spyglass rims.",
                Category.VISUALS, false);
        overlays.add(Setting.bool("portal", "Hide Portal Swirl", true));
        overlays.add(Setting.bool("spyglass", "Hide Spyglass Rim", true));
        overlays.add(Setting.bool("pumpkin", "Hide Pumpkin & Freeze Blur", true));

        Module staticFov = make("static_fov", "Static FOV",
                "Eliminates jarring sprint, speed potion, and bow FOV warping for consistent aim.",
                Category.VISUALS, false);
        staticFov.add(Setting.number("scale", "FOV effect scale (%)", 0, 0, 100, 5));

        Module zoom = make("zoom", "Zoom",
                "Hold to zoom with smooth interpolation and scroll wheel fine-tuning.",
                Category.VISUALS, false).key(GLFW.GLFW_KEY_V);
        zoom.momentary = true;
        zoom.add(Setting.number("level", "Zoom level", 4.0, 1.5, 16.0, 0.5)
                .describe("Target zoom multiplier. Scroll while zooming to adjust live."));
        zoom.add(Setting.bool("smooth", "Smooth animation", true));
        zoom.add(Setting.bool("scroll", "Scroll to adjust", true));

        Module fullbright = make("fullbright", "Fullbright",
                "Brightens caves and dark areas smoothly without potions.",
                Category.VISUALS, false);
        fullbright.add(Setting.number("strength", "Brightness", 1.0, 0.2, 1.0, 0.05));
        fullbright.onEnable(() -> applyGamma(fullbright));
        fullbright.onDisable(Modules::restoreGamma);
        fullbright.tick(client -> applyGamma(fullbright));

        Module hurtCam = make("no_hurt_cam", "No Hurt Cam",
                "Reduces or removes camera shake when taking damage.",
                Category.VISUALS, false);
        hurtCam.add(Setting.number("intensity", "Shake intensity (%)", 0, 0, 100, 5));

        Module bob = make("view_bobbing_mod", "View Bobbing",
                "Controls camera walk-bobbing intensity independently of vanilla settings.",
                Category.VISUALS, false);
        bob.add(Setting.number("intensity", "Bobbing (%)", 0, 0, 100, 5));

        Module nametag = make("nametag_prefix", "LowCore Tag",
                "Displays the LowCore icon (and Golden PRO emblem) next to LowCore players' nametags, Tab list, and menus.",
                Category.VISUALS, true);
        nametag.add(Setting.mode("iconStyle", "Icon Style", 0,
                "Auto (Gold PRO)", "Classic White", "Crimson", "Chroma [PRO]", "Text Tag"));
        nametag.add(Setting.bool("showNametag", "Show LowCore Nametag", true)
                .describe("Completely hides or shows the LowCore badge above players' heads."));
        nametag.add(Setting.bool("showSelf", "Show Own Tag (F5)", true));
        nametag.add(Setting.bool("showOthers", "Show Other LowCore Players", true));
        nametag.add(Setting.bool("showTabIcon", "Show in Tab List", true));
        nametag.add(Setting.bool("goldName", "Golden Name [PRO]", true));
        nametag.add(Setting.bool("showTextTag", "Also Show [TAG] Text", false));
        nametag.add(Setting.text("tag", "Custom Tag Text", "LOWCORE"));
        nametag.add(Setting.color("color", "Custom Color", 0xFFFFD447));
        nametag.add(Setting.bool("crown", "Pro Star Prefix [PRO]", true));
        nametag.add(Setting.bool("chroma", "Chroma Glow [PRO]", false));
        nametag.add(Setting.bool("watermark", "Inv & ESC Watermark", true));

        Module proCosmetics = make("pro_cosmetics", "PRO Cosmetics Studio",
                "Elytra Cape Sync, 3D F5 Accessories, Kill & Totem Pop FX, Hit-Color & Enchant Glint Customizer.",
                Category.VISUALS, false).premium();
        proCosmetics.onEnable(() -> ConfigManager.applyProCosmeticsFromModule(proCosmetics));
        proCosmetics.onDisable(() -> ConfigManager.applyProCosmeticsFromModule(proCosmetics));
        proCosmetics.add(Setting.bool("elytraSync", "Animated Elytra Sync", false)
                .describe("Mirrors your equipped static or GIF cape directly onto Elytra wings.")
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.mode("cosmetic3d", "3D Accessory (F5)", 0,
                "None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion", "Santa Hat")
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.color("cosmeticColor", "Accessory Tint", 0xFFFFD447)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.bool("firstPerson", "Allow Cosmetic Particles in 1st Person", false)
                .describe("Renders cosmetic particles around you in 1st-person view. Off by default because it can reduce FPS.")
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.mode("popEffect", "Kill & Totem FX", 0,
                "None", "Lightning Strike", "Firework Burst", "Ember Vortex", "Chroma Confetti")
                .describe("Plays crisp client-side bursts on PvP kills and Totem pops.")
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.bool("hitColorEnabled", "Custom Hit Color", false)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.color("hitColor", "Hit Flash Color", 0x9EFF3B5C)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.bool("glintEnabled", "Custom Enchant Glint", false)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.color("glintColor", "Glint Color", 0xFFA855F7)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));
        proCosmetics.add(Setting.bool("glintChroma", "Chroma Glint", false)
                .onChange(s -> ConfigManager.applyProCosmeticsFromModule(proCosmetics)));

        Module customMenu = make("custom_main_menu", "Custom Main Menu",
                "Replaces the Minecraft title screen with LowCore's sleek customizable launcher UI and vanilla toggle.",
                Category.VISUALS, true);
        customMenu.onEnable(() -> ConfigManager.applyCustomMainMenuFromModule(customMenu));
        customMenu.onDisable(() -> ConfigManager.applyCustomMainMenuFromModule(customMenu));
        customMenu.add(Setting.mode("menuStyle", "UI Style", 0, "Frosted", "Glass", "Minimal")
                .onChange(s -> ConfigManager.applyCustomMainMenuFromModule(customMenu)));
        customMenu.add(Setting.bool("darkMode", "Dark Mode", true)
                .onChange(s -> ConfigManager.applyCustomMainMenuFromModule(customMenu)));
        customMenu.add(Setting.bool("showPlayer", "Show Player Card", true)
                .onChange(s -> ConfigManager.applyCustomMainMenuFromModule(customMenu)));
        customMenu.add(Setting.bool("showWidget", "Show Status Widget", true)
                .onChange(s -> ConfigManager.applyCustomMainMenuFromModule(customMenu)));
        customMenu.add(Setting.bool("showVanillaPrompt", "Show Vanilla Prompt", true)
                .onChange(s -> ConfigManager.applyCustomMainMenuFromModule(customMenu)));
    }

    // -------------------------------------------------------------------------
    // HUD
    // -------------------------------------------------------------------------
    private static final DateTimeFormatter CLOCK_24 = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter CLOCK_24_SEC = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter CLOCK_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ROOT);
    private static final DateTimeFormatter CLOCK_12_SEC = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ROOT);

    private static void registerHud() {
        Module armorStatus = hud(make("armor_status", "Armor Status",
                "Armor and held-item durability with icons and percentages. Auto-hides when empty.",
                Category.HUD, false), 64, 96, Module.Anchor.BOTTOM_RIGHT, 8, 8);
        armorStatus.add(Setting.bool("held", "Hand", true));
        armorStatus.add(Setting.bool("colors", "Colors", true));
        armorStatus.add(Setting.mode("layout", "Layout", 0, "Vertical", "Horizontal"));
        armorStatus.visibleWhen(c -> hasArmorOrHeld(armorStatus, c));
        armorStatus.measure((m, c) -> measureArmorStatus(m, c));
        armorStatus.renderer((ctx, x, y, w, h) -> renderArmorStatus(ctx, armorStatus, x, y, w));

        Module armorBar = hud(make("armor_bar", "Armor Bar",
                "Clean armor durability bar above the hotbar. Auto-hides with 0 armor.",
                Category.HUD, false), 184, 14, Module.Anchor.BOTTOM_CENTER, 0, 38);
        armorBar.add(Setting.bool("numbers", "Show numbers", true));
        armorBar.visibleWhen(c -> c != null && c.player != null && c.player.getArmor() > 0);
        armorBar.renderer((ctx, x, y, w, h) -> renderArmorBar(ctx, armorBar, x, y, w, h));

        Module coords = hud(make("coordinates", "Coordinates",
                "Position, facing direction, chunk, biome and dimension info.",
                Category.HUD, false), 116, 54, Module.Anchor.TOP_LEFT, 8, 56);
        coords.add(Setting.bool("direction", "Direction", true));
        coords.add(Setting.bool("biome", "Biome", false));
        coords.add(Setting.bool("chunk", "Chunk", false));
        coords.add(Setting.bool("dimension", "Dimension", false));
        coords.measure((m, c) -> measureCoordinates(m, c));
        coords.renderer((ctx, x, y, w, h) -> renderCoordinates(ctx, coords, x, y));

        Module cps = hud(make("cps", "CPS",
                "Live left and right clicks per second.",
                Category.HUD, false), 76, 20, Module.Anchor.TOP_LEFT, 8, 32);
        cps.add(Setting.bool("right", "RMB", true));
        cps.measure((m, c) -> {
            int lmb = ClientState.cps(true);
            int rmb = ClientState.cps(false);
            String txt = m.bool("right") ? (lmb + " | " + rmb + " CPS") : (lmb + " CPS");
            m.hudWidth = Math.max(58, GuiUtil.headingWidth(txt) + 16);
            m.hudHeight = 20;
        });
        cps.renderer((ctx, x, y, w, h) -> renderCps(ctx, cps, x, y, w));

        Module clock = hud(make("clock", "Clock",
                "Real-time system clock displayed in a clean frosted pill.",
                Category.HUD, false), 52, 20, Module.Anchor.TOP_CENTER, 0, 8);
        clock.add(Setting.bool("hour24", "24h", true));
        clock.add(Setting.bool("seconds", "Seconds", false));
        clock.measure((m, c) -> {
            String tStr = formatClock(m);
            m.hudWidth = Math.max(46, GuiUtil.headingWidth(tStr) + 16);
            m.hudHeight = 20;
        });
        clock.renderer((ctx, x, y, w, h) -> renderClock(ctx, clock, x, y, w));

        Module compass = hud(make("compass", "Compass",
                "Cardinal direction ribbon with live degrees.",
                Category.HUD, false), 146, 22, Module.Anchor.TOP_CENTER, 0, 32);
        compass.renderer((ctx, x, y, w, h) -> renderCompass(ctx, x, y, w, h));

        Module fps = hud(make("fps", "FPS",
                "Frames per second displayed in a sleek translucent pill.",
                Category.HUD, false), 68, 20, Module.Anchor.TOP_LEFT, 8, 8);
        fps.add(Setting.bool("colors", "Color FPS", false));
        fps.measure((m, c) -> {
            String txt = c.getCurrentFps() + " FPS";
            m.hudWidth = Math.max(56, GuiUtil.headingWidth(txt) + 16);
            m.hudHeight = 20;
        });
        fps.renderer((ctx, x, y, w, h) -> renderFps(ctx, fps, x, y, w));

        Module fpsGraph = hud(make("fps_graph", "FPS & Frametime Graph",
                "PRO: Live anti-aliased FPS sparkline with 1% low and frame pacing telemetry.",
                Category.HUD, false).premium(), 156, 50, Module.Anchor.TOP_LEFT, 8, 122);
        fpsGraph.add(Setting.bool("showLow", "Show 1% Low", true));
        fpsGraph.add(Setting.bool("showMs", "Show Frame ms", true));
        fpsGraph.renderer((ctx, x, y, w, h) -> renderFpsGraph(ctx, fpsGraph, x, y, w, h));

        Module speedometer = hud(make("speedometer", "Speedometer",
                "Live movement speed in blocks per second (BPS).",
                Category.HUD, false), 84, 20, Module.Anchor.TOP_LEFT, 82, 8);
        speedometer.add(Setting.bool("includeY", "Include vertical speed", false));
        speedometer.measure((m, c) -> {
            double spd = m.bool("includeY") ? ClientState.speedBps3d : ClientState.speedBps;
            String txt = String.format(Locale.ROOT, "%.2f b/s", spd);
            m.hudWidth = Math.max(66, GuiUtil.headingWidth(txt) + 16);
            m.hudHeight = 20;
        });
        speedometer.renderer((ctx, x, y, w, h) -> renderSpeedometer(ctx, speedometer, x, y, w));

        Module biomeHud = hud(make("biome_hud", "Biome Display",
                "Shows your current biome in a clean formatted badge.",
                Category.HUD, false), 98, 20, Module.Anchor.TOP_CENTER, 0, 32);
        biomeHud.measure((m, c) -> {
            String b = formatBiomeName(readBiomeRaw(c));
            m.hudWidth = Math.max(72, GuiUtil.headingWidth(b) + 18);
            m.hudHeight = 20;
        });
        biomeHud.renderer((ctx, x, y, w, h) -> renderBiomeHud(ctx, x, y, w));

        Module serverHud = hud(make("server_hud", "Server Address",
                "Displays the active multiplayer server IP. Auto-hides in singleplayer unless enabled.",
                Category.HUD, false), 116, 20, Module.Anchor.TOP_RIGHT, 8, 32);
        serverHud.add(Setting.bool("showSingleplayer", "Show in singleplayer", false));
        serverHud.visibleWhen(c -> c != null && (!c.isInSingleplayer() || serverHud.bool("showSingleplayer")));
        serverHud.measure((m, c) -> {
            String srv = readServerAddress(c);
            m.hudWidth = Math.max(78, GuiUtil.headingWidth(srv) + 18);
            m.hudHeight = 20;
        });
        serverHud.renderer((ctx, x, y, w, h) -> renderServerHud(ctx, x, y, w));

        Module sessionTimer = hud(make("session_timer", "Session Timer",
                "Tracks active play session duration cleanly.",
                Category.HUD, false), 82, 20, Module.Anchor.TOP_RIGHT, 72, 8);
        sessionTimer.measure((m, c) -> {
            String txt = formatSessionTimer();
            m.hudWidth = Math.max(66, GuiUtil.headingWidth(txt) + 18);
            m.hudHeight = 20;
        });
        sessionTimer.renderer((ctx, x, y, w, h) -> renderSessionTimer(ctx, x, y, w));

        Module dayCounter = hud(make("day_counter", "Day Counter",
                "Displays the current Minecraft world day number.",
                Category.HUD, false), 72, 20, Module.Anchor.TOP_CENTER, 72, 8);
        dayCounter.measure((m, c) -> {
            long day = (c != null && c.world != null) ? (c.world.getTime() / 24000L) : 0L;
            String txt = "Day " + day;
            m.hudWidth = Math.max(58, GuiUtil.headingWidth(txt) + 16);
            m.hudHeight = 20;
        });
        dayCounter.renderer((ctx, x, y, w, h) -> renderDayCounter(ctx, x, y, w));

        Module arrowCounter = hud(make("arrow_counter", "Arrow Counter",
                "Counts arrows, spectral, and tipped arrows in inventory. Auto-hides at 0.",
                Category.HUD, false), 56, 22, Module.Anchor.BOTTOM_RIGHT, 8, 114);
        arrowCounter.add(Setting.bool("showEmpty", "Show when 0", false));
        arrowCounter.visibleWhen(c -> arrowCounter.bool("showEmpty") || countArrows(c) > 0);
        arrowCounter.measure((m, c) -> {
            int cnt = ModuleManager.renderingHudEditor ? 64 : countArrows(c);
            m.hudWidth = Math.max(48, 28 + GuiUtil.headingWidth(String.valueOf(cnt)) + 8);
            m.hudHeight = 22;
        });
        arrowCounter.renderer((ctx, x, y, w, h) -> renderArrowCounter(ctx, x, y, w));

        Module saturationHud = hud(make("saturation_hud", "Hunger & Saturation",
                "Displays food level and hidden saturation bar for optimal healing.",
                Category.HUD, false), 112, 22, Module.Anchor.BOTTOM_CENTER, 0, 56);
        saturationHud.renderer((ctx, x, y, w, h) -> renderSaturationHud(ctx, x, y, w));

        Module packDisplay = hud(make("pack_display", "Pack Display",
                "Displays your active custom resource pack name. Auto-hides on default vanilla.",
                Category.HUD, false), 124, 20, Module.Anchor.BOTTOM_LEFT, 8, 108);
        packDisplay.visibleWhen(c -> !readCustomPackName(c).isEmpty());
        packDisplay.measure((m, c) -> {
            String name = readCustomPackName(c);
            if (name.isEmpty()) name = "LowCore Pack";
            m.hudWidth = Math.max(82, Math.min(180, GuiUtil.headingWidth(name) + 18));
            m.hudHeight = 20;
        });
        packDisplay.renderer((ctx, x, y, w, h) -> renderPackDisplay(ctx, x, y, w));

        Module keystrokes = hud(make("keystrokes", "Keystrokes",
                "WASD, mouse clicks with live CPS, space and sprint display.",
                Category.HUD, false), 72, 92, Module.Anchor.BOTTOM_LEFT, 8, 8);
        keystrokes.hudPanel = false;
        keystrokes.defaultHudPanel = false;
        keystrokes.add(Setting.bool("mouse", "Mouse", true)
                .describe("Adds the LMB/RMB row with live CPS."));
        keystrokes.add(Setting.bool("space", "Space", true)
                .describe("Shows the sleek SPACE bar underneath."));
        keystrokes.add(Setting.bool("sprint", "Sprint", false)
                .describe("Shows a live SPRINT indicator bar."));
        keystrokes.measure((m, c) -> {
            m.hudWidth = 70;
            int h = 44;
            if (m.bool("mouse")) h += 24;
            if (m.bool("space")) h += 14;
            if (m.bool("sprint")) h += 15;
            m.hudHeight = h;
        });
        keystrokes.renderer((ctx, x, y, w, h) -> renderKeystrokes(ctx, keystrokes, x, y));

        Module ping = hud(make("ping", "Ping",
                "Live latency to the current server.",
                Category.HUD, false), 56, 20, Module.Anchor.TOP_RIGHT, 8, 8);
        ping.measure((m, c) -> {
            String txt = readPingText(c);
            m.hudWidth = Math.max(46, GuiUtil.headingWidth(txt) + 16);
            m.hudHeight = 20;
        });
        ping.renderer((ctx, x, y, w, h) -> renderPing(ctx, x, y, w));

        Module potions = hud(make("potion_effects", "Potion Effects",
                "Active status effects with amplifiers and durations. Auto-hides when none active.",
                Category.HUD, false), 126, 24, Module.Anchor.TOP_LEFT, 8, 120);
        potions.add(Setting.bool("amplifier", "Amplifier", true));
        potions.add(Setting.bool("time", "Time", true));
        potions.add(Setting.bool("ambient", "Ambient", true));
        potions.add(Setting.bool("hideVanilla", "Hide Vanilla Icons", true)
                .describe("Skips Minecraft's duplicate top-right potion icon render pass for cleaner HUD and higher FPS."));
        potions.visibleWhen(c -> hasMatchingPotions(potions, c));
        potions.measure((m, c) -> measurePotions(m, c));
        potions.renderer((ctx, x, y, w, h) -> renderPotions(ctx, potions, x, y));

        Module scoreboard = hud(make("scoreboard_hud", "Scoreboard HUD",
                "Restyled sidebar scoreboard with optional scores. Auto-hides when no sidebar exists.",
                Category.HUD, false), 150, 90, Module.Anchor.TOP_RIGHT, 8, 96);
        scoreboard.add(Setting.bool("hideScores", "Hide scores", false));
        scoreboard.add(Setting.number("lines", "Max lines", 10, 3, 15, 1));
        scoreboard.visibleWhen(c -> !readScoreboard(c).isEmpty());
        scoreboard.measure((m, c) -> {
            List<ScoreLine> lines = readScoreboard(c);
            int max = (int) Math.round(m.number("lines"));
            int shown = ModuleManager.renderingHudEditor && lines.isEmpty() ? 3 : Math.min(max, lines.size());
            m.hudWidth = 152;
            m.hudHeight = Math.max(26, 20 + shown * 11);
        });
        scoreboard.renderer((ctx, x, y, w, h) -> renderScoreboard(ctx, scoreboard, x, y, w));

        Module memory = hud(make("memory", "Memory",
                "Heap usage in megabytes, percent and bar.",
                Category.HUD, false), 124, 24, Module.Anchor.TOP_RIGHT, 8, 56);
        memory.renderer((ctx, x, y, w, h) -> renderMemory(ctx, x, y, w));

        Module crosshair = hud(make("crosshair", "Custom Crosshair",
                "Clean customizable crosshair replacing the vanilla crosshair.",
                Category.HUD, false), 26, 26, Module.Anchor.CENTER, 0, 0);
        crosshair.hudPanel = false;
        crosshair.defaultHudPanel = false;
        crosshair.add(Setting.mode("shape", "Style", 0, "Cross", "Dot", "Circle", "T-Shape"));
        crosshair.add(Setting.number("size", "Arm length", 5, 2, 12, 1));
        crosshair.add(Setting.number("gap", "Center gap", 3, 0, 8, 1));
        crosshair.add(Setting.number("thickness", "Thickness", 1, 1, 3, 1));
        crosshair.add(Setting.bool("outline", "Outline", true));
        crosshair.add(Setting.color("color", "Color", 0xFFFFFFFF));
        crosshair.add(Setting.color("outlineColor", "Outline color", 0xD0000000));
        crosshair.renderer((ctx, x, y, w, h) -> renderCrosshair(ctx, crosshair, x, y, w, h));

        Module waypoints = hud(make("waypoints", "Waypoints",
                "Saves coordinates and shows live distance in your HUD. Auto-hides when empty.",
                Category.HUD, false), 156, 36, Module.Anchor.TOP_LEFT, 8, 190);
        waypoints.add(Setting.action("addHere", "Add waypoint here").onChange(s -> addWaypointHere()));
        waypoints.add(Setting.action("clearAll", "Clear waypoints").onChange(s -> {
            ConfigManager.waypoints.clear();
            ConfigManager.save();
        }));
        waypoints.visibleWhen(c -> !ConfigManager.waypoints.isEmpty());
        waypoints.measure((m, c) -> {
            int count = ConfigManager.waypoints.isEmpty() ? 2 : Math.min(5, ConfigManager.waypoints.size());
            m.hudWidth = 160;
            m.hudHeight = 18 + count * 11;
        });
        waypoints.renderer((ctx, x, y, w, h) -> renderWaypoints(ctx, x, y, w));
    }

    // -------------------------------------------------------------------------
    // COMBAT / PVP
    // -------------------------------------------------------------------------
    private static void registerCombat() {
        Module indicator = hud(make("attack_indicator", "Attack Indicator",
                "Custom weapon cooldown bar below the crosshair. Auto-hides when charged.",
                Category.COMBAT, false), 84, 10, Module.Anchor.CENTER, 0, 18);
        indicator.hudPanel = false;
        indicator.defaultHudPanel = false;
        indicator.add(Setting.color("color", "Color", 0xFFFF6B35));
        indicator.visibleWhen(c -> c != null && c.player != null && c.player.getAttackCooldownProgress(0.5f) < 0.999f);
        indicator.renderer((ctx, x, y, w, h) -> renderAttackIndicator(ctx, indicator, x, y, w, h));

        Module combo = hud(make("combo", "Combo Display",
                "Consecutive hits landed without taking damage. Auto-hides at 0.",
                Category.COMBAT, false), 94, 20, Module.Anchor.TOP_LEFT, 120, 70);
        combo.add(Setting.color("color", "Accent color", 0xFFFF6B35));
        combo.visibleWhen(c -> ClientState.combo > 0);
        combo.measure((m, c) -> {
            int cur = ModuleManager.renderingHudEditor && ClientState.combo == 0 ? 4 : ClientState.combo;
            int mx = Math.max(cur, ClientState.maxCombo);
            String txt = "COMBO  " + cur + " (max " + mx + ")";
            m.hudWidth = Math.max(94, GuiUtil.headingWidth(txt) + 18);
            m.hudHeight = 20;
        });
        combo.renderer((ctx, x, y, w, h) -> renderCombo(ctx, combo, x, y));

        Module hitbox = make("hitbox", "Hitbox",
                "Shows entity collision boxes cleanly using Minecraft's native renderer.",
                Category.COMBAT, false);
        hitbox.onEnable(() -> setEntityHitboxes(MinecraftClient.getInstance(), true));
        hitbox.onDisable(() -> setEntityHitboxes(MinecraftClient.getInstance(), false));

        Module reach = hud(make("reach", "Reach Display",
                "Last and maximum attack distance in blocks. Auto-hides out of combat.",
                Category.COMBAT, false), 126, 20, Module.Anchor.TOP_LEFT, 8, 236);
        reach.add(Setting.color("color", "Accent color", 0xFFFFFFFF));
        reach.visibleWhen(c -> ClientState.lastReach > 0.01 && (System.currentTimeMillis() - ClientState.lastTargetTime < 8000L));
        reach.renderer((ctx, x, y, w, h) -> renderReach(ctx, reach, x, y));

        Module targetHud = hud(make("target_hud", "Target HUD",
                "Smooth frosted target card with health bar, absorption, distance badge, and combo pill.",
                Category.COMBAT, false), 182, 50, Module.Anchor.CENTER, -130, 0);
        targetHud.add(Setting.bool("bar", "Health bar", true));
        targetHud.add(Setting.bool("comboBadge", "Combo pill", true));
        targetHud.visibleWhen(c -> ClientState.lastTarget instanceof LivingEntity l && l.isAlive());
        targetHud.renderer((ctx, x, y, w, h) -> renderTarget(ctx, targetHud, x, y, w, h));

        Module hitMarker = hud(make("hit_marker", "Hit Marker",
                "Smooth anti-aliased crosshair flash when an attack lands.",
                Category.COMBAT, false), 26, 26, Module.Anchor.CENTER, 0, 0);
        hitMarker.hudPanel = false;
        hitMarker.defaultHudPanel = false;
        hitMarker.add(Setting.color("color", "Color", 0xFFFF6B35));
        hitMarker.add(Setting.number("duration", "Duration (ms)", 180, 60, 500, 20));
        hitMarker.add(Setting.number("size", "Size", 6, 3, 12, 1));
        hitMarker.visibleWhen(c -> System.currentTimeMillis() < ClientState.hitMarkerUntil);
        hitMarker.measure((m, c) -> {
            m.hudWidth = 28;
            m.hudHeight = 28;
        });
        hitMarker.renderer((ctx, x, y, w, h) -> renderHitMarker(ctx, hitMarker, x, y, w, h));

        Module sprint = make("auto_sprint", "Auto Sprint",
                "Automatically sprints while moving. Some servers restrict this.",
                Category.COMBAT, false);
        sprint.add(Setting.bool("forwardOnly", "Only while moving forward", true));
        sprint.tick(client -> {
            if (client.player == null || client.currentScreen != null) return;
            boolean canSprint = !client.player.isSneaking()
                    && !client.player.isUsingItem()
                    && !client.player.isTouchingWater()
                    && !client.player.horizontalCollision;
            if (!canSprint) return;
            boolean forward = client.options.forwardKey.isPressed();
            boolean anyMove = forward || (!sprint.bool("forwardOnly")
                    && (client.options.backKey.isPressed() || client.options.leftKey.isPressed() || client.options.rightKey.isPressed()));
            if (anyMove) client.player.setSprinting(true);
        });

        Module lowHealth = make("low_health_alert", "Low Health Pulse",
                "Renders a smooth pulsing red screen-edge vignette when health drops low.",
                Category.COMBAT, false);
        lowHealth.add(Setting.number("threshold", "Trigger hearts", 5, 2, 12, 1));
        lowHealth.add(Setting.number("intensity", "Pulse intensity (%)", 65, 20, 100, 5));
        lowHealth.add(Setting.color("color", "Alert tint", 0xFFEF4444));

        // Fixed Totem Pop Counter (FREE) — packet-level entity status 35 hook + auto-hide when empty
        Module totemCounter = hud(make("totem_counter", "Totem Pop Counter",
                "Tracks live Totem of Undying pops via packet events with chat alerts and auto-hide.",
                Category.COMBAT, false), 146, 42, Module.Anchor.TOP_RIGHT, 8, 198);
        totemCounter.add(Setting.number("maxRows", "Max players shown", 5, 1, 8, 1));
        totemCounter.add(Setting.bool("clearOnDeath", "Clear on player death", true));
        totemCounter.add(Setting.bool("countSelf", "Count own pops", true));
        totemCounter.add(Setting.bool("chatAlert", "Chat alert on pop", true));
        totemCounter.add(Setting.action("reset", "Reset pop counts").onChange(s -> ClientState.clearTotemPops()));
        totemCounter.visibleWhen(c -> ClientState.hasTotemPops());
        totemCounter.measure((m, c) -> {
            int maxRows = Math.max(1, (int) Math.round(m.number("maxRows")));
            int count = ClientState.hasTotemPops() ? Math.min(maxRows, ClientState.getTotemPops().size()) : 2;
            m.hudWidth = 148;
            m.hudHeight = Math.max(32, 18 + Math.max(1, count) * 12);
        });
        totemCounter.renderer((ctx, x, y, w, h) -> renderTotemCounter(ctx, totemCounter, x, y, w));

        Module crystalSupply = hud(make("crystal_supply", "Crystal Supply HUD",
                "PRO: Live Crystal PvP ammo bar (Crystals, Obsidian, Totems, XP, EGaps, Anchors).",
                Category.COMBAT, false).premium(), 184, 28, Module.Anchor.BOTTOM_CENTER, 0, 56);
        crystalSupply.add(Setting.bool("anchors", "Show anchors & glowstone", true));
        crystalSupply.measure((m, c) -> {
            int items = m.bool("anchors") ? 7 : 5;
            m.hudWidth = items * 28 + 10;
            m.hudHeight = 26;
        });
        crystalSupply.renderer((ctx, x, y, w, h) -> renderCrystalSupply(ctx, crystalSupply, x, y, w));

        Module cpsGraph = hud(make("cps_graph", "CPS Dual Graph",
                "PRO: Real-time anti-aliased LMB and RMB click cadence sparkline.",
                Category.COMBAT, false).premium(), 148, 46, Module.Anchor.TOP_LEFT, 8, 178);
        cpsGraph.add(Setting.bool("showRmb", "Track RMB", true));
        cpsGraph.renderer((ctx, x, y, w, h) -> renderCpsGraph(ctx, cpsGraph, x, y, w, h));

        Module pearlCooldown = hud(make("pearl_cooldown", "Item Cooldowns",
                "PRO: Live cooldown timers for Ender Pearls, Wind Charges, Chorus, and Shields. Auto-hides when ready.",
                Category.COMBAT, false).premium(), 134, 30, Module.Anchor.CENTER, 124, 16);
        pearlCooldown.visibleWhen(Modules::hasAnyItemCooldown);
        pearlCooldown.measure((m, c) -> {
            int active = countActiveCooldowns(c);
            int rows = active > 0 ? active : 2;
            m.hudWidth = 136;
            m.hudHeight = 10 + rows * 18;
        });
        pearlCooldown.renderer((ctx, x, y, w, h) -> renderPearlCooldown(ctx, x, y, w));

        Module combatTimer = hud(make("combat_timer", "Combat Timer",
                "PRO: Live PvP combat-tag countdown bar after dealing or taking damage. Auto-hides when safe.",
                Category.COMBAT, false).premium(), 132, 26, Module.Anchor.TOP_CENTER, 0, 58);
        combatTimer.add(Setting.number("duration", "Tag duration (sec)", 15, 5, 60, 1));
        combatTimer.visibleWhen(c -> ClientState.isInCombat());
        combatTimer.renderer((ctx, x, y, w, h) -> renderCombatTimer(ctx, combatTimer, x, y, w));

        Module potionAlert = hud(make("potion_alert", "Buff Expiry Alert",
                "PRO: Highlights active combat potions about to expire. Auto-hides when buffs are safe.",
                Category.COMBAT, false).premium(), 156, 26, Module.Anchor.TOP_CENTER, 0, 88);
        potionAlert.add(Setting.number("thresholdSec", "Warn under (sec)", 15, 5, 45, 5));
        potionAlert.visibleWhen(c -> hasExpiringPotion(potionAlert, c));
        potionAlert.measure((m, c) -> {
            int cnt = countExpiringPotions(m, c);
            int rows = cnt > 0 ? Math.min(3, cnt) : 1;
            m.hudWidth = 158;
            m.hudHeight = 10 + rows * 14;
        });
        potionAlert.renderer((ctx, x, y, w, h) -> renderPotionAlert(ctx, potionAlert, x, y, w));

        Module armorWarning = hud(make("armor_warning", "Low Armor Alert",
                "PRO: Urgent HUD warning when equipped armor drops below your durability threshold.",
                Category.COMBAT, false).premium(), 148, 24, Module.Anchor.BOTTOM_CENTER, 0, 86);
        armorWarning.add(Setting.number("thresholdPct", "Warn under (%)", 20, 5, 40, 5));
        armorWarning.visibleWhen(c -> hasLowArmor(armorWarning, c));
        armorWarning.renderer((ctx, x, y, w, h) -> renderArmorWarning(ctx, armorWarning, x, y, w));

        Module combatStats = hud(make("combat_stats", "PvP Session Stats",
                "PRO: Tracks Kills, Deaths, K/D ratio, and live Killstreak automatically.",
                Category.COMBAT, false).premium(), 134, 44, Module.Anchor.TOP_RIGHT, 8, 146);
        combatStats.add(Setting.action("resetStats", "Reset PvP stats").onChange(s -> ClientState.resetCombatStats()));
        combatStats.renderer((ctx, x, y, w, h) -> renderCombatStats(ctx, x, y, w));
    }

    // -------------------------------------------------------------------------
    // UTILITY
    // -------------------------------------------------------------------------
    private static void registerUtility() {
        Module toggleSneak = hud(make("toggle_sneak", "Toggle Sneak",
                "Latches crouch with a single key press and shows a clean pill while sneaking.",
                Category.UTILITY, false), 92, 20, Module.Anchor.BOTTOM_LEFT, 8, 134);
        toggleSneak.visibleWhen(c -> ClientState.toggleSneakActive || (c != null && c.player != null && c.player.isSneaking()));
        toggleSneak.onDisable(() -> {
            ClientState.toggleSneakActive = false;
            sneakLatchPrev = false;
            MinecraftClient c = MinecraftClient.getInstance();
            if (c != null && c.options != null) c.options.sneakKey.setPressed(false);
        });
        toggleSneak.tick(client -> {
            if (client.player == null || client.options == null) return;
            if (client.currentScreen != null) return;
            boolean down = client.options.sneakKey.isPressed();
            if (down && !sneakLatchPrev) {
                ClientState.toggleSneakActive = !ClientState.toggleSneakActive;
            }
            sneakLatchPrev = down;
            if (ClientState.toggleSneakActive) {
                client.options.sneakKey.setPressed(true);
            }
        });
        toggleSneak.renderer((ctx, x, y, w, h) -> renderToggleSneak(ctx, x, y, w));

        Module autoGg = make("auto_gg", "Auto GG",
                "Automatically sends a friendly GG message at the end of minigames and duels.",
                Category.UTILITY, false);
        autoGg.add(Setting.text("message", "Message", "gg"));
        autoGg.add(Setting.number("cooldown", "Cooldown (sec)", 10, 3, 60, 1));

        Module autoText = make("auto_text", "Auto Text",
                "Keybind chat & /command macros across singleplayer & multiplayer.",
                Category.UTILITY, false);
        autoText.add(Setting.bool("commands", "Allow /commands", true));

        Module deathInfo = make("death_info", "Death Info",
                "Records death coordinates, dimension and timestamp.",
                Category.UTILITY, true);
        deathInfo.add(Setting.action("copy", "Copy last death coords").onChange(s -> copyLastDeath()));
        deathInfo.add(Setting.action("clear", "Clear death history").onChange(s -> {
            ConfigManager.deaths.clear();
            ConfigManager.save();
        }));

        Module screenshot = make("screenshot_utility", "Screenshot Utility",
                "Copies last screenshot file path to clipboard and notifies chat.",
                Category.UTILITY, false);
        screenshot.add(Setting.bool("copy", "Copy path", true));
        screenshot.add(Setting.bool("chat", "Chat confirmation", true));

        Module chatFilter = make("chat_filter", "Chat Filter",
                "Hides rapid duplicates and comma-separated keyword matches.",
                Category.UTILITY, false);
        chatFilter.add(Setting.bool("duplicates", "Hide duplicates", true));
        chatFilter.add(Setting.text("keywords", "Keywords (comma separated)", ""));

        Module replayMod = hud(make("replay_recorder", "Screen Recorder",
                "FREE zero-lag async PBO screen & audio recorder (.mp4/.avi/.mkv) with unrecorded live REC indicator.",
                Category.UTILITY, false), 140, 20, Module.Anchor.TOP_RIGHT, 8, 8);
        replayMod.add(Setting.bool("autoRecord", "Auto-Record World", false));
        replayMod.add(Setting.mode("hz", "Frame Rate", 1,
                "15 FPS (Light)", "20 FPS (Smooth)", "30 FPS (HD)", "60 FPS (Ultra)"));
        replayMod.add(Setting.mode("res", "Resolution", 0,
                "720p HD", "480p Fast", "1080p FHD", "Native"));
        replayMod.add(Setting.mode("quality", "Quality", 1,
                "Light (65%)", "Balanced (78%)", "High (88%)", "Ultra (95%)"));
        replayMod.add(Setting.mode("videoFormat", "Output Format", 0,
                "MP4", "AVI", "MKV"));
        replayMod.add(Setting.bool("recordAudio", "Record Audio", true));
        replayMod.add(Setting.mode("audioSource", "Audio Source", 2,
                "Mic Only", "Game Only", "Game + Mic", "Muted"));
        replayMod.add(Setting.bool("muteGameplay", "Mute Gameplay Audio", false)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("muteMic", "Mute Microphone", false)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.mode("audioBitrate", "Audio Bitrate", 1,
                "128k", "192k", "256k", "320k"));
        replayMod.add(Setting.bool("recordLowCoreHud", "Show LowCore HUD in Rec", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("autoStopOnDisconnect", "Auto-Stop on Disconnect", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("pauseWhenUnfocused", "Pause When Alt-Tabbed", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("showIndicator", "Unrecorded REC Indicator", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.mode("indicatorPos", "Indicator Position", 0,
                "Top Right", "Top Left", "Bottom Right", "Bottom Left")
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.mode("indicatorStyle", "Indicator Style", 0,
                "Pill", "Compact", "Detailed")
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("showTimer", "Indicator: Show Timer", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("showFps", "Indicator: Show FPS", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("showSize", "Indicator: Show File Size", true)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.bool("showStats", "Indicator: Show Overhead & Drops", false)
                .onChange(s -> ConfigManager.pushRecorderModuleToEngine()));
        replayMod.add(Setting.action("bookmarkNow", "Drop Replay Bookmark")
                .onChange(s -> ReplayEngine.bookmark("Manual Mark")));
        replayMod.onEnable(() -> {
            MinecraftClient c = MinecraftClient.getInstance();
            if (c != null && c.player != null && !ReplayEngine.isRecording()) {
                ClientState.startReplaySession(c, true);
            }
        });
        replayMod.onDisable(ReplayEngine::stopRecording);
        // In OpenGL, live REC badge is drawn post-capture in WindowMixin so it stays unrecorded; in VulkanMod/non-GL renderers, draw it in the HUD
        replayMod.visibleWhen(c -> replayMod.bool("showIndicator") && (ModuleManager.renderingHudEditor || (ReplayEngine.isRecording() && VideoScreenCapture.isNonGlRendererActive())));
        replayMod.renderer((ctx, x, y, w, h) -> renderReplayHud(ctx, x, y, w));
    }

    // -------------------------------------------------------------------------
    // FULLSCREEN EFFECTS (Low Health Pulse)
    // -------------------------------------------------------------------------
    private static Module cachedLowHealthAlert;

    public static void renderFullScreenEffects(DrawContext ctx, MinecraftClient client) {
        if (client == null || client.player == null) return;
        Module lowHp = cachedLowHealthAlert;
        if (lowHp == null) {
            lowHp = ModuleManager.get("low_health_alert");
            cachedLowHealthAlert = lowHp;
        }
        if (lowHp == null || !lowHp.enabled) return;
        float thresholdHp = (float) (lowHp.number("threshold") * 2.0);
        float hp = client.player.getHealth();
        if (hp <= 0f || hp > thresholdHp) return;

        float severity = MathHelper.clamp(1.0f - (hp / Math.max(2f, thresholdHp)), 0.15f, 1.0f);
        double pulse = 0.65 + 0.35 * Math.sin(System.currentTimeMillis() / 190.0);
        float maxAlpha = (float) (lowHp.number("intensity") / 100.0) * 0.42f * severity * (float) pulse;
        int baseRgb = lowHp.color("color") & 0x00FFFFFF;
        int sw = client.getWindow().getScaledWidth();
        int sh = client.getWindow().getScaledHeight();
        int edge = Math.max(16, Math.min(sw, sh) / 9);
        int bands = 8;
        for (int i = 0; i < bands; i++) {
            float frac = 1.0f - (float) i / bands;
            int a = Math.min(180, Math.round(maxAlpha * 255f * frac * frac));
            if (a <= 1) continue;
            int col = (a << 24) | baseRgb;
            int d0 = (i * edge) / bands;
            int d1 = ((i + 1) * edge) / bands;
            if (d1 <= d0) continue;
            ctx.fill(d0, d0, sw - d0, d1, col);
            ctx.fill(d0, sh - d1, sw - d0, sh - d0, col);
            ctx.fill(d0, d1, d1, sh - d1, col);
            ctx.fill(sw - d1, d1, sw - d0, sh - d1, col);
        }
    }

    // -------------------------------------------------------------------------
    // ACTIONS & HELPERS
    // -------------------------------------------------------------------------
    private static void applyGamma(Module fullbright) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.options == null) return;
        try {
            var opt = client.options.getGamma();
            if (Double.isNaN(savedGamma)) {
                savedGamma = opt.getValue();
            }
            double target = MathHelper.clamp(fullbright.number("strength"), 0.2, 1.0);
            if (Math.abs(opt.getValue() - target) > 0.01) {
                opt.setValue(target);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void restoreGamma() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.options == null) return;
        try {
            double v = Double.isNaN(savedGamma) ? 0.5 : savedGamma;
            client.options.getGamma().setValue(MathHelper.clamp(v, 0.0, 1.0));
        } catch (Throwable ignored) {
        }
        savedGamma = Double.NaN;
    }

    public static void setEntityHitboxes(MinecraftClient client, boolean enabled) {
        if (client == null) return;
        try {
            Object dispatcher = client.getEntityRenderDispatcher();
            if (dispatcher != null) {
                String mapped = FabricLoader.getInstance().getMappingResolver()
                        .mapMethodName("intermediary", "net.minecraft.class_898", "method_3955", "(Z)V");
                for (String name : new String[]{mapped, "setRenderHitboxes"}) {
                    try {
                        Method m = dispatcher.getClass().getMethod(name, boolean.class);
                        m.invoke(dispatcher, enabled);
                        return;
                    } catch (NoSuchMethodException ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Identifier hitboxId = Identifier.tryParse("minecraft:entity_hitboxes");
            if (hitboxId == null) return;
            for (Field f : client.getClass().getFields()) {
                Object val = f.get(client);
                if (val == null) continue;
                if (trySetDebugEntry(val, hitboxId, enabled)) return;
            }
            for (Field f : client.getClass().getDeclaredFields()) {
                f.setAccessible(true);
                Object val = f.get(client);
                if (val == null) continue;
                if (trySetDebugEntry(val, hitboxId, enabled)) return;
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean trySetDebugEntry(Object profile, Identifier entryId, boolean enabled) {
        for (Method m : profile.getClass().getMethods()) {
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 2 && params[0] == Identifier.class && params[1].isEnum()) {
                Object[] constants = params[1].getEnumConstants();
                if (constants == null) continue;
                String targetName = enabled ? "ALWAYS_ON" : "NEVER";
                for (Object c : constants) {
                    if (targetName.equals(String.valueOf(c))) {
                        try {
                            m.invoke(profile, entryId, c);
                            return true;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }
        return false;
    }

    private static void copyLastDeath() {
        if (ConfigManager.deaths.isEmpty()) return;
        ConfigManager.DeathRecord d = ConfigManager.deaths.get(0);
        String msg = String.format(Locale.ROOT, "%.1f %.1f %.1f (%s)", d.x, d.y, d.z, d.dimension);
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.keyboard != null) client.keyboard.setClipboard(msg);
        if (client.player != null) {
            client.player.sendMessage(Text.literal("\u00A76LowCore:\u00A7r Copied death coords: " + msg), false);
        }
    }

    private static void addWaypointHere() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) return;
        int n = ConfigManager.waypoints.size() + 1;
        String dim = client.world.getRegistryKey().getValue().toString();
        Theme t = ModuleManager.theme();
        ConfigManager.waypoints.add(new ConfigManager.Waypoint(
                "WP " + n,
                Math.round(client.player.getX() * 10.0) / 10.0,
                Math.round(client.player.getY() * 10.0) / 10.0,
                Math.round(client.player.getZ() * 10.0) / 10.0,
                dim,
                t.accent
        ));
        ConfigManager.save();
    }

    private static boolean hasArmorOrHeld(Module m, MinecraftClient c) {
        if (c == null || c.player == null) return false;
        if (m.bool("held") && !c.player.getMainHandStack().isEmpty()) return true;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (!c.player.getEquippedStack(slot).isEmpty()) return true;
        }
        return false;
    }

    private static boolean hasMatchingPotions(Module m, MinecraftClient c) {
        if (c == null || c.player == null) return false;
        for (StatusEffectInstance inst : c.player.getStatusEffects()) {
            if (!m.bool("ambient") && inst.isAmbient()) continue;
            return true;
        }
        return false;
    }

    private static float getItemCooldownProgress(MinecraftClient c, Item item) {
        if (c == null || c.player == null || item == null) return 0f;
        try {
            Object mgr = c.player.getItemCooldownManager();
            if (mgr == null) return 0f;
            if (!cooldownMethodsResolved) {
                cooldownMethodsResolved = true;
                for (Method m : mgr.getClass().getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 2 && p[1] == float.class && m.getReturnType() == float.class) {
                        if (p[0] == ItemStack.class) cachedCooldownStackMethod = m;
                        else if (p[0] == Item.class) cachedCooldownItemMethod = m;
                    }
                }
            }
            if (cachedCooldownStackMethod != null) {
                return (Float) cachedCooldownStackMethod.invoke(mgr, new ItemStack(item), 0f);
            }
            if (cachedCooldownItemMethod != null) {
                return (Float) cachedCooldownItemMethod.invoke(mgr, item, 0f);
            }
        } catch (Throwable ignored) {
        }
        return 0f;
    }

    private static boolean hasAnyItemCooldown(MinecraftClient c) {
        for (Item item : COOLDOWN_ITEMS) {
            if (getItemCooldownProgress(c, item) > 0.01f) return true;
        }
        return false;
    }

    private static int countActiveCooldowns(MinecraftClient c) {
        int n = 0;
        for (Item item : COOLDOWN_ITEMS) {
            if (getItemCooldownProgress(c, item) > 0.01f) n++;
        }
        return n;
    }

    private static int countArrows(MinecraftClient c) {
        if (c == null || c.player == null) return 0;
        int total = 0;
        var inv = c.player.getInventory();
        int sz = inv.size();
        for (int i = 0; i < sz; i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            if (st.isOf(Items.ARROW) || st.isOf(Items.SPECTRAL_ARROW) || st.isOf(Items.TIPPED_ARROW)) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static String readBiomeRaw(MinecraftClient c) {
        if (c != null && c.player != null && c.world != null) {
            return c.world.getBiome(c.player.getBlockPos()).getKey()
                    .map(k -> k.getValue().getPath()).orElse("plains");
        }
        return "plains";
    }

    private static String formatBiomeName(String raw) {
        if (raw == null || raw.isEmpty()) return "Plains";
        String[] parts = raw.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static String readServerAddress(MinecraftClient c) {
        if (c != null && !c.isInSingleplayer()) {
            ServerInfo info = c.getCurrentServerEntry();
            if (info != null && info.address != null && !info.address.isBlank()) {
                return info.address;
            }
        }
        return "Singleplayer";
    }

    private static String readCustomPackName(MinecraftClient c) {
        if (c == null || c.getResourcePackManager() == null) return "";
        String found = "";
        try {
            for (ResourcePackProfile p : c.getResourcePackManager().getEnabledProfiles()) {
                if (p == null) continue;
                String id = p.getId();
                if (id == null || "vanilla".equals(id) || "fabric".equals(id) || "programmer_art".equals(id)
                        || "high_contrast".equals(id) || id.startsWith("fabric/")) {
                    continue;
                }
                var dispText = p.getDisplayName();
                String disp = dispText != null ? dispText.getString() : null;
                if (disp != null && !disp.isBlank()) found = disp;
            }
        } catch (Throwable ignored) {
        }
        return found;
    }

    private static String formatSessionTimer() {
        long sec = Math.max(0L, (System.currentTimeMillis() - ClientState.SESSION_START_MS) / 1000L);
        long hrs = sec / 3600L;
        long mins = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (hrs > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", hrs, mins, s);
        return String.format(Locale.ROOT, "%02d:%02d", mins, s);
    }

    private static boolean hasExpiringPotion(Module m, MinecraftClient c) {
        return countExpiringPotions(m, c) > 0;
    }

    private static int countExpiringPotions(Module m, MinecraftClient c) {
        if (c == null || c.player == null) return 0;
        int limitTicks = Math.max(100, (int) Math.round(m.number("thresholdSec")) * 20);
        int cnt = 0;
        for (StatusEffectInstance inst : c.player.getStatusEffects()) {
            int dur = inst.getDuration();
            if (dur > 0 && dur <= limitTicks) cnt++;
        }
        return cnt;
    }

    private static boolean hasLowArmor(Module m, MinecraftClient c) {
        if (c == null || c.player == null) return false;
        float thresh = (float) (m.number("thresholdPct") / 100.0);
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack st = c.player.getEquippedStack(slot);
            if (!st.isEmpty() && st.isDamageable()) {
                float pct = 1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage());
                if (pct <= thresh) return true;
            }
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // HUD RENDERERS
    // -------------------------------------------------------------------------
    public static String formatClock(Module m) {
        LocalTime now = LocalTime.now();
        boolean h24 = m == null || m.bool("hour24");
        boolean sec = m != null && m.bool("seconds");
        if (h24) return now.format(sec ? CLOCK_24_SEC : CLOCK_24);
        return now.format(sec ? CLOCK_12_SEC : CLOCK_12);
    }

    private static void renderClock(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        GuiUtil.centeredHeading(ctx, formatClock(m), x + w / 2, y + 6, t.text);
    }

    private static int cachedFpsValue = -1;
    private static boolean cachedFpsCustomFont = true;
    private static String cachedFpsNum = "0";
    private static int cachedFpsNumWidth = -1;
    private static int cachedFpsSuffixWidth = -1;

    private static void renderFps(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        int fps = MinecraftClient.getInstance().getCurrentFps();
        boolean customFont = ConfigManager.useCustomFont();
        if (customFont != cachedFpsCustomFont || cachedFpsSuffixWidth < 0) {
            cachedFpsCustomFont = customFont;
            cachedFpsSuffixWidth = GuiUtil.smallWidth(" FPS");
            cachedFpsValue = -1;
        }
        if (fps != cachedFpsValue || cachedFpsNumWidth < 0) {
            cachedFpsValue = fps;
            cachedFpsNum = Integer.toString(fps);
            cachedFpsNumWidth = GuiUtil.headingWidth(cachedFpsNum);
        }
        int valCol = m.bool("colors")
                ? (fps >= 100 ? t.success : (fps >= 45 ? t.warning : t.danger))
                : t.text;
        int totalW = cachedFpsNumWidth + cachedFpsSuffixWidth;
        int sx = x + Math.max(6, (w - totalW) / 2);
        GuiUtil.heading(ctx, cachedFpsNum, sx, y + 6, valCol);
        GuiUtil.small(ctx, " FPS", sx + cachedFpsNumWidth, y + 6, GuiUtil.alpha(t.text, 210));
    }

    private static void renderFpsGraph(DrawContext ctx, Module m, int x, int y, int w, int h) {
        if (!LauncherGuard.checkPremiumGate(0x73)) return;
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        int fps = MinecraftClient.getInstance().getCurrentFps();
        GuiUtil.heading(ctx, fps + " FPS", x + 8, y + 5, t.text);

        StringBuilder right = new StringBuilder();
        if (m.bool("showLow") && ClientState.onePercentLowFps > 0) {
            right.append("1% ").append(ClientState.onePercentLowFps);
        }
        if (m.bool("showMs")) {
            if (!right.isEmpty()) right.append(" \u00B7 ");
            right.append(String.format(Locale.ROOT, "%.1fms", ClientState.avgFrameMs));
        }
        if (!right.isEmpty()) {
            String rs = right.toString();
            GuiUtil.small(ctx, rs, x + w - 8 - GuiUtil.smallWidth(rs), y + 6, t.muted);
        }

        int gx = x + 8, gy = y + 19, gw = w - 16, gh = Math.max(16, h - 25);
        GuiUtil.fillRounded(ctx, gx, gy, gw, gh, 4, GuiUtil.alpha(t.bg, 140));

        int n = ClientState.GRAPH_SAMPLES;
        int head = ClientState.graphHead;
        int maxVal = Math.max(60, fps);
        for (int i = 0; i < n; i++) {
            int v = ClientState.FPS_HISTORY[i];
            if (v > maxVal) maxVal = v;
        }
        float prevX = -1f, prevY = -1f;
        for (int i = 0; i < n; i++) {
            int idx = (head + 1 + i) % n;
            int v = ClientState.FPS_HISTORY[idx];
            if (v <= 0 && ModuleManager.renderingHudEditor) {
                v = (int) (180 + Math.sin(i * 0.25) * 40);
                maxVal = 240;
            }
            float px = gx + 2 + (float) i / (n - 1) * (gw - 4);
            float frac = MathHelper.clamp((float) v / Math.max(1f, (float) maxVal), 0f, 1f);
            float py = gy + gh - 2 - frac * (gh - 5);
            if (prevX >= 0f) {
                GuiUtil.drawSmoothLine(ctx, prevX, prevY, px, py, accent);
            }
            prevX = px;
            prevY = py;
        }
    }

    private static void renderCps(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        int lmb = ClientState.cps(true);
        int rmb = ClientState.cps(false);
        String text = m.bool("right") ? (lmb + " | " + rmb + " CPS") : (lmb + " CPS");
        GuiUtil.centeredHeading(ctx, text, x + w / 2, y + 6, t.text);
    }

    private static void renderCpsGraph(DrawContext ctx, Module m, int x, int y, int w, int h) {
        if (!LauncherGuard.checkPremiumGate(0x74)) return;
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        int lmb = ClientState.cps(true);
        int rmb = ClientState.cps(false);
        GuiUtil.heading(ctx, "CPS", x + 8, y + 5, accent);
        String stat = m.bool("showRmb") ? (lmb + "L / " + rmb + "R") : (lmb + " LMB");
        GuiUtil.small(ctx, stat, x + w - 8 - GuiUtil.smallWidth(stat), y + 6, t.text);

        int gx = x + 8, gy = y + 18, gw = w - 16, gh = Math.max(14, h - 24);
        GuiUtil.fillRounded(ctx, gx, gy, gw, gh, 4, GuiUtil.alpha(t.bg, 140));

        int n = ClientState.GRAPH_SAMPLES;
        int head = ClientState.graphHead;
        int maxVal = 14;
        for (int i = 0; i < n; i++) {
            maxVal = Math.max(maxVal, ClientState.CPS_LMB_HISTORY[i]);
            if (m.bool("showRmb")) maxVal = Math.max(maxVal, ClientState.CPS_RMB_HISTORY[i]);
        }
        float pLx = -1f, pLy = -1f, pRx = -1f, pRy = -1f;
        for (int i = 0; i < n; i++) {
            int idx = (head + 1 + i) % n;
            int vl = ClientState.CPS_LMB_HISTORY[idx];
            int vr = ClientState.CPS_RMB_HISTORY[idx];
            if (ModuleManager.renderingHudEditor && vl == 0 && vr == 0) {
                vl = (int) (7 + Math.sin(i * 0.35) * 4);
                vr = (int) (4 + Math.cos(i * 0.28) * 3);
            }
            float px = gx + 2 + (float) i / (n - 1) * (gw - 4);
            float pyL = gy + gh - 2 - MathHelper.clamp((float) vl / maxVal, 0f, 1f) * (gh - 5);
            if (pLx >= 0f) GuiUtil.drawSmoothLine(ctx, pLx, pLy, px, pyL, accent);
            pLx = px; pLy = pyL;
            if (m.bool("showRmb")) {
                float pyR = gy + gh - 2 - MathHelper.clamp((float) vr / maxVal, 0f, 1f) * (gh - 5);
                if (pRx >= 0f) GuiUtil.drawSmoothLine(ctx, pRx, pRy, px, pyR, t.success);
                pRx = px; pRy = pyR;
            }
        }
    }

    private static void renderSpeedometer(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        double spd = m.bool("includeY") ? ClientState.speedBps3d : ClientState.speedBps;
        String val = String.format(Locale.ROOT, "%.2f", spd);
        String unit = " b/s";
        int totalW = GuiUtil.headingWidth(val) + GuiUtil.smallWidth(unit);
        int sx = x + Math.max(6, (w - totalW) / 2);
        GuiUtil.heading(ctx, val, sx, y + 6, t.text);
        GuiUtil.small(ctx, unit, sx + GuiUtil.headingWidth(val), y + 6, t.muted);
    }

    private static void renderBiomeHud(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        String b = formatBiomeName(readBiomeRaw(MinecraftClient.getInstance()));
        GuiUtil.centeredHeading(ctx, GuiUtil.trimHeading(b, w - 12), x + w / 2, y + 6, t.text);
    }

    private static void renderServerHud(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        String srv = readServerAddress(MinecraftClient.getInstance());
        GuiUtil.centeredHeading(ctx, GuiUtil.trimHeading(srv, w - 12), x + w / 2, y + 6, Theme.effectiveAccent(t, 0L));
    }

    private static void renderSessionTimer(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        GuiUtil.centeredHeading(ctx, formatSessionTimer(), x + w / 2, y + 6, t.text);
    }

    private static void renderDayCounter(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        long day = (c != null && c.world != null) ? (c.world.getTime() / 24000L) : 0L;
        GuiUtil.centeredHeading(ctx, "Day " + day, x + w / 2, y + 6, t.text);
    }

    private static void renderArrowCounter(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        int cnt = ModuleManager.renderingHudEditor ? 64 : countArrows(MinecraftClient.getInstance());
        ctx.drawItem(new ItemStack(Items.ARROW), x + 5, y + 3);
        int col = cnt == 0 ? t.danger : (cnt <= 8 ? t.warning : t.text);
        GuiUtil.heading(ctx, String.valueOf(cnt), x + 24, y + 7, col);
    }

    private static void renderSaturationHud(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int food = c.player != null ? c.player.getHungerManager().getFoodLevel() : 20;
        float sat = c.player != null ? c.player.getHungerManager().getSaturationLevel() : 12.0f;
        GuiUtil.small(ctx, "Food " + food, x + 8, y + 4, t.text);
        String satTxt = String.format(Locale.ROOT, "Sat %.1f", sat);
        GuiUtil.small(ctx, satTxt, x + w - 8 - GuiUtil.smallWidth(satTxt), y + 4, t.warning);
        int barW = Math.max(20, w - 16);
        GuiUtil.fillRounded(ctx, x + 8, y + 15, barW, 4, 2, GuiUtil.alpha(t.border, 140));
        float frac = MathHelper.clamp(sat / 20f, 0f, 1f);
        if (frac > 0.01f) {
            GuiUtil.fillRounded(ctx, x + 8, y + 15, Math.max(3, Math.round(barW * frac)), 4, 2, t.warning);
        }
    }

    private static void renderPackDisplay(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        String name = readCustomPackName(MinecraftClient.getInstance());
        if (name.isEmpty()) name = "LowCore Pack";
        GuiUtil.centeredHeading(ctx, GuiUtil.trimHeading(name, w - 12), x + w / 2, y + 6, t.text);
    }

    private static void renderToggleSneak(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        String label = ClientState.toggleSneakActive ? "Sneak (Toggled)" : "Sneaking";
        GuiUtil.centeredSmall(ctx, label, x + w / 2, y + 6, Theme.effectiveAccent(t, 0L));
    }

    private static String readPingText(MinecraftClient c) {
        int ping = readPingMs(c);
        return ping >= 0 ? ping + " ms" : (c.isInSingleplayer() ? "Local" : "-- ms");
    }

    private static int readPingMs(MinecraftClient c) {
        try {
            if (c != null && c.player != null && c.getNetworkHandler() != null && c.player.getUuid() != null) {
                PlayerListEntry entry = c.getNetworkHandler().getPlayerListEntry(c.player.getUuid());
                if (entry != null) return entry.getLatency();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static void renderPing(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int ping = readPingMs(c);
        String val = readPingText(c);
        int col = ping < 0 ? t.success : (ping <= 60 ? t.success : (ping <= 140 ? t.warning : t.danger));
        GuiUtil.centeredHeading(ctx, val, x + w / 2, y + 6, col);
    }

    private static void renderMemory(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        Runtime rt = Runtime.getRuntime();
        long max = Math.max(1L, rt.maxMemory());
        long used = Math.max(0L, rt.totalMemory() - rt.freeMemory());
        long usedMb = used / (1024L * 1024L);
        long maxMb = max / (1024L * 1024L);
        float pct = MathHelper.clamp((float) used / (float) max, 0f, 1f);
        int barCol = pct < 0.72f ? t.success : (pct < 0.88f ? t.warning : t.danger);

        GuiUtil.small(ctx, "RAM " + usedMb + "/" + maxMb + "MB", x + 8, y + 5, t.text);
        int barW = Math.max(20, w - 16);
        GuiUtil.fillRounded(ctx, x + 8, y + 16, barW, 4, 2, GuiUtil.alpha(t.border, 150));
        GuiUtil.fillRounded(ctx, x + 8, y + 16, Math.max(2, Math.round(barW * pct)), 4, 2, barCol);
    }

    public static String fullDirection(float yaw) {
        float norm = MathHelper.wrapDegrees(yaw);
        if (norm < 0) norm += 360f;
        int idx = Math.round(norm / 90f) % 4;
        return switch (idx) {
            case 0 -> "South (+Z)";
            case 1 -> "West (-X)";
            case 2 -> "North (-Z)";
            default -> "East (+X)";
        };
    }

    private static void measureCoordinates(Module m, MinecraftClient c) {
        int lines = 3
                + (m.bool("direction") ? 1 : 0)
                + (m.bool("chunk") ? 1 : 0)
                + (m.bool("biome") ? 1 : 0)
                + (m.bool("dimension") ? 1 : 0);
        int maxVal = GuiUtil.smallWidth("West (-X)");
        if (c != null && c.player != null) {
            maxVal = Math.max(maxVal, GuiUtil.smallWidth(String.valueOf(c.player.getBlockX())));
            maxVal = Math.max(maxVal, GuiUtil.smallWidth(String.valueOf(c.player.getBlockZ())));
            if (m.bool("biome") && c.world != null) {
                String biome = formatBiomeName(readBiomeRaw(c));
                maxVal = Math.max(maxVal, GuiUtil.smallWidth(biome));
            }
        }
        m.hudWidth = Math.max(106, 36 + maxVal + 10);
        m.hudHeight = lines * 11 + 10;
    }

    private static void renderCoordinates(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int cy = y + 6;
        int lx = x + 8;
        int vx = x + 34;
        int bx = c.player != null ? c.player.getBlockX() : 0;
        int by = c.player != null ? c.player.getBlockY() : 79;
        int bz = c.player != null ? c.player.getBlockZ() : 0;
        String dir = c.player != null ? fullDirection(c.player.getYaw()) : "West (-X)";

        GuiUtil.small(ctx, "X", lx, cy, t.muted);
        GuiUtil.text(ctx, String.valueOf(bx), vx, cy, t.text);
        cy += 11;
        GuiUtil.small(ctx, "Y", lx, cy, t.muted);
        GuiUtil.text(ctx, String.valueOf(by), vx, cy, t.text);
        cy += 11;
        GuiUtil.small(ctx, "Z", lx, cy, t.muted);
        GuiUtil.text(ctx, String.valueOf(bz), vx, cy, t.text);
        cy += 11;
        if (m.bool("direction")) {
            GuiUtil.small(ctx, "Dir", lx, cy, t.muted);
            GuiUtil.text(ctx, dir, vx, cy, t.text);
            cy += 11;
        }
        if (m.bool("chunk") && c.player != null) {
            GuiUtil.small(ctx, "Chk", lx, cy, t.muted);
            GuiUtil.small(ctx, (bx >> 4) + ", " + (bz >> 4), vx, cy, t.text);
            cy += 11;
        }
        if (m.bool("biome") && c.player != null && c.world != null) {
            GuiUtil.small(ctx, "Bio", lx, cy, t.muted);
            GuiUtil.small(ctx, formatBiomeName(readBiomeRaw(c)), vx, cy, t.text);
            cy += 11;
        }
        if (m.bool("dimension") && c.world != null) {
            String dim = formatBiomeName(c.world.getRegistryKey().getValue().getPath());
            GuiUtil.small(ctx, "Dim", lx, cy, t.muted);
            GuiUtil.small(ctx, dim, vx, cy, t.text);
        }
    }

    private static void renderCompass(DrawContext ctx, int x, int y, int w, int h) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        float yaw = c.player == null ? 0f : MathHelper.wrapDegrees(c.player.getYaw());
        if (yaw < 0) yaw += 360f;
        int deg = Math.round(yaw) % 360;
        String dir = GuiUtil.facing(yaw);

        int cx = x + w / 2;
        GuiUtil.centeredHeading(ctx, dir + "  " + deg + "\u00B0", cx, y + 6, t.text);
        GuiUtil.fillRounded(ctx, x + 12, y + h - 4, w - 24, 2, 1, GuiUtil.alpha(t.border, 140));
        GuiUtil.fillCircle(ctx, cx, y + h - 3, 2, Theme.effectiveAccent(t, 0L));
    }

    private static void renderKeystrokes(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int kx = x + 3;
        int ky = y + 2;
        int s = 20;
        int g = 2;

        boolean wDown = c.options.forwardKey.isPressed();
        boolean aDown = c.options.leftKey.isPressed();
        boolean sDown = c.options.backKey.isPressed();
        boolean dDown = c.options.rightKey.isPressed();
        boolean spaceDown = c.options.jumpKey.isPressed();
        boolean sprintKey = c.options.sprintKey.isPressed();
        boolean sprinting = c.player != null && c.player.isSprinting();
        boolean lmb = c.options.attackKey.isPressed();
        boolean rmb = c.options.useKey.isPressed();

        drawKey(ctx, t, "W", null, kx + s + g, ky, s, s, wDown);
        drawKey(ctx, t, "A", null, kx, ky + s + g, s, s, aDown);
        drawKey(ctx, t, "S", null, kx + s + g, ky + s + g, s, s, sDown);
        drawKey(ctx, t, "D", null, kx + (s + g) * 2, ky + s + g, s, s, dDown);

        int nextY = ky + (s + g) * 2;
        int rowW = s * 3 + g * 2;
        if (m.bool("mouse")) {
            int mw = (rowW - g) / 2;
            drawKey(ctx, t, "LMB", ClientState.cps(true) + " CPS", kx, nextY, mw, 22, lmb);
            drawKey(ctx, t, "RMB", ClientState.cps(false) + " CPS", kx + mw + g, nextY, mw, 22, rmb);
            nextY += 24;
        }
        if (m.bool("space")) {
            drawSpaceKey(ctx, t, kx, nextY, rowW, 12, spaceDown);
            nextY += 14;
        }
        if (m.bool("sprint")) {
            boolean sprintActive = sprinting || sprintKey;
            drawKey(ctx, t, sprinting ? "SPRINTING" : "SPRINT", null, kx, nextY, rowW, 13, sprintActive);
        }
    }

    private static void drawKey(DrawContext ctx, Theme t, String label, String sub, int x, int y, int w, int h, boolean pressed) {
        if (pressed) {
            int accent = Theme.effectiveAccent(t, 0L);
            GuiUtil.fillRounded(ctx, x, y, w, h, 5, 0xECFFFFFF);
            GuiUtil.drawRoundedBorder(ctx, x, y, w, h, 5, GuiUtil.alpha(accent, 210));
        } else {
            GuiUtil.drawSmoothGlass(ctx, t, x, y, w, h, 5, t.light ? 208 : 148, t.glassRim);
        }
        int fg = pressed ? 0xFF0E121B : t.text;
        if (sub == null) {
            int tx = x + (w - GuiUtil.smallWidth(label)) / 2;
            int ty = y + (h - 7) / 2;
            GuiUtil.small(ctx, label, tx, ty, fg);
        } else {
            GuiUtil.centeredSmall(ctx, label, x + w / 2, y + 3, fg);
            GuiUtil.centeredSmall(ctx, sub, x + w / 2, y + 12, pressed ? 0xCC0E121B : t.muted);
        }
    }

    private static void drawSpaceKey(DrawContext ctx, Theme t, int x, int y, int w, int h, boolean pressed) {
        if (pressed) {
            GuiUtil.fillRounded(ctx, x, y, w, h, 5, 0xECFFFFFF);
            GuiUtil.drawRoundedBorder(ctx, x, y, w, h, 5, 0xFFFFFFFF);
        } else {
            GuiUtil.drawSmoothGlass(ctx, t, x, y, w, h, 5, t.light ? 208 : 148, t.glassRim);
        }
        int barW = Math.max(16, w / 2);
        int bx = x + (w - barW) / 2;
        int by = y + h / 2;
        GuiUtil.fillRounded(ctx, bx, by, barW, 2, 1, pressed ? 0xFF0E121B : GuiUtil.alpha(t.text, 220));
    }

    private static void measureArmorStatus(Module m, MinecraftClient c) {
        int items = 0;
        if (c != null && c.player != null) {
            if (m.bool("held") && !c.player.getMainHandStack().isEmpty()) items++;
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                if (!c.player.getEquippedStack(slot).isEmpty()) items++;
            }
        }
        if (items == 0 && ModuleManager.renderingHudEditor) items = 4;
        items = Math.max(1, items);
        if (m.setting("layout").getInt() == 1) {
            m.hudWidth = items * 42 + 10;
            m.hudHeight = 24;
        } else {
            m.hudWidth = 62;
            m.hudHeight = items * 18 + 8;
        }
    }

    private static void renderArmorStatus(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        List<ItemStack> stacks = new ArrayList<>();
        if (c.player != null) {
            if (m.bool("held") && !c.player.getMainHandStack().isEmpty()) {
                stacks.add(c.player.getMainHandStack());
            }
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                ItemStack st = c.player.getEquippedStack(slot);
                if (!st.isEmpty()) stacks.add(st);
            }
        }
        if (stacks.isEmpty()) {
            if (!ModuleManager.renderingHudEditor) return;
            stacks.add(new ItemStack(Items.DIAMOND_HELMET));
            stacks.add(new ItemStack(Items.DIAMOND_CHESTPLATE));
            stacks.add(new ItemStack(Items.DIAMOND_LEGGINGS));
            stacks.add(new ItemStack(Items.DIAMOND_BOOTS));
        }
        boolean horiz = m.setting("layout").getInt() == 1;
        boolean useColors = m.bool("colors");
        int cx = x + 6;
        int cy = y + 4;
        for (ItemStack st : stacks) {
            ctx.drawItem(st, cx, cy);
            String label = st.isDamageable()
                    ? Math.max(0, Math.round((1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage())) * 100f)) + "%"
                    : "x" + st.getCount();
            int col = t.text;
            if (useColors && st.isDamageable()) {
                float pct = 1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage());
                col = pct > 0.5f ? t.success : (pct > 0.25f ? t.warning : t.danger);
            }
            if (horiz) {
                GuiUtil.small(ctx, label, cx + 18, cy + 5, col);
                cx += 42;
            } else {
                GuiUtil.text(ctx, label, cx + 21, cy + 4, col);
                cy += 18;
            }
        }
    }

    private static void renderArmorBar(DrawContext ctx, Module m, int x, int y, int w, int h) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int totalArmor = c.player != null ? c.player.getArmor() : 0;
        if (totalArmor == 0 && ModuleManager.renderingHudEditor) totalArmor = 16;
        float frac = MathHelper.clamp(totalArmor / 20f, 0f, 1f);
        int pad = 8;
        int barW = Math.max(30, w - pad * 2);
        GuiUtil.fillRounded(ctx, x + pad, y + h - 6, barW, 3, 1, GuiUtil.alpha(t.border, 160));
        if (frac > 0f) {
            GuiUtil.fillRounded(ctx, x + pad, y + h - 6, Math.max(3, Math.round(barW * frac)), 3, 1, Theme.effectiveAccent(t, 0L));
        }
        if (m.bool("numbers")) {
            GuiUtil.small(ctx, totalArmor + " / 20 Armor", x + pad, y + 2, t.text);
        }
    }

    private static void measurePotions(Module m, MinecraftClient c) {
        int count = 0;
        int maxW = 86;
        if (c != null && c.player != null) {
            for (StatusEffectInstance inst : c.player.getStatusEffects()) {
                if (!m.bool("ambient") && inst.isAmbient()) continue;
                String name = Text.translatable(inst.getTranslationKey()).getString();
                String amp = (m.bool("amplifier") && inst.getAmplifier() > 0)
                        ? " " + GuiUtil.roman(inst.getAmplifier() + 1) : "";
                maxW = Math.max(maxW, GuiUtil.width(name + amp));
                count++;
            }
        }
        if (count == 0 && ModuleManager.renderingHudEditor) count = 2;
        int rowH = m.bool("time") ? 20 : 12;
        m.hudWidth = Math.max(108, maxW + 24);
        m.hudHeight = Math.max(22, Math.max(1, count) * rowH + 10);
    }

    private static String formatPotionClock(int ticks) {
        if (ticks < 0) return "\u221E";
        int secs = ticks / 20;
        int mins = secs / 60;
        return String.format(Locale.ROOT, "%d:%02d", mins, secs % 60);
    }

    private static void renderPotions(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        boolean showTime = m.bool("time");
        int rowH = showTime ? 20 : 12;
        int cy = y + 6;
        int drawn = 0;
        if (c.player != null) {
            for (StatusEffectInstance inst : c.player.getStatusEffects()) {
                if (!m.bool("ambient") && inst.isAmbient()) continue;
                String name = Text.translatable(inst.getTranslationKey()).getString();
                String amp = (m.bool("amplifier") && inst.getAmplifier() > 0)
                        ? " " + GuiUtil.roman(inst.getAmplifier() + 1) : "";
                int effColor = 0xFF38BDF8;
                try {
                    effColor = inst.getEffectType().value().getColor() | 0xFF000000;
                } catch (Throwable ignored) {
                }
                GuiUtil.fillCircle(ctx, x + 11, cy + (showTime ? 7 : 4), 3, effColor);
                GuiUtil.text(ctx, GuiUtil.trim(name + amp, 120), x + 19, cy, t.text);
                if (showTime) {
                    GuiUtil.small(ctx, formatPotionClock(inst.getDuration()), x + 19, cy + 10, t.muted);
                }
                cy += rowH;
                drawn++;
            }
        }
        if (drawn == 0 && ModuleManager.renderingHudEditor) {
            GuiUtil.fillCircle(ctx, x + 11, cy + (showTime ? 7 : 4), 3, 0xFF38BDF8);
            GuiUtil.text(ctx, "Speed II", x + 19, cy, t.text);
            if (showTime) GuiUtil.small(ctx, "2:45", x + 19, cy + 10, t.muted);
            cy += rowH;
            GuiUtil.fillCircle(ctx, x + 11, cy + (showTime ? 7 : 4), 3, 0xFFEF4444);
            GuiUtil.text(ctx, "Strength II", x + 19, cy, t.text);
            if (showTime) GuiUtil.small(ctx, "1:18", x + 19, cy + 10, t.muted);
        }
    }

    private record ScoreLine(String label, int score) {
    }

    private static List<ScoreLine> readScoreboard(MinecraftClient c) {
        if (c == null || c.world == null) return List.of();
        try {
            Scoreboard sb = c.world.getScoreboard();
            if (sb == null) return List.of();
            ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
            if (obj == null) return List.of();
            List<ScoreLine> out = new ArrayList<>();
            for (ScoreboardEntry entry : sb.getScoreboardEntries(obj)) {
                if (entry == null || entry.hidden()) continue;
                String text = entry.display() != null ? entry.display().getString() : entry.owner();
                out.add(new ScoreLine(text != null ? text : "", entry.value()));
            }
            out.sort(Comparator.comparingInt(ScoreLine::score).reversed());
            return out;
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static void renderScoreboard(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        String title = "Scoreboard";
        try {
            if (c != null && c.world != null && c.world.getScoreboard() != null) {
                ScoreboardObjective obj = c.world.getScoreboard().getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
                if (obj != null && obj.getDisplayName() != null) {
                    String s = obj.getDisplayName().getString();
                    if (s != null && !s.isBlank()) title = s;
                }
            }
        } catch (Throwable ignored) {
        }
        GuiUtil.heading(ctx, GuiUtil.trimHeading(title, w - 16), x + 8, y + 5, Theme.effectiveAccent(t, 0L));
        List<ScoreLine> lines = readScoreboard(c);
        int cy = y + 18;
        if (lines.isEmpty()) {
            if (!ModuleManager.renderingHudEditor) return;
            GuiUtil.small(ctx, "Rank: Champion", x + 8, cy, t.text);
            GuiUtil.small(ctx, "Kills: 14", x + 8, cy + 11, t.text);
            GuiUtil.small(ctx, "play.lowcore.gg", x + 8, cy + 22, t.muted);
            return;
        }
        int maxLines = Math.max(1, (int) Math.round(m.number("lines")));
        boolean hideScores = m.bool("hideScores");
        int shown = Math.min(maxLines, lines.size());
        for (int i = 0; i < shown; i++) {
            ScoreLine line = lines.get(i);
            GuiUtil.small(ctx, GuiUtil.trim(line.label(), w - (hideScores ? 16 : 42)), x + 8, cy, t.text);
            if (!hideScores) {
                String sc = String.valueOf(line.score());
                GuiUtil.small(ctx, sc, x + w - 8 - GuiUtil.smallWidth(sc), cy, t.danger);
            }
            cy += 11;
        }
    }

    private static void renderCrosshair(DrawContext ctx, Module m, int x, int y, int w, int h) {
        int cx = x + w / 2;
        int cy = y + h / 2;
        int style = m.setting("shape").getInt();
        int len = Math.max(1, (int) Math.round(m.number("size")));
        int gap = Math.max(0, (int) Math.round(m.number("gap")));
        int thick = Math.max(1, (int) Math.round(m.number("thickness")));
        boolean outline = m.bool("outline");
        int col = m.color("color");
        int outCol = m.color("outlineColor");
        int half = thick / 2;

        if (style == 1) {
            int r = Math.max(1, thick);
            if (outline) GuiUtil.fillCircle(ctx, cx, cy, r + 1, outCol);
            GuiUtil.fillCircle(ctx, cx, cy, r, col);
            return;
        }
        if (style == 2) {
            int r = gap + len;
            GuiUtil.drawRoundedBorder(ctx, cx - r, cy - r, r * 2, r * 2, r, col);
            GuiUtil.fillCircle(ctx, cx, cy, 1, col);
            return;
        }
        if (outline) {
            if (style != 3) ctx.fill(cx - half - 1, cy - gap - len - 1, cx - half + thick + 1, cy - gap + 1, outCol);
            ctx.fill(cx - half - 1, cy + gap - 1, cx - half + thick + 1, cy + gap + len + 1, outCol);
            ctx.fill(cx - gap - len - 1, cy - half - 1, cx - gap + 1, cy - half + thick + 1, outCol);
            ctx.fill(cx + gap - 1, cy - half - 1, cx + gap + len + 1, cy - half + thick + 1, outCol);
        }
        if (style != 3) ctx.fill(cx - half, cy - gap - len, cx - half + thick, cy - gap, col);
        ctx.fill(cx - half, cy + gap, cx - half + thick, cy + gap + len, col);
        ctx.fill(cx - gap - len, cy - half, cx - gap, cy - half + thick, col);
        ctx.fill(cx + gap, cy - half, cx + gap + len, cy - half + thick, col);
    }

    private static void renderWaypoints(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        GuiUtil.heading(ctx, "Waypoints", x + 8, y + 4, accent);
        MinecraftClient c = MinecraftClient.getInstance();
        int cy = y + 17;
        if (ConfigManager.waypoints.isEmpty()) {
            if (!ModuleManager.renderingHudEditor) return;
            GuiUtil.fillCircle(ctx, x + 10, cy + 4, 2, accent);
            GuiUtil.small(ctx, "Base", x + 16, cy, t.text);
            GuiUtil.small(ctx, "142m", x + w - 8 - GuiUtil.smallWidth("142m"), cy, t.muted);
            cy += 11;
            GuiUtil.fillCircle(ctx, x + 10, cy + 4, 2, t.success);
            GuiUtil.small(ctx, "Portal", x + 16, cy, t.text);
            GuiUtil.small(ctx, "38m", x + w - 8 - GuiUtil.smallWidth("38m"), cy, t.muted);
            return;
        }
        int shown = Math.min(5, ConfigManager.waypoints.size());
        for (int i = 0; i < shown; i++) {
            ConfigManager.Waypoint wp = ConfigManager.waypoints.get(i);
            GuiUtil.fillCircle(ctx, x + 10, cy + 4, 2, wp.color | 0xFF000000);
            String dist = c.player != null
                    ? String.format(Locale.ROOT, "%.0fm", Math.hypot(wp.x - c.player.getX(), wp.z - c.player.getZ()))
                    : "--";
            GuiUtil.small(ctx, GuiUtil.trim(wp.name, w - 58), x + 16, cy, t.text);
            GuiUtil.small(ctx, dist, x + w - 8 - GuiUtil.smallWidth(dist), cy, t.muted);
            cy += 11;
        }
    }

    private static void renderAttackIndicator(DrawContext ctx, Module m, int x, int y, int w, int h) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        float prog = (ModuleManager.renderingHudEditor && (c.player == null || c.player.getAttackCooldownProgress(0.5f) >= 0.99f))
                ? 0.65f
                : (c.player != null ? c.player.getAttackCooldownProgress(0.5f) : 1.0f);
        int barW = w - 4;
        GuiUtil.fillRounded(ctx, x + 2, y + 3, barW, 4, 2, GuiUtil.alpha(t.bg, 210));
        GuiUtil.fillRounded(ctx, x + 2, y + 3, Math.max(2, Math.round(barW * MathHelper.clamp(prog, 0f, 1f))), 4, 2, m.color("color"));
    }

    private static void renderCombo(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        int cur = (ModuleManager.renderingHudEditor && ClientState.combo == 0) ? 4 : ClientState.combo;
        int mx = Math.max(cur, ClientState.maxCombo);
        GuiUtil.small(ctx, "COMBO", x + 8, y + 6, t.muted);
        GuiUtil.heading(ctx, cur + "  (max " + mx + ")", x + 44, y + 6, m.color("color"));
    }

    private static void renderReach(DrawContext ctx, Module m, int x, int y) {
        double last = (ModuleManager.renderingHudEditor && ClientState.lastReach <= 0.01) ? 2.84 : ClientState.lastReach;
        double mx = Math.max(last, ClientState.maxReach);
        String s = String.format(Locale.ROOT, "Reach %.2fb  (%.2f)", last, mx);
        GuiUtil.small(ctx, s, x + 8, y + 6, m.color("color"));
    }

    private static void renderTarget(DrawContext ctx, Module m, int x, int y, int w, int h) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int accent = Theme.effectiveAccent(t, 0L);

        boolean hasLive = (ClientState.lastTarget instanceof LivingEntity living && living.isAlive());
        if (!hasLive && !ModuleManager.renderingHudEditor) return;

        String rawName;
        float hp;
        float maxHp;
        float abs;
        String distText;
        int comboCount;

        if (hasLive) {
            LivingEntity target = (LivingEntity) ClientState.lastTarget;
            rawName = target.getName() != null ? target.getName().getString() : "Player";
            hp = target.getHealth();
            maxHp = Math.max(1f, target.getMaxHealth());
            abs = target.getAbsorptionAmount();
            if (ClientState.animatedTargetHp < 0f) ClientState.animatedTargetHp = hp;
            ClientState.animatedTargetHp += (hp - ClientState.animatedTargetHp) * 0.25f;
            distText = c.player != null ? String.format(Locale.ROOT, "%.1fm", c.player.distanceTo(target)) : "--";
            comboCount = ClientState.combo;
        } else {
            rawName = "Opponent";
            hp = 13.5f;
            maxHp = 20.0f;
            abs = 4.0f;
            ClientState.animatedTargetHp = hp;
            distText = "3.2m";
            comboCount = 3;
        }

        // Smooth floating COMBO pill above top-right
        if (m.bool("comboBadge") && comboCount > 0) {
            String comboLabel = comboCount + " COMBO";
            int cw = GuiUtil.smallWidth(comboLabel) + 14;
            int cx = x + w - cw - 6;
            int cy = y - 16;
            GuiUtil.drawSmoothGlass(ctx, t, cx, cy, cw, 13, 6, 210, GuiUtil.alpha(accent, 210));
            GuiUtil.centeredSmall(ctx, comboLabel, cx + cw / 2, cy + 3, accent);
        }

        // Smooth studio monogram avatar medallion (zero blocky pixel-art rectangles)
        int avX = x + 8;
        int avY = y + 9;
        int avS = 32;
        GuiUtil.fillRoundedGradient(ctx, avX, avY, avS, avS, 9,
                GuiUtil.alpha(accent, 88), GuiUtil.alpha(t.surface, 235));
        GuiUtil.drawRoundedBorder(ctx, avX, avY, avS, avS, 9, GuiUtil.alpha(accent, 210));
        String initial = rawName.isEmpty() ? "?" : rawName.substring(0, 1).toUpperCase(Locale.ROOT);
        GuiUtil.centeredHeading(ctx, initial, avX + avS / 2, avY + 12, t.text);

        int infoX = avX + avS + 9;
        int infoW = Math.max(40, w - (infoX - x) - 8);
        String name = GuiUtil.trimHeading(rawName, infoW);
        GuiUtil.heading(ctx, name, infoX, y + 7, t.text);

        GuiUtil.small(ctx, "HP", infoX, y + 20, accent);
        String hpStr = abs > 0.1f
                ? String.format(Locale.ROOT, "%.1f +%.0f", hp, abs)
                : String.format(Locale.ROOT, "%.1f", hp);
        GuiUtil.heading(ctx, hpStr, infoX + GuiUtil.smallWidth("HP") + 4, y + 19, t.text);

        int distW = GuiUtil.smallWidth(distText) + 10;
        int distX = x + w - distW - 8;
        GuiUtil.fillRounded(ctx, distX, y + 18, distW, 12, 5, GuiUtil.alpha(accent, 52));
        GuiUtil.centeredSmall(ctx, distText, distX + distW / 2, y + 20, t.text);

        if (m.bool("bar")) {
            float frac = MathHelper.clamp((hasLive ? ClientState.animatedTargetHp : hp) / maxHp, 0f, 1f);
            int barCol = frac > 0.55f ? t.success : (frac > 0.25f ? t.warning : t.danger);
            GuiUtil.fillRounded(ctx, infoX, y + 36, infoW, 5, 2, GuiUtil.alpha(t.bg, 185));
            GuiUtil.fillRounded(ctx, infoX, y + 36, Math.max(4, Math.round(infoW * frac)), 5, 2, barCol);
        }
    }

    private static void renderHitMarker(DrawContext ctx, Module m, int x, int y, int w, int h) {
        long now = System.currentTimeMillis();
        if (now > ClientState.hitMarkerUntil && !ModuleManager.renderingHudEditor) return;
        int cx = x + w / 2;
        int cy = y + h / 2;
        int size = Math.max(3, (int) Math.round(m.number("size")));
        int col = m.color("color");
        GuiUtil.drawSmoothLine(ctx, cx - size, cy - size, cx - 2, cy - 2, col);
        GuiUtil.drawSmoothLine(ctx, cx + 2, cy - 2, cx + size, cy - size, col);
        GuiUtil.drawSmoothLine(ctx, cx - size, cy + size, cx - 2, cy + 2, col);
        GuiUtil.drawSmoothLine(ctx, cx + 2, cy + 2, cx + size, cy + size, col);
    }

    private static void renderTotemCounter(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        GuiUtil.heading(ctx, "Totem Pops", x + 8, y + 4, accent);
        List<ClientState.TotemEntry> entries = ClientState.getTotemPops();
        int cy = y + 17;
        if (entries.isEmpty()) {
            if (!ModuleManager.renderingHudEditor) return;
            GuiUtil.small(ctx, "RivalPvP", x + 8, cy, t.text);
            GuiUtil.small(ctx, "-3", x + w - 8 - GuiUtil.smallWidth("-3"), cy, t.warning);
            cy += 12;
            GuiUtil.small(ctx, "CrystalPro", x + 8, cy, t.text);
            GuiUtil.small(ctx, "-1", x + w - 8 - GuiUtil.smallWidth("-1"), cy, t.text);
            return;
        }
        int maxRows = Math.max(1, (int) Math.round(m.number("maxRows")));
        int shown = Math.min(maxRows, entries.size());
        for (int i = 0; i < shown; i++) {
            ClientState.TotemEntry e = entries.get(i);
            String pops = "-" + e.pops;
            int col = e.pops >= 4 ? t.danger : (e.pops >= 2 ? t.warning : t.text);
            GuiUtil.small(ctx, GuiUtil.trim(e.name, w - 42), x + 8, cy, t.text);
            GuiUtil.small(ctx, pops, x + w - 8 - GuiUtil.smallWidth(pops), cy, col);
            cy += 12;
        }
    }

    private static void renderCrystalSupply(DrawContext ctx, Module m, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x72)) return;
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int crystals = 0, obi = 0, totems = 0, xp = 0, gaps = 0, anchors = 0, glow = 0;
        if (c.player != null) {
            var inv = c.player.getInventory();
            int sz = inv.size();
            for (int i = 0; i < sz; i++) {
                ItemStack st = inv.getStack(i);
                if (st.isEmpty()) continue;
                int cnt = st.getCount();
                if (st.isOf(Items.END_CRYSTAL)) crystals += cnt;
                else if (st.isOf(Items.OBSIDIAN)) obi += cnt;
                else if (st.isOf(Items.TOTEM_OF_UNDYING)) totems += cnt;
                else if (st.isOf(Items.EXPERIENCE_BOTTLE)) xp += cnt;
                else if (st.isOf(Items.ENCHANTED_GOLDEN_APPLE) || st.isOf(Items.GOLDEN_APPLE)) gaps += cnt;
                else if (st.isOf(Items.RESPAWN_ANCHOR)) anchors += cnt;
                else if (st.isOf(Items.GLOWSTONE)) glow += cnt;
            }
        }

        boolean showAnchors = m.bool("anchors");
        Item[] icons = showAnchors
                ? new Item[]{Items.END_CRYSTAL, Items.OBSIDIAN, Items.TOTEM_OF_UNDYING, Items.EXPERIENCE_BOTTLE, Items.GOLDEN_APPLE, Items.RESPAWN_ANCHOR, Items.GLOWSTONE}
                : new Item[]{Items.END_CRYSTAL, Items.OBSIDIAN, Items.TOTEM_OF_UNDYING, Items.EXPERIENCE_BOTTLE, Items.GOLDEN_APPLE};
        int[] counts = showAnchors
                ? new int[]{crystals, obi, totems, xp, gaps, anchors, glow}
                : new int[]{crystals, obi, totems, xp, gaps};

        int ix = x + 6;
        int iy = y + 5;
        for (int i = 0; i < icons.length; i++) {
            ctx.drawItem(new ItemStack(icons[i]), ix, iy);
            int cnt = counts[i];
            String cs = String.valueOf(cnt);
            int col = cnt == 0 ? t.danger : (cnt <= 4 ? t.warning : t.text);
            GuiUtil.small(ctx, cs, ix + 15, iy + 8, col);
            ix += 28;
        }
    }

    private static void renderPearlCooldown(DrawContext ctx, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x75)) return;
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        MinecraftClient c = MinecraftClient.getInstance();
        int cy = y + 5;
        int drawn = 0;
        for (int i = 0; i < COOLDOWN_ITEMS.length; i++) {
            float prog = getItemCooldownProgress(c, COOLDOWN_ITEMS[i]);
            if (prog <= 0.01f) continue;
            drawCooldownRow(ctx, t, accent, COOLDOWN_ITEMS[i], COOLDOWN_LABELS[i], prog, x, cy, w);
            cy += 18;
            drawn++;
        }
        if (drawn == 0 && ModuleManager.renderingHudEditor) {
            drawCooldownRow(ctx, t, accent, Items.ENDER_PEARL, "Pearl", 0.62f, x, cy, w);
            cy += 18;
            drawCooldownRow(ctx, t, accent, Items.SHIELD, "Shield", 0.35f, x, cy, w);
        }
    }

    private static void drawCooldownRow(DrawContext ctx, Theme t, int accent, Item item, String label, float prog, int x, int y, int w) {
        ctx.drawItem(new ItemStack(item), x + 5, y);
        GuiUtil.small(ctx, label, x + 24, y + 1, t.text);
        String pct = Math.round(prog * 100f) + "%";
        GuiUtil.small(ctx, pct, x + w - 8 - GuiUtil.smallWidth(pct), y + 1, t.muted);
        int bw = Math.max(24, w - 32);
        GuiUtil.fillRounded(ctx, x + 24, y + 11, bw, 3, 1, GuiUtil.alpha(t.border, 140));
        GuiUtil.fillRounded(ctx, x + 24, y + 11, Math.max(3, Math.round(bw * MathHelper.clamp(prog, 0f, 1f))), 3, 1, accent);
    }

    private static void renderCombatTimer(DrawContext ctx, Module m, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x76)) return;
        Theme t = ModuleManager.theme();
        float total = Math.max(3f, (float) m.number("duration"));
        float left = ClientState.isInCombat() ? ClientState.combatSecondsLeft() : (ModuleManager.renderingHudEditor ? total * 0.6f : 0f);
        if (left <= 0f && !ModuleManager.renderingHudEditor) return;
        float frac = MathHelper.clamp(left / total, 0f, 1f);
        GuiUtil.small(ctx, "IN COMBAT", x + 8, y + 5, t.danger);
        String secStr = String.format(Locale.ROOT, "%.1fs", left);
        GuiUtil.heading(ctx, secStr, x + w - 8 - GuiUtil.headingWidth(secStr), y + 4, t.text);
        int bw = Math.max(20, w - 16);
        GuiUtil.fillRounded(ctx, x + 8, y + 17, bw, 4, 2, GuiUtil.alpha(t.bg, 180));
        GuiUtil.fillRounded(ctx, x + 8, y + 17, Math.max(3, Math.round(bw * frac)), 4, 2, t.danger);
    }

    private static void renderPotionAlert(DrawContext ctx, Module m, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x77)) return;
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int limitTicks = Math.max(100, (int) Math.round(m.number("thresholdSec")) * 20);
        int cy = y + 6;
        int drawn = 0;
        if (c.player != null) {
            for (StatusEffectInstance inst : c.player.getStatusEffects()) {
                int dur = inst.getDuration();
                if (dur <= 0 || dur > limitTicks) continue;
                String name = Text.translatable(inst.getTranslationKey()).getString();
                String rem = formatPotionClock(dur);
                GuiUtil.fillCircle(ctx, x + 11, cy + 4, 3, t.warning);
                GuiUtil.small(ctx, GuiUtil.trim(name + " expiring", w - 50), x + 18, cy, t.warning);
                GuiUtil.heading(ctx, rem, x + w - 8 - GuiUtil.headingWidth(rem), cy - 1, t.danger);
                cy += 14;
                if (++drawn >= 3) break;
            }
        }
        if (drawn == 0 && ModuleManager.renderingHudEditor) {
            GuiUtil.fillCircle(ctx, x + 11, cy + 4, 3, t.warning);
            GuiUtil.small(ctx, "Strength expiring", x + 18, cy, t.warning);
            GuiUtil.heading(ctx, "0:08", x + w - 8 - GuiUtil.headingWidth("0:08"), cy - 1, t.danger);
        }
    }

    private static void renderArmorWarning(DrawContext ctx, Module m, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x78)) return;
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        float thresh = (float) (m.number("thresholdPct") / 100.0);
        String pieceName = null;
        int lowestPct = 100;
        if (c.player != null) {
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                ItemStack st = c.player.getEquippedStack(slot);
                if (!st.isEmpty() && st.isDamageable()) {
                    float pct = 1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage());
                    if (pct <= thresh) {
                        int ip = Math.max(0, Math.round(pct * 100f));
                        if (ip < lowestPct) {
                            lowestPct = ip;
                            pieceName = st.getName().getString();
                        }
                    }
                }
            }
        }
        if (pieceName == null) {
            if (!ModuleManager.renderingHudEditor) return;
            pieceName = "Helmet";
            lowestPct = 12;
        }
        GuiUtil.fillCircle(ctx, x + 11, y + 12, 3, t.danger);
        GuiUtil.small(ctx, GuiUtil.trim("LOW: " + pieceName, w - 44), x + 18, y + 8, t.text);
        String pctStr = lowestPct + "%";
        GuiUtil.heading(ctx, pctStr, x + w - 8 - GuiUtil.headingWidth(pctStr), y + 7, t.danger);
    }

    private static void renderCombatStats(DrawContext ctx, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x79)) return;
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        int kills = ClientState.sessionKills;
        int deaths = ClientState.sessionDeaths;
        int streak = ClientState.killStreak;
        if (ModuleManager.renderingHudEditor && kills == 0 && deaths == 0) {
            kills = 12;
            deaths = 3;
            streak = 5;
        }
        double kd = deaths == 0 ? kills : ((double) kills / deaths);
        GuiUtil.heading(ctx, "PvP Stats", x + 8, y + 5, accent);
        String kdStr = String.format(Locale.ROOT, "%.2f KD", kd);
        GuiUtil.small(ctx, kdStr, x + w - 8 - GuiUtil.smallWidth(kdStr), y + 6, t.success);
        GuiUtil.small(ctx, "Kills: " + kills + "   Deaths: " + deaths, x + 8, y + 19, t.text);
        GuiUtil.small(ctx, "Streak: " + streak + "  (Best " + Math.max(streak, ClientState.bestKillStreak) + ")", x + 8, y + 31, t.muted);
    }

    private static void renderReplayHud(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        boolean active = ReplayEngine.isRecording();
        long sec = active ? (ReplayEngine.elapsedMs() / 1000L) : 84L;
        String clock = String.format(Locale.ROOT, "%02d:%02d", sec / 60L, sec % 60L);
        int dotCol = active && ((System.currentTimeMillis() / 500L) % 2L == 0L) ? t.danger : GuiUtil.alpha(t.danger, 140);
        GuiUtil.fillCircle(ctx, x + 10, y + 10, 3, dotCol);
        GuiUtil.small(ctx, "REC " + clock, x + 17, y + 6, t.text);
        String audioTag = active ? ReplayEngine.shortAudioLabel() : "G+M";
        int fpsVal = active ? (ReplayEngine.actualFps() > 0 ? ReplayEngine.actualFps() : ReplayEngine.targetFps()) : 20;
        String metaStr = fpsVal + "f · " + audioTag;
        GuiUtil.small(ctx, metaStr, x + w - 8 - GuiUtil.smallWidth(metaStr), y + 6,
                "MUTE".equals(audioTag) ? t.danger : t.muted);
    }
}
