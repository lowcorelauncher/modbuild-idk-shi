package dev.lowcore.core;

import java.time.LocalDate;
import java.time.Month;
import java.util.List;

/**
 * Curated studio-grade theme definitions with dual-tone glass gradients,
 * tinted luminous borders, and high-contrast typography tokens.
 */
public final class Theme {
    public final String id;
    public final String name;
    public final boolean light;
    public final boolean premium;
    public final boolean seasonal;
    public final int bg;
    public final int panel;
    public final int panelBottom;
    public final int surface;
    public final int header;
    public final int border;
    public final int glassRim;
    public final int text;
    public final int muted;
    public final int accent;
    public final int accentGlow;
    public final int accentText;
    public final int success;
    public final int warning;
    public final int danger;
    public final int overlay;

    public static final List<Theme> ALL = List.of(
            // Signature Free Themes
            new Theme("frosted_glass", "Frosted Glass", false, false,
                    0xFF0A0E17, 0xFF151C2B, 0xFF0E1420, 0xFF1D2638, 0xFF111826,
                    0xFF3A4B66, 0x52C8E2FF, 0xFFF8FAFC, 0xFF9BAAC4,
                    0xFF38BDF8, 0xFF7DD3FC, 0xFF06121C,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x5E070B13),

            new Theme("obsidian_glass", "Obsidian Glass", false, false,
                    0xFF06070A, 0xFF111319, 0xFF0A0C10, 0xFF191D26, 0xFF0D0F14,
                    0xFF2E3445, 0x4CE2E8F0, 0xFFFAFAFC, 0xFF8C94A8,
                    0xFF60A5FA, 0xFF93C5FD, 0xFF07101E,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x70040508),

            new Theme("midnight_sapphire", "Midnight Sapphire", false, false,
                    0xFF070B19, 0xFF101933, 0xFF0A1024, 0xFF182547, 0xFF0D142A,
                    0xFF2B3E70, 0x5693C5FD, 0xFFF1F5FF, 0xFF8CA4D4,
                    0xFF3B82F6, 0xFF60A5FA, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFFB7185, 0x6A050814),

            new Theme("dark", "Carbon Ember", false, false,
                    0xFF0D0E12, 0xFF181A22, 0xFF11131A, 0xFF222530, 0xFF14161E,
                    0xFF34394A, 0x4AFFA07A, 0xFFF6F7FB, 0xFF9198AC,
                    0xFFFF6B35, 0xFFFF9666, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x7208090D),

            new Theme("oled", "Pure OLED", false, false,
                    0xFF000000, 0xFF0A0B0F, 0xFF050608, 0xFF13151C, 0xFF07080B,
                    0xFF232734, 0x44FFFFFF, 0xFFFFFFFF, 0xFF80889C,
                    0xFFFF7849, 0xFFFF9F7A, 0xFF120804,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0xA8000000),

            new Theme("arctic_frost", "Arctic Frost", true, false,
                    0xFFEAF0F8, 0xFFFAFCFF, 0xFFEFF4FB, 0xFFE2EBF6, 0xFFF6FAFF,
                    0xFFB8CBE0, 0xA6FFFFFF, 0xFF0F172A, 0xFF52637D,
                    0xFF0284C7, 0xFF38BDF8, 0xFFFFFFFF,
                    0xFF059669, 0xFFD97706, 0xFFDC2626, 0x520F172A),

            new Theme("light", "Studio Light", true, false,
                    0xFFF3F4F8, 0xFFFFFFFF, 0xFFF3F5FA, 0xFFE8ECF4, 0xFFFAFBFD,
                    0xFFCBD4E1, 0xB8FFFFFF, 0xFF111827, 0xFF5B6577,
                    0xFFEA580C, 0xFFFB923C, 0xFFFFFFFF,
                    0xFF059669, 0xFFD97706, 0xFFDC2626, 0x52111827),

            new Theme("catppuccin_mocha", "Catppuccin Mocha", false, false,
                    0xFF11111B, 0xFF1E1E2E, 0xFF161624, 0xFF2A2A40, 0xFF181826,
                    0xFF45475A, 0x56CBA6F7, 0xFFCDD6F4, 0xFF9399B2,
                    0xFFCBA6F7, 0xFFE2C8FF, 0xFF11111B,
                    0xFFA6E3A1, 0xFFF9E2AF, 0xFFF38BA8, 0x7A0E0E18),

            new Theme("catppuccin_macchiato", "Catppuccin Macchiato", false, false,
                    0xFF181926, 0xFF24273A, 0xFF1C1E2E, 0xFF31354E, 0xFF1E2030,
                    0xFF494D64, 0x548AADF4, 0xFFCAD3F5, 0xFF939AB7,
                    0xFF8AADF4, 0xFFB7CEF9, 0xFF181926,
                    0xFFA6DA95, 0xFFEED49F, 0xFFED8796, 0x7A141521),

            new Theme("catppuccin_latte", "Catppuccin Latte", true, false,
                    0xFFEFF1F5, 0xFFFFFFFF, 0xFFF2F4F9, 0xFFE6E9EF, 0xFFF8F9FC,
                    0xFFBCC0CC, 0xB0FFFFFF, 0xFF4C4F69, 0xFF6C6F85,
                    0xFF8839EF, 0xFFA76BF5, 0xFFFFFFFF,
                    0xFF40A02B, 0xFFDF8E1D, 0xFFD20F39, 0x50222536),

            new Theme("tokyo_night", "Tokyo Night", false, false,
                    0xFF11121A, 0xFF1B1E2E, 0xFF141623, 0xFF262B42, 0xFF161826,
                    0xFF3B4261, 0x587AA2F7, 0xFFC0CAF5, 0xFF7F89AD,
                    0xFF7AA2F7, 0xFF9ECEFF, 0xFF0E121E,
                    0xFF9ECE6A, 0xFFE0AF68, 0xFFF7768E, 0x760C0D14),

            new Theme("rose_pine", "Rosé Pine", false, false,
                    0xFF14121E, 0xFF211E33, 0xFF181626, 0xFF2C2844, 0xFF1A1728,
                    0xFF443F63, 0x54EBBCBA, 0xFFE0DEF4, 0xFF908CAA,
                    0xFFEBBCBA, 0xFFF5D5D3, 0xFF191724,
                    0xFF9CCFD8, 0xFFF6C177, 0xFFEB6F92, 0x76100E18),

            new Theme("rose_pine_dawn", "Rosé Pine Dawn", true, false,
                    0xFFFAF4ED, 0xFFFFFAF3, 0xFFF5ECE3, 0xFFEDE4DA, 0xFFFFFCF7,
                    0xFFD5CEC8, 0xB4FFFFFF, 0xFF575279, 0xFF797593,
                    0xFFD7827E, 0xFFE5A4A1, 0xFFFFFFFF,
                    0xFF286983, 0xFFEA9D34, 0xFFB4637A, 0x5028223A),

            new Theme("nord", "Nordic Glacier", false, false,
                    0xFF1C2029, 0xFF2A3140, 0xFF212734, 0xFF353E50, 0xFF242A37,
                    0xFF4C566A, 0x5488C0D0, 0xFFECEFF4, 0xFF9BA7BC,
                    0xFF88C0D0, 0xFFAEE0EE, 0xFF182028,
                    0xFFA3BE8C, 0xFFEBCB8B, 0xFFBF616A, 0x74151922),

            new Theme("dracula", "Dracula Velvet", false, false,
                    0xFF171822, 0xFF252736, 0xFF1C1E2B, 0xFF313448, 0xFF202230,
                    0xFF494D68, 0x58BD93F9, 0xFFF8F8F2, 0xFF9BA4C4,
                    0xFFBD93F9, 0xFFD6BAFF, 0xFF1A1526,
                    0xFF50FA7B, 0xFFF1FA8C, 0xFFFF5555, 0x7811121B),

            new Theme("gruvbox_dark", "Gruvbox Warm", false, false,
                    0xFF191B1C, 0xFF282625, 0xFF1E1D1C, 0xFF363331, 0xFF22201F,
                    0xFF504945, 0x52FE8019, 0xFFEBDBB2, 0xFFA89984,
                    0xFFFE8019, 0xFFFFA552, 0xFF1D150E,
                    0xFFB8BB26, 0xFFFABD2F, 0xFFFB4934, 0x78121314),

            new Theme("monochrome_studio", "Monochrome Studio", false, false,
                    0xFF0A0A0B, 0xFF161619, 0xFF101012, 0xFF222226, 0xFF131315,
                    0xFF383840, 0x54FFFFFF, 0xFFFFFFFF, 0xFF9A9AA6,
                    0xFFE4E4E7, 0xFFFFFFFF, 0xFF0A0A0C,
                    0xFF4ADE80, 0xFFFACC15, 0xFFF87171, 0x72060608),

            new Theme("solarized_dark", "Solarized Ocean", false, false,
                    0xFF001C24, 0xFF06323E, 0xFF03252E, 0xFF0C4352, 0xFF042B35,
                    0xFF1E5766, 0x522AA198, 0xFFFDF6E3, 0xFF8CA0A3,
                    0xFF2AA198, 0xFF57D1C7, 0xFF001E24,
                    0xFF859900, 0xFFB58900, 0xFFDC322F, 0x7400141A),

            // Seasonal Holiday Theme (Free Dec 1 - Jan 2, PRO Year-Round)
            new Theme("christmas_holiday", "Christmas", false, true, true,
                    0xFF09130F, 0xFF11211A, 0xFF0B1611, 0xFF193026, 0xFF0D1B15,
                    0xFF284739, 0x58FB7185, 0xFFF8FAFC, 0xFFA7B8B0,
                    0xFFE11D48, 0xFFFB7185, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF43F5E, 0x7A050B08),

            // Curated PRO Luxury Glass Themes
            new Theme("crimson_pro", "Crimson Sovereign", false, true,
                    0xFF10060A, 0xFF1E0B12, 0xFF14070C, 0xFF2C111B, 0xFF18090F,
                    0xFF542233, 0x62FB7185, 0xFFFFF1F2, 0xFFC2909D,
                    0xFFF43F5E, 0xFFFB7185, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFFB7185, 0x80090306),

            new Theme("royal_gold", "Royal Obsidian Gold", false, true,
                    0xFF0E0B06, 0xFF1C160C, 0xFF130F08, 0xFF292112, 0xFF17120A,
                    0xFF4F3F20, 0x60FBBF24, 0xFFFEFCE8, 0xFFBBA982,
                    0xFFF59E0B, 0xFFFCD34D, 0xFF140E04,
                    0xFF34D399, 0xFFFCD34D, 0xFFF87171, 0x80080603),

            new Theme("cyber_emerald", "Cyber Emerald", false, true,
                    0xFF050F0B, 0xFF0C2018, 0xFF081611, 0xFF133025, 0xFF0A1B14,
                    0xFF1F523E, 0x6034D399, 0xFFECFDF5, 0xFF81B39E,
                    0xFF10B981, 0xFF34D399, 0xFF04140D,
                    0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0x7E030A07),

            new Theme("amethyst_glow", "Amethyst Nebula", false, true,
                    0xFF0D0817, 0xFF1A102E, 0xFF120B21, 0xFF261842, 0xFF160E27,
                    0xFF493078, 0x64C084FC, 0xFFFAF5FF, 0xFFA892CC,
                    0xFFA855F7, 0xFFC084FC, 0xFFFFFFFF,
                    0xFF34D399, 0xFFFBBF24, 0xFFF472B6, 0x8007040F),

            new Theme("vapor_neon", "Vaporwave Neon", false, true,
                    0xFF0B0719, 0xFF191036, 0xFF100A24, 0xFF261852, 0xFF140D2C,
                    0xFF4C2E85, 0x66F472B6, 0xFFFDF2F8, 0xFFA593CE,
                    0xFFEC4899, 0xFF38BDF8, 0xFFFFFFFF,
                    0xFF2DD4BF, 0xFFFBBF24, 0xFFFB7185, 0x7E070412),

            new Theme("sunset_ember", "Sunset Horizon", false, true,
                    0xFF140A08, 0xFF26130E, 0xFF1A0D0A, 0xFF361B14, 0xFF20100C,
                    0xFF613022, 0x60FB923C, 0xFFFFF7ED, 0xFFC49988,
                    0xFFF97316, 0xFFFDBA74, 0xFF1A0A04,
                    0xFF34D399, 0xFFFACC15, 0xFFF43F5E, 0x7E0C0504)
    );

