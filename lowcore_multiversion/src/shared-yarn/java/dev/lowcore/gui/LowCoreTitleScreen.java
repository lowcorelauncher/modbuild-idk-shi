package dev.lowcore.gui;

import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import dev.lowcore.core.ServerDirectory;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Compact, sleek LowCore main menu over Minecraft's live 3D panorama with panorama-blended
 * async 3D character showcase, shaded buttons, integrated categorized Multiplayer Server Browser,
 * true live FPS/mod telemetry, recent server insta-join, and responsive Light/Dark themes.
 */
public class LowCoreTitleScreen extends LowCoreScreen {
    private enum Page {
        HOME,
        MULTIPLAYER
    }

    private static boolean promptDismissedSession = false;

    private final long openedAtMs = System.currentTimeMillis();
    private final Player3DRenderer player3d = new Player3DRenderer();

    private Page page = Page.HOME;
    private boolean customizerOpen = false;
    private float characterYaw = 18.0f;
    private boolean draggingChar = false;
    private double lastDragX;
    private boolean dirty3d = true;
    private long lastFrameNs = 0L;
    private float drawerAnim = 0.0f;

    private long last3dRenderMs = 0L;
    private int lastLookMx = Integer.MIN_VALUE;
    private int lastLookMy = Integer.MIN_VALUE;
    private final AtomicBoolean rendering3d = new AtomicBoolean(false);
    private volatile BufferedImage pending3dFrame;
    private Identifier player3dTexId;

    private BufferedImage lastHeadSkinRef;
    private Identifier headAvatarTexId;

    // Live menu frame rate measurement
    private long fpsWindowStartNs = 0L;
    private int fpsFrames = 0;
    private int measuredFps = 0;

    // Integrated Multiplayer Server Browser state
    private String selectedCategory = "All";
    private ServerDirectory.SortMode serverSort = ServerDirectory.SortMode.FEATURED;
    private String serverSearch = "";
    private boolean serverSearchFocused = false;
    private int serverScroll = 0;
    private int maxServerScroll = 0;
    private String browserToast = "";
    private long browserToastUntilMs = 0L;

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
        // Controlled world panorama & frost/dark scrim rendered directly in render().
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        GuiUtil.beginGuiFrame();
        tickMenuFps();
        long ns = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016f : Math.min(0.1f, Math.max(0.001f, (ns - lastFrameNs) / 1_000_000_000.0f));
        lastFrameNs = ns;
        drawerAnim = customizerOpen ? 1.0f : 0.0f;

        long now = System.currentTimeMillis();
        float anim = (now - openedAtMs) / 1000.0f;
        Theme t = ModuleManager.theme();
        boolean dark = ConfigManager.isMainMenuDark();
        int style = ConfigManager.mainMenuStyle();
        int accent = Theme.effectiveAccent(t, 0L);

        renderBackdrop(ctx, delta, dark, style, accent);

        MenuLayout l = computeLayout();
        renderTopNav(ctx, mx, my, dark, style, accent);

        if (page == Page.MULTIPLAYER) {
            renderMultiplayerBrowser(ctx, l, mx, my, dark, style, accent, now);
        } else {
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
        }

        if (customizerOpen || drawerAnim > 0.02f) {
            renderLookAndFeelDrawer(ctx, mx, my, dark, style, accent, drawerAnim);
        }

        if (!browserToast.isEmpty() && now < browserToastUntilMs) {
            int tw = GuiUtil.smallWidth(browserToast) + 20;
            int tx = (width - tw) / 2;
            int ty = height - l.footerH - 24;
            drawPanel(ctx, tx, ty, tw, 17, 6, dark, style, accent, true);
            GuiUtil.centeredSmall(ctx, browserToast, width / 2, ty + 5, textPrimary(dark));
        }

