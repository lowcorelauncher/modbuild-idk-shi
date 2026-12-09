package dev.lowcore.gui;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Theme;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.SkinManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * OneClient-inspired customizable LowCore startup & main menu screen.
 */
public class LowCoreTitleScreen extends LowCoreScreen {
    private static boolean promptDismissedSession = false;

    private final long openedAtMs = System.currentTimeMillis();
    private int launchTab = 0; // 0 = Singleplayer, 1 = Multiplayer
    private boolean customizerOpen = false;
    private float characterYaw = 18.0f;
    private boolean draggingChar = false;
    private double lastDragX;

    private BufferedImage cachedSkinRef;
    private final int[][] headPixels = new int[8][8];
    private final int[][] torsoPixels = new int[8][12];
    private final int[][] armPixels = new int[4][12];
    private final int[][] legPixels = new int[4][12];
    private boolean hasParsedSkin = false;

    public LowCoreTitleScreen() {
        super(Text.literal("LowCore"));
        ConfigManager.syncLauncherCosmeticsIfUpdated();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered inside render()
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        GuiUtil.beginGuiFrame();
        long now = System.currentTimeMillis();
        float anim = (now - openedAtMs) / 1000.0f;
        Theme t = ModuleManager.theme();
        boolean dark = ConfigManager.isMainMenuDark();
        int style = ConfigManager.mainMenuStyle();
        int accent = Theme.effectiveAccent(t, 0L);

        renderBackdrop(ctx, dark, style, accent, anim, now);
        renderTopNav(ctx, mx, my, dark, style, accent, t);

        if (ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession) {
            renderVanillaPrompt(ctx, mx, my, dark, style, accent);
        }

        if (ConfigManager.isMainMenuShowPlayer()) {
            renderCharacterShowcase(ctx, mx, my, dark, style, accent, anim);
        }

        if (ConfigManager.isMainMenuShowWidget()) {
            renderBottomLeftWidget(ctx, mx, my, dark, style, accent);
        }

        renderLaunchPanel(ctx, mx, my, dark, style, accent);

        if (customizerOpen) {
            renderLookAndFeelDrawer(ctx, mx, my, dark, style, accent);
        }

        renderFooterBar(ctx, dark, accent);
    }

    private void renderBackdrop(DrawContext ctx, boolean dark, int style, int accent, float anim, long now) {
        int topCol = dark ? 0xFF0A0E18 : 0xFFD9E6F7;
        int midCol = dark ? 0xFF10182B : 0xFFC5DAF2;
        int botCol = dark ? 0xFF070A12 : 0xFFADC7E8;

        int split1 = (height * 45) / 100;
        ctx.fillGradient(0, 0, width, split1, topCol, midCol);
        ctx.fillGradient(0, split1, width, height, midCol, botCol);

        // Subtle atmospheric horizon glow tinted by active theme accent
        int glow = GuiUtil.alpha(accent, dark ? 42 : 48);
        int horizonY = (height * 62) / 100;
        ctx.fillGradient(0, horizonY - 70, width, horizonY, 0x00000000, glow);
        ctx.fillGradient(0, horizonY, width, horizonY + 80, glow, 0x00000000);

        // Minimal stylized snowy village / horizon silhouettes matching the sleek night backdrop feel
        int hillBack = dark ? 0x99121B2E : 0x889AB5D8;
        int hillFront = dark ? 0xC80C1220 : 0xAA86A5CE;
        for (int x = 0; x < width; x += 28) {
            int wave = Math.round((float) Math.sin(x * 0.014 + anim * 0.12) * 14f + (float) Math.cos(x * 0.029) * 8f);
            int hy = horizonY + 12 + wave;
            ctx.fill(x, hy, x + 28, height, hillBack);
            int wave2 = Math.round((float) Math.sin(x * 0.02 + 1.4) * 10f);
            ctx.fill(x, horizonY + 38 + wave2, x + 28, height, hillFront);
        }

        // Subtle ground grid / snow reflection dots
        int gridCol = dark ? 0x10FFFFFF : 0x1EFFFFFF;
        for (int gx = 0; gx < width; gx += 48) {
            ctx.fill(gx, horizonY + 48, gx + 1, height, gridCol);
        }
        for (int i = 0; i < 28; i++) {
            long seed = (i + 1L) * 2654435761L;
            float fx = ((seed & 0xFFFF) / 65535.0f) * width;
            float fy = ((((seed >>> 16) & 0xFFFF) / 65535.0f) * (horizonY - 20))
                    + (float) Math.sin(anim * 0.6f + i) * 3.0f;
            int sx = Math.round((fx + anim * (4 + (i % 5))) % Math.max(1, width));
            int sy = Math.max(36, Math.round(fy));
            int a = dark ? (75 + (i % 4) * 35) : (90 + (i % 4) * 25);
            int dotCol = (i % 5 == 0) ? GuiUtil.alpha(accent, a) : GuiUtil.alpha(0xFFFFFFFF, a);
            ctx.fill(sx, sy, sx + (i % 3 == 0 ? 2 : 1), sy + (i % 3 == 0 ? 2 : 1), dotCol);
        }

        if (style == 1) {
            ctx.fill(0, 0, width, height, dark ? 0x160B1220 : 0x14FFFFFF);
        }
    }

    private int cardBg(boolean dark, int style, boolean elevated) {
        if (style == 1) { // Glass
            return dark ? (elevated ? 0x8A101624 : 0x720E1420) : (elevated ? 0xA8F1F6FE : 0x90EBF2FC);
        }
        if (style == 2) { // Minimal
            return dark ? (elevated ? 0xE60B0F17 : 0xD80A0D14) : (elevated ? 0xF0FFFFFF : 0xE4F8FAFC);
        }
        // Frosted (default)
        return dark ? (elevated ? 0xC8111726 : 0xB80F1422) : (elevated ? 0xE2F8FBFF : 0xD2F1F6FE);
    }