    public Theme(String id, String name, boolean light, boolean premium,
                 int bg, int panel, int panelBottom, int surface, int header,
                 int border, int glassRim, int text, int muted,
                 int accent, int accentGlow, int accentText,
                 int success, int warning, int danger, int overlay) {
        this(id, name, light, premium, false,
                bg, panel, panelBottom, surface, header,
                border, glassRim, text, muted,
                accent, accentGlow, accentText,
                success, warning, danger, overlay);
    }

    public Theme(String id, String name, boolean light, boolean premium, boolean seasonal,
                 int bg, int panel, int panelBottom, int surface, int header,
                 int border, int glassRim, int text, int muted,
                 int accent, int accentGlow, int accentText,
                 int success, int warning, int danger, int overlay) {
        this.id = id;
        this.name = name;
        this.light = light;
        this.premium = premium;
        this.seasonal = seasonal;
        this.bg = bg;
        this.panel = panel;
        this.panelBottom = panelBottom;
        this.surface = surface;
        this.header = header;
        this.border = border;
        this.glassRim = glassRim;
        this.text = text;
        this.muted = muted;
        this.accent = accent;
        this.accentGlow = accentGlow;
        this.accentText = accentText;
        this.success = success;
        this.warning = warning;
        this.danger = danger;
        this.overlay = overlay;
    }

    public static boolean isChristmasFreeWindow() {
        try {
            LocalDate today = LocalDate.now();
            Month m = today.getMonth();
            return m == Month.DECEMBER || (m == Month.JANUARY && today.getDayOfMonth() <= 2);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isLockedForCurrentUser() {
        if (seasonal) {
            return !isChristmasFreeWindow() && !LauncherGuard.isPremium();
        }
        return premium && !LauncherGuard.isPremium();
    }

    public static boolean shouldUseChristmasLogo(String activeThemeId) {
        return isChristmasFreeWindow() || "christmas_holiday".equals(activeThemeId);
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
        return hsvToRgb(hue, 0.72f, 1.0f);
    }

    public static int effectiveAccent(Theme t, long offsetMs) {
        if (ConfigManager.isChroma() && LauncherGuard.isPremium()) {
            return chromaRgb(offsetMs);
        }
        return t != null ? t.accent : 0xFF38BDF8;
    }

    public static Theme byId(String id) {
        if (id == null) return ALL.get(0);
        String key = "christmas".equalsIgnoreCase(id.trim()) ? "christmas_holiday" : id;
        for (Theme theme : ALL) {
            if (theme.id.equals(key)) return theme;
        }
        return ALL.get(0);
    }
}
