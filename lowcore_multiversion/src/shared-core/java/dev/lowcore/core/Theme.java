package dev.lowcore.core;

import java.util.List;

public final class Theme {
    public final String id;
    public final String name;
    public final boolean light;
    public final boolean premium;
    public final int bg;
    public final int panel;
    public final int surface;
    public final int header;
    public final int border;
    public final int text;
    public final int muted;
    public final int accent;
    public final int accentText;
    public final int success;
    public final int warning;
    public final int danger;
    public final int overlay;

    public static final List<Theme> ALL = List.of(
            new Theme("frosted_glass", "Frosted Glass", false,
                    0xFF0E121B, 0xFF161B27, 0xFF212838, 0xFF121722, 0xFF475569,
                    0xFFF8FAFC, 0xFFA4B1C6, 0xFF38BDF8, 0xFF081018,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x62080B12),
            new Theme("dark", "Dark Mode", false,
                    0xFF0E1015, 0xFF151821, 0xFF1C202C, 0xFF12151D, 0xFF282E3E,
                    0xFFF3F5FA, 0xFF8D96AA, 0xFFFF6B35, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x7A080A0F),
            new Theme("oled", "OLED Black", false,
                    0xFF030406, 0xFF090B0E, 0xFF11141B, 0xFF07080B, 0xFF202531,
                    0xFFF8FAFC, 0xFF7D869B, 0xFFFF7849, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0xB8000000),
            new Theme("light", "Light Mode", true,
                    0xFFF2F4F8, 0xFFFFFFFF, 0xFFE9EDF4, 0xFFF8FAFC, 0xFFD0D7E3,
                    0xFF151822, 0xFF5D677A, 0xFFEA580C, 0xFFFFFFFF,
                    0xFF059669, 0xFFD97706, 0xFFDC2626, 0x66111622),
            new Theme("catppuccin_mocha", "Catppuccin Mocha", false,
                    0xFF181825, 0xFF1E1E2E, 0xFF26263A, 0xFF141420, 0xFF363850,
                    0xFFCDD6F4, 0xFF9399B2, 0xFFCBA6F7, 0xFF11111B,
                    0xFFA6E3A1, 0xFFF9E2AF, 0xFFF38BA8, 0x9911111B),
            new Theme("catppuccin_macchiato", "Catppuccin Macchiato", false,
                    0xFF1E2030, 0xFF24273A, 0xFF2E3249, 0xFF181926, 0xFF3E425D,
                    0xFFCAD3F5, 0xFF939AB7, 0xFF8AADF4, 0xFF181926,
                    0xFFA6DA95, 0xFFEED49F, 0xFFED8796, 0x99181926),
            new Theme("catppuccin_latte", "Catppuccin Latte", true,
                    0xFFEFF1F5, 0xFFFFFFFF, 0xFFE6E9EF, 0xFFF5F7FB, 0xFFCCD0DA,
                    0xFF4C4F69, 0xFF6C6F85, 0xFF8839EF, 0xFFFFFFFF,
                    0xFF40A02B, 0xFFDF8E1D, 0xFFD20F39, 0x55222536),
            new Theme("rose_pine", "Rose Pine", false,
                    0xFF191724, 0xFF1F1D2E, 0xFF26233A, 0xFF14121D, 0xFF393552,
                    0xFFE0DEF4, 0xFF908CAA, 0xFFEBBCBA, 0xFF191724,
                    0xFF9CCFD8, 0xFFF6C177, 0xFFEB6F92, 0x9912101A),
            new Theme("rose_pine_dawn", "Rose Pine Dawn", true,
                    0xFFFAF4ED, 0xFFFFFAF3, 0xFFF2E9E1, 0xFFFFFBF6, 0xFFDFDAD9,
                    0xFF575279, 0xFF797593, 0xFFD7827E, 0xFFFFFFFF,
                    0xFF286983, 0xFFEA9D34, 0xFFB4637A, 0x5528223A),
            new Theme("tokyo_night", "Tokyo Night", false,
                    0xFF16161E, 0xFF1A1B26, 0xFF24283B, 0xFF12131A, 0xFF323854,
                    0xFFC0CAF5, 0xFF787C99, 0xFF7AA2F7, 0xFF10131C,
                    0xFF9ECE6A, 0xFFE0AF68, 0xFFF7768E, 0x990D0E14),
            new Theme("solarized_dark", "Solarized Dark", false,
                    0xFF00212B, 0xFF073642, 0xFF0B4250, 0xFF001C24, 0xFF1C5361,
                    0xFFEEE8D5, 0xFF839496, 0xFF268BD2, 0xFFFFFFFF,
                    0xFF859900, 0xFFB58900, 0xFFDC322F, 0x9900141A),
            new Theme("solarized_light", "Solarized Light", true,
                    0xFFFDF6E3, 0xFFFFFBF0, 0xFFEEE8D5, 0xFFFAF2DC, 0xFFD8D0BA,
                    0xFF073642, 0xFF586E75, 0xFF268BD2, 0xFFFFFFFF,
                    0xFF859900, 0xFFB58900, 0xFFDC322F, 0x55102026),
            new Theme("gruvbox_dark", "Gruvbox Dark", false,
                    0xFF1D2021, 0xFF282828, 0xFF32302F, 0xFF181A1B, 0xFF45403D,
                    0xFFEBDBB2, 0xFFA89984, 0xFFFE8019, 0xFF1D2021,
                    0xFFB8BB26, 0xFFFABD2F, 0xFFFB4934, 0x99121314),
            new Theme("nord", "Nord", false,
                    0xFF242933, 0xFF2E3440, 0xFF3B4252, 0xFF20242D, 0xFF4C566A,
                    0xFFECEFF4, 0xFF9AA5BA, 0xFF88C0D0, 0xFF1D222A,
                    0xFFA3BE8C, 0xFFEBCB8B, 0xFFBF616A, 0x99181C24),
            new Theme("dracula", "Dracula", false,
                    0xFF1E1F29, 0xFF282A36, 0xFF343746, 0xFF191A22, 0xFF44475A,
                    0xFFF8F8F2, 0xFF9BA4C4, 0xFFBD93F9, 0xFF1E1F29,
                    0xFF50FA7B, 0xFFF1FA8C, 0xFFFF5555, 0x9913141B),
            new Theme("crimson_pro", "Crimson Pro", false, true,
                    0xFF11080B, 0xFF1A0D12, 0xFF26141B, 0xFF0D0609, 0xFF42212D,
                    0xFFFFF1F2, 0xFFB88894, 0xFFEF4444, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFFB7185, 0xA8090406),
            new Theme("royal_gold", "Royal Gold", false, true,
                    0xFF0F0D08, 0xFF18150E, 0xFF241F15, 0xFF0C0A06, 0xFF3F3624,
                    0xFFFEFCE8, 0xFFB0A07C, 0xFFF59E0B, 0xFF120E05,
                    0xFF34D399, 0xFFFCD34D, 0xFFF87171, 0xA8080704),
            new Theme("cyber_emerald", "Cyber Emerald", false, true,
                    0xFF07110D, 0xFF0D1B15, 0xFF13261E, 0xFF050D0A, 0xFF1E3E30,
                    0xFFECFDF5, 0xFF7CA895, 0xFF10B981, 0xFF04140D,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0xA8030A07),
            new Theme("amethyst_glow", "Amethyst Glow", false, true,
                    0xFF0F0A18, 0xFF171024, 0xFF211734, 0xFF0B0712, 0xFF392859,
                    0xFFFAF5FF, 0xFFA28EC4, 0xFFA855F7, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF472B6, 0xA807040C)
    );

