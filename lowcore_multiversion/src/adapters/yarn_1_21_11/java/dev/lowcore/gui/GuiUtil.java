package dev.lowcore.gui;

import dev.lowcore.BrandLogo;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Setting;
import dev.lowcore.core.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.StyleSpriteSource;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Direct 1.21.11 UI rendering utilities with native Inter font styling, GPU textures, and rounded geometry. */
public final class GuiUtil {
    public static final String FONT_BODY = "inter_regular";
    public static final String FONT_HEADING = "inter_semibold";
    public static final String FONT_SMALL = "inter_medium";

    public static final Identifier STATIC_LOGO = Identifier.of("lowcore", "textures/gui/logo.png");
    private static final StyleSpriteSource.Font BODY_SRC = new StyleSpriteSource.Font(Identifier.of("lowcore", FONT_BODY));
    private static final StyleSpriteSource.Font HEADING_SRC = new StyleSpriteSource.Font(Identifier.of("lowcore", FONT_HEADING));
    private static final StyleSpriteSource.Font SMALL_SRC = new StyleSpriteSource.Font(Identifier.of("lowcore", FONT_SMALL));

    private static final Map<String, Text> TEXT_CACHE = new HashMap<>();
    private static final Map<Integer, Identifier> DYNAMIC_LOGOS = new HashMap<>();
    private static final Map<String, Identifier> TINTED_ICONS = new HashMap<>();

    private GuiUtil() {
    }

    public static TextRenderer font() {
        return MinecraftClient.getInstance().textRenderer;
    }

    public static Text styled(String s, String fontKey, boolean bold) {
        if (s == null) s = "";
        boolean custom = ConfigManager.useCustomFont();
        if (s.length() <= 64) {
            String key = (custom ? "I:" : "V:") + fontKey + (bold ? ":B:" : ":R:") + s;
            Text cached = TEXT_CACHE.get(key);
            if (cached != null) return cached;
            if (TEXT_CACHE.size() > 512) TEXT_CACHE.clear();
            Text built = buildStyled(s, fontKey, bold, custom);
            TEXT_CACHE.put(key, built);
            return built;
        }
        return buildStyled(s, fontKey, bold, custom);
    }

    private static Text buildStyled(String s, String fontKey, boolean bold, boolean custom) {
        if (!custom) {
            return bold ? Text.literal(s).styled(st -> st.withBold(true)) : Text.literal(s);
        }
        StyleSpriteSource.Font src = switch (fontKey) {
            case FONT_HEADING -> HEADING_SRC;
            case FONT_SMALL -> SMALL_SRC;
            default -> BODY_SRC;
        };
        return Text.literal(s).styled(style -> style.withFont(src).withBold(bold));
    }

