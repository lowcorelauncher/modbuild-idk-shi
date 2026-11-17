package dev.lowcore.core;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.fabricmc.loader.api.FabricLoader;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class Modules {
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static double savedGamma = Double.NaN;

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
        fpsBoost.add(Setting.bool("blockEntityCulling", "Block Entity Culling", true)
                .describe("Skips rendering distant chests, signs, banners, beds and skulls (beacons kept visible)."));
        fpsBoost.add(Setting.number("blockEntityDistance", "Block entity distance", 36, 12, 96, 4));
        fpsBoost.add(Setting.bool("particleLimit", "Particle Limiter", true)
                .describe("Caps active world particles to stop explosion/rain FPS drops."));
        fpsBoost.add(Setting.number("maxParticles", "Max particles", 600, 100, 3000, 100));
        fpsBoost.add(Setting.bool("particleDistanceCull", "Particle Distance Cull", true)
                .describe("Cancels particle creation beyond range before allocation."));
        fpsBoost.add(Setting.number("particleDistance", "Particle distance", 28, 8, 64, 4));
        fpsBoost.add(Setting.bool("skipVignette", "Skip Vignette Overlay", true)
                .describe("Removes dark screen-edge vignette texture overdraw."));
        fpsBoost.add(Setting.bool("unfocusedCap", "Unfocused FPS Limit", true)
                .describe("Lowers framerate cleanly when alt-tabbed to save GPU/CPU."));
        fpsBoost.add(Setting.number("unfocusedFps", "Background FPS", 15, 5, 60, 5));
        fpsBoost.add(Setting.bool("menuFpsCap", "Menu FPS Limiter", true)
                .describe("Caps title-screen FPS when no world is loaded to cut idle GPU load."));
        fpsBoost.add(Setting.number("menuFps", "Menu FPS cap", 30, 15, 120, 5));

        Module renderOpt = make("render_optimizer", "Fast Render & Fog",
                "Removes heavy fog passes, costly entity shadows, and optional animated texture ticks.",
                Category.PERFORMANCE, true);
        renderOpt.add(Setting.bool("noFog", "Disable World Fog", false)
                .describe("Skips fog shader calculations for cleaner visibility and faster frames."));
        renderOpt.add(Setting.bool("disableShadows", "Disable Entity Shadows", true)
                .describe("Keeps ground shadow blobs off on entities for extra FPS in crowds."));
        renderOpt.add(Setting.bool("skipAnimatedTextures", "Pause Animated Textures", false)
                .describe("Skips animated block & fluid texture uploads every tick for lower-end GPUs."));

        Module memOpt = make("memory_optimizer", "Memory Optimizer",
                "Monitors JVM heap pressure and runs safe cooldown-guarded memory trims.",
                Category.PERFORMANCE, true);
        memOpt.add(Setting.number("threshold", "Trim threshold (%)", 84, 70, 95, 2));
        memOpt.add(Setting.number("cooldownSec", "Min cooldown (sec)", 25, 10, 120, 5));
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
        fullbright.onDisable(() -> restoreGamma());
        fullbright.tick(client -> applyGamma(fullbright));

        Module hurtCam = make("no_hurt_cam", "No Hurt Cam",
                "Reduces or removes camera shake when taking damage.",
                Category.VISUALS, false);
        hurtCam.add(Setting.number("intensity", "Shake intensity (%)", 0, 0, 100, 5));

        Module bob = make("view_bobbing_mod", "View Bobbing",
                "Controls camera walk-bobbing intensity independently of vanilla settings.",
                Category.VISUALS, false);
        bob.add(Setting.number("intensity", "Bobbing (%)", 0, 0, 100, 5));

        Module nametag = make("nametag_prefix", "NameTag Badge",
                "Shows a customizable LowCore tag before your own nametag.",
                Category.VISUALS, true);
        nametag.add(Setting.text("tag", "Prefix label", "LOWCORE"));
        nametag.add(Setting.color("color", "Badge color", 0xFFFF6B35));
        nametag.add(Setting.bool("crown", "Pro Star Prefix [PRO]", true));
        nametag.add(Setting.bool("chroma", "Chroma Tag [PRO]", false));
    }

    // -------------------------------------------------------------------------
    // HUD
    // -------------------------------------------------------------------------
    private static void registerHud() {
        Module armorStatus = hud(make("armor_status", "Armor Status",
                "Armor and held-item durability with icons, bars and percentages.",
                Category.HUD, true), 142, 82, Module.Anchor.TOP_LEFT, 8, 96);
        armorStatus.add(Setting.mode("layout", "Layout", 0, "Vertical", "Horizontal"));
        armorStatus.add(Setting.bool("held", "Show held item", true));
        armorStatus.measure((m, c) -> measureArmorStatus(m, c));
        armorStatus.renderer((ctx, x, y, w, h) -> renderArmorStatus(ctx, armorStatus, x, y, w));

        Module armorBar = hud(make("armor_bar", "Armor Bar",
                "Clean armor durability bar above the hotbar.",
                Category.HUD, true), 184, 14, Module.Anchor.BOTTOM_CENTER, 0, 38);
        armorBar.add(Setting.bool("numbers", "Show numbers", true));
        armorBar.renderer((ctx, x, y, w, h) -> renderArmorBar(ctx, armorBar, x, y, w, h));

        Module coords = hud(make("coordinates", "Coordinates",
                "Position, facing, chunk, biome and dimension information.",
                Category.HUD, true), 166, 46, Module.Anchor.TOP_LEFT, 8, 8);
        coords.add(Setting.bool("chunk", "Show chunk", true));
        coords.add(Setting.bool("biome", "Show biome", true));
        coords.add(Setting.bool("dimension", "Show dimension", true));
        coords.measure((m, c) -> {
            int lines = 2 + (m.bool("chunk") ? 1 : 0) + (m.bool("biome") ? 1 : 0) + (m.bool("dimension") ? 1 : 0);
            m.hudWidth = 172;
            m.hudHeight = lines * 11 + 8;
        });
        coords.renderer((ctx, x, y, w, h) -> renderCoordinates(ctx, coords, x, y));

        Module cps = hud(make("cps", "CPS",
                "Live left and right clicks per second.",
                Category.HUD, true), 92, 20, Module.Anchor.TOP_LEFT, 8, 70);
        cps.add(Setting.bool("right", "Show right clicks", true));
        cps.measure((m, c) -> {
            m.hudWidth = m.bool("right") ? 104 : 66;
            m.hudHeight = 20;
        });
        cps.renderer((ctx, x, y, w, h) -> renderCps(ctx, cps, x, y));

        Module compass = hud(make("compass", "Compass",
                "Cardinal direction ribbon with live degrees.",
                Category.HUD, false), 146, 22, Module.Anchor.TOP_CENTER, 0, 8);
        compass.renderer((ctx, x, y, w, h) -> renderCompass(ctx, x, y, w, h));

        Module fps = hud(make("fps", "FPS",
                "Frames per second with color-coded performance indicator.",
                Category.HUD, true), 74, 20, Module.Anchor.TOP_RIGHT, 8, 8);
        fps.renderer((ctx, x, y, w, h) -> renderFps(ctx, x, y));

        Module keystrokes = hud(make("keystrokes", "Keystrokes",
                "WASD, space, sprint and mouse click display.",
                Category.HUD, true), 68, 102, Module.Anchor.BOTTOM_LEFT, 8, 8);
        keystrokes.add(Setting.bool("mouse", "Show mouse keys", true)
                .describe("Adds the LMB/RMB row with live CPS under SPACE."));
        keystrokes.add(Setting.bool("sprint", "Show sprint indicator", true)
                .describe("Shows a live SPRINT / SPRINTING indicator bar below Keystrokes."));
        keystrokes.measure((m, c) -> {
            m.hudWidth = 68;
            int h = 66;
            if (m.bool("mouse")) h += 20;
            if (m.bool("sprint")) h += 16;
            m.hudHeight = h;
        });
        keystrokes.renderer((ctx, x, y, w, h) -> renderKeystrokes(ctx, keystrokes, x, y));

        Module ping = hud(make("ping", "Ping",
                "Live latency to the current server.",
                Category.HUD, true), 78, 20, Module.Anchor.TOP_RIGHT, 8, 32);
        ping.renderer((ctx, x, y, w, h) -> renderPing(ctx, x, y));

        Module potions = hud(make("potion_effects", "Potion Effects",
                "Active status effects with amplifiers and timers.",
                Category.HUD, false), 148, 24, Module.Anchor.CENTER, -140, 0);
        potions.add(Setting.bool("amplifier", "Show amplifier", true));
        potions.add(Setting.bool("ambient", "Include ambient effects", true));
        potions.measure((m, c) -> {
            int count = 0;
            if (c.player != null) {
                for (StatusEffectInstance inst : c.player.getStatusEffects()) {
                    if (m.bool("ambient") || !inst.isAmbient()) count++;
                }
            }
            m.hudWidth = 152;
            m.hudHeight = Math.max(22, count * 13 + 8);
        });
        potions.renderer((ctx, x, y, w, h) -> renderPotions(ctx, potions, x, y));

        Module scoreboard = hud(make("scoreboard_hud", "Scoreboard HUD",
                "Restyled sidebar scoreboard with optional scores.",
                Category.HUD, false), 150, 90, Module.Anchor.TOP_RIGHT, 8, 96);
        scoreboard.add(Setting.bool("hideScores", "Hide scores", false));
        scoreboard.add(Setting.number("lines", "Max lines", 10, 3, 15, 1));
        scoreboard.measure((m, c) -> {
            List<ScoreLine> lines = readScoreboard(c);
            int max = (int) Math.round(m.number("lines"));
            int shown = Math.min(max, lines.size());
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
                "Saves coordinates and shows live distance & direction in your HUD.",
                Category.HUD, false), 156, 36, Module.Anchor.TOP_LEFT, 8, 190);
        waypoints.add(Setting.action("addHere", "Add waypoint here").onChange(s -> addWaypointHere()));
        waypoints.add(Setting.action("clearAll", "Clear waypoints").onChange(s -> {
            ConfigManager.waypoints.clear();
            ConfigManager.save();
        }));
        waypoints.measure((m, c) -> {
            int count = Math.max(1, Math.min(5, ConfigManager.waypoints.size()));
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
                "Custom weapon cooldown bar below the crosshair.",
                Category.COMBAT, false), 84, 10, Module.Anchor.CENTER, 0, 18);
        indicator.hudPanel = false;
        indicator.defaultHudPanel = false;
        indicator.add(Setting.color("color", "Color", 0xFFFF6B35));
        indicator.renderer((ctx, x, y, w, h) -> renderAttackIndicator(ctx, indicator, x, y, w, h));

        Module combo = hud(make("combo", "Combo Display",
                "Consecutive hits landed without taking damage.",
                Category.COMBAT, false), 94, 20, Module.Anchor.TOP_LEFT, 120, 70);
        combo.add(Setting.color("color", "Accent color", 0xFFFF6B35));
        combo.renderer((ctx, x, y, w, h) -> renderCombo(ctx, combo, x, y));

        Module hitbox = make("hitbox", "Hitbox",
                "Shows entity collision boxes cleanly using Minecraft's native renderer.",
                Category.COMBAT, false);
        hitbox.onEnable(() -> setEntityHitboxes(MinecraftClient.getInstance(), true));
        hitbox.onDisable(() -> setEntityHitboxes(MinecraftClient.getInstance(), false));

        Module reach = hud(make("reach", "Reach Display",
                "Last and maximum attack distance in blocks.",
                Category.COMBAT, false), 126, 20, Module.Anchor.TOP_LEFT, 8, 236);
        reach.add(Setting.color("color", "Accent color", 0xFFFFFFFF));
        reach.renderer((ctx, x, y, w, h) -> renderReach(ctx, reach, x, y));

        Module targetHud = hud(make("target_hud", "Target HUD",
                "Smooth health bar, armor and distance for your active target.",
                Category.COMBAT, true), 168, 44, Module.Anchor.CENTER, 0, 74);
        targetHud.add(Setting.bool("bar", "Animated health bar", true));
        targetHud.renderer((ctx, x, y, w, h) -> renderTarget(ctx, targetHud, x, y, w));

        Module hitMarker = hud(make("hit_marker", "Hit Marker",
                "Crisp crosshair flash when an attack lands.",
                Category.COMBAT, false), 26, 26, Module.Anchor.CENTER, 0, 0);
        hitMarker.hudPanel = false;
        hitMarker.defaultHudPanel = false;
        hitMarker.add(Setting.color("color", "Color", 0xFFFF6B35));
        hitMarker.add(Setting.number("duration", "Duration (ms)", 180, 60, 500, 20));
        hitMarker.add(Setting.number("size", "Size", 6, 3, 12, 1));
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

        Module totemCounter = hud(make("totem_counter", "Totem Pop Counter",
                "PRO: Tracks live Totem of Undying pops on nearby PvP opponents with auto-reset.",
                Category.COMBAT, false).premium(), 138, 42, Module.Anchor.TOP_RIGHT, 8, 198);
        totemCounter.add(Setting.number("maxRows", "Max players shown", 5, 1, 8, 1));
        totemCounter.add(Setting.bool("clearOnDeath", "Clear on player death", true));
        totemCounter.add(Setting.action("reset", "Reset pop counts").onChange(s -> ClientState.clearTotemPops()));
        totemCounter.measure((m, c) -> {
            int maxRows = Math.max(1, (int) Math.round(m.number("maxRows")));
            int count = Math.min(maxRows, ClientState.getTotemPops().size());
            m.hudWidth = 142;
            m.hudHeight = Math.max(32, 18 + Math.max(1, count) * 11);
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
    }

    // -------------------------------------------------------------------------
    // UTILITY
    // -------------------------------------------------------------------------
    private static void registerUtility() {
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
        // 1.21.1 - 1.21.8: EntityRenderDispatcher#setRenderHitboxes(boolean)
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
        // 1.21.9 - 1.21.11+: DebugHudProfile / DebugScreenEntryList entity_hitboxes entry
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
            client.player.sendMessage(Text.literal("§6LowCore:§r Copied death coords: " + msg), false);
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

    // -------------------------------------------------------------------------
    // HUD RENDERERS
    // -------------------------------------------------------------------------
    private static void renderFps(DrawContext ctx, int x, int y) {
        Theme t = ModuleManager.theme();
        int fps = MinecraftClient.getInstance().getCurrentFps();
        int col = fps >= 100 ? t.success : (fps >= 45 ? t.warning : t.danger);
        GuiUtil.small(ctx, "FPS", x + 8, y + 6, t.muted);
        GuiUtil.heading(ctx, String.valueOf(fps), x + 32, y + 6, col);
    }

    private static void renderCps(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        int lmb = ClientState.cps(true);
        int rmb = ClientState.cps(false);
        String text = m.bool("right") ? (lmb + " | " + rmb + " CPS") : (lmb + " CPS");
        GuiUtil.small(ctx, text, x + 8, y + 6, t.text);
    }

    private static void renderPing(DrawContext ctx, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int ping = -1;
        if (c.player != null && c.getNetworkHandler() != null) {
            PlayerListEntry entry = c.getNetworkHandler().getPlayerListEntry(c.player.getUuid());
            if (entry != null) ping = entry.getLatency();
        }
        String val = ping >= 0 ? ping + " ms" : (c.isInSingleplayer() ? "Local" : "-- ms");
        int col = ping < 0 ? t.muted : (ping <= 60 ? t.success : (ping <= 140 ? t.warning : t.danger));
        GuiUtil.small(ctx, "PING", x + 8, y + 6, t.muted);
        GuiUtil.text(ctx, val, x + 36, y + 6, col);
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

    private static void renderCoordinates(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int cy = y + 5;
        if (c.player == null) {
            GuiUtil.small(ctx, "XYZ: 0.0 / 64.0 / 0.0", x + 8, cy, t.text);
            return;
        }
        String xyz = String.format(Locale.ROOT, "XYZ  %.1f  %.1f  %.1f", c.player.getX(), c.player.getY(), c.player.getZ());
        String dir = GuiUtil.facing(c.player.getYaw());
        GuiUtil.text(ctx, xyz, x + 8, cy, t.text);
        cy += 11;
        GuiUtil.small(ctx, "Facing: " + dir, x + 8, cy, t.accent);
        cy += 11;
        if (m.bool("chunk")) {
            int cx = c.player.getBlockX() >> 4;
            int cz = c.player.getBlockZ() >> 4;
            GuiUtil.small(ctx, "Chunk: " + cx + ", " + cz, x + 8, cy, t.muted);
            cy += 11;
        }
        if (m.bool("biome") && c.world != null) {
            String biome = c.world.getBiome(c.player.getBlockPos()).getKey()
                    .map(k -> k.getValue().getPath()).orElse("unknown");
            GuiUtil.small(ctx, "Biome: " + biome, x + 8, cy, t.muted);
            cy += 11;
        }
        if (m.bool("dimension") && c.world != null) {
            String dim = c.world.getRegistryKey().getValue().getPath();
            GuiUtil.small(ctx, "Dim: " + dim, x + 8, cy, t.muted);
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
        GuiUtil.centeredHeading(ctx, dir + "  " + deg + "°", cx, y + 6, t.text);
        // Subtle marker bar
        ctx.fill(x + 12, y + h - 4, x + w - 12, y + h - 3, GuiUtil.alpha(t.border, 150));
        ctx.fill(cx - 1, y + h - 6, cx + 1, y + h - 2, t.accent);
    }

    private static void renderKeystrokes(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int kx = x + 6;
        int ky = y + 4;
        int s = 18;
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

        drawKey(ctx, t, "W", kx + s + g, ky, s, s, wDown);
        drawKey(ctx, t, "A", kx, ky + s + g, s, s, aDown);
        drawKey(ctx, t, "S", kx + s + g, ky + s + g, s, s, sDown);
        drawKey(ctx, t, "D", kx + (s + g) * 2, ky + s + g, s, s, dDown);
        drawKey(ctx, t, "SPACE", kx, ky + (s + g) * 2, s * 3 + g * 2, 16, spaceDown);

        int nextY = ky + (s + g) * 2 + 18;
        if (m.bool("mouse")) {
            int mw = (s * 3 + g) / 2;
            drawKey(ctx, t, "LMB", kx, nextY, mw, 18, lmb);
            drawKey(ctx, t, "RMB", kx + mw + g, nextY, mw, 18, rmb);
            nextY += 20;
        }
        if (m.bool("sprint")) {
            boolean sprintActive = sprinting || sprintKey;
            drawKey(ctx, t, sprinting ? "SPRINTING" : "SPRINT", kx, nextY, s * 3 + g * 2, 14, sprintActive);
        }
    }

    private static void drawKey(DrawContext ctx, Theme t, String label, int x, int y, int w, int h, boolean pressed) {
        int bg = pressed ? GuiUtil.alpha(t.accent, 220) : GuiUtil.alpha(t.surface, 200);
        int brd = pressed ? t.accent : GuiUtil.alpha(t.border, 160);
        GuiUtil.fillRounded(ctx, x, y, w, h, 3, bg);
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, 3, brd);
        int tx = x + (w - GuiUtil.smallWidth(label)) / 2;
        int ty = y + (h - 7) / 2;
        GuiUtil.small(ctx, label, tx, ty, pressed ? t.accentText : t.text);
    }

    private static void measureArmorStatus(Module m, MinecraftClient c) {
        int items = 0;
        if (c.player != null) {
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                if (!c.player.getEquippedStack(slot).isEmpty()) items++;
            }
            if (m.bool("held") && !c.player.getMainHandStack().isEmpty()) items++;
        }
        items = Math.max(1, items);
        if (m.setting("layout").getInt() == 1) {
            m.hudWidth = items * 34 + 10;
            m.hudHeight = 28;
        } else {
            m.hudWidth = 112;
            m.hudHeight = items * 18 + 8;
        }
    }

    private static void renderArmorStatus(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null) {
            GuiUtil.small(ctx, "Armor Status", x + 8, y + 7, t.muted);
            return;
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack st = c.player.getEquippedStack(slot);
            if (!st.isEmpty()) stacks.add(st);
        }
        if (m.bool("held") && !c.player.getMainHandStack().isEmpty()) {
            stacks.add(c.player.getMainHandStack());
        }
        if (stacks.isEmpty()) {
            GuiUtil.small(ctx, "No armor equipped", x + 8, y + 7, t.muted);
            return;
        }
        boolean horiz = m.setting("layout").getInt() == 1;
        int cx = x + 6;
        int cy = y + 4;
        for (ItemStack st : stacks) {
            ctx.drawItem(st, cx, cy);
            String label = st.isDamageable()
                    ? Math.max(0, Math.round((1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage())) * 100f)) + "%"
                    : "x" + st.getCount();
            int col = t.text;
            if (st.isDamageable()) {
                float pct = 1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage());
                col = pct > 0.5f ? t.success : (pct > 0.25f ? t.warning : t.danger);
            }
            if (horiz) {
                GuiUtil.small(ctx, label, cx + 17, cy + 5, col);
                cx += 34;
            } else {
                GuiUtil.text(ctx, label, cx + 22, cy + 4, col);
                if (st.isDamageable()) {
                    float pct = MathHelper.clamp(1f - (float) st.getDamage() / Math.max(1, st.getMaxDamage()), 0f, 1f);
                    int barW = Math.max(18, w - 66);
                    GuiUtil.fillRounded(ctx, cx + 54, cy + 7, barW, 3, 1, GuiUtil.alpha(t.border, 150));
                    GuiUtil.fillRounded(ctx, cx + 54, cy + 7, Math.max(2, Math.round(barW * pct)), 3, 1, col);
                }
                cy += 18;
            }
        }
    }

    private static void renderArmorBar(DrawContext ctx, Module m, int x, int y, int w, int h) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        int totalArmor = c.player != null ? c.player.getArmor() : 0;
        float frac = MathHelper.clamp(totalArmor / 20f, 0f, 1f);
        int pad = 8;
        int barW = Math.max(30, w - pad * 2);
        GuiUtil.fillRounded(ctx, x + pad, y + h - 6, barW, 3, 1, GuiUtil.alpha(t.border, 160));
        if (frac > 0f) {
            GuiUtil.fillRounded(ctx, x + pad, y + h - 6, Math.max(3, Math.round(barW * frac)), 3, 1, t.accent);
        }
        if (m.bool("numbers")) {
            GuiUtil.small(ctx, totalArmor + " / 20 Armor", x + pad, y + 2, t.text);
        }
    }

    private static void renderPotions(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null) {
            GuiUtil.small(ctx, "No active effects", x + 8, y + 7, t.muted);
            return;
        }
        int cy = y + 5;
        int drawn = 0;
        for (StatusEffectInstance inst : c.player.getStatusEffects()) {
            if (!m.bool("ambient") && inst.isAmbient()) continue;
            String name = Text.translatable(inst.getTranslationKey()).getString();
            String amp = (m.bool("amplifier") && inst.getAmplifier() > 0)
                    ? " " + GuiUtil.roman(inst.getAmplifier() + 1) : "";
            String dur = GuiUtil.duration(inst.getDuration());
            GuiUtil.small(ctx, GuiUtil.trim(name + amp, 96), x + 8, cy, t.text);
            GuiUtil.small(ctx, dur, x + 110, cy, t.accent);
            cy += 13;
            drawn++;
        }
        if (drawn == 0) {
            GuiUtil.small(ctx, "No active effects", x + 8, y + 7, t.muted);
        }
    }

    private record ScoreLine(String label, int score) {
    }

    private static List<ScoreLine> readScoreboard(MinecraftClient c) {
        if (c == null || c.world == null) return List.of();
        Scoreboard sb = c.world.getScoreboard();
        ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (obj == null) return List.of();
        List<ScoreLine> out = new ArrayList<>();
        for (ScoreboardEntry entry : sb.getScoreboardEntries(obj)) {
            if (entry.hidden()) continue;
            String text = entry.display() != null ? entry.display().getString() : entry.owner();
            out.add(new ScoreLine(text, entry.value()));
        }
        out.sort(Comparator.comparingInt(ScoreLine::score).reversed());
        return out;
    }

    private static void renderScoreboard(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        String title = "Scoreboard";
        if (c.world != null) {
            ScoreboardObjective obj = c.world.getScoreboard().getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
            if (obj != null) title = obj.getDisplayName().getString();
        }
        GuiUtil.heading(ctx, GuiUtil.trimHeading(title, w - 16), x + 8, y + 5, t.accent);
        List<ScoreLine> lines = readScoreboard(c);
        int maxLines = Math.max(1, (int) Math.round(m.number("lines")));
        int cy = y + 18;
        if (lines.isEmpty()) {
            GuiUtil.small(ctx, "No sidebar entries", x + 8, cy, t.muted);
            return;
        }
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

        if (style == 1) { // Dot
            if (outline) ctx.fill(cx - half - 1, cy - half - 1, cx - half + thick + 1, cy - half + thick + 1, outCol);
            ctx.fill(cx - half, cy - half, cx - half + thick, cy - half + thick, col);
            return;
        }
        if (style == 2) { // Circle
            drawRing(ctx, cx, cy, gap + len, thick, col);
            ctx.fill(cx - 1, cy - 1, cx + 1, cy + 1, col);
            return;
        }
        // Cross or T-Shape (T skips top arm)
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

    private static void drawRing(DrawContext ctx, int cx, int cy, int r, int thickness, int color) {
        int steps = Math.max(16, r * 6);
        for (int i = 0; i < steps; i++) {
            double ang = (Math.PI * 2.0 * i) / steps;
            int px = cx + (int) Math.round(Math.cos(ang) * r);
            int py = cy + (int) Math.round(Math.sin(ang) * r);
            ctx.fill(px, py, px + thickness, py + thickness, color);
        }
    }

    private static void renderWaypoints(DrawContext ctx, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        GuiUtil.heading(ctx, "Waypoints", x + 8, y + 4, t.accent);
        MinecraftClient c = MinecraftClient.getInstance();
        if (ConfigManager.waypoints.isEmpty()) {
            GuiUtil.small(ctx, "None saved", x + 8, y + 17, t.muted);
            return;
        }
        int cy = y + 17;
        int shown = Math.min(5, ConfigManager.waypoints.size());
        for (int i = 0; i < shown; i++) {
            ConfigManager.Waypoint wp = ConfigManager.waypoints.get(i);
            ctx.fill(x + 8, cy + 2, x + 12, cy + 6, wp.color | 0xFF000000);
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
        float prog = c.player != null ? c.player.getAttackCooldownProgress(0.5f) : 1.0f;
        int barW = w - 4;
        GuiUtil.fillRounded(ctx, x + 2, y + 3, barW, 4, 2, GuiUtil.alpha(t.bg, 210));
        GuiUtil.fillRounded(ctx, x + 2, y + 3, Math.max(2, Math.round(barW * MathHelper.clamp(prog, 0f, 1f))), 4, 2, m.color("color"));
    }

    private static void renderCombo(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        GuiUtil.small(ctx, "COMBO", x + 8, y + 6, t.muted);
        GuiUtil.heading(ctx, ClientState.combo + "  (max " + ClientState.maxCombo + ")", x + 44, y + 6, m.color("color"));
    }

    private static void renderReach(DrawContext ctx, Module m, int x, int y) {
        Theme t = ModuleManager.theme();
        String s = ClientState.lastReach <= 0.0
                ? "Reach --"
                : String.format(Locale.ROOT, "Reach %.2f  (%.2f)", ClientState.lastReach, ClientState.maxReach);
        GuiUtil.small(ctx, s, x + 8, y + 6, ClientState.lastReach <= 0.0 ? t.muted : m.color("color"));
    }

    private static void renderTarget(DrawContext ctx, Module m, int x, int y, int w) {
        Theme t = ModuleManager.theme();
        MinecraftClient c = MinecraftClient.getInstance();
        if (!(ClientState.lastTarget instanceof LivingEntity target) || !target.isAlive()) {
            GuiUtil.small(ctx, "No active target", x + 8, y + 17, t.muted);
            return;
        }
        String name = GuiUtil.trimHeading(target.getName().getString(), w - 58);
        GuiUtil.heading(ctx, name, x + 8, y + 6, t.text);

        if (c.player != null) {
            String dist = String.format(Locale.ROOT, "%.1fm", c.player.distanceTo(target));
            GuiUtil.small(ctx, dist, x + w - 8 - GuiUtil.smallWidth(dist), y + 7, t.muted);
        }

        float hp = target.getHealth();
        float maxHp = Math.max(1f, target.getMaxHealth());
        if (ClientState.animatedTargetHp < 0f) ClientState.animatedTargetHp = hp;
        ClientState.animatedTargetHp += (hp - ClientState.animatedTargetHp) * 0.25f;
        float frac = MathHelper.clamp(ClientState.animatedTargetHp / maxHp, 0f, 1f);

        GuiUtil.small(ctx, String.format(Locale.ROOT, "%.1f HP  |  %d Armor", hp, target.getArmor()), x + 8, y + 18, t.muted);

        if (m.bool("bar")) {
            int barCol = frac > 0.5f ? t.success : (frac > 0.25f ? t.warning : t.danger);
            int barW = w - 16;
            GuiUtil.fillRounded(ctx, x + 8, y + 32, barW, 5, 2, GuiUtil.alpha(t.border, 150));
            GuiUtil.fillRounded(ctx, x + 8, y + 32, Math.max(3, Math.round(barW * frac)), 5, 2, barCol);
        }
    }

    private static void renderHitMarker(DrawContext ctx, Module m, int x, int y, int w, int h) {
        long now = System.currentTimeMillis();
        if (now > ClientState.hitMarkerUntil) return;
        int cx = x + w / 2;
        int cy = y + h / 2;
        int size = Math.max(3, (int) Math.round(m.number("size")));
        int col = m.color("color");
        for (int i = 2; i <= size; i++) {
            ctx.fill(cx - i, cy - i, cx - i + 2, cy - i + 2, col);
            ctx.fill(cx + i - 1, cy - i, cx + i + 1, cy - i + 2, col);
            ctx.fill(cx - i, cy + i - 1, cx - i + 2, cy + i + 1, col);
            ctx.fill(cx + i - 1, cy + i - 1, cx + i + 1, cy + i + 1, col);
        }
    }

    private static void renderTotemCounter(DrawContext ctx, Module m, int x, int y, int w) {
        if (!LauncherGuard.checkPremiumGate(0x71)) return;
        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        GuiUtil.heading(ctx, "Totem Pops", x + 8, y + 4, accent);
        List<ClientState.TotemEntry> entries = ClientState.getTotemPops();
        if (entries.isEmpty()) {
            GuiUtil.small(ctx, "No pops recorded", x + 8, y + 17, t.muted);
            return;
        }
        int maxRows = Math.max(1, (int) Math.round(m.number("maxRows")));
        int shown = Math.min(maxRows, entries.size());
        int cy = y + 17;
        for (int i = 0; i < shown; i++) {
            ClientState.TotemEntry e = entries.get(i);
            String pops = "-" + e.pops;
            int col = e.pops >= 4 ? t.danger : (e.pops >= 2 ? t.warning : t.text);
            GuiUtil.small(ctx, GuiUtil.trim(e.name, w - 42), x + 8, cy, t.text);
            GuiUtil.small(ctx, pops, x + w - 8 - GuiUtil.smallWidth(pops), cy, col);
            cy += 11;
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
        net.minecraft.item.Item[] icons = showAnchors
                ? new net.minecraft.item.Item[]{Items.END_CRYSTAL, Items.OBSIDIAN, Items.TOTEM_OF_UNDYING, Items.EXPERIENCE_BOTTLE, Items.GOLDEN_APPLE, Items.RESPAWN_ANCHOR, Items.GLOWSTONE}
                : new net.minecraft.item.Item[]{Items.END_CRYSTAL, Items.OBSIDIAN, Items.TOTEM_OF_UNDYING, Items.EXPERIENCE_BOTTLE, Items.GOLDEN_APPLE};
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
}
