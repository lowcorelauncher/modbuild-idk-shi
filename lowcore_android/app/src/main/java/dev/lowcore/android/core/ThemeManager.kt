package dev.lowcore.android.core

import androidx.compose.ui.graphics.Color

data class LowCoreThemePalette(
    val name: String,
    val bg: Color,
    val cardBg: Color,
    val border: Color,
    val text: Color,
    val textSub: Color,
    val accent: Color,
    val pillBg: Color,
    val inputBg: Color,
    val isLight: Boolean = false,
    val isPro: Boolean = false,
    val isChroma: Boolean = false
)

object ThemeManager {
    val ALL_THEMES: List<LowCoreThemePalette> = listOf(
        LowCoreThemePalette(
            name = "Dark Mode",
            bg = Color(0xFF121316),
            cardBg = Color(0xFF1A1B20),
            border = Color(0xFF282A30),
            text = Color(0xFFFFFFFF),
            textSub = Color(0xFF8A909E),
            accent = Color(0xFFE85A52),
            pillBg = Color(0xFF22242B),
            inputBg = Color(0xFF141518)
        ),
        LowCoreThemePalette(
            name = "OLED Black",
            bg = Color(0xFF000000),
            cardBg = Color(0xFF08080A),
            border = Color(0xFF1A1B1E),
            text = Color(0xFFFFFFFF),
            textSub = Color(0xFF9EA4B0),
            accent = Color(0xFFE85A52),
            pillBg = Color(0xFF101114),
            inputBg = Color(0xFF050506)
        ),
        LowCoreThemePalette(
            name = "Light Mode",
            bg = Color(0xFFF5F6F8),
            cardBg = Color(0xFFFFFFFF),
            border = Color(0xFFE2E5EA),
            text = Color(0xFF1A1C20),
            textSub = Color(0xFF636975),
            accent = Color(0xFFE85A52),
            pillBg = Color(0xFFEBEDF2),
            inputBg = Color(0xFFF0F2F5),
            isLight = true
        ),
        LowCoreThemePalette(
            name = "Catppuccin Mocha",
            bg = Color(0xFF11111B),
            cardBg = Color(0xFF181825),
            border = Color(0xFF313244),
            text = Color(0xFFCDD6F4),
            textSub = Color(0xFFA6ADC8),
            accent = Color(0xFFCBA6F7),
            pillBg = Color(0xFF1E1E2E),
            inputBg = Color(0xFF11111B)
        ),
        LowCoreThemePalette(
            name = "Catppuccin Macchiato",
            bg = Color(0xFF181926),
            cardBg = Color(0xFF1E2030),
            border = Color(0xFF363A4F),
            text = Color(0xFFCAD3F5),
            textSub = Color(0xFFA5ADCB),
            accent = Color(0xFFC6A0F6),
            pillBg = Color(0xFF24273A),
            inputBg = Color(0xFF181926)
        ),
        LowCoreThemePalette(
            name = "Catppuccin Latte",
            bg = Color(0xFFDCE0E8),
            cardBg = Color(0xFFEFF1F5),
            border = Color(0xFFCCD0DA),
            text = Color(0xFF4C4F69),
            textSub = Color(0xFF6C6F85),
            accent = Color(0xFF8839EF),
            pillBg = Color(0xFFE6E9EF),
            inputBg = Color(0xFFE6E9EF),
            isLight = true
        ),
        LowCoreThemePalette(
            name = "Rose Pine",
            bg = Color(0xFF191724),
            cardBg = Color(0xFF1F1D2E),
            border = Color(0xFF26233A),
            text = Color(0xFFE0DEF4),
            textSub = Color(0xFF908CAA),
            accent = Color(0xFFC4A7E7),
            pillBg = Color(0xFF26233A),
            inputBg = Color(0xFF191724)
        ),
        LowCoreThemePalette(
            name = "Tokyo Night",
            bg = Color(0xFF16161E),
            cardBg = Color(0xFF1A1B26),
            border = Color(0xFF292E42),
            text = Color(0xFFC0CAF5),
            textSub = Color(0xFF7982A9),
            accent = Color(0xFF7AA2F7),
            pillBg = Color(0xFF24283B),
            inputBg = Color(0xFF16161E)
        ),
        LowCoreThemePalette(
            name = "Dracula",
            bg = Color(0xFF21222C),
            cardBg = Color(0xFF282A36),
            border = Color(0xFF44475A),
            text = Color(0xFFF8F8F2),
            textSub = Color(0xFF9AA3CF),
            accent = Color(0xFFBD93F9),
            pillBg = Color(0xFF2F3240),
            inputBg = Color(0xFF21222C)
        ),
        LowCoreThemePalette(
            name = "Nord",
            bg = Color(0xFF272C36),
            cardBg = Color(0xFF2E3440),
            border = Color(0xFF3B4252),
            text = Color(0xFFECEFF4),
            textSub = Color(0xFF9AA5BC),
            accent = Color(0xFF88C0D0),
            pillBg = Color(0xFF3B4252),
            inputBg = Color(0xFF272C36)
        ),
        LowCoreThemePalette(
            name = "Gruvbox Dark",
            bg = Color(0xFF1D2021),
            cardBg = Color(0xFF282828),
            border = Color(0xFF504945),
            text = Color(0xFFEBDBB2),
            textSub = Color(0xFFA89984),
            accent = Color(0xFFFE8019),
            pillBg = Color(0xFF32302F),
            inputBg = Color(0xFF1D2021)
        ),
        // ---- Premium [PRO] Themes ----
        LowCoreThemePalette(
            name = "Crimson Pro",
            bg = Color(0xFF0E090C),
            cardBg = Color(0xFF170F14),
            border = Color(0xFF331B24),
            text = Color(0xFFFFF4F6),
            textSub = Color(0xFFB38B96),
            accent = Color(0xFFFF2E55),
            pillBg = Color(0xFF22131A),
            inputBg = Color(0xFF120B0F),
            isPro = true
        ),
        LowCoreThemePalette(
            name = "Royal Gold",
            bg = Color(0xFF0F0D09),
            cardBg = Color(0xFF19150E),
            border = Color(0xFF332B1A),
            text = Color(0xFFFFF8E8),
            textSub = Color(0xFFB5A686),
            accent = Color(0xFFF5B942),
            pillBg = Color(0xFF241E14),
            inputBg = Color(0xFF12100B),
            isPro = true
        ),
        LowCoreThemePalette(
            name = "Cyber Emerald",
            bg = Color(0xFF08100E),
            cardBg = Color(0xFF0E1A17),
            border = Color(0xFF1B332D),
            text = Color(0xFFECFFF9),
            textSub = Color(0xFF7FA69B),
            accent = Color(0xFF10E89D),
            pillBg = Color(0xFF142420),
            inputBg = Color(0xFF0A1310),
            isPro = true
        ),
        LowCoreThemePalette(
            name = "Amethyst Glow",
            bg = Color(0xFF0D0A14),
            cardBg = Color(0xFF161124),
            border = Color(0xFF2D2247),
            text = Color(0xFFF6F0FF),
            textSub = Color(0xFF9F8FC2),
            accent = Color(0xFFA855F7),
            pillBg = Color(0xFF201836),
            inputBg = Color(0xFF110D1B),
            isPro = true
        ),
        LowCoreThemePalette(
            name = "Chroma RGB",
            bg = Color(0xFF090A0F),
            cardBg = Color(0xFF12141E),
            border = Color(0xFF272B3F),
            text = Color(0xFFFFFFFF),
            textSub = Color(0xFF9BA3BE),
            accent = Color(0xFF38BDF8),
            pillBg = Color(0xFF1A1D2B),
            inputBg = Color(0xFF0E1018),
            isPro = true,
            isChroma = true
        )
    )

    fun resolve(name: String, isPro: Boolean): LowCoreThemePalette {
        val found = ALL_THEMES.firstOrNull { it.name == name } ?: ALL_THEMES.first()
        return if (found.isPro && !isPro) ALL_THEMES.first() else found
    }
}
