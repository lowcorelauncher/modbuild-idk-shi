package dev.lowcore.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Theme;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.Player3DRenderer;
import dev.lowcore.cosmetic.SkinManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.awt.image.BufferedImage;

/**
 * Compact, sleek LowCore main menu for MC 26.x over Minecraft's live 3D panorama with panorama-blended
 * 3D character showcase, real FPS/mod telemetry, recent server insta-join, and responsive Light/Dark themes.
 */
public class LowCoreTitleScreen extends LowCoreScreen {
    private static boolean promptDismissedSession = false;

    private final long openedAtMs = System.currentTimeMillis();
    private final Player3DRenderer player3d = new Player3DRenderer();

    private boolean customizerOpen = false;
    private float characterYaw = 18.0f;
    private boolean draggingChar = false;
    private double lastDragX;
    private boolean dirty3d = true;
    private long lastFrameNs = 0L;
    private float drawerAnim = 0.0f;

    private long last3dRenderMs = 0L;
    private BufferedImage cached3dFrame;
    private Identifier player3dTexId;

    private BufferedImage lastHeadSkinRef;
    private Identifier headAvatarTexId;

    // Live menu frame rate measurement
    private long fpsWindowStartNs = 0L;
    private int fpsFrames = 0;
    private int measuredFps = 0;