    private int cardRim(boolean dark, int style, int accent, boolean active) {
        if (active) return GuiUtil.alpha(accent, 230);
        if (style == 2) return dark ? 0x26FFFFFF : 0x220F172A;
        return dark ? 0x3CFFFFFF : 0x380F172A;
    }

    private int radius(int style, int normal) {
        return style == 2 ? Math.min(6, normal) : normal;
    }

    private int textPrimary(boolean dark) {
        return dark ? 0xFFF4F7FC : 0xFF0F172A;
    }

    private int textMuted(boolean dark) {
        return dark ? 0xFF9AA8C2 : 0xFF475569;
    }

    private void drawPanel(DrawContext ctx, int x, int y, int w, int h, int rad, boolean dark, int style, int accent, boolean active) {
        GuiUtil.fillRounded(ctx, x, y, w, h, rad, cardBg(dark, style, active));
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, rad, cardRim(dark, style, accent, active));
    }

    private void renderTopNav(DrawContext ctx, int mx, int my, boolean dark, int style, int accent, Theme t) {
        int barH = 34;
        int rad = 0;
        ctx.fill(0, 0, width, barH, dark ? (style == 1 ? 0x7E0B101B : 0xB80B101C) : (style == 1 ? 0x90FFFFFF : 0xDDF4F8FF));
        ctx.fill(0, barH, width, barH + 1, dark ? 0x26FFFFFF : 0x220F172A);

        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        int lx = 14;
        if (isPro) {
            GuiUtil.drawProLogo(ctx, lx, 7, 20);
        } else {
            GuiUtil.drawLogo(ctx, lx, 7, 20, 1.0f, accent);
        }
        GuiUtil.heading(ctx, "LOWCORE", lx + 25, 13, textPrimary(dark));

        String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
        int totalNavW = 0;
        int[] navW = new int[navLabels.length];
        for (int i = 0; i < navLabels.length; i++) {
            navW[i] = GuiUtil.smallWidth(navLabels[i]) + 16;
            totalNavW += navW[i] + 4;
        }
        int brandRight = lx + 25 + GuiUtil.headingWidth("LOWCORE") + 16;
        int rightClusterW = 148;
        int nx = Math.max(brandRight, (width - totalNavW) / 2);
        if (nx + totalNavW > width - rightClusterW) {
            nx = brandRight;
        }

        for (int i = 0; i < navLabels.length; i++) {
            int nw = navW[i];
            if (nx + nw > width - rightClusterW) break;
            boolean active = (i == 0);
            boolean hov = GuiUtil.hover(mx, my, nx, 7, nw, 20);
            if (active || hov) {
                GuiUtil.fillRounded(ctx, nx, 7, nw, 20, radius(style, 8),
                        active ? GuiUtil.alpha(accent, dark ? 52 : 34) : (dark ? 0x1EFFFFFF : 0x14000000));
                if (active) {
                    ctx.fill(nx + 6, barH - 2, nx + nw - 6, barH, accent);
                }
            }
            int col = active ? textPrimary(dark) : (hov ? textPrimary(dark) : textMuted(dark));
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 13, col);
            nx += nw + 4;
        }

        // Right cluster: Look & Feel button, Settings gear icon button, Player chip
        int gearX = width - 16 - 24;
        int brushW = 78;
        int brushX = gearX - brushW - 6;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 6, brushW, 22);
        GuiUtil.fillRounded(ctx, brushX, 6, brushW, 22, radius(style, 9),
                customizerOpen ? GuiUtil.alpha(accent, 220) : (bHov ? (dark ? 0x2CFFFFFF : 0x1F000000) : (dark ? 0x18FFFFFF : 0x12000000)));
        GuiUtil.drawRoundedBorder(ctx, brushX, 6, brushW, 22, radius(style, 9),
                customizerOpen ? accent : (dark ? 0x36FFFFFF : 0x240F172A));
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 13,
                customizerOpen ? t.accentText : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 6, 22, 22);
        GuiUtil.fillRounded(ctx, gearX, 6, 22, 22, 11,
                gHov ? GuiUtil.alpha(accent, 52) : (dark ? 0x1AFFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, gearX, 6, 22, 22, 11,
                gHov ? accent : (dark ? 0x36FFFFFF : 0x240F172A));
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 4, 10, 14, gHov ? accent : textPrimary(dark));

        // Optional compact player name pill if wide enough
        int nameW = GuiUtil.smallWidth(pName) + 18;
        int pillX = brushX - nameW - 6;
        if (pillX > nx + 6) {
            GuiUtil.fillRounded(ctx, pillX, 6, nameW, 22, 11, dark ? 0x18FFFFFF : 0x14000000);
            GuiUtil.centeredSmall(ctx, pName, pillX + nameW / 2, 13, isPro ? 0xFFFFD447 : textPrimary(dark));
        }
    }

    private void renderVanillaPrompt(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int px = 14;
        int py = 46;
        int pw = Math.min(208, Math.max(176, width / 4));
        int ph = 86;
        int rad = radius(style, 10);
        drawPanel(ctx, px, py, pw, ph, rad, dark, style, accent, false);

        GuiUtil.heading(ctx, "Prefer vanilla Minecraft?", px + 11, py + 11, textPrimary(dark));
        boolean xHov = GuiUtil.hover(mx, my, px + pw - 22, py + 7, 16, 16);
        GuiUtil.centeredSmall(ctx, "x", px + pw - 14, py + 11, xHov ? textPrimary(dark) : textMuted(dark));

        GuiUtil.small(ctx, "Switch to Minecraft's standard", px + 11, py + 27, textMuted(dark));
        GuiUtil.small(ctx, "menu anytime. Return from top-right.", px + 11, py + 37, textMuted(dark));

        int bw = (pw - 28) / 2;
        int by = py + ph - 28;
        boolean kHov = GuiUtil.hover(mx, my, px + 10, by, bw, 20);
        GuiUtil.fillRounded(ctx, px + 10, by, bw, 20, radius(style, 7),
                kHov ? (dark ? 0x36FFFFFF : 0x24000000) : (dark ? 0x20FFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, px + 10, by, bw, 20, radius(style, 7), dark ? 0x3AFFFFFF : 0x260F172A);
        GuiUtil.centeredSmall(ctx, "Keep LowCore", px + 10 + bw / 2, by + 6, textPrimary(dark));

        int vx = px + 18 + bw;
        boolean vHov = GuiUtil.hover(mx, my, vx, by, bw, 20);
        GuiUtil.fillRounded(ctx, vx, by, bw, 20, radius(style, 7),
                vHov ? GuiUtil.alpha(accent, 52) : (dark ? 0x20FFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, vx, by, bw, 20, radius(style, 7),
                vHov ? accent : (dark ? 0x3AFFFFFF : 0x260F172A));
        GuiUtil.centeredSmall(ctx, "Use vanilla...", vx + bw / 2, by + 6, vHov ? textPrimary(dark) : textMuted(dark));
    }

    private void renderCharacterShowcase(DrawContext ctx, int mx, int my, boolean dark, int style, int accent, float anim) {
        int cardW = 148;
        int cardH = Math.min(206, Math.max(152, height - 190));
        int cx = Math.max(width / 2 - 40, width - cardW - 22);
        if (width >= 580) {
            cx = (width * 60) / 100 - cardW / 2;
        }
        int cy = Math.max(46, Math.min(height - 178 - cardH, (height - cardH) / 2 - 10));
        if (cy < 44) cy = 44;

        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        // Nameplate floating badge (OneClient style)
        String tag = pName + (isPro ? "  PRO" : "");
        int tagW = GuiUtil.smallWidth(tag) + 18;
        int tagX = cx + (cardW - tagW) / 2;
        int tagY = cy;
        GuiUtil.fillRounded(ctx, tagX, tagY, tagW, 18, 9, dark ? 0xC8101626 : 0xE6FFFFFF);
        GuiUtil.drawRoundedBorder(ctx, tagX, tagY, tagW, 18, 9, isPro ? 0xAAFFD447 : (dark ? 0x3CFFFFFF : 0x300F172A));
        GuiUtil.centeredSmall(ctx, tag, tagX + tagW / 2, tagY + 5, isPro ? 0xFFFFE066 : textPrimary(dark));

        // Character & pedestal area
        int figCx = cx + cardW / 2;
        int figTop = cy + 28;
        float bob = (float) Math.sin(anim * 2.1f) * 2.0f;
        int fy = Math.round(figTop + bob);

        // Soft pedestal shadow
        GuiUtil.fillRounded(ctx, figCx - 34, figTop + 114, 68, 11, 5, dark ? 0x55000000 : 0x35000000);
        GuiUtil.fillRounded(ctx, figCx - 26, figTop + 116, 52, 6, 3, GuiUtil.alpha(accent, 75));

        ensureSkinPixels();
        int cos3d = LauncherGuard.isPremium() ? ConfigManager.proCosmetic3d() : 0;
        int cosCol = ConfigManager.proCosmeticColor() | 0xFF000000;

        // Cape behind character when equipped
        if (CapeManager.enabled()) {
            drawMiniCapeBehind(ctx, figCx, fy + 26, characterYaw, accent);
        }

        // 3D Wings behind torso
        if (cos3d == 3 || cos3d == 4) {
            int wingCol = cosCol;
            int wingHi = GuiUtil.lerpColor(wingCol, 0xFFFFFFFF, 0.3f);
            float flap = (float) Math.sin(anim * 4.0f) * 3.0f;
            for (int side = -1; side <= 1; side += 2) {
                int wx = figCx + (side < 0 ? -40 : 12);
                int wy = fy + 26 + Math.round(flap);
                GuiUtil.fillRounded(ctx, wx, wy, 28, 12, 4, wingCol);
                GuiUtil.fillRounded(ctx, wx + (side < 0 ? 4 : 0), wy + 12, 24, 11, 4, wingHi);
                if (cos3d == 4) {
                    GuiUtil.fillRounded(ctx, wx + (side < 0 ? 10 : 0), wy + 23, 18, 9, 4, GuiUtil.alpha(wingCol, 200));
                }
            }
        }

        // Draw crisp pixel Minecraft player body
        drawPixelSkinCharacter(ctx, figCx, fy);

        // 3D Halo / Crown / Shoulder companion
        if (cos3d == 1) {
            GuiUtil.drawRoundedBorder(ctx, figCx - 16, fy - 11, 32, 8, 4, cosCol);
            GuiUtil.fillRounded(ctx, figCx - 14, fy - 9, 28, 4, 2, GuiUtil.alpha(cosCol, 75));
        } else if (cos3d == 2) {
            GuiUtil.fillRounded(ctx, figCx - 13, fy - 8, 26, 7, 1, cosCol);
            GuiUtil.fillRounded(ctx, figCx - 13, fy - 14, 6, 7, 1, cosCol);
            GuiUtil.fillRounded(ctx, figCx - 3, fy - 16, 6, 9, 1, GuiUtil.lerpColor(cosCol, 0xFFFFFFFF, 0.25f));
            GuiUtil.fillRounded(ctx, figCx + 7, fy - 14, 6, 7, 1, cosCol);
            ctx.fill(figCx - 1, fy - 6, figCx + 2, fy - 3, 0xFF38BDF8);
        } else if (cos3d == 5) {
            int cxComp = figCx + 26;
            int cyComp = fy + 16 + Math.round((float) Math.sin(anim * 3.2f) * 2.5f);
            GuiUtil.fillRounded(ctx, cxComp, cyComp, 14, 14, 3, cosCol);
            GuiUtil.drawRoundedBorder(ctx, cxComp, cyComp, 14, 14, 3, 0xCCFFFFFF);
            ctx.fill(cxComp + 3, cyComp + 4, cxComp + 5, cyComp + 7, 0xFFFFFFFF);
            ctx.fill(cxComp + 9, cyComp + 4, cxComp + 11, cyComp + 7, 0xFFFFFFFF);
        }

        // Customize / Wardrobe action pill below pedestal
        int btnW = 104;
        int bx = cx + (cardW - btnW) / 2;
        int by = figTop + 132;
        boolean hov = GuiUtil.hover(mx, my, bx, by, btnW, 20);
        GuiUtil.fillRounded(ctx, bx, by, btnW, 20, 10, hov ? GuiUtil.alpha(accent, 225) : cardBg(dark, style, true));
        GuiUtil.drawRoundedBorder(ctx, bx, by, btnW, 20, 10, cardRim(dark, style, accent, hov));
        GuiUtil.centeredSmall(ctx, "Customize Look", bx + btnW / 2, by + 6, hov ? 0xFFFFFFFF : textPrimary(dark));
    }

    private void ensureSkinPixels() {
        BufferedImage src = SkinManager.previewFrame();
        if (hasParsedSkin && src == cachedSkinRef) return;
        cachedSkinRef = src;
        if (src != null && src.getWidth() >= 64 && src.getHeight() >= 32) {
            int sw = src.getWidth();
            int sc = Math.max(1, sw / 64);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int base = src.getRGB((8 + x) * sc, (8 + y) * sc);
                    int hat = src.getRGB((40 + x) * sc, (8 + y) * sc);
                    headPixels[x][y] = ((hat >>> 24) > 128) ? (hat | 0xFF000000) : (base | 0xFF000000);
                }
            }
            for (int y = 0; y < 12; y++) {
                for (int x = 0; x < 8; x++) {
                    torsoPixels[x][y] = src.getRGB((20 + x) * sc, (20 + y) * sc) | 0xFF000000;
                }
                for (int x = 0; x < 4; x++) {
                    armPixels[x][y] = src.getRGB((44 + x) * sc, (20 + y) * sc) | 0xFF000000;
                    legPixels[x][y] = src.getRGB((4 + x) * sc, (20 + y) * sc) | 0xFF000000;
                }
            }
            hasParsedSkin = true;
            return;
        }
        // Clean stylized LowCore agent default avatar
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int c = 0xFFE5B89B;
                if (y < 2 || (y == 2 && (x == 0 || x == 7))) c = 0xFF23293A;
                else if (y == 4 && (x == 1 || x == 6)) c = 0xFF1E293B;
                else if (y == 4 && (x == 2 || x == 5)) c = 0xFF38BDF8;
                else if (y == 6 && x >= 3 && x <= 4) c = 0xFFC08A70;
                headPixels[x][y] = c;
            }
        }
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 8; x++) {
                torsoPixels[x][y] = (x >= 2 && x <= 5 && y >= 2 && y <= 5) ? 0xFF2563EB : 0xFF1E2638;
            }
            for (int x = 0; x < 4; x++) {
                armPixels[x][y] = y >= 9 ? 0xFFE5B89B : 0xFF283248;
                legPixels[x][y] = y >= 10 ? 0xFF111827 : 0xFF172033;
            }
        }
        hasParsedSkin = true;
    }

    private void drawMiniCapeBehind(DrawContext ctx, int cx, int torsoY, float yaw, int accent) {
        BufferedImage cp = CapeManager.previewFrame();
        int shift = Math.round((yaw / 45.0f) * 6.0f);
        int cw = 26;
        int ch = 46;
        int x = cx - cw / 2 - shift;
        GuiUtil.fillRounded(ctx, x - 1, torsoY - 1, cw + 2, ch + 2, 2, 0x88000000);
        if (cp != null) {
            int cols = 6, rows = 10;
            int stepW = Math.max(1, cw / cols);
            int stepH = Math.max(1, ch / rows);
            for (int r = 0; r < rows; r++) {
                int sy = Math.min(cp.getHeight() - 1, (r * cp.getHeight()) / rows);
                for (int c = 0; c < cols; c++) {
                    int sx = Math.min(cp.getWidth() - 1, (c * cp.getWidth()) / cols);
                    int col = cp.getRGB(sx, sy);
                    if ((col >>> 24) > 20) {
                        ctx.fill(x + c * stepW, torsoY + r * stepH, x + (c + 1) * stepW, torsoY + (r + 1) * stepH, col | 0xFF000000);
                    }
                }
            }
        } else {
            ctx.fill(x, torsoY, x + cw, torsoY + ch, GuiUtil.lerpColor(0xFF161E31, accent, 0.35f));
        }
    }

    private void drawPixelSkinCharacter(DrawContext ctx, int cx, int topY) {
        int px = 3;
        int headX = cx - 4 * px;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                ctx.fill(headX + x * px, topY + y * px, headX + (x + 1) * px, topY + (y + 1) * px, headPixels[x][y]);
            }
        }
        // Side depth strip on head based on drag rotation
        int sideCol = GuiUtil.lerpColor(headPixels[0][4], 0xFF000000, 0.25f);
        if (characterYaw >= 0) {
            ctx.fill(headX - 3, topY + 2, headX, topY + 8 * px, sideCol);
        } else {
            ctx.fill(headX + 8 * px, topY + 2, headX + 8 * px + 3, topY + 8 * px, sideCol);
        }

        int torsoY = topY + 8 * px + 2;
        int torsoX = cx - 4 * px;
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 8; x++) {
                ctx.fill(torsoX + x * px, torsoY + y * px, torsoX + (x + 1) * px, torsoY + (y + 1) * px, torsoPixels[x][y]);
            }
        }
        int leftArmX = torsoX - 4 * px - 1;
        int rightArmX = torsoX + 8 * px + 1;
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 4; x++) {
                int c = armPixels[x][y];
                ctx.fill(leftArmX + x * px, torsoY + y * px, leftArmX + (x + 1) * px, torsoY + (y + 1) * px, c);
                ctx.fill(rightArmX + x * px, torsoY + y * px, rightArmX + (x + 1) * px, torsoY + (y + 1) * px, c);
            }
        }

        int legY = torsoY + 12 * px + 1;
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 4; x++) {
                int c = legPixels[x][y];
                ctx.fill(torsoX + x * px, legY + y * px, torsoX + (x + 1) * px, legY + (y + 1) * px, c);
                ctx.fill(torsoX + (4 + x) * px + 1, legY + y * px, torsoX + (5 + x) * px + 1, legY + (y + 1) * px, c);
            }
        }
    }

    private void renderBottomLeftWidget(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int wx = 14;
        int ww = Math.min(206, Math.max(176, width / 4));
        int wy = height - 134;
        int rad = radius(style, 10);

        // Card 1: Profile + Version + Theme quick flip
        drawPanel(ctx, wx, wy, ww, 44, rad, dark, style, accent, false);
        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);
        if (isPro) GuiUtil.drawProLogo(ctx, wx + 10, wy + 11, 22);
        else GuiUtil.drawLogo(ctx, wx + 10, wy + 11, 22, 1.0f, accent);
        GuiUtil.heading(ctx, GuiUtil.trimHeading(pName, ww - 76), wx + 38, wy + 11, textPrimary(dark));
        GuiUtil.small(ctx, "LowCore " + VersionMenuBridge.modVersion() + " · MC " + VersionMenuBridge.mcVersion(),
                wx + 38, wy + 25, textMuted(dark));

        boolean modeHov = GuiUtil.hover(mx, my, wx + ww - 28, wy + 12, 20, 20);
        GuiUtil.fillRounded(ctx, wx + ww - 28, wy + 12, 20, 20, 10, modeHov ? GuiUtil.alpha(accent, 55) : (dark ? 0x1EFFFFFF : 0x14000000));
        GuiUtil.centeredSmall(ctx, dark ? "D" : "L", wx + ww - 18, wy + 18, dark ? 0xFFE2E8F0 : 0xFF0F172A);

        // Card 2: Live FPS + Modules active bar
        int y2 = wy + 50;
        drawPanel(ctx, wx, y2, ww, 26, rad, dark, style, accent, false);
        int fps = VersionMenuBridge.fps();
        int activeMods = 0;
        for (Module m : ModuleManager.modules()) {
            if (m.enabled) activeMods++;
        }
        GuiUtil.fillCircle(ctx, wx + 14, y2 + 13, 3, accent);
        GuiUtil.small(ctx, fps + " FPS", wx + 22, y2 + 9, textPrimary(dark));
        String modCount = activeMods + " Mods ON";
        GuiUtil.small(ctx, modCount, wx + ww - 10 - GuiUtil.smallWidth(modCount), y2 + 9, textMuted(dark));

        // Card 3: Options / R-Shift Mods / Vanilla switch quick strip
        int y3 = y2 + 32;
        drawPanel(ctx, wx, y3, ww, 30, rad, dark, style, accent, false);
        int half = (ww - 18) / 2;
        boolean oHov = GuiUtil.hover(mx, my, wx + 6, y3 + 5, half, 20);
        boolean mHov = GuiUtil.hover(mx, my, wx + 12 + half, y3 + 5, half, 20);
        GuiUtil.fillRounded(ctx, wx + 6, y3 + 5, half, 20, radius(style, 6),
                oHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Options...", wx + 6 + half / 2, y3 + 11, textPrimary(dark));

        GuiUtil.fillRounded(ctx, wx + 12 + half, y3 + 5, half, 20, radius(style, 6),
                mHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Client Menu", wx + 12 + half + half / 2, y3 + 11, accent);
    }

    private void renderLaunchPanel(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int lw = Math.min(224, Math.max(188, width / 4 + 14));
        int lh = 148;
        int lx = width - lw - 14;
        int ly = height - lh - 22;
        int rad = radius(style, 12);

        drawPanel(ctx, lx, ly, lw, lh, rad, dark, style, accent, false);

        // Top Segmented Switch: Singleplayer | Multiplayer
        int segY = ly + 10;
        int segW = (lw - 24) / 2;
        for (int i = 0; i < 2; i++) {
            int sx = lx + 10 + i * (segW + 4);
            boolean active = launchTab == i;
            boolean hov = GuiUtil.hover(mx, my, sx, segY, segW, 22);
            GuiUtil.fillRounded(ctx, sx, segY, segW, 22, radius(style, 7),
                    active ? (dark ? 0xFF1F2A44 : 0xFFFFFFFF) : (hov ? (dark ? 0x18FFFFFF : 0x12000000) : 0x00000000));
            if (active) {
                GuiUtil.drawRoundedBorder(ctx, sx, segY, segW, 22, radius(style, 7), GuiUtil.alpha(accent, 190));
            }
            GuiUtil.centeredSmall(ctx, i == 0 ? "Singleplayer" : "Multiplayer", sx + segW / 2, segY + 7,
                    active ? textPrimary(dark) : textMuted(dark));
        }

        // Info preview box inside launch card
        int boxY = ly + 39;
        GuiUtil.fillRounded(ctx, lx + 10, boxY, lw - 20, 42, radius(style, 8), dark ? 0x3C080C15 : 0x44FFFFFF);
        GuiUtil.drawRoundedBorder(ctx, lx + 10, boxY, lw - 20, 42, radius(style, 8), dark ? 0x22FFFFFF : 0x1E0F172A);
        String headline = launchTab == 0 ? "Play Survival & Worlds" : "Connect to Servers";
        String sub = launchTab == 0 ? "Local worlds, saves & datapacks" : "Multiplayer servers & LowCore arenas";
        GuiUtil.heading(ctx, GuiUtil.trimHeading(headline, lw - 36), lx + 18, boxY + 9, textPrimary(dark));
        GuiUtil.small(ctx, GuiUtil.trim(sub, lw - 36), lx + 18, boxY + 24, textMuted(dark));

        // Big Electric Accent CTA Button (OneClient signature look)
        int ctaY = ly + 88;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 10, ctaY, lw - 20, 26);
        int ctaTop = ctaHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.16f) : accent;
        int ctaBot = GuiUtil.lerpColor(accent, 0xFF000000, 0.22f);
        GuiUtil.fillRoundedGradient(ctx, lx + 10, ctaY, lw - 20, 26, radius(style, 8), ctaTop, ctaBot);
        GuiUtil.centered(ctx, launchTab == 0 ? "Play Singleplayer" : "Choose a server", lx + lw / 2, ctaY + 9, 0xFFFFFFFF);

        // Bottom row: Realms + Quit Game
        int botY = ly + 120;
        int halfW = (lw - 26) / 2;
        boolean rHov = GuiUtil.hover(mx, my, lx + 10, botY, halfW, 19);
        boolean qHov = GuiUtil.hover(mx, my, lx + 16 + halfW, botY, halfW, 19);
        GuiUtil.fillRounded(ctx, lx + 10, botY, halfW, 19, radius(style, 6),
                rHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Realms", lx + 10 + halfW / 2, botY + 6, textPrimary(dark));

        GuiUtil.fillRounded(ctx, lx + 16 + halfW, botY, halfW, 19, radius(style, 6),
                qHov ? 0x66EF4444 : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Quit Game", lx + 16 + halfW + halfW / 2, botY + 6, qHov ? 0xFFFCA5A5 : textMuted(dark));
    }

    private void renderLookAndFeelDrawer(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int dw = Math.min(316, Math.max(248, width - 32));
        int dh = Math.min(242, height - 64);
        int dx = (width - dw) / 2;
        int dy = Math.max(42, (height - dh) / 2 - 8);
        int rad = radius(style, 12);

        GuiUtil.fillRounded(ctx, dx, dy, dw, dh, rad, dark ? 0xEC0D1320 : 0xF5F8FBFF);
        GuiUtil.drawRoundedBorder(ctx, dx, dy, dw, dh, rad, GuiUtil.alpha(accent, 190));

        GuiUtil.centeredSmall(ctx, "Let's configure your main menu", dx + dw / 2, dy + 11, textMuted(dark));
        GuiUtil.heading(ctx, "Look & Feel", dx + (dw - GuiUtil.headingWidth("Look & Feel")) / 2, dy + 22, textPrimary(dark));
        boolean xHov = GuiUtil.hover(mx, my, dx + dw - 26, dy + 10, 18, 18);
        GuiUtil.centeredSmall(ctx, "x", dx + dw - 17, dy + 15, xHov ? textPrimary(dark) : textMuted(dark));

        int pad = 14;
        int cw = dw - pad * 2;
        int curY = dy + 42;

        // UI Colors row: Dark | Light
        GuiUtil.small(ctx, "UI Colors", dx + pad, curY, textMuted(dark));
        curY += 11;
        int half = (cw - 8) / 2;
        for (int i = 0; i < 2; i++) {
            boolean active = (i == 0) == dark;
            int bx = dx + pad + i * (half + 8);
            boolean hov = GuiUtil.hover(mx, my, bx, curY, half, 20);
            GuiUtil.fillRounded(ctx, bx, curY, half, 20, radius(style, 7),
                    active ? accent : (hov ? (dark ? 0x2AFFFFFF : 0x1E000000) : (dark ? 0x18FFFFFF : 0x12000000)));
            GuiUtil.centeredSmall(ctx, i == 0 ? "Dark" : "Light", bx + half / 2, curY + 6,
                    active ? 0xFFFFFFFF : textPrimary(dark));
        }
        curY += 28;

        // UI Style 3 visual preview cards (Frosted, Glass, Minimal)
        GuiUtil.small(ctx, "UI Style", dx + pad, curY, textMuted(dark));
        curY += 11;
        int sCardW = (cw - 12) / 3;
        int sCardH = 68;
        String[] sNames = {"Frosted", "Glass", "Minimal"};
        String[] sSub = {"Frosted panels", "See-through glass", "Clean & sleek"};
        for (int i = 0; i < 3; i++) {
            int sx = dx + pad + i * (sCardW + 6);
            boolean active = style == i;
            boolean hov = GuiUtil.hover(mx, my, sx, curY, sCardW, sCardH);
            GuiUtil.fillRounded(ctx, sx, curY, sCardW, sCardH, radius(i, 8),
                    dark ? (active ? 0xFF172136 : 0x99111827) : (active ? 0xFFFFFFFF : 0xBBEEF4FC));
            GuiUtil.drawRoundedBorder(ctx, sx, curY, sCardW, sCardH, radius(i, 8),
                    active ? accent : (hov ? (dark ? 0x60FFFFFF : 0x400F172A) : (dark ? 0x2CFFFFFF : 0x200F172A)));

            // Mini mockup frame
            GuiUtil.fillRounded(ctx, sx + 7, curY + 7, sCardW - 14, 28, radius(i, 4),
                    i == 1 ? (dark ? 0x550F172A : 0x66FFFFFF) : (dark ? 0xFF0A0F1A : 0xFFDDE7F6));
            GuiUtil.fillRounded(ctx, sx + 10, curY + 11, 14, 18, 2, accent);
            GuiUtil.fillRounded(ctx, sx + 28, curY + 11, sCardW - 40, 6, 2, dark ? 0x44FFFFFF : 0x440F172A);
            GuiUtil.fillRounded(ctx, sx + 28, curY + 20, sCardW - 46, 6, 2, dark ? 0x2AFFFFFF : 0x2A0F172A);

            GuiUtil.small(ctx, sNames[i], sx + 7, curY + 41, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim(sSub[i], sCardW - 14), sx + 7, curY + 53, textMuted(dark));
        }
        curY += sCardH + 10;

        // Toggles strip: Player | Widget
        boolean plOn = ConfigManager.isMainMenuShowPlayer();
        boolean wgOn = ConfigManager.isMainMenuShowWidget();
        GuiUtil.fillRounded(ctx, dx + pad, curY, half, 20, radius(style, 6),
                plOn ? GuiUtil.alpha(accent, 52) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, dx + pad, curY, half, 20, radius(style, 6),
                plOn ? accent : (dark ? 0x2EFFFFFF : 0x220F172A));
        GuiUtil.centeredSmall(ctx, "Player: " + (plOn ? "ON" : "OFF"), dx + pad + half / 2, curY + 6, textPrimary(dark));

        GuiUtil.fillRounded(ctx, dx + pad + half + 8, curY, half, 20, radius(style, 6),
                wgOn ? GuiUtil.alpha(accent, 52) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, dx + pad + half + 8, curY, half, 20, radius(style, 6),
                wgOn ? accent : (dark ? 0x2EFFFFFF : 0x220F172A));
        GuiUtil.centeredSmall(ctx, "Widget: " + (wgOn ? "ON" : "OFF"), dx + pad + half + 8 + half / 2, curY + 6, textPrimary(dark));

        curY += 26;
        boolean vanHov = GuiUtil.hover(mx, my, dx + pad, curY, half, 22);
        boolean allHov = GuiUtil.hover(mx, my, dx + pad + half + 8, curY, half, 22);
        GuiUtil.fillRounded(ctx, dx + pad, curY, half, 22, radius(style, 6),
                vanHov ? 0x44EF4444 : (dark ? 0x20FFFFFF : 0x14000000));
        GuiUtil.centeredSmall(ctx, "Switch to Vanilla", dx + pad + half / 2, curY + 7, textPrimary(dark));

        GuiUtil.fillRounded(ctx, dx + pad + half + 8, curY, half, 22, radius(style, 6),
                allHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.14f) : accent);
        GuiUtil.centeredSmall(ctx, "All Settings...", dx + pad + half + 8 + half / 2, curY + 7, 0xFFFFFFFF);
    }

    private void renderFooterBar(DrawContext ctx, boolean dark, int accent) {
        String left = "LOWCORE  ·  Minecraft " + VersionMenuBridge.mcVersion() + "  ·  v" + VersionMenuBridge.modVersion();
        String right = "Copyright Mojang AB. Not affiliated with Mojang.";
        GuiUtil.small(ctx, left, 14, height - 13, textMuted(dark));
        GuiUtil.small(ctx, right, width - 14 - GuiUtil.smallWidth(right), height - 13, GuiUtil.alpha(textMuted(dark), 175));
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int btn) {
        if (customizerOpen) {
            int dw = Math.min(316, Math.max(248, width - 32));
            int dh = Math.min(242, height - 64);
            int dx = (width - dw) / 2;
            int dy = Math.max(42, (height - dh) / 2 - 8);
            if (!GuiUtil.hover(mx, my, dx, dy, dw, dh) || GuiUtil.hover(mx, my, dx + dw - 26, dy + 10, 18, 18)) {
                customizerOpen = false;
                return true;
            }
            int pad = 14;
            int cw = dw - pad * 2;
            int curY = dy + 53;
            int half = (cw - 8) / 2;
            if (GuiUtil.hover(mx, my, dx + pad, curY, half, 20)) {
                ConfigManager.setMainMenuDark(true);
                return true;
            }
            if (GuiUtil.hover(mx, my, dx + pad + half + 8, curY, half, 20)) {
                ConfigManager.setMainMenuDark(false);
                return true;
            }
            curY += 39;
            int sCardW = (cw - 12) / 3;
            int sCardH = 68;
            for (int i = 0; i < 3; i++) {
                int sx = dx + pad + i * (sCardW + 6);
                if (GuiUtil.hover(mx, my, sx, curY, sCardW, sCardH)) {
                    ConfigManager.setMainMenuStyle(i);
                    return true;
                }
            }
            curY += sCardH + 10;
            if (GuiUtil.hover(mx, my, dx + pad, curY, half, 20)) {
                ConfigManager.setMainMenuShowPlayer(!ConfigManager.isMainMenuShowPlayer());
                return true;
            }
            if (GuiUtil.hover(mx, my, dx + pad + half + 8, curY, half, 20)) {
                ConfigManager.setMainMenuShowWidget(!ConfigManager.isMainMenuShowWidget());
                return true;
            }
            curY += 26;
            if (GuiUtil.hover(mx, my, dx + pad, curY, half, 22)) {
                ConfigManager.setMainMenuVanillaLook(true);
                VersionMenuBridge.openVanillaTitleScreen();
                return true;
            }
            if (GuiUtil.hover(mx, my, dx + pad + half + 8, curY, half, 22)) {
                customizerOpen = false;
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            return true;
        }

        // Top navigation clicks
        if (my <= 35) {
            int gearX = width - 16 - 24;
            int brushW = 78;
            int brushX = gearX - brushW - 6;
            if (GuiUtil.hover(mx, my, gearX, 6, 22, 22)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, brushX, 6, brushW, 22)) {
                customizerOpen = !customizerOpen;
                return true;
            }

            String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
            int totalNavW = 0;
            int[] navW = new int[navLabels.length];
            for (int i = 0; i < navLabels.length; i++) {
                navW[i] = GuiUtil.smallWidth(navLabels[i]) + 16;
                totalNavW += navW[i] + 4;
            }
            int brandRight = 14 + 25 + GuiUtil.headingWidth("LOWCORE") + 16;
            int rightClusterW = 148;
            int nx = Math.max(brandRight, (width - totalNavW) / 2);
            if (nx + totalNavW > width - rightClusterW) nx = brandRight;
            for (int i = 0; i < navLabels.length; i++) {
                int nw = navW[i];
                if (nx + nw > width - rightClusterW) break;
                if (GuiUtil.hover(mx, my, nx, 6, nw, 22)) {
                    switch (i) {
                        case 1 -> VersionMenuBridge.openSingleplayer(this);
                        case 2 -> VersionMenuBridge.openMultiplayer(this);
                        case 3 -> VersionMenuBridge.setScreen(ClickGuiScreen.openCosmetics(this));
                        case 4 -> VersionMenuBridge.setScreen(ClickGuiScreen.openReplays(this));
                        case 5 -> VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
                        default -> { }
                    }
                    return true;
                }
                nx += nw + 4;
            }
            return true;
        }

        // Prefer vanilla prompt clicks
        if (ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession) {
            int px = 14, py = 46;
            int pw = Math.min(208, Math.max(176, width / 4));
            int ph = 86;
            if (GuiUtil.hover(mx, my, px + pw - 22, py + 7, 16, 16)) {
                promptDismissedSession = true;
                return true;
            }
            int bw = (pw - 28) / 2;
            int by = py + ph - 28;
            if (GuiUtil.hover(mx, my, px + 10, by, bw, 20)) {
                promptDismissedSession = true;
                ConfigManager.setMainMenuShowPrompt(false);
                return true;
            }
            if (GuiUtil.hover(mx, my, px + 18 + bw, by, bw, 20)) {
                ConfigManager.setMainMenuVanillaLook(true);
                VersionMenuBridge.openVanillaTitleScreen();
                return true;
            }
        }

        // Launch panel clicks (bottom-right)
        int lw = Math.min(224, Math.max(188, width / 4 + 14));
        int lh = 148;
        int lx = width - lw - 14;
        int ly = height - lh - 22;
        if (GuiUtil.hover(mx, my, lx, ly, lw, lh)) {
            int segY = ly + 10;
            int segW = (lw - 24) / 2;
            for (int i = 0; i < 2; i++) {
                if (GuiUtil.hover(mx, my, lx + 10 + i * (segW + 4), segY, segW, 22)) {
                    launchTab = i;
                    return true;
                }
            }
            if (GuiUtil.hover(mx, my, lx + 10, ly + 88, lw - 20, 26)) {
                if (launchTab == 0) VersionMenuBridge.openSingleplayer(this);
                else VersionMenuBridge.openMultiplayer(this);
                return true;
            }
            int botY = ly + 120;
            int halfW = (lw - 26) / 2;
            if (GuiUtil.hover(mx, my, lx + 10, botY, halfW, 19)) {
                VersionMenuBridge.openRealms(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, lx + 16 + halfW, botY, halfW, 19)) {
                VersionMenuBridge.quitGame();
                return true;
            }
            return true;
        }

        // Bottom-left widget clicks
        if (ConfigManager.isMainMenuShowWidget()) {
            int wx = 14;
            int ww = Math.min(206, Math.max(176, width / 4));
            int wy = height - 134;
            if (GuiUtil.hover(mx, my, wx + ww - 28, wy + 12, 20, 20)) {
                ConfigManager.setMainMenuDark(!ConfigManager.isMainMenuDark());
                return true;
            }
            int y3 = wy + 82;
            int half = (ww - 18) / 2;
            if (GuiUtil.hover(mx, my, wx + 6, y3 + 5, half, 20)) {
                VersionMenuBridge.openOptions(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, wx + 12 + half, y3 + 5, half, 20)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
                return true;
            }
        }

        // Character showcase clicks & rotation drag
        if (ConfigManager.isMainMenuShowPlayer()) {
            int cardW = 148;
            int cardH = Math.min(206, Math.max(152, height - 190));
            int cx = Math.max(width / 2 - 40, width - cardW - 22);
            if (width >= 580) cx = (width * 60) / 100 - cardW / 2;
            int cy = Math.max(46, Math.min(height - 178 - cardH, (height - cardH) / 2 - 10));
            if (cy < 44) cy = 44;
            int figTop = cy + 28;
            int btnW = 104;
            int bx = cx + (cardW - btnW) / 2;
            int by = figTop + 132;
            if (GuiUtil.hover(mx, my, bx, by, btnW, 20)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openCosmetics(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, cx, cy, cardW, cardH)) {
                draggingChar = true;
                lastDragX = mx;
                return true;
            }
        }

        return super.onMouseClicked(mx, my, btn);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int btn, double dx, double dy) {
        if (draggingChar) {
            characterYaw = MathHelper.clamp(characterYaw + (float) (mx - lastDragX) * 0.9f, -45.0f, 45.0f);
            lastDragX = mx;
            return true;
        }
        return super.onMouseDragged(mx, my, btn, dx, dy);
    }

    @Override
    protected boolean onMouseReleased(double mx, double my, int btn) {
        draggingChar = false;
        return super.onMouseReleased(mx, my, btn);
    }

    @Override
    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && customizerOpen) {
            customizerOpen = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
            return true;
        }
        return super.onKeyPressed(keyCode, scanCode, modifiers);
    }
}
