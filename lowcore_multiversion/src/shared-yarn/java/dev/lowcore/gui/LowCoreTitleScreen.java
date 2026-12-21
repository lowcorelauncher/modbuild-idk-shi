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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private final Map<String, BufferedImage> serverIconSrc = new HashMap<>();
    private final Map<String, Identifier> serverIconTex = new HashMap<>();
    private final Map<String, Boolean> savedServerCache = new HashMap<>();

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
        int topBarH = 19;
        int footerH = 12;
        int marginX = width >= 500 ? 8 : 6;

        int leftW = Math.min(162, Math.max(126, (width * 19) / 100));
        int rightW = Math.min(182, Math.max(140, (width * 21) / 100));
        if (leftW + rightW + marginX * 2 + 12 > width) {
            int maxPair = Math.max(216, width - marginX * 2 - 12);
            leftW = (maxPair * 46) / 100;
            rightW = maxPair - leftW;
        }

        boolean showPrompt = ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession;
        boolean showWidget = ConfigManager.isMainMenuShowWidget();

        int usableH = Math.max(102, height - topBarH - footerH - 8);
        boolean compactLeft = showPrompt && showWidget && usableH < 164;

        int promptH = compactLeft ? 50 : 58;
        int profileH = compactLeft ? 28 : 32;
        int perfH = compactLeft ? 16 : 18;
        int actionsH = compactLeft ? 18 : 19;
        int cardGap = 4;
        int totalWidgetH = profileH + perfH + actionsH + cardGap * 2;

        int bottomSafe = height - footerH - 5;
        int promptX = marginX;
        int promptY = topBarH + 6;

        int widgetY;
        if (showPrompt && showWidget) {
            int minWidgetY = promptY + promptH + 5;
            int naturalWidgetY = bottomSafe - totalWidgetH;
            if (naturalWidgetY < minWidgetY) {
                promptH = Math.max(48, promptH - (minWidgetY - naturalWidgetY));
                minWidgetY = promptY + promptH + 5;
            }
            widgetY = Math.max(minWidgetY, naturalWidgetY);
        } else {
            widgetY = Math.max(topBarH + 6, bottomSafe - totalWidgetH);
        }

        int launchH = height < 235 ? 78 : 86;
        int launchX = width - rightW - marginX;
        int launchY = Math.max(topBarH + 6, bottomSafe - launchH);

        int centerLeft = marginX + leftW + 8;
        int centerRight = launchX - 8;
        int availCenterW = Math.max(0, centerRight - centerLeft);
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer() && availCenterW >= 82;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 6;
            int availCenterH = Math.max(82, bottomSafe - topSafe);
            int overhead = 36;
            int maxCharH = Math.max(64, availCenterH - overhead);
            charH = Math.min(156, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
            int maxCharW = Math.min(176, availCenterW);
            if (charW > maxCharW) {
                charW = maxCharW;
                charH = Math.round(charW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
            }
            int blockH = 16 + charH + 19;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 15;
            custBtnW = Math.min(96, Math.max(76, availCenterW - 8));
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
        int barH = 19;
        int barBg = dark
                ? (style == 1 ? 0x74080D17 : (style == 2 ? 0xDC080C15 : 0xB8090E19))
                : (style == 1 ? 0x98FFFFFF : (style == 2 ? 0xF5FAFAFC : 0xDDF8FAFC));
        ctx.fill(0, 0, width, barH, barBg);
        ctx.fill(0, barH, width, barH + 1, dark ? 0x24FFFFFF : 0x200F172A);

        int lx = 8;
        GuiUtil.drawLogo(ctx, lx, 4, 12, 1.0f, accent);
        GuiUtil.heading(ctx, "LOWCORE", lx + 15, 6, textPrimary(dark));

        String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
        int totalNavW = 0;
        int[] navW = new int[navLabels.length];
        for (int i = 0; i < navLabels.length; i++) {
            navW[i] = GuiUtil.smallWidth(navLabels[i]) + 9;
            totalNavW += navW[i] + 2;
        }
        int brandRight = lx + 15 + GuiUtil.headingWidth("LOWCORE") + 10;
        int rightClusterW = 86;
        int nx = Math.max(brandRight, (width - totalNavW) / 2);
        if (nx + totalNavW > width - rightClusterW) nx = brandRight;

        for (int i = 0; i < navLabels.length; i++) {
            int nw = navW[i];
            if (nx + nw > width - rightClusterW) break;
            boolean active = (i == 0 && page == Page.HOME) || (i == 2 && page == Page.MULTIPLAYER);
            boolean hov = GuiUtil.hover(mx, my, nx, 2, nw, 15);
            if (hov || active) {
                shadedButton(ctx, nx, 2, nw, 15, radius(style, 4), dark,
                        active ? GuiUtil.alpha(accent, dark ? 52 : 42) : neutralBtnBase(dark, true),
                        active ? GuiUtil.alpha(accent, 175) : (dark ? 0x2CFFFFFF : 0x280F172A),
                        hov, active);
            }
            if (active) {
                GuiUtil.fillRounded(ctx, nx + 5, barH - 2, Math.max(6, nw - 10), 2, 1, accent);
            }
            GuiUtil.centeredSmall(ctx, navLabels[i], nx + nw / 2, 6, active || hov ? textPrimary(dark) : textMuted(dark));
            nx += nw + 2;
        }

        int gearX = width - 8 - 15;
        int brushW = 58;
        int brushX = gearX - brushW - 4;

        boolean bHov = GuiUtil.hover(mx, my, brushX, 2, brushW, 15);
        shadedButton(ctx, brushX, 2, brushW, 15, radius(style, 4), dark,
                customizerOpen ? accent : neutralBtnBase(dark, bHov),
                customizerOpen ? accent : neutralBtnRim(dark, bHov, accent),
                bHov, customizerOpen);
        GuiUtil.centeredSmall(ctx, "Look & Feel", brushX + brushW / 2, 6,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, gearX, 2, 15, 15);
        shadedButton(ctx, gearX, 2, 15, 15, 7, dark,
                neutralBtnBase(dark, gHov), neutralBtnRim(dark, gHov, accent), gHov, false);
        GuiUtil.drawModuleIcon(ctx, "settings", gearX + 2, 4, 11, gHov ? accent : textPrimary(dark));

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
        int ctaY = ly + 6;
        int ctaH = lh >= 84 ? 19 : 17;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 7, ctaY, lw - 14, ctaH);
        shadedButton(ctx, lx + 7, ctaY, lw - 14, ctaH, radius(style, 5), dark,
                accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), ctaHov, true);
        GuiUtil.centered(ctx, "Multiplayer",
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        // Row 2: Last Recently Played Server Insta-Join Card
        int recY = ctaY + ctaH + 4;
        int recH = lh >= 84 ? 30 : 27;
        VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
        boolean recHov = GuiUtil.hover(mx, my, lx + 7, recY, lw - 14, recH);
        shadedButton(ctx, lx + 7, recY, lw - 14, recH, radius(style, 5), dark,
                dark ? (recHov ? 0xCE172135 : 0xAC0D1320) : (recHov ? 0xEEFFFFFF : 0xCCF5F8FE),
                recHov ? accent : (dark ? 0x32FFFFFF : 0x2E0F172A),
                recHov, false);

        if (recent != null) {
            int pillW = 30;
            int pillX = lx + lw - 11 - pillW;
            int pillY = recY + (recH - 14) / 2;
            shadedButton(ctx, pillX, pillY, pillW, 14, radius(style, 4), dark,
                    recHov ? accent : GuiUtil.alpha(accent, dark ? 52 : 42),
                    recHov ? accent : GuiUtil.alpha(accent, 145),
                    recHov, recHov);
            GuiUtil.centeredSmall(ctx, "Join", pillX + pillW / 2, pillY + 3,
                    recHov ? GuiUtil.contrastTextOnAccent(accent) : (dark ? accent : 0xFF92400E));

            GuiUtil.fillCircle(ctx, lx + 13, recY + 9, 2, 0xFF34D399);
            int maxTxtW = pillX - (lx + 19) - 4;
            GuiUtil.heading(ctx, GuiUtil.trimHeading(recent.name(), Math.max(36, maxTxtW)),
                    lx + 19, recY + 5, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim(recent.address(), Math.max(36, maxTxtW)),
                    lx + 19, recY + (recH >= 29 ? 17 : 15), textMuted(dark));
        } else {
            GuiUtil.small(ctx, "Recent Server", lx + 12, recY + 5, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim("Join a server first", lw - 24),
                    lx + 12, recY + (recH >= 29 ? 16 : 14), textMuted(dark));
        }

        // Row 3: Realms | Quit Game
        int botY = recY + recH + 4;
        int botH = Math.max(15, ly + lh - botY - 5);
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
        for (String cat : ServerDirectory.QUICK_CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 10;
            if (cx + cw > maxCatX && cx > startX) {
                rows++;
                cx = startX;
            }
            cx += cw + 3;
        }
        return rows;
    }

    private Identifier getServerIconTexture(String address) {
        if (address == null || address.isBlank()) return null;
        String key = address.trim().toLowerCase(Locale.ROOT);
        BufferedImage img = ServerDirectory.getIcon(address);
        if (img == null) return null;
        BufferedImage prev = serverIconSrc.get(key);
        Identifier existing = serverIconTex.get(key);
        if (existing != null && prev == img) return existing;
        try {
            String safePath = "textures/gui/srv_" + Integer.toHexString(key.hashCode()) + ".png";
            Identifier id = VersionTextureBackend.uploadDynamic(img, "lowcore", safePath);
            serverIconSrc.put(key, img);
            serverIconTex.put(key, id);
            return id;
        } catch (Throwable ignored) {
            return existing;
        }
    }

    private boolean isServerSavedCached(String address) {
        if (address == null || address.isBlank()) return false;
        String key = address.trim().toLowerCase(Locale.ROOT);
        Boolean cached = savedServerCache.get(key);
        if (cached != null) return cached;
        boolean saved = VersionMenuBridge.isServerInList(address);
        savedServerCache.put(key, saved);
        return saved;
    }

    private BrowserLayout computeBrowserLayout(MenuLayout l) {
        int bw = Math.min(500, Math.max(296, width - 24));
        int bx = (width - bw) / 2;
        int by = l.topBarH + 6;
        int bh = Math.max(146, height - l.footerH - 6 - by);
        int pad = 8;

        int headerY = by + 7;
        int searchY = by + 26;
        int catY = by + 46;
        int catRows = measureCatRows(bx + pad, bx + bw - pad);
        int listY = catY + catRows * 16 + 3;
        int listH = Math.max(46, (by + bh - 7) - listY);

        boolean canDirect = ServerDirectory.looksLikeIp(serverSearch);
        int directW = 62;
        int searchW = canDirect ? (bw - pad * 2 - directW - 5) : (bw - pad * 2);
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
        boolean backHov = GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, 44, 15);
        shadedButton(ctx, b.bx + b.pad, b.headerY, 44, 15, radius(style, 4), dark,
                neutralBtnBase(dark, backHov), neutralBtnRim(dark, backHov, accent), backHov, false);
        GuiUtil.centeredSmall(ctx, "< Back", b.bx + b.pad + 22, b.headerY + 4, textPrimary(dark));

        String title = "Servers";
        GuiUtil.heading(ctx, title, b.bx + b.pad + 50, b.headerY + 3, textPrimary(dark));
        int countX = b.bx + b.pad + 55 + GuiUtil.headingWidth(title);
        String countTxt = String.valueOf(entries.size());
        int countW = GuiUtil.smallWidth(countTxt) + 8;

        int vanW = 54;
        int refW = 42;
        String sortTxt = serverSort.label();
        int sortW = GuiUtil.smallWidth(sortTxt) + 12;
        int vanX = b.bx + b.bw - b.pad - vanW;
        int refX = vanX - 4 - refW;
        int sortX = refX - 4 - sortW;

        if (countX + countW + 8 < sortX) {
            GuiUtil.fillRounded(ctx, countX, b.headerY + 2, countW, 11, 5, dark ? 0x24FFFFFF : 0x160F172A);
            GuiUtil.centeredSmall(ctx, countTxt, countX + countW / 2, b.headerY + 4, textMuted(dark));
        }

        boolean sortHov = GuiUtil.hover(mx, my, sortX, b.headerY, sortW, 15);
        shadedButton(ctx, sortX, b.headerY, sortW, 15, radius(style, 4), dark,
                neutralBtnBase(dark, sortHov), neutralBtnRim(dark, sortHov, accent), sortHov, false);
        GuiUtil.centeredSmall(ctx, sortTxt, sortX + sortW / 2, b.headerY + 4, textPrimary(dark));

        boolean refHov = GuiUtil.hover(mx, my, refX, b.headerY, refW, 15);
        shadedButton(ctx, refX, b.headerY, refW, 15, radius(style, 4), dark,
                neutralBtnBase(dark, refHov), neutralBtnRim(dark, refHov, accent), refHov, false);
        GuiUtil.centeredSmall(ctx, "Refresh", refX + refW / 2, b.headerY + 4, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, vanX, b.headerY, vanW, 15);
        shadedButton(ctx, vanX, b.headerY, vanW, 15, radius(style, 4), dark,
                neutralBtnBase(dark, vanHov), neutralBtnRim(dark, vanHov, accent), vanHov, false);
        GuiUtil.centeredSmall(ctx, "My List", vanX + vanW / 2, b.headerY + 4, textPrimary(dark));

        // Search + Direct IP Input Row
        int sx = b.bx + b.pad;
        boolean sHov = GuiUtil.hover(mx, my, sx, b.searchY, b.searchW, 16);
        int inputFill = dark ? (serverSearchFocused ? 0xE20F172A : 0xC4090E18) : (serverSearchFocused ? 0xFCFFFFFF : 0xEBF8FAFC);
        int inputRim = serverSearchFocused ? accent : (sHov ? GuiUtil.alpha(accent, 145) : (dark ? 0x34FFFFFF : 0x300F172A));
        GuiUtil.fillRounded(ctx, sx, b.searchY, b.searchW, 16, radius(style, 5), inputFill);
        GuiUtil.drawRoundedBorder(ctx, sx, b.searchY, b.searchW, 16, radius(style, 5), inputRim);

        int gCol = serverSearchFocused ? accent : textMuted(dark);
        GuiUtil.drawRoundedBorder(ctx, sx + 6, b.searchY + 5, 5, 5, 2, gCol);
        ctx.fill(sx + 10, b.searchY + 9, sx + 12, b.searchY + 11, gCol);

        String placeholder = "Search servers or enter an IP...";
        String display = (serverSearch.isEmpty() && !serverSearchFocused) ? placeholder : (serverSearch + (serverSearchFocused ? "_" : ""));
        GuiUtil.small(ctx, GuiUtil.trim(display, b.searchW - 28), sx + 16, b.searchY + 5,
                serverSearch.isEmpty() && !serverSearchFocused ? textMuted(dark) : textPrimary(dark));
        if (!serverSearch.isEmpty()) {
            GuiUtil.centeredSmall(ctx, "x", sx + b.searchW - 9, b.searchY + 5, textMuted(dark));
        }

        if (b.canDirect) {
            int dx = sx + b.searchW + 5;
            boolean dHov = GuiUtil.hover(mx, my, dx, b.searchY, b.directW, 16);
            shadedButton(ctx, dx, b.searchY, b.directW, 16, radius(style, 5), dark,
                    accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), dHov, true);
            GuiUtil.centeredSmall(ctx, "Direct Join", dx + b.directW / 2, b.searchY + 5, GuiUtil.contrastTextOnAccent(accent));
        }

        // Single-row compact Category Filter Pills (search still matches all 13 categories)
        int startCatX = b.bx + b.pad;
        int maxCatX = b.bx + b.bw - b.pad;
        int cx = startCatX;
        int cy = b.catY;
        for (String cat : ServerDirectory.QUICK_CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 10;
            if (cx + cw > maxCatX && cx > startCatX) {
                cy += 16;
                cx = startCatX;
            }
            boolean active = cat.equalsIgnoreCase(selectedCategory);
            boolean cHov = GuiUtil.hover(mx, my, cx, cy, cw, 13);
            shadedButton(ctx, cx, cy, cw, 13, radius(style, 4), dark,
                    active ? accent : neutralBtnBase(dark, cHov),
                    active ? accent : neutralBtnRim(dark, cHov, accent), cHov, active);
            GuiUtil.centeredSmall(ctx, cat, cx + cw / 2, cy + 3,
                    active ? GuiUtil.contrastTextOnAccent(accent) : (cHov ? textPrimary(dark) : textMuted(dark)));
            cx += cw + 3;
        }

        // Compact Server List
        int rowW = b.bw - b.pad * 2 - 7;
        int rowH = 30;
        int gap = 3;
        int totalH = entries.size() * (rowH + gap);
        maxServerScroll = Math.max(0, totalH - b.listH);
        serverScroll = MathHelper.clamp(serverScroll, 0, maxServerScroll);

        GuiUtil.enableScissor(ctx, b.bx + b.pad - 2, b.listY, b.bx + b.bw - b.pad, b.listY + b.listH);
        if (entries.isEmpty()) {
            String msg = b.canDirect
                    ? "Press Enter or click Direct Join for \"" + serverSearch.trim() + "\""
                    : "No servers match \"" + serverSearch + "\"";
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(msg, rowW - 14), b.bx + b.bw / 2, b.listY + b.listH / 2 - 4, textMuted(dark));
        } else {
            for (int i = 0; i < entries.size(); i++) {
                ServerDirectory.Entry e = entries.get(i);
                int ry = b.listY + i * (rowH + gap) - serverScroll;
                if (ry + rowH < b.listY || ry > b.listY + b.listH) continue;

                ServerDirectory.PingInfo ping = ServerDirectory.getOrQueuePing(e.address());
                boolean rowHov = GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH);
                int rowFill = dark ? (rowHov ? 0xD8172236 : 0xBA0E1523) : (rowHov ? 0xF5FFFFFF : 0xE2F8FAFC);
                int rowRim = rowHov ? GuiUtil.alpha(accent, 185) : (dark ? 0x24FFFFFF : 0x200F172A);
                GuiUtil.fillRounded(ctx, b.bx + b.pad, ry, rowW, rowH, radius(style, 5), rowFill);
                GuiUtil.drawRoundedBorder(ctx, b.bx + b.pad, ry, rowW, rowH, radius(style, 5), rowRim);

                // Real 22x22 Minecraft Server Favicon (monogram fallback while loading or missing)
                int icoX = b.bx + b.pad + 4;
                int icoY = ry + 4;
                int icoS = 22;
                Identifier iconTex = getServerIconTexture(e.address());
                BufferedImage iconSrc = ServerDirectory.getIcon(e.address());
                if (iconTex != null && iconSrc != null) {
                    GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 3, dark ? 0x60000000 : 0x18000000);
                    GuiUtil.drawTextureScaled(ctx, iconTex, icoX, icoY, icoS, icoS, iconSrc.getWidth(), iconSrc.getHeight());
                    GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 3, dark ? 0x2EFFFFFF : 0x240F172A);
                } else {
                    GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 4,
                            GuiUtil.alpha(e.badgeColor(), dark ? 64 : 40));
                    GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 4,
                            GuiUtil.alpha(e.badgeColor(), 175));
                    GuiUtil.centeredSmall(ctx, ServerDirectory.initials(e.name()), icoX + icoS / 2, icoY + 8,
                            dark ? GuiUtil.lerpColor(e.badgeColor(), 0xFFFFFFFF, 0.55f) : GuiUtil.lerpColor(e.badgeColor(), 0xFF0F172A, 0.45f));
                }

                // Right-side compact Join + Save icon buttons
                int addW = 16;
                int joinW = 32;
                int addX = b.bx + b.pad + rowW - 5 - addW;
                int joinX = addX - 4 - joinW;
                int btnY = ry + 7;
                boolean joinHov = GuiUtil.hover(mx, my, joinX, btnY, joinW, 15);
                boolean addHov = GuiUtil.hover(mx, my, addX, btnY, addW, 15);
                boolean saved = isServerSavedCached(e.address());

                shadedButton(ctx, joinX, btnY, joinW, 15, radius(style, 4), dark,
                        accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.25f), joinHov, true);
                GuiUtil.centeredSmall(ctx, "Join", joinX + joinW / 2, btnY + 4, GuiUtil.contrastTextOnAccent(accent));

                shadedButton(ctx, addX, btnY, addW, 15, radius(style, 4), dark,
                        saved ? GuiUtil.alpha(0xFF34D399, dark ? 44 : 38) : neutralBtnBase(dark, addHov),
                        saved ? 0xFF34D399 : neutralBtnRim(dark, addHov, accent), addHov, false);
                GuiUtil.centeredSmall(ctx, saved ? "✓" : "+", addX + addW / 2, btnY + 4,
                        saved ? (dark ? 0xFF6EE7B7 : 0xFF047857) : textPrimary(dark));

                // Compact live players / ping & signal bars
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
                    pingLabel = "...";
                    pingCol = textMuted(dark);
                }
                int barsW = 15;
                int pingW = GuiUtil.smallWidth(pingLabel) + 4 + barsW;
                int pingX = joinX - 7 - pingW;
                drawSignalBars(ctx, pingX, ry + 10, ping, dark, now);
                GuiUtil.small(ctx, pingLabel, pingX + barsW + 2, ry + 11, pingCol);

                // Clean 2-line server info (Name + subtle category | live MOTD or IP)
                int infoX = icoX + icoS + 7;
                int maxInfoW = Math.max(54, pingX - infoX - 8);
                String catSuffix = e.category();
                int catW = GuiUtil.smallWidth(catSuffix) + 6;
                String titleTxt = GuiUtil.trimHeading(e.name(), Math.max(36, maxInfoW - catW));
                GuiUtil.heading(ctx, titleTxt, infoX, ry + 5, textPrimary(dark));

                int tagX = infoX + GuiUtil.headingWidth(titleTxt) + 5;
                if (tagX + catW <= pingX - 4) {
                    GuiUtil.small(ctx, catSuffix, tagX, ry + 6,
                            dark ? GuiUtil.lerpColor(e.badgeColor(), 0xFFFFFFFF, 0.35f) : GuiUtil.lerpColor(e.badgeColor(), 0xFF0F172A, 0.35f));
                }

                String subLine = (ping.status() == ServerDirectory.PingStatus.ONLINE && ping.motd() != null && !ping.motd().isBlank())
                        ? ping.motd()
                        : e.address();
                GuiUtil.small(ctx, GuiUtil.trim(subLine, maxInfoW), infoX, ry + 17, textMuted(dark));
            }
        }
        GuiUtil.disableScissor(ctx);

        // Scrollbar
        if (totalH > b.listH && b.listH > 0) {
            int sbX = b.bx + b.bw - b.pad - 3;
            GuiUtil.fillRounded(ctx, sbX, b.listY, 3, b.listH, 1, dark ? 0x24FFFFFF : 0x200F172A);
            int thumbH = Math.max(18, (int) Math.round((double) b.listH * b.listH / totalH));
            int thumbY = b.listY + (int) Math.round((double) serverScroll / Math.max(1, totalH - b.listH) * (b.listH - thumbH));
            GuiUtil.fillRounded(ctx, sbX, thumbY, 3, thumbH, 1, accent);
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

        if (my <= 20) {
            serverSearchFocused = false;
            int gearX = width - 8 - 15;
            int brushW = 58;
            int brushX = gearX - brushW - 4;
            if (GuiUtil.hover(mx, my, gearX, 2, 15, 15)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, brushX, 2, brushW, 15)) {
                customizerOpen = !customizerOpen;
                return true;
            }

            String[] navLabels = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};
            int totalNavW = 0;
            int[] navW = new int[navLabels.length];
            for (int i = 0; i < navLabels.length; i++) {
                navW[i] = GuiUtil.smallWidth(navLabels[i]) + 9;
                totalNavW += navW[i] + 2;
            }
            int brandRight = 8 + 15 + GuiUtil.headingWidth("LOWCORE") + 10;
            int rightClusterW = 86;
            int nx = Math.max(brandRight, (width - totalNavW) / 2);
            if (nx + totalNavW > width - rightClusterW) nx = brandRight;
            for (int i = 0; i < navLabels.length; i++) {
                int nw = navW[i];
                if (nx + nw > width - rightClusterW) break;
                if (GuiUtil.hover(mx, my, nx, 2, nw, 15)) {
                    switch (i) {
                        case 0 -> page = Page.HOME;
                        case 1 -> VersionMenuBridge.openSingleplayer(this);
                        case 2 -> {
                            page = (page == Page.MULTIPLAYER) ? Page.HOME : Page.MULTIPLAYER;
                            serverScroll = 0;
                            if (page == Page.MULTIPLAYER) savedServerCache.clear();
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
            int ctaY = l.launchY + 6;
            int ctaH = l.launchH >= 84 ? 19 : 17;
            if (GuiUtil.hover(mx, my, l.launchX + 7, ctaY, l.launchW - 14, ctaH)) {
                page = Page.MULTIPLAYER;
                serverScroll = 0;
                savedServerCache.clear();
                return true;
            }
            int recY = ctaY + ctaH + 4;
            int recH = l.launchH >= 84 ? 30 : 27;
            if (GuiUtil.hover(mx, my, l.launchX + 7, recY, l.launchW - 14, recH)) {
                VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
                if (recent != null) {
                    VersionMenuBridge.joinRecentServer(this, recent.name(), recent.address());
                } else {
                    page = Page.MULTIPLAYER;
                    serverScroll = 0;
                    savedServerCache.clear();
                }
                return true;
            }
            int botY = recY + recH + 4;
            int botH = Math.max(15, l.launchY + l.launchH - botY - 5);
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

        if (GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, 44, 15)) {
            page = Page.HOME;
            serverSearchFocused = false;
            return true;
        }

        int vanW = 54;
        int refW = 42;
        String sortTxt = serverSort.label();
        int sortW = GuiUtil.smallWidth(sortTxt) + 12;
        int vanX = b.bx + b.bw - b.pad - vanW;
        int refX = vanX - 4 - refW;
        int sortX = refX - 4 - sortW;
        if (GuiUtil.hover(mx, my, sortX, b.headerY, sortW, 15)) {
            serverSort = serverSort.next();
            serverScroll = 0;
            return true;
        }
        if (GuiUtil.hover(mx, my, refX, b.headerY, refW, 15)) {
            ServerDirectory.refreshAll(ServerDirectory.filter(selectedCategory, serverSearch, serverSort));
            showBrowserToast("Refreshing server pings...");
            return true;
        }
        if (GuiUtil.hover(mx, my, vanX, b.headerY, vanW, 15)) {
            VersionMenuBridge.openMultiplayer(this);
            return true;
        }

        int sx = b.bx + b.pad;
        if (GuiUtil.hover(mx, my, sx, b.searchY, b.searchW, 16)) {
            if (!serverSearch.isEmpty() && mx >= sx + b.searchW - 16) {
                serverSearch = "";
                serverScroll = 0;
            }
            serverSearchFocused = true;
            return true;
        }
        serverSearchFocused = false;

        if (b.canDirect && GuiUtil.hover(mx, my, sx + b.searchW + 5, b.searchY, b.directW, 16)) {
            String ip = serverSearch.trim();
            VersionMenuBridge.joinServerDirect(this, ip, ip);
            return true;
        }

        int startCatX = b.bx + b.pad;
        int maxCatX = b.bx + b.bw - b.pad;
        int cx = startCatX;
        int cy = b.catY;
        for (String cat : ServerDirectory.QUICK_CATEGORIES) {
            int cw = GuiUtil.smallWidth(cat) + 10;
            if (cx + cw > maxCatX && cx > startCatX) {
                cy += 16;
                cx = startCatX;
            }
            if (GuiUtil.hover(mx, my, cx, cy, cw, 13)) {
                selectedCategory = cat;
                serverScroll = 0;
                return true;
            }
            cx += cw + 3;
        }

        if (GuiUtil.hover(mx, my, b.bx + b.pad, b.listY, b.bw - b.pad * 2, b.listH)) {
            List<ServerDirectory.Entry> entries = ServerDirectory.filter(selectedCategory, serverSearch, serverSort);
            int rowW = b.bw - b.pad * 2 - 7;
            int rowH = 30;
            int gap = 3;
            for (int i = 0; i < entries.size(); i++) {
                int ry = b.listY + i * (rowH + gap) - serverScroll;
                if (ry + rowH < b.listY || ry > b.listY + b.listH) continue;
                if (!GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH)) continue;

                ServerDirectory.Entry e = entries.get(i);
                int addW = 16;
                int joinW = 32;
                int addX = b.bx + b.pad + rowW - 5 - addW;
                int joinX = addX - 4 - joinW;
                int btnY = ry + 7;

                if (GuiUtil.hover(mx, my, addX, btnY, addW, 15)) {
                    boolean added = VersionMenuBridge.addServerToList(e.name(), e.address());
                    savedServerCache.put(e.address().trim().toLowerCase(Locale.ROOT), true);
                    showBrowserToast(added ? ("Added " + e.name() + " to Server List") : (e.name() + " is already in Server List"));
                    return true;
                }
                if (GuiUtil.hover(mx, my, joinX, btnY, joinW, 15) || GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH)) {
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
