package dev.lowcore.gui;

import dev.lowcore.BrandLogo;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.LowCorePresence;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Setting;
import dev.lowcore.core.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GuiUtil {
    public static final String FONT_BODY = "inter_regular";
    public static final String FONT_HEADING = "inter_semibold";
    public static final String FONT_SMALL = "inter_medium";
    public static final Identifier STATIC_LOGO = Identifier.of("lowcore", "textures/gui/logo.png");
    public static final Identifier STATIC_LOGO_CHRISTMAS = Identifier.of("lowcore", "textures/gui/christmaslowcore.png");
    public static final Identifier STATIC_LOGO_PRO = Identifier.of("lowcore", "textures/gui/logo_pro.png");
    public static final Identifier STATIC_LOGO_WHITE = Identifier.of("lowcore", "textures/gui/logo_white.png");
    private static final Identifier UI_ROUNDED_FILL = Identifier.of("lowcore", "textures/gui/ui/rounded_fill.png");
    private static final Identifier UI_ROUNDED_BORDER = Identifier.of("lowcore", "textures/gui/ui/rounded_border.png");
    private static final Identifier BODY_ID = Identifier.of("lowcore", FONT_BODY);
    private static final Identifier HEADING_ID = Identifier.of("lowcore", FONT_HEADING);
    private static final Identifier SMALL_ID = Identifier.of("lowcore", FONT_SMALL);
    private static final Identifier BADGES_ID = Identifier.of("lowcore", "badges");

    public static final char BADGE_WHITE = '\uE001';
    public static final char BADGE_PRO = '\uE002';
    public static final char BADGE_CRIMSON = '\uE003';

    private static final String FONT_WARMUP_GLYPHS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789%.:/-+()[]|\u00B0_ ";

    private static final Map<String, Text> TEXT_CACHE = new HashMap<>();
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
                font().getWidth(styled(FONT_WARMUP_GLYPHS, fk, false));
            }
            if (step == 2) {
                font().getWidth(badgeGlyph(BADGE_PRO, 0xFFFFFF));
            }
        } catch (Throwable ignored) {
        }
    }

    public static TextRenderer font() {
        return MinecraftClient.getInstance().textRenderer;
    }

    public static Text badgeGlyph(char ch, int rgbColor) {
        final int rgb = rgbColor & 0xFFFFFF;
        return Text.literal(String.valueOf(ch)).styled(s -> s.withFont(BADGES_ID).withColor(rgb).withBold(false));
    }

    public static Text styled(String s, String fontKey, boolean bold) {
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
            Text cached = TEXT_CACHE.get(key);
            if (cached != null) return cached;
            if (TEXT_CACHE.size() > 1024) TEXT_CACHE.clear();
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
        Identifier src = switch (fontKey) {
            case FONT_HEADING -> HEADING_ID;
            case FONT_SMALL -> SMALL_ID;
            default -> BODY_ID;
        };
        return Text.literal(s).styled(style -> style.withFont(src).withBold(bold));
    }

    public static void drawTexture(DrawContext ctx, Identifier texture, int x, int y, int w, int h) {
        ctx.drawTexture(texture, x, y, 0.0f, 0.0f, w, h, w, h);
    }

    public static void drawTextureScaled(DrawContext ctx, Identifier texture, int x, int y, int w, int h, int texW, int texH) {
        ctx.drawTexture(texture, x, y, w, h, 0.0f, 0.0f, texW, texH, texW, texH);
    }

    public static int contrastTextOnAccent(int argb) {
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        return lum > 140.0 ? 0xFF0B101B : 0xFFFFFFFF;
    }

    public static void drawTextureTinted(DrawContext ctx, Identifier texture, int x, int y, int w, int h, int color) {
        float a = ((color >>> 24) & 0xFF) / 255.0f;
        float r = ((color >>> 16) & 0xFF) / 255.0f;
        float g = ((color >>> 8) & 0xFF) / 255.0f;
        float b = (color & 0xFF) / 255.0f;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        ctx.setShaderColor(r, g, b, a);
        ctx.drawTexture(texture, x, y, 0.0f, 0.0f, w, h, w, h);
        ctx.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    public static void drawLogo(DrawContext ctx, int x, int y, int size, float physicalScale, int fallbackAccent) {
        Identifier tex = Theme.shouldUseChristmasLogo(ConfigManager.themeId()) ? STATIC_LOGO_CHRISTMAS : STATIC_LOGO;
        drawTexture(ctx, tex, x, y, size, size);
    }

    public static void drawProLogo(DrawContext ctx, int x, int y, int size) {
        drawTexture(ctx, STATIC_LOGO_PRO, x, y, size, size);
    }

    public static void drawWhiteLogo(DrawContext ctx, int x, int y, int size) {
        drawTexture(ctx, STATIC_LOGO_WHITE, x, y, size, size);
    }

    public static boolean drawModuleIcon(DrawContext ctx, String moduleId, int x, int y, int size, int color) {
        String iconKey = ModuleIcons.keyForModule(moduleId);
        Identifier iconTex = STATIC_ICONS.computeIfAbsent(iconKey,
                k -> Identifier.of("lowcore", "textures/gui/icons/" + k + ".png"));
        int tint = (color & 0xFF000000) == 0 ? (0xFF000000 | color) : color;
        drawTextureTinted(ctx, iconTex, x, y, size, size, tint);
        return true;
    }

    public static void enableScissor(DrawContext ctx, int x1, int y1, int x2, int y2) {
        Matrix4f m = ctx.getMatrices().peek().getPositionMatrix();
        Vector3f a = m.transformPosition((float) x1, (float) y1, 0f, new Vector3f());
        Vector3f b = m.transformPosition((float) x2, (float) y2, 0f, new Vector3f());
        ctx.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
    }
    public static void disableScissor(DrawContext ctx) { ctx.disableScissor(); }

    public static Text nameTag(Text original) {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc == null || mc.player == null) return original;
            String selfName = mc.player.getName() != null ? mc.player.getName().getString() : "";
            return nameTagForPlayer(mc.player.getUuid(), selfName, original, false);
        } catch (Throwable ignored) {
            return original;
        }
    }

    public static Text nameTagForPlayer(UUID uuid, String playerName, Text original, boolean forTabList) {
        if (original == null) return null;
        try {
            Module mod = ModuleManager.get("nametag_prefix");
            if (mod == null || !mod.enabled) return original;
            if (forTabList && !mod.bool("showTabIcon")) return original;

            MinecraftClient mc = MinecraftClient.getInstance();
            String selfName = (mc != null && mc.player != null && mc.player.getName() != null)
                    ? mc.player.getName().getString() : "";
            boolean isSelf = false;
            if (mc != null && mc.player != null) {
                if (uuid != null && uuid.equals(mc.player.getUuid())) {
                    isSelf = true;
                } else if (playerName != null && !playerName.isEmpty() && playerName.equalsIgnoreCase(selfName)) {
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
                String selfN = playerName != null && !playerName.isEmpty() ? playerName : selfName;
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

            MutableText out = Text.empty();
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
                out.append(Text.literal(" "));
            }

            boolean wantTextTag = (style == LowCorePresence.STYLE_TEXT_ONLY) || (!forTabList && mod.bool("showTextTag"));
            if (wantTextTag) {
                String label = (isPro && mod.bool("crown")) ? ("\u2605 " + customTag) : customTag;
                final int tagRgb = (isPro && !chromaActive && style == LowCorePresence.STYLE_AUTO)
                        ? 0xFFD447 : (badgeColor & 0xFFFFFF);
                out.append(Text.literal("[" + label + "] ")
                        .styled(s -> s.withColor(tagRgb).withBold(true)));
            }

            if (isPro && !forTabList && mod.bool("goldName")) {
                out.append(original.copy().styled(s -> s.withColor(0xFFE89E)));
            } else {
                out.append(original);
            }
            return out;
        } catch (Throwable ignored) {
            return original;
        }
    }

    private static int cachedWidth(String fontKey, String s) {
        if (s == null || s.isEmpty()) return 0;
        if (s.length() <= 64) {
            String key = fontKey + ":" + s;
            Integer w = WIDTH_CACHE.get(key);
            if (w != null) return w;
            if (WIDTH_CACHE.size() > 2048) WIDTH_CACHE.clear();
            int measured = font().getWidth(styled(s, fontKey, false));
            WIDTH_CACHE.put(key, measured);
            return measured;
        }
        return font().getWidth(styled(s, fontKey, false));
    }

    public static int width(String s) { return cachedWidth(FONT_BODY, s); }
    public static int headingWidth(String s) { return cachedWidth(FONT_HEADING, s); }
    public static int smallWidth(String s) { return cachedWidth(FONT_SMALL, s); }
    public static void text(DrawContext ctx, String s, int x, int y, int color) { ctx.drawText(font(), styled(s, FONT_BODY, false), x, y, color, false); }
    public static void textShadow(DrawContext ctx, String s, int x, int y, int color) { ctx.drawText(font(), styled(s, FONT_BODY, false), x, y, color, true); }
    public static void heading(DrawContext ctx, String s, int x, int y, int color) { ctx.drawText(font(), styled(s, FONT_HEADING, false), x, y, color, false); }
    public static void small(DrawContext ctx, String s, int x, int y, int color) { ctx.drawText(font(), styled(s, FONT_SMALL, false), x, y, color, false); }
    public static void text(DrawContext ctx, Text t, int x, int y, int color) { ctx.drawText(font(), t, x, y, color, false); }
    public static void centered(DrawContext ctx, String s, int cx, int y, int color) { text(ctx, s, cx - width(s) / 2, y, color); }
    public static void centeredHeading(DrawContext ctx, String s, int cx, int y, int color) { heading(ctx, s, cx - headingWidth(s) / 2, y, color); }
    public static void centeredSmall(DrawContext ctx, String s, int cx, int y, int color) { small(ctx, s, cx - smallWidth(s) / 2, y, color); }

    public static void push(DrawContext ctx) { ctx.getMatrices().push(); }
    public static void pop(DrawContext ctx) { ctx.getMatrices().pop(); }
    public static void translate(DrawContext ctx, float x, float y) { ctx.getMatrices().translate(x, y, 0.0f); }
    public static void scale(DrawContext ctx, float sx, float sy) { ctx.getMatrices().scale(sx, sy, 1.0f); }

    private static void drawSubTextureTinted(DrawContext ctx, Identifier texture, int x, int y, int w, int h,
                                             float u, float v, int rw, int rh, int tw, int th, int color) {
        int aInt = (color >>> 24) & 0xFF;
        if (aInt == 0 || w <= 0 || h <= 0) return;
        float a = aInt / 255.0f;
        float r = ((color >>> 16) & 0xFF) / 255.0f;
        float g = ((color >>> 8) & 0xFF) / 255.0f;
        float b = (color & 0xFF) / 255.0f;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        ctx.setShaderColor(r, g, b, a);
        ctx.drawTexture(texture, x, y, w, h, u, v, rw, rh, tw, th);
        ctx.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static int scaleAlpha(int color, int cov255) {
        int a = (((color >>> 24) & 0xFF) * cov255 + 127) / 255;
        if (a <= 0) return 0;
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static boolean isFastHudPass() {
        return !ModuleManager.renderingHudEditor && MinecraftClient.getInstance().currentScreen == null;
    }

    public static void fillRounded(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) return;
        if (((color >>> 24) & 0xFF) == 0) return;
        int r = Math.min(RoundedCornerLut.MAX_RADIUS, Math.min(radius, Math.min(w, h) / 2));
        if (r <= 1) {
            ctx.fill(x, y, x + w, y + h, color);
            return;
        }
        int[] solid = RoundedCornerLut.SOLID_START[r];
        int i = 0;
        while (i < r) {
            int s = solid[i];
            if (s <= 0) break;
            int j = i + 1;
            while (j < r && solid[j] == s) j++;
            if (x + s < x + w - s) {
                ctx.fill(x + s, y + i, x + w - s, y + j, color);
                ctx.fill(x + s, y + h - j, x + w - s, y + h - i, color);
            }
            i = j;
        }
        if (h > i * 2) {
            ctx.fill(x, y + i, x + w, y + h - i, color);
        }
        int[] aaPx = RoundedCornerLut.AA_PX[r];
        int[] aaCov = RoundedCornerLut.AA_COV[r];
        for (int row = 0; row < r; row++) {
            int px = aaPx[row];
            if (px < 0) continue;
            int cov = aaCov[row];
            if (cov <= 0) continue;
            int aaCol = scaleAlpha(color, cov);
            if (aaCol == 0) continue;
            int rx = x + w - 1 - px;
            int by = y + h - 1 - row;
            if (x + px < rx && y + row < by) {
                ctx.fill(x + px, y + row, x + px + 1, y + row + 1, aaCol);
                ctx.fill(rx, y + row, rx + 1, y + row + 1, aaCol);
                ctx.fill(x + px, by, x + px + 1, by + 1, aaCol);
                ctx.fill(rx, by, rx + 1, by + 1, aaCol);
            }
        }
    }

    public static void fillRoundedGradient(DrawContext ctx, int x, int y, int w, int h, int radius, int topColor, int bottomColor) {
        if (w <= 0 || h <= 0) return;
        if (topColor == bottomColor || h <= 8) {
            fillRounded(ctx, x, y, w, h, radius, lerpColor(topColor, bottomColor, 0.5f));
            return;
        }
        int r = Math.min(RoundedCornerLut.MAX_RADIUS, Math.min(radius, Math.min(w, h) / 2));
        if (r <= 1) {
            int bands = Math.min(h, 4);
            for (int b = 0; b < bands; b++) {
                int sy0 = y + (b * h) / bands;
                int sy1 = y + ((b + 1) * h) / bands;
                if (sy1 > sy0) {
                    ctx.fill(x, sy0, x + w, sy1, lerpColor(topColor, bottomColor, (b + 0.5f) / bands));
                }
            }
            return;
        }
        int[] solid = RoundedCornerLut.SOLID_START[r];
        int i = 0;
        while (i < r) {
            int s = solid[i];
            if (s <= 0) break;
            int j = i + 1;
            while (j < r && solid[j] == s) j++;
            if (x + s < x + w - s) {
                int colTop = lerpColor(topColor, bottomColor, ((i + j) * 0.5f) / h);
                int colBot = lerpColor(topColor, bottomColor, (h - (i + j) * 0.5f) / h);
                ctx.fill(x + s, y + i, x + w - s, y + j, colTop);
                ctx.fill(x + s, y + h - j, x + w - s, y + h - i, colBot);
            }
            i = j;
        }
        int midY0 = y + i;
        int midY1 = y + h - i;
        int midH = midY1 - midY0;
        if (midH > 0) {
            int bands = Math.min(midH, 3);
            for (int b = 0; b < bands; b++) {
                int sy0 = midY0 + (b * midH) / bands;
                int sy1 = midY0 + ((b + 1) * midH) / bands;
                if (sy1 > sy0) {
                    float midRel = ((sy0 + sy1) * 0.5f - y) / h;
                    ctx.fill(x, sy0, x + w, sy1, lerpColor(topColor, bottomColor, midRel));
                }
            }
        }
        int[] aaPx = RoundedCornerLut.AA_PX[r];
        int[] aaCov = RoundedCornerLut.AA_COV[r];
        for (int row = 0; row < r; row++) {
            int px = aaPx[row];
            if (px < 0) continue;
            int cov = aaCov[row];
            if (cov <= 0) continue;
            int rx = x + w - 1 - px;
            int by = y + h - 1 - row;
            if (x + px < rx && y + row < by) {
                int topAa = scaleAlpha(lerpColor(topColor, bottomColor, (row + 0.5f) / h), cov);
                int botAa = scaleAlpha(lerpColor(topColor, bottomColor, (h - row - 0.5f) / h), cov);
                if (topAa != 0) {
                    ctx.fill(x + px, y + row, x + px + 1, y + row + 1, topAa);
                    ctx.fill(rx, y + row, rx + 1, y + row + 1, topAa);
                }
                if (botAa != 0) {
                    ctx.fill(x + px, by, x + px + 1, by + 1, botAa);
                    ctx.fill(rx, by, rx + 1, by + 1, botAa);
                }
            }
        }
    }

    public static void drawRoundedBorder(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 2 || h <= 2) return;
        if (((color >>> 24) & 0xFF) == 0) return;
        int r = Math.min(RoundedCornerLut.MAX_RADIUS, Math.min(radius, Math.min(w, h) / 2));
        if (r <= 1) {
            border(ctx, x, y, w, h, color);
            return;
        }
        // Straight horizontal & vertical spans between the 4 corner arcs
        if (x + r < x + w - r) {
            ctx.fill(x + r, y, x + w - r, y + 1, color);
            ctx.fill(x + r, y + h - 1, x + w - r, y + h, color);
        }
        if (y + r < y + h - r) {
            ctx.fill(x, y + r, x + 1, y + h - r, color);
            ctx.fill(x + w - 1, y + r, x + w, y + h - r, color);
        }
        // Anti-aliased SDF corner arcs from RoundedCornerLut
        int[] bPx = RoundedCornerLut.BORDER_PX[r];
        int[] bCov = RoundedCornerLut.BORDER_COV[r];
        int[] aaPx = RoundedCornerLut.BORDER_AA_PX[r];
        int[] aaCov = RoundedCornerLut.BORDER_AA_COV[r];
        for (int row = 0; row < r; row++) {
            int by = y + h - 1 - row;
            int px = bPx[row];
            if (px >= 0 && px < r && bCov[row] > 0) {
                int c = scaleAlpha(color, bCov[row]);
                int rx = x + w - 1 - px;
                if (c != 0 && x + px < rx && y + row < by) {
                    ctx.fill(x + px, y + row, x + px + 1, y + row + 1, c);
                    ctx.fill(rx, y + row, rx + 1, y + row + 1, c);
                    ctx.fill(x + px, by, x + px + 1, by + 1, c);
                    ctx.fill(rx, by, rx + 1, by + 1, c);
                }
            }
            int apx = aaPx[row];
            if (apx >= 0 && apx < r && aaCov[row] > 0) {
                int ac = scaleAlpha(color, aaCov[row]);
                int arx = x + w - 1 - apx;
                if (ac != 0 && x + apx < arx && y + row < by) {
                    ctx.fill(x + apx, y + row, x + apx + 1, y + row + 1, ac);
                    ctx.fill(arx, y + row, arx + 1, y + row + 1, ac);
                    ctx.fill(x + apx, by, x + apx + 1, by + 1, ac);
                    ctx.fill(arx, by, arx + 1, by + 1, ac);
                }
            }
        }
    }

    public static void fillCircle(DrawContext ctx, int cx, int cy, int radius, int color) {
        if (radius <= 0 || ((color >>> 24) & 0xFF) == 0) return;
        fillRounded(ctx, cx - radius, cy - radius, radius * 2, radius * 2, radius, color);
    }

    public static void drawSmoothLine(DrawContext ctx, float x0, float y0, float x1, float y1, int color) {
        if (((color >>> 24) & 0xFF) == 0) return;
        int ix0 = Math.round(x0), iy0 = Math.round(y0);
        int ix1 = Math.round(x1), iy1 = Math.round(y1);
        int dx = Math.abs(ix1 - ix0), dy = Math.abs(iy1 - iy0);
        int steps = Math.max(1, Math.min(6, Math.max(dx, dy) / 2));
        for (int i = 0; i < steps; i++) {
            float t0 = (float) i / steps;
            float t1 = (float) (i + 1) / steps;
            int sx0 = Math.round(x0 + (x1 - x0) * t0);
            int sy0 = Math.round(y0 + (y1 - y0) * t0);
            int sx1 = Math.round(x0 + (x1 - x0) * t1);
            int sy1 = Math.round(y0 + (y1 - y0) * t1);
            int minX = Math.min(sx0, sx1), maxX = Math.max(sx0, sx1) + 1;
            int minY = Math.min(sy0, sy1), maxY = Math.max(sy0, sy1) + 1;
            ctx.fill(minX, minY, maxX, Math.min(maxY, minY + 2), color);
        }
    }

    public static void glassCard(DrawContext ctx, int x, int y, int w, int h, int radius, int fillColor, int borderColor, boolean shadow) {
        fillRounded(ctx, x, y, w, h, radius, fillColor);
        drawRoundedBorder(ctx, x, y, w, h, radius, borderColor);
    }

    public static void drawSmoothGlass(DrawContext ctx, Theme t, int x, int y, int w, int h, int radius, int alphaVal, int rimColor) {
        int style = ConfigManager.mainMenuStyle();
        int effRadius = (style == 2) ? Math.min(5, radius) : radius;
        if (style == 1) {
            int glassA = t.light
                    ? Math.max(96, Math.min(182, (alphaVal * 66) / 100))
                    : Math.max(58, Math.min(148, (alphaVal * 52) / 100));
            int fillCol = t.light
                    ? lerpColor(alpha(t.panel, glassA), alpha(0xFFFFFFFF, Math.min(220, glassA + 28)), 0.24f)
                    : lerpColor(alpha(t.panel, glassA), alpha(0xFFFFFFFF, Math.min(180, glassA + 14)), 0.08f);
            fillRounded(ctx, x, y, w, h, effRadius, fillCol);
            if (w > effRadius * 2 + 6 && h > 10) {
                ctx.fill(x + Math.max(effRadius, 4), y + 1, x + w - Math.max(effRadius, 4), y + 2,
                        t.light ? 0xA4FFFFFF : 0x38FFFFFF);
            }
            int glassRim = lerpColor(rimColor, t.light ? 0xD8FFFFFF : 0x70FFFFFF, 0.36f);
            drawRoundedBorder(ctx, x, y, w, h, effRadius, glassRim);
        } else if (style == 2) {
            int minA = Math.min(246, alphaVal + (t.light ? 16 : 28));
            fillRounded(ctx, x, y, w, h, effRadius, alpha(t.panel, minA));
            drawRoundedBorder(ctx, x, y, w, h, effRadius, t.border);
        } else {
            fillRounded(ctx, x, y, w, h, effRadius, alpha(t.panel, alphaVal));
            if (w > effRadius * 2 + 6 && h > 10) {
                ctx.fill(x + Math.max(effRadius, 4), y + 1, x + w - Math.max(effRadius, 4), y + 2,
                        t.light ? 0x80FFFFFF : 0x22FFFFFF);
            }
            drawRoundedBorder(ctx, x, y, w, h, effRadius, rimColor);
        }
    }

    public static void border(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y + 1, x + 1, y + h - 1, color);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    public static void panel(DrawContext ctx, Theme t, int x, int y, int w, int h) {
        drawSmoothGlass(ctx, t, x, y, w, h, 8, t.light ? 236 : 210, t.glassRim);
    }

    public static boolean isKeyDown(int key) {
        if (key < 0) return false;
        long handle = MinecraftClient.getInstance().getWindow().getHandle();
        return GLFW.glfwGetKey(handle, key) == GLFW.GLFW_PRESS;
    }
    public static boolean shiftDown() { return isKeyDown(GLFW.GLFW_KEY_LEFT_SHIFT) || isKeyDown(GLFW.GLFW_KEY_RIGHT_SHIFT); }
    public static boolean controlDown() { return isKeyDown(GLFW.GLFW_KEY_LEFT_CONTROL) || isKeyDown(GLFW.GLFW_KEY_RIGHT_CONTROL); }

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

    public static boolean hover(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    public static int alpha(int color, int a) { return ((a & 0xFF) << 24) | (color & 0x00FFFFFF); }
    public static int lerpColor(int a, int b, float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
    public static String keyName(int key) {
        if (key < 0) return "NONE";
        try { return InputUtil.Type.KEYSYM.createFromCode(key).getLocalizedText().getString().toUpperCase(); }
        catch (Throwable ignored) { return "KEY " + key; }
    }
    public static String hex(int color) { return String.format("#%06X", color & 0xFFFFFF); }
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
        int v = level; StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vals.length; i++) while (v >= vals[i]) { v -= vals[i]; sb.append(syms[i]); }
        return sb.toString();
    }
    public static String facing(float yaw) {
        float norm = MathHelper.wrapDegrees(yaw); if (norm < 0) norm += 360f;
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        return dirs[Math.round(norm / 45f) % 8];
    }
    public static String modeLabel(Setting s) { return s == null ? "" : s.getMode(); }
    public static void drawScrollbar(DrawContext ctx, Theme t, int x, int y, int h, int scroll, int contentH, int viewH) {
        if (contentH <= viewH || viewH <= 0) return;
        fillRounded(ctx, x, y, 4, h, 2, alpha(t.border, 105));
        int thumbH = Math.max(24, (int) Math.round((double) viewH * h / contentH));
        int maxScroll = Math.max(1, contentH - viewH);
        int thumbY = y + (int) Math.round((double) scroll / maxScroll * (h - thumbH));
        fillRounded(ctx, x, thumbY, 4, thumbH, 2, alpha(Theme.effectiveAccent(t, 0L), 220));
    }
    public static void tooltip(DrawContext ctx, List<String> lines, int mx, int my, int screenW, int screenH, Theme t) {
        if (lines == null || lines.isEmpty()) return;
        int w = 0; for (String line : lines) w = Math.max(w, smallWidth(line));
        int bw = w + 16, bh = lines.size() * 12 + 12;
        int bx = Math.min(mx + 10, screenW - bw - 6), by = Math.min(my + 10, screenH - bh - 6);
        drawSmoothGlass(ctx, t, bx, by, bw, bh, 7, 242, alpha(Theme.effectiveAccent(t, 0L), 185));
        int cy = by + 6;
        for (String line : lines) { small(ctx, line, bx + 8, cy, t.text); cy += 12; }
    }
}
