package dev.lowcore.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.lowcore.BrandLogo;
import dev.lowcore.client.VersionInputBridge;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.LowCorePresence;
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
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GuiUtil {
    public static final String FONT_BODY = "inter_regular";
    public static final String FONT_HEADING = "inter_semibold";
    public static final String FONT_SMALL = "inter_medium";
    public static final Identifier STATIC_LOGO = Identifier.fromNamespaceAndPath("lowcore", "textures/gui/logo.png");
    public static final Identifier STATIC_LOGO_PRO = Identifier.fromNamespaceAndPath("lowcore", "textures/gui/logo_pro.png");
    public static final Identifier STATIC_LOGO_WHITE = Identifier.fromNamespaceAndPath("lowcore", "textures/gui/logo_white.png");
    private static final FontDescription BODY_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_BODY));
    private static final FontDescription HEADING_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_HEADING));
    private static final FontDescription SMALL_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", FONT_SMALL));
    private static final FontDescription BADGES_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("lowcore", "badges"));

    public static final char BADGE_WHITE = '\uE001';
    public static final char BADGE_PRO = '\uE002';
    public static final char BADGE_CRIMSON = '\uE003';

    private static final String FONT_WARMUP_GLYPHS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789%.:/-+()[]|\u00B0_ ";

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

    public static void warmFontsStep(int step) {
        try {
            if (font() == null) return;
            if (ConfigManager.useCustomFont()) {
                String fk = switch (step) {
                    case 0 -> FONT_BODY;
                    case 1 -> FONT_SMALL;
                    default -> FONT_HEADING;
                };
                font().width(styled(FONT_WARMUP_GLYPHS, fk, false));
            }
            if (step == 2) {
                font().width(badgeGlyph(BADGE_PRO, 0xFFFFFF));
            }
        } catch (Throwable ignored) {
        }
    }

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    public static Component badgeGlyph(char ch, int rgbColor) {
        final int rgb = rgbColor & 0xFFFFFF;
        return Component.literal(String.valueOf(ch)).withStyle(s -> s.withFont(BADGES_FONT).withColor(rgb).withBold(false));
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

    public static void drawTextureTinted(GuiGraphicsExtractor ctx, Identifier texture, int x, int y, int w, int h, int color) {
        ctx.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0f, 0.0f, w, h, w, h, w, h, color);
    }

    public static void drawLogo(GuiGraphicsExtractor ctx, int x, int y, int size, float physicalScale, int fallbackAccent) {
        drawTexture(ctx, STATIC_LOGO, x, y, size, size);
    }

    public static void drawProLogo(GuiGraphicsExtractor ctx, int x, int y, int size) {
        drawTexture(ctx, STATIC_LOGO_PRO, x, y, size, size);
    }

    public static void drawWhiteLogo(GuiGraphicsExtractor ctx, int x, int y, int size) {
        drawTexture(ctx, STATIC_LOGO_WHITE, x, y, size, size);
    }

    public static boolean drawModuleIcon(GuiGraphicsExtractor ctx, String moduleId, int x, int y, int size, int color) {
        String iconKey = ModuleIcons.keyForModule(moduleId);
        Identifier iconTex = STATIC_ICONS.computeIfAbsent(iconKey,
                k -> Identifier.fromNamespaceAndPath("lowcore", "textures/gui/icons/" + k + ".png"));
        int tint = (color & 0xFF000000) == 0 ? (0xFF000000 | color) : color;
        drawTextureTinted(ctx, iconTex, x, y, size, size, tint);
        return true;
    }

    public static void enableScissor(GuiGraphicsExtractor ctx, int x1, int y1, int x2, int y2) { ctx.enableScissor(x1, y1, x2, y2); }
    public static void disableScissor(GuiGraphicsExtractor ctx) { ctx.disableScissor(); }

    public static Component nameTag(Component original) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return original;
        return nameTagForPlayer(mc.player.getUUID(), mc.player.getName().getString(), original, false);
    }

    public static Component nameTagForPlayer(UUID uuid, String playerName, Component original, boolean forTabList) {
        if (original == null) return null;
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod == null || !mod.enabled) return original;
        if (forTabList && !mod.bool("showTabIcon")) return original;

        Minecraft mc = Minecraft.getInstance();
        boolean isSelf = false;
        if (mc != null && mc.player != null) {
            if (uuid != null && uuid.equals(mc.player.getUUID())) {
                isSelf = true;
            } else if (playerName != null && !playerName.isEmpty() && playerName.equalsIgnoreCase(mc.player.getName().getString())) {
                isSelf = true;
            }
        }

        if (isSelf && !forTabList && !mod.bool("showSelf")) return original;
        if (!isSelf && !mod.bool("showOthers")) return original;

        boolean isPro;
        int style;
        int badgeColor;
        String customTag;

        if (isSelf) {
            String selfN = playerName != null && !playerName.isEmpty() ? playerName
                    : (mc != null && mc.player != null ? mc.player.getName().getString() : "");
            isPro = LauncherGuard.isPremiumForPlayer(selfN);
            style = LowCorePresence.styleFromLabel(mod.mode("iconStyle"));
            badgeColor = mod.color("color");
            customTag = mod.text("tag");
        } else {
            LowCorePresence.PeerBadge peer = LowCorePresence.getPeer(uuid, playerName);
            if (peer == null) return original;
            isPro = peer.premium;
            style = peer.style;
            badgeColor = peer.colorRgb;
            customTag = peer.customTag;
        }

        if (customTag == null || customTag.isBlank()) customTag = isPro ? "PRO" : "LOWCORE";
        if ((badgeColor & 0x00FFFFFF) == 0) {
            badgeColor = isPro ? 0xFFD447 : Theme.effectiveAccent(ModuleManager.theme(), 0L);
        }
        boolean chromaActive = isPro && (style == LowCorePresence.STYLE_CHROMA || (isSelf && mod.bool("chroma")));
        if (chromaActive) {
            badgeColor = Theme.chromaRgb(0L);
        }

        MutableComponent out = Component.empty();
        if (style != LowCorePresence.STYLE_TEXT_ONLY) {
            char glyph;
            int glyphTint = 0xFFFFFF;
            if (chromaActive) {
                glyph = BADGE_WHITE;
                glyphTint = badgeColor & 0xFFFFFF;
            } else if (style == LowCorePresence.STYLE_CRIMSON) {
                glyph = BADGE_CRIMSON;
            } else if (style == LowCorePresence.STYLE_WHITE) {
                glyph = BADGE_WHITE;
            } else {
                glyph = isPro ? BADGE_PRO : BADGE_WHITE;
            }
            out.append(badgeGlyph(glyph, glyphTint));
            out.append(Component.literal(" "));
        }

        boolean wantTextTag = (style == LowCorePresence.STYLE_TEXT_ONLY) || (!forTabList && mod.bool("showTextTag"));
        if (wantTextTag) {
            String label = (isPro && mod.bool("crown")) ? ("\u2605 " + customTag) : customTag;
            final int tagRgb = (isPro && !chromaActive && style == LowCorePresence.STYLE_AUTO)
                    ? 0xFFD447 : (badgeColor & 0xFFFFFF);
            out.append(Component.literal("[" + label + "] ")
                    .withStyle(s -> s.withColor(tagRgb).withBold(true)));
        }

        if (isPro && !forTabList && mod.bool("goldName")) {
            out.append(original.copy().withStyle(s -> s.withColor(0xFFE89E)));
        } else {
            out.append(original);
        }
        return out;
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
        int r = Math.min(Math.min(radius, RoundedCornerLut.MAX_RADIUS), Math.min(w, h) / 2);
        if (r <= 0) { ctx.fill(x, y, x + w, y + h, color); return; }

        ctx.fill(x + r, y, x + w - r, y + h, color);
        if (h > r * 2) {
            ctx.fill(x, y + r, x + r, y + h - r, color);
            ctx.fill(x + w - r, y + r, x + w, y + h - r, color);
        }

        int[] solids = RoundedCornerLut.SOLID_START[r];
        int[] aaPxs = RoundedCornerLut.AA_PX[r];
        int[] aaCovs = RoundedCornerLut.AA_COV[r];
        for (int i = 0; i < r; i++) {
            int solid = solids[i];
            int topY = y + i;
            int botY = y + h - 1 - i;
            if (solid < r) {
                ctx.fill(x + solid, topY, x + r, topY + 1, color);
                ctx.fill(x + w - r, topY, x + w - solid, topY + 1, color);
                ctx.fill(x + solid, botY, x + r, botY + 1, color);
                ctx.fill(x + w - r, botY, x + w - solid, botY + 1, color);
            }
            int apx = aaPxs[i];
            if (apx >= 0) {
                int ca = (baseA * aaCovs[i]) / 255;
                if (ca > 2) {
                    int aaCol = (ca << 24) | rgb;
                    ctx.fill(x + apx, topY, x + apx + 1, topY + 1, aaCol);
                    ctx.fill(x + w - 1 - apx, topY, x + w - apx, topY + 1, aaCol);
                    ctx.fill(x + apx, botY, x + apx + 1, botY + 1, aaCol);
                    ctx.fill(x + w - 1 - apx, botY, x + w - apx, botY + 1, aaCol);
                }
            }
        }
    }

    private static void fillRoundedShadow(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) return;
        int r = Math.min(Math.min(radius, RoundedCornerLut.MAX_RADIUS), Math.min(w, h) / 2);
        if (r <= 1) { ctx.fill(x, y, x + w, y + h, color); return; }
        ctx.fill(x + r, y, x + w - r, y + h, color);
        if (h > r * 2) {
            ctx.fill(x, y + r, x + r, y + h - r, color);
            ctx.fill(x + w - r, y + r, x + w, y + h - r, color);
        }
        // 2-step inset strips for low-alpha shadow: 8 fills total instead of ~100
        int halfR = r >> 1;
        if (halfR > 0) {
            ctx.fill(x + halfR, y + halfR, x + r, y + h - halfR, color);
            ctx.fill(x + w - r, y + halfR, x + w - halfR, y + h - halfR, color);
        }
    }

    public static void fillRoundedGradient(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int radius, int topColor, int bottomColor) {
        if (w <= 0 || h <= 0) return;
        if (topColor == bottomColor || h <= 2) {
            fillRounded(ctx, x, y, w, h, radius, topColor);
            return;
        }
        int r = Math.min(Math.min(radius, RoundedCornerLut.MAX_RADIUS), Math.min(w, h) / 2);
        if (r <= 0) {
            int bands = Math.min(h, 6);
            for (int b = 0; b < bands; b++) {
                int y0 = y + (b * h) / bands;
                int y1 = y + ((b + 1) * h) / bands;
                if (y1 <= y0) continue;
                ctx.fill(x, y0, x + w, y1, lerpColor(topColor, bottomColor, (b + 0.5f) / bands));
            }
            return;
        }

        int midY0 = y + r;
        int midY1 = y + h - r;
        if (midY1 > midY0) {
            int midH = midY1 - midY0;
            int bands = Math.min(midH, 6);
            for (int b = 0; b < bands; b++) {
                int by0 = midY0 + (b * midH) / bands;
                int by1 = midY0 + ((b + 1) * midH) / bands;
                if (by1 <= by0) continue;
                float frac = ((by0 + by1) * 0.5f - y) / Math.max(1f, (float) h);
                ctx.fill(x, by0, x + w, by1, lerpColor(topColor, bottomColor, frac));
            }
        }

        int[] solids = RoundedCornerLut.SOLID_START[r];
        int[] aaPxs = RoundedCornerLut.AA_PX[r];
        int[] aaCovs = RoundedCornerLut.AA_COV[r];
        int topA = (topColor >>> 24) & 0xFF, topRgb = topColor & 0x00FFFFFF;
        int botA = (bottomColor >>> 24) & 0xFF, botRgb = bottomColor & 0x00FFFFFF;
        for (int i = 0; i < r; i++) {
            int solid = solids[i];
            int topY = y + i;
            int botY = y + h - 1 - i;
            ctx.fill(x + solid, topY, x + w - solid, topY + 1, topColor);
            ctx.fill(x + solid, botY, x + w - solid, botY + 1, bottomColor);
            int apx = aaPxs[i];
            if (apx >= 0) {
                int cov = aaCovs[i];
                if (topA > 0) {
                    int ca = (topA * cov) / 255;
                    if (ca > 2) {
                        int aaTop = (ca << 24) | topRgb;
                        ctx.fill(x + apx, topY, x + apx + 1, topY + 1, aaTop);
                        ctx.fill(x + w - 1 - apx, topY, x + w - apx, topY + 1, aaTop);
                    }
                }
                if (botA > 0) {
                    int ca = (botA * cov) / 255;
                    if (ca > 2) {
                        int aaBot = (ca << 24) | botRgb;
                        ctx.fill(x + apx, botY, x + apx + 1, botY + 1, aaBot);
                        ctx.fill(x + w - 1 - apx, botY, x + w - apx, botY + 1, aaBot);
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
        int r = Math.min(Math.min(radius, RoundedCornerLut.MAX_RADIUS), Math.min(w, h) / 2);
        if (r <= 0) { border(ctx, x, y, w, h, color); return; }

        ctx.fill(x + r, y, x + w - r, y + 1, color);
        ctx.fill(x + r, y + h - 1, x + w - r, y + h, color);
        if (h > r * 2) {
            ctx.fill(x, y + r, x + 1, y + h - r, color);
            ctx.fill(x + w - 1, y + r, x + w, y + h - r, color);
        }

        int[] bPx = RoundedCornerLut.BORDER_PX[r];
        int[] bCov = RoundedCornerLut.BORDER_COV[r];
        int[] sPx = RoundedCornerLut.BORDER_AA_PX[r];
        int[] sCov = RoundedCornerLut.BORDER_AA_COV[r];
        for (int i = 0; i < r; i++) {
            int topY = y + i;
            int botY = y + h - 1 - i;
            int px = bPx[i];
            if (px >= 0) {
                int ca = (baseA * bCov[i]) / 255;
                if (ca > 2) {
                    int c = (ca << 24) | rgb;
                    ctx.fill(x + px, topY, x + px + 1, topY + 1, c);
                    ctx.fill(x + w - 1 - px, topY, x + w - px, topY + 1, c);
                    ctx.fill(x + px, botY, x + px + 1, botY + 1, c);
                    ctx.fill(x + w - 1 - px, botY, x + w - px, botY + 1, c);
                }
            }
            int apx = sPx[i];
            if (apx >= 0) {
                int ca = (baseA * sCov[i]) / 255;
                if (ca > 3) {
                    int c = (ca << 24) | rgb;
                    ctx.fill(x + apx, topY, x + apx + 1, topY + 1, c);
                    ctx.fill(x + w - 1 - apx, topY, x + w - apx, topY + 1, c);
                    ctx.fill(x + apx, botY, x + apx + 1, botY + 1, c);
                    ctx.fill(x + w - 1 - apx, botY, x + w - apx, botY + 1, c);
                }
            }
        }
    }

    public static void fillCircle(GuiGraphicsExtractor ctx, int cx, int cy, int radius, int color) {
        if (radius <= 0) return;
        int baseA = (color >>> 24) & 0xFF;
        if (baseA == 0) return;
        int r = Math.min(radius, RoundedCornerLut.MAX_RADIUS);
        int rgb = color & 0x00FFFFFF;
        int[] spans = RoundedCornerLut.CIRCLE_SPAN[r];
        int[] covs = RoundedCornerLut.CIRCLE_AA_COV[r];
        for (int dy = 0; dy <= r; dy++) {
            int span = spans[dy];
            int cov = covs[dy];
            int yTop = cy - dy;
            int yBot = cy + dy;
            if (span > 0) {
                ctx.fill(cx - span, yTop, cx + span + 1, yTop + 1, color);
                if (dy != 0) ctx.fill(cx - span, yBot, cx + span + 1, yBot + 1, color);
            } else if (dy == 0) {
                ctx.fill(cx, cy, cx + 1, cy + 1, color);
            }
            if (cov > 0) {
                int ca = (baseA * cov) / 255;
                if (ca > 3) {
                    int c = (ca << 24) | rgb;
                    int px = span + 1;
                    ctx.fill(cx - px, yTop, cx - px + 1, yTop + 1, c);
                    ctx.fill(cx + px, yTop, cx + px + 1, yTop + 1, c);
                    if (dy != 0) {
                        ctx.fill(cx - px, yBot, cx - px + 1, yBot + 1, c);
                        ctx.fill(cx + px, yBot, cx + px + 1, yBot + 1, c);
                    }
                }
            }
        }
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
            fillRoundedShadow(ctx, x, y + 2, w, h, radius + 1, 0x28000000);
        }
        fillRounded(ctx, x, y, w, h, radius, fillColor);
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (w > r * 2 + 4 && h >= 10) {
            ctx.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, 0x18FFFFFF);
        }
        drawRoundedBorder(ctx, x, y, w, h, radius, borderColor);
    }

    public static void drawSmoothGlass(GuiGraphicsExtractor ctx, Theme t, int x, int y, int w, int h, int radius, int alphaVal, int rimColor) {
        fillRoundedShadow(ctx, x, y + 2, w, h, radius + 1, t.light ? 0x1C000000 : 0x2C000000);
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
