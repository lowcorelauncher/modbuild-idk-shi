package dev.lowcore.gui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Crisp 64x64 anti-aliased vector PNG icons with background async warmup and dynamic theme tinting. */
public final class ModuleIcons {
    private static final String[] ALL_KEYS = {
            "bolt", "boot", "box", "camera", "chat", "clock", "compass", "crosshair",
            "default", "eye", "filter", "flag", "gauge", "hit", "keys", "list",
            "mouse", "pin", "potion", "ram", "settings", "shield", "signal", "skull", "spark",
            "sun", "sword", "tag", "target"
    };

    private static final Map<String, IconMask> MASK_CACHE = new ConcurrentHashMap<>();
    private static final AtomicBoolean WARMED = new AtomicBoolean(false);

    private ModuleIcons() {
    }

    private static final class IconMask {
        final int w;
        final int h;
        final int[] alphas;

        IconMask(int w, int h, int[] alphas) {
            this.w = w;
            this.h = h;
            this.alphas = alphas;
        }
    }

    /** Pre-decodes all 64x64 PNG alpha masks off the render thread during client boot to eliminate RShift lag spikes. */
    public static void warmupAsync() {
        if (!WARMED.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            for (String key : ALL_KEYS) {
                MASK_CACHE.computeIfAbsent(key, ModuleIcons::loadMask);
            }
        }, "LowCore-IconWarmup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.start();
    }

    public static boolean isMaskReady(String moduleId) {
        String key = keyForModule(moduleId);
        return MASK_CACHE.containsKey(key) || MASK_CACHE.containsKey("default");
    }

    public static String keyForModule(String id) {
        if (id == null) return "default";
        return switch (id) {
            case "fps_booster", "multi_core", "chunk_optimizer", "frame_pacer" -> "bolt";
            case "render_optimizer", "crystal_supply", "world_tint", "pro_cosmetics" -> "spark";
            case "memory_optimizer", "memory" -> "ram";
            case "custom_main_menu", "settings" -> "settings";
            case "fps", "fps_graph", "speedometer" -> "gauge";
            case "coordinates", "biome_hud" -> "pin";
            case "waypoints" -> "flag";
            case "death_info", "totem_counter", "combat_stats" -> "skull";
            case "keystrokes" -> "keys";
            case "cps", "cps_graph" -> "mouse";
            case "compass" -> "compass";
            case "ping", "server_hud" -> "signal";
            case "potion_effects", "potion_alert", "saturation_hud" -> "potion";
            case "time_changer", "clock", "session_timer", "day_counter", "combat_timer", "pearl_cooldown" -> "clock";
            case "zoom", "freelook", "static_fov", "clear_overlays" -> "eye";
            case "fullbright", "no_weather", "low_fire" -> "sun";
            case "no_hurt_cam", "view_bobbing_mod", "screenshot_utility", "replay_recorder" -> "camera";
            case "nametag_prefix", "pack_display" -> "tag";
            case "armor_status", "armor_bar", "armor_warning", "low_shield" -> "shield";
            case "crosshair" -> "crosshair";
            case "hit_marker", "low_health_alert" -> "hit";
            case "attack_indicator", "combo", "reach", "arrow_counter" -> "sword";
            case "target_hud" -> "target";
            case "auto_sprint", "toggle_sneak" -> "boot";
            case "hitbox" -> "box";
            case "auto_text", "auto_gg" -> "chat";
            case "chat_filter" -> "filter";
            case "scoreboard_hud" -> "list";
            default -> "default";
        };
    }

    public static BufferedImage tintedIcon(String moduleId, int argb) {
        String key = keyForModule(moduleId);
        IconMask mask = MASK_CACHE.computeIfAbsent(key, ModuleIcons::loadMask);
        if (mask == null && !"default".equals(key)) {
            mask = MASK_CACHE.computeIfAbsent("default", ModuleIcons::loadMask);
        }
        if (mask == null) return null;

        int rgb = argb & 0x00FFFFFF;
        int tintAlpha = (argb >>> 24) & 0xFF;
        if (tintAlpha == 0) tintAlpha = 255;

        BufferedImage out = new BufferedImage(mask.w, mask.h, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = new int[mask.alphas.length];
        for (int i = 0; i < mask.alphas.length; i++) {
            int sa = mask.alphas[i];
            if (sa > 0) {
                int a = (sa * tintAlpha) / 255;
                if (a > 0) {
                    pixels[i] = (a << 24) | rgb;
                }
            }
        }
        out.setRGB(0, 0, mask.w, mask.h, pixels, 0, mask.w);
        return out;
    }

    private static IconMask loadMask(String key) {
        String res = "/assets/lowcore/textures/gui/icons/" + key + ".png";
        try (InputStream in = ModuleIcons.class.getResourceAsStream(res)) {
            if (in == null) return null;
            BufferedImage img = ImageIO.read(in);
            if (img == null) return null;
            int w = img.getWidth();
            int h = img.getHeight();
            int[] raw = img.getRGB(0, 0, w, h, null, 0, w);
            int[] alphas = new int[raw.length];
            for (int i = 0; i < raw.length; i++) {
                alphas[i] = (raw[i] >>> 24) & 0xFF;
            }
            return new IconMask(w, h, alphas);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String[] forModule(String id) {
        return null;
    }
}