    public LowCoreTitleScreen() {
        super(Component.literal("LowCore"));
        ConfigManager.syncLauncherCosmeticsIfUpdated();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void renderScreen(GuiGraphicsExtractor ctx, int mx, int my, float delta) {
        GuiUtil.beginGuiFrame();
        tickMenuFps();
        long ns = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016f : Math.min(0.1f, Math.max(0.001f, (ns - lastFrameNs) / 1_000_000_000.0f));
        lastFrameNs = ns;
        float targetDrawer = customizerOpen ? 1.0f : 0.0f;
        drawerAnim += (targetDrawer - drawerAnim) * Math.min(1.0f, dt * 15.0f);
        if (Math.abs(targetDrawer - drawerAnim) < 0.005f) drawerAnim = targetDrawer;

        long now = System.currentTimeMillis();
        float anim = (now - openedAtMs) / 1000.0f;
        Theme t = ModuleManager.theme();
        boolean dark = ConfigManager.isMainMenuDark();
        int style = ConfigManager.mainMenuStyle();
        int accent = Theme.effectiveAccent(t, 0L);

        renderBackdrop(ctx, delta, dark, style, accent);

        MenuLayout l = computeLayout();

        renderTopNav(ctx, mx, my, dark, style, accent);

        if (l.showPrompt) {
            renderVanillaPrompt(ctx, l, mx, my, dark, style, accent);
        }

        if (l.showWidget) {
            renderLeftWidgetStack(ctx, l, mx, my, dark, style, accent);
        }

        if (l.showPlayer) {
            renderCharacterShowcase(ctx, l, mx, my, dark, style, accent, anim, now);
        }

        renderLaunchPanel(ctx, l, mx, my, dark, style, accent);

        if (customizerOpen || drawerAnim > 0.02f) {
            renderLookAndFeelDrawer(ctx, mx, my, dark, style, accent, drawerAnim);
        }

        renderFooterBar(ctx, dark);
    }

    private void tickMenuFps() {
        long ns = System.nanoTime();
        if (fpsWindowStartNs == 0L) {
            fpsWindowStartNs = ns;
            measuredFps = Math.max(0, VersionMenuBridge.fps());
            return;
        }
        fpsFrames++;
        long elapsed = ns - fpsWindowStartNs;
        if (elapsed >= 450_000_000L) {
            measuredFps = Math.max(1, (int) Math.round((fpsFrames * 1_000_000_000.0) / elapsed));
            fpsFrames = 0;
            fpsWindowStartNs = ns;
        }
    }

    private MenuLayout computeLayout() {
        int topBarH = 22;
        int footerH = 14;
        int marginX = width >= 500 ? 10 : 7;

        int leftW = Math.min(156, Math.max(122, (width * 18) / 100));
        int rightW = Math.min(176, Math.max(134, (width * 20) / 100));
        if (leftW + rightW + marginX * 2 + 12 > width) {
            int maxPair = Math.max(204, width - marginX * 2 - 12);
            leftW = (maxPair * 46) / 100;
            rightW = maxPair - leftW;
        }

        boolean showPrompt = ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession;
        boolean showWidget = ConfigManager.isMainMenuShowWidget();

        int usableH = Math.max(106, height - topBarH - footerH - 10);
        boolean compactLeft = showPrompt && showWidget && usableH < 170;

        int promptH = compactLeft ? 54 : 62;
        int profileH = compactLeft ? 30 : 34;
        int perfH = compactLeft ? 17 : 19;
        int actionsH = compactLeft ? 19 : 21;
        int cardGap = 4;
        int totalWidgetH = profileH + perfH + actionsH + cardGap * 2;

        int bottomSafe = height - footerH - 6;
        int promptX = marginX;
        int promptY = topBarH + 7;

        int widgetY;
        if (showPrompt && showWidget) {
            int minWidgetY = promptY + promptH + 5;
            int naturalWidgetY = bottomSafe - totalWidgetH;
            if (naturalWidgetY < minWidgetY) {
                promptH = Math.max(50, promptH - (minWidgetY - naturalWidgetY));
                minWidgetY = promptY + promptH + 5;
            }
            widgetY = Math.max(minWidgetY, naturalWidgetY);
        } else {
            widgetY = Math.max(topBarH + 7, bottomSafe - totalWidgetH);
        }

        int launchH = height < 235 ? 88 : 96;
        int launchX = width - rightW - marginX;
        int launchY = Math.max(topBarH + 7, bottomSafe - launchH);

        int centerLeft = marginX + leftW + 8;
        int centerRight = launchX - 8;
        int availCenterW = centerRight - centerLeft;
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer() && availCenterW >= 90;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 7;
            int availCenterH = Math.max(88, bottomSafe - topSafe);
            int overhead = 38;
            int maxCharH = Math.max(68, availCenterH - overhead);
            charH = Math.min(164, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
            if (charW > Math.min(144, availCenterW)) {
                charW = Math.min(144, availCenterW);
                charH = Math.round(charW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
            }
            int blockH = 18 + charH + 20;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 17;
            custBtnW = Math.min(92, Math.max(74, availCenterW - 10));
            custBtnX = centerMidX - custBtnW / 2;
            custBtnY = charY + charH + 3;
        }

        return new MenuLayout(
                topBarH, footerH, marginX,
                showPrompt, promptX, promptY, leftW, promptH,
                showWidget, marginX, widgetY, leftW, profileH, perfH, actionsH, cardGap, totalWidgetH,
                launchX, launchY, rightW, launchH,
                showPlayer, centerMidX, tagY, charX, charY, charW, charH, custBtnX, custBtnY, custBtnW,
                compactLeft
        );
    }

    private void renderBackdrop(GuiGraphicsExtractor ctx, float delta, boolean dark, int style, int accent) {
        renderWorldPanorama(ctx, delta);

        if (dark) {
            int scrim = style == 1 ? 0x26060A13 : (style == 2 ? 0x52060A12 : 0x3E060A13);
            ctx.fill(0, 0, width, height, scrim);
            fillVerticalGradient(ctx, 0, 0, width, Math.min(68, height / 4), 0x4A050810, 0x00000000);
            fillVerticalGradient(ctx, 0, Math.max(0, height - Math.min(76, height / 3)), width, height, 0x00000000, 0x62050810);
        } else {
            int scrim = style == 1 ? 0x2AFFFFFF : (style == 2 ? 0x7CE9EFF8 : 0x5AEBF2FC);
            ctx.fill(0, 0, width, height, scrim);
            fillVerticalGradient(ctx, 0, 0, width, Math.min(70, height / 4), 0x66FFFFFF, 0x00FFFFFF);
            fillVerticalGradient(ctx, 0, Math.max(0, height - Math.min(76, height / 3)), width, height, 0x00FFFFFF, 0x5CEAF0F8);
        }

        int glow = GuiUtil.alpha(accent, dark ? 14 : 18);
        if (((glow >>> 24) & 0xFF) > 0) {
            fillVerticalGradient(ctx, 0, Math.max(0, height - 56), width, height, 0x00000000, glow);
        }
    }

    private static void fillVerticalGradient(GuiGraphicsExtractor ctx, int x0, int y0, int x1, int y1, int topCol, int botCol) {
        int h = y1 - y0;
        if (h <= 0 || x1 <= x0) return;
        int steps = Math.max(1, Math.min(20, h / 4));
        for (int i = 0; i < steps; i++) {
            int sy0 = y0 + (i * h) / steps;
            int sy1 = y0 + ((i + 1) * h) / steps;
            if (sy1 <= sy0) continue;
            float t = (i + 0.5f) / steps;
            int col = GuiUtil.lerpColor(topCol, botCol, t);
            if (((col >>> 24) & 0xFF) != 0) {
                ctx.fill(x0, sy0, x1, sy1, col);
            }
        }
    }

    private int cardBg(boolean dark, int style, boolean elevated) {
        if (style == 1) {
            return dark ? (elevated ? 0x8A10192A : 0x6C0C1321) : (elevated ? 0xBEFFFFFF : 0x98F8FAFC);
        }
        if (style == 2) {
            return dark ? (elevated ? 0xEA0C101A : 0xD8090D15) : (elevated ? 0xFAFFFFFF : 0xECF4F7FC);
        }
        return dark ? (elevated ? 0xCC121A2B : 0xB80E1422) : (elevated ? 0xEEFFFFFF : 0xDCF5F8FE);
    }

    private int cardRim(boolean dark, int style, int accent, boolean active) {
        if (active) return GuiUtil.alpha(accent, 215);
        if (style == 1) return dark ? 0x54FFFFFF : 0xBAFFFFFF;
        if (style == 2) return dark ? 0x24FFFFFF : 0x220F172A;
        return dark ? 0x36FFFFFF : 0x340F172A;
    }

    private int radius(int style, int normal) {
        return style == 2 ? Math.min(5, normal) : normal;
    }

    private int textPrimary(boolean dark) {
        return dark ? 0xFFF4F7FC : 0xFF0F172A;
    }

    private int textMuted(boolean dark) {
        return dark ? 0xFF9AA8C2 : 0xFF475569;
    }

    private void drawPanel(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int rad, boolean dark, int style, int accent, boolean active) {
        int r = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        if (style == 1) {
            int topCol = dark ? (active ? 0x9C182338 : 0x7A101828) : (active ? 0xCCFFFFFF : 0xA8FFFFFF);
            int botCol = dark ? (active ? 0x7E0D1422 : 0x5E0A101B) : (active ? 0xA8F1F5F9 : 0x82E8EFF8);
            GuiUtil.fillRoundedGradient(ctx, x, y, w, h, r, topCol, botCol);
            int specH = Math.max(0, Math.min(h / 2 - 1, 14));
            if (specH >= 3 && w > 6) {
                GuiUtil.fillRoundedGradient(ctx, x + 1, y + 1, w - 2, specH, Math.max(1, r - 1),
                        dark ? 0x26FFFFFF : 0x72FFFFFF, 0x00FFFFFF);
            }
            if (w > r * 2 + 2) {
                ctx.fill(x + r, y + 1, x + w - r, y + 2, dark ? 0x4CFFFFFF : 0xE6FFFFFF);
            }
        } else if (style == 0) {
            int topCol = dark ? (active ? 0xCE141C2E : 0xBC101624) : (active ? 0xF0FFFFFF : 0xDEF4F8FF);
            int botCol = dark ? (active ? 0xC20D1322 : 0xB00B101C) : (active ? 0xE2F8FAFC : 0xCEECF2FA);
            GuiUtil.fillRoundedGradient(ctx, x, y, w, h, r, topCol, botCol);
            if (w > r * 2 + 2) {
                ctx.fill(x + r, y + 1, x + w - r, y + 2, dark ? 0x28FFFFFF : 0xC8FFFFFF);
            }
        } else {
            GuiUtil.fillRounded(ctx, x, y, w, h, r, cardBg(dark, style, active));
        }
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, cardRim(dark, style, accent, active));
    }

    private void renderTopNav(GuiGraphicsExtractor ctx, int mx, int my, boolean dark, int style, int accent) {
        int barH = 22;
        int barBg = dark
                ? (style == 1 ? 0x74080D17 : (style == 2 ? 0xDC080C15 : 0xB8090E19))
                : (style == 1 ? 0x98FFFFFF : (style == 2 ? 0xF5F8FBFF : 0xDDF4F8FF));
        ctx.fill(0, 0, width, barH, barBg);
        ctx.fill(0, barH, width, barH + 1, dark ? 0x24FFFFFF : 0x200F172A);

        int lx = 10;
        GuiUtil.drawLogo(ctx, lx, 4, 14, 1.0f, accent);
        GuiUtil.heading(ctx, "LOWCORE", lx + 18, 7, textPrimary(dark));

        String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
        int totalNavW = 0;
        int[] navW = new int[navLabels.length];
        for (int i = 0; i < navLabels.length; i++) {
            navW[i] = GuiUtil.smallWidth(navLabels[i]) + 12;
            totalNavW += navW[i] + 2;
        }
        int brandRight = lx + 18 + GuiUtil.headingWidth("LOWCORE") + 12;
        int rightClusterW = 98;
        int nx = Math.max(brandRight, (width - totalNavW) / 2);
        if (nx + totalNavW > width - rightClusterW) nx = brandRight;

        for (int i = 0; i < navLabels.length; i++) {
            int nw = navW[i];
            if (nx + nw > width - rightClusterW) break;
            boolean active = (i == 0);
            boolean hov = GuiUtil.hover(mx, my, nx, 3, nw, 16);
            if (hov) {
                GuiUtil.fillRounded(ctx, nx, 3, nw, 16, radius(style, 5),
                        dark ? 0x1EFFFFFF : 0x140F172A);
            }
            if (active) {
                GuiUtil.fillRounded(ctx, nx + 7, barH - 2, Math.max(8, nw - 14), 2, 1, accent);
            }
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 7, active || hov ? textPrimary(dark) : textMuted(dark));
            nx += nw + 2;
        }

        int gearX = width - 10 - 16;
        int brushW = 64;
        int brushX = gearX - brushW - 4;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 3, brushW, 16);
        GuiUtil.fillRounded(ctx, brushX, 3, brushW, 16, radius(style, 5),
                customizerOpen ? accent : (bHov ? (dark ? 0x26FFFFFF : 0x18000000) : (dark ? 0x14FFFFFF : 0x0E000000)));
        GuiUtil.drawRoundedBorder(ctx, brushX, 3, brushW, 16, radius(style, 5),
                customizerOpen ? accent : (dark ? 0x26FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 7,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 3, 16, 16);
        GuiUtil.fillRounded(ctx, gearX, 3, 16, 16, 8,
                gHov ? GuiUtil.alpha(accent, 48) : (dark ? 0x14FFFFFF : 0x0E000000));
        GuiUtil.drawRoundedBorder(ctx, gearX, 3, 16, 16, 8,
                gHov ? accent : (dark ? 0x26FFFFFF : 0x200F172A));
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 2, 5, 12, gHov ? accent : textPrimary(dark));
    }

    private void renderVanillaPrompt(GuiGraphicsExtractor ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int px = l.promptX;
        int py = l.promptY;
        int pw = l.promptW;
        int ph = l.promptH;
        drawPanel(ctx, px, py, pw, ph, radius(style, 8), dark, style, accent, false);

        GuiUtil.heading(ctx, GuiUtil.trimHeading("Prefer vanilla?", pw - 28), px + 9, py + 7, textPrimary(dark));
        boolean xHov = GuiUtil.hover(mx, my, px + pw - 19, py + 5, 14, 14);
        GuiUtil.centeredSmall(ctx, "x", px + pw - 12, py + 7, xHov ? textPrimary(dark) : textMuted(dark));

        if (ph >= 58) {
            GuiUtil.small(ctx, GuiUtil.trim("Switch to standard MC anytime.", pw - 18),
                    px + 9, py + 20, textMuted(dark));
        }

        int bw = (pw - 22) / 2;
        int by = py + ph - 22;
        boolean kHov = GuiUtil.hover(mx, my, px + 8, by, bw, 16);
        GuiUtil.fillRounded(ctx, px + 8, by, bw, 16, radius(style, 5),
                kHov ? (dark ? 0x30FFFFFF : 0x20000000) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Keep LowCore", px + 8 + bw / 2, by + 4, textPrimary(dark));

        int vx = px + 14 + bw;
        boolean vHov = GuiUtil.hover(mx, my, vx, by, bw, 16);
        GuiUtil.fillRounded(ctx, vx, by, bw, 16, radius(style, 5),
                vHov ? GuiUtil.alpha(accent, 48) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Use vanilla", vx + bw / 2, by + 4, vHov ? textPrimary(dark) : textMuted(dark));
    }

    private void renderLeftWidgetStack(GuiGraphicsExtractor ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int wx = l.widgetX;
        int ww = l.widgetW;
        int wy = l.widgetY;
        int rad = radius(style, 8);

        drawPanel(ctx, wx, wy, ww, l.profileH, rad, dark, style, accent, false);
        String pName = VersionMenuBridge.playerName();

        int avatarSize = l.compactLeft ? 16 : 18;
        int avX = wx + 8;
        int avY = wy + (l.profileH - avatarSize) / 2;
        ensureHeadAvatar(pName);
        if (headAvatarTexId != null) {
            GuiUtil.drawTextureScaled(ctx, headAvatarTexId, avX, avY, avatarSize, avatarSize, 24, 24);
            GuiUtil.drawRoundedBorder(ctx, avX, avY, avatarSize, avatarSize, 4,
                    dark ? 0x34FFFFFF : 0x260F172A);
        } else {
            GuiUtil.drawLogo(ctx, avX, avY, avatarSize, 1.0f, accent);
        }

        int textX = avX + avatarSize + 6;
        int toggleBtnX = wx + ww - 22;
        int nameMaxW = toggleBtnX - textX - 5;
        String trimmedName = GuiUtil.trimHeading(pName, Math.max(32, nameMaxW));
        int nameY = wy + (l.compactLeft ? 5 : 6);
        GuiUtil.heading(ctx, trimmedName, textX, nameY, textPrimary(dark));

        String verStr = "v" + VersionMenuBridge.modVersion() + " · " + VersionMenuBridge.mcVersion();
        GuiUtil.small(ctx, GuiUtil.trim(verStr, toggleBtnX - textX - 4), textX, nameY + 11, textMuted(dark));

        int modeBtnY = wy + (l.profileH - 16) / 2;
        boolean modeHov = GuiUtil.hover(mx, my, toggleBtnX, modeBtnY, 16, 16);
        GuiUtil.fillRounded(ctx, toggleBtnX, modeBtnY, 16, 16, 8,
                modeHov ? GuiUtil.alpha(accent, 48) : (dark ? 0x16FFFFFF : 0x10000000));
        drawThemeModeIcon(ctx, toggleBtnX + 8, modeBtnY + 8, dark);

        int y2 = wy + l.profileH + l.cardGap;
        drawPanel(ctx, wx, y2, ww, l.perfH, rad, dark, style, accent, false);
        int fps = measuredFps > 0 ? measuredFps : VersionMenuBridge.fps();
        int modCount = VersionMenuBridge.installedModCount();
        int midY2 = y2 + (l.perfH - 7) / 2;
        GuiUtil.fillCircle(ctx, wx + 11, y2 + l.perfH / 2, 2, 0xFF34D399);
        GuiUtil.small(ctx, fps + " FPS", wx + 17, midY2, textPrimary(dark));
        String modText = modCount + " Mods";
        GuiUtil.small(ctx, modText, wx + ww - 8 - GuiUtil.smallWidth(modText), midY2, textMuted(dark));

        int y3 = y2 + l.perfH + l.cardGap;
        drawPanel(ctx, wx, y3, ww, l.actionsH, rad, dark, style, accent, false);
        int half = (ww - 14) / 2;
        int btnH = l.actionsH - 6;
        int btnY = y3 + 3;
        boolean oHov = GuiUtil.hover(mx, my, wx + 5, btnY, half, btnH);
        boolean mHov = GuiUtil.hover(mx, my, wx + 9 + half, btnY, half, btnH);
        GuiUtil.fillRounded(ctx, wx + 5, btnY, half, btnH, radius(style, 5),
                oHov ? (dark ? 0x28FFFFFF : 0x1A000000) : (dark ? 0x12FFFFFF : 0x0C000000));
        GuiUtil.centeredSmall(ctx, "Options...", wx + 5 + half / 2, btnY + (btnH - 7) / 2, textPrimary(dark));

        GuiUtil.fillRounded(ctx, wx + 9 + half, btnY, half, btnH, radius(style, 5),
                mHov ? (dark ? 0x28FFFFFF : 0x1A000000) : (dark ? 0x12FFFFFF : 0x0C000000));
        GuiUtil.centeredSmall(ctx, "Client Menu", wx + 9 + half + half / 2, btnY + (btnH - 7) / 2,
                dark ? accent : GuiUtil.lerpColor(accent, 0xFF0F172A, 0.25f));
    }

    private void renderCharacterShowcase(GuiGraphicsExtractor ctx, MenuLayout l, int mx, int my,
                                         boolean dark, int style, int accent, float anim, long now) {
        String pName = VersionMenuBridge.playerName();

        int tagW = Math.min(l.charW + 18, GuiUtil.smallWidth(pName) + 14);
        int tagX = l.centerMidX - tagW / 2;
        drawPanel(ctx, tagX, l.tagY, tagW, 14, 7, dark, style, accent, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(pName, tagW - 8), l.centerMidX, l.tagY + 4, textPrimary(dark));

        BufferedImage skin = SkinManager.previewFrameOrDefault(pName);
        boolean showCape = CapeManager.enabled();
        BufferedImage cape = showCape ? CapeManager.previewFrame() : null;
        int cos3d = (LauncherGuard.isPremium() && ModuleManager.isEnabled("pro_cosmetics"))
                ? ConfigManager.proCosmetic3d()
                : 0;
        int cosCol = ConfigManager.proCosmeticColor() | 0xFF000000;

        if (dirty3d || cached3dFrame == null || (now - last3dRenderMs) >= 50L) {
            float playerCenterY = l.charY + l.charH * 0.25f;
            float lookYaw = Mth.clamp((mx - l.centerMidX) * 0.14f, -18f, 18f);
            float lookPitch = Mth.clamp((my - playerCenterY) * 0.10f, -12f, 12f);
            cached3dFrame = player3d.render(
                    skin,
                    SkinManager.isSlim(),
                    cape,
                    showCape,
                    cos3d,
                    cosCol,
                    characterYaw,
                    lookYaw,
                    lookPitch,
                    anim,
                    accent,
                    true
            );
            try {
                player3dTexId = VersionTextureBackend.uploadDynamic(cached3dFrame, "lowcore", "textures/gui/menu_player_3d.png");
            } catch (Throwable ignored) {
                player3dTexId = null;
            }
            last3dRenderMs = now;
            dirty3d = false;
        }

        if (player3dTexId != null) {
            GuiUtil.drawTextureScaled(ctx, player3dTexId, l.charX, l.charY, l.charW, l.charH,
                    Player3DRenderer.DEFAULT_W, Player3DRenderer.DEFAULT_H);
        }

        boolean hov = GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 16);
        if (hov) {
            GuiUtil.fillRounded(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 16, 8, accent);
            GuiUtil.drawRoundedBorder(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 16, 8, accent);
        } else {
            drawPanel(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 16, 8, dark, style, accent, false);
        }
        GuiUtil.centeredSmall(ctx, "Customize Look", l.centerMidX, l.custBtnY + 4,
                hov ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));
    }

    private void ensureHeadAvatar(String playerName) {
        BufferedImage skin = SkinManager.previewFrameOrDefault(playerName);
        if (headAvatarTexId != null && skin == lastHeadSkinRef) return;
        lastHeadSkinRef = skin;
        try {
            BufferedImage head = Player3DRenderer.extractHeadAvatar(skin, 24);
            headAvatarTexId = VersionTextureBackend.uploadDynamic(head, "lowcore", "textures/gui/menu_head_avatar.png");
        } catch (Throwable ignored) {
            headAvatarTexId = null;
        }
    }

    private void renderLaunchPanel(GuiGraphicsExtractor ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int lx = l.launchX;
        int ly = l.launchY;
        int lw = l.launchW;
        int lh = l.launchH;
        int rad = radius(style, 9);

        drawPanel(ctx, lx, ly, lw, lh, rad, dark, style, accent, false);

        // Row 1: Primary Multiplayer CTA
        int ctaY = ly + 7;
        int ctaH = lh >= 94 ? 21 : 19;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 8, ctaY, lw - 16, ctaH);
        int ctaTop = ctaHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.16f) : accent;
        int ctaBot = GuiUtil.lerpColor(accent, 0xFF000000, 0.20f);
        GuiUtil.fillRoundedGradient(ctx, lx + 8, ctaY, lw - 16, ctaH, radius(style, 6), ctaTop, ctaBot);
        GuiUtil.centered(ctx, "Multiplayer",
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        // Row 2: Last Recently Played Server Insta-Join Card
        int recY = ctaY + ctaH + 5;
        int recH = lh >= 94 ? 33 : 30;
        VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
        boolean recHov = GuiUtil.hover(mx, my, lx + 8, recY, lw - 16, recH);
        GuiUtil.fillRounded(ctx, lx + 8, recY, lw - 16, recH, radius(style, 6),
                recHov ? (dark ? 0x481E293B : 0xB8FFFFFF) : (dark ? 0x38090E18 : 0x88FFFFFF));
        GuiUtil.drawRoundedBorder(ctx, lx + 8, recY, lw - 16, recH, radius(style, 6),
                recHov ? accent : (dark ? 0x24FFFFFF : 0x220F172A));

        if (recent != null) {
            int pillW = 32;
            int pillX = lx + lw - 13 - pillW;
            int pillY = recY + (recH - 16) / 2;
            GuiUtil.fillRounded(ctx, pillX, pillY, pillW, 16, radius(style, 4),
                    recHov ? accent : GuiUtil.alpha(accent, dark ? 44 : 36));
            GuiUtil.centeredSmall(ctx, "Join", pillX + pillW / 2, pillY + 4,
                    recHov ? GuiUtil.contrastTextOnAccent(accent) : (dark ? accent : 0xFF92400E));

            GuiUtil.fillCircle(ctx, lx + 15, recY + 10, 2, 0xFF34D399);
            int maxTxtW = pillX - (lx + 22) - 4;
            GuiUtil.heading(ctx, GuiUtil.trimHeading(recent.name(), Math.max(40, maxTxtW)),
                    lx + 21, recY + 6, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim(recent.address(), Math.max(40, maxTxtW)),
                    lx + 21, recY + (recH >= 32 ? 19 : 17), textMuted(dark));
        } else {
            GuiUtil.small(ctx, "Recent Server", lx + 14, recY + 6, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim("Join a server first", lw - 28),
                    lx + 14, recY + (recH >= 32 ? 18 : 16), textMuted(dark));
        }

        // Row 3: Realms | Quit Game
        int botY = recY + recH + 5;
        int botH = Math.max(16, ly + lh - botY - 6);
        int halfW = (lw - 20) / 2;
        boolean rHov = GuiUtil.hover(mx, my, lx + 8, botY, halfW, botH);
        boolean qHov = GuiUtil.hover(mx, my, lx + 12 + halfW, botY, halfW, botH);
        GuiUtil.fillRounded(ctx, lx + 8, botY, halfW, botH, radius(style, 5),
                rHov ? (dark ? 0x26FFFFFF : 0x1A000000) : (dark ? 0x14FFFFFF : 0x0C000000));
        GuiUtil.centeredSmall(ctx, "Realms", lx + 8 + halfW / 2, botY + (botH - 7) / 2, textPrimary(dark));

        GuiUtil.fillRounded(ctx, lx + 12 + halfW, botY, halfW, botH, radius(style, 5),
                qHov ? 0x5CEF4444 : (dark ? 0x14FFFFFF : 0x0C000000));
        GuiUtil.centeredSmall(ctx, "Quit Game", lx + 12 + halfW + halfW / 2, botY + (botH - 7) / 2,
                qHov ? 0xFFFCA5A5 : textMuted(dark));
    }

    private DrawerLayout computeDrawerLayout() {
        int dw = Math.min(252, Math.max(206, width - 36));
        boolean compact = height < 232;
        int pad = 10;
        int cw = dw - pad * 2;
        int half = (cw - 6) / 2;
        int headerH = compact ? 22 : 30;
        int colorsH = 17;
        int sCardW = (cw - 10) / 3;
        int sCardH = compact ? 22 : 42;
        int toggleH = 17;
        int btnH = 18;

        int dh = headerH + 9 + colorsH + 6 + 9 + sCardH + 6 + toggleH + 5 + btnH + 9;
        int dx = (width - dw) / 2;
        int dy = Math.max(26, Math.min(height - dh - 14, (height - dh) / 2));

        int colorsY = dy + headerH + 9;
        int styleY = colorsY + colorsH + 15;
        int toggleY = styleY + sCardH + 6;
        int btnY = toggleY + toggleH + 5;
        return new DrawerLayout(dx, dy, dw, dh, pad, cw, half, sCardW, sCardH, colorsY, styleY, toggleY, btnY, colorsH, toggleH, btnH, compact);
    }

    private void renderLookAndFeelDrawer(GuiGraphicsExtractor ctx, int mx, int my, boolean dark, int style, int accent, float animProgress) {
        float ease = animProgress * (2.0f - animProgress);
        int scrimAlpha = Math.round((dark ? 140 : 96) * ease);
        ctx.fill(0, 0, width, height, (scrimAlpha << 24) | (dark ? 0x040812 : 0x0F172A));

        DrawerLayout d = computeDrawerLayout();
        int shift = Math.round((1.0f - ease) * 10.0f);
        int dy = d.dy + shift;
        int colorsY = d.colorsY + shift;
        int styleY = d.styleY + shift;
        int toggleY = d.toggleY + shift;
        int btnY = d.btnY + shift;

        int rad = radius(style, 9);
        drawPanel(ctx, d.dx, dy, d.dw, d.dh, rad, dark, style, accent, true);

        if (!d.compact) {
            GuiUtil.centeredSmall(ctx, "Customize your main menu", d.dx + d.dw / 2, dy + 8, textMuted(dark));
            GuiUtil.heading(ctx, "Look & Feel", d.dx + (d.dw - GuiUtil.headingWidth("Look & Feel")) / 2, dy + 18, textPrimary(dark));
        } else {
            GuiUtil.heading(ctx, "Look & Feel", d.dx + d.pad, dy + 7, textPrimary(dark));
        }
        boolean xHov = GuiUtil.hover(mx, my, d.dx + d.dw - 20, dy + 6, 14, 14);
        GuiUtil.centeredSmall(ctx, "x", d.dx + d.dw - 13, dy + 9, xHov ? textPrimary(dark) : textMuted(dark));

        GuiUtil.small(ctx, "UI Colors", d.dx + d.pad, colorsY - 8, textMuted(dark));
        for (int i = 0; i < 2; i++) {
            boolean active = (i == 0) == dark;
            int bx = d.dx + d.pad + i * (d.half + 6);
            boolean hov = GuiUtil.hover(mx, my, bx, d.colorsY, d.half, d.colorsH);
            GuiUtil.fillRounded(ctx, bx, colorsY, d.half, d.colorsH, radius(style, 5),
                    active ? accent : (hov ? (dark ? 0x28FFFFFF : 0x1C000000) : (dark ? 0x16FFFFFF : 0x10000000)));
            GuiUtil.centeredSmall(ctx, i == 0 ? "Dark" : "Light", bx + d.half / 2, colorsY + 5,
                    active ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));
        }

        GuiUtil.small(ctx, "UI Style", d.dx + d.pad, styleY - 8, textMuted(dark));
        String[] sNames = {"Frosted", "Glass", "Minimal"};
        String[] sSub = {"Frosted blur", "Glossy glass", "Clean & sleek"};
        for (int i = 0; i < 3; i++) {
            int sx = d.dx + d.pad + i * (d.sCardW + 5);
            boolean active = style == i;
            boolean hov = GuiUtil.hover(mx, my, sx, d.styleY, d.sCardW, d.sCardH);
            int sRad = radius(i, 6);
            drawPanel(ctx, sx, styleY, d.sCardW, d.sCardH, sRad, dark, i, accent, active);
            if (!active && hov) {
                GuiUtil.drawRoundedBorder(ctx, sx, styleY, d.sCardW, d.sCardH, sRad, dark ? 0x58FFFFFF : 0x440F172A);
            }

            if (d.compact) {
                GuiUtil.centeredSmall(ctx, sNames[i], sx + d.sCardW / 2, styleY + (d.sCardH - 7) / 2, textPrimary(dark));
            } else {
                drawPanel(ctx, sx + 5, styleY + 4, d.sCardW - 10, 15, radius(i, 3), dark, i, accent, false);
                GuiUtil.fillRounded(ctx, sx + 7, styleY + 6, 8, 10, 2, accent);
                GuiUtil.fillRounded(ctx, sx + 18, styleY + 7, d.sCardW - 26, 3, 1, dark ? 0x48FFFFFF : 0x480F172A);
                GuiUtil.fillRounded(ctx, sx + 18, styleY + 12, d.sCardW - 31, 3, 1, dark ? 0x28FFFFFF : 0x280F172A);

                GuiUtil.small(ctx, sNames[i], sx + 5, styleY + 22, textPrimary(dark));
                GuiUtil.small(ctx, GuiUtil.trim(sSub[i], d.sCardW - 10), sx + 5, styleY + 32, textMuted(dark));
            }
        }

        boolean plOn = ConfigManager.isMainMenuShowPlayer();
        boolean wgOn = ConfigManager.isMainMenuShowWidget();
        GuiUtil.fillRounded(ctx, d.dx + d.pad, toggleY, d.half, d.toggleH, radius(style, 5),
                plOn ? GuiUtil.alpha(accent, 46) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, d.dx + d.pad, toggleY, d.half, d.toggleH, radius(style, 5),
                plOn ? accent : (dark ? 0x28FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Player: " + (plOn ? "ON" : "OFF"), d.dx + d.pad + d.half / 2, toggleY + 5, textPrimary(dark));

        GuiUtil.fillRounded(ctx, d.dx + d.pad + d.half + 6, toggleY, d.half, d.toggleH, radius(style, 5),
                wgOn ? GuiUtil.alpha(accent, 46) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, d.dx + d.pad + d.half + 6, toggleY, d.half, d.toggleH, radius(style, 5),
                wgOn ? accent : (dark ? 0x28FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Widget: " + (wgOn ? "ON" : "OFF"), d.dx + d.pad + d.half + 6 + d.half / 2, toggleY + 5, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, d.dx + d.pad, d.btnY, d.half, d.btnH);
        boolean allHov = GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.btnY, d.half, d.btnH);
        GuiUtil.fillRounded(ctx, d.dx + d.pad, btnY, d.half, d.btnH, radius(style, 5),
                vanHov ? 0x44EF4444 : (dark ? 0x1CFFFFFF : 0x14000000));
        GuiUtil.centeredSmall(ctx, "Switch to Vanilla", d.dx + d.pad + d.half / 2, btnY + 5, textPrimary(dark));

        GuiUtil.fillRounded(ctx, d.dx + d.pad + d.half + 6, btnY, d.half, d.btnH, radius(style, 5),
                allHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.14f) : accent);
        GuiUtil.centeredSmall(ctx, "All Settings...", d.dx + d.pad + d.half + 6 + d.half / 2, btnY + 5,
                GuiUtil.contrastTextOnAccent(accent));
    }

    private void renderFooterBar(GuiGraphicsExtractor ctx, boolean dark) {
        String left = "LOWCORE · Minecraft " + VersionMenuBridge.mcVersion() + " · v" + VersionMenuBridge.modVersion();
        String right = "Copyright Mojang AB. Not affiliated with Mojang.";
        int leftW = GuiUtil.smallWidth(left);
        int rightW = GuiUtil.smallWidth(right);
        GuiUtil.small(ctx, left, 12, height - 10, textMuted(dark));
        if (leftW + rightW + 32 <= width) {
            GuiUtil.small(ctx, right, width - 12 - rightW, height - 10, GuiUtil.alpha(textMuted(dark), 185));
        }
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int btn) {
        if (customizerOpen) {
            DrawerLayout d = computeDrawerLayout();
            if (!GuiUtil.hover(mx, my, d.dx, d.dy, d.dw, d.dh) || GuiUtil.hover(mx, my, d.dx + d.dw - 20, d.dy + 6, 14, 14)) {
                customizerOpen = false;
                return true;
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad, d.colorsY, d.half, d.colorsH)) {
                ConfigManager.setMainMenuDark(true);
                return true;
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.colorsY, d.half, d.colorsH)) {
                ConfigManager.setMainMenuDark(false);
                return true;
            }
            for (int i = 0; i < 3; i++) {
                int sx = d.dx + d.pad + i * (d.sCardW + 5);
                if (GuiUtil.hover(mx, my, sx, d.styleY, d.sCardW, d.sCardH)) {
                    ConfigManager.setMainMenuStyle(i);
                    return true;
                }
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad, d.toggleY, d.half, d.toggleH)) {
                ConfigManager.setMainMenuShowPlayer(!ConfigManager.isMainMenuShowPlayer());
                dirty3d = true;
                return true;
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.toggleY, d.half, d.toggleH)) {
                ConfigManager.setMainMenuShowWidget(!ConfigManager.isMainMenuShowWidget());
                return true;
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad, d.btnY, d.half, d.btnH)) {
                ConfigManager.setMainMenuVanillaLook(true);
                VersionMenuBridge.openVanillaTitleScreen();
                return true;
            }
            if (GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.btnY, d.half, d.btnH)) {
                customizerOpen = false;
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            return true;
        }

        if (my <= 23) {
            int gearX = width - 10 - 16;
            int brushW = 64;
            int brushX = gearX - brushW - 4;
            if (GuiUtil.hover(mx, my, gearX, 3, 16, 16)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, brushX, 3, brushW, 16)) {
                customizerOpen = !customizerOpen;
                return true;
            }

            String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
            int totalNavW = 0;
            int[] navW = new int[navLabels.length];
            for (int i = 0; i < navLabels.length; i++) {
                navW[i] = GuiUtil.smallWidth(navLabels[i]) + 12;
                totalNavW += navW[i] + 2;
            }
            int brandRight = 10 + 18 + GuiUtil.headingWidth("LOWCORE") + 12;
            int rightClusterW = 98;
            int nx = Math.max(brandRight, (width - totalNavW) / 2);
            if (nx + totalNavW > width - rightClusterW) nx = brandRight;
            for (int i = 0; i < navLabels.length; i++) {
                int nw = navW[i];
                if (nx + nw > width - rightClusterW) break;
                if (GuiUtil.hover(mx, my, nx, 3, nw, 16)) {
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
                nx += nw + 2;
            }
            return true;
        }

        MenuLayout l = computeLayout();

        if (l.showPrompt) {
            if (GuiUtil.hover(mx, my, l.promptX + l.promptW - 19, l.promptY + 5, 14, 14)) {
                promptDismissedSession = true;
                return true;
            }
            int bw = (l.promptW - 22) / 2;
            int by = l.promptY + l.promptH - 22;
            if (GuiUtil.hover(mx, my, l.promptX + 8, by, bw, 16)) {
                promptDismissedSession = true;
                ConfigManager.setMainMenuShowPrompt(false);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.promptX + 14 + bw, by, bw, 16)) {
                ConfigManager.setMainMenuVanillaLook(true);
                VersionMenuBridge.openVanillaTitleScreen();
                return true;
            }
        }

        if (GuiUtil.hover(mx, my, l.launchX, l.launchY, l.launchW, l.launchH)) {
            int ctaY = l.launchY + 7;
            int ctaH = l.launchH >= 94 ? 21 : 19;
            if (GuiUtil.hover(mx, my, l.launchX + 8, ctaY, l.launchW - 16, ctaH)) {
                VersionMenuBridge.openMultiplayer(this);
                return true;
            }
            int recY = ctaY + ctaH + 5;
            int recH = l.launchH >= 94 ? 33 : 30;
            if (GuiUtil.hover(mx, my, l.launchX + 8, recY, l.launchW - 16, recH)) {
                VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
                if (recent != null) {
                    VersionMenuBridge.joinRecentServer(this, recent.name(), recent.address());
                } else {
                    VersionMenuBridge.openMultiplayer(this);
                }
                return true;
            }
            int botY = recY + recH + 5;
            int botH = Math.max(16, l.launchY + l.launchH - botY - 6);
            int halfW = (l.launchW - 20) / 2;
            if (GuiUtil.hover(mx, my, l.launchX + 8, botY, halfW, botH)) {
                VersionMenuBridge.openRealms(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.launchX + 12 + halfW, botY, halfW, botH)) {
                VersionMenuBridge.quitGame();
                return true;
            }
            return true;
        }

        if (l.showWidget) {
            int toggleBtnX = l.widgetX + l.widgetW - 22;
            int modeBtnY = l.widgetY + (l.profileH - 16) / 2;
            if (GuiUtil.hover(mx, my, toggleBtnX, modeBtnY, 16, 16)) {
                ConfigManager.setMainMenuDark(!ConfigManager.isMainMenuDark());
                return true;
            }
            int y3 = l.widgetY + l.profileH + l.cardGap + l.perfH + l.cardGap;
            int half = (l.widgetW - 14) / 2;
            int btnH = l.actionsH - 6;
            int btnY = y3 + 3;
            if (GuiUtil.hover(mx, my, l.widgetX + 5, btnY, half, btnH)) {
                VersionMenuBridge.openOptions(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.widgetX + 9 + half, btnY, half, btnH)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
                return true;
            }
        }

        if (l.showPlayer) {
            if (GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 16)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openCosmetics(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, l.charX, l.charY, l.charW, l.charH)) {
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
            float ny = characterYaw + (float) (mx - lastDragX) * 1.15f;
            if (ny > 180.0f) ny -= 360.0f;
            if (ny < -180.0f) ny += 360.0f;
            characterYaw = ny;
            lastDragX = mx;
            dirty3d = true;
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
        if (keyCode == InputConstants.KEY_ESCAPE && customizerOpen) {
            customizerOpen = false;
            return true;
        }
        if (keyCode == InputConstants.KEY_RSHIFT) {
            VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
            return true;
        }
        return super.onKeyPressed(keyCode, scanCode, modifiers);
    }

    private static void drawThemeModeIcon(GuiGraphicsExtractor ctx, int cx, int cy, boolean dark) {
        if (dark) {
            int sun = 0xFFFBBF24;
            GuiUtil.fillCircle(ctx, cx, cy, 3, sun);
            ctx.fill(cx, cy - 5, cx + 1, cy - 4, sun);
            ctx.fill(cx, cy + 4, cx + 1, cy + 5, sun);
            ctx.fill(cx - 5, cy, cx - 4, cy + 1, sun);
            ctx.fill(cx + 4, cy, cx + 5, cy + 1, sun);
            ctx.fill(cx - 4, cy - 4, cx - 3, cy - 3, sun);
            ctx.fill(cx + 3, cy - 4, cx + 4, cy - 3, sun);
            ctx.fill(cx - 4, cy + 3, cx - 3, cy + 4, sun);
            ctx.fill(cx + 3, cy + 3, cx + 4, cy + 4, sun);
        } else {
            int moon = 0xFF334155;
            ctx.fill(cx - 1, cy - 4, cx + 2, cy - 3, moon);
            ctx.fill(cx - 3, cy - 3, cx, cy - 2, moon);
            ctx.fill(cx - 4, cy - 2, cx - 1, cy + 2, moon);
            ctx.fill(cx - 3, cy + 2, cx, cy + 3, moon);
            ctx.fill(cx - 1, cy + 3, cx + 2, cy + 4, moon);
            ctx.fill(cx + 2, cy - 2, cx + 3, cy - 1, 0xFF64748B);
        }
    }

    private record DrawerLayout(
            int dx, int dy, int dw, int dh, int pad, int cw, int half,
            int sCardW, int sCardH, int colorsY, int styleY, int toggleY, int btnY,
            int colorsH, int toggleH, int btnH, boolean compact
    ) {
    }

    private record MenuLayout(
            int topBarH, int footerH, int marginX,
            boolean showPrompt, int promptX, int promptY, int promptW, int promptH,
            boolean showWidget, int widgetX, int widgetY, int widgetW, int profileH, int perfH, int actionsH, int cardGap, int totalWidgetH,
            int launchX, int launchY, int launchW, int launchH,
            boolean showPlayer, int centerMidX, int tagY, int charX, int charY, int charW, int charH, int custBtnX, int custBtnY, int custBtnW,
            boolean compactLeft
    ) {
    }
}
