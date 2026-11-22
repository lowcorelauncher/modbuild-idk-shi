package dev.lowcore.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.lowcore.BrandLogo;
import dev.lowcore.client.VersionInputBridge;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Setting;
import dev.lowcore.core.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class GuiUtil {
    public static final String FONT_BODY = "inter_regular";
    public static final String FONT_HEADING = "inter_semibold";
    public static final String FONT_SMALL = "inter_medium";
    public static final Identifier STATIC_LOGO = Identifier.fromNamespaceAndPath("lowcore", "textures/gui/logo.png");
    private static final FontDescription BODY_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_BODY));
    private static final FontDescription HEADING_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_HEADING));
    private static final FontDescription SMALL_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_SMALL));

    private static final Map<String, Component> TEXT_CACHE = new HashMap<>();
    private static final Map<String, Integer> WIDTH_CACHE = new HashMap<>();
    private static final Map<String, String> TRIM_CACHE = new HashMap<>();
    private static final Map<Integer, Identifier> DYNAMIC_LOGOS = new HashMap<>();
    private static final Map<String, Identifier> TINTED_ICONS = new HashMap<>();
    private static final Map<String, Identifier> STATIC_ICONS = new HashMap<>();
    private static boolean lastCustomFont = true;
    private static int iconUploadsThisFrame = 0;

    private GuiUtil() {}

    public static void beginGuiFrame() {
        iconUploadsThisFrame = 0;
        boolean custom = ConfigManager.useCustomFont();
        if (custom != lastCustomFont) {
            lastCustomFont = custom;
            WIDTH_CACHE.clear();
            TRIM_CACHE.clear();
            TEXT_CACHE.clear();
        }
    }

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    public static Component styled(String s, String fontKey, boolean bold) {
        if (s == null) s = "";
        boolean custom = ConfigManager.useCustomFont();
        if (custom != lastCustomFont) {
            lastCustomFont = custom;
            WIDTH_CACHE.clear();
            TRIM_CACHE.clear();
            TEXT_CACHE.clear();
        }
        if (s.length() <= 64) {
            String key = (custom ? "I:" : "V:") + fontKey + (bold ? ":B:" : ":R:") + s;
            Component cached = TEXT_CACHE.get(key);
            if (cached != null) return cached;
            if (TEXT_CACHE.size() > 1024) TEXT_CACHE.clear();
            Component built = buildStyled(s, fontKey, bold, custom);
            TEXT_CACHE.put(key, built);
            return built;
        }
        return buildStyled(s, fontKey, bold, custom);
    }

    private static Component buildStyled(String s, String fontKey, boolean bold, boolean custom) {
        if (!custom) {
            return bold ? Component.literal(s).withStyle(st -> st.withBold(true)) : Component.literal(s);
        }
        FontDescription src = switch (fontKey) {
            case FONT_HEADING -> HEADING_FONT;
            case FONT_SMALL -> SMALL_FONT;
            default -> BODY_FONT;
        };
        return Component.literal(s).withStyle(style -> style.withFont(src).withBold(bold));
    }

    public static void drawTexture(GuiGraphicsExtractor ctx, Identifier texture, int x, int y, int w, int h) {
        ctx.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, w, h, w, h);
    }

    public static void drawLogo(GuiGraphicsExtractor ctx, int x, int y, int size, float physicalScale, int fallbackAccent) {
        int pixelSize = Mth.clamp(Math.round(size * Math.max(1.0f, physicalScale)), 20, 256);
        int bucket = Math.max(24, ((pixelSize + 7) / 8) * 8);
        Identifier tex = DYNAMIC_LOGOS.get(bucket);
        if (tex == null && BrandLogo.ready()) {
            try {
                BufferedImage img = BrandLogo.scaledImage(bucket);
                if (img != null) {
                    tex = VersionTextureBackend.uploadBuffered(img, "lowcore", "dynamic/logo_" + bucket);
                    DYNAMIC_LOGOS.put(bucket, tex);
                }
            } catch (Throwable ignored) {}
        }
        drawTexture(ctx, tex != null ? tex : STATIC_LOGO, x, y, size, size);
    }

    public static boolean drawModuleIcon(GuiGraphicsExtractor ctx, String moduleId, int x, int y, int size, int color) {
        String iconKey = ModuleIcons.keyForModule(moduleId);
        int qColor = color & 0xF8F8F8F8;
        String cacheKey = iconKey + "_" + Integer.toHexString(qColor);
        Identifier tex = TINTED_ICONS.get(cacheKey);
        if (tex == null && iconUploadsThisFrame < 3 && ModuleIcons.isMaskReady(moduleId)) {
            BufferedImage img = ModuleIcons.tintedIcon(moduleId, qColor);
            if (img != null) {
                try {
                    tex = VersionTextureBackend.uploadBuffered(img, "lowcore", "dynamic/icon_" + cacheKey);
                    iconUploadsThisFrame++;
                    if (TINTED_ICONS.size() > 768) TINTED_ICONS.clear();
                    TINTED_ICONS.put(cacheKey, tex);
                } catch (Throwable ignored) {}
            }
        }
        if (tex != null) {
            drawTexture(ctx, tex, x, y, size, size);
            return true;
        }
        Identifier fallback = STATIC_ICONS.computeIfAbsent(iconKey, k -> Identifier.fromNamespaceAndPath("lowcore", "textures/gui/icons/" + k + ".png"));
        drawTexture(ctx, fallback, x, y, size, size);
        return true;
    }

    public static void enableScissor(GuiGraphicsExtractor ctx, int x1, int y1, int x2, int y2) { ctx.enableScissor(x1, y1, x2, y2); }
    public static void disableScissor(GuiGraphicsExtractor ctx) { ctx.disableScissor(); }

    public static Component nameTag(Component original) {
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod == null || !mod.enabled) return original;
        Theme t = ModuleManager.theme();
        String tag = mod.text("tag");
        if (tag == null || tag.isBlank()) tag = "LOWCORE";
        Minecraft mc = Minecraft.getInstance();
        String pname = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
        boolean isPro = dev.lowcore.core.LauncherGuard.isPremiumForPlayer(pname);
        String displayTag = (isPro && mod.bool("crown")) ? ("\u2605 " + tag) : tag;
        int badgeColor = mod.color("color");
        if ((badgeColor & 0x00FFFFFF) == 0) badgeColor = Theme.effectiveAccent(t, 0L);
        if (isPro && mod.bool("chroma")) badgeColor = Theme.chromaRgb(0L);
        final int finalBadgeColor = badgeColor;
        Component prefix = Component.literal("[" + displayTag + "] ")
                .withStyle(s -> s.withColor(finalBadgeColor & 0xFFFFFF).withBold(true));
        return Component.empty().append(prefix).append(original);
    }

    private static int cachedWidth(String fontKey, String s) {
        if (s == null || s.isEmpty()) return 0;
        if (s.length() <= 64) {
            String key = fontKey + ":" + s;
            Integer w = WIDTH_CACHE.get(key);
            if (w != null) return w;
            if (WIDTH_CACHE.size() > 2048) WIDTH_CACHE.clear();
            int measured = font().width(styled(s, fontKey, false));
            WIDTH_CACHE.put(key, measured);
            return measured;
        }
        return font().width(styled(s, fontKey, false));
    }

    public static int width(String s) { return cachedWidth(FONT_BODY, s); }
    public static int headingWidth(String s) { return cachedWidth(FONT_HEADING, s); }
    public static int smallWidth(String s) { return cachedWidth(FONT_SMALL, s); }
    public static void text(GuiGraphicsExtractor ctx, String s, int x, int y, int color) { ctx.text(font(), styled(s, FONT_BODY, false), x, y, color, false); }
    public static void textShadow(GuiGraphicsExtractor ctx, String s, int x, int y, int color) { ctx.text(font(), styled(s, FONT_BODY, false), x, y, color, true); }
    public static void heading(GuiGraphicsExtractor ctx, String s, int x, int y, int color) { ctx.text(font(), styled(s, FONT_HEADING, false), x, y, color, false); }
    public static void small(GuiGraphicsExtractor ctx, String s, int x, int y, int color) { ctx.text(font(), styled(s, FONT_SMALL, false), x, y, color, false); }
    public static void text(GuiGraphicsExtractor ctx, Component t, int x, int y, int color) { ctx.text(font(), t, x, y, color, false); }
    public static void centered(GuiGraphicsExtractor ctx, String s, int cx, int y, int color) { text(ctx, s, cx - width(s) / 2, y, color); }
    public static void centeredHeading(GuiGraphicsExtractor ctx, String s, int cx, int y, int color) { heading(ctx, s, cx - headingWidth(s) / 2, y, color); }
    public static void centeredSmall(GuiGraphicsExtractor ctx, String s, int cx, int y, int color) { small(ctx, s, cx - smallWidth(s) / 2, y, color); }

    public static void push(GuiGraphicsExtractor ctx) { ctx.pose().pushMatrix(); }
    public static void pop(GuiGraphicsExtractor ctx) { ctx.pose().popMatrix(); }
    public static void translate(GuiGraphicsExtractor ctx, float x, float y) { ctx.pose().translate(x, y); }
    public static void scale(GuiGraphicsExtractor ctx, float sx, float sy) { ctx.pose().scale(sx, sy); }

    public static void fillRounded(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) return;
        int baseA = (color >>> 24) & 0xFF;
        if (baseA == 0) return;
        int rgb = color & 0x00FFFFFF;
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) { ctx.fill(x, y, x + w, y + h, color); return; }

        ctx.fill(x + r, y, x + w - r, y + h, color);
        if (h > r * 2) {
            ctx.fill(x, y + r, x + r, y + h - r, color);
            ctx.fill(x + w - r, y + r, x + w, y + h - r, color);
        }

        double rIn = Math.max(0.0, r - 0.5);
        double rInSq = rIn * rIn;
        double rOut = r + 0.5;
        double rOutSq = rOut * rOut;
        for (int i = 0; i < r; i++) {
            double dy = r - (i + 0.5);
            double dySq = dy * dy;
            int solidStart = (dy >= rIn) ? r : Math.max(0, Math.min(r, (int) Math.ceil(r - 0.5 - Math.sqrt(rInSq - dySq))));
            int aaStart = (dy >= rOut) ? r : Math.max(0, Math.min(r, (int) Math.floor(r - 0.5 - Math.sqrt(rOutSq - dySq))));
            int topY = y + i;
            int botY = y + h - 1 - i;
            if (solidStart < r) {
                ctx.fill(x + solidStart, topY, x + r, topY + 1, color);
                ctx.fill(x + w - r, topY, x + w - solidStart, topY + 1, color);
                ctx.fill(x + solidStart, botY, x + r, botY + 1, color);
                ctx.fill(x + w - r, botY, x + w - solidStart, botY + 1, color);
            }
            for (int px = aaStart; px < solidStart; px++) {
                double dx = r - (px + 0.5);
                double cov = rOut - Math.sqrt(dx * dx + dySq);
                if (cov > 0.025) {
                    int ca = Math.min(baseA, Math.max(1, (int) Math.round(baseA * Math.min(1.0, cov))));
                    int aaCol = (ca << 24) | rgb;
                    ctx.fill(x + px, topY, x + px + 1, topY + 1, aaCol);
                    ctx.fill(x + w - 1 - px, topY, x + w - px, topY + 1, aaCol);
                    ctx.fill(x + px, botY, x + px + 1, botY + 1, aaCol);
                    ctx.fill(x + w - 1 - px, botY, x + w - px, botY + 1, aaCol);
                }
            }
        }
    }

    public static void fillRoundedGradient(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int topColor, int bottomColor) {
        if (w <= 0 || h <= 0) return;
        if (topColor == bottomColor || h <= 2) {
            fillRounded(ctx, x, y, w, h, radius, topColor);
            return;
        }
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) {
            int bands = Math.min(h, 20);
            for (int b = 0; b < bands; b++) {
                int y0 = y + (b * h) / bands;
                int y1 = y + ((b + 1) * h) / bands;
                if (y1 <= y0) continue;
                int col = lerpColor(topColor, bottomColor, (b + 0.5f) / bands);
                ctx.fill(x, y0, x + w, y1, col);
            }
            return;
        }

        int midY0 = y + r;
        int midY1 = y + h - r;
        if (midY1 > midY0) {
            int midH = midY1 - midY0;
            int bands = Math.min(midH, 18);
            for (int b = 0; b < bands; b++) {
                int by0 = midY0 + (b * midH) / bands;
                int by1 = midY0 + ((b + 1) * midH) / bands;
                if (by1 <= by0) continue;
                float frac = ((by0 + by1) * 0.5f - y) / Math.max(1f, (float) h);
                ctx.fill(x, by0, x + w, by1, lerpColor(topColor, bottomColor, frac));
            }
        }

        double rIn = Math.max(0.0, r - 0.5);
        double rInSq = rIn * rIn;
        double rOut = r + 0.5;
        double rOutSq = rOut * rOut;
        for (int i = 0; i < r; i++) {
            double dy = r - (i + 0.5);
            double dySq = dy * dy;
            int solidStart = (dy >= rIn) ? r : Math.max(0, Math.min(r, (int) Math.ceil(r - 0.5 - Math.sqrt(rInSq - dySq))));
            int aaStart = (dy >= rOut) ? r : Math.max(0, Math.min(r, (int) Math.floor(r - 0.5 - Math.sqrt(rOutSq - dySq))));
            int topY = y + i;
            int botY = y + h - 1 - i;
            int topCol = lerpColor(topColor, bottomColor, (i + 0.5f) / h);
            int botCol = lerpColor(topColor, bottomColor, (h - 0.5f - i) / h);
            int topA = (topCol >>> 24) & 0xFF, topRgb = topCol & 0x00FFFFFF;
            int botA = (botCol >>> 24) & 0xFF, botRgb = botCol & 0x00FFFFFF;

            ctx.fill(x + solidStart, topY, x + w - solidStart, topY + 1, topCol);
            ctx.fill(x + solidStart, botY, x + w - solidStart, botY + 1, botCol);

            for (int px = aaStart; px < solidStart; px++) {
                double dx = r - (px + 0.5);
                double cov = rOut - Math.sqrt(dx * dx + dySq);
                if (cov > 0.025) {
                    double c = Math.min(1.0, cov);
                    if (topA > 0) {
                        int aaTop = (Math.min(topA, Math.max(1, (int) Math.round(topA * c))) << 24) | topRgb;
                        ctx.fill(x + px, topY, x + px + 1, topY + 1, aaTop);
                        ctx.fill(x + w - 1 - px, topY, x + w - px, topY + 1, aaTop);
                    }
                    if (botA > 0) {
                        int aaBot = (Math.min(botA, Math.max(1, (int) Math.round(botA * c))) << 24) | botRgb;
                        ctx.fill(x + px, botY, x + px + 1, botY + 1, aaBot);
                        ctx.fill(x + w - 1 - px, botY, x + w - px, botY + 1, aaBot);
                    }
                }
            }
        }
    }

    public static void drawRoundedBorder(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 2 || h <= 2) return;
        int baseA = (color >>> 24) & 0xFF;
        if (baseA == 0) return;
        int rgb = color & 0x00FFFFFF;
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) { border(ctx, x, y, w, h, color); return; }

        ctx.fill(x + r, y, x + w - r, y + 1, color);
        ctx.fill(x + r, y + h - 1, x + w - r, y + h, color);
        if (h > r * 2) {
            ctx.fill(x, y + r, x + 1, y + h - r, color);
            ctx.fill(x + w - 1, y + r, x + w, y + h - r, color);
        }

        double ringR = r - 0.5;
        double rOuter = r + 0.5;
        double rOuterSq = rOuter * rOuter;
        double rInner = Math.max(0.0, r - 1.5);
        double rInnerSq = rInner * rInner;
        for (int i = 0; i < r; i++) {
            double dy = r - (i + 0.5);
            double dySq = dy * dy;
            int pxMin = (dy >= rOuter) ? r : Math.max(0, (int) Math.floor(r - 0.5 - Math.sqrt(rOuterSq - dySq)));
            int pxMax = (dy >= rInner) ? (r - 1) : Math.min(r - 1, (int) Math.ceil(r - 0.5 - Math.sqrt(rInnerSq - dySq)));
            int topY = y + i;
            int botY = y + h - 1 - i;
            for (int px = pxMin; px <= pxMax; px++) {
                double dx = r - (px + 0.5);
                double dist = Math.sqrt(dx * dx + dySq);
                double cov = 1.0 - Math.abs(dist - ringR);
                if (cov > 0.03) {
                    int ca = Math.min(baseA, Math.max(1, (int) Math.round(baseA * cov)));
                    int aaCol = (ca << 24) | rgb;
                    ctx.fill(x + px, topY, x + px + 1, topY + 1, aaCol);
                    ctx.fill(x + w - 1 - px, topY, x + w - px, topY + 1, aaCol);
                    ctx.fill(x + px, botY, x + px + 1, botY + 1, aaCol);
                    ctx.fill(x + w - 1 - px, botY, x + w - px, botY + 1, aaCol);
                }
            }
        }
    }

    public static void fillCircle(GuiGraphicsExtractor ctx, int cx, int cy, int radius, int color) {
        if (radius <= 0) return;
        fillRounded(ctx, cx - radius, cy - radius, radius * 2, radius * 2, radius, color);
    }

    public static void drawSmoothLine(GuiGraphicsExtractor ctx, float x0, float y0, float x1, float y1, int color) {
        int baseA = (color >>> 24) & 0xFF;
        if (baseA == 0) return;
        int rgb = color & 0x00FFFFFF;
        boolean steep = Math.abs(y1 - y0) > Math.abs(x1 - x0);
        if (steep) { float t = x0; x0 = y0; y0 = t; t = x1; x1 = y1; y1 = t; }
        if (x0 > x1) { float t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; }
        float dx = x1 - x0;
        float dy = y1 - y0;
        float grad = dx < 0.001f ? 1.0f : dy / dx;
        int xStart = Math.round(x0);
        int xEnd = Math.round(x1);
        float intery = y0 + grad * (xStart - x0);
        for (int x = xStart; x <= xEnd; x++) {
            int iy = (int) Math.floor(intery);
            float f = intery - iy;
            int a1 = Math.max(1, Math.round(baseA * (1.0f - f)));
            int a2 = Math.round(baseA * f);
            if (steep) {
                ctx.fill(iy, x, iy + 1, x + 1, (a1 << 24) | rgb);
                if (a2 > 4) ctx.fill(iy + 1, x, iy + 2, x + 1, (a2 << 24) | rgb);
            } else {
                ctx.fill(x, iy, x + 1, iy + 1, (a1 << 24) | rgb);
                if (a2 > 4) ctx.fill(x, iy + 1, x + 1, iy + 2, (a2 << 24) | rgb);
            }
            intery += grad;
        }
    }

    public static void glassCard(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int fillColor, int borderColor, boolean shadow) {
        if (shadow) {
            fillRounded(ctx, x - 1, y + 3, w + 2, h, radius + 2, 0x16000000);
            fillRounded(ctx, x, y + 2, w, h, radius + 1, 0x26000000);
        }
        fillRounded(ctx, x, y, w, h, radius, fillColor);
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (w > r * 2 + 4 && h >= 10) {
            ctx.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, 0x18FFFFFF);
        }
        drawRoundedBorder(ctx, x, y, w, h, radius, borderColor);
    }

    public static void drawSmoothGlass(GuiGraphicsExtractor ctx, Theme t, int x, int y, int w, int h, int radius, int alphaVal, int rimColor) {
        fillRounded(ctx, x - 1, y + 3, w + 2, h, radius + 2, t.light ? 0x12000000 : 0x1A000000);
        fillRounded(ctx, x, y + 2, w, h, radius + 1, t.light ? 0x1E000000 : 0x2B000000);
        fillRoundedGradient(ctx, x, y, w, h, radius, alpha(t.panel, alphaVal), alpha(t.panelBottom, alphaVal));
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (w > r * 2 + 6 && h >= 12) {
            ctx.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, t.light ? 0x52FFFFFF : 0x22FFFFFF);
        }
        drawRoundedBorder(ctx, x, y, w, h, radius, rimColor);
    }

    public static void border(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y + 1, x + 1, y + h - 1, color);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    public static void panel(GuiGraphicsExtractor ctx, Theme t, int x, int y, int w, int h) {
        drawSmoothGlass(ctx, t, x, y, w, h, 8, t.light ? 236 : 210, t.glassRim);
    }

    public static boolean isKeyDown(int key) {
        return VersionInputBridge.isKeyDown(Minecraft.getInstance(), key);
    }

    public static boolean shiftDown() {
        return isKeyDown(InputConstants.KEY_LSHIFT) || isKeyDown(InputConstants.KEY_RSHIFT);
    }

    public static boolean controlDown() {
        return isKeyDown(InputConstants.KEY_LCONTROL) || isKeyDown(InputConstants.KEY_RCONTROL);
    }

    public static String trim(String s, int maxW) {
        if (s == null || s.isEmpty()) return "";
        String cacheKey = "B:" + maxW + ":" + s;
        String cached = TRIM_CACHE.get(cacheKey);
        if (cached != null) return cached;
        String res = trimUncached(s, maxW, false);
        if (TRIM_CACHE.size() > 1024) TRIM_CACHE.clear();
        TRIM_CACHE.put(cacheKey, res);
        return res;
    }

    public static String trimHeading(String s, int maxW) {
        if (s == null || s.isEmpty()) return "";
        String cacheKey = "H:" + maxW + ":" + s;
        String cached = TRIM_CACHE.get(cacheKey);
        if (cached != null) return cached;
        String res = trimUncached(s, maxW, true);
        if (TRIM_CACHE.size() > 1024) TRIM_CACHE.clear();
        TRIM_CACHE.put(cacheKey, res);
        return res;
    }

    private static String trimUncached(String s, int maxW, boolean heading) {
        int full = heading ? headingWidth(s) : width(s);
        if (full <= maxW) return s;
        String dots = "...";
        int dw = heading ? headingWidth(dots) : width(dots);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i));
            int cur = heading ? headingWidth(sb.toString()) : width(sb.toString());
            if (cur + dw > maxW) {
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
        t = Mth.clamp(t, 0f, 1f);
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    public static String keyName(int key) {
        if (key < 0) return "NONE";
        try {
            return VersionInputBridge.keyboardType().getOrCreate(key).getDisplayName().getString().toUpperCase();
        } catch (Throwable ignored) {
            return "KEY " + key;
        }
    }

    public static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    public static String duration(int ticks) {
        if (ticks < 0) return "\u221E";
        int secs = ticks / 20, mins = secs / 60, hrs = mins / 60;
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
        float norm = Mth.wrapDegrees(yaw);
        if (norm < 0) norm += 360f;
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        return dirs[Math.round(norm / 45f) % 8];
    }

    public static String modeLabel(Setting s) {
        return s == null ? "" : s.getMode();
    }

    public static void drawScrollbar(GuiGraphicsExtractor ctx, Theme t, int x, int y, int h, int scroll, int contentH, int viewH) {
        if (contentH <= viewH || viewH <= 0) return;
        fillRounded(ctx, x, y, 4, h, 2, alpha(t.border, 105));
        int thumbH = Math.max(24, (int) Math.round((double) viewH * h / contentH));
        int maxScroll = Math.max(1, contentH - viewH);
        int thumbY = y + (int) Math.round((double) scroll / maxScroll * (h - thumbH));
        fillRounded(ctx, x, thumbY, 4, thumbH, 2, alpha(Theme.effectiveAccent(t, 0L), 220));
    }

    public static void tooltip(GuiGraphicsExtractor ctx, List<String> lines, int mx, int my, int screenW, int screenH, Theme t) {
        if (lines == null || lines.isEmpty()) return;
        int w = 0;
        for (String line : lines) w = Math.max(w, smallWidth(line));
        int bw = w + 16, bh = lines.size() * 12 + 12;
        int bx = Math.min(mx + 10, screenW - bw - 6), by = Math.min(my + 10, screenH - bh - 6);
        drawSmoothGlass(ctx, t, bx, by, bw, bh, 7, 242, alpha(Theme.effectiveAccent(t, 0L), 185));
        int cy = by + 6;
        for (String line : lines) {
            small(ctx, line, bx + 8, cy, t.text);
            cy += 12;
        }
    }
}
