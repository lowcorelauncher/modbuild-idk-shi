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

    private int launchTab = 0; // 0 = Singleplayer, 1 = Multiplayer
    private boolean customizerOpen = false;
    private float characterYaw = 18.0f;
    private boolean draggingChar = false;
    private double lastDragX;
    private boolean dirty3d = true;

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

        if (customizerOpen) {
            renderLookAndFeelDrawer(ctx, mx, my, dark, style, accent);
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
        int topBarH = 26;
        int footerH = 14;
        int marginX = width >= 500 ? 12 : 8;

        int leftW = Math.min(176, Math.max(138, (width * 21) / 100));
        int rightW = Math.min(198, Math.max(150, (width * 24) / 100));
        if (leftW + rightW + marginX * 2 + 12 > width) {
            int maxPair = Math.max(210, width - marginX * 2 - 12);
            leftW = (maxPair * 46) / 100;
            rightW = maxPair - leftW;
        }

        boolean showPrompt = ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession;
        boolean showWidget = ConfigManager.isMainMenuShowWidget();

        int usableH = Math.max(110, height - topBarH - footerH - 12);
        boolean compactLeft = showPrompt && showWidget && usableH < 174;

        int promptH = compactLeft ? 58 : 66;
        int profileH = compactLeft ? 32 : 36;
        int perfH = compactLeft ? 18 : 20;
        int actionsH = compactLeft ? 20 : 22;
        int cardGap = 4;
        int totalWidgetH = profileH + perfH + actionsH + cardGap * 2;

        int bottomSafe = height - footerH - 6;
        int promptX = marginX;
        int promptY = topBarH + 8;

        int widgetY;
        if (showPrompt && showWidget) {
            int minWidgetY = promptY + promptH + 6;
            int naturalWidgetY = bottomSafe - totalWidgetH;
            if (naturalWidgetY < minWidgetY) {
                promptH = Math.max(52, promptH - (minWidgetY - naturalWidgetY));
                minWidgetY = promptY + promptH + 6;
            }
            widgetY = Math.max(minWidgetY, naturalWidgetY);
        } else {
            widgetY = Math.max(topBarH + 8, bottomSafe - totalWidgetH);
        }

        int launchH = height < 235 ? 114 : 124;
        int launchX = width - rightW - marginX;
        int launchY = Math.max(topBarH + 8, bottomSafe - launchH);

        int centerLeft = marginX + leftW + 8;
        int centerRight = launchX - 8;
        int availCenterW = centerRight - centerLeft;
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer() && availCenterW >= 96;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 8;
            int availCenterH = Math.max(92, bottomSafe - topSafe);
            int overhead = 40;
            int maxCharH = Math.max(70, availCenterH - overhead);
            charH = Math.min(188, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
            if (charW > Math.min(164, availCenterW)) {
                charW = Math.min(164, availCenterW);
                charH = Math.round(charW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
            }
            int blockH = 19 + charH + 21;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 18;
            custBtnW = Math.min(98, Math.max(78, availCenterW - 12));
            custBtnX = centerMidX - custBtnW / 2;
            custBtnY = charY + charH + 4;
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
            int scrim = style == 1 ? 0x2E070B14 : 0x42060A13;
            ctx.fill(0, 0, width, height, scrim);
            fillVerticalGradient(ctx, 0, 0, width, Math.min(72, height / 4), 0x4A050810, 0x00000000);
            fillVerticalGradient(ctx, 0, Math.max(0, height - Math.min(82, height / 3)), width, height, 0x00000000, 0x62050810);
        } else {
            int scrim = style == 1 ? 0x26FFFFFF : (style == 2 ? 0x5CEAF1FA : 0x46EDF3FC);
            ctx.fill(0, 0, width, height, scrim);
            fillVerticalGradient(ctx, 0, 0, width, Math.min(68, height / 4), 0x52FFFFFF, 0x00FFFFFF);
            fillVerticalGradient(ctx, 0, Math.max(0, height - Math.min(76, height / 3)), width, height, 0x00FFFFFF, 0x4AF1F5F9);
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
            return dark ? (elevated ? 0x8E0F1624 : 0x720C121E) : (elevated ? 0xC8FFFFFF : 0xA8F8FAFC);
        }
        if (style == 2) {
            return dark ? (elevated ? 0xDF0B0F18 : 0xCE090D15) : (elevated ? 0xF5FFFFFF : 0xE6F4F7FC);
        }
        return dark ? (elevated ? 0xC6101726 : 0xB40D1320) : (elevated ? 0xECFFFFFF : 0xD8F6F9FE);
    }

    private int cardRim(boolean dark, int style, int accent, boolean active) {
        if (active) return GuiUtil.alpha(accent, 215);
        if (style == 2) return dark ? 0x22FFFFFF : 0x1A0F172A;
        return dark ? 0x28FFFFFF : 0x220F172A;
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
        GuiUtil.fillRounded(ctx, x, y, w, h, rad, cardBg(dark, style, active));
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, rad, cardRim(dark, style, accent, active));
    }

    private void renderTopNav(GuiGraphicsExtractor ctx, int mx, int my, boolean dark, int style, int accent) {
        int barH = 26;
        ctx.fill(0, 0, width, barH, dark ? (style == 1 ? 0x7A080D17 : 0xB2090E19) : (style == 1 ? 0xB8FFFFFF : 0xE6F8FBFF));
        ctx.fill(0, barH, width, barH + 1, dark ? 0x1EFFFFFF : 0x1C0F172A);

        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        int lx = 12;
        if (isPro) GuiUtil.drawProLogo(ctx, lx, 5, 16);
        else GuiUtil.drawLogo(ctx, lx, 5, 16, 1.0f, accent);
        GuiUtil.heading(ctx, "LOWCORE", lx + 20, 9, textPrimary(dark));

        String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
        int totalNavW = 0;
        int[] navW = new int[navLabels.length];
        for (int i = 0; i < navLabels.length; i++) {
            navW[i] = GuiUtil.smallWidth(navLabels[i]) + 14;
            totalNavW += navW[i] + 3;
        }
        int brandRight = lx + 20 + GuiUtil.headingWidth("LOWCORE") + 14;
        int rightClusterW = 110;
        int nx = Math.max(brandRight, (width - totalNavW) / 2);
        if (nx + totalNavW > width - rightClusterW) nx = brandRight;

        for (int i = 0; i < navLabels.length; i++) {
            int nw = navW[i];
            if (nx + nw > width - rightClusterW) break;
            boolean active = (i == 0);
            boolean hov = GuiUtil.hover(mx, my, nx, 4, nw, 18);
            if (hov) {
                GuiUtil.fillRounded(ctx, nx, 4, nw, 18, radius(style, 6),
                        dark ? 0x1AFFFFFF : 0x12000000);
            }
            if (active) {
                ctx.fill(nx + 7, barH - 2, nx + nw - 7, barH, accent);
            }
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 9, active || hov ? textPrimary(dark) : textMuted(dark));
            nx += nw + 3;
        }

        int gearX = width - 12 - 18;
        int brushW = 68;
        int brushX = gearX - brushW - 5;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 4, brushW, 18);
        GuiUtil.fillRounded(ctx, brushX, 4, brushW, 18, radius(style, 6),
                customizerOpen ? accent : (bHov ? (dark ? 0x26FFFFFF : 0x18000000) : (dark ? 0x14FFFFFF : 0x0E000000)));
        GuiUtil.drawRoundedBorder(ctx, brushX, 4, brushW, 18, radius(style, 6),
                customizerOpen ? accent : (dark ? 0x26FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 9,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 4, 18, 18);
        GuiUtil.fillRounded(ctx, gearX, 4, 18, 18, 9,
                gHov ? GuiUtil.alpha(accent, 48) : (dark ? 0x14FFFFFF : 0x0E000000));
        GuiUtil.drawRoundedBorder(ctx, gearX, 4, 18, 18, 9,
                gHov ? accent : (dark ? 0x26FFFFFF : 0x200F172A));
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 3, 7, 12, gHov ? accent : textPrimary(dark));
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
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        int avatarSize = l.compactLeft ? 18 : 20;
        int avX = wx + 8;
        int avY = wy + (l.profileH - avatarSize) / 2;
        ensureHeadAvatar(pName);
        if (headAvatarTexId != null) {
            GuiUtil.drawTextureScaled(ctx, headAvatarTexId, avX, avY, avatarSize, avatarSize, 24, 24);
            GuiUtil.drawRoundedBorder(ctx, avX, avY, avatarSize, avatarSize, 4,
                    isPro ? 0xAAFFD447 : (dark ? 0x34FFFFFF : 0x260F172A));
        } else {
            if (isPro) GuiUtil.drawProLogo(ctx, avX, avY, avatarSize);
            else GuiUtil.drawLogo(ctx, avX, avY, avatarSize, 1.0f, accent);
        }

        int textX = avX + avatarSize + 7;
        int toggleBtnX = wx + ww - 24;
        int nameMaxW = toggleBtnX - textX - (isPro ? 28 : 5);
        String trimmedName = GuiUtil.trimHeading(pName, Math.max(32, nameMaxW));
        int nameY = wy + (l.compactLeft ? 6 : 7);
        GuiUtil.heading(ctx, trimmedName, textX, nameY, textPrimary(dark));

        if (isPro) {
            int proX = textX + GuiUtil.headingWidth(trimmedName) + 4;
            if (proX + 22 <= toggleBtnX - 3) {
                GuiUtil.fillRounded(ctx, proX, nameY - 1, 22, 10, 3, dark ? 0x2CF59E0B : 0x24D97706);
                GuiUtil.drawRoundedBorder(ctx, proX, nameY - 1, 22, 10, 3, dark ? 0x99FFD447 : 0xAA92400E);
                GuiUtil.centeredSmall(ctx, "PRO", proX + 11, nameY + 1, dark ? 0xFFFFE066 : 0xFFB45309);
            }
        }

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
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        String tag = pName + (isPro ? " · PRO" : "");
        int tagW = Math.min(l.charW + 18, GuiUtil.smallWidth(tag) + 14);
        int tagX = l.centerMidX - tagW / 2;
        GuiUtil.fillRounded(ctx, tagX, l.tagY, tagW, 15, 7, cardBg(dark, style, true));
        GuiUtil.drawRoundedBorder(ctx, tagX, l.tagY, tagW, 15, 7,
                isPro ? (dark ? 0x88FFD447 : 0xAAD97706) : cardRim(dark, style, accent, false));
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(tag, tagW - 8), l.centerMidX, l.tagY + 4,
                isPro ? (dark ? 0xFFFFE066 : 0xFFB45309) : textPrimary(dark));

        BufferedImage skin = SkinManager.previewFrameOrDefault(pName);
        boolean showCape = CapeManager.enabled();
        BufferedImage cape = showCape ? CapeManager.previewFrame() : null;
        int cos3d = (LauncherGuard.isPremium() && ModuleManager.isEnabled("pro_cosmetics"))
                ? ConfigManager.proCosmetic3d()
                : 0;
        int cosCol = ConfigManager.proCosmeticColor() | 0xFF000000;

        if (dirty3d || cached3dFrame == null || (now - last3dRenderMs) >= 66L) {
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
                    accent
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

        boolean hov = GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 17);
        GuiUtil.fillRounded(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 17, 8,
                hov ? accent : cardBg(dark, style, true));
        GuiUtil.drawRoundedBorder(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 17, 8,
                cardRim(dark, style, accent, hov));
        GuiUtil.centeredSmall(ctx, "Customize Look", l.centerMidX, l.custBtnY + 5,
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

        int segY = ly + 7;
        int segW = (lw - 20) / 2;
        for (int i = 0; i < 2; i++) {
            int sx = lx + 8 + i * (segW + 4);
            boolean active = launchTab == i;
            boolean hov = GuiUtil.hover(mx, my, sx, segY, segW, 18);
            GuiUtil.fillRounded(ctx, sx, segY, segW, 18, radius(style, 5),
                    active ? (dark ? 0xFF1E2940 : 0xFFFFFFFF) : (hov ? (dark ? 0x16FFFFFF : 0x10000000) : 0x00000000));
            if (active) {
                GuiUtil.drawRoundedBorder(ctx, sx, segY, segW, 18, radius(style, 5), GuiUtil.alpha(accent, 190));
            }
            GuiUtil.centeredSmall(ctx, i == 0 ? "Singleplayer" : "Multiplayer", sx + segW / 2, segY + 5,
                    active ? textPrimary(dark) : textMuted(dark));
        }

        int ctaY = segY + 22;
        int ctaH = lh >= 122 ? 22 : 20;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 8, ctaY, lw - 16, ctaH);
        int ctaTop = ctaHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.16f) : accent;
        int ctaBot = GuiUtil.lerpColor(accent, 0xFF000000, 0.20f);
        GuiUtil.fillRoundedGradient(ctx, lx + 8, ctaY, lw - 16, ctaH, radius(style, 6), ctaTop, ctaBot);
        GuiUtil.centered(ctx, launchTab == 0 ? "Singleplayer" : "Multiplayer",
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        int recY = ctaY + ctaH + 5;
        int recH = lh >= 122 ? 35 : 32;
        VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
        boolean recHov = GuiUtil.hover(mx, my, lx + 8, recY, lw - 16, recH);
        GuiUtil.fillRounded(ctx, lx + 8, recY, lw - 16, recH, radius(style, 6),
                recHov ? (dark ? 0x481E293B : 0x90FFFFFF) : (dark ? 0x38090E18 : 0x68FFFFFF));
        GuiUtil.drawRoundedBorder(ctx, lx + 8, recY, lw - 16, recH, radius(style, 6),
                recHov ? accent : (dark ? 0x20FFFFFF : 0x1E0F172A));

        if (recent != null) {
            int pillW = 34;
            int pillX = lx + lw - 13 - pillW;
            int pillY = recY + (recH - 16) / 2;
            GuiUtil.fillRounded(ctx, pillX, pillY, pillW, 16, radius(style, 4),
                    recHov ? accent : GuiUtil.alpha(accent, dark ? 44 : 36));
            GuiUtil.centeredSmall(ctx, "Join", pillX + pillW / 2, pillY + 4,
                    recHov ? GuiUtil.contrastTextOnAccent(accent) : (dark ? accent : 0xFF92400E));

            GuiUtil.fillCircle(ctx, lx + 15, recY + 11, 2, 0xFF34D399);
            int maxTxtW = pillX - (lx + 22) - 4;
            GuiUtil.heading(ctx, GuiUtil.trimHeading(recent.name(), Math.max(40, maxTxtW)),
                    lx + 21, recY + 7, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim(recent.address(), Math.max(40, maxTxtW)),
                    lx + 21, recY + (recH >= 34 ? 20 : 18), textMuted(dark));
        } else {
            GuiUtil.small(ctx, "Recent Server", lx + 14, recY + 7, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim("No recent server yet", lw - 28),
                    lx + 14, recY + (recH >= 34 ? 19 : 17), textMuted(dark));
        }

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
        int dw = Math.min(286, Math.max(226, width - 28));
        boolean compact = height < 236;
        int pad = 12;
        int cw = dw - pad * 2;
        int half = (cw - 6) / 2;
        int headerH = compact ? 24 : 34;
        int colorsH = 18;
        int sCardW = (cw - 10) / 3;
        int sCardH = compact ? 24 : 48;
        int toggleH = 18;
        int btnH = 19;

        int dh = headerH + 10 + colorsH + 6 + 10 + sCardH + 7 + toggleH + 5 + btnH + 10;
        int dx = (width - dw) / 2;
        int dy = Math.max(30, Math.min(height - dh - 14, (height - dh) / 2));

        int colorsY = dy + headerH + 10;
        int styleY = colorsY + colorsH + 16;
        int toggleY = styleY + sCardH + 7;
        int btnY = toggleY + toggleH + 5;
        return new DrawerLayout(dx, dy, dw, dh, pad, cw, half, sCardW, sCardH, colorsY, styleY, toggleY, btnY, colorsH, toggleH, btnH, compact);
    }

    private void renderLookAndFeelDrawer(GuiGraphicsExtractor ctx, int mx, int my, boolean dark, int style, int accent) {
        ctx.fill(0, 0, width, height, dark ? 0x90040812 : 0x620F172A);

        DrawerLayout d = computeDrawerLayout();
        int rad = radius(style, 10);
        GuiUtil.fillRounded(ctx, d.dx, d.dy, d.dw, d.dh, rad, dark ? 0xF20D1320 : 0xFAF8FBFF);
        GuiUtil.drawRoundedBorder(ctx, d.dx, d.dy, d.dw, d.dh, rad, GuiUtil.alpha(accent, 195));

        if (!d.compact) {
            GuiUtil.centeredSmall(ctx, "Customize your main menu", d.dx + d.dw / 2, d.dy + 9, textMuted(dark));
            GuiUtil.heading(ctx, "Look & Feel", d.dx + (d.dw - GuiUtil.headingWidth("Look & Feel")) / 2, d.dy + 19, textPrimary(dark));
        } else {
            GuiUtil.heading(ctx, "Look & Feel", d.dx + d.pad, d.dy + 8, textPrimary(dark));
        }
        boolean xHov = GuiUtil.hover(mx, my, d.dx + d.dw - 22, d.dy + 7, 15, 15);
        GuiUtil.centeredSmall(ctx, "x", d.dx + d.dw - 14, d.dy + 10, xHov ? textPrimary(dark) : textMuted(dark));

        GuiUtil.small(ctx, "UI Colors", d.dx + d.pad, d.colorsY - 9, textMuted(dark));
        for (int i = 0; i < 2; i++) {
            boolean active = (i == 0) == dark;
            int bx = d.dx + d.pad + i * (d.half + 6);
            boolean hov = GuiUtil.hover(mx, my, bx, d.colorsY, d.half, d.colorsH);
            GuiUtil.fillRounded(ctx, bx, d.colorsY, d.half, d.colorsH, radius(style, 6),
                    active ? accent : (hov ? (dark ? 0x28FFFFFF : 0x1C000000) : (dark ? 0x16FFFFFF : 0x10000000)));
            GuiUtil.centeredSmall(ctx, i == 0 ? "Dark" : "Light", bx + d.half / 2, d.colorsY + 5,
                    active ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));
        }

        GuiUtil.small(ctx, "UI Style", d.dx + d.pad, d.styleY - 9, textMuted(dark));
        String[] sNames = {"Frosted", "Glass", "Minimal"};
        String[] sSub = {"Frosted panels", "See-through", "Clean & sleek"};
        for (int i = 0; i < 3; i++) {
            int sx = d.dx + d.pad + i * (d.sCardW + 5);
            boolean active = style == i;
            boolean hov = GuiUtil.hover(mx, my, sx, d.styleY, d.sCardW, d.sCardH);
            GuiUtil.fillRounded(ctx, sx, d.styleY, d.sCardW, d.sCardH, radius(i, 6),
                    dark ? (active ? 0xFF172136 : 0x99111827) : (active ? 0xFFFFFFFF : 0xDDECF2FA));
            GuiUtil.drawRoundedBorder(ctx, sx, d.styleY, d.sCardW, d.sCardH, radius(i, 6),
                    active ? accent : (hov ? (dark ? 0x58FFFFFF : 0x400F172A) : (dark ? 0x26FFFFFF : 0x1E0F172A)));

            if (d.compact) {
                GuiUtil.centeredSmall(ctx, sNames[i], sx + d.sCardW / 2, d.styleY + (d.sCardH - 7) / 2, textPrimary(dark));
            } else {
                GuiUtil.fillRounded(ctx, sx + 6, d.styleY + 5, d.sCardW - 12, 18, radius(i, 3),
                        i == 1 ? (dark ? 0x550F172A : 0x88FFFFFF) : (dark ? 0xFF0A0F1A : 0xFFD8E4F4));
                GuiUtil.fillRounded(ctx, sx + 8, d.styleY + 8, 10, 12, 2, accent);
                GuiUtil.fillRounded(ctx, sx + 21, d.styleY + 8, d.sCardW - 29, 4, 2, dark ? 0x44FFFFFF : 0x440F172A);
                GuiUtil.fillRounded(ctx, sx + 21, d.styleY + 14, d.sCardW - 35, 4, 2, dark ? 0x28FFFFFF : 0x280F172A);

                GuiUtil.small(ctx, sNames[i], sx + 6, d.styleY + 26, textPrimary(dark));
                GuiUtil.small(ctx, GuiUtil.trim(sSub[i], d.sCardW - 12), sx + 6, d.styleY + 36, textMuted(dark));
            }
        }

        boolean plOn = ConfigManager.isMainMenuShowPlayer();
        boolean wgOn = ConfigManager.isMainMenuShowWidget();
        GuiUtil.fillRounded(ctx, d.dx + d.pad, d.toggleY, d.half, d.toggleH, radius(style, 5),
                plOn ? GuiUtil.alpha(accent, 46) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, d.dx + d.pad, d.toggleY, d.half, d.toggleH, radius(style, 5),
                plOn ? accent : (dark ? 0x28FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Player: " + (plOn ? "ON" : "OFF"), d.dx + d.pad + d.half / 2, d.toggleY + 5, textPrimary(dark));

        GuiUtil.fillRounded(ctx, d.dx + d.pad + d.half + 6, d.toggleY, d.half, d.toggleH, radius(style, 5),
                wgOn ? GuiUtil.alpha(accent, 46) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.drawRoundedBorder(ctx, d.dx + d.pad + d.half + 6, d.toggleY, d.half, d.toggleH, radius(style, 5),
                wgOn ? accent : (dark ? 0x28FFFFFF : 0x200F172A));
        GuiUtil.centeredSmall(ctx, "Widget: " + (wgOn ? "ON" : "OFF"), d.dx + d.pad + d.half + 6 + d.half / 2, d.toggleY + 5, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, d.dx + d.pad, d.btnY, d.half, d.btnH);
        boolean allHov = GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.btnY, d.half, d.btnH);
        GuiUtil.fillRounded(ctx, d.dx + d.pad, d.btnY, d.half, d.btnH, radius(style, 5),
                vanHov ? 0x44EF4444 : (dark ? 0x1CFFFFFF : 0x14000000));
        GuiUtil.centeredSmall(ctx, "Switch to Vanilla", d.dx + d.pad + d.half / 2, d.btnY + 6, textPrimary(dark));

        GuiUtil.fillRounded(ctx, d.dx + d.pad + d.half + 6, d.btnY, d.half, d.btnH, radius(style, 5),
                allHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.14f) : accent);
        GuiUtil.centeredSmall(ctx, "All Settings...", d.dx + d.pad + d.half + 6 + d.half / 2, d.btnY + 6,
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
            if (!GuiUtil.hover(mx, my, d.dx, d.dy, d.dw, d.dh) || GuiUtil.hover(mx, my, d.dx + d.dw - 22, d.dy + 7, 15, 15)) {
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

        if (my <= 27) {
            int gearX = width - 12 - 18;
            int brushW = 68;
            int brushX = gearX - brushW - 5;
            if (GuiUtil.hover(mx, my, gearX, 4, 18, 18)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, brushX, 4, brushW, 18)) {
                customizerOpen = !customizerOpen;
                return true;
            }

            String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
            int totalNavW = 0;
            int[] navW = new int[navLabels.length];
            for (int i = 0; i < navLabels.length; i++) {
                navW[i] = GuiUtil.smallWidth(navLabels[i]) + 14;
                totalNavW += navW[i] + 3;
            }
            int brandRight = 12 + 20 + GuiUtil.headingWidth("LOWCORE") + 14;
            int rightClusterW = 110;
            int nx = Math.max(brandRight, (width - totalNavW) / 2);
            if (nx + totalNavW > width - rightClusterW) nx = brandRight;
            for (int i = 0; i < navLabels.length; i++) {
                int nw = navW[i];
                if (nx + nw > width - rightClusterW) break;
                if (GuiUtil.hover(mx, my, nx, 4, nw, 18)) {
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
                nx += nw + 3;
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
            int segY = l.launchY + 7;
            int segW = (l.launchW - 20) / 2;
            for (int i = 0; i < 2; i++) {
                if (GuiUtil.hover(mx, my, l.launchX + 8 + i * (segW + 4), segY, segW, 18)) {
                    launchTab = i;
                    return true;
                }
            }
            int ctaY = segY + 22;
            int ctaH = l.launchH >= 122 ? 22 : 20;
            if (GuiUtil.hover(mx, my, l.launchX + 8, ctaY, l.launchW - 16, ctaH)) {
                if (launchTab == 0) VersionMenuBridge.openSingleplayer(this);
                else VersionMenuBridge.openMultiplayer(this);
                return true;
            }
            int recY = ctaY + ctaH + 5;
            int recH = l.launchH >= 122 ? 35 : 32;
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
            int toggleBtnX = l.widgetX + l.widgetW - 24;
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
            if (GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 17)) {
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
