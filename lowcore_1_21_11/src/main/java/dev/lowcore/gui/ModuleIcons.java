package dev.lowcore.gui;

/** Crisp 8x8 pixel-vector glyphs rendered onto module cards. */
public final class ModuleIcons {
    private ModuleIcons() {
    }

    public static String[] forModule(String id) {
        if (id == null) return DEFAULT;
        return switch (id) {
            case "fps_booster" -> BOLT;
            case "render_optimizer" -> SPARK;
            case "memory_optimizer" -> RAM;
            case "fps" -> GAUGE;
            case "memory" -> RAM;
            case "coordinates" -> PIN;
            case "waypoints" -> FLAG;
            case "death_info" -> SKULL;
            case "keystrokes" -> KEYS;
            case "cps" -> MOUSE;
            case "compass" -> COMPASS;
            case "ping" -> SIGNAL;
            case "potion_effects" -> POTION;
            case "time_changer" -> CLOCK;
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