    public Theme(String id, String name, boolean light,
                 int bg, int panel, int surface, int header, int border,
                 int text, int muted, int accent, int accentText,
                 int success, int warning, int danger, int overlay) {
        this(id, name, light, false, bg, panel, surface, header, border, text, muted, accent, accentText, success, warning, danger, overlay);
    }

    public Theme(String id, String name, boolean light, boolean premium,
                 int bg, int panel, int surface, int header, int border,
                 int text, int muted, int accent, int accentText,
                 int success, int warning, int danger, int overlay) {
        this.id = id;
        this.name = name;
        this.light = light;
        this.premium = premium;
        this.bg = bg;
        this.panel = panel;
        this.surface = surface;
        this.header = header;
        this.border = border;
        this.text = text;
        this.muted = muted;
        this.accent = accent;
        this.accentText = accentText;
        this.success = success;
        this.warning = warning;
        this.danger = danger;
        this.overlay = overlay;
    }

    public static int rgb(int color) {
        return color | 0xFF000000;
    }

    public static int alpha(int color, int a) {
        return ((a & 0xFF) << 24) | (color & 0x00FFFFFF);
    }

    public static int hsvToRgb(float hue, float sat, float val) {
        float h = (hue % 1.0f + 1.0f) % 1.0f * 6.0f;
        int sector = (int) Math.floor(h);
        float f = h - sector;
        float p = val * (1.0f - sat);
        float q = val * (1.0f - sat * f);
        float t = val * (1.0f - sat * (1.0f - f));
        float r, g, b;
        switch (sector % 6) {
            case 0 -> { r = val; g = t; b = p; }
            case 1 -> { r = q; g = val; b = p; }
            case 2 -> { r = p; g = val; b = t; }
            case 3 -> { r = p; g = q; b = val; }
            case 4 -> { r = t; g = p; b = val; }
            default -> { r = val; g = p; b = q; }
        }
        int ri = Math.max(0, Math.min(255, Math.round(r * 255.0f)));
        int gi = Math.max(0, Math.min(255, Math.round(g * 255.0f)));
        int bi = Math.max(0, Math.min(255, Math.round(b * 255.0f)));
        return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
    }

    public static int chromaRgb(long offsetMs) {
        long ms = System.currentTimeMillis() + offsetMs;
        float hue = (float) ((ms % 4500L) / 4500.0);
        return hsvToRgb(hue, 0.78f, 1.0f);
    }

    public static int effectiveAccent(Theme t, long offsetMs) {
        if (ConfigManager.isChroma() && LauncherGuard.isPremium()) {
            return chromaRgb(offsetMs);
        }
        return t != null ? t.accent : 0xFFFF6B35;
    }

    public static Theme byId(String id) {
        if (id == null) return ALL.get(0);
        for (Theme theme : ALL) {
            if (theme.id.equals(id)) return theme;
        }
        return ALL.get(0);
    }
}
