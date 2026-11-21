package dev.lowcore.gui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Crisp 64x64 anti-aliased vector PNG icons with dynamic theme tinting + bitmap fallback. */
public final class ModuleIcons {
    private static final Map<String, IconMask> MASK_CACHE = new ConcurrentHashMap<>();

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

    public static String keyForModule(String id) {
        if (id == null) return "default";
        return switch (id) {
            case "fps_booster", "multi_core" -> "bolt";
            case "render_optimizer", "crystal_supply" -> "spark";
            case "memory_optimizer", "memory" -> "ram";
            case "fps" -> "gauge";
            case "coordinates" -> "pin";
            case "waypoints" -> "flag";
            case "death_info", "totem_counter" -> "skull";
            case "keystrokes" -> "keys";
            case "cps" -> "mouse";
            case "compass" -> "compass";
            case "ping" -> "signal";
            case "potion_effects" -> "potion";
            case "time_changer", "clock" -> "clock";
            case "zoom" -> "eye";
            case "fullbright" -> "sun";
            case "no_hurt_cam", "view_bobbing_mod", "screenshot_utility" -> "camera";
            case "nametag_prefix" -> "tag";
            case "armor_status", "armor_bar" -> "shield";
            case "crosshair" -> "crosshair";
            case "hit_marker" -> "hit";
            case "attack_indicator", "combo", "reach" -> "sword";
            case "target_hud" -> "target";
            case "auto_sprint" -> "boot";
            case "hitbox" -> "box";
            case "auto_text" -> "chat";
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
        if (id == null) return DEFAULT;
        return switch (id) {
            case "fps_booster", "multi_core" -> BOLT;
            case "render_optimizer", "crystal_supply" -> SPARK;
            case "memory_optimizer" -> RAM;
            case "fps" -> GAUGE;
            case "memory" -> RAM;
            case "coordinates" -> PIN;
            case "waypoints" -> FLAG;
            case "death_info", "totem_counter" -> SKULL;
            case "keystrokes" -> KEYS;
            case "cps" -> MOUSE;
            case "compass" -> COMPASS;
            case "ping" -> SIGNAL;
            case "potion_effects" -> POTION;
            case "time_changer", "clock" -> CLOCK;
            case "zoom" -> EYE;
            case "fullbright" -> SUN;
            case "no_hurt_cam", "view_bobbing_mod" -> CAMERA;
            case "nametag_prefix" -> TAG;
            case "armor_status", "armor_bar" -> SHIELD;
            case "crosshair" -> CROSSHAIR;
            case "hit_marker" -> HIT;
            case "attack_indicator", "combo", "reach" -> SWORD;
            case "target_hud" -> TARGET;
            case "auto_sprint" -> BOOT;
            case "hitbox" -> BOX;
            case "auto_text" -> CHAT;
            case "screenshot_utility" -> CAMERA;
            case "chat_filter" -> FILTER;
            case "scoreboard_hud" -> LIST;
            default -> DEFAULT;
        };
    }

    private static final String[] BOLT = {
            "....##..",
            "...##...",
            "..##....",
            ".######.",
            "....##..",
            "...##...",
            "..##....",
            ".#......"
    };

    private static final String[] SPARK = {
            "...##...",
            "...##...",
            ".#.##.#.",
            "########",
            "########",
            ".#.##.#.",
            "...##...",
            "...##..."
    };

    private static final String[] GAUGE = {
            "..####..",
            ".#....#.",
            "#..##..#",
            "#.#..#.#",
            "#...#..#",
            ".#....#.",
            "..####..",
            "........"
    };

    private static final String[] RAM = {
            ".######.",
            "#......#",
            "#.####.#",
            "#.#..#.#",
            "#.####.#",
            "#......#",
            ".#.#.#.#",
            "........"
    };

    private static final String[] PIN = {
            "..####..",
            ".#....#.",
            "#..##..#",
            "#..##..#",
            ".#....#.",
            "..#..#..",
            "...##...",
            "...##..."
    };

    private static final String[] FLAG = {
            ".#......",
            ".######.",
            ".#####..",
            ".######.",
            ".#......",
            ".#......",
            ".#......",
            "###....."
    };

    private static final String[] SKULL = {
            "..####..",
            ".######.",
            "#.#..#.#",
            "########",
            ".######.",
            "..#..#..",
            "..####..",
            "........"
    };

    private static final String[] KEYS = {
            "...##...",
            "..####..",
            "........",
            ".##..##.",
            "##.##.##",
            ".######.",
            "........",
            "........"
    };

    private static final String[] MOUSE = {
            "..####..",
            ".#.#..#.",
            ".#.#..#.",
            ".######.",
            ".#....#.",
            ".#....#.",
            "..####..",
            "........"
    };

    private static final String[] COMPASS = {
            "..####..",
            ".#...##.",
            "#...##.#",
            "#..##..#",
            "#.##...#",
            ".##...#.",
            "..####..",
            "........"
    };

    private static final String[] SIGNAL = {
            "......##",
            "......##",
            "....#.##",
            "....#.##",
            "..#.#.##",
            "#.#.#.##",
            "#.#.#.##",
            "........"
    };

    private static final String[] POTION = {
            "..####..",
            "...##...",
            "..#..#..",
            ".#....#.",
            "#..##..#",
            "#.####.#",
            ".######.",
            "........"
    };

    private static final String[] CLOCK = {
            "..####..",
            ".#.##.#.",
            "#..##..#",
            "#..###.#",
            "#......#",
            ".#....#.",
            "..####..",
            "........"
    };

    private static final String[] EYE = {
            "........",
            "..####..",
            ".#....#.",
            "#..##..#",
            "#..##..#",
            ".#....#.",
            "..####..",
            "........"
    };

    private static final String[] SUN = {
            "#..##..#",
            "..####..",
            ".######.",
            "########",
            ".######.",
            "..####..",
            "#..##..#",
            "........"
    };

    private static final String[] CAMERA = {
            "..####..",
            "########",
            "#......#",
            "#..##..#",
            "#..##..#",
            "#......#",
            "########",
            "........"
    };

    private static final String[] TAG = {
            ".####...",
            "##.###..",
            "#.#..##.",
            "......##",
            "..#..##.",
            "...###..",
            "....#...",
            "........"
    };

    private static final String[] SHIELD = {
            ".######.",
            "#......#",
            "#..##..#",
            "#..##..#",
            ".#....#.",
            "..#..#..",
            "...##...",
            "........"
    };

    private static final String[] CROSSHAIR = {
            "...##...",
            "...##...",
            "........",
            "##....##",
            "##....##",
            "........",
            "...##...",
            "...##..."
    };

    private static final String[] HIT = {
            "#......#",
            ".#....#.",
            "..#..#..",
            "........",
            "........",
            "..#..#..",
            ".#....#.",
            "#......#"
    };

    private static final String[] SWORD = {
            "......##",
            ".....##.",
            "....##..",
            ".#.##...",
            "..###...",
            ".#..#...",
            "#.......",
            "........"
    };

    private static final String[] TARGET = {
            "..####..",
            ".#....#.",
            "#..##..#",
            "#.#..#.#",
            "#..##..#",
            ".#....#.",
            "..####..",
            "........"
    };

    private static final String[] BOOT = {
            "..###...",
            "..#.#...",
            "..#.#...",
            "..#.##..",
            ".######.",
            ".######.",
            "........",
            "........"
    };

    private static final String[] BOX = {
            "########",
            "#......#",
            "#......#",
            "#......#",
            "#......#",
            "#......#",
            "########",
            "........"
    };

    private static final String[] CHAT = {
            ".######.",
            "#......#",
            "#.####.#",
            "#......#",
            ".######.",
            ".##.....",
            ".#......",
            "........"
    };

    private static final String[] FILTER = {
            "########",
            ".######.",
            "..####..",
            "...##...",
            "...##...",
            "...##...",
            "........",
            "........"
    };

    private static final String[] LIST = {
            "#..#####",
            "........",
            "#..#####",
            "........",
            "#..#####",
            "........",
            "#..#####",
            "........"
    };

    private static final String[] DEFAULT = {
            "..####..",
            ".######.",
            "########",
            "########",
            "########",
            ".######.",
            "..####..",
            "........"
    };
}
