package dev.lowcore.gui;

import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Theme;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.Player3DRenderer;
import dev.lowcore.cosmetic.SkinManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;

/**
 * Clean, high-contrast OneClient-inspired LowCore main menu rendered over Minecraft's live
 * 3D world panorama with an interactive 3D player character and zero overlapping panels.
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
        // Controlled world panorama & scrim are rendered directly in render().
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

    private MenuLayout computeLayout() {
        int topBarH = 34;
        int footerH = 18;
        int marginX = width >= 540 ? 14 : 10;

        int leftW = Math.min(208, Math.max(156, (width * 24) / 100));
        int rightW = Math.min(224, Math.max(168, (width * 26) / 100));
        if (leftW + rightW + marginX * 2 + 12 > width) {
            int maxPair = Math.max(220, width - marginX * 2 - 12);
            leftW = (maxPair * 47) / 100;
            rightW = maxPair - leftW;
        }

        boolean showPrompt = ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession;
        boolean showWidget = ConfigManager.isMainMenuShowWidget();

        int usableH = Math.max(120, height - topBarH - footerH - 14);
        boolean compactLeft = showPrompt && showWidget && usableH < 194;

        int promptH = compactLeft ? 72 : 84;
        int profileH = compactLeft ? 38 : 44;
        int perfH = compactLeft ? 22 : 24;
        int actionsH = compactLeft ? 24 : 28;
        int cardGap = compactLeft ? 4 : 6;
        int totalWidgetH = profileH + perfH + actionsH + cardGap * 2;

        int bottomSafe = height - footerH - 8;
        int promptX = marginX;
        int promptY = topBarH + 8;

        int widgetY;
        if (showPrompt && showWidget) {
            int minWidgetY = promptY + promptH + 8;
            int naturalWidgetY = bottomSafe - totalWidgetH;
            if (naturalWidgetY < minWidgetY) {
                int overflow = minWidgetY - naturalWidgetY;
                promptH = Math.max(60, promptH - overflow);
                minWidgetY = promptY + promptH + 8;
            }
            widgetY = Math.max(minWidgetY, naturalWidgetY);
            if (widgetY + totalWidgetH > bottomSafe && promptH > 62) {
                int trim = Math.min(promptH - 62, widgetY + totalWidgetH - bottomSafe);
                promptH -= trim;
                widgetY = Math.max(promptY + promptH + 8, bottomSafe - totalWidgetH);
            }
        } else {
            widgetY = Math.max(topBarH + 8, bottomSafe - totalWidgetH);
        }

        int launchH = height < 245 ? 130 : 144;
        int launchX = width - rightW - marginX;
        int launchY = Math.max(topBarH + 8, bottomSafe - launchH);

        // Strictly constrain 3D player showcase inside the center gap between left & right columns
        int centerLeft = marginX + leftW + 10;
        int centerRight = launchX - 10;
        int availCenterW = centerRight - centerLeft;
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer() && availCenterW >= 104;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 8;
            int availCenterH = Math.max(96, bottomSafe - topSafe);
            int overhead = 48; // nameplate (18+4) + bottom CTA (6+20)
            int maxCharH = Math.max(76, availCenterH - overhead);
            charH = Math.min(220, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
            if (charW > Math.min(196, availCenterW)) {
                charW = Math.min(196, availCenterW);
                charH = Math.round(charW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
            }
            int blockH = 22 + charH + 26;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 22;
            custBtnW = Math.min(112, Math.max(84, availCenterW - 10));
            custBtnX = centerMidX - custBtnW / 2;
            custBtnY = charY + charH + 6;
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

    private void renderBackdrop(DrawContext ctx, float delta, boolean dark, int style, int accent) {
        // Render Minecraft's real rotating 3D world panorama first
        renderWorldPanorama(ctx, delta);

        // Controlled atmospheric scrim + soft top/bottom vignette for 100% text/card legibility
        int scrim = dark
                ? (style == 1 ? 0x36080D18 : 0x4A070B14)
                : (style == 1 ? 0x18E8F0FC : 0x2ADCE8F8);
        ctx.fill(0, 0, width, height, scrim);

        int vigTop = dark ? 0x55060911 : 0x220F172A;
        int vigBot = dark ? 0x7A050810 : 0x300F172A;
        ctx.fillGradient(0, 0, width, Math.min(90, height / 4), vigTop, 0x00000000);
        ctx.fillGradient(0, Math.max(0, height - Math.min(100, height / 3)), width, height, 0x00000000, vigBot);

        int glow = GuiUtil.alpha(accent, dark ? 18 : 22);
        if (((glow >>> 24) & 0xFF) > 0) {
            ctx.fillGradient(0, Math.max(0, height - 70), width, height, 0x00000000, glow);
        }
    }

    private int cardBg(boolean dark, int style, boolean elevated) {
        if (style == 1) { // Glass
            return dark ? (elevated ? 0x9C101624 : 0x820D1320) : (elevated ? 0xBCF4F8FF : 0xA8EAF1FC);
        }
        if (style == 2) { // Minimal
            return dark ? (elevated ? 0xEB0B0F18 : 0xDC090D15) : (elevated ? 0xF4FFFFFF : 0xEAEFF6FF);
        }
        // Frosted (default)
        return dark ? (elevated ? 0xD2111726 : 0xC40E1422) : (elevated ? 0xECFAFCFF : 0xDCF1F6FE);
    }

    private int cardRim(boolean dark, int style, int accent, boolean active) {
        if (active) return GuiUtil.alpha(accent, 230);
        if (style == 2) return dark ? 0x2CFFFFFF : 0x260F172A;
        return dark ? 0x40FFFFFF : 0x3A0F172A;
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

    private void renderTopNav(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int barH = 34;
        ctx.fill(0, 0, width, barH, dark ? (style == 1 ? 0x94090E18 : 0xC60A0F1A) : (style == 1 ? 0xACFFFFFF : 0xE6F4F8FF));
        ctx.fill(0, barH, width, barH + 1, dark ? 0x2CFFFFFF : 0x240F172A);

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
        int rightClusterW = 146;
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
            int col = active || hov ? textPrimary(dark) : textMuted(dark);
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 13, col);
            nx += nw + 4;
        }

        // Right utility cluster: Look & Feel + Settings gear
        int gearX = width - 16 - 22;
        int brushW = 78;
        int brushX = gearX - brushW - 6;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 6, brushW, 22);
        GuiUtil.fillRounded(ctx, brushX, 6, brushW, 22, radius(style, 9),
                customizerOpen ? accent : (bHov ? (dark ? 0x2EFFFFFF : 0x20000000) : (dark ? 0x1AFFFFFF : 0x12000000)));
        GuiUtil.drawRoundedBorder(ctx, brushX, 6, brushW, 22, radius(style, 9),
                customizerOpen ? accent : (dark ? 0x3CFFFFFF : 0x260F172A));
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 13,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 6, 22, 22);
        GuiUtil.fillRounded(ctx, gearX, 6, 22, 22, 11,
                gHov ? GuiUtil.alpha(accent, 52) : (dark ? 0x1AFFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, gearX, 6, 22, 22, 11,
                gHov ? accent : (dark ? 0x3CFFFFFF : 0x260F172A));
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 4, 10, 14, gHov ? accent : textPrimary(dark));
    }

    private void renderVanillaPrompt(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int px = l.promptX;
        int py = l.promptY;
        int pw = l.promptW;
        int ph = l.promptH;
        int rad = radius(style, 10);
        drawPanel(ctx, px, py, pw, ph, rad, dark, style, accent, false);

        GuiUtil.heading(ctx, GuiUtil.trimHeading("Prefer vanilla Minecraft?", pw - 34), px + 11, py + 9, textPrimary(dark));
        boolean xHov = GuiUtil.hover(mx, my, px + pw - 22, py + 6, 16, 16);
        GuiUtil.centeredSmall(ctx, "x", px + pw - 14, py + 9, xHov ? textPrimary(dark) : textMuted(dark));

        if (ph >= 72) {
            GuiUtil.small(ctx, GuiUtil.trim("Switch to standard MC menu anytime.", pw - 22),
                    px + 11, py + 24, textMuted(dark));
        }
        if (ph >= 80) {
            GuiUtil.small(ctx, GuiUtil.trim("Return from the top-right button.", pw - 22),
                    px + 11, py + 34, textMuted(dark));
        }

        int bw = (pw - 26) / 2;
        int by = py + ph - 25;
        boolean kHov = GuiUtil.hover(mx, my, px + 10, by, bw, 19);
        GuiUtil.fillRounded(ctx, px + 10, by, bw, 19, radius(style, 6),
                kHov ? (dark ? 0x36FFFFFF : 0x24000000) : (dark ? 0x20FFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, px + 10, by, bw, 19, radius(style, 6), dark ? 0x3CFFFFFF : 0x260F172A);
        GuiUtil.centeredSmall(ctx, "Keep LowCore", px + 10 + bw / 2, by + 6, textPrimary(dark));

        int vx = px + 16 + bw;
        boolean vHov = GuiUtil.hover(mx, my, vx, by, bw, 19);
        GuiUtil.fillRounded(ctx, vx, by, bw, 19, radius(style, 6),
                vHov ? GuiUtil.alpha(accent, 52) : (dark ? 0x20FFFFFF : 0x14000000));
        GuiUtil.drawRoundedBorder(ctx, vx, by, bw, 19, radius(style, 6),
                vHov ? accent : (dark ? 0x3CFFFFFF : 0x260F172A));
        GuiUtil.centeredSmall(ctx, "Use vanilla...", vx + bw / 2, by + 6, vHov ? textPrimary(dark) : textMuted(dark));
    }

    private void renderLeftWidgetStack(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int wx = l.widgetX;
        int ww = l.widgetW;
        int wy = l.widgetY;
        int rad = radius(style, 10);

        // Card 1: Player Head Avatar + Name + PRO Badge + Single Version + D/L Theme Toggle
        drawPanel(ctx, wx, wy, ww, l.profileH, rad, dark, style, accent, false);
        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        int avatarSize = l.compactLeft ? 20 : 24;
        int avX = wx + 9;
        int avY = wy + (l.profileH - avatarSize) / 2;
        ensureHeadAvatar(pName);
        if (headAvatarTexId != null) {
            GuiUtil.drawTextureScaled(ctx, headAvatarTexId, avX, avY, avatarSize, avatarSize, 24, 24);
            GuiUtil.drawRoundedBorder(ctx, avX, avY, avatarSize, avatarSize, 4,
                    isPro ? 0xBBFFD447 : (dark ? 0x44FFFFFF : 0x300F172A));
        } else {
            if (isPro) GuiUtil.drawProLogo(ctx, avX, avY, avatarSize);
            else GuiUtil.drawLogo(ctx, avX, avY, avatarSize, 1.0f, accent);
        }

        int textX = avX + avatarSize + 8;
        int toggleBtnX = wx + ww - 27;
        int nameMaxW = toggleBtnX - textX - (isPro ? 32 : 6);
        String trimmedName = GuiUtil.trimHeading(pName, Math.max(36, nameMaxW));
        int nameY = wy + (l.compactLeft ? 7 : 9);
        GuiUtil.heading(ctx, trimmedName, textX, nameY, textPrimary(dark));

        if (isPro) {
            int proX = textX + GuiUtil.headingWidth(trimmedName) + 5;
            if (proX + 24 <= toggleBtnX - 4) {
                GuiUtil.fillRounded(ctx, proX, nameY - 1, 24, 12, 4, 0x33F59E0B);
                GuiUtil.drawRoundedBorder(ctx, proX, nameY - 1, 24, 12, 4, 0xAAFFD447);
                GuiUtil.centeredSmall(ctx, "PRO", proX + 12, nameY + 1, 0xFFFFE066);
            }
        }

        String verStr = "v" + VersionMenuBridge.modVersion() + " · MC " + VersionMenuBridge.mcVersion();
        GuiUtil.small(ctx, GuiUtil.trim(verStr, toggleBtnX - textX - 4), textX, nameY + 13, textMuted(dark));

        int modeBtnY = wy + (l.profileH - 20) / 2;
        boolean modeHov = GuiUtil.hover(mx, my, toggleBtnX, modeBtnY, 20, 20);
        GuiUtil.fillRounded(ctx, toggleBtnX, modeBtnY, 20, 20, 10,
                modeHov ? GuiUtil.alpha(accent, 55) : (dark ? 0x1EFFFFFF : 0x14000000));
        GuiUtil.centeredSmall(ctx, dark ? "D" : "L", toggleBtnX + 10, modeBtnY + 6, textPrimary(dark));

        // Card 2: Live FPS + Active Modules
        int y2 = wy + l.profileH + l.cardGap;
        drawPanel(ctx, wx, y2, ww, l.perfH, rad, dark, style, accent, false);
        int fps = VersionMenuBridge.fps();
        int activeMods = 0;
        for (Module m : ModuleManager.modules()) {
            if (m.enabled) activeMods++;
        }
        int midY2 = y2 + (l.perfH - 7) / 2;
        GuiUtil.fillCircle(ctx, wx + 13, y2 + l.perfH / 2, 3, accent);
        GuiUtil.small(ctx, fps + " FPS", wx + 21, midY2, textPrimary(dark));
        String modCount = activeMods + " Mods ON";
        GuiUtil.small(ctx, modCount, wx + ww - 10 - GuiUtil.smallWidth(modCount), midY2, textMuted(dark));

        // Card 3: Options... | Client Menu
        int y3 = y2 + l.perfH + l.cardGap;
        drawPanel(ctx, wx, y3, ww, l.actionsH, rad, dark, style, accent, false);
        int half = (ww - 16) / 2;
        int btnH = l.actionsH - 8;
        int btnY = y3 + 4;
        boolean oHov = GuiUtil.hover(mx, my, wx + 6, btnY, half, btnH);
        boolean mHov = GuiUtil.hover(mx, my, wx + 10 + half, btnY, half, btnH);
        GuiUtil.fillRounded(ctx, wx + 6, btnY, half, btnH, radius(style, 6),
                oHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Options...", wx + 6 + half / 2, btnY + (btnH - 7) / 2, textPrimary(dark));

        GuiUtil.fillRounded(ctx, wx + 10 + half, btnY, half, btnH, radius(style, 6),
                mHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x18FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Client Menu", wx + 10 + half + half / 2, btnY + (btnH - 7) / 2, accent);
    }

    private void renderCharacterShowcase(DrawContext ctx, MenuLayout l, int mx, int my,
                                         boolean dark, int style, int accent, float anim, long now) {
        String pName = VersionMenuBridge.playerName();
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);

        // Nameplate floating badge above player
        String tag = pName + (isPro ? "  PRO" : "");
        int tagW = Math.min(l.charW + 24, GuiUtil.smallWidth(tag) + 18);
        int tagX = l.centerMidX - tagW / 2;
        GuiUtil.fillRounded(ctx, tagX, l.tagY, tagW, 18, 9, dark ? 0xD40F1625 : 0xEAFFFFFF);
        GuiUtil.drawRoundedBorder(ctx, tagX, l.tagY, tagW, 18, 9,
                isPro ? 0xBBFFD447 : (dark ? 0x3CFFFFFF : 0x300F172A));
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(tag, tagW - 10), l.centerMidX, l.tagY + 5,
                isPro ? 0xFFFFE066 : textPrimary(dark));

        // Real-time 3D Minecraft character standing naturally in the world scene
        BufferedImage skin = SkinManager.previewFrameOrDefault(pName);
        boolean showCape = CapeManager.enabled();
        BufferedImage cape = showCape ? CapeManager.previewFrame() : null;
        int cos3d = (LauncherGuard.isPremium() && ModuleManager.isEnabled("pro_cosmetics"))
                ? ConfigManager.proCosmetic3d()
                : 0;
        int cosCol = ConfigManager.proCosmeticColor() | 0xFF000000;

        if (dirty3d || cached3dFrame == null || (now - last3dRenderMs) >= 33L) {
            float playerCenterY = l.charY + l.charH * 0.25f;
            float lookYaw = MathHelper.clamp((mx - l.centerMidX) * 0.14f, -18f, 18f);
            float lookPitch = MathHelper.clamp((my - playerCenterY) * 0.10f, -12f, 12f);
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

        // Customize Look pill cleanly below character feet
        boolean hov = GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 20);
        GuiUtil.fillRounded(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 20, 10,
                hov ? accent : cardBg(dark, style, true));
        GuiUtil.drawRoundedBorder(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 20, 10,
                cardRim(dark, style, accent, hov));
        GuiUtil.centeredSmall(ctx, "Customize Look", l.centerMidX, l.custBtnY + 6,
                hov ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));
    }

    private void ensureHeadAvatar(String playerName) {
        BufferedImage skin = SkinManager.previewFrameOrDefault(playerName);
        if (headAvatarTexId != null && skin == lastHeadSkinRef) {
            return;
        }
        lastHeadSkinRef = skin;
        try {
            BufferedImage head = Player3DRenderer.extractHeadAvatar(skin, 24);
            headAvatarTexId = VersionTextureBackend.uploadDynamic(head, "lowcore", "textures/gui/menu_head_avatar.png");
        } catch (Throwable ignored) {
            headAvatarTexId = null;
        }
    }

    private void renderLaunchPanel(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int lx = l.launchX;
        int ly = l.launchY;
        int lw = l.launchW;
        int lh = l.launchH;
        int rad = radius(style, 12);

        drawPanel(ctx, lx, ly, lw, lh, rad, dark, style, accent, false);

        // Top Segmented Switch: Singleplayer | Multiplayer
        int segY = ly + 9;
        int segW = (lw - 24) / 2;
        for (int i = 0; i < 2; i++) {
            int sx = lx + 10 + i * (segW + 4);
            boolean active = launchTab == i;
            boolean hov = GuiUtil.hover(mx, my, sx, segY, segW, 21);
            GuiUtil.fillRounded(ctx, sx, segY, segW, 21, radius(style, 7),
                    active ? (dark ? 0xFF1F2A44 : 0xFFFFFFFF) : (hov ? (dark ? 0x18FFFFFF : 0x12000000) : 0x00000000));
            if (active) {
                GuiUtil.drawRoundedBorder(ctx, sx, segY, segW, 21, radius(style, 7), GuiUtil.alpha(accent, 195));
            }
            GuiUtil.centeredSmall(ctx, i == 0 ? "Singleplayer" : "Multiplayer", sx + segW / 2, segY + 7,
                    active ? textPrimary(dark) : textMuted(dark));
        }

        // Mode description box
        int boxY = ly + 36;
        int boxH = lh >= 140 ? 40 : 32;
        GuiUtil.fillRounded(ctx, lx + 10, boxY, lw - 20, boxH, radius(style, 8), dark ? 0x46080C15 : 0x4AFFFFFF);
        GuiUtil.drawRoundedBorder(ctx, lx + 10, boxY, lw - 20, boxH, radius(style, 8), dark ? 0x24FFFFFF : 0x1E0F172A);
        String headline = launchTab == 0 ? "Play Survival & Worlds" : "Connect to Servers";
        String sub = launchTab == 0 ? "Local worlds, saves & datapacks" : "Multiplayer servers & LowCore arenas";
        GuiUtil.heading(ctx, GuiUtil.trimHeading(headline, lw - 34), lx + 17, boxY + (boxH >= 38 ? 8 : 6), textPrimary(dark));
        GuiUtil.small(ctx, GuiUtil.trim(sub, lw - 34), lx + 17, boxY + (boxH >= 38 ? 23 : 19), textMuted(dark));

        // High-contrast vibrant primary CTA with dark readable text on gold/amber
        int ctaY = boxY + boxH + 7;
        int ctaH = lh >= 140 ? 25 : 22;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 10, ctaY, lw - 20, ctaH);
        int ctaTop = ctaHov ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.16f) : accent;
        int ctaBot = GuiUtil.lerpColor(accent, 0xFF000000, 0.22f);
        GuiUtil.fillRoundedGradient(ctx, lx + 10, ctaY, lw - 20, ctaH, radius(style, 8), ctaTop, ctaBot);
        GuiUtil.centered(ctx, launchTab == 0 ? "Play Singleplayer" : "Choose a server",
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        // Bottom row: Realms | Quit Game
        int botY = ctaY + ctaH + 7;
        int botH = Math.max(18, ly + lh - botY - 8);
        int halfW = (lw - 26) / 2;
        boolean rHov = GuiUtil.hover(mx, my, lx + 10, botY, halfW, botH);
        boolean qHov = GuiUtil.hover(mx, my, lx + 16 + halfW, botY, halfW, botH);
        GuiUtil.fillRounded(ctx, lx + 10, botY, halfW, botH, radius(style, 6),
                rHov ? (dark ? 0x2CFFFFFF : 0x1E000000) : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Realms", lx + 10 + halfW / 2, botY + (botH - 7) / 2, textPrimary(dark));

        GuiUtil.fillRounded(ctx, lx + 16 + halfW, botY, halfW, botH, radius(style, 6),
                qHov ? 0x66EF4444 : (dark ? 0x16FFFFFF : 0x10000000));
        GuiUtil.centeredSmall(ctx, "Quit Game", lx + 16 + halfW + halfW / 2, botY + (botH - 7) / 2,
                qHov ? 0xFFFCA5A5 : textMuted(dark));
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
                    active ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));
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
        GuiUtil.centeredSmall(ctx, "All Settings...", dx + pad + half + 8 + half / 2, curY + 7,
                GuiUtil.contrastTextOnAccent(accent));
    }

    private void renderFooterBar(DrawContext ctx, boolean dark) {
        String left = "LOWCORE  ·  Minecraft " + VersionMenuBridge.mcVersion() + "  ·  v" + VersionMenuBridge.modVersion();
        String right = "Copyright Mojang AB. Not affiliated with Mojang.";
        int leftW = GuiUtil.smallWidth(left);
        int rightW = GuiUtil.smallWidth(right);
        GuiUtil.small(ctx, left, 14, height - 13, textMuted(dark));
        if (leftW + rightW + 40 <= width) {
            GuiUtil.small(ctx, right, width - 14 - rightW, height - 13, GuiUtil.alpha(textMuted(dark), 175));
        }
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
                dirty3d = true;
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
            int gearX = width - 16 - 22;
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
            int rightClusterW = 146;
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

        MenuLayout l = computeLayout();

        // Prefer vanilla prompt clicks
        if (l.showPrompt) {
            if (GuiUtil.hover(mx, my, l.promptX + l.promptW - 22, l.promptY + 6, 16, 16)) {
                promptDismissedSession = true;
                return true;
            }
            int bw = (l.promptW - 26) / 2;
            int by = l.promptY + l.promptH - 25;
            if (GuiUtil.hover(mx, my, l.promptX + 10, by, bw, 19)) {
                promptDismissedSession = true;
                ConfigManager.setMainMenuShowPrompt(false);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.promptX + 16 + bw, by, bw, 19)) {
                ConfigManager.setMainMenuVanillaLook(true);
                VersionMenuBridge.openVanillaTitleScreen();
                return true;
            }
        }

        // Launch panel clicks (bottom-right)
        if (GuiUtil.hover(mx, my, l.launchX, l.launchY, l.launchW, l.launchH)) {
            int segY = l.launchY + 9;
            int segW = (l.launchW - 24) / 2;
            for (int i = 0; i < 2; i++) {
                if (GuiUtil.hover(mx, my, l.launchX + 10 + i * (segW + 4), segY, segW, 21)) {
                    launchTab = i;
                    return true;
                }
            }
            int boxY = l.launchY + 36;
            int boxH = l.launchH >= 140 ? 40 : 32;
            int ctaY = boxY + boxH + 7;
            int ctaH = l.launchH >= 140 ? 25 : 22;
            if (GuiUtil.hover(mx, my, l.launchX + 10, ctaY, l.launchW - 20, ctaH)) {
                if (launchTab == 0) VersionMenuBridge.openSingleplayer(this);
                else VersionMenuBridge.openMultiplayer(this);
                return true;
            }
            int botY = ctaY + ctaH + 7;
            int botH = Math.max(18, l.launchY + l.launchH - botY - 8);
            int halfW = (l.launchW - 26) / 2;
            if (GuiUtil.hover(mx, my, l.launchX + 10, botY, halfW, botH)) {
                VersionMenuBridge.openRealms(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.launchX + 16 + halfW, botY, halfW, botH)) {
                VersionMenuBridge.quitGame();
                return true;
            }
            return true;
        }

        // Left widget stack clicks
        if (l.showWidget) {
            int toggleBtnX = l.widgetX + l.widgetW - 27;
            int modeBtnY = l.widgetY + (l.profileH - 20) / 2;
            if (GuiUtil.hover(mx, my, toggleBtnX, modeBtnY, 20, 20)) {
                ConfigManager.setMainMenuDark(!ConfigManager.isMainMenuDark());
                return true;
            }
            int y3 = l.widgetY + l.profileH + l.cardGap + l.perfH + l.cardGap;
            int half = (l.widgetW - 16) / 2;
            int btnH = l.actionsH - 8;
            int btnY = y3 + 4;
            if (GuiUtil.hover(mx, my, l.widgetX + 6, btnY, half, btnH)) {
                VersionMenuBridge.openOptions(this);
                return true;
            }
            if (GuiUtil.hover(mx, my, l.widgetX + 10 + half, btnY, half, btnH)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
                return true;
            }
        }

        // Character showcase clicks & rotation drag
        if (l.showPlayer) {
            if (GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 20)) {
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