    public static void drawTexture(DrawContext ctx, Identifier texture, int x, int y, int w, int h) {
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, w, h, w, h);
    }

    public static void drawLogo(DrawContext ctx, int x, int y, int size, float physicalScale, int fallbackAccent) {
        int pixelSize = MathHelper.clamp(Math.round(size * Math.max(1.0f, physicalScale)), 20, 256);
        Identifier tex = DYNAMIC_LOGOS.get(pixelSize);
        if (tex == null && BrandLogo.ready()) {
            try {
                BufferedImage img = BrandLogo.scaledImage(pixelSize);
                if (img != null) {
                    tex = VersionTextureBackend.uploadBuffered(img, "lowcore", "dynamic/logo_" + pixelSize);
                    DYNAMIC_LOGOS.put(pixelSize, tex);
                }
            } catch (Throwable ignored) {
            }
        }
        if (tex != null) {
            drawTexture(ctx, tex, x, y, size, size);
            return;
        }
        drawTexture(ctx, STATIC_LOGO, x, y, size, size);
    }

    public static boolean drawModuleIcon(DrawContext ctx, String moduleId, int x, int y, int size, int color) {
        String iconKey = ModuleIcons.keyForModule(moduleId);
        String cacheKey = iconKey + "_" + String.format(java.util.Locale.ROOT, "%08x", color);
        Identifier tex = TINTED_ICONS.get(cacheKey);
        if (tex == null) {
            BufferedImage img = ModuleIcons.tintedIcon(moduleId, color);
            if (img != null) {
                try {
                    tex = VersionTextureBackend.uploadBuffered(img, "lowcore", "dynamic/icon_" + cacheKey);
                    if (TINTED_ICONS.size() > 1024) {
                        TINTED_ICONS.clear();
                    }
                    TINTED_ICONS.put(cacheKey, tex);
                } catch (Throwable ignored) {
                }
            }
        }
        if (tex != null) {
            drawTexture(ctx, tex, x, y, size, size);
            return true;
        }
        return false;
    }

    public static void enableScissor(DrawContext ctx, int x1, int y1, int x2, int y2) {
        ctx.enableScissor(x1, y1, x2, y2);
    }

    public static void disableScissor(DrawContext ctx) {
        ctx.disableScissor();
    }

    public static Text nameTag(Text original) {
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod == null || !mod.enabled) return original;
        Theme t = ModuleManager.theme();
        String tag = mod.text("tag");
        if (tag == null || tag.isBlank()) tag = "LOWCORE";
        MinecraftClient mc = MinecraftClient.getInstance();
        String pname = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
        boolean isPro = dev.lowcore.core.LauncherGuard.isPremiumForPlayer(pname);
        String displayTag = (isPro && mod.bool("crown")) ? ("\u2605 " + tag) : tag;
        int badgeColor = mod.color("color");
        if ((badgeColor & 0x00FFFFFF) == 0) badgeColor = Theme.effectiveAccent(t, 0L);
        if (isPro && mod.bool("chroma")) {
            badgeColor = Theme.chromaRgb(0L);
        }
        final int finalBadgeColor = badgeColor;
        Text prefix = Text.literal("[" + displayTag + "] ")
                .styled(s -> s.withColor(finalBadgeColor & 0xFFFFFF).withBold(true));
        return Text.empty().append(prefix).append(original);
    }

    public static int width(String s) {
        return font().getWidth(styled(s, FONT_BODY, false));
    }

    public static int headingWidth(String s) {
        return font().getWidth(styled(s, FONT_HEADING, false));
    }

    public static int smallWidth(String s) {
        return font().getWidth(styled(s, FONT_SMALL, false));
    }

    public static void text(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawText(font(), styled(s, FONT_BODY, false), x, y, color, false);
    }

    public static void textShadow(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawText(font(), styled(s, FONT_BODY, false), x, y, color, true);
    }

    public static void heading(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawText(font(), styled(s, FONT_HEADING, false), x, y, color, false);
    }

    public static void small(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawText(font(), styled(s, FONT_SMALL, false), x, y, color, false);
    }

    public static void text(DrawContext ctx, Text t, int x, int y, int color) {
        ctx.drawText(font(), t, x, y, color, false);
    }

    public static void centered(DrawContext ctx, String s, int cx, int y, int color) {
        text(ctx, s, cx - width(s) / 2, y, color);
    }

    public static void centeredHeading(DrawContext ctx, String s, int cx, int y, int color) {
        heading(ctx, s, cx - headingWidth(s) / 2, y, color);
    }

    public static void centeredSmall(DrawContext ctx, String s, int cx, int y, int color) {
        small(ctx, s, cx - smallWidth(s) / 2, y, color);
    }

    public static void push(DrawContext ctx) {
        Matrix3x2fStack m = ctx.getMatrices();
        m.pushMatrix();
    }

    public static void pop(DrawContext ctx) {
        Matrix3x2fStack m = ctx.getMatrices();
        m.popMatrix();
    }

    public static void translate(DrawContext ctx, float x, float y) {
        ctx.getMatrices().translate(x, y);
    }

    public static void scale(DrawContext ctx, float sx, float sy) {
        ctx.getMatrices().scale(sx, sy);
    }

    public static void fillRounded(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) return;
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 1) {
            ctx.fill(x, y, x + w, y + h, color);
            return;
        }
        ctx.fill(x + r, y, x + w - r, y + h, color);
        ctx.fill(x, y + r, x + r, y + h - r, color);
        ctx.fill(x + w - r, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            int dx = (int) Math.floor(r - Math.sqrt(Math.max(0.0, (double) r * r - (double) (r - i) * (r - i))));
            ctx.fill(x + dx, y + i, x + r, y + i + 1, color);
            ctx.fill(x + w - r, y + i, x + w - dx, y + i + 1, color);
            ctx.fill(x + dx, y + h - 1 - i, x + r, y + h - i, color);
            ctx.fill(x + w - r, y + h - 1 - i, x + w - dx, y + h - i, color);
        }
    }

    public static void drawRoundedBorder(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 2 || h <= 2) return;
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 1) {
            border(ctx, x, y, w, h, color);
            return;
        }
        ctx.fill(x + r, y, x + w - r, y + 1, color);
        ctx.fill(x + r, y + h - 1, x + w - r, y + h, color);
        ctx.fill(x, y + r, x + 1, y + h - r, color);
        ctx.fill(x + w - 1, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            int dx0 = (int) Math.floor(r - Math.sqrt(Math.max(0.0, (double) r * r - (double) (r - i) * (r - i))));
            int dx1 = (i + 1 >= r) ? 0
                    : (int) Math.floor(r - Math.sqrt(Math.max(0.0, (double) r * r - (double) (r - i - 1) * (r - i - 1))));
            int span = Math.max(1, dx0 - dx1);
            ctx.fill(x + dx0 - span + 1, y + i, x + dx0 + 1, y + i + 1, color);
            ctx.fill(x + w - 1 - dx0, y + i, x + w - dx0 + span - 1, y + i + 1, color);
            ctx.fill(x + dx0 - span + 1, y + h - 1 - i, x + dx0 + 1, y + h - i, color);
            ctx.fill(x + w - 1 - dx0, y + h - 1 - i, x + w - dx0 + span - 1, y + h - i, color);
        }
    }

    public static void glassCard(DrawContext ctx, int x, int y, int w, int h, int radius, int fillColor, int borderColor, boolean shadow) {
        if (shadow) {
            fillRounded(ctx, x + 1, y + 2, w, h, radius + 1, 0x36000000);
        }
        fillRounded(ctx, x, y, w, h, radius, fillColor);
        drawRoundedBorder(ctx, x, y, w, h, radius, borderColor);
    }

    public static void border(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y + 1, x + 1, y + h - 1, color);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    public static void panel(DrawContext ctx, Theme t, int x, int y, int w, int h) {
        int bg = alpha(t.panel, t.light ? 236 : 214);
        int brd = alpha(t.border, t.light ? 200 : 175);
        glassCard(ctx, x, y, w, h, 6, bg, brd, true);
    }

    public static boolean isKeyDown(int key) {
        if (key < 0) return false;
        long handle = MinecraftClient.getInstance().getWindow().getHandle();
        return GLFW.glfwGetKey(handle, key) == GLFW.GLFW_PRESS;
    }

    public static boolean shiftDown() {
        return isKeyDown(GLFW.GLFW_KEY_LEFT_SHIFT) || isKeyDown(GLFW.GLFW_KEY_RIGHT_SHIFT);
    }

    public static boolean controlDown() {
        return isKeyDown(GLFW.GLFW_KEY_LEFT_CONTROL) || isKeyDown(GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    public static String trim(String s, int maxW) {
        if (s == null) return "";
        if (width(s) <= maxW) return s;
        String dots = "...";
        int dw = width(dots);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i));
            if (width(sb.toString()) + dw > maxW) {
                if (!sb.isEmpty()) sb.deleteCharAt(sb.length() - 1);
                return sb + dots;
            }
        }
        return s;
    }

    public static String trimHeading(String s, int maxW) {
        if (s == null) return "";
        if (headingWidth(s) <= maxW) return s;
        String dots = "...";
        int dw = headingWidth(dots);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i));
            if (headingWidth(sb.toString()) + dw > maxW) {
                if (!sb.isEmpty()) sb.deleteCharAt(sb.length() - 1);
                return sb + dots;
            }
        }
        return s;
    }

    public static boolean hover(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static int alpha(int color, int a) {
        return ((a & 0xFF) << 24) | (color & 0x00FFFFFF);
    }

    public static int lerpColor(int a, int b, float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int oa = Math.round(aa + (ba - aa) * t);
        int or = Math.round(ar + (br - ar) * t);
        int og = Math.round(ag + (bg - ag) * t);
        int ob = Math.round(ab + (bb - ab) * t);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    public static String keyName(int key) {
        if (key < 0) return "NONE";
        try {
            return InputUtil.Type.KEYSYM.createFromCode(key).getLocalizedText().getString().toUpperCase();
        } catch (Throwable ignored) {
            return "KEY " + key;
        }
    }

    public static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    public static String duration(int ticks) {
        if (ticks < 0) return "∞";
        int secs = ticks / 20;
        int mins = secs / 60;
        int hrs = mins / 60;
        if (hrs > 0) return hrs + "h " + (mins % 60) + "m";
        if (mins > 0) return mins + "m " + (secs % 60) + "s";
        return secs + "s";
    }

    public static String roman(int level) {
        if (level <= 0) return "";
        int[] vals = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] syms = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        int v = level;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vals.length; i++) {
            while (v >= vals[i]) {
                v -= vals[i];
                sb.append(syms[i]);
            }
        }
        return sb.toString();
    }

    public static String facing(float yaw) {
        float norm = MathHelper.wrapDegrees(yaw);
        if (norm < 0) norm += 360f;
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        return dirs[Math.round(norm / 45f) % 8];
    }

    public static String modeLabel(Setting s) {
        return s == null ? "" : s.getMode();
    }

    public static void drawScrollbar(DrawContext ctx, Theme t, int x, int y, int h, int scroll, int contentH, int viewH) {
        if (contentH <= viewH || viewH <= 0) return;
        fillRounded(ctx, x, y, 3, h, 1, alpha(t.border, 120));
        int thumbH = Math.max(22, (int) Math.round((double) viewH * h / contentH));
        int maxScroll = Math.max(1, contentH - viewH);
        int thumbY = y + (int) Math.round((double) scroll / maxScroll * (h - thumbH));
        fillRounded(ctx, x, thumbY, 3, thumbH, 1, alpha(t.accent, 210));
    }

    public static void tooltip(DrawContext ctx, List<String> lines, int mx, int my, int screenW, int screenH, Theme t) {
        if (lines == null || lines.isEmpty()) return;
        int w = 0;
        for (String line : lines) w = Math.max(w, smallWidth(line));
        int bw = w + 14;
        int bh = lines.size() * 12 + 10;
        int bx = Math.min(mx + 10, screenW - bw - 6);
        int by = Math.min(my + 10, screenH - bh - 6);
        glassCard(ctx, bx, by, bw, bh, 5, alpha(t.panel, 244), alpha(t.accent, 190), true);
        int cy = by + 6;
        for (String line : lines) {
            small(ctx, line, bx + 7, cy, t.text);
            cy += 12;
        }
    }
}