        renderFooterBar(ctx, dark);
    }

    private void showBrowserToast(String msg) {
        this.browserToast = msg == null ? "" : msg;
        this.browserToastUntilMs = System.currentTimeMillis() + 2400L;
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

        int leftW = Math.min(182, Math.max(138, (width * 21) / 100));
        int rightW = Math.min(206, Math.max(156, (width * 23) / 100));
        if (leftW + rightW + marginX * 2 + 12 > width) {
            int maxPair = Math.max(220, width - marginX * 2 - 12);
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
        int availCenterW = Math.max(0, centerRight - centerLeft);
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer() && availCenterW >= 86;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 7;
            int availCenterH = Math.max(88, bottomSafe - topSafe);
            int overhead = 38;
            int maxCharH = Math.max(68, availCenterH - overhead);
            charH = Math.min(182, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
            int maxCharW = Math.min(204, availCenterW);
            if (charW > maxCharW) {
                charW = maxCharW;
                charH = Math.round(charW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
            }
            int blockH = 18 + charH + 20;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 17;
            custBtnW = Math.min(104, Math.max(82, availCenterW - 8));
            custBtnX = centerMidX - custBtnW / 2;
            custBtnY = charY + charH + 3;
        }

        return new MenuLayout(
                topBarH, footerH, marginX,
                showPrompt, promptX, promptY, leftW, promptH,
                showWidget, marginX, widgetY, leftW, profileH, perfH, actionsH, cardGap, totalWidgetH,
                launchX, launchY, rightW, launchH,
                showPlayer, availCenterW, centerMidX, tagY, charX, charY, charW, charH, custBtnX, custBtnY, custBtnW,
                compactLeft
        );
    }

    private void renderBackdrop(DrawContext ctx, float delta, boolean dark, int style, int accent) {
        renderWorldPanorama(ctx, delta);

        if (dark) {
            int scrim = style == 1 ? 0x26060A13 : (style == 2 ? 0x52060A12 : 0x3E060A13);
            ctx.fill(0, 0, width, height, scrim);
            ctx.fillGradient(0, 0, width, Math.min(68, height / 4), 0x4A050810, 0x00000000);
            ctx.fillGradient(0, Math.max(0, height - Math.min(76, height / 3)), width, height, 0x00000000, 0x62050810);
        } else {
            int scrim = style == 1 ? 0x14FFFFFF : (style == 2 ? 0x34FFFFFF : 0x22FFFFFF);
            ctx.fill(0, 0, width, height, scrim);
            ctx.fillGradient(0, 0, width, Math.min(64, height / 4), 0x2CFFFFFF, 0x00FFFFFF);
            ctx.fillGradient(0, Math.max(0, height - Math.min(68, height / 3)), width, height, 0x00FFFFFF, 0x28FFFFFF);
        }

        int glow = GuiUtil.alpha(accent, dark ? 14 : 10);
        if (((glow >>> 24) & 0xFF) > 0) {
            ctx.fillGradient(0, Math.max(0, height - 56), width, height, 0x00000000, glow);
        }
        if (Theme.shouldUseChristmasLogo(ModuleManager.theme().id)) {
            renderHolidaySnow(ctx, width, height, (System.currentTimeMillis() - openedAtMs) / 1000.0f, !dark);
        }
    }

    private int cardBg(boolean dark, int style, boolean elevated) {
        if (style == 1) {
            return dark ? (elevated ? 0x8A10192A : 0x6C0C1321) : (elevated ? 0xBEFFFFFF : 0x98F8F9FA);
        }
        if (style == 2) {
            return dark ? (elevated ? 0xEA0C101A : 0xD8090D15) : (elevated ? 0xFAFFFFFF : 0xECFAFBFD);
        }
        return dark ? (elevated ? 0xCC121A2B : 0xB80E1422) : (elevated ? 0xEEFFFFFF : 0xDCF8FAFC);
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

    private void drawPanel(DrawContext ctx, int x, int y, int w, int h, int rad, boolean dark, int style, int accent, boolean active) {
        int r = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        GuiUtil.fillRounded(ctx, x, y, w, h, r, cardBg(dark, style, active));
        if ((style == 0 || style == 1) && w > r * 2 + 2) {
            int spec = style == 1 ? (dark ? 0x44FFFFFF : 0xCCFFFFFF) : (dark ? 0x26FFFFFF : 0xB8FFFFFF);
            ctx.fill(x + r, y + 1, x + w - r, y + 2, spec);
        }
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, cardRim(dark, style, accent, active));
    }

    /**
     * Crisp tactile button with hover tonal shift, top highlight line, and rim border.
     */
    private void shadedButton(DrawContext ctx, int x, int y, int w, int h, int rad, boolean dark,
                              int baseFill, int rimCol, boolean hovered, boolean isAccent) {
        int r = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        int fill = hovered
                ? GuiUtil.lerpColor(baseFill, 0xFFFFFFFF, isAccent ? 0.14f : (dark ? 0.12f : 0.22f))
                : baseFill;
        GuiUtil.fillRounded(ctx, x, y, w, h, r, fill);
        if (w > r * 2 + 2 && h >= 10) {
            int spec = isAccent ? 0x44FFFFFF : (dark ? 0x24FFFFFF : 0x8CFFFFFF);
            ctx.fill(x + Math.max(r, 2), y + 1, x + w - Math.max(r, 2), y + 2, spec);
        }
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, rimCol);
    }

    private int neutralBtnBase(boolean dark, boolean hovered) {
        if (dark) return hovered ? 0xD4233049 : 0xB8182236;
        return hovered ? 0xF4FFFFFF : 0xDDEFF2F6;
    }

    private int neutralBtnRim(boolean dark, boolean hovered, int accent) {
        if (hovered) return GuiUtil.alpha(accent, dark ? 195 : 175);
        return dark ? 0x38FFFFFF : 0x340F172A;
    }

    private void renderTopNav(DrawContext ctx, int mx, int my, boolean dark, int style, int accent) {
        int barH = 22;
        int barBg = dark
                ? (style == 1 ? 0x74080D17 : (style == 2 ? 0xDC080C15 : 0xB8090E19))
                : (style == 1 ? 0x98FFFFFF : (style == 2 ? 0xF5FAFAFC : 0xDDF8FAFC));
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
        int rightClusterW = 100;
        int nx = Math.max(brandRight, (width - totalNavW) / 2);
        if (nx + totalNavW > width - rightClusterW) nx = brandRight;

        for (int i = 0; i < navLabels.length; i++) {
            int nw = navW[i];
            if (nx + nw > width - rightClusterW) break;
            boolean active = (i == 0 && page == Page.HOME) || (i == 2 && page == Page.MULTIPLAYER);
            boolean hov = GuiUtil.hover(mx, my, nx, 3, nw, 16);
            if (hov || active) {
                shadedButton(ctx, nx, 3, nw, 16, radius(style, 5), dark,
                        active ? GuiUtil.alpha(accent, dark ? 52 : 42) : neutralBtnBase(dark, true),
                        active ? GuiUtil.alpha(accent, 175) : (dark ? 0x2CFFFFFF : 0x280F172A),
                        hov, active);
            }
            if (active) {
                GuiUtil.fillRounded(ctx, nx + 7, barH - 2, Math.max(8, nw - 14), 2, 1, accent);
            }
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 7, active || hov ? textPrimary(dark) : textMuted(dark));
            nx += nw + 2;
        }

        int gearX = width - 10 - 16;
        int brushW = 66;
        int brushX = gearX - brushW - 4;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 3, brushW, 16);
        shadedButton(ctx, brushX, 3, brushW, 16, radius(style, 5), dark,
                customizerOpen ? accent : neutralBtnBase(dark, bHov),
                customizerOpen ? accent : neutralBtnRim(dark, bHov, accent),
                bHov, customizerOpen);
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 7,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 3, 16, 16);
        shadedButton(ctx, gearX, 3, 16, 16, 8, dark,
                neutralBtnBase(dark, gHov), neutralBtnRim(dark, gHov, accent), gHov, false);
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 2, 5, 12, gHov ? accent : textPrimary(dark));

        if (Theme.shouldUseChristmasLogo(ModuleManager.theme().id)) {
            renderHolidayLights(ctx, 0, barH + 1, width, System.currentTimeMillis(), 24);
        }
    }

    private static final int[] HOLIDAY_BULB_COLORS = {
            0xFFFF334B, 0xFF22D36B, 0xFFFBBF24, 0xFF38BDF8, 0xFFF472B6
    };

    private static void renderHolidaySnow(DrawContext ctx, int w, int h, float animSec, boolean lightBg) {
        if (w <= 0 || h <= 0) return;
        for (int i = 0; i < 24; i++) {
            float speed = 0.032f + (i % 5) * 0.011f;
            float baseX = ((i * 73 + 19) % 100) / 100.0f;
            float drift = (float) Math.sin(animSec * (0.75 + (i % 3) * 0.25) + i * 1.37) * 0.015f;
            float fx = ((baseX + drift + 1.0f) % 1.0f) * w;
            float fy = (((animSec * speed) + ((i * 41) % 100) / 100.0f) % 1.0f) * h;
            int sx = Math.round(fx);
            int sy = Math.round(fy);
            int size = (i % 4 == 0) ? 2 : 1;
            int alpha = lightBg ? (48 + (i % 3) * 18) : (64 + (i % 4) * 22);
            int col = GuiUtil.alpha(lightBg ? 0xFF7DD3FC : 0xFFEFF6FF, alpha);
            ctx.fill(sx, sy, sx + size, sy + size, col);
        }
    }

    private static void renderHolidayLights(DrawContext ctx, int x, int y, int w, long nowMs, int spacing) {
        if (w < 24) return;
        double sec = nowMs / 1000.0;
        int startX = x + 10;
        int endX = x + w - 10;
        int prevX = -1;
        int prevY = 0;
        int idx = 0;
        for (int bx = startX; bx <= endX; bx += spacing) {
            int by = y + ((idx & 1) == 0 ? 3 : 5);
            if (prevX >= 0) {
                int midX = (prevX + bx) / 2;
                int midY = Math.max(prevY, by) + 1;
                GuiUtil.drawSmoothLine(ctx, prevX, prevY - 1, midX, midY - 1, 0xAA173826);
                GuiUtil.drawSmoothLine(ctx, midX, midY - 1, bx, by - 1, 0xAA173826);
            }
            int baseCol = HOLIDAY_BULB_COLORS[idx % HOLIDAY_BULB_COLORS.length];
            double pulse = 0.55 + 0.45 * Math.sin(sec * 2.5 + idx * 1.15);
            int haloA = Math.min(255, (int) Math.round(52 * pulse));
            int glowA = Math.min(255, (int) Math.round(120 * pulse));
            int coreA = Math.min(255, (int) Math.round(235 * (0.65 + 0.35 * pulse)));
            ctx.fill(bx - 1, by - 2, bx + 2, by, 0xCC1E293B);
            GuiUtil.fillCircle(ctx, bx, by + 2, 5, GuiUtil.alpha(baseCol, haloA));
            GuiUtil.fillCircle(ctx, bx, by + 2, 3, GuiUtil.alpha(baseCol, glowA));
            GuiUtil.fillCircle(ctx, bx, by + 2, 2, GuiUtil.alpha(baseCol, coreA));
            ctx.fill(bx - 1, by + 1, bx, by + 2, GuiUtil.alpha(0xFFFFFFFF, Math.min(255, (int) Math.round(160 * pulse))));
            prevX = bx;
            prevY = by;
            idx++;
        }
    }

    private void renderVanillaPrompt(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int px = l.promptX;
        int py = l.promptY;
        int pw = l.promptW;
        int ph = l.promptH;
        drawPanel(ctx, px, py, pw, ph, radius(style, 8), dark, style, accent, false);

        GuiUtil.heading(ctx, "Prefer vanilla?", px + 9, py + 7, textPrimary(dark));
        boolean xHov = GuiUtil.hover(mx, my, px + pw - 19, py + 5, 14, 14);
        GuiUtil.centeredSmall(ctx, "x", px + pw - 12, py + 7, xHov ? textPrimary(dark) : textMuted(dark));

        if (ph >= 58) {
            GuiUtil.small(ctx, GuiUtil.trim("Switch to classic menu.", pw - 18),
                    px + 9, py + 20, textMuted(dark));
        }

        int bw = (pw - 22) / 2;
        int by = py + ph - 22;
        boolean kHov = GuiUtil.hover(mx, my, px + 8, by, bw, 16);
        shadedButton(ctx, px + 8, by, bw, 16, radius(style, 5), dark,
                neutralBtnBase(dark, kHov), neutralBtnRim(dark, kHov, accent), kHov, false);
        GuiUtil.centeredSmall(ctx, "Keep LowCore", px + 8 + bw / 2, by + 4, textPrimary(dark));

        int vx = px + 14 + bw;
        boolean vHov = GuiUtil.hover(mx, my, vx, by, bw, 16);
        shadedButton(ctx, vx, by, bw, 16, radius(style, 5), dark,
                vHov ? GuiUtil.alpha(accent, 64) : neutralBtnBase(dark, false),
                neutralBtnRim(dark, vHov, accent), vHov, false);
        GuiUtil.centeredSmall(ctx, "Use vanilla", vx + bw / 2, by + 4, vHov ? textPrimary(dark) : textMuted(dark));
    }

    private void renderLeftWidgetStack(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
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
        int nameMaxW = (wx + ww - 8) - textX;
        String trimmedName = GuiUtil.trimHeading(pName, Math.max(32, nameMaxW));
        int nameY = wy + (l.compactLeft ? 5 : 6);
        GuiUtil.heading(ctx, trimmedName, textX, nameY, textPrimary(dark));

        String verStr = "v" + VersionMenuBridge.modVersion() + " · " + VersionMenuBridge.mcVersion();
        GuiUtil.small(ctx, GuiUtil.trim(verStr, Math.max(32, nameMaxW)), textX, nameY + 11, textMuted(dark));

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
        shadedButton(ctx, wx + 5, btnY, half, btnH, radius(style, 5), dark,
                neutralBtnBase(dark, oHov), neutralBtnRim(dark, oHov, accent), oHov, false);
        GuiUtil.centeredSmall(ctx, "Options...", wx + 5 + half / 2, btnY + (btnH - 7) / 2, textPrimary(dark));

        shadedButton(ctx, wx + 9 + half, btnY, half, btnH, radius(style, 5), dark,
                neutralBtnBase(dark, mHov), neutralBtnRim(dark, mHov, accent), mHov, false);
        GuiUtil.centeredSmall(ctx, "Client Menu", wx + 9 + half + half / 2, btnY + (btnH - 7) / 2,
                dark ? accent : GuiUtil.lerpColor(accent, 0xFF0F172A, 0.25f));
    }

    private void renderCharacterShowcase(DrawContext ctx, MenuLayout l, int mx, int my,
                                         boolean dark, int style, int accent, float anim, long now) {
        String pName = VersionMenuBridge.playerName();

        int maxTagW = Math.max(64, l.availCenterW - 4);
        int tagW = Math.min(maxTagW, Math.max(52, GuiUtil.smallWidth(pName) + 18));
        int tagX = l.centerMidX - tagW / 2;
        drawPanel(ctx, tagX, l.tagY, tagW, 14, 7, dark, style, accent, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(pName, tagW - 10), l.centerMidX, l.tagY + 4, textPrimary(dark));

        BufferedImage skin = SkinManager.previewFrameOrDefault(pName);
        boolean showCape = CapeManager.enabled();
        BufferedImage cape = showCape ? CapeManager.previewFrame() : null;
        int raw3d = ConfigManager.proCosmetic3d();
        int cos3d = (ConfigManager.isCosmetic3dAllowed(raw3d)
                && (ModuleManager.isEnabled("pro_cosmetics") || (!LauncherGuard.isPremium() && ConfigManager.isChristmasHatUnlocked() && raw3d == 6)))
                ? raw3d
                : 0;
        int cosCol = ConfigManager.proCosmeticColor() | 0xFF000000;

        // Upload completed background 3D frame on render thread BEFORE queuing another background render
        BufferedImage readyFrame = pending3dFrame;
        if (readyFrame != null) {
            pending3dFrame = null;
            try {
                player3dTexId = VersionTextureBackend.uploadDynamic(readyFrame, "lowcore", "textures/gui/menu_player_3d.png");
            } catch (Throwable ignored) {
                player3dTexId = null;
            }
        }

        boolean mouseMoved = Math.abs(mx - lastLookMx) > 1 || Math.abs(my - lastLookMy) > 1;
        float waveCycle = ((anim % 7.0f) + 7.0f) % 7.0f;
        boolean isWaving = waveCycle < 2.9f;
        long intervalMs = draggingChar ? 30L : (mouseMoved ? 34L : (isWaving ? 48L : 120L));
        if ((dirty3d || player3dTexId == null || (now - last3dRenderMs) >= intervalMs) && rendering3d.compareAndSet(false, true)) {
            last3dRenderMs = now;
            dirty3d = false;
            lastLookMx = mx;
            lastLookMy = my;
            final float rYaw = characterYaw;
            final float normYaw = MathHelper.wrapDegrees(rYaw);
            final boolean facingFront = Math.abs(normYaw) < 95f;
            final float playerHeadY = l.charY + l.charH * 0.22f;
            final float targetScreenYaw = MathHelper.clamp(((mx - l.centerMidX) / Math.max(80f, width * 0.30f)) * 36f, -38f, 38f);
            final float lookYaw = facingFront ? MathHelper.clamp(targetScreenYaw - normYaw, -38f, 38f) : 0f;
            // In Player3DRenderer +Y is screen-down, so negative rx tilts the face downward toward lower cursor positions.
            final float lookPitch = facingFront ? MathHelper.clamp(-((my - playerHeadY) / Math.max(60f, height * 0.34f)) * 26f, -26f, 26f) : 0f;
            final float rAnim = anim;
            final boolean slim = SkinManager.isSlim();
            OptimizationEngine.submitBackground(() -> {
                try {
                    pending3dFrame = player3d.render(
                            skin,
                            slim,
                            cape,
                            showCape,
                            cos3d,
                            cosCol,
                            rYaw,
                            lookYaw,
                            lookPitch,
                            rAnim,
                            accent,
                            true
                    );
                } catch (Throwable ignored) {
                } finally {
                    rendering3d.set(false);
                }
            });
        }

        if (player3dTexId != null) {
            GuiUtil.drawTextureScaled(ctx, player3dTexId, l.charX, l.charY, l.charW, l.charH,
                    Player3DRenderer.DEFAULT_W, Player3DRenderer.DEFAULT_H);
        }

        boolean hov = GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 16);
        shadedButton(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 16, 8, dark,
                hov ? accent : neutralBtnBase(dark, false),
                hov ? accent : neutralBtnRim(dark, false, accent),
                hov, hov);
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

    private void renderLaunchPanel(DrawContext ctx, MenuLayout l, int mx, int my, boolean dark, int style, int accent) {
        int lx = l.launchX;
        int ly = l.launchY;
        int lw = l.launchW;
        int lh = l.launchH;
        int rad = radius(style, 9);

        drawPanel(ctx, lx, ly, lw, lh, rad, dark, style, accent, false);

        // Row 1: Primary Multiplayer Browser CTA
        int ctaY = ly + 7;
        int ctaH = lh >= 94 ? 21 : 19;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 8, ctaY, lw - 16, ctaH);
        shadedButton(ctx, lx + 8, ctaY, lw - 16, ctaH, radius(style, 6), dark,
                accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), ctaHov, true);
        GuiUtil.centered(ctx, "Multiplayer",
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        // Row 2: Last Recently Played Server Insta-Join Card
        int recY = ctaY + ctaH + 5;
        int recH = lh >= 94 ? 33 : 30;
        VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
        boolean recHov = GuiUtil.hover(mx, my, lx + 8, recY, lw - 16, recH);
        shadedButton(ctx, lx + 8, recY, lw - 16, recH, radius(style, 6), dark,
                dark ? (recHov ? 0xCE172135 : 0xAC0D1320) : (recHov ? 0xEEFFFFFF : 0xCCF5F8FE),
                recHov ? accent : (dark ? 0x32FFFFFF : 0x2E0F172A),
                recHov, false);

        if (recent != null) {
            int pillW = 34;
            int pillX = lx + lw - 13 - pillW;
            int pillY = recY + (recH - 16) / 2;
            shadedButton(ctx, pillX, pillY, pillW, 16, radius(style, 4), dark,
                    recHov ? accent : GuiUtil.alpha(accent, dark ? 52 : 42),
                    recHov ? accent : GuiUtil.alpha(accent, 145),
                    recHov, recHov);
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
        shadedButton(ctx, lx + 8, botY, halfW, botH, radius(style, 5), dark,
                neutralBtnBase(dark, rHov), neutralBtnRim(dark, rHov, accent), rHov, false);
        GuiUtil.centeredSmall(ctx, "Realms", lx + 8 + halfW / 2, botY + (botH - 7) / 2, textPrimary(dark));

        shadedButton(ctx, lx + 12 + halfW, botY, halfW, botH, radius(style, 5), dark,
                qHov ? 0xD8991B1B : neutralBtnBase(dark, false),
                qHov ? 0xFFEF4444 : neutralBtnRim(dark, false, accent), qHov, false);
        GuiUtil.centeredSmall(ctx, "Quit Game", lx + 12 + halfW + halfW / 2, botY + (botH - 7) / 2,
                qHov ? 0xFFFEE2E2 : textMuted(dark));
    }

    private int measureCatRows(int startX, int maxCatX) {
        int cx = startX;
        int rows = 1;
        for (String cat : ServerDirectory.CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 12;
            if (cx + cw > maxCatX && cx > startX) {
                rows++;
                cx = startX;
            }
            cx += cw + 4;
        }
        return rows;
    }

    private BrowserLayout computeBrowserLayout(MenuLayout l) {
        int bw = Math.min(596, Math.max(296, width - 20));
        int bx = (width - bw) / 2;
        int by = l.topBarH + 8;
        int bh = Math.max(150, height - l.footerH - 8 - by);
        int pad = 10;

        int headerY = by + 8;
        int searchY = by + 30;
        int catY = by + 54;
        int catRows = measureCatRows(bx + pad, bx + bw - pad);
        int listY = catY + catRows * 18 + 3;
        int listH = Math.max(46, (by + bh - 8) - listY);

        boolean canDirect = ServerDirectory.looksLikeIp(serverSearch);
        int directW = 70;
        int searchW = canDirect ? (bw - pad * 2 - directW - 6) : (bw - pad * 2);
        return new BrowserLayout(bx, by, bw, bh, pad, headerY, searchY, searchW, directW, catY, listY, listH, canDirect);
    }

    private void drawSignalBars(DrawContext ctx, int x, int y, ServerDirectory.PingInfo ping, boolean dark, long now) {
        int barW = 2;
        int gap = 1;
        int maxH = 10;
        int bars = ServerDirectory.signalBars(ping);
        boolean pending = ping.status() == ServerDirectory.PingStatus.PENDING;
        int pulseBar = pending ? (int) ((now / 180L) % 5L) + 1 : 0;
        int activeCol;
        if (pending) {
            activeCol = 0xFFFBBF24;
        } else if (bars >= 4) {
            activeCol = 0xFF34D399;
        } else if (bars == 3) {
            activeCol = 0xFFFBBF24;
        } else if (bars == 2) {
            activeCol = 0xFFFB923C;
        } else {
            activeCol = 0xFFEF4444;
        }
        int dimCol = dark ? 0x38FFFFFF : 0x280F172A;
        for (int i = 0; i < 5; i++) {
            int bh = 3 + i * 2;
            if (bh > maxH) bh = maxH;
            int bx = x + i * (barW + gap);
            int by = y + (maxH - bh);
            boolean lit = pending ? (i + 1 == pulseBar) : (i < bars);
            ctx.fill(bx, by, bx + barW, by + bh, lit ? activeCol : dimCol);
        }
    }

    private void renderMultiplayerBrowser(DrawContext ctx, MenuLayout l, int mx, int my,
                                          boolean dark, int style, int accent, long now) {
        BrowserLayout b = computeBrowserLayout(l);
        int rad = radius(style, 10);
        drawPanel(ctx, b.bx, b.by, b.bw, b.bh, rad, dark, style, accent, false);

        List<ServerDirectory.Entry> entries = ServerDirectory.filter(selectedCategory, serverSearch, serverSort);

        // Header Row
        boolean backHov = GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, 50, 17);
        shadedButton(ctx, b.bx + b.pad, b.headerY, 50, 17, radius(style, 5), dark,
                neutralBtnBase(dark, backHov), neutralBtnRim(dark, backHov, accent), backHov, false);
        GuiUtil.centeredSmall(ctx, "< Home", b.bx + b.pad + 25, b.headerY + 5, textPrimary(dark));

        String title = "Server Browser";
        GuiUtil.heading(ctx, title, b.bx + b.pad + 58, b.headerY + 4, textPrimary(dark));
        int countX = b.bx + b.pad + 64 + GuiUtil.headingWidth(title);
        String countTxt = entries.size() + " servers";
        int countW = GuiUtil.smallWidth(countTxt) + 10;

        int vanW = 70;
        int refW = 48;
        String sortTxt = "Sort: " + serverSort.label();
        int sortW = GuiUtil.smallWidth(sortTxt) + 14;
        int vanX = b.bx + b.bw - b.pad - vanW;
        int refX = vanX - 5 - refW;
        int sortX = refX - 5 - sortW;

        if (countX + countW + 8 < sortX) {
            GuiUtil.fillRounded(ctx, countX, b.headerY + 2, countW, 13, 6, dark ? 0x26FFFFFF : 0x160F172A);
            GuiUtil.centeredSmall(ctx, countTxt, countX + countW / 2, b.headerY + 5, textMuted(dark));
        }

        boolean sortHov = GuiUtil.hover(mx, my, sortX, b.headerY, sortW, 17);
        shadedButton(ctx, sortX, b.headerY, sortW, 17, radius(style, 5), dark,
                neutralBtnBase(dark, sortHov), neutralBtnRim(dark, sortHov, accent), sortHov, false);
        GuiUtil.centeredSmall(ctx, sortTxt, sortX + sortW / 2, b.headerY + 5, textPrimary(dark));

        boolean refHov = GuiUtil.hover(mx, my, refX, b.headerY, refW, 17);
        shadedButton(ctx, refX, b.headerY, refW, 17, radius(style, 5), dark,
                neutralBtnBase(dark, refHov), neutralBtnRim(dark, refHov, accent), refHov, false);
        GuiUtil.centeredSmall(ctx, "Refresh", refX + refW / 2, b.headerY + 5, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, vanX, b.headerY, vanW, 17);
        shadedButton(ctx, vanX, b.headerY, vanW, 17, radius(style, 5), dark,
                neutralBtnBase(dark, vanHov), neutralBtnRim(dark, vanHov, accent), vanHov, false);
        GuiUtil.centeredSmall(ctx, "Vanilla List", vanX + vanW / 2, b.headerY + 5, textPrimary(dark));

        // Search + Direct IP Input Row
        int sx = b.bx + b.pad;
        boolean sHov = GuiUtil.hover(mx, my, sx, b.searchY, b.searchW, 19);
        int inputFill = dark ? (serverSearchFocused ? 0xE20F172A : 0xC4090E18) : (serverSearchFocused ? 0xFCFFFFFF : 0xEBF8FAFC);
        int inputRim = serverSearchFocused ? accent : (sHov ? GuiUtil.alpha(accent, 145) : (dark ? 0x36FFFFFF : 0x320F172A));
        GuiUtil.fillRounded(ctx, sx, b.searchY, b.searchW, 19, radius(style, 6), inputFill);
        GuiUtil.drawRoundedBorder(ctx, sx, b.searchY, b.searchW, 19, radius(style, 6), inputRim);

        int gCol = serverSearchFocused ? accent : textMuted(dark);
        GuiUtil.drawRoundedBorder(ctx, sx + 8, b.searchY + 6, 6, 6, 3, gCol);
        ctx.fill(sx + 13, b.searchY + 11, sx + 15, b.searchY + 13, gCol);

        String placeholder = "Search " + ServerDirectory.all().size() + " servers, PvP, SMP, SkyBlock, Cracked, or type an IP...";
        String display = (serverSearch.isEmpty() && !serverSearchFocused) ? placeholder : (serverSearch + (serverSearchFocused ? "_" : ""));
        GuiUtil.small(ctx, GuiUtil.trim(display, b.searchW - 32), sx + 19, b.searchY + 6,
                serverSearch.isEmpty() && !serverSearchFocused ? textMuted(dark) : textPrimary(dark));
        if (!serverSearch.isEmpty()) {
            GuiUtil.centeredSmall(ctx, "x", sx + b.searchW - 10, b.searchY + 6, textMuted(dark));
        }

        if (b.canDirect) {
            int dx = sx + b.searchW + 6;
            boolean dHov = GuiUtil.hover(mx, my, dx, b.searchY, b.directW, 19);
            shadedButton(ctx, dx, b.searchY, b.directW, 19, radius(style, 6), dark,
                    accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), dHov, true);
            GuiUtil.centeredSmall(ctx, "Direct Join", dx + b.directW / 2, b.searchY + 6, GuiUtil.contrastTextOnAccent(accent));
        }

        // Wrapped Category Filter Pills (shows all 13 categories cleanly)
        int startCatX = b.bx + b.pad;
        int maxCatX = b.bx + b.bw - b.pad;
        int cx = startCatX;
        int cy = b.catY;
        for (String cat : ServerDirectory.CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 12;
            if (cx + cw > maxCatX && cx > startCatX) {
                cy += 18;
                cx = startCatX;
            }
            boolean active = cat.equalsIgnoreCase(selectedCategory);
            boolean cHov = GuiUtil.hover(mx, my, cx, cy, cw, 15);
            shadedButton(ctx, cx, cy, cw, 15, radius(style, 6), dark,
                    active ? accent : neutralBtnBase(dark, cHov),
                    active ? accent : neutralBtnRim(dark, cHov, accent), cHov, active);
            GuiUtil.centeredSmall(ctx, cat, cx + cw / 2, cy + 4,
                    active ? GuiUtil.contrastTextOnAccent(accent) : (cHov ? textPrimary(dark) : textMuted(dark)));
            cx += cw + 4;
        }

        // Server List
        int rowW = b.bw - b.pad * 2 - 8;
        int rowH = 42;
        int gap = 5;
        int totalH = entries.size() * (rowH + gap);
        maxServerScroll = Math.max(0, totalH - b.listH);
        serverScroll = MathHelper.clamp(serverScroll, 0, maxServerScroll);

        GuiUtil.enableScissor(ctx, b.bx + b.pad - 2, b.listY, b.bx + b.bw - b.pad, b.listY + b.listH);
        if (entries.isEmpty()) {
            String msg = b.canDirect
                    ? "Press Enter or click Direct Join to connect to \"" + serverSearch.trim() + "\""
                    : "No servers match \"" + serverSearch + "\" in " + selectedCategory;
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(msg, rowW - 16), b.bx + b.bw / 2, b.listY + b.listH / 2 - 4, textMuted(dark));
        } else {
            for (int i = 0; i < entries.size(); i++) {
                ServerDirectory.Entry e = entries.get(i);
                int ry = b.listY + i * (rowH + gap) - serverScroll;
                if (ry + rowH < b.listY || ry > b.listY + b.listH) continue;

                ServerDirectory.PingInfo ping = ServerDirectory.getOrQueuePing(e.address());
                boolean rowHov = GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH);
                int rowFill = dark ? (rowHov ? 0xD8172236 : 0xBA0E1523) : (rowHov ? 0xF5FFFFFF : 0xE2F8FAFC);
                int rowRim = rowHov ? GuiUtil.alpha(accent, 190) : (dark ? 0x2AFFFFFF : 0x240F172A);
                GuiUtil.fillRounded(ctx, b.bx + b.pad, ry, rowW, rowH, radius(style, 6), rowFill);
                GuiUtil.drawRoundedBorder(ctx, b.bx + b.pad, ry, rowW, rowH, radius(style, 6), rowRim);

                // Crisp server monogram emblem tile
                int icoX = b.bx + b.pad + 7;
                int icoY = ry + 7;
                int icoS = 28;
                GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, radius(style, 6),
                        GuiUtil.alpha(e.badgeColor(), dark ? 68 : 42));
                GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, radius(style, 6),
                        GuiUtil.alpha(e.badgeColor(), 195));
                GuiUtil.centeredHeading(ctx, ServerDirectory.initials(e.name()), icoX + icoS / 2, icoY + 9,
                        dark ? GuiUtil.lerpColor(e.badgeColor(), 0xFFFFFFFF, 0.55f) : GuiUtil.lerpColor(e.badgeColor(), 0xFF0F172A, 0.45f));

                // Right-side Join & + Add buttons
                int addW = 42;
                int joinW = 38;
                int addX = b.bx + b.pad + rowW - 8 - addW;
                int joinX = addX - 5 - joinW;
                int btnY = ry + 12;
                boolean joinHov = GuiUtil.hover(mx, my, joinX, btnY, joinW, 18);
                boolean addHov = GuiUtil.hover(mx, my, addX, btnY, addW, 18);
                boolean saved = VersionMenuBridge.isServerInList(e.address());

                shadedButton(ctx, joinX, btnY, joinW, 18, radius(style, 5), dark,
                        accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), joinHov, true);
                GuiUtil.centeredSmall(ctx, "Join", joinX + joinW / 2, btnY + 5, GuiUtil.contrastTextOnAccent(accent));

                shadedButton(ctx, addX, btnY, addW, 18, radius(style, 5), dark,
                        saved ? GuiUtil.alpha(0xFF34D399, dark ? 44 : 38) : neutralBtnBase(dark, addHov),
                        saved ? 0xFF34D399 : neutralBtnRim(dark, addHov, accent), addHov, false);
                GuiUtil.centeredSmall(ctx, saved ? "Saved" : "+ Add", addX + addW / 2, btnY + 5,
                        saved ? (dark ? 0xFF6EE7B7 : 0xFF047857) : textPrimary(dark));

                // 5-bar signal icon + live player count / latency badge
                String pingLabel;
                int pingCol;
                if (ping.status() == ServerDirectory.PingStatus.ONLINE) {
                    String playersStr = ping.online() >= 0 ? String.format(Locale.ROOT, "%,d", ping.online()) : "On";
                    pingLabel = playersStr + " · " + ping.latencyMs() + "ms";
                    pingCol = ping.latencyMs() <= 80 ? 0xFF34D399 : (ping.latencyMs() <= 160 ? 0xFFFBBF24 : 0xFFFB923C);
                } else if (ping.status() == ServerDirectory.PingStatus.OFFLINE) {
                    pingLabel = "Offline";
                    pingCol = 0xFFF87171;
                } else {
                    pingLabel = "Pinging";
                    pingCol = textMuted(dark);
                }
                int barsW = 16;
                int pingW = GuiUtil.smallWidth(pingLabel) + 12 + barsW;
                int pingX = joinX - 7 - pingW;
                GuiUtil.fillRounded(ctx, pingX, ry + 13, pingW, 16, 5, dark ? 0x3A000000 : 0x16000000);
                drawSignalBars(ctx, pingX + 5, ry + 16, ping, dark, now);
                GuiUtil.small(ctx, pingLabel, pingX + 5 + barsW, ry + 17, pingCol);

                // Name + Category Pill + Version Pill + Live MOTD / Tags
                int infoX = icoX + icoS + 9;
                int catPillW = GuiUtil.smallWidth(e.category()) + 10;
                int verPillW = GuiUtil.smallWidth(e.versions()) + 8;
                int maxNameArea = Math.max(54, pingX - infoX - catPillW - 12);
                String titleTxt = GuiUtil.trimHeading(e.name(), maxNameArea);
                GuiUtil.heading(ctx, titleTxt, infoX, ry + 7, textPrimary(dark));

                int tagX = infoX + GuiUtil.headingWidth(titleTxt) + 6;
                if (tagX + catPillW <= pingX - 4) {
                    GuiUtil.fillRounded(ctx, tagX, ry + 6, catPillW, 12, 4, GuiUtil.alpha(e.badgeColor(), dark ? 54 : 36));
                    GuiUtil.drawRoundedBorder(ctx, tagX, ry + 6, catPillW, 12, 4, GuiUtil.alpha(e.badgeColor(), 150));
                    GuiUtil.centeredSmall(ctx, e.category(), tagX + catPillW / 2, ry + 8,
                            dark ? GuiUtil.lerpColor(e.badgeColor(), 0xFFFFFFFF, 0.42f) : GuiUtil.lerpColor(e.badgeColor(), 0xFF0F172A, 0.38f));
                    tagX += catPillW + 4;
                }
                if (tagX + verPillW <= pingX - 4) {
                    GuiUtil.fillRounded(ctx, tagX, ry + 6, verPillW, 12, 4, dark ? 0x22FFFFFF : 0x140F172A);
                    GuiUtil.centeredSmall(ctx, e.versions(), tagX + verPillW / 2, ry + 8, textMuted(dark));
                }

                String subLine = (ping.status() == ServerDirectory.PingStatus.ONLINE && ping.motd() != null && !ping.motd().isBlank())
                        ? ping.motd()
                        : (e.address() + " · " + e.tags());
                GuiUtil.small(ctx, GuiUtil.trim(subLine, Math.max(70, pingX - infoX - 6)), infoX, ry + 20, textMuted(dark));
                GuiUtil.small(ctx, GuiUtil.trim(e.address() + " · " + e.tags(), Math.max(70, pingX - infoX - 6)),
                        infoX, ry + 30, dark ? 0xFF6B7C96 : 0xFF64748B);
            }
        }
        GuiUtil.disableScissor(ctx);

        // Scrollbar
        if (totalH > b.listH && b.listH > 0) {
            int sbX = b.bx + b.bw - b.pad - 4;
            GuiUtil.fillRounded(ctx, sbX, b.listY, 4, b.listH, 2, dark ? 0x24FFFFFF : 0x200F172A);
            int thumbH = Math.max(20, (int) Math.round((double) b.listH * b.listH / totalH));
            int thumbY = b.listY + (int) Math.round((double) serverScroll / Math.max(1, totalH - b.listH) * (b.listH - thumbH));
            GuiUtil.fillRounded(ctx, sbX, thumbY, 4, thumbH, 2, accent);
        }
    }

    private DrawerLayout computeDrawerLayout() {
        int dw = Math.min(282, Math.max(232, width - 30));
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

    private void renderLookAndFeelDrawer(DrawContext ctx, int mx, int my, boolean dark, int style, int accent, float animProgress) {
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
            shadedButton(ctx, bx, colorsY, d.half, d.colorsH, radius(style, 5), dark,
                    active ? accent : neutralBtnBase(dark, hov),
                    active ? accent : neutralBtnRim(dark, hov, accent), hov, active);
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
        boolean plHov = GuiUtil.hover(mx, my, d.dx + d.pad, d.toggleY, d.half, d.toggleH);
        boolean wgHov = GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.toggleY, d.half, d.toggleH);
        shadedButton(ctx, d.dx + d.pad, toggleY, d.half, d.toggleH, radius(style, 5), dark,
                plOn ? GuiUtil.alpha(accent, 52) : neutralBtnBase(dark, plHov),
                plOn ? accent : neutralBtnRim(dark, plHov, accent), plHov, false);
        GuiUtil.centeredSmall(ctx, "Player: " + (plOn ? "ON" : "OFF"), d.dx + d.pad + d.half / 2, toggleY + 5, textPrimary(dark));

        shadedButton(ctx, d.dx + d.pad + d.half + 6, toggleY, d.half, d.toggleH, radius(style, 5), dark,
                wgOn ? GuiUtil.alpha(accent, 52) : neutralBtnBase(dark, wgHov),
                wgOn ? accent : neutralBtnRim(dark, wgHov, accent), wgHov, false);
        GuiUtil.centeredSmall(ctx, "Widget: " + (wgOn ? "ON" : "OFF"), d.dx + d.pad + d.half + 6 + d.half / 2, toggleY + 5, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, d.dx + d.pad, d.btnY, d.half, d.btnH);
        boolean allHov = GuiUtil.hover(mx, my, d.dx + d.pad + d.half + 6, d.btnY, d.half, d.btnH);
        shadedButton(ctx, d.dx + d.pad, btnY, d.half, d.btnH, radius(style, 5), dark,
                vanHov ? 0xD8991B1B : neutralBtnBase(dark, false),
                vanHov ? 0xFFEF4444 : neutralBtnRim(dark, false, accent), vanHov, false);
        GuiUtil.centeredSmall(ctx, "Switch to Vanilla", d.dx + d.pad + d.half / 2, btnY + 5,
                vanHov ? 0xFFFFFFFF : textPrimary(dark));

        shadedButton(ctx, d.dx + d.pad + d.half + 6, btnY, d.half, d.btnH, radius(style, 5), dark,
                accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), allHov, true);
        GuiUtil.centeredSmall(ctx, "All Settings...", d.dx + d.pad + d.half + 6 + d.half / 2, btnY + 5,
                GuiUtil.contrastTextOnAccent(accent));
    }

    private void renderFooterBar(DrawContext ctx, boolean dark) {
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
            serverSearchFocused = false;
            int gearX = width - 10 - 16;
            int brushW = 66;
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
            int rightClusterW = 100;
            int nx = Math.max(brandRight, (width - totalNavW) / 2);
            if (nx + totalNavW > width - rightClusterW) nx = brandRight;
            for (int i = 0; i < navLabels.length; i++) {
                int nw = navW[i];
                if (nx + nw > width - rightClusterW) break;
                if (GuiUtil.hover(mx, my, nx, 3, nw, 16)) {
                    switch (i) {
                        case 0 -> page = Page.HOME;
                        case 1 -> VersionMenuBridge.openSingleplayer(this);
                        case 2 -> {
                            page = (page == Page.MULTIPLAYER) ? Page.HOME : Page.MULTIPLAYER;
                            serverScroll = 0;
                        }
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
        if (page == Page.MULTIPLAYER) {
            if (clickMultiplayerBrowser(l, mx, my)) return true;
            serverSearchFocused = false;
            return super.onMouseClicked(mx, my, btn);
        }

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
                page = Page.MULTIPLAYER;
                serverScroll = 0;
                return true;
            }
            int recY = ctaY + ctaH + 5;
            int recH = l.launchH >= 94 ? 33 : 30;
            if (GuiUtil.hover(mx, my, l.launchX + 8, recY, l.launchW - 16, recH)) {
                VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
                if (recent != null) {
                    VersionMenuBridge.joinRecentServer(this, recent.name(), recent.address());
                } else {
                    page = Page.MULTIPLAYER;
                    serverScroll = 0;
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

    private boolean clickMultiplayerBrowser(MenuLayout l, double mx, double my) {
        BrowserLayout b = computeBrowserLayout(l);
        if (!GuiUtil.hover(mx, my, b.bx, b.by, b.bw, b.bh)) {
            serverSearchFocused = false;
            return false;
        }

        if (GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, 50, 17)) {
            page = Page.HOME;
            serverSearchFocused = false;
            return true;
        }

        int vanW = 70;
        int refW = 48;
        String sortTxt = "Sort: " + serverSort.label();
        int sortW = GuiUtil.smallWidth(sortTxt) + 14;
        int vanX = b.bx + b.bw - b.pad - vanW;
        int refX = vanX - 5 - refW;
        int sortX = refX - 5 - sortW;
        if (GuiUtil.hover(mx, my, sortX, b.headerY, sortW, 17)) {
            serverSort = serverSort.next();
            serverScroll = 0;
            return true;
        }
        if (GuiUtil.hover(mx, my, refX, b.headerY, refW, 17)) {
            ServerDirectory.refreshAll(ServerDirectory.filter(selectedCategory, serverSearch, serverSort));
            showBrowserToast("Refreshing server pings...");
            return true;
        }
        if (GuiUtil.hover(mx, my, vanX, b.headerY, vanW, 17)) {
            VersionMenuBridge.openMultiplayer(this);
            return true;
        }

        int sx = b.bx + b.pad;
        if (GuiUtil.hover(mx, my, sx, b.searchY, b.searchW, 19)) {
            if (!serverSearch.isEmpty() && mx >= sx + b.searchW - 18) {
                serverSearch = "";
                serverScroll = 0;
            }
            serverSearchFocused = true;
            return true;
        }
        serverSearchFocused = false;

        if (b.canDirect && GuiUtil.hover(mx, my, sx + b.searchW + 6, b.searchY, b.directW, 19)) {
            String ip = serverSearch.trim();
            VersionMenuBridge.joinServerDirect(this, ip, ip);
            return true;
        }

        int startCatX = b.bx + b.pad;
        int maxCatX = b.bx + b.bw - b.pad;
        int cx = startCatX;
        int cy = b.catY;
        for (String cat : ServerDirectory.CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 12;
            if (cx + cw > maxCatX && cx > startCatX) {
                cy += 18;
                cx = startCatX;
            }
            if (GuiUtil.hover(mx, my, cx, cy, cw, 15)) {
                selectedCategory = cat;
                serverScroll = 0;
                return true;
            }
            cx += cw + 4;
        }

        if (GuiUtil.hover(mx, my, b.bx + b.pad, b.listY, b.bw - b.pad * 2, b.listH)) {
            List<ServerDirectory.Entry> entries = ServerDirectory.filter(selectedCategory, serverSearch, serverSort);
            int rowW = b.bw - b.pad * 2 - 8;
            int rowH = 42;
            int gap = 5;
            for (int i = 0; i < entries.size(); i++) {
                int ry = b.listY + i * (rowH + gap) - serverScroll;
                if (ry + rowH < b.listY || ry > b.listY + b.listH) continue;
                if (!GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH)) continue;

                ServerDirectory.Entry e = entries.get(i);
                int addW = 42;
                int joinW = 38;
                int addX = b.bx + b.pad + rowW - 8 - addW;
                int joinX = addX - 5 - joinW;
                int btnY = ry + 12;

                if (GuiUtil.hover(mx, my, addX, btnY, addW, 18)) {
                    boolean added = VersionMenuBridge.addServerToList(e.name(), e.address());
                    showBrowserToast(added ? ("Added " + e.name() + " to Server List") : (e.name() + " is already in Server List"));
                    return true;
                }
                if (GuiUtil.hover(mx, my, joinX, btnY, joinW, 18) || GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH)) {
                    VersionMenuBridge.joinServerDirect(this, e.name(), e.address());
                    return true;
                }
            }
        }
        return true;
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
    protected boolean onMouseScrolled(double mx, double my, double vertical) {
        if (page == Page.MULTIPLAYER && !customizerOpen) {
            int delta = (int) Math.round(-vertical * 22);
            serverScroll = MathHelper.clamp(serverScroll + delta, 0, maxServerScroll);
            return true;
        }
        return super.onMouseScrolled(mx, my, vertical);
    }

    @Override
    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (page == Page.MULTIPLAYER && serverSearchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                serverSearchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) {
                if (ServerDirectory.looksLikeIp(serverSearch)) {
                    String ip = serverSearch.trim();
                    VersionMenuBridge.joinServerDirect(this, ip, ip);
                } else {
                    serverSearchFocused = false;
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !serverSearch.isEmpty()) {
                serverSearch = serverSearch.substring(0, serverSearch.length() - 1);
                serverScroll = 0;
                return true;
            }
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (customizerOpen) {
                customizerOpen = false;
                return true;
            }
            if (page == Page.MULTIPLAYER) {
                page = Page.HOME;
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            VersionMenuBridge.setScreen(ClickGuiScreen.openMods(this));
            return true;
        }
        return super.onKeyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean onCharTyped(char chr, int modifiers) {
        if (page == Page.MULTIPLAYER && serverSearchFocused && chr >= 32) {
            if (serverSearch.length() < 48) {
                serverSearch += chr;
                serverScroll = 0;
            }
            return true;
        }
        return super.onCharTyped(chr, modifiers);
    }

    private record BrowserLayout(
            int bx, int by, int bw, int bh, int pad,
            int headerY, int searchY, int searchW, int directW,
            int catY, int listY, int listH, boolean canDirect
    ) {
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
            boolean showPlayer, int availCenterW, int centerMidX, int tagY, int charX, int charY, int charW, int charH, int custBtnX, int custBtnY, int custBtnW,
            boolean compactLeft
    ) {
    }
}
