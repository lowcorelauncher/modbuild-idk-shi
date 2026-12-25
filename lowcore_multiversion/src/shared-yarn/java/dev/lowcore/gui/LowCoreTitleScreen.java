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
import net.minecraft.client.MinecraftClient;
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
    private final Player3DRenderer player3d = new Player3DRenderer(Player3DRenderer.MENU_W, Player3DRenderer.MENU_H, false);

    private Page page = Page.HOME;
    private boolean customizerOpen = false;
    private float characterYaw = 18.0f;
    private boolean draggingChar = false;
    private boolean mouseHeld = false;
    private double lastDragX;
    private boolean dirty3d = true;
    private long lastFrameNs = 0L;
    private float drawerAnim = 0.0f;

    private long last3dRenderMs = 0L;
    private int lastLookMx = Integer.MIN_VALUE;
    private int lastLookMy = Integer.MIN_VALUE;
    private boolean hasLast3dRender = false;
    private float last3dYaw = Float.NaN;
    private float last3dLookYaw = Float.NaN;
    private float last3dLookPitch = Float.NaN;
    private BufferedImage last3dSkin;
    private BufferedImage last3dCape;
    private boolean last3dShowCape;
    private int last3dCos3d;
    private int last3dCosCol;
    private int last3dAccent;
    private boolean last3dSlim;
    private int last3dAnimBucket = Integer.MIN_VALUE;
    private final AtomicBoolean rendering3d = new AtomicBoolean(false);
    private volatile BufferedImage pending3dFrame;
    private Identifier player3dTexId;

    private BufferedImage lastHeadSkinRef;
    private Identifier headAvatarTexId;

    // Cached holiday bulb glow sprite & geometry (avoids ~1,900 fill calls/frame on Christmas theme)
    private static Identifier holidayBulbTexId;
    private static boolean holidayBulbTexTried = false;
    private static int[] holidayBulbX = new int[0];
    private static int[] holidayBulbY = new int[0];
    private static int holidayCacheX = Integer.MIN_VALUE;
    private static int holidayCacheY = Integer.MIN_VALUE;
    private static int holidayCacheW = Integer.MIN_VALUE;
    private static int holidayCacheSpacing = Integer.MIN_VALUE;

    // Cached formatted strings & metrics
    private static final String FOOTER_RIGHT = "Copyright Mojang AB. Not affiliated with Mojang.";
    private String cachedMcVer;
    private String cachedModVer;
    private String cachedVerLine = "";
    private String cachedFooterLeft = "";
    private int cachedFooterLeftW = -1;
    private int cachedFooterRightW = -1;
    private int cachedFpsVal = Integer.MIN_VALUE;
    private String cachedFpsText = "";
    private int cachedModsVal = Integer.MIN_VALUE;
    private String cachedModsText = "";
    private int cachedModsTextW = 0;

    // Cached layouts
    private MenuLayout cachedLayout;
    private int cachedLayoutVw = -1;
    private int cachedLayoutVh = -1;
    private boolean cachedLayoutPrompt;
    private boolean cachedLayoutWidget;
    private boolean cachedLayoutPlayer;
    private TopNavMetrics cachedTopNav;
    private int cachedTopNavVw = -1;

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
    private boolean browserInitialPinged = false;
    private boolean recentInitialPinged = false;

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

    private float computeUiScale() {
        MinecraftClient mc = MinecraftClient.getInstance();
        double mcScale = (mc != null && mc.getWindow() != null)
                ? Math.max(1.0, mc.getWindow().getScaleFactor()) : 1.0;
        float pref = ConfigManager.menuScale();
        if (pref > 0.05f && Math.abs(pref - 1.0f) > 0.04f) {
            return MathHelper.clamp(pref, 0.50f, 1.85f);
        }
        double fbH = Math.max(240.0, height * mcScale);
        double targetPhysical = fbH >= 1900.0 ? 4.15 : (fbH >= 640.0 ? 3.00 : 1.80);
        float rel = (float) Math.min(1.50, targetPhysical / mcScale);
        float maxByW = (float) (width / 460.0);
        float maxByH = (float) (height / 245.0);
        float maxFit = Math.max(0.50f, Math.min(maxByW, maxByH));
        if (rel > maxFit) rel = maxFit;
        if (Math.abs(rel - 1.0f) < 0.04f) rel = 1.0f;
        return MathHelper.clamp(rel, 0.50f, 1.50f);
    }

    private int virtualW(float uiScale) {
        return Math.max(320, Math.round(width / uiScale));
    }

    private int virtualH(float uiScale) {
        return Math.max(200, Math.round(height / uiScale));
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

        renderWorldPanorama(ctx, delta);

        float uiScale = computeUiScale();
        int vw = virtualW(uiScale);
        int vh = virtualH(uiScale);
        int vmx = Math.round(mx / uiScale);
        int vmy = Math.round(my / uiScale);

        GuiUtil.push(ctx);
        GuiUtil.scale(ctx, uiScale, uiScale);

        renderBackdropOverlay(ctx, vw, vh, dark, style, accent);

        MenuLayout l = computeLayout(vw, vh);
        renderTopNav(ctx, vw, vmx, vmy, dark, style, accent);

        if (page == Page.MULTIPLAYER) {
            renderMultiplayerBrowser(ctx, l, vw, vh, vmx, vmy, dark, style, accent, now);
        } else {
            if (l.showPrompt) {
                renderVanillaPrompt(ctx, l, vmx, vmy, dark, style, accent);
            }
            if (l.showWidget) {
                renderLeftWidgetStack(ctx, l, vmx, vmy, dark, style, accent);
            }
            if (l.showPlayer) {
                renderCharacterShowcase(ctx, l, vw, vh, vmx, vmy, dark, style, accent, anim, now);
            }
            renderLaunchPanel(ctx, l, vmx, vmy, dark, style, accent);
        }

        if (customizerOpen || drawerAnim > 0.02f) {
            renderLookAndFeelDrawer(ctx, vw, vh, vmx, vmy, dark, style, accent, drawerAnim);
        }

        if (!browserToast.isEmpty() && now < browserToastUntilMs) {
            int tw = GuiUtil.smallWidth(browserToast) + 20;
            int tx = (vw - tw) / 2;
            int ty = vh - l.footerH - 24;
            drawPanel(ctx, tx, ty, tw, 17, 6, dark, style, accent, true);
            GuiUtil.centeredSmall(ctx, browserToast, vw / 2, ty + 5, textPrimary(dark));
        }

        renderFooterBar(ctx, vw, vh, dark);
        GuiUtil.pop(ctx);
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

    private MenuLayout computeLayout(int vw, int vh) {
        boolean showPrompt = ConfigManager.isMainMenuShowPrompt() && !promptDismissedSession;
        boolean showWidget = ConfigManager.isMainMenuShowWidget();
        boolean wantPlayer = ConfigManager.isMainMenuShowPlayer();
        if (cachedLayout != null
                && cachedLayoutVw == vw
                && cachedLayoutVh == vh
                && cachedLayoutPrompt == showPrompt
                && cachedLayoutWidget == showWidget
                && cachedLayoutPlayer == wantPlayer) {
            return cachedLayout;
        }

        int topBarH = 20;
        int footerH = 12;
        int maxGroupW = 680;
        int baseMargin = vw >= 560 ? Math.min(58, Math.max(24, (vw * 7) / 100))
                : (vw >= 460 ? Math.max(16, (vw * 4) / 100) : 10);
        int marginX = (vw - baseMargin * 2 > maxGroupW) ? (vw - maxGroupW) / 2 : baseMargin;

        int leftW = Math.min(192, Math.max(156, (vw * 21) / 100));
        int rightW = Math.min(208, Math.max(166, (vw * 22) / 100));
        if (leftW + rightW + marginX * 2 + 16 > vw) {
            int maxPair = Math.max(220, vw - marginX * 2 - 16);
            leftW = (maxPair * 47) / 100;
            rightW = maxPair - leftW;
        }

        int usableH = Math.max(102, vh - topBarH - footerH - 12);
        boolean compactLeft = showPrompt && showWidget && usableH < 168;

        int promptH = compactLeft ? 50 : 58;
        int profileH = compactLeft ? 28 : 32;
        int perfH = compactLeft ? 16 : 18;
        int actionsH = compactLeft ? 19 : 20;
        int cardGap = 4;
        int totalWidgetH = profileH + perfH + actionsH + cardGap * 2;

        int bottomPad = vh >= 280 ? Math.min(26, Math.max(12, vh / 18)) : 8;
        int bottomSafe = vh - footerH - bottomPad;
        int promptX = marginX;
        int promptY = topBarH + 8;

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
            widgetY = Math.max(topBarH + 8, bottomSafe - totalWidgetH);
        }

        int launchH = vh < 235 ? 82 : 90;
        int launchX = vw - rightW - marginX;
        int launchY = Math.max(topBarH + 8, bottomSafe - launchH);

        int centerLeft = marginX + leftW + 10;
        int centerRight = launchX - 10;
        int availCenterW = Math.max(0, centerRight - centerLeft);
        boolean showPlayer = wantPlayer && availCenterW >= 86;

        int charW = 0, charH = 0, charX = 0, charY = 0;
        int tagY = 0, custBtnW = 0, custBtnX = 0, custBtnY = 0;
        int centerMidX = centerLeft + availCenterW / 2;

        if (showPlayer) {
            int topSafe = topBarH + 8;
            int availCenterH = Math.max(82, bottomSafe - topSafe);
            int overhead = 38;
            int maxCharH = Math.max(64, availCenterH - overhead);
            charH = Math.min(182, maxCharH);
            charW = Math.round(charH * (Player3DRenderer.MENU_W / (float) Player3DRenderer.MENU_H));
            int maxCharW = Math.min(198, availCenterW);
            if (charW > maxCharW) {
                charW = maxCharW;
                charH = Math.round(charW * (Player3DRenderer.MENU_H / (float) Player3DRenderer.MENU_W));
            }
            int blockH = 16 + charH + 20;
            int blockTop = topSafe + Math.max(0, (availCenterH - blockH) / 2);
            tagY = blockTop;
            charX = centerMidX - charW / 2;
            charY = blockTop + 15;
            int neededCustW = GuiUtil.smallWidth("Customize Look") + 16;
            custBtnW = Math.min(Math.max(86, availCenterW - 6), Math.max(92, neededCustW));
            custBtnX = centerMidX - custBtnW / 2;
            custBtnY = charY + charH + 3;
        }

        MenuLayout layout = new MenuLayout(
                topBarH, footerH, marginX,
                showPrompt, promptX, promptY, leftW, promptH,
                showWidget, marginX, widgetY, leftW, profileH, perfH, actionsH, cardGap, totalWidgetH,
                launchX, launchY, rightW, launchH,
                showPlayer, availCenterW, centerMidX, tagY, charX, charY, charW, charH, custBtnX, custBtnY, custBtnW,
                compactLeft
        );
        cachedLayout = layout;
        cachedLayoutVw = vw;
        cachedLayoutVh = vh;
        cachedLayoutPrompt = showPrompt;
        cachedLayoutWidget = showWidget;
        cachedLayoutPlayer = wantPlayer;
        return layout;
    }

    private void renderBackdropOverlay(DrawContext ctx, int vw, int vh, boolean dark, int style, int accent) {
        if (dark) {
            int scrim = style == 1 ? 0x1E060A13 : (style == 2 ? 0x46060A12 : 0x30060A13);
            ctx.fill(0, 0, vw, vh, scrim);
            // Very light scrim only — no heavy drop shadow behind top bar or labels
            ctx.fillGradient(0, 0, vw, Math.min(40, vh / 5), 0x14050810, 0x00000000);
            ctx.fillGradient(0, Math.max(0, vh - Math.min(60, vh / 3)), vw, vh, 0x00000000, 0x38050810);
        } else {
            int scrim = style == 1 ? 0x12FFFFFF : (style == 2 ? 0x2CFFFFFF : 0x1EFFFFFF);
            ctx.fill(0, 0, vw, vh, scrim);
            ctx.fillGradient(0, 0, vw, Math.min(36, vh / 5), 0x14FFFFFF, 0x00FFFFFF);
            ctx.fillGradient(0, Math.max(0, vh - Math.min(54, vh / 3)), vw, vh, 0x00FFFFFF, 0x1CFFFFFF);
        }

        int glow = GuiUtil.alpha(accent, dark ? 12 : 8);
        if (((glow >>> 24) & 0xFF) > 0) {
            ctx.fillGradient(0, Math.max(0, vh - 48), vw, vh, 0x00000000, glow);
        }
        if (Theme.shouldUseChristmasLogo(ModuleManager.theme().id)) {
            renderHolidaySnow(ctx, vw, vh, (System.currentTimeMillis() - openedAtMs) / 1000.0f, !dark);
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
        if (style == 1 && w > r * 2 + 4 && h >= 18) {
            int spec = dark ? 0x26FFFFFF : 0x88FFFFFF;
            ctx.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, spec);
        }
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, cardRim(dark, style, accent, active));
    }

    /**
     * Crisp anti-aliased rounded button with hover tonal shift and subtle pressed feedback.
     */
    private void shadedButton(DrawContext ctx, int x, int y, int w, int h, int rad, boolean dark,
                              int baseFill, int rimCol, boolean hovered, boolean isAccent) {
        int r = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        boolean pressed = hovered && mouseHeld;
        int fill;
        if (pressed) {
            fill = GuiUtil.lerpColor(baseFill, 0xFF000000, isAccent ? 0.16f : (dark ? 0.18f : 0.10f));
        } else if (hovered) {
            fill = GuiUtil.lerpColor(baseFill, 0xFFFFFFFF, isAccent ? 0.12f : (dark ? 0.10f : 0.18f));
        } else {
            fill = baseFill;
        }
        GuiUtil.fillRounded(ctx, x, y, w, h, r, fill);
        if (isAccent && h >= 19 && w > r * 2 + 6 && !pressed) {
            ctx.fill(x + r + 1, y + 1, x + w - r - 1, y + 2, 0x26FFFFFF);
        }
        int effRim = pressed ? GuiUtil.lerpColor(rimCol, 0xFFFFFFFF, dark ? 0.16f : 0.0f) : rimCol;
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, effRim);
    }

    private int neutralBtnBase(boolean dark, boolean hovered) {
        if (dark) return hovered ? 0xD024324B : 0xB4182236;
        return hovered ? 0xF5FFFFFF : 0xDDEFF3F8;
    }

    private int neutralBtnRim(boolean dark, boolean hovered, int accent) {
        if (hovered) return GuiUtil.alpha(accent, dark ? 200 : 180);
        return dark ? 0x30FFFFFF : 0x2A0F172A;
    }

    private static final String[] NAV_LABELS = {"Play", "Singleplayer", "Multiplayer", "Wardrobe", "Replays", "Mods"};

    private TopNavMetrics computeTopNav(int vw) {
        if (cachedTopNav != null && cachedTopNavVw == vw) {
            return cachedTopNav;
        }
        int barH = 20;
        int gearSize = 15;
        int gearX = vw - 8 - gearSize;
        String brushLabel = "Look & Feel";
        int brushW = Math.max(58, GuiUtil.smallWidth(brushLabel) + 12);
        int brushX = gearX - brushW - 4;
        int rightEdge = brushX - 8;

        int[] navW = new int[NAV_LABELS.length];
        int totalNavW = 0;
        for (int i = 0; i < NAV_LABELS.length; i++) {
            navW[i] = GuiUtil.smallWidth(NAV_LABELS[i]) + 12;
            totalNavW += navW[i] + 2;
        }
        int brandRight = 8 + 15 + GuiUtil.headingWidth("LOWCORE") + 10;
        int nx = Math.max(brandRight, (vw - totalNavW) / 2);
        if (nx + totalNavW > rightEdge) nx = brandRight;
        TopNavMetrics metrics = new TopNavMetrics(barH, gearX, gearSize, brushX, brushW, brushLabel, nx, rightEdge, navW);
        cachedTopNav = metrics;
        cachedTopNavVw = vw;
        return metrics;
    }

    private void renderTopNav(DrawContext ctx, int vw, int mx, int my, boolean dark, int style, int accent) {
        TopNavMetrics nav = computeTopNav(vw);
        int barBg = dark
                ? (style == 1 ? 0x72080D17 : (style == 2 ? 0xDA080C15 : 0xB4090E19))
                : (style == 1 ? 0x98FFFFFF : (style == 2 ? 0xF5FAFAFC : 0xDDF8FAFC));
        ctx.fill(0, 0, vw, nav.barH, barBg);
        ctx.fill(0, nav.barH, vw, nav.barH + 1, dark ? 0x1EFFFFFF : 0x1A0F172A);

        int lx = 8;
        GuiUtil.drawLogo(ctx, lx, 4, 12, 1.0f, accent);
        GuiUtil.heading(ctx, "LOWCORE", lx + 15, 6, textPrimary(dark));

        int nx = nav.navStartX;
        for (int i = 0; i < NAV_LABELS.length; i++) {
            int nw = nav.navW[i];
            if (nx + nw > nav.rightEdge) break;
            boolean active = (i == 0 && page == Page.HOME) || (i == 2 && page == Page.MULTIPLAYER);
            boolean hov = GuiUtil.hover(mx, my, nx, 2, nw, 16);
            if (hov || active) {
                shadedButton(ctx, nx, 2, nw, 16, radius(style, 5), dark,
                        active ? GuiUtil.alpha(accent, dark ? 48 : 38) : neutralBtnBase(dark, true),
                        active ? GuiUtil.alpha(accent, 170) : (dark ? 0x26FFFFFF : 0x240F172A),
                        hov, active);
            }
            if (active) {
                GuiUtil.fillRounded(ctx, nx + 5, nav.barH - 2, Math.max(6, nw - 10), 2, 1, accent);
            }
            GuiUtil.centeredSmall(ctx, NAV_LABELS[i], nx + nw / 2, 6, active || hov ? textPrimary(dark) : textMuted(dark));
            nx += nw + 2;
        }

        boolean bHov = GuiUtil.hover(mx, my, nav.brushX, 2, nav.brushW, 16);
        shadedButton(ctx, nav.brushX, 2, nav.brushW, 16, radius(style, 5), dark,
                customizerOpen ? accent : neutralBtnBase(dark, bHov),
                customizerOpen ? accent : neutralBtnRim(dark, bHov, accent),
                bHov, customizerOpen);
        GuiUtil.centeredSmall(ctx, nav.brushLabel, nav.brushX + nav.brushW / 2, 6,
                customizerOpen ? GuiUtil.contrastTextOnAccent(accent) : textPrimary(dark));

        boolean gHov = GuiUtil.hover(mx, my, nav.gearX, 2, nav.gearSize, 16);
        shadedButton(ctx, nav.gearX, 2, nav.gearSize, 16, 7, dark,
                neutralBtnBase(dark, gHov), neutralBtnRim(dark, gHov, accent), gHov, false);
        GuiUtil.drawModuleIcon(ctx, "settings", nav.gearX + 2, 4, 11, gHov ? accent : textPrimary(dark));

        if (Theme.shouldUseChristmasLogo(ModuleManager.theme().id)) {
            renderHolidayLights(ctx, 0, nav.barH + 1, vw, System.currentTimeMillis(), 24);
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

    private static Identifier ensureHolidayBulbTexture() {
        if (holidayBulbTexId != null || holidayBulbTexTried) {
            return holidayBulbTexId;
        }
        holidayBulbTexTried = true;
        try {
            int size = 24;
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            double center = (size - 1) * 0.5;
            for (int py = 0; py < size; py++) {
                double dy = (py - center) / center;
                for (int px = 0; px < size; px++) {
                    double dx = (px - center) / center;
                    double dist = Math.sqrt(dx * dx + dy * dy);
                    if (dist >= 1.0) continue;
                    double halo = Math.pow(Math.max(0.0, 1.0 - dist), 2.1) * 0.42;
                    double mid = Math.pow(Math.max(0.0, 1.0 - dist / 0.58), 1.55) * 0.65;
                    double core = Math.max(0.0, 1.0 - dist / 0.30);
                    double a = Math.min(1.0, halo + mid + core);
                    int ai = Math.max(0, Math.min(255, (int) Math.round(a * 255.0)));
                    img.setRGB(px, py, (ai << 24) | 0x00FFFFFF);
                }
            }
            holidayBulbTexId = VersionTextureBackend.uploadBuffered(img, "lowcore", "textures/gui/holiday_bulb_glow.png");
        } catch (Throwable ignored) {
            holidayBulbTexId = null;
        }
        return holidayBulbTexId;
    }

    private static void ensureHolidayBulbPositions(int x, int y, int w, int spacing) {
        if (holidayCacheX == x && holidayCacheY == y && holidayCacheW == w && holidayCacheSpacing == spacing) {
            return;
        }
        holidayCacheX = x;
        holidayCacheY = y;
        holidayCacheW = w;
        holidayCacheSpacing = spacing;
        int startX = x + 10;
        int endX = x + w - 10;
        int step = Math.max(8, spacing);
        int count = endX >= startX ? ((endX - startX) / step) + 1 : 0;
        holidayBulbX = new int[count];
        holidayBulbY = new int[count];
        for (int i = 0; i < count; i++) {
            holidayBulbX[i] = startX + i * step;
            holidayBulbY[i] = y + ((i & 1) == 0 ? 3 : 5);
        }
    }

    private static void renderHolidayLights(DrawContext ctx, int x, int y, int w, long nowMs, int spacing) {
        if (w < 24) return;
        ensureHolidayBulbPositions(x, y, w, spacing);
        int count = holidayBulbX.length;
        if (count == 0) return;

        // Lightweight horizontal cord segments instead of per-pixel smooth lines
        for (int i = 1; i < count; i++) {
            int px = holidayBulbX[i - 1];
            int py = holidayBulbY[i - 1] - 1;
            int bx = holidayBulbX[i];
            int by = holidayBulbY[i] - 1;
            int midX = (px + bx) >> 1;
            int sagY = Math.max(py, by) + 1;
            ctx.fill(px, py, midX, py + 1, 0xAA173826);
            ctx.fill(midX - 1, sagY, bx, sagY + 1, 0xAA173826);
        }

        Identifier bulbTex = ensureHolidayBulbTexture();
        double sec = nowMs / 1000.0;
        for (int i = 0; i < count; i++) {
            int bx = holidayBulbX[i];
            int by = holidayBulbY[i];
            int baseCol = HOLIDAY_BULB_COLORS[i % HOLIDAY_BULB_COLORS.length];
            double pulse = 0.55 + 0.45 * Math.sin(sec * 2.5 + i * 1.15);
            int glowA = Math.min(255, (int) Math.round(220 * pulse));
            ctx.fill(bx - 1, by - 2, bx + 2, by, 0xCC1E293B);
            if (bulbTex != null) {
                GuiUtil.drawTextureRegionTinted(ctx, bulbTex, bx - 6, by - 4, 12, 12,
                        0.0f, 0.0f, 24, 24, 24, 24, GuiUtil.alpha(baseCol, glowA));
            } else {
                GuiUtil.fillCircle(ctx, bx, by + 2, 3, GuiUtil.alpha(baseCol, glowA));
            }
            ctx.fill(bx - 1, by + 1, bx, by + 2, GuiUtil.alpha(0xFFFFFFFF, Math.min(255, (int) Math.round(165 * pulse))));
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
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Keep LowCore", Math.max(24, bw - 8)), px + 8 + bw / 2, by + 4, textPrimary(dark));

        int vx = px + 14 + bw;
        boolean vHov = GuiUtil.hover(mx, my, vx, by, bw, 16);
        shadedButton(ctx, vx, by, bw, 16, radius(style, 5), dark,
                vHov ? GuiUtil.alpha(accent, 64) : neutralBtnBase(dark, false),
                neutralBtnRim(dark, vHov, accent), vHov, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Use vanilla", Math.max(24, bw - 8)), vx + bw / 2, by + 4, vHov ? textPrimary(dark) : textMuted(dark));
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

        ensureVersionStrings();
        GuiUtil.small(ctx, GuiUtil.trim(cachedVerLine, Math.max(32, nameMaxW)), textX, nameY + 11, textMuted(dark));

        int y2 = wy + l.profileH + l.cardGap;
        drawPanel(ctx, wx, y2, ww, l.perfH, rad, dark, style, accent, false);
        int fps = measuredFps > 0 ? measuredFps : VersionMenuBridge.fps();
        if (fps != cachedFpsVal) {
            cachedFpsVal = fps;
            cachedFpsText = fps + " FPS";
        }
        int modCount = VersionMenuBridge.installedModCount();
        if (modCount != cachedModsVal) {
            cachedModsVal = modCount;
            cachedModsText = modCount + " Mods";
            cachedModsTextW = GuiUtil.smallWidth(cachedModsText);
        }
        int midY2 = y2 + (l.perfH - 7) / 2;
        GuiUtil.fillCircle(ctx, wx + 11, y2 + l.perfH / 2, 2, 0xFF34D399);
        GuiUtil.small(ctx, cachedFpsText, wx + 17, midY2, textPrimary(dark));
        GuiUtil.small(ctx, cachedModsText, wx + ww - 8 - cachedModsTextW, midY2, textMuted(dark));

        int y3 = y2 + l.perfH + l.cardGap;
        drawPanel(ctx, wx, y3, ww, l.actionsH, rad, dark, style, accent, false);
        int half = (ww - 14) / 2;
        int btnH = l.actionsH - 6;
        int btnY = y3 + 3;
        boolean oHov = GuiUtil.hover(mx, my, wx + 5, btnY, half, btnH);
        boolean mHov = GuiUtil.hover(mx, my, wx + 9 + half, btnY, half, btnH);
        shadedButton(ctx, wx + 5, btnY, half, btnH, radius(style, 5), dark,
                neutralBtnBase(dark, oHov), neutralBtnRim(dark, oHov, accent), oHov, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Options...", Math.max(24, half - 8)), wx + 5 + half / 2, btnY + (btnH - 7) / 2, textPrimary(dark));

        shadedButton(ctx, wx + 9 + half, btnY, half, btnH, radius(style, 5), dark,
                neutralBtnBase(dark, mHov), neutralBtnRim(dark, mHov, accent), mHov, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Client Menu", Math.max(24, half - 8)), wx + 9 + half + half / 2, btnY + (btnH - 7) / 2,
                dark ? accent : GuiUtil.lerpColor(accent, 0xFF0F172A, 0.25f));
    }

    private void renderCharacterShowcase(DrawContext ctx, MenuLayout l, int vw, int vh, int mx, int my,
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
        final float rYaw = characterYaw;
        final float normYaw = MathHelper.wrapDegrees(rYaw);
        final boolean facingFront = Math.abs(normYaw) < 95f;
        final float playerHeadY = l.charY + l.charH * 0.22f;
        final float targetScreenYaw = MathHelper.clamp(((mx - l.centerMidX) / Math.max(80f, vw * 0.30f)) * 36f, -38f, 38f);
        final float lookYaw = facingFront ? MathHelper.clamp(targetScreenYaw - normYaw, -38f, 38f) : 0f;
        // In Player3DRenderer +Y is screen-down, so negative rx tilts the face downward toward lower cursor positions.
        final float lookPitch = facingFront ? MathHelper.clamp(-((my - playerHeadY) / Math.max(60f, vh * 0.34f)) * 26f, -26f, 26f) : 0f;
        final boolean slim = SkinManager.isSlim();
        final int animBucket = isWaving ? Math.round(anim * 15.0f) : Math.round(anim * 4.0f);

        boolean sameAssets = hasLast3dRender
                && skin == last3dSkin
                && cape == last3dCape
                && showCape == last3dShowCape
                && cos3d == last3dCos3d
                && cosCol == last3dCosCol
                && accent == last3dAccent
                && slim == last3dSlim;
        boolean samePose = hasLast3dRender
                && !draggingChar
                && !mouseMoved
                && animBucket == last3dAnimBucket
                && Math.abs(rYaw - last3dYaw) < 0.05f
                && Math.abs(lookYaw - last3dLookYaw) < 0.1f
                && Math.abs(lookPitch - last3dLookPitch) < 0.1f;

        long intervalMs = draggingChar ? 33L : (mouseMoved ? 45L : (isWaving ? 66L : 250L));
        boolean needsRender = dirty3d || player3dTexId == null || !sameAssets || (!samePose && (now - last3dRenderMs) >= intervalMs);
        if (needsRender && rendering3d.compareAndSet(false, true)) {
            last3dRenderMs = now;
            dirty3d = false;
            lastLookMx = mx;
            lastLookMy = my;
            hasLast3dRender = true;
            last3dYaw = rYaw;
            last3dLookYaw = lookYaw;
            last3dLookPitch = lookPitch;
            last3dSkin = skin;
            last3dCape = cape;
            last3dShowCape = showCape;
            last3dCos3d = cos3d;
            last3dCosCol = cosCol;
            last3dAccent = accent;
            last3dSlim = slim;
            last3dAnimBucket = animBucket;
            final float rAnim = anim;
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
                    Player3DRenderer.MENU_W, Player3DRenderer.MENU_H);
        }

        boolean hov = GuiUtil.hover(mx, my, l.custBtnX, l.custBtnY, l.custBtnW, 16);
        shadedButton(ctx, l.custBtnX, l.custBtnY, l.custBtnW, 16, 8, dark,
                hov ? accent : neutralBtnBase(dark, false),
                hov ? accent : neutralBtnRim(dark, false, accent),
                hov, hov);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Customize Look", Math.max(40, l.custBtnW - 8)), l.centerMidX, l.custBtnY + 4,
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
        int ctaH = lh >= 86 ? 20 : 18;
        boolean ctaHov = GuiUtil.hover(mx, my, lx + 7, ctaY, lw - 14, ctaH);
        shadedButton(ctx, lx + 7, ctaY, lw - 14, ctaH, radius(style, 5), dark,
                accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.22f), ctaHov, true);
        GuiUtil.centered(ctx, GuiUtil.trim("Multiplayer", Math.max(48, lw - 24)),
                lx + lw / 2, ctaY + (ctaH - 8) / 2, GuiUtil.contrastTextOnAccent(accent));

        // Row 2: Last Recently Played Server Insta-Join Card with Server Icon
        int recY = ctaY + ctaH + 4;
        int recH = lh >= 86 ? 32 : 28;
        VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
        boolean recHov = GuiUtil.hover(mx, my, lx + 7, recY, lw - 14, recH);
        shadedButton(ctx, lx + 7, recY, lw - 14, recH, radius(style, 5), dark,
                dark ? (recHov ? 0xCE172135 : 0xAC0D1320) : (recHov ? 0xEEFFFFFF : 0xCCF5F8FE),
                recHov ? accent : (dark ? 0x2EFFFFFF : 0x280F172A),
                recHov, false);

        if (recent != null) {
            // Non-blocking background ping once on init so real server favicon is cached without per-frame spam
            if (!recentInitialPinged) {
                recentInitialPinged = true;
                ServerDirectory.getOrQueuePing(recent.address());
            } else {
                ServerDirectory.getPingCached(recent.address());
            }
            int pillW = Math.max(30, GuiUtil.smallWidth("Join") + 12);
            int pillX = lx + lw - 11 - pillW;
            int pillY = recY + (recH - 15) / 2;
            shadedButton(ctx, pillX, pillY, pillW, 15, radius(style, 4), dark,
                    recHov ? accent : GuiUtil.alpha(accent, dark ? 48 : 38),
                    recHov ? accent : GuiUtil.alpha(accent, 145),
                    recHov, recHov);
            GuiUtil.centeredSmall(ctx, "Join", pillX + pillW / 2, pillY + 4,
                    recHov ? GuiUtil.contrastTextOnAccent(accent) : (dark ? accent : 0xFF92400E));

            int icoS = Math.min(20, recH - 8);
            int icoX = lx + 11;
            int icoY = recY + (recH - icoS) / 2;
            Identifier iconTex = getServerIconTexture(recent.address());
            BufferedImage iconSrc = ServerDirectory.getIcon(recent.address());
            if (iconTex != null && iconSrc != null) {
                GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 4, dark ? 0x55000000 : 0x16000000);
                GuiUtil.drawTextureScaled(ctx, iconTex, icoX, icoY, icoS, icoS, iconSrc.getWidth(), iconSrc.getHeight());
                GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 4, dark ? 0x30FFFFFF : 0x240F172A);
            } else {
                GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 4, GuiUtil.alpha(accent, dark ? 52 : 34));
                GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 4, GuiUtil.alpha(accent, 155));
                GuiUtil.centeredSmall(ctx, ServerDirectory.initials(recent.name()), icoX + icoS / 2, icoY + (icoS - 7) / 2,
                        dark ? GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.55f) : GuiUtil.lerpColor(accent, 0xFF0F172A, 0.45f));
            }

            int txtX = icoX + icoS + 6;
            int maxTxtW = Math.max(28, pillX - txtX - 5);
            GuiUtil.heading(ctx, GuiUtil.trimHeading(recent.name(), maxTxtW),
                    txtX, recY + (recH >= 31 ? 6 : 5), textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim(recent.address(), maxTxtW),
                    txtX, recY + (recH >= 31 ? 18 : 16), textMuted(dark));
        } else {
            int icoS = Math.min(20, recH - 8);
            int icoX = lx + 11;
            int icoY = recY + (recH - icoS) / 2;
            GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 4, dark ? 0x28FFFFFF : 0x180F172A);
            GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 4, dark ? 0x34FFFFFF : 0x240F172A);
            GuiUtil.centeredSmall(ctx, "MC", icoX + icoS / 2, icoY + (icoS - 7) / 2, textMuted(dark));
            int txtX = icoX + icoS + 6;
            int maxTxtW = Math.max(40, (lx + lw - 12) - txtX);
            GuiUtil.small(ctx, GuiUtil.trim("Recent Server", maxTxtW), txtX, recY + 6, textPrimary(dark));
            GuiUtil.small(ctx, GuiUtil.trim("Join a server first", maxTxtW),
                    txtX, recY + (recH >= 31 ? 18 : 16), textMuted(dark));
        }

        // Row 3: Realms | Quit Game
        int botY = recY + recH + 4;
        int botH = Math.max(16, ly + lh - botY - 5);
        int halfW = (lw - 20) / 2;
        boolean rHov = GuiUtil.hover(mx, my, lx + 8, botY, halfW, botH);
        boolean qHov = GuiUtil.hover(mx, my, lx + 12 + halfW, botY, halfW, botH);
        shadedButton(ctx, lx + 8, botY, halfW, botH, radius(style, 5), dark,
                neutralBtnBase(dark, rHov), neutralBtnRim(dark, rHov, accent), rHov, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Realms", Math.max(24, halfW - 8)), lx + 8 + halfW / 2, botY + (botH - 7) / 2, textPrimary(dark));

        shadedButton(ctx, lx + 12 + halfW, botY, halfW, botH, radius(style, 5), dark,
                qHov ? 0xD8991B1B : neutralBtnBase(dark, false),
                qHov ? 0xFFEF4444 : neutralBtnRim(dark, false, accent), qHov, false);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Quit Game", Math.max(24, halfW - 8)), lx + 12 + halfW + halfW / 2, botY + (botH - 7) / 2,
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

    private BrowserLayout computeBrowserLayout(MenuLayout l, int vw, int vh) {
        int bw = Math.min(540, Math.max(296, vw - 24));
        int bx = (vw - bw) / 2;
        int by = l.topBarH + 6;
        int bh = Math.max(146, vh - l.footerH - 6 - by);
        int pad = 8;

        int headerY = by + 7;
        int searchY = by + 27;
        int catY = by + 47;
        int catRows = measureCatRows(bx + pad, bx + bw - pad);
        int listY = catY + catRows * 16 + 3;
        int listH = Math.max(46, (by + bh - 7) - listY);

        boolean canDirect = ServerDirectory.looksLikeIp(serverSearch);
        int directW = Math.max(62, GuiUtil.smallWidth("Direct Join") + 12);
        int searchW = canDirect ? (bw - pad * 2 - directW - 5) : (bw - pad * 2);
        return new BrowserLayout(bx, by, bw, bh, pad, headerY, searchY, searchW, directW, catY, listY, listH, canDirect);
    }

    private BrowserHeaderMetrics computeBrowserHeader(BrowserLayout b) {
        String backTxt = "< Back";
        String vanTxt = "My List";
        String refTxt = "Refresh";
        String sortTxt = serverSort.label();
        int backW = Math.max(44, GuiUtil.smallWidth(backTxt) + 12);
        int vanW = Math.max(48, GuiUtil.smallWidth(vanTxt) + 12);
        int refW = Math.max(42, GuiUtil.smallWidth(refTxt) + 12);
        int sortW = Math.max(46, GuiUtil.smallWidth(sortTxt) + 14);
        int vanX = b.bx + b.bw - b.pad - vanW;
        int refX = vanX - 4 - refW;
        int sortX = refX - 4 - sortW;
        return new BrowserHeaderMetrics(backW, backTxt, sortX, sortW, sortTxt, refX, refW, refTxt, vanX, vanW, vanTxt);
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

    private void renderMultiplayerBrowser(DrawContext ctx, MenuLayout l, int vw, int vh, int mx, int my,
                                          boolean dark, int style, int accent, long now) {
        BrowserLayout b = computeBrowserLayout(l, vw, vh);
        BrowserHeaderMetrics h = computeBrowserHeader(b);
        int rad = radius(style, 10);
        drawPanel(ctx, b.bx, b.by, b.bw, b.bh, rad, dark, style, accent, false);

        List<ServerDirectory.Entry> entries = ServerDirectory.filter(selectedCategory, serverSearch, serverSort);
        if (!browserInitialPinged) {
            browserInitialPinged = true;
            ServerDirectory.queueMissingPings(entries);
        }

        // Header Row (dynamically sized to prevent clipping)
        boolean backHov = GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, h.backW, 16);
        shadedButton(ctx, b.bx + b.pad, b.headerY, h.backW, 16, radius(style, 5), dark,
                neutralBtnBase(dark, backHov), neutralBtnRim(dark, backHov, accent), backHov, false);
        GuiUtil.centeredSmall(ctx, h.backTxt, b.bx + b.pad + h.backW / 2, b.headerY + 4, textPrimary(dark));

        String title = "Servers";
        int titleX = b.bx + b.pad + h.backW + 6;
        if (titleX + GuiUtil.headingWidth(title) + 6 < h.sortX) {
            GuiUtil.heading(ctx, title, titleX, b.headerY + 4, textPrimary(dark));
        }
        int countX = titleX + GuiUtil.headingWidth(title) + 5;
        String countTxt = String.valueOf(entries.size());
        int countW = GuiUtil.smallWidth(countTxt) + 8;

        if (countX + countW + 8 < h.sortX) {
            GuiUtil.fillRounded(ctx, countX, b.headerY + 2, countW, 12, 6, dark ? 0x24FFFFFF : 0x160F172A);
            GuiUtil.centeredSmall(ctx, countTxt, countX + countW / 2, b.headerY + 4, textMuted(dark));
        }

        boolean sortHov = GuiUtil.hover(mx, my, h.sortX, b.headerY, h.sortW, 16);
        shadedButton(ctx, h.sortX, b.headerY, h.sortW, 16, radius(style, 5), dark,
                neutralBtnBase(dark, sortHov), neutralBtnRim(dark, sortHov, accent), sortHov, false);
        GuiUtil.centeredSmall(ctx, h.sortTxt, h.sortX + h.sortW / 2, b.headerY + 4, textPrimary(dark));

        boolean refHov = GuiUtil.hover(mx, my, h.refX, b.headerY, h.refW, 16);
        shadedButton(ctx, h.refX, b.headerY, h.refW, 16, radius(style, 5), dark,
                neutralBtnBase(dark, refHov), neutralBtnRim(dark, refHov, accent), refHov, false);
        GuiUtil.centeredSmall(ctx, h.refTxt, h.refX + h.refW / 2, b.headerY + 4, textPrimary(dark));

        boolean vanHov = GuiUtil.hover(mx, my, h.vanX, b.headerY, h.vanW, 16);
        shadedButton(ctx, h.vanX, b.headerY, h.vanW, 16, radius(style, 5), dark,
                neutralBtnBase(dark, vanHov), neutralBtnRim(dark, vanHov, accent), vanHov, false);
        GuiUtil.centeredSmall(ctx, h.vanTxt, h.vanX + h.vanW / 2, b.headerY + 4, textPrimary(dark));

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

                ServerDirectory.PingInfo ping = ServerDirectory.getPingCached(e.address());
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
                int joinW = Math.max(32, GuiUtil.smallWidth("Join") + 12);
                int addX = b.bx + b.pad + rowW - 5 - addW;
                int joinX = addX - 4 - joinW;
                int btnY = ry + 7;
                boolean joinHov = GuiUtil.hover(mx, my, joinX, btnY, joinW, 16);
                boolean addHov = GuiUtil.hover(mx, my, addX, btnY, addW, 16);
                boolean saved = isServerSavedCached(e.address());

                shadedButton(ctx, joinX, btnY, joinW, 16, radius(style, 5), dark,
                        accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.22f), joinHov, true);
                GuiUtil.centeredSmall(ctx, "Join", joinX + joinW / 2, btnY + 4, GuiUtil.contrastTextOnAccent(accent));

                shadedButton(ctx, addX, btnY, addW, 16, radius(style, 5), dark,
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

    private DrawerLayout computeDrawerLayout(int vw, int vh) {
        int dw = Math.min(296, Math.max(248, vw - 28));
        boolean compact = vh < 232;
        int pad = 10;
        int cw = dw - pad * 2;
        int half = (cw - 6) / 2;
        int headerH = compact ? 22 : 30;
        int colorsH = 18;
        int sCardW = (cw - 10) / 3;
        int sCardH = compact ? 22 : 42;
        int toggleH = 18;
        int btnH = 18;

        int dh = headerH + 9 + colorsH + 6 + 9 + sCardH + 6 + toggleH + 5 + btnH + 9;
        int dx = (vw - dw) / 2;
        int dy = Math.max(26, Math.min(vh - dh - 14, (vh - dh) / 2));

        int colorsY = dy + headerH + 9;
        int styleY = colorsY + colorsH + 15;
        int toggleY = styleY + sCardH + 6;
        int btnY = toggleY + toggleH + 5;
        return new DrawerLayout(dx, dy, dw, dh, pad, cw, half, sCardW, sCardH, colorsY, styleY, toggleY, btnY, colorsH, toggleH, btnH, compact);
    }

    private void renderLookAndFeelDrawer(DrawContext ctx, int vw, int vh, int mx, int my, boolean dark, int style, int accent, float animProgress) {
        float ease = animProgress * (2.0f - animProgress);
        int scrimAlpha = Math.round((dark ? 132 : 90) * ease);
        ctx.fill(0, 0, vw, vh, (scrimAlpha << 24) | (dark ? 0x040812 : 0x0F172A));

        DrawerLayout d = computeDrawerLayout(vw, vh);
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
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("Switch to Vanilla", Math.max(40, d.half - 8)), d.dx + d.pad + d.half / 2, btnY + 5,
                vanHov ? 0xFFFFFFFF : textPrimary(dark));

        shadedButton(ctx, d.dx + d.pad + d.half + 6, btnY, d.half, d.btnH, radius(style, 5), dark,
                accent, GuiUtil.lerpColor(accent, 0xFFFFFFFF, 0.22f), allHov, true);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim("All Settings...", Math.max(40, d.half - 8)), d.dx + d.pad + d.half + 6 + d.half / 2, btnY + 5,
                GuiUtil.contrastTextOnAccent(accent));
    }

    private void ensureVersionStrings() {
        String mcVer = VersionMenuBridge.mcVersion();
        String modVer = VersionMenuBridge.modVersion();
        if (cachedFooterLeftW < 0 || !mcVer.equals(cachedMcVer) || !modVer.equals(cachedModVer)) {
            cachedMcVer = mcVer;
            cachedModVer = modVer;
            cachedVerLine = "v" + modVer + " · " + mcVer;
            cachedFooterLeft = "LOWCORE · Minecraft " + mcVer + " · v" + modVer;
            cachedFooterLeftW = GuiUtil.smallWidth(cachedFooterLeft);
        }
        if (cachedFooterRightW < 0) {
            cachedFooterRightW = GuiUtil.smallWidth(FOOTER_RIGHT);
        }
    }

    private void renderFooterBar(DrawContext ctx, int vw, int vh, boolean dark) {
        ensureVersionStrings();
        GuiUtil.small(ctx, cachedFooterLeft, 12, vh - 10, textMuted(dark));
        if (cachedFooterLeftW + cachedFooterRightW + 32 <= vw) {
            GuiUtil.small(ctx, FOOTER_RIGHT, vw - 12 - cachedFooterRightW, vh - 10, GuiUtil.alpha(textMuted(dark), 185));
        }
    }

    @Override
    protected boolean onMouseClicked(double rawMx, double rawMy, int btn) {
        if (btn == 0) mouseHeld = true;
        float uiScale = computeUiScale();
        int vw = virtualW(uiScale);
        int vh = virtualH(uiScale);
        double mx = rawMx / uiScale;
        double my = rawMy / uiScale;

        if (customizerOpen) {
            DrawerLayout d = computeDrawerLayout(vw, vh);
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

        TopNavMetrics nav = computeTopNav(vw);
        if (my <= nav.barH + 1) {
            serverSearchFocused = false;
            if (GuiUtil.hover(mx, my, nav.gearX, 2, nav.gearSize, 16)) {
                VersionMenuBridge.setScreen(ClickGuiScreen.openSettings(this));
                return true;
            }
            if (GuiUtil.hover(mx, my, nav.brushX, 2, nav.brushW, 16)) {
                customizerOpen = !customizerOpen;
                return true;
            }

            int nx = nav.navStartX;
            for (int i = 0; i < NAV_LABELS.length; i++) {
                int nw = nav.navW[i];
                if (nx + nw > nav.rightEdge) break;
                if (GuiUtil.hover(mx, my, nx, 2, nw, 16)) {
                    switch (i) {
                        case 0 -> page = Page.HOME;
                        case 1 -> VersionMenuBridge.openSingleplayer(this);
                        case 2 -> {
                            page = (page == Page.MULTIPLAYER) ? Page.HOME : Page.MULTIPLAYER;
                            serverScroll = 0;
                            if (page == Page.MULTIPLAYER) {
                                savedServerCache.clear();
                                browserInitialPinged = false;
                            }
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

        MenuLayout l = computeLayout(vw, vh);
        if (page == Page.MULTIPLAYER) {
            if (clickMultiplayerBrowser(l, vw, vh, mx, my)) return true;
            serverSearchFocused = false;
            return super.onMouseClicked(rawMx, rawMy, btn);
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
            int ctaH = l.launchH >= 86 ? 20 : 18;
            if (GuiUtil.hover(mx, my, l.launchX + 7, ctaY, l.launchW - 14, ctaH)) {
                page = Page.MULTIPLAYER;
                serverScroll = 0;
                savedServerCache.clear();
                browserInitialPinged = false;
                return true;
            }
            int recY = ctaY + ctaH + 4;
            int recH = l.launchH >= 86 ? 32 : 28;
            if (GuiUtil.hover(mx, my, l.launchX + 7, recY, l.launchW - 14, recH)) {
                VersionMenuBridge.RecentServer recent = VersionMenuBridge.recentServer();
                if (recent != null) {
                    VersionMenuBridge.joinRecentServer(this, recent.name(), recent.address());
                } else {
                    page = Page.MULTIPLAYER;
                    serverScroll = 0;
                    savedServerCache.clear();
                    browserInitialPinged = false;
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

        return super.onMouseClicked(rawMx, rawMy, btn);
    }

    private boolean clickMultiplayerBrowser(MenuLayout l, int vw, int vh, double mx, double my) {
        BrowserLayout b = computeBrowserLayout(l, vw, vh);
        BrowserHeaderMetrics h = computeBrowserHeader(b);
        if (!GuiUtil.hover(mx, my, b.bx, b.by, b.bw, b.bh)) {
            serverSearchFocused = false;
            return false;
        }

        if (GuiUtil.hover(mx, my, b.bx + b.pad, b.headerY, h.backW, 16)) {
            page = Page.HOME;
            serverSearchFocused = false;
            return true;
        }

        if (GuiUtil.hover(mx, my, h.sortX, b.headerY, h.sortW, 16)) {
            serverSort = serverSort.next();
            serverScroll = 0;
            return true;
        }
        if (GuiUtil.hover(mx, my, h.refX, b.headerY, h.refW, 16)) {
            ServerDirectory.refreshAll(ServerDirectory.filter(selectedCategory, serverSearch, serverSort));
            showBrowserToast("Refreshing server pings...");
            return true;
        }
        if (GuiUtil.hover(mx, my, h.vanX, b.headerY, h.vanW, 16)) {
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
                int joinW = Math.max(32, GuiUtil.smallWidth("Join") + 12);
                int addX = b.bx + b.pad + rowW - 5 - addW;
                int joinX = addX - 4 - joinW;
                int btnY = ry + 7;

                if (GuiUtil.hover(mx, my, addX, btnY, addW, 16)) {
                    boolean added = VersionMenuBridge.addServerToList(e.name(), e.address());
                    savedServerCache.put(e.address().trim().toLowerCase(Locale.ROOT), true);
                    showBrowserToast(added ? ("Added " + e.name() + " to Server List") : (e.name() + " is already in Server List"));
                    return true;
                }
                if (GuiUtil.hover(mx, my, joinX, btnY, joinW, 16) || GuiUtil.hover(mx, my, b.bx + b.pad, ry, rowW, rowH)) {
                    VersionMenuBridge.joinServerDirect(this, e.name(), e.address());
                    return true;
                }
            }
        }
        return true;
    }

    @Override
    protected boolean onMouseDragged(double rawMx, double rawMy, int btn, double dx, double dy) {
        if (draggingChar) {
            double mx = rawMx / computeUiScale();
            float ny = characterYaw + (float) (mx - lastDragX) * 1.15f;
            if (ny > 180.0f) ny -= 360.0f;
            if (ny < -180.0f) ny += 360.0f;
            characterYaw = ny;
            lastDragX = mx;
            dirty3d = true;
            return true;
        }
        return super.onMouseDragged(rawMx, rawMy, btn, dx, dy);
    }

    @Override
    protected boolean onMouseReleased(double mx, double my, int btn) {
        mouseHeld = false;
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

    private record TopNavMetrics(
            int barH, int gearX, int gearSize, int brushX, int brushW, String brushLabel,
            int navStartX, int rightEdge, int[] navW
    ) {
    }

    private record BrowserHeaderMetrics(
            int backW, String backTxt,
            int sortX, int sortW, String sortTxt,
            int refX, int refW, String refTxt,
            int vanX, int vanW, String vanTxt
    ) {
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
