package dev.lowcore.gui;

import dev.lowcore.client.VersionCosmeticBridge;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.Category;
import dev.lowcore.core.ClientState;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Modules;
import dev.lowcore.core.OptimizationEngine;
import dev.lowcore.core.ServerDirectory;
import dev.lowcore.core.Setting;
import dev.lowcore.core.Theme;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.CosmeticPresetManager;
import dev.lowcore.cosmetic.Player3DRenderer;
import dev.lowcore.cosmetic.SkinManager;
import dev.lowcore.replay.ReplayEngine;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class ClickGuiScreen extends LowCoreScreen {
    private enum Tab {
        ALL("All"),
        HUD("HUD"),
        COMBAT("PvP"),
        VISUALS("Visuals"),
        PERFORMANCE("Optimize"),
        UTILITY("Utility"),
        SERVERS("Servers"),
        REPLAYS("Replays"),
        COSMETICS("Cosmetics"),
        THEMES("Themes"),
        SETTINGS("Settings");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private record QuickPill(String label, boolean active, boolean isHudBg, Setting setting) {
    }

    private record DockItem(String label, Tab tab, boolean isHudBtn) {
    }

    private static Tab activeTab = Tab.ALL;
    private static String searchQuery = "";
    private static Module selectedModule;
    private static boolean inspectorOpen = false;
    private static int cosmeticSubTab = 0; // 0 = Capes, 1 = Skins, 2 = 3D & FX

    private boolean hudEditor;
    private boolean showGrid = true;
    private boolean snapToGrid = true;
    private boolean showDisabledHud = false;

    private final Screen returnParent;
    private int gridScroll;
    private int inspectorScroll;
    private int themeScroll;
    private int replayScroll;
    private int settingsScroll;
    private int serversScroll;
    private int maxGridScroll;
    private int maxInspectorScroll;
    private int maxThemeScroll;
    private int maxReplayScroll;
    private int maxSettingsScroll;
    private int maxServersScroll;
    private String selectedServerCategory = "All";
    private ServerDirectory.SortMode serverSort = ServerDirectory.SortMode.FEATURED;
    private List<ReplayEngine.ReplaySummary> cachedReplayClips = List.of();
    private long lastReplayScanMs = 0L;

    private boolean searchFocused;
    private Module bindingModule;
    private Setting editingTextSetting;
    private Setting draggingSlider;
    private int sliderDragX;
    private int sliderDragW;

    private int bindingMacroIdx = -1;
    private int editingMacroIdx = -1;

    private Setting pickerSetting;
    private int pickerX;
    private int pickerY;
    private float pickerHue;
    private float pickerSat;
    private float pickerVal;
    private int pickerAlpha = 255;
    private String pickerHex = "";
    private boolean pickerHexFocused;
    private int pickerDragMode;

    private Module draggingHud;
    private Module selectedHud;
    private int dragStartMouseX;
    private int dragStartMouseY;
    private int dragStartOffsetX;
    private int dragStartOffsetY;

    private BufferedImage lastPreviewRef;
    private Identifier previewTexId;

    private final Player3DRenderer wardrobePlayer3d = new Player3DRenderer(Player3DRenderer.MENU_W, Player3DRenderer.MENU_H, false);
    private float wardrobeYaw = 152f;
    private int lastWardrobeSubTab = -1;
    private boolean draggingWardrobeChar;
    private double wardrobeLastDragX;
    private BufferedImage wardrobe3dFrame;
    private volatile BufferedImage pendingWardrobeFrame;
    private final AtomicBoolean wardrobeRendering3d = new AtomicBoolean(false);
    private Identifier wardrobe3dTex;
    private long wardrobeLastRenderMs;
    private boolean wardrobeDirty3d = true;
    private long wardrobeFxFlashUntilMs;
    private boolean presetNameModalOpen;
    private String presetNameInput = "";
    private boolean presetSaveIncludeSkin = true;
    private boolean presetSaveIncludeCape = true;
    private boolean hasLastWardrobe3d;
    private BufferedImage lastWardrobeSkin;
    private BufferedImage lastWardrobeCape;
    private boolean lastWardrobeShowCape;
    private int lastWardrobeAcc = -1;
    private int lastWardrobeAccCol;
    private int lastWardrobeAccent;
    private boolean lastWardrobeSlim;
    private float lastWardrobeYaw;
    private float lastWardrobeLookYaw;
    private float lastWardrobeLookPitch;
    private int lastWardrobeAnimBucket = -1;

    private long openedAtMs = System.currentTimeMillis();
    private long lastFrameMs = System.currentTimeMillis();
    private float dockPillX = -1f;
    private float dockPillW = 0f;
    private List<String> pendingTooltip;
    private String toastMsg = "";
    private long toastUntil;

    private String cachedStatsText = "";
    private int cachedStatsFps = -1;
    private int cachedStatsEnabled = -1;
    private int cachedStatsTotal = -1;
    private long lastStatsUpdateMs;

    private static Identifier holidayBulbTexId;
    private static boolean holidayBulbTexTried;
    private static int holidayCacheX = Integer.MIN_VALUE;
    private static int holidayCacheY = Integer.MIN_VALUE;
    private static int holidayCacheW = -1;
    private static int holidayCacheSpacing = -1;
    private static int[] holidayBulbX = new int[0];
    private static int[] holidayBulbY = new int[0];

    private final Map<String, BufferedImage> serverIconSrc = new HashMap<>();
    private final Map<String, Identifier> serverIconTex = new HashMap<>();
    private final Map<String, Boolean> savedServerCache = new HashMap<>();
    private List<ServerDirectory.Entry> cachedServerList;
    private String cachedServerCat;
    private String cachedServerQuery;
    private ServerDirectory.SortMode cachedServerSort;
    private int cachedServerFavVer = -1;
    private int cachedServerPingVer = -1;
    private boolean serversInitialPinged;

    private List<Module> cachedVisibleModules;
    private Tab cachedVisibleTab;
    private String cachedVisibleQuery;
    private int cachedVisibleCount = -1;
    private static final Map<String, List<String>> WRAP_CACHE = new HashMap<>();
    private static boolean lastWrapCustomFont = true;

    private static final int[] COLOR_PRESETS = {
            0xFF38BDF8, 0xFFFF6B35, 0xFFF87171, 0xFFFBBF24,
            0xFF34D399, 0xFF818CF8, 0xFFC084FC, 0xFFFFFFFF
    };

    private static final Tab[] DOCK_LEFT = {
            Tab.ALL, Tab.HUD, Tab.COMBAT, Tab.VISUALS, Tab.PERFORMANCE, Tab.UTILITY
    };

    public ClickGuiScreen(boolean hudEditor) {
        this(hudEditor, null);
    }

    public ClickGuiScreen(boolean hudEditor, Screen parent) {
        super(Text.literal("LowCore"));
        LauncherGuard.verifyOrThrow();
        this.hudEditor = hudEditor;
        this.returnParent = parent;
        if (selectedModule == null && !ModuleManager.modules().isEmpty()) {
            selectedModule = ModuleManager.modules().get(0);
        }
        if (selectedHud == null) {
            for (Module m : ModuleManager.modules()) {
                if (m.hud && m.enabled) {
                    selectedHud = m;
                    break;
                }
            }
        }
    }

    public static ClickGuiScreen openSettings(Screen parent) {
        activeTab = Tab.SETTINGS;
        inspectorOpen = false;
        searchQuery = "";
        return new ClickGuiScreen(false, parent);
    }

    public static ClickGuiScreen openCosmetics(Screen parent) {
        activeTab = Tab.COSMETICS;
        inspectorOpen = false;
        return new ClickGuiScreen(false, parent);
    }

    public static ClickGuiScreen openReplays(Screen parent) {
        activeTab = Tab.REPLAYS;
        inspectorOpen = false;
        return new ClickGuiScreen(false, parent);
    }

    public static ClickGuiScreen openMods(Screen parent) {
        activeTab = Tab.ALL;
        inspectorOpen = false;
        return new ClickGuiScreen(false, parent);
    }

    public static ClickGuiScreen openServers(Screen parent) {
        activeTab = Tab.SERVERS;
        inspectorOpen = false;
        return new ClickGuiScreen(false, parent);
    }

    private void showToast(String msg) {
        this.toastMsg = msg == null ? "" : msg;
        this.toastUntil = System.currentTimeMillis() + 2600L;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Frosted glass backdrop rendered in render()
    }

    @Override
    public void close() {
        ConfigManager.flushImmediate();
        if (returnParent != null) {
            if (returnParent instanceof LowCoreTitleScreen && ConfigManager.isMainMenuVanillaLook()) {
                VersionMenuBridge.openVanillaTitleScreen();
            } else {
                VersionMenuBridge.setScreen(returnParent);
            }
            return;
        }
        super.close();
    }

    private float computeUiScale() {
        if (hudEditor) return 1.0f;
        MinecraftClient mc = MinecraftClient.getInstance();
        double mcScale = (mc != null && mc.getWindow() != null)
                ? Math.max(1.0, mc.getWindow().getScaleFactor()) : 1.0;
        float pref = ConfigManager.menuScale();
        if (pref > 0.05f && Math.abs(pref - 1.0f) > 0.04f) {
            return MathHelper.clamp(pref, 0.45f, 1.30f);
        }
        double fbH = Math.max(240.0, height * mcScale);
        double targetPhysical = fbH >= 1900.0 ? 2.4 : (fbH >= 640.0 ? 1.65 : 1.0);
        float rel = (float) Math.min(1.0, targetPhysical / mcScale);
        if (Math.abs(rel - 1.0f) < 0.04f) rel = 1.0f;
        return MathHelper.clamp(rel, 0.45f, 0.90f);
    }

    private int virtualW(float uiScale) {
        return Math.max(360, Math.round(width / uiScale));
    }

    private int virtualH(float uiScale) {
        return Math.max(240, Math.round(height / uiScale));
    }

    private static final class Layout {
        final int vw, vh;
        final int padX;
        final int headerY;
        final int titleY;
        final int contentY;
        final int dockH = 24;
        final int dockY;
        final int contentH;
        final int contentX;
        final int contentW;

        final boolean showDrawer;
        final int drawerW;
        final int drawerX;
        final int gridW;

        final int closeX;
        final int settingsX;
        final int searchX, searchW;
        final int maxFpsX, maxFpsW;

        Layout(int vw, int vh, boolean drawerVisible) {
            this.vw = vw;
            this.vh = vh;
            int maxW = Math.min(vw - 28, 496);
            int maxH = Math.min(vh - 24, 294);
            this.contentW = Math.max(280, maxW);
            this.contentX = (vw - contentW) / 2;
            this.padX = contentX;

            int topY = Math.max(10, (vh - maxH) / 2);
            this.headerY = topY;
            this.titleY = topY + 30;
            this.contentY = topY + 47;
            this.dockY = topY + maxH - dockH;
            this.contentH = Math.max(100, dockY - contentY - 8);

            this.showDrawer = drawerVisible && contentW >= 420;
            this.drawerW = showDrawer ? MathHelper.clamp(contentW / 3, 166, 194) : 0;
            this.drawerX = contentX + contentW - drawerW;
            this.gridW = showDrawer ? Math.max(180, contentW - drawerW - 8) : contentW;

            this.closeX = contentX + contentW - 22;
            this.settingsX = closeX - 26;
            this.searchW = MathHelper.clamp(contentW / 4 - 10, 92, 136);
            this.searchX = settingsX - searchW - 6;
            this.maxFpsW = 56;
            this.maxFpsX = searchX - maxFpsW - 6;
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        GuiUtil.beginGuiFrame();
        long now = System.currentTimeMillis();
        float dt = MathHelper.clamp((now - lastFrameMs) / 1000f, 0.001f, 0.05f);
        lastFrameMs = now;
        pendingTooltip = null;

        Theme t = ModuleManager.theme();
        if (hudEditor) {
            renderHudEditor(ctx, t, mouseX, mouseY);
            return;
        }

        // Instant open — no fade-in animation lag on low-end GPUs
        int veilAlpha = t.light ? 92 : 124;
        ctx.fill(0, 0, width, height, GuiUtil.alpha(t.bg, veilAlpha));

        float uiScale = computeUiScale();
        int vw = virtualW(uiScale);
        int vh = virtualH(uiScale);
        int vmx = Math.round(mouseX / uiScale);
        int vmy = Math.round(mouseY / uiScale);
        boolean drawerVisible = inspectorOpen && activeTab != Tab.THEMES && activeTab != Tab.COSMETICS
                && activeTab != Tab.REPLAYS && activeTab != Tab.SETTINGS && activeTab != Tab.SERVERS && selectedModule != null;
        Layout l = new Layout(vw, vh, drawerVisible);

        MinecraftClient mc = MinecraftClient.getInstance();
        float mcScale = mc != null && mc.getWindow() != null ? (float) mc.getWindow().getScaleFactor() : 1.0f;
        float physicalScale = uiScale * mcScale;

        GuiUtil.push(ctx);
        if (Math.abs(uiScale - 1.0f) > 0.001f) {
            GuiUtil.scale(ctx, uiScale, uiScale);
        }
        if (Theme.shouldUseChristmasLogo(t.id)) {
            renderHolidaySnow(ctx, vw, vh, (now - openedAtMs) / 1000.0f, t.light);
        }

        if (activeTab == Tab.COSMETICS) {
            renderCosmeticsFrame(ctx, t, l, vmx, vmy, physicalScale);
        } else if (activeTab == Tab.REPLAYS) {
            renderReplaysFrame(ctx, t, l, vmx, vmy);
        } else {
            renderTopHeader(ctx, t, l, vmx, vmy, physicalScale);
            if (activeTab == Tab.THEMES) {
                renderThemesView(ctx, t, l, vmx, vmy);
            } else if (activeTab == Tab.SERVERS) {
                renderServersView(ctx, t, l, vmx, vmy);
            } else if (activeTab == Tab.SETTINGS) {
                renderSettingsView(ctx, t, l, vmx, vmy);
            } else {
                renderSectionTitle(ctx, t, l);
                renderModulesGrid(ctx, t, l, vmx, vmy, dt);
                if (l.showDrawer) {
                    renderInspectorDrawer(ctx, t, l, vmx, vmy);
                }
            }
        }

        renderBottomDock(ctx, t, l, vmx, vmy, dt);

        if (pickerSetting != null) {
            drawPicker(ctx, t, vmx, vmy);
        }

        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            GuiUtil.tooltip(ctx, pendingTooltip, vmx, vmy, vw, vh, t);
        }

        if (toastMsg != null && !toastMsg.isEmpty() && now < toastUntil) {
            int tw = GuiUtil.smallWidth(toastMsg) + 24;
            int tx = (vw - tw) / 2;
            int ty = l.dockY - 26;
            drawFrostedBox(ctx, t, tx, ty, tw, 20, 10, 215, Theme.effectiveAccent(t, 0L));
            GuiUtil.centeredSmall(ctx, toastMsg, tx + tw / 2, ty + 6, t.text);
        }

        GuiUtil.pop(ctx);
    }

    private void renderTopHeader(DrawContext ctx, Theme t, Layout l, int mx, int my, float physicalScale) {
        int hy = l.headerY;
        int accent = Theme.effectiveAccent(t, 0L);
        MinecraftClient mc = MinecraftClient.getInstance();

        // Elevated frosted studio header bar
        int barX = l.contentX - 6;
        int barW = l.contentW + 12;
        int barH = 27;
        drawFrostedBox(ctx, t, barX, hy - 1, barW, barH, 10,
                t.light ? 226 : 168, glassRim(t));
        if (Theme.shouldUseChristmasLogo(t.id)) {
            renderHolidayLights(ctx, barX + 10, hy + barH - 2, barW - 20, System.currentTimeMillis(), 24);
        }

        GuiUtil.drawLogo(ctx, l.contentX + 2, hy + 3, 18, physicalScale, accent);
        int brandX = l.contentX + 25;
        GuiUtil.heading(ctx, "LowCore", brandX, hy + 9, t.text);
        int cursorX = brandX + GuiUtil.headingWidth("LowCore") + 8;

        long statsNow = System.currentTimeMillis();
        int totalMods = ModuleManager.modules().size();
        if (cachedStatsText.isEmpty() || totalMods != cachedStatsTotal || statsNow - lastStatsUpdateMs >= 350L) {
            int enabledTotal = 0;
            for (Module mod : ModuleManager.modules()) {
                if (mod.enabled) enabledTotal++;
            }
            int fps = mc != null ? mc.getCurrentFps() : 0;
            if (fps != cachedStatsFps || enabledTotal != cachedStatsEnabled || totalMods != cachedStatsTotal || cachedStatsText.isEmpty()) {
                cachedStatsFps = fps;
                cachedStatsEnabled = enabledTotal;
                cachedStatsTotal = totalMods;
                cachedStatsText = fps + " FPS  \u00B7  " + enabledTotal + "/" + totalMods + " ON";
            }
            lastStatsUpdateMs = statsNow;
        }
        String stats = cachedStatsText;
        int statsW = GuiUtil.smallWidth(stats) + 14;
        if (cursorX + statsW + 10 < l.maxFpsX) {
            GuiUtil.fillRounded(ctx, cursorX, hy + 5, statsW, 16, 8, t.light ? 0x16000000 : 0x22FFFFFF);
            GuiUtil.drawRoundedBorder(ctx, cursorX, hy + 5, statsW, 16, 8, t.light ? 0x24000000 : 0x26FFFFFF);
            GuiUtil.centeredSmall(ctx, stats, cursorX + statsW / 2, hy + 9, GuiUtil.alpha(t.muted, 230));
        }

        if (l.maxFpsX > cursorX + 4) {
            boolean optHover = GuiUtil.hover(mx, my, l.maxFpsX, hy + 2, l.maxFpsW, 21);
            int optFill = optHover ? GuiUtil.alpha(t.success, 205) : GuiUtil.alpha(t.success, t.light ? 28 : 34);
            int optBrd = optHover ? t.success : GuiUtil.alpha(t.success, 155);
            GuiUtil.fillRounded(ctx, l.maxFpsX, hy + 2, l.maxFpsW, 21, 10, optFill);
            GuiUtil.drawRoundedBorder(ctx, l.maxFpsX, hy + 2, l.maxFpsW, 21, 10, optBrd);
            GuiUtil.centeredSmall(ctx, "Max FPS", l.maxFpsX + l.maxFpsW / 2, hy + 9,
                    optHover ? 0xFF07110D : t.success);
        }

        boolean sHover = GuiUtil.hover(mx, my, l.searchX, hy + 2, l.searchW, 21);
        GuiUtil.fillRounded(ctx, l.searchX, hy + 2, l.searchW, 21, 10,
                t.light ? (searchFocused ? 0xF2FFFFFF : 0xCCFFFFFF) : (searchFocused ? 0xCC0D1018 : (sHover ? 0x9E0D1018 : 0x7A0B0E15)));
        GuiUtil.drawRoundedBorder(ctx, l.searchX, hy + 2, l.searchW, 21, 10,
                searchFocused ? GuiUtil.alpha(accent, 230) : (sHover ? (t.light ? GuiUtil.alpha(t.border, 220) : 0x72FFFFFF) : glassRim(t)));

        int gx = l.searchX + 9;
        int gy = hy + 9;
        int gCol = searchFocused ? accent : t.muted;
        GuiUtil.drawRoundedBorder(ctx, gx, gy, 6, 6, 3, gCol);
        ctx.fill(gx + 5, gy + 5, gx + 7, gy + 7, gCol);

        String placeholder = activeTab == Tab.SERVERS ? "Search servers or IP..." : "Search modules...";
        String displaySearch = searchQuery.isEmpty() && !searchFocused ? placeholder : searchQuery + (searchFocused ? "_" : "");
        int searchCol = searchQuery.isEmpty() && !searchFocused ? t.muted : t.text;
        GuiUtil.small(ctx, GuiUtil.trim(displaySearch, l.searchW - 32), l.searchX + 20, hy + 9, searchCol);
        if (!searchQuery.isEmpty()) {
            GuiUtil.small(ctx, "x", l.searchX + l.searchW - 12, hy + 9, t.muted);
        }

        boolean setActive = activeTab == Tab.SETTINGS;
        boolean setHover = GuiUtil.hover(mx, my, l.settingsX, hy + 2, 22, 22);
        int setFill = setActive ? GuiUtil.alpha(accent, t.light ? 235 : 85)
                : (setHover ? (t.light ? 0x26000000 : 0x32FFFFFF) : (t.light ? 0x16000000 : 0x20FFFFFF));
        int setRim = setActive ? accent : (setHover ? (t.light ? GuiUtil.alpha(t.border, 220) : 0x70FFFFFF) : glassRim(t));
        GuiUtil.fillRounded(ctx, l.settingsX, hy + 2, 22, 22, 11, setFill);
        GuiUtil.drawRoundedBorder(ctx, l.settingsX, hy + 2, 22, 22, 11, setRim);
        int setFg = setActive ? (t.light ? t.accentText : 0xFFFFFFFF) : (setHover ? t.text : t.muted);
        GuiUtil.drawModuleIcon(ctx, "settings", l.settingsX + 4, hy + 6, 14, setFg);
        if (setHover) {
            pendingTooltip = List.of("LowCore & Main Menu Settings");
        }

        boolean cHover = GuiUtil.hover(mx, my, l.closeX, hy + 2, 22, 22);
        GuiUtil.fillRounded(ctx, l.closeX, hy + 2, 22, 22, 11,
                cHover ? GuiUtil.alpha(t.danger, 210) : (t.light ? 0x22000000 : 0x22FFFFFF));
        GuiUtil.drawRoundedBorder(ctx, l.closeX, hy + 2, 22, 22, 11,
                cHover ? t.danger : glassRim(t));
        GuiUtil.centeredSmall(ctx, "x", l.closeX + 11, hy + 9, cHover ? 0xFFFFFFFF : t.text);
    }

    private static final int[] HOLIDAY_BULB_COLORS = {
            0xFFFF334B, 0xFF22D36B, 0xFFFBBF24, 0xFF38BDF8, 0xFFF472B6
    };

    private static void renderHolidaySnow(DrawContext ctx, int w, int h, float animSec, boolean lightBg) {
        if (w <= 0 || h <= 0) return;
        for (int i = 0; i < 20; i++) {
            float speed = 0.030f + (i % 5) * 0.010f;
            float baseX = ((i * 79 + 13) % 100) / 100.0f;
            float drift = (float) Math.sin(animSec * (0.72 + (i % 3) * 0.24) + i * 1.41) * 0.014f;
            float fx = ((baseX + drift + 1.0f) % 1.0f) * w;
            float fy = (((animSec * speed) + ((i * 37) % 100) / 100.0f) % 1.0f) * h;
            int sx = Math.round(fx);
            int sy = Math.round(fy);
            int size = (i % 4 == 0) ? 2 : 1;
            int alpha = lightBg ? (42 + (i % 3) * 16) : (56 + (i % 4) * 20);
            ctx.fill(sx, sy, sx + size, sy + size, GuiUtil.alpha(lightBg ? 0xFF7DD3FC : 0xFFEFF6FF, alpha));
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

    private void renderSectionTitle(DrawContext ctx, Theme t, Layout l) {
        List<Module> list = visibleModules();
        int activeInTab = 0;
        for (Module m : list) {
            if (m.enabled) activeInTab++;
        }
        String tabName = activeTab.label;
        int accent = Theme.effectiveAccent(t, 0L);
        GuiUtil.heading(ctx, tabName, l.contentX, l.titleY + 3, t.text);

        int badgeX = l.contentX + GuiUtil.headingWidth(tabName) + 10;
        String countStr = activeInTab + " / " + list.size() + " active";
        int badgeW = GuiUtil.smallWidth(countStr) + 12;
        GuiUtil.fillRounded(ctx, badgeX, l.titleY + 1, badgeW, 14, 7, GuiUtil.alpha(accent, t.light ? 24 : 32));
        GuiUtil.drawRoundedBorder(ctx, badgeX, l.titleY + 1, badgeW, 14, 7, GuiUtil.alpha(accent, 90));
        GuiUtil.centeredSmall(ctx, countStr, badgeX + badgeW / 2, l.titleY + 4, t.text);

        if (!l.showDrawer && l.vw >= 500) {
            String hint = "Click card for settings  \u00B7  Right-click to toggle";
            GuiUtil.small(ctx, hint, l.contentX + l.contentW - GuiUtil.smallWidth(hint), l.titleY + 4,
                    GuiUtil.alpha(t.muted, 185));
        }
    }

    private int gridCols(int gridW) {
        if (gridW >= 620) return 4;
        if (gridW >= 430) return 3;
        if (gridW >= 260) return 2;
        return 1;
    }

    private void renderModulesGrid(DrawContext ctx, Theme t, Layout l, int mx, int my, float dt) {
        List<Module> list = visibleModules();
        int gx = l.contentX;
        int gy = l.contentY;
        int gw = l.gridW - 6;
        int gh = l.contentH;

        GuiUtil.enableScissor(ctx, gx - 2, gy, gx + gw + 2, gy + gh);
        if (list.isEmpty()) {
            GuiUtil.centered(ctx, "No modules match \"" + searchQuery + "\"", gx + gw / 2, gy + 48, t.muted);
            maxGridScroll = 0;
            GuiUtil.disableScissor(ctx);
            return;
        }

        int cols = gridCols(gw);
        int gap = 7;
        int cardW = (gw - gap * (cols - 1)) / cols;
        int cardH = 66;
        int rows = (list.size() + cols - 1) / cols;
        int totalH = rows * (cardH + gap);
        maxGridScroll = Math.max(0, totalH - gh);
        gridScroll = MathHelper.clamp(gridScroll, 0, maxGridScroll);

        boolean proUser = LauncherGuard.isPremium();
        for (int i = 0; i < list.size(); i++) {
            Module m = list.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = gx + col * (cardW + gap);
            int cy = gy + row * (cardH + gap) - gridScroll;
            if (cy + cardH < gy || cy > gy + gh) continue;

            boolean hovered = GuiUtil.hover(mx, my, cx, cy, cardW, cardH);
            boolean isSelected = l.showDrawer && m == selectedModule;
            boolean lockedPro = m.premium && !proUser;
            int cardAccent = Theme.effectiveAccent(t, row * 90L);

            m.hoverAnim = hovered ? 1f : 0f;
            m.toggleAnim = m.enabled ? 1f : 0f;

            int baseAlpha = t.light ? 214 : (m.enabled ? 148 : 122);
            int hovAlpha = t.light ? 236 : 172;
            int fillAlpha = hovered ? hovAlpha : baseAlpha;
            int rimCol = isSelected ? GuiUtil.alpha(cardAccent, 235)
                    : (hovered ? GuiUtil.alpha(cardAccent, t.light ? 185 : 165)
                    : (m.enabled && !lockedPro ? GuiUtil.alpha(cardAccent, t.light ? 115 : 92) : glassRim(t)));

            drawFrostedBox(ctx, t, cx, cy, cardW, cardH, 8, fillAlpha, rimCol);

            // Smooth module icon in subtle circular badge (2 GPU quads total)
            int iconCol = lockedPro ? t.warning : (m.enabled ? cardAccent : t.muted);
            int iconBg = m.enabled && !lockedPro ? GuiUtil.alpha(cardAccent, t.light ? 34 : 38) : (t.light ? 0x12000000 : 0x16FFFFFF);
            GuiUtil.fillCircle(ctx, cx + 17, cy + 16, 9, iconBg);
            GuiUtil.drawModuleIcon(ctx, m.id, cx + 11, cy + 10, 12, iconCol);

            int titleMaxW = cardW - (m.premium && !lockedPro ? 96 : 70);
            GuiUtil.heading(ctx, GuiUtil.trimHeading(m.name, Math.max(36, titleMaxW)), cx + 31, cy + 8, t.text);
            GuiUtil.small(ctx, GuiUtil.trim(m.category.label, Math.max(36, titleMaxW)), cx + 31, cy + 18,
                    GuiUtil.alpha(t.muted, 195));

            if (lockedPro) {
                GuiUtil.fillRounded(ctx, cx + cardW - 35, cy + 9, 26, 13, 6, GuiUtil.alpha(t.warning, 38));
                GuiUtil.drawRoundedBorder(ctx, cx + cardW - 35, cy + 9, 26, 13, 6, GuiUtil.alpha(t.warning, 165));
                GuiUtil.centeredSmall(ctx, "PRO", cx + cardW - 22, cy + 12, t.warning);
            } else {
                if (m.premium) {
                    int proX = cx + cardW - 60;
                    GuiUtil.fillRounded(ctx, proX, cy + 10, 22, 11, 5, GuiUtil.alpha(t.warning, 42));
                    GuiUtil.drawRoundedBorder(ctx, proX, cy + 10, 22, 11, 5, GuiUtil.alpha(t.warning, 165));
                    GuiUtil.centeredSmall(ctx, "PRO", proX + 11, cy + 12, t.warning);
                }
                drawFrostedToggle(ctx, t, cx + cardW - 35, cy + 9, m.toggleAnim);
            }

            // Lightweight crisp body (description or compact tag preview)
            renderCardPreview(ctx, t, m, cx + 10, cy + 28, cardW - 20, 18, cardAccent, lockedPro);

            List<QuickPill> pills = quickPillsFor(m);
            int px = cx + 9;
            int py = cy + cardH - 18;
            int maxPillRight = cx + cardW - 25;
            for (QuickPill p : pills) {
                int pw = Math.min(maxPillRight - px, GuiUtil.smallWidth(p.label) + 12);
                if (pw < 24) break;
                boolean pHover = GuiUtil.hover(mx, my, px, py, pw, 13);
                drawQuickPill(ctx, t, px, py, pw, 13, p.label, p.active, pHover);
                px += pw + 5;
            }

            int cfgX = cx + cardW - 22;
            boolean cfgHover = GuiUtil.hover(mx, my, cfgX, py, 13, 13);
            GuiUtil.fillRounded(ctx, cfgX, py, 13, 13, 6,
                    cfgHover || isSelected ? GuiUtil.alpha(cardAccent, 72) : (t.light ? 0x14000000 : 0x1AFFFFFF));
            GuiUtil.centeredSmall(ctx, "..", cfgX + 6, py + 2, cfgHover || isSelected ? t.text : t.muted);
        }

        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, gridScroll, totalH, gh);
    }

    private List<QuickPill> quickPillsFor(Module m) {
        List<QuickPill> out = new ArrayList<>(2);
        if ("fps".equals(m.id)) {
            out.add(new QuickPill("Background", m.hudPanel, true, null));
            Setting col = m.setting("colors");
            if (col != null) out.add(new QuickPill("Color", col.getBool(), false, col));
            return out;
        }
        if ("cps".equals(m.id)) {
            Setting rmb = m.setting("right");
            if (rmb != null) out.add(new QuickPill("RMB", rmb.getBool(), false, rmb));
            out.add(new QuickPill("Background", m.hudPanel, true, null));
            return out;
        }
        if ("ping".equals(m.id)) {
            out.add(new QuickPill("Background", m.hudPanel, true, null));
            return out;
        }
        if ("clock".equals(m.id)) {
            Setting h24 = m.setting("hour24");
            Setting sec = m.setting("seconds");
            if (h24 != null) out.add(new QuickPill("24h", h24.getBool(), false, h24));
            if (sec != null) out.add(new QuickPill("Seconds", sec.getBool(), false, sec));
            return out;
        }
        if ("coordinates".equals(m.id)) {
            Setting dir = m.setting("direction");
            Setting bio = m.setting("biome");
            if (dir != null) out.add(new QuickPill("Direction", dir.getBool(), false, dir));
            if (bio != null) out.add(new QuickPill("Biome", bio.getBool(), false, bio));
            return out;
        }
        if ("keystrokes".equals(m.id)) {
            Setting ms = m.setting("mouse");
            Setting sp = m.setting("space");
            if (ms != null) out.add(new QuickPill("Mouse", ms.getBool(), false, ms));
            if (sp != null) out.add(new QuickPill("Space", sp.getBool(), false, sp));
            return out;
        }
        if ("armor_status".equals(m.id)) {
            Setting hd = m.setting("held");
            Setting cl = m.setting("colors");
            if (hd != null) out.add(new QuickPill("Hand", hd.getBool(), false, hd));
            if (cl != null) out.add(new QuickPill("Colors", cl.getBool(), false, cl));
            return out;
        }
        if ("potion_effects".equals(m.id)) {
            Setting amp = m.setting("amplifier");
            Setting tm = m.setting("time");
            if (amp != null) out.add(new QuickPill("Level", amp.getBool(), false, amp));
            if (tm != null) out.add(new QuickPill("Time", tm.getBool(), false, tm));
            return out;
        }
        if ("target_hud".equals(m.id)) {
            Setting bar = m.setting("bar");
            Setting cb = m.setting("comboBadge");
            if (bar != null) out.add(new QuickPill("HP Bar", bar.getBool(), false, bar));
            if (cb != null) out.add(new QuickPill("Combo", cb.getBool(), false, cb));
            return out;
        }
        if ("nametag_prefix".equals(m.id)) {
            Setting showTag = m.setting("showNametag");
            Setting self = m.setting("showSelf");
            Setting tab = m.setting("showTabIcon");
            if (showTag != null) out.add(new QuickPill("Show Tag", showTag.getBool(), false, showTag));
            if (self != null) out.add(new QuickPill("F5 Self", self.getBool(), false, self));
            if (tab != null) out.add(new QuickPill("Tab Icon", tab.getBool(), false, tab));
            return out;
        }
        if (m.hud && !"crosshair".equals(m.id) && !"hit_marker".equals(m.id) && !"attack_indicator".equals(m.id)) {
            out.add(new QuickPill("Background", m.hudPanel, true, null));
        }
        for (Setting s : m.settings) {
            if (out.size() >= 2) break;
            if (s.type == Setting.Type.BOOL && s.isVisible()) {
                out.add(new QuickPill(shortPillLabel(s.name), s.getBool(), false, s));
            }
        }
        return out;
    }

    private static String shortPillLabel(String name) {
        if (name == null) return "";
        if (name.length() <= 11) return name;
        String[] parts = name.split("\\s+");
        return parts[0].length() <= 11 ? parts[0] : parts[0].substring(0, 10);
    }

    private void renderCardPreview(DrawContext ctx, Theme t, Module m, int x, int y, int w, int h, int accent, boolean lockedPro) {
        if ("nametag_prefix".equals(m.id)) {
            MinecraftClient mc = MinecraftClient.getInstance();
            String pname = (mc != null && mc.player != null) ? mc.player.getName().getString() : "Player";
            boolean isPro = LauncherGuard.isPremiumForPlayer(pname);
            String trimmedName = GuiUtil.trim(pname, Math.max(36, w - 26));
            int iconSz = 10;
            String mode = m.mode("iconStyle");
            if (mode != null && mode.contains("Crimson")) {
                GuiUtil.drawLogo(ctx, x, y + 3, iconSz, 1f, accent);
            } else if (mode != null && mode.contains("White")) {
                GuiUtil.drawWhiteLogo(ctx, x, y + 3, iconSz);
            } else if (isPro) {
                GuiUtil.drawProLogo(ctx, x, y + 3, iconSz);
            } else {
                GuiUtil.drawWhiteLogo(ctx, x, y + 3, iconSz);
            }
            int nameCol = (isPro && m.bool("goldName")) ? 0xFFFFE89E : t.text;
            GuiUtil.small(ctx, trimmedName, x + iconSz + 5, y + 5, nameCol);
            return;
        }
        List<String> lines = wrap(m.description, w, 2);
        int dy = y + (lines.size() <= 1 ? 4 : 0);
        int descCol = GuiUtil.alpha(t.muted, 210);
        for (String line : lines) {
            GuiUtil.small(ctx, line, x, dy, descCol);
            dy += 8;
        }
    }

    private List<DockItem> dockItems() {
        List<DockItem> items = new ArrayList<>();
        for (Tab tab : DOCK_LEFT) {
            items.add(new DockItem(tab.label, tab, false));
        }
        items.add(new DockItem("HUD Layout", null, true));
        items.add(new DockItem("Servers", Tab.SERVERS, false));
        items.add(new DockItem("Replays", Tab.REPLAYS, false));
        items.add(new DockItem("Cosmetics", Tab.COSMETICS, false));
        items.add(new DockItem("Themes", Tab.THEMES, false));
        items.add(new DockItem("Settings", Tab.SETTINGS, false));
        return items;
    }

    private int[] computeDockWidths(List<DockItem> items, int maxDockW) {
        int[] widths = new int[items.size()];
        int pad = 13;
        int total = 21;
        for (int i = 0; i < items.size(); i++) {
            int extra = items.get(i).tab == Tab.SETTINGS ? 11 : 0;
            widths[i] = GuiUtil.smallWidth(items.get(i).label) + pad + extra;
            total += widths[i] + 3;
        }
        if (total > maxDockW) {
            int shrink = Math.max(5, pad - ((total - maxDockW) / Math.max(1, items.size()) + 2));
            for (int i = 0; i < items.size(); i++) {
                int extra = items.get(i).tab == Tab.SETTINGS ? 10 : 0;
                widths[i] = Math.max(24, GuiUtil.smallWidth(items.get(i).label) + shrink + extra);
            }
        }
        return widths;
    }

    private void renderBottomDock(DrawContext ctx, Theme t, Layout l, int mx, int my, float dt) {
        List<DockItem> items = dockItems();
        int[] widths = computeDockWidths(items, l.vw - 24);
        int dockW = 21;
        for (int w : widths) dockW += w + 3;

        int dx = (l.vw - dockW) / 2;
        int dy = l.dockY;
        int dh = l.dockH;
        int dockRad = dh / 2;
        int pillY = dy + 3;
        int pillH = dh - 6;
        int pillRad = pillH / 2;
        int accent = Theme.effectiveAccent(t, 0L);

        drawFrostedBox(ctx, t, dx, dy, dockW, dh, dockRad, t.light ? 232 : 178,
                t.light ? GuiUtil.alpha(t.border, 195) : 0x52FFFFFF);

        int targetPillX = -1;
        int targetPillW = 0;
        int passX = dx + 8;
        for (int i = 0; i < items.size(); i++) {
            if (i == DOCK_LEFT.length) passX += 8;
            DockItem item = items.get(i);
            int iw = widths[i];
            if (!item.isHudBtn && item.tab == activeTab) {
                targetPillX = passX;
                targetPillW = iw;
                break;
            }
            passX += iw + 3;
        }

        if (targetPillX >= 0) {
            dockPillX = targetPillX;
            dockPillW = targetPillW;
            int fill = t.light ? GuiUtil.alpha(accent, 232) : GuiUtil.alpha(accent, 64);
            int rim = t.light ? accent : GuiUtil.alpha(accent, 210);
            GuiUtil.fillRounded(ctx, targetPillX, pillY, targetPillW, pillH, pillRad, fill);
            GuiUtil.drawRoundedBorder(ctx, targetPillX, pillY, targetPillW, pillH, pillRad, rim);
        }

        int ix = dx + 8;
        for (int i = 0; i < items.size(); i++) {
            if (i == DOCK_LEFT.length) {
                ctx.fill(ix + 2, dy + 6, ix + 3, dy + dh - 6, t.light ? 0x28000000 : 0x38FFFFFF);
                ix += 8;
            }
            DockItem item = items.get(i);
            int iw = widths[i];
            boolean active = !item.isHudBtn && item.tab == activeTab;
            boolean hov = GuiUtil.hover(mx, my, ix, pillY, iw, pillH);
            if (!active && hov) {
                GuiUtil.fillRounded(ctx, ix, pillY, iw, pillH, pillRad, t.light ? 0x22000000 : 0x22FFFFFF);
            }
            int fg = active ? (t.light ? t.accentText : 0xFFFFFFFF) : (hov ? t.text : t.muted);
            if (item.tab == Tab.SETTINGS) {
                int textW = GuiUtil.smallWidth(item.label);
                int iconSz = 9;
                int startX = ix + Math.max(4, (iw - (iconSz + 3 + textW)) / 2);
                GuiUtil.drawModuleIcon(ctx, "settings", startX, dy + (dh - 9) / 2, iconSz, fg);
                GuiUtil.small(ctx, item.label, startX + iconSz + 3, dy + (dh - 7) / 2, fg);
            } else {
                GuiUtil.centeredSmall(ctx, item.label, ix + iw / 2, dy + (dh - 7) / 2, fg);
            }
            ix += iw + 3;
        }
    }

    private void renderCosmeticsFrame(DrawContext ctx, Theme t, Layout l, int mx, int my, float physicalScale) {
        int fw = Math.min(l.contentW, 540);
        int fh = Math.min(l.dockY - 20, 296);
        int fx = (l.vw - fw) / 2;
        int fy = Math.max(10, (l.dockY - fh) / 2);
        int accent = Theme.effectiveAccent(t, 0L);

        drawFrostedBox(ctx, t, fx, fy, fw, fh, 12, t.light ? 222 : 142,
                t.light ? GuiUtil.alpha(t.border, 195) : 0x4EFFFFFF);
        if (Theme.shouldUseChristmasLogo(t.id)) {
            renderHolidayLights(ctx, fx + 14, fy + 40, fw - 28, System.currentTimeMillis(), 24);
        }

        boolean backHover = GuiUtil.hover(mx, my, fx + 14, fy + 14, 22, 22);
        GuiUtil.fillRounded(ctx, fx + 14, fy + 14, 22, 22, 11,
                backHover ? (t.light ? 0x26000000 : 0x38FFFFFF) : (t.light ? 0x14000000 : 0x20FFFFFF));
        GuiUtil.drawRoundedBorder(ctx, fx + 14, fy + 14, 22, 22, 11,
                t.light ? GuiUtil.alpha(t.border, 190) : 0x42FFFFFF);
        GuiUtil.centeredSmall(ctx, "<", fx + 25, fy + 21, t.text);

        GuiUtil.heading(ctx, "Cosmetics", fx + 46, fy + 14, t.text);
        boolean isSkins = cosmeticSubTab == 1;
        boolean isFx = cosmeticSubTab == 2;
        boolean isPro = LauncherGuard.isPremium();
        boolean santaFree = ConfigManager.isChristmasHatUnlocked();
        Module pcMod = ModuleManager.get("pro_cosmetics");
        Setting sEly = pcMod != null ? pcMod.setting("elytraSync") : null;
        Setting s3d = pcMod != null ? pcMod.setting("cosmetic3d") : null;
        Setting sCol = pcMod != null ? pcMod.setting("cosmeticColor") : null;
        Setting sPop = pcMod != null ? pcMod.setting("popEffect") : null;
        Setting sHit = pcMod != null ? pcMod.setting("hitColorEnabled") : null;
        Setting sHitCol = pcMod != null ? pcMod.setting("hitColor") : null;
        Setting sGlint = pcMod != null ? pcMod.setting("glintEnabled") : null;
        Setting sGlintCol = pcMod != null ? pcMod.setting("glintColor") : null;
        Setting sChroma = pcMod != null ? pcMod.setting("glintChroma") : null;

        int accId = s3d != null ? s3d.getInt() : 0;
        boolean santaActive = santaFree && accId == 6 && ConfigManager.isCosmetic3dAllowed(6);

        String subDesc = isFx
                ? (!isPro
                ? (santaFree
                ? "Santa Hat unlocked via GitHub Star! PRO unlocks all 3D & FX"
                : "Star LowCore on GitHub in Launcher for Santa Hat · PRO = all FX")
                : "Enable/disable & customize 3D wings, crowns, pop FX & glint")
                : (isSkins
                ? "Cracked & custom PNG skins or Ely.by — renders in-game"
                : "Your local & custom capes — drag PNG or GIF anywhere");
        GuiUtil.small(ctx, GuiUtil.trim(subDesc, fw - 148), fx + 46, fy + 26, t.muted);

        boolean fxOn = isPro ? (pcMod != null && pcMod.enabled) : santaActive;
        boolean anyActive = isFx ? fxOn : (isSkins ? SkinManager.enabled() : CapeManager.enabled());
        String badge;
        if (isFx) {
            if (!isPro) {
                badge = santaFree ? (santaActive ? "Santa Hat On" : "Santa Unlocked") : "Locked";
            } else if (fxOn) {
                badge = (accId > 0 && s3d != null) ? s3d.getMode() + " On" : "FX Active";
            } else {
                badge = "Disabled";
            }
        } else {
            badge = isSkins
                    ? (SkinManager.enabled() ? "Skin Active" : "Default Skin")
                    : (CapeManager.enabled() ? "Cape Active" : "No Cape");
        }
        int badgeRightX = fx + fw - 16 - GuiUtil.smallWidth(badge);
        GuiUtil.small(ctx, badge, badgeRightX, fy + 20,
                anyActive ? t.success : (isFx && !isPro ? (santaFree ? accent : t.warning) : t.muted));

        if (!isFx) {
            String saveLbl = "Save Preset";
            int saveW = GuiUtil.smallWidth(saveLbl) + 14;
            int saveX = badgeRightX - 8 - saveW;
            int saveY = fy + 15;
            boolean saveHov = GuiUtil.hover(mx, my, saveX, saveY, saveW, 18);
            drawQuickPill(ctx, t, saveX, saveY, saveW, 18, saveLbl, true, saveHov);
        }

        int innerY = fy + 48;
        int innerH = fh - 62;
        int leftW = MathHelper.clamp(fw / 3, 132, 210);
        int leftX = fx + 16;

        if (lastWardrobeSubTab != cosmeticSubTab) {
            lastWardrobeSubTab = cosmeticSubTab;
            wardrobeYaw = (cosmeticSubTab == 0) ? 152f : 22f;
            wardrobeDirty3d = true;
        }

        long now = System.currentTimeMillis();
        boolean fxFlash = now < wardrobeFxFlashUntilMs;
        drawFrostedBox(ctx, t, leftX, innerY, leftW, innerH, 10, t.light ? 204 : 108,
                fxFlash ? accent : (t.light ? GuiUtil.alpha(t.border, 185) : 0x36FFFFFF));

        int previewAreaX = leftX + 8;
        int previewAreaY = innerY + 6;
        int previewAreaW = leftW - 16;
        int previewAreaH = Math.max(48, innerH - 46);
        int drawW = Math.min(previewAreaW, Math.round(previewAreaH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H)));
        int drawH = Math.round(drawW * (Player3DRenderer.DEFAULT_H / (float) Player3DRenderer.DEFAULT_W));
        if (drawH > previewAreaH) {
            drawH = previewAreaH;
            drawW = Math.round(drawH * (Player3DRenderer.DEFAULT_W / (float) Player3DRenderer.DEFAULT_H));
        }
        int drawX = previewAreaX + (previewAreaW - drawW) / 2;
        int drawY = previewAreaY + (previewAreaH - drawH) / 2;

        if (fxFlash) {
            GuiUtil.fillCircle(ctx, leftX + leftW / 2, drawY + drawH / 2, Math.min(leftW, previewAreaH) / 3,
                    GuiUtil.alpha(accent, 64));
        } else {
            GuiUtil.fillCircle(ctx, leftX + leftW / 2, drawY + drawH / 2, Math.min(leftW, previewAreaH) / 3,
                    GuiUtil.alpha(accent, 22));
        }

        String pName = VersionMenuBridge.playerName();
        BufferedImage skinImg = SkinManager.previewFrameOrDefault(pName);
        boolean showCape = CapeManager.enabled();
        BufferedImage capeImg = showCape ? CapeManager.previewFrame() : null;
        String accName = s3d != null ? s3d.getMode() : "None";
        int accCol = (sCol != null ? sCol.getInt() : ConfigManager.proCosmeticColor()) | 0xFF000000;
        int renderAcc = fxOn ? (isPro ? accId : (santaActive ? 6 : 0)) : 0;
        float animTime = ((now - openedAtMs) % 1000000L) / 1000f;

        BufferedImage readyWardrobe = pendingWardrobeFrame;
        if (readyWardrobe != null) {
            pendingWardrobeFrame = null;
            wardrobe3dFrame = readyWardrobe;
            try {
                wardrobe3dTex = VersionTextureBackend.uploadDynamic(readyWardrobe, "lowcore", "textures/gui/wardrobe_player_3d.png");
            } catch (Throwable ignored) {
                wardrobe3dTex = null;
            }
        }
        final float curYaw = wardrobeYaw;
        final boolean facingFront = Math.abs(MathHelper.wrapDegrees(curYaw)) < 95f;
        final float lookYaw = facingFront ? MathHelper.clamp((mx - (leftX + leftW / 2f)) * 0.12f, -16f, 16f) : 0f;
        final float lookPitch = facingFront ? MathHelper.clamp(-((my - (drawY + drawH * 0.25f)) * 0.10f), -10f, 10f) : 0f;
        final boolean fSlim = SkinManager.isSlim();
        final boolean isAnimatedScene = (showCape && CapeManager.animated()) || renderAcc > 0;
        final int animBucket = isAnimatedScene ? (int) (now / 120L) : 0;
        final boolean sceneChanged = !hasLastWardrobe3d
                || lastWardrobeSkin != skinImg
                || lastWardrobeCape != capeImg
                || lastWardrobeShowCape != showCape
                || lastWardrobeAcc != renderAcc
                || lastWardrobeAccCol != accCol
                || lastWardrobeAccent != accent
                || lastWardrobeSlim != fSlim
                || Math.abs(lastWardrobeYaw - curYaw) > 0.25f
                || Math.abs(lastWardrobeLookYaw - lookYaw) > 0.45f
                || Math.abs(lastWardrobeLookPitch - lookPitch) > 0.45f
                || (isAnimatedScene && lastWardrobeAnimBucket != animBucket);
        if ((wardrobeDirty3d || wardrobe3dFrame == null || (sceneChanged && (now - wardrobeLastRenderMs) >= 66L))
                && wardrobeRendering3d.compareAndSet(false, true)) {
            final boolean fShowCape = showCape;
            final int fRenderAcc = renderAcc;
            final int fAccCol = accCol;
            final float fAnimTime = animTime;
            final int fAccent = accent;
            wardrobeLastRenderMs = now;
            wardrobeDirty3d = false;
            hasLastWardrobe3d = true;
            lastWardrobeSkin = skinImg;
            lastWardrobeCape = capeImg;
            lastWardrobeShowCape = fShowCape;
            lastWardrobeAcc = fRenderAcc;
            lastWardrobeAccCol = fAccCol;
            lastWardrobeAccent = fAccent;
            lastWardrobeSlim = fSlim;
            lastWardrobeYaw = curYaw;
            lastWardrobeLookYaw = lookYaw;
            lastWardrobeLookPitch = lookPitch;
            lastWardrobeAnimBucket = animBucket;
            OptimizationEngine.submitBackground(() -> {
                try {
                    pendingWardrobeFrame = wardrobePlayer3d.render(
                            skinImg,
                            fSlim,
                            capeImg,
                            fShowCape,
                            fRenderAcc,
                            fAccCol,
                            curYaw,
                            lookYaw,
                            lookPitch,
                            fAnimTime,
                            fAccent
                    );
                } catch (Throwable ignored) {
                } finally {
                    wardrobeRendering3d.set(false);
                }
            });
        }

        if (wardrobe3dTex != null) {
            GuiUtil.drawTextureScaled(ctx, wardrobe3dTex, drawX, drawY, drawW, drawH,
                    Player3DRenderer.MENU_W, Player3DRenderer.MENU_H);
        }

        GuiUtil.centeredSmall(ctx, "Drag to rotate 360\u00B0", leftX + leftW / 2, innerY + innerH - 36, t.muted);
        if (isFx) {
            String line1 = (isPro ? accId > 0 : santaActive)
                    ? (accName + (isPro ? " \u00B7 " + GuiUtil.hex(accCol) : " \u00B7 GitHub Star"))
                    : "No 3D Accessory";
            String line2 = !isPro
                    ? (santaFree ? (santaActive ? "Equipped In-Game" : "Click Santa Hat Card ->") : "Star GitHub Repo in Launcher")
                    : (fxOn ? "Enabled In-Game" : "Disabled In-Game");
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(line1, leftW - 14), leftX + leftW / 2, innerY + innerH - 25, fxOn ? t.text : t.muted);
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(line2, leftW - 14), leftX + leftW / 2, innerY + innerH - 13,
                    fxOn ? t.success : (!isPro ? (santaFree ? accent : t.warning) : t.muted));
        } else if (isSkins) {
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(SkinManager.status(), leftW - 14),
                    leftX + leftW / 2, innerY + innerH - 25, t.text);
            GuiUtil.centeredSmall(ctx, SkinManager.enabled() ? "Equipped In-Game" : "Default Skin",
                    leftX + leftW / 2, innerY + innerH - 13, SkinManager.enabled() ? t.success : t.muted);
        } else {
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(CapeManager.status(), leftW - 14),
                    leftX + leftW / 2, innerY + innerH - 25, t.text);
            GuiUtil.centeredSmall(ctx, CapeManager.enabled() ? "Equipped In-Game" : "No Cape Active",
                    leftX + leftW / 2, innerY + innerH - 13, CapeManager.enabled() ? t.success : t.muted);
        }

        int rightX = leftX + leftW + 14;
        int rightW = fw - leftW - 46;

        boolean capeTabHov = GuiUtil.hover(mx, my, rightX, innerY, 44, 18);
        boolean skinTabHov = GuiUtil.hover(mx, my, rightX + 47, innerY, 44, 18);
        boolean fxTabHov = GuiUtil.hover(mx, my, rightX + 94, innerY, 50, 18);
        drawQuickPill(ctx, t, rightX, innerY, 44, 18, "Capes", cosmeticSubTab == 0, capeTabHov);
        drawQuickPill(ctx, t, rightX + 47, innerY, 44, 18, "Skins", cosmeticSubTab == 1, skinTabHov);
        drawQuickPill(ctx, t, rightX + 94, innerY, 50, 18, "3D & FX", cosmeticSubTab == 2, fxTabHov);

        if (isSkins) {
            String[] models = {"Classic", "Slim"};
            int pillX = rightX + 149;
            for (int i = 0; i < 2; i++) {
                int pw = GuiUtil.smallWidth(models[i]) + 14;
                if (pillX + pw > rightX + rightW) break;
                boolean active = (i == 1) == SkinManager.isSlim();
                boolean hov = GuiUtil.hover(mx, my, pillX, innerY, pw, 18);
                drawQuickPill(ctx, t, pillX, innerY, pw, 18, models[i], active, hov);
                pillX += pw + 4;
            }
        } else if (isFx) {
            boolean fpOn = ConfigManager.isProCosmeticFirstPerson();
            int pillX = rightX + 149;
            String fpLbl = "1st Person";
            int fpW = GuiUtil.smallWidth(fpLbl) + 12;
            if (pillX + fpW <= rightX + rightW) {
                boolean fpHov = GuiUtil.hover(mx, my, pillX, innerY, fpW, 18);
                drawQuickPill(ctx, t, pillX, innerY, fpW, 18, fpLbl, fpOn, fpHov);
                pillX += fpW + 4;
            }
            String testLbl = "Test FX";
            int testW = GuiUtil.smallWidth(testLbl) + 12;
            if (pillX + testW <= rightX + rightW) {
                boolean testHov = GuiUtil.hover(mx, my, pillX, innerY, testW, 18);
                drawQuickPill(ctx, t, pillX, innerY, testW, 18, testLbl, fxFlash, testHov);
                pillX += testW + 4;
            }
            int availSync = rightX + rightW - pillX;
            if (availSync >= 30) {
                String syncLbl = availSync >= 78 ? "Sync Launcher" : "Sync";
                int syncW = Math.min(availSync, GuiUtil.smallWidth(syncLbl) + 12);
                if (syncW >= 30) {
                    boolean hov = GuiUtil.hover(mx, my, pillX, innerY, syncW, 18);
                    drawQuickPill(ctx, t, pillX, innerY, syncW, 18, syncLbl, false, hov);
                }
            }
        } else {
            String[] fits = {"Fit", "Fill", "Stretch"};
            int pillX = rightX + 149;
            for (int i = 0; i < 3; i++) {
                int pw = GuiUtil.smallWidth(fits[i]) + 12;
                if (pillX + pw > rightX + rightW) break;
                boolean active = CapeManager.fitMode() == i;
                boolean hov = GuiUtil.hover(mx, my, pillX, innerY, pw, 18);
                drawQuickPill(ctx, t, pillX, innerY, pw, 18, fits[i], active, hov);
                pillX += pw + 4;
            }
            String mirrorLbl = "Mirror";
            int mirrorW = GuiUtil.smallWidth(mirrorLbl) + 12;
            if (pillX + 2 + mirrorW <= rightX + rightW) {
                boolean mirrored = CapeManager.isMirrored();
                boolean mHov = GuiUtil.hover(mx, my, pillX + 2, innerY, mirrorW, 18);
                drawQuickPill(ctx, t, pillX + 2, innerY, mirrorW, 18, mirrorLbl, mirrored, mHov);
            }
        }

        int gridY = innerY + 26;
        int gridH = innerH - 26;
        if (isFx) {
            int cols = rightW >= 230 ? 2 : 1;
            int gap = 5;
            int tileW = cols == 2 ? (rightW - gap) / 2 : rightW;
            int tileH = Math.min(54, Math.max(40, (gridH - gap * 3) / 4));

            boolean elyOn = sEly != null && sEly.getBool();
            boolean hitOn = sHit != null && sHit.getBool();
            boolean glintOn = sGlint != null && sGlint.getBool();
            boolean chromaOn = sChroma != null && sChroma.getBool();
            int hitCol = sHitCol != null ? (sHitCol.getInt() | 0xFF000000) : 0xFFFF3B5C;
            int glintCol = sGlintCol != null ? (sGlintCol.getInt() | 0xFF000000) : 0xFFA855F7;

            String[] titles = {
                    "3D & FX Studio",
                    "3D Accessory",
                    "Accessory Color",
                    "Elytra Sync",
                    "Kill & Pop FX",
                    "Hit Flash Tint",
                    "Enchant Glint",
                    "Sync Launcher"
            };
            String[] subs = {
                    !isPro ? (santaFree ? (santaActive ? "Santa Hat Active (GitHub Star)" : "Santa Hat Unlocked · PRO = Full FX") : "Star GitHub Repo or Get PRO")
                            : (fxOn ? "Active · Renders in-game" : "Disabled (Master Off)"),
                    !isPro ? (santaFree ? (santaActive ? "Santa Hat (Equipped)" : "Santa Hat (Unlocked)") : "Santa Hat: Star GitHub Repo")
                            : (s3d != null ? s3d.getMode() : "None"),
                    GuiUtil.hex(accCol) + " · Pick color",
                    elyOn ? "Mirrors custom cape" : "Default Elytra",
                    sPop != null ? sPop.getMode() : "None",
                    (hitOn ? "ON" : "OFF") + " · " + GuiUtil.hex(hitCol),
                    (glintOn ? (chromaOn ? "Chroma" : GuiUtil.hex(glintCol)) : "OFF") + " · R-Click Chroma",
                    "Pull skin, cape & 3D from app"
            };

            for (int i = 0; i < titles.length; i++) {
                int tx = rightX + (i % cols) * (tileW + gap);
                int ty = gridY + (i / cols) * (tileH + gap);
                if (ty + tileH > innerY + innerH + 2) continue;

                boolean hov = GuiUtil.hover(mx, my, tx, ty, tileW, tileH);
                boolean freeUnlocked = !isPro && santaFree && (i == 0 || i == 1 || i == 7);
                boolean cardActive = switch (i) {
                    case 0 -> isPro ? fxOn : santaActive;
                    case 1 -> isPro ? (fxOn && accId > 0) : santaActive;
                    case 2 -> isPro && fxOn && accId > 0;
                    case 3 -> isPro && fxOn && elyOn;
                    case 4 -> isPro && fxOn && sPop != null && sPop.getInt() > 0;
                    case 5 -> isPro && fxOn && hitOn;
                    case 6 -> isPro && fxOn && glintOn;
                    default -> false;
                };
                int rim = hov ? ((!isPro && !freeUnlocked) ? t.warning : (t.light ? GuiUtil.alpha(t.border, 220) : 0x7AFFFFFF))
                        : (cardActive ? GuiUtil.alpha(accent, 145) : (t.light ? GuiUtil.alpha(t.border, 165) : 0x3CFFFFFF));
                drawFrostedBox(ctx, t, tx, ty, tileW, tileH, 8,
                        hov ? (t.light ? 228 : 158) : (t.light ? 204 : 124), rim);

                int rightPad = (i == 5 || i == 6) ? 58 : (i == 0 || i == 3 ? 38 : (i == 2 ? 32 : 42));
                GuiUtil.heading(ctx, GuiUtil.trimHeading(titles[i], tileW - rightPad - 8), tx + 8, ty + 8, t.text);
                int subCol = (!isPro && !freeUnlocked) ? t.warning
                        : (cardActive ? t.success : ((!isPro && santaFree && (i == 0 || i == 1)) ? accent : t.muted));
                GuiUtil.small(ctx, GuiUtil.trim(subs[i], tileW - 16), tx + 8, ty + tileH - 15, subCol);

                if (i == 0) {
                    drawFrostedToggle(ctx, t, tx + tileW - 34, ty + 7, (isPro ? fxOn : santaActive) ? 1f : 0f);
                } else if (i == 3) {
                    drawFrostedToggle(ctx, t, tx + tileW - 34, ty + 7, (isPro && elyOn) ? 1f : 0f);
                } else if (i == 1 || i == 4) {
                    int bCol = cardActive ? GuiUtil.alpha(accent, 80) : (t.light ? 0x16000000 : 0x26FFFFFF);
                    String pillLbl = (i == 1 && !isPro) ? (santaFree ? (santaActive ? "ON" : "EQUIP") : "LOCKED") : "CYCLE";
                    GuiUtil.fillRounded(ctx, tx + tileW - 40, ty + 7, 32, 13, 6, bCol);
                    GuiUtil.centeredSmall(ctx, pillLbl, tx + tileW - 24, ty + 10, cardActive ? t.text : ((!isPro && santaFree && i == 1) ? accent : t.muted));
                } else if (i == 2) {
                    GuiUtil.fillRounded(ctx, tx + tileW - 28, ty + 7, 20, 13, 4, accCol);
                    GuiUtil.drawRoundedBorder(ctx, tx + tileW - 28, ty + 7, 20, 13, 4, t.light ? GuiUtil.alpha(t.border, 200) : 0x80FFFFFF);
                } else if (i == 5 || i == 6) {
                    int swCol = i == 5 ? hitCol : (chromaOn ? Theme.chromaRgb(0L) | 0xFF000000 : glintCol);
                    int swX = tx + tileW - 54;
                    GuiUtil.fillRounded(ctx, swX, ty + 7, 16, 13, 4, swCol);
                    GuiUtil.drawRoundedBorder(ctx, swX, ty + 7, 16, 13, 4, t.light ? GuiUtil.alpha(t.border, 200) : 0x80FFFFFF);
                    drawFrostedToggle(ctx, t, tx + tileW - 34, ty + 7, (isPro && (i == 5 ? hitOn : glintOn)) ? 1f : 0f);
                } else {
                    int bCol = t.light ? 0x16000000 : 0x26FFFFFF;
                    GuiUtil.fillRounded(ctx, tx + tileW - 38, ty + 7, 30, 13, 6, bCol);
                    GuiUtil.centeredSmall(ctx, "SYNC", tx + tileW - 23, ty + 10, t.text);
                }
            }
            return;
        }

        int cols = rightW >= 250 ? 2 : 1;
        int gap = 9;
        int tileW = cols == 2 ? (rightW - gap) / 2 : rightW;
        int tileH = Math.min(68, Math.max(46, (gridH - gap * 2) / 3));

        String[][] tiles = isSkins
                ? new String[][]{
                        {"Custom Skin", SkinManager.enabled() ? "Equipped" : "Disabled", "toggle"},
                        {"Browse Skin PNG", "64x64 or 64x32 · Free", "browse"},
                        {"Sync Launcher", "Reload from app", "launcher"},
                        {"Skins Folder", "Open local directory", "folder"},
                        {"Clear Skin", "Revert to default", "clear"},
                        {"Save Preset", "Name & save to Wardrobe", "preset"}
                }
                : new String[][]{
                        {"Custom Cape", CapeManager.enabled() ? "Equipped" : "Disabled", "toggle"},
                        {"Browse Custom Cape", "Local PNG or GIF · Free", "browse"},
                        {"Import URL", isPro ? "From clipboard" : "Requires LowCore PRO", "url"},
                        {"Sync Launcher", "Reload from app", "launcher"},
                        {"Capes Folder", "Open local directory", "folder"},
                        {"Clear Cape", "Remove active cape", "clear"}
                };

        for (int i = 0; i < tiles.length; i++) {
            int tx = rightX + (i % cols) * (tileW + gap);
            int ty = gridY + (i / cols) * (tileH + gap);
            if (ty + tileH > innerY + innerH + 2) continue;

            boolean hov = GuiUtil.hover(mx, my, tx, ty, tileW, tileH);
            boolean isDanger = "clear".equals(tiles[i][2]);
            boolean isPreset = "preset".equals(tiles[i][2]);
            boolean isProLocked = !isSkins && "url".equals(tiles[i][2]) && !isPro;

            int rim = hov ? (isDanger ? t.danger : (isProLocked ? t.warning : (isPreset ? accent : (t.light ? GuiUtil.alpha(t.border, 220) : 0x7AFFFFFF))))
                    : (isPreset ? GuiUtil.alpha(accent, 145) : (t.light ? GuiUtil.alpha(t.border, 165) : 0x3CFFFFFF));
            drawFrostedBox(ctx, t, tx, ty, tileW, tileH, 9, hov ? (t.light ? 228 : 158) : (t.light ? 204 : 124), rim);

            int bandH = Math.max(16, tileH - 30);
            int bandFill = isDanger ? GuiUtil.alpha(t.danger, 36) : (isPreset ? GuiUtil.alpha(accent, 42) : (t.light ? 0x16000000 : 0x26FFFFFF));
            GuiUtil.fillRounded(ctx, tx + 6, ty + 6, tileW - 12, bandH, 6, bandFill);
            String badgeTxt = switch (tiles[i][2]) {
                case "toggle" -> (isSkins ? SkinManager.enabled() : CapeManager.enabled()) ? "ACTIVE" : "OFF";
                case "browse" -> isSkins ? "PNG SKIN" : "PNG / GIF";
                case "launcher" -> "LAUNCHER";
                case "url" -> isPro ? "HTTP URL" : "PRO";
                case "folder" -> "OPEN DIR";
                case "preset" -> "PRESET";
                default -> "CLEAR";
            };
            boolean toggleOn = isSkins ? SkinManager.enabled() : CapeManager.enabled();
            int bCol = isDanger ? t.danger : (isProLocked ? t.warning : (isPreset ? accent : (toggleOn && i == 0 ? t.success : t.text)));
            GuiUtil.centeredSmall(ctx, badgeTxt, tx + tileW / 2, ty + 6 + (bandH - 7) / 2, bCol);

            int textBudget = "toggle".equals(tiles[i][2]) ? (tileW - 44) : (tileW - 16);
            GuiUtil.heading(ctx, GuiUtil.trimHeading(tiles[i][0], textBudget), tx + 8, ty + tileH - 21, t.text);
            GuiUtil.small(ctx, GuiUtil.trim(tiles[i][1], textBudget), tx + 8, ty + tileH - 11,
                    isProLocked ? t.warning : t.muted);

            if ("toggle".equals(tiles[i][2])) {
                drawFrostedToggle(ctx, t, tx + tileW - 34, ty + tileH - 19, toggleOn ? 1f : 0f);
            }
        }

        if (presetNameModalOpen) {
            int mw = Math.min(280, fw - 36);
            int mh = 104;
            int mox = fx + (fw - mw) / 2;
            int moy = fy + (fh - mh) / 2;
            GuiUtil.fillRounded(ctx, fx, fy, fw, fh, 12, 0x7A06080E);
            drawFrostedBox(ctx, t, mox, moy, mw, mh, 12, t.light ? 245 : 230, GuiUtil.alpha(accent, 195));
            GuiUtil.heading(ctx, "Save Wardrobe Preset", mox + 14, moy + 12, t.text);
            GuiUtil.small(ctx, "Name this look (saved to Launcher Wardrobe):", mox + 14, moy + 26, t.muted);
            int ix = mox + 14;
            int iy = moy + 42;
            int iw = mw - 28;
            GuiUtil.fillRounded(ctx, ix, iy, iw, 22, 6, t.light ? 0x18000000 : 0xCC0D111A);
            GuiUtil.drawRoundedBorder(ctx, ix, iy, iw, 22, 6, GuiUtil.alpha(accent, 210));
            String shownName = presetNameInput + "_";
            GuiUtil.small(ctx, GuiUtil.trim(shownName, iw - 12), ix + 8, iy + 7, t.text);

            int bw = 82;
            int saveBx = mox + mw - 14 - bw;
            int cancelBx = saveBx - 8 - 68;
            int by = moy + 72;
            cardButton(ctx, cancelBx, by, 68, 22, "Cancel", glassPillBg(t), t.text,
                    GuiUtil.hover(mx, my, cancelBx, by, 68, 22));
            cardButton(ctx, saveBx, by, bw, 22, "Save Preset", accent,
                    GuiUtil.contrastTextOnAccent(accent), GuiUtil.hover(mx, my, saveBx, by, bw, 22));
        }
    }

    private static String shortResMode(String raw) {
        if (raw == null) return "720p";
        if (raw.startsWith("Native")) return "Native";
        if (raw.startsWith("1080")) return "1080p";
        if (raw.startsWith("480")) return "480p";
        return "720p";
    }

    private static String shortQualMode(String raw) {
        if (raw == null) return "78%";
        if (raw.startsWith("Ultra")) return "95%";
        if (raw.startsWith("High")) return "88%";
        if (raw.startsWith("Light")) return "65%";
        return "78%";
    }

    private static String shortFpsMode(String raw) {
        if (raw == null) return "20";
        if (raw.startsWith("60")) return "60";
        if (raw.startsWith("30")) return "30";
        if (raw.startsWith("15")) return "15";
        return "20";
    }

    private static String shortAudioMode(String raw) {
        String norm = ReplayEngine.normalizeAudioSource(raw);
        return switch (norm) {
            case "system" -> "Game";
            case "mic" -> "Mic";
            case "muted" -> "Mute";
            default -> "G+M";
        };
    }

    private static void cycleModeSetting(Module rep, String id) {
        if (rep == null) return;
        Setting s = rep.setting(id);
        if (s == null) return;
        s.cycle();
        ConfigManager.pushRecorderModuleToEngine();
        ConfigManager.save();
    }

    private static boolean toggleBoolSetting(Module rep, String id, boolean fallback) {
        if (rep == null) return fallback;
        Setting s = rep.setting(id);
        if (s == null) return fallback;
        boolean next = !s.getBool();
        s.setValue(next);
        ConfigManager.pushRecorderModuleToEngine();
        ConfigManager.save();
        return next;
    }

    private void renderReplaysFrame(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int fw = Math.min(l.contentW, 560);
        int fh = Math.min(l.dockY - 16, 336);
        int fx = (l.vw - fw) / 2;
        int fy = Math.max(8, (l.dockY - fh) / 2);
        int accent = Theme.effectiveAccent(t, 0L);

        Path replayDir = ReplayEngine.replayDirectory(FabricLoader.getInstance().getGameDir());
        boolean hasFfmpeg = ReplayEngine.isFfmpegAvailable(replayDir);
        Module rep = ModuleManager.get("replay_recorder");
        String fmtStr = (rep != null && rep.setting("videoFormat") != null) ? rep.setting("videoFormat").getMode() : "MP4";
        String audioSrcStr = (rep != null && rep.setting("audioSource") != null) ? rep.setting("audioSource").getMode() : "Game + Mic";
        boolean showHudInRec = rep == null || rep.setting("recordLowCoreHud") == null || rep.bool("recordLowCoreHud");
        boolean muteGame = rep != null && rep.setting("muteGameplay") != null && rep.bool("muteGameplay");
        boolean muteMic = rep != null && rep.setting("muteMic") != null && rep.bool("muteMic");
        boolean pauseUnfocused = rep == null || rep.setting("pauseWhenUnfocused") == null || rep.bool("pauseWhenUnfocused");
        boolean showInd = rep == null || rep.setting("showIndicator") == null || rep.bool("showIndicator");
        boolean autoStop = rep == null || rep.setting("autoStopOnDisconnect") == null || rep.bool("autoStopOnDisconnect");
        String fpsShort = shortFpsMode(rep != null && rep.setting("hz") != null ? rep.setting("hz").getMode() : "20");
        String resShort = shortResMode(rep != null && rep.setting("res") != null ? rep.setting("res").getMode() : "720p");
        String qualShort = shortQualMode(rep != null && rep.setting("quality") != null ? rep.setting("quality").getMode() : "78%");
        String audioShort = shortAudioMode(audioSrcStr);
        String effFmt = hasFfmpeg ? fmtStr.toUpperCase(Locale.ROOT) : "AVI";

        drawFrostedBox(ctx, t, fx, fy, fw, fh, 12, t.light ? 222 : 146,
                t.light ? GuiUtil.alpha(t.border, 195) : 0x4EFFFFFF);

        boolean backHover = GuiUtil.hover(mx, my, fx + 14, fy + 14, 22, 22);
        GuiUtil.fillRounded(ctx, fx + 14, fy + 14, 22, 22, 11,
                backHover ? (t.light ? 0x26000000 : 0x38FFFFFF) : (t.light ? 0x14000000 : 0x20FFFFFF));
        GuiUtil.drawRoundedBorder(ctx, fx + 14, fy + 14, 22, 22, 11,
                t.light ? GuiUtil.alpha(t.border, 190) : 0x42FFFFFF);
        GuiUtil.centeredSmall(ctx, "<", fx + 25, fy + 21, t.text);

        GuiUtil.heading(ctx, "Screen Video Recorder", fx + 46, fy + 13, t.text);
        String subHdr = (hasFfmpeg ? ("FFmpeg ready (" + effFmt + " + AAC)") : "FFmpeg missing — AVI fallback")
                + " · Audio: " + audioSrcStr + " · Live badge excluded";
        GuiUtil.small(ctx, GuiUtil.trim(subHdr, fw - 140), fx + 46, fy + 25, t.muted);

        String encBadge = hasFfmpeg
                ? ("AVI".equals(effFmt) ? "AVI/PCM READY" : effFmt + "/AAC READY")
                : "AVI FALLBACK";
        GuiUtil.small(ctx, encBadge, fx + fw - 16 - GuiUtil.smallWidth(encBadge), fy + 19,
                hasFfmpeg ? t.success : t.warning);

        int barX = fx + 16;
        int barY = fy + 44;
        int barW = fw - 32;
        int barH = 48;
        drawFrostedBox(ctx, t, barX, barY, barW, barH, 10, t.light ? 204 : 110,
                ReplayEngine.isRecording() ? GuiUtil.alpha(t.danger, 140) : (t.light ? GuiUtil.alpha(t.border, 185) : 0x36FFFFFF));

        int rx = barX + barW - 10;
        int btnY = barY + 12;
        int btnH = 24;
        int openW = 68;
        int markW = 68;
        int recW = 72;
        int openX = rx - openW;
        int markX = openX - 6 - markW;
        int recX = markX - 6 - recW;
        int textMaxW = Math.max(80, (recX - 10) - (barX + 24));

        boolean rec = ReplayEngine.isRecording();
        if (rec) {
            GuiUtil.fillCircle(ctx, barX + 14, barY + 16, 4, t.danger);
            int liveFps = ReplayEngine.actualFps() > 0 ? ReplayEngine.actualFps() : ReplayEngine.targetFps();
            String line1 = String.format(Locale.ROOT, "REC %s · %d FPS · %.1f MB",
                    formatReplayDur(ReplayEngine.elapsedMs()), liveFps,
                    ReplayEngine.liveBytesWritten() / (1024.0 * 1024.0));
            GuiUtil.heading(ctx, GuiUtil.trimHeading(line1, textMaxW), barX + 24, barY + 11, t.text);
            String line2 = String.format(Locale.ROOT, "%d us/f · %d drop · Audio: %s · Marks: %d",
                    ReplayEngine.avgOverheadUs(), ReplayEngine.droppedFrames(),
                    ReplayEngine.shortAudioLabel(), ReplayEngine.recordedBookmarks());
            GuiUtil.small(ctx, GuiUtil.trim(line2, textMaxW + 12), barX + 12, barY + 28, t.muted);
        } else {
            GuiUtil.fillCircle(ctx, barX + 14, barY + 16, 4, t.success);
            GuiUtil.heading(ctx, GuiUtil.trimHeading("STANDBY — Recorder Ready", textMaxW), barX + 24, barY + 11, t.text);
            String readySub = "Output: " + effFmt + " · " + fpsShort + " FPS · " + resShort
                    + " · HUD: " + (showHudInRec ? "ON" : "OFF");
            GuiUtil.small(ctx, GuiUtil.trim(readySub, textMaxW + 12), barX + 12, barY + 28, t.muted);
        }

        cardButton(ctx, recX, btnY, recW, btnH, rec ? "Stop REC" : "Start REC",
                rec ? GuiUtil.alpha(t.danger, 220) : GuiUtil.alpha(accent, 220),
                rec ? 0xFFFFFFFF : GuiUtil.contrastTextOnAccent(accent),
                GuiUtil.hover(mx, my, recX, btnY, recW, btnH));
        cardButton(ctx, markX, btnY, markW, btnH, "+ Bookmark",
                rec ? GuiUtil.alpha(t.warning, 55) : glassPillBg(t),
                rec ? t.warning : t.muted,
                GuiUtil.hover(mx, my, markX, btnY, markW, btnH));
        cardButton(ctx, openX, btnY, openW, btnH, "Open Folder",
                glassPillBg(t), t.text,
                GuiUtil.hover(mx, my, openX, btnY, openW, btnH));

        // Interactive Recorder Options strip directly inside Recorder tab
        int optX = fx + 16;
        int optY = barY + barH + 8;
        int optW = fw - 32;
        int optH = 62;
        drawFrostedBox(ctx, t, optX, optY, optW, optH, 10, t.light ? 198 : 104,
                t.light ? GuiUtil.alpha(t.border, 175) : 0x30FFFFFF);
        GuiUtil.small(ctx, "RECORDER OPTIONS", optX + 10, optY + 4, t.muted);
        String optHint = "Click any option to change";
        GuiUtil.small(ctx, optHint, optX + optW - 10 - GuiUtil.smallWidth(optHint), optY + 4, t.muted);

        int padX = 8;
        int gapX = 5;
        int row1Y = optY + 15;
        int row2Y = optY + 38;
        int pillH = 19;

        int r1Count = 5;
        int r1W = (optW - padX * 2 - gapX * (r1Count - 1)) / r1Count;
        String[] r1Labels = {
                "HUD: " + (showHudInRec ? "ON" : "OFF"),
                "FPS: " + fpsShort,
                "Res: " + resShort,
                "Qual: " + qualShort,
                "Fmt: " + fmtStr
        };
        for (int i = 0; i < r1Count; i++) {
            int px = optX + padX + i * (r1W + gapX);
            int bg = (i == 0)
                    ? (showHudInRec ? GuiUtil.alpha(t.success, 58) : GuiUtil.alpha(t.danger, 52))
                    : glassPillBg(t);
            int fg = (i == 0) ? (showHudInRec ? t.success : t.danger) : t.text;
            cardButton(ctx, px, row1Y, r1W, pillH, GuiUtil.trim(r1Labels[i], r1W - 6),
                    bg, fg, GuiUtil.hover(mx, my, px, row1Y, r1W, pillH));
        }

        int r2Count = 6;
        int r2W = (optW - padX * 2 - gapX * (r2Count - 1)) / r2Count;
        String[] r2Labels = {
                "Audio: " + audioShort,
                "Game: " + (muteGame ? "MUTE" : "ON"),
                "Mic: " + (muteMic ? "MUTE" : "ON"),
                "AltTab: " + (pauseUnfocused ? "PAUSE" : "KEEP"),
                "Badge: " + (showInd ? "ON" : "OFF"),
                "AutoStp: " + (autoStop ? "ON" : "OFF")
        };
        boolean[] r2Good = {
                !"Mute".equals(audioShort),
                !muteGame,
                !muteMic,
                pauseUnfocused,
                showInd,
                autoStop
        };
        boolean[] r2IsMute = {
                "Mute".equals(audioShort),
                muteGame,
                muteMic,
                false,
                !showInd,
                false
        };
        for (int i = 0; i < r2Count; i++) {
            int px = optX + padX + i * (r2W + gapX);
            int bg = r2IsMute[i]
                    ? GuiUtil.alpha(t.danger, 52)
                    : (r2Good[i] ? GuiUtil.alpha(accent, 42) : glassPillBg(t));
            int fg = r2IsMute[i] ? t.danger : (r2Good[i] ? t.text : t.muted);
            cardButton(ctx, px, row2Y, r2W, pillH, GuiUtil.trim(r2Labels[i], r2W - 4),
                    bg, fg, GuiUtil.hover(mx, my, px, row2Y, r2W, pillH));
        }

        List<ReplayEngine.ReplaySummary> clips = getCachedReplays(replayDir, false);

        int listX = fx + 16;
        int listY = optY + optH + 9;
        int listW = fw - 32;
        GuiUtil.small(ctx, "RECORDED VIDEOS (" + clips.size() + ") — Watch in LowCore Launcher -> Replays tab",
                listX, listY, t.muted);

        int scrollY = listY + 13;
        int scrollH = Math.max(40, (fy + fh - 12) - scrollY);
        int rowH = 38;
        int gap = 6;
        int totalH = clips.size() * (rowH + gap);
        maxReplayScroll = Math.max(0, totalH - scrollH);
        replayScroll = MathHelper.clamp(replayScroll, 0, maxReplayScroll);

        GuiUtil.enableScissor(ctx, listX - 2, scrollY, listX + listW + 2, scrollY + scrollH);
        if (clips.isEmpty()) {
            GuiUtil.centeredSmall(ctx, "No video clips yet. Click Start REC or enable Screen Recorder in Utility.",
                    listX + listW / 2, scrollY + scrollH / 2 - 4, t.muted);
        } else {
            for (int i = 0; i < clips.size(); i++) {
                ReplayEngine.ReplaySummary r = clips.get(i);
                int ry = scrollY + i * (rowH + gap) - replayScroll;
                if (ry + rowH < scrollY || ry > scrollY + scrollH) continue;

                int cardW = listW - 10;
                boolean rowHov = GuiUtil.hover(mx, my, listX, ry, cardW, rowH);
                drawFrostedBox(ctx, t, listX, ry, cardW, rowH, 8,
                        rowHov ? (t.light ? 222 : 148) : (t.light ? 196 : 114),
                        rowHov ? (t.light ? GuiUtil.alpha(t.border, 210) : 0x5EFFFFFF)
                                : (t.light ? GuiUtil.alpha(t.border, 150) : 0x2EFFFFFF));

                String title = r.world + "  ·  " + formatReplayDur(r.durationMs) + "  ·  " + r.file;
                GuiUtil.heading(ctx, GuiUtil.trimHeading(title, cardW - 128), listX + 10, ry + 8, t.text);
                String audBadge = r.hasAudio ? "AUDIO" : "NO AUDIO";
                int audColor = r.hasAudio ? t.success : t.muted;
                int delX = listX + cardW - 54;
                int audW = GuiUtil.smallWidth(audBadge) + 8;
                int audX = delX - 8 - audW;
                GuiUtil.fillRounded(ctx, audX, ry + 8, audW, 13, 4,
                        r.hasAudio ? GuiUtil.alpha(t.success, 40) : glassPillBg(t));
                GuiUtil.centeredSmall(ctx, audBadge, audX + audW / 2, ry + 11, audColor);

                String meta = String.format(Locale.ROOT, "%d frames · %d kills · %d pops · %d marks · %s · %d us",
                        r.frames, r.kills, r.pops, r.bookmarks, formatReplaySize(r.sizeBytes), r.overheadUs);
                GuiUtil.small(ctx, GuiUtil.trim(meta, cardW - 72), listX + 10, ry + 22, t.muted);

                int delY = ry + 9;
                cardButton(ctx, delX, delY, 46, 20, "Delete",
                        GuiUtil.alpha(t.danger, 50), t.danger,
                        GuiUtil.hover(mx, my, delX, delY, 46, 20));
            }
        }
        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, listX + listW - 5, scrollY, scrollH, replayScroll, totalH, scrollH);
    }

    private void renderThemesView(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;

        GuiUtil.enableScissor(ctx, gx - 2, gy, gx + gw + 2, gy + gh);
        int barY = gy - themeScroll;
        int barH = 54;
        drawFrostedBox(ctx, t, gx, barY, gw, barH, 10, t.light ? 205 : 132, glassRim(t));

        boolean isPro = LauncherGuard.isPremium();
        boolean chromaOn = ConfigManager.isChroma();
        int thirdW = (gw - 24) / 3;

        drawQuickPill(ctx, t, gx + 6, barY + 6, thirdW, 19,
                "Font: " + (ConfigManager.useCustomFont() ? "Inter Sans" : "Minecraft"),
                ConfigManager.useCustomFont(), GuiUtil.hover(mx, my, gx + 6, barY + 6, thirdW, 19));
        drawQuickPill(ctx, t, gx + 12 + thirdW, barY + 6, thirdW, 19,
                "Scale: " + menuScaleLabel(),
                false, GuiUtil.hover(mx, my, gx + 12 + thirdW, barY + 6, thirdW, 19));
        drawQuickPill(ctx, t, gx + 18 + thirdW * 2, barY + 6, thirdW, 19,
                isPro ? ("Chroma: " + (chromaOn ? "ON" : "OFF")) : "Chroma [PRO]",
                chromaOn, GuiUtil.hover(mx, my, gx + 18 + thirdW * 2, barY + 6, thirdW, 19));

        int halfW = (gw - 18) / 2;
        drawQuickPill(ctx, t, gx + 6, barY + 29, halfW, 19,
                isPro ? "Copy Profile Code" : "Copy Profile [PRO]",
                false, GuiUtil.hover(mx, my, gx + 6, barY + 29, halfW, 19));
        drawQuickPill(ctx, t, gx + 12 + halfW, barY + 29, halfW, 19,
                isPro ? "Load Profile Code" : "Load Profile [PRO]",
                false, GuiUtil.hover(mx, my, gx + 12 + halfW, barY + 29, halfW, 19));

        int startY = gy + barH + 10;
        int cols = gw >= 540 ? 3 : (gw >= 320 ? 2 : 1);
        int gap = 10;
        int cardW = (gw - gap * (cols - 1)) / cols;
        int cardH = 76;
        int rows = (Theme.ALL.size() + cols - 1) / cols;
        int totalH = barH + 10 + rows * (cardH + gap);
        maxThemeScroll = Math.max(0, totalH - gh);
        themeScroll = MathHelper.clamp(themeScroll, 0, maxThemeScroll);

        for (int i = 0; i < Theme.ALL.size(); i++) {
            Theme th = Theme.ALL.get(i);
            int cx = gx + (i % cols) * (cardW + gap);
            int cy = startY + (i / cols) * (cardH + gap) - themeScroll;
            if (cy + cardH < gy || cy > gy + gh) continue;

            boolean active = th.id.equals(t.id);
            boolean hov = GuiUtil.hover(mx, my, cx, cy, cardW, cardH);
            boolean lockedPro = th.isLockedForCurrentUser();

            int rim = active ? GuiUtil.alpha(th.accent, 245)
                    : (hov ? GuiUtil.alpha(th.accent, 175) : th.glassRim);
            GuiUtil.drawSmoothGlass(ctx, th, cx, cy, cardW, cardH, 10, th.light ? 238 : 226, rim);

            // Studio miniature UI mockup strip on right side of theme card
            int mockW = Math.min(72, Math.max(46, cardW / 3));
            int mockX = cx + cardW - mockW - 10;
            int mockY = cy + 10;
            int mockH = 34;
            GuiUtil.fillRounded(ctx, mockX, mockY, mockW, mockH, 6, GuiUtil.alpha(th.bg, 225));
            GuiUtil.drawRoundedBorder(ctx, mockX, mockY, mockW, mockH, 6, th.glassRim);
            GuiUtil.fillRounded(ctx, mockX + 5, mockY + 6, mockW - 22, 4, 2, GuiUtil.alpha(th.text, 195));
            GuiUtil.fillRounded(ctx, mockX + mockW - 14, mockY + 5, 9, 5, 2, th.accent);
            GuiUtil.fillRounded(ctx, mockX + 5, mockY + 15, mockW - 10, 6, 3, GuiUtil.alpha(th.surface, 230));
            GuiUtil.fillRounded(ctx, mockX + 5, mockY + 24, (mockW - 10) * 3 / 5, 4, 2, th.accent);

            // 4 smooth anti-aliased circular palette swatches
            int swY = cy + 18;
            GuiUtil.fillCircle(ctx, cx + 16, swY, 6, th.bg);
            GuiUtil.fillCircle(ctx, cx + 31, swY, 6, th.surface);
            GuiUtil.fillCircle(ctx, cx + 46, swY, 6, th.accentGlow);
            GuiUtil.fillCircle(ctx, cx + 46, swY, 5, th.accent);
            GuiUtil.fillCircle(ctx, cx + 61, swY, 5, th.success);

            GuiUtil.heading(ctx, GuiUtil.trimHeading(th.name, cardW - mockW - 24), cx + 11, cy + 44, th.text);
            String sub;
            if (active) {
                sub = "ACTIVE";
            } else if (lockedPro) {
                sub = "PRO ONLY";
            } else if (th.seasonal) {
                sub = isPro ? "Holiday · PRO" : "Holiday · Free til Jan 2";
            } else if (th.premium) {
                sub = "PRO Studio";
            } else {
                sub = th.light ? "Light Glass" : "Dark Glass";
            }
            int subCol = active ? th.accent : (lockedPro ? t.warning : (th.seasonal ? th.accentGlow : (th.premium ? t.warning : th.muted)));
            GuiUtil.small(ctx, sub, cx + 11, cy + 58, subCol);
            if (active) {
                GuiUtil.fillCircle(ctx, cx + cardW - 14, cy + 60, 3, th.accent);
            }
        }
        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, themeScroll, totalH, gh);
    }

    private void drawSignalBars(DrawContext ctx, int x, int y, ServerDirectory.PingInfo ping, Theme t, long now) {
        int barW = 2;
        int gap = 1;
        int maxH = 10;
        int bars = ServerDirectory.signalBars(ping);
        boolean pending = ping.status() == ServerDirectory.PingStatus.PENDING;
        int pulseBar = pending ? (int) ((now / 180L) % 5L) + 1 : 0;
        int activeCol;
        if (pending) {
            activeCol = t.warning;
        } else if (bars >= 4) {
            activeCol = t.success;
        } else if (bars == 3) {
            activeCol = t.warning;
        } else if (bars == 2) {
            activeCol = 0xFFFB923C;
        } else {
            activeCol = t.danger;
        }
        int dimCol = t.light ? 0x280F172A : 0x38FFFFFF;
        for (int i = 0; i < 5; i++) {
            int bh = 3 + i * 2;
            if (bh > maxH) bh = maxH;
            int bx = x + i * (barW + gap);
            int by = y + (maxH - bh);
            boolean lit = pending ? (i + 1 == pulseBar) : (i < bars);
            ctx.fill(bx, by, bx + barW, by + bh, lit ? activeCol : dimCol);
        }
    }

    private List<ServerDirectory.Entry> visibleServers() {
        int favVer = ConfigManager.favoriteServersVersion();
        int pingVer = ServerDirectory.pingCacheVersion();
        if (cachedServerList != null
                && selectedServerCategory.equals(cachedServerCat)
                && searchQuery.equals(cachedServerQuery)
                && serverSort == cachedServerSort
                && favVer == cachedServerFavVer
                && pingVer == cachedServerPingVer) {
            return cachedServerList;
        }
        cachedServerCat = selectedServerCategory;
        cachedServerQuery = searchQuery;
        cachedServerSort = serverSort;
        cachedServerFavVer = favVer;
        cachedServerPingVer = pingVer;
        cachedServerList = ServerDirectory.filter(selectedServerCategory, searchQuery, serverSort);
        return cachedServerList;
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

    private void renderServersView(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;
        int accent = Theme.effectiveAccent(t, 0L);
        long now = System.currentTimeMillis();

        int cx = gx;
        int cy = gy;
        for (String cat : ServerDirectory.CATEGORIES) {
            int pw = GuiUtil.smallWidth(cat) + 14;
            if (cx > gx && cx + pw > gx + gw) {
                cx = gx;
                cy += 18;
            }
            boolean active = cat.equalsIgnoreCase(selectedServerCategory);
            boolean hov = GuiUtil.hover(mx, my, cx, cy, pw, 16);
            drawQuickPill(ctx, t, cx, cy, pw, 16, cat, active, hov);
            cx += pw + 4;
        }

        int actionY = cy + 20;
        List<ServerDirectory.Entry> list = visibleServers();
        if (!serversInitialPinged) {
            serversInitialPinged = true;
            ServerDirectory.queueMissingPings(list);
        }
        boolean hasIp = ServerDirectory.looksLikeIp(searchQuery);

        int vanW = 66;
        int refW = 50;
        String sortLabel = "Sort: " + serverSort.label();
        int sortW = Math.max(72, GuiUtil.smallWidth(sortLabel) + 14);
        int vanX = gx + gw - vanW;
        int refX = vanX - 4 - refW;
        int sortX = refX - 4 - sortW;
        cardButton(ctx, sortX, actionY, sortW, 18, sortLabel,
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, sortX, actionY, sortW, 18));
        cardButton(ctx, refX, actionY, refW, 18, "Refresh",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, refX, actionY, refW, 18));
        cardButton(ctx, vanX, actionY, vanW, 18, "Vanilla List",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, vanX, actionY, vanW, 18));

        if (hasIp) {
            String djLabel = "Direct Join: " + searchQuery.trim();
            int djW = Math.min(Math.max(48, sortX - gx - 6), Math.max(92, GuiUtil.smallWidth(djLabel) + 18));
            cardButton(ctx, gx, actionY, djW, 18, djLabel,
                    GuiUtil.alpha(accent, 224), GuiUtil.contrastTextOnAccent(accent),
                    GuiUtil.hover(mx, my, gx, actionY, djW, 18));
        } else {
            String countTxt = list.size() + " / " + ServerDirectory.all().size() + " servers";
            int cw = GuiUtil.smallWidth(countTxt) + 12;
            GuiUtil.fillRounded(ctx, gx, actionY + 2, cw, 14, 7, GuiUtil.alpha(accent, t.light ? 26 : 36));
            GuiUtil.centeredSmall(ctx, countTxt, gx + cw / 2, actionY + 5, accent);
            int hintX = gx + cw + 6;
            if (sortX - hintX > 56) {
                GuiUtil.small(ctx, GuiUtil.trim("Live ping · Click row to join", sortX - hintX - 4), hintX, actionY + 5, t.muted);
            }
        }

        int listY = actionY + 23;
        int listH = Math.max(40, (gy + gh) - listY);
        int rowH = 42;
        int gap = 6;
        int totalH = list.size() * (rowH + gap);
        maxServersScroll = Math.max(0, totalH - listH);
        serversScroll = MathHelper.clamp(serversScroll, 0, maxServersScroll);

        GuiUtil.enableScissor(ctx, gx - 2, listY, gx + gw + 2, listY + listH);
        if (list.isEmpty()) {
            String emptyMsg = "Favorites".equalsIgnoreCase(selectedServerCategory)
                    ? "No favorite servers yet — click \u2606 on any server to pin it here."
                    : "No servers match \"" + searchQuery + "\" — enter an IP above to Direct Join.";
            GuiUtil.centeredSmall(ctx, emptyMsg, gx + gw / 2, listY + listH / 2 - 4, t.muted);
        } else {
            int cardW = gw - 8;
            for (int i = 0; i < list.size(); i++) {
                ServerDirectory.Entry e = list.get(i);
                int ry = listY + i * (rowH + gap) - serversScroll;
                if (ry + rowH < listY || ry > listY + listH) continue;

                ServerDirectory.PingInfo ps = ServerDirectory.getPingCached(e.address());
                boolean isOnline = ps.status() == ServerDirectory.PingStatus.ONLINE;
                boolean isPending = ps.status() == ServerDirectory.PingStatus.PENDING;
                boolean rowHov = GuiUtil.hover(mx, my, gx, ry, cardW, rowH);
                int rim = rowHov ? GuiUtil.alpha(accent, 195) : glassRim(t);
                drawFrostedBox(ctx, t, gx, ry, cardW, rowH, 8,
                        rowHov ? (t.light ? 232 : 162) : (t.light ? 208 : 126), rim);

                // Real cached 64x64 server favicon with monogram fallback
                int icoS = 28;
                int icoX = gx + 7;
                int icoY = ry + (rowH - icoS) / 2;
                int badge = e.badgeColor();
                int tileFg = t.light
                        ? GuiUtil.lerpColor(badge, 0xFF0F172A, 0.36f)
                        : GuiUtil.lerpColor(badge, 0xFFFFFFFF, 0.45f);
                Identifier iconTex = getServerIconTexture(e.address());
                BufferedImage iconSrc = ServerDirectory.getIcon(e.address());
                if (iconTex != null && iconSrc != null) {
                    GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 6, t.light ? 0x16000000 : 0x44000000);
                    GuiUtil.drawTextureScaled(ctx, iconTex, icoX, icoY, icoS, icoS, iconSrc.getWidth(), iconSrc.getHeight());
                    GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 6, t.light ? 0x240F172A : 0x30FFFFFF);
                } else {
                    int tileBg = GuiUtil.alpha(badge, t.light ? 42 : 52);
                    GuiUtil.fillRounded(ctx, icoX, icoY, icoS, icoS, 7, tileBg);
                    GuiUtil.drawRoundedBorder(ctx, icoX, icoY, icoS, icoS, 7, GuiUtil.alpha(badge, t.light ? 130 : 155));
                    GuiUtil.centeredHeading(ctx, ServerDirectory.initials(e.name()), icoX + icoS / 2, icoY + 10, tileFg);
                }

                int joinW = 40;
                int addW = 44;
                int favW = 20;
                int joinX = gx + cardW - 7 - joinW;
                int addX = joinX - 4 - addW;
                int favX = addX - 4 - favW;

                // Signal bars + ping + player count column
                String pingLabel = isOnline ? (ps.latencyMs() + "ms") : (isPending ? "..." : "\u2014");
                String playersStr = isOnline
                        ? ((ps.online() >= 0 && ps.max() > 0)
                            ? (ps.online() + " / " + ps.max())
                            : (ps.online() >= 0 ? (ps.online() + " online") : "Online"))
                        : (isPending ? "Pinging" : "Offline");
                int liveCol = isOnline ? t.success : (isPending ? t.warning : t.muted);
                int barsW = 14;
                int statusW = Math.max(barsW + 4 + GuiUtil.smallWidth(pingLabel), GuiUtil.smallWidth(playersStr)) + 8;
                int statusX = favX - statusW - 4;
                drawSignalBars(ctx, statusX + 2, ry + 9, ps, t, now);
                GuiUtil.small(ctx, pingLabel, statusX + 2 + barsW + 3, ry + 10, liveCol);
                GuiUtil.small(ctx, playersStr, statusX + 2, ry + 24, isOnline ? t.text : t.muted);

                // Name + Category Pill + Version Pill
                int nameX = icoX + icoS + 9;
                int catW = GuiUtil.smallWidth(e.category()) + 10;
                int verW = GuiUtil.smallWidth(e.versions()) + 8;
                int maxNameW = Math.max(44, statusX - nameX - catW - 10);
                String nameStr = GuiUtil.trimHeading(e.name(), maxNameW);
                GuiUtil.heading(ctx, nameStr, nameX, ry + 8, t.text);

                int tagX = nameX + GuiUtil.headingWidth(nameStr) + 6;
                if (tagX + catW <= statusX - 4) {
                    GuiUtil.fillRounded(ctx, tagX, ry + 7, catW, 12, 4, GuiUtil.alpha(badge, t.light ? 32 : 46));
                    GuiUtil.drawRoundedBorder(ctx, tagX, ry + 7, catW, 12, 4, GuiUtil.alpha(badge, 130));
                    GuiUtil.centeredSmall(ctx, e.category(), tagX + catW / 2, ry + 10, tileFg);
                    tagX += catW + 4;
                }
                if (tagX + verW <= statusX - 4) {
                    GuiUtil.fillRounded(ctx, tagX, ry + 7, verW, 12, 4, t.light ? 0x12000000 : 0x18FFFFFF);
                    GuiUtil.centeredSmall(ctx, e.versions(), tagX + verW / 2, ry + 10, t.muted);
                }

                // Live MOTD or address + tags
                String subLine = (isOnline && ps.motd() != null && !ps.motd().isBlank())
                        ? (e.address() + " \u00B7 " + ps.motd())
                        : (e.address() + " \u00B7 " + e.tags());
                GuiUtil.small(ctx, GuiUtil.trim(subLine, Math.max(40, statusX - nameX - 6)), nameX, ry + 24, t.muted);

                boolean isFav = ConfigManager.isFavoriteServer(e.address());
                boolean favHov = GuiUtil.hover(mx, my, favX, ry + 11, favW, 20);
                GuiUtil.fillRounded(ctx, favX, ry + 11, favW, 20, 6,
                        isFav ? GuiUtil.alpha(t.warning, favHov ? 66 : 42) : (favHov ? (t.light ? 0x24000000 : 0x30FFFFFF) : glassPillBg(t)));
                GuiUtil.drawRoundedBorder(ctx, favX, ry + 11, favW, 20, 6,
                        isFav ? GuiUtil.alpha(t.warning, 175) : (favHov ? glassRim(t) : (t.light ? 0x1E000000 : 0x24FFFFFF)));
                GuiUtil.centeredSmall(ctx, isFav ? "\u2605" : "\u2606", favX + favW / 2, ry + 17,
                        isFav ? t.warning : (favHov ? t.text : t.muted));

                boolean saved = isServerSavedCached(e.address());
                cardButton(ctx, addX, ry + 11, addW, 20, saved ? "Saved" : "+ Add",
                        saved ? GuiUtil.alpha(t.success, 42) : glassPillBg(t),
                        saved ? t.success : t.text,
                        GuiUtil.hover(mx, my, addX, ry + 11, addW, 20));
                cardButton(ctx, joinX, ry + 11, joinW, 20, "Join",
                        GuiUtil.alpha(accent, 224), GuiUtil.contrastTextOnAccent(accent),
                        GuiUtil.hover(mx, my, joinX, ry + 11, joinW, 20));
            }
        }
        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw - 4, listY, listH, serversScroll, totalH, listH);
    }

    private void renderSettingsView(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;
        int accent = Theme.effectiveAccent(t, 0L);

        GuiUtil.enableScissor(ctx, gx - 2, gy, gx + gw + 2, gy + gh);

        int y = gy - settingsScroll;
        int card1H = 148;
        drawFrostedBox(ctx, t, gx, y, gw, card1H, 10, t.light ? 215 : 148, glassRim(t));

        boolean dark = ConfigManager.isMainMenuDark();
        boolean vanilla = ConfigManager.isMainMenuVanillaLook();
        int style = ConfigManager.mainMenuStyle();
        boolean showPlayer = ConfigManager.isMainMenuShowPlayer();
        boolean showWidget = ConfigManager.isMainMenuShowWidget();
        boolean showPrompt = ConfigManager.isMainMenuShowPrompt();

        GuiUtil.drawModuleIcon(ctx, "settings", gx + 10, y + 8, 12, accent);
        GuiUtil.heading(ctx, "Main Menu & Look & Feel", gx + 26, y + 9, t.text);
        String statusStr = vanilla ? "Vanilla Startup Active" : "Custom Startup Menu Active";
        GuiUtil.small(ctx, statusStr, gx + gw - 10 - GuiUtil.smallWidth(statusStr), y + 10,
                vanilla ? t.warning : t.success);

        int halfW = (gw - 26) / 2;
        drawQuickPill(ctx, t, gx + 10, y + 28, halfW, 20,
                "Color Mode: " + (dark ? "Dark Glass" : "Light Frost"),
                !dark, GuiUtil.hover(mx, my, gx + 10, y + 28, halfW, 20));
        drawQuickPill(ctx, t, gx + 16 + halfW, y + 28, halfW, 20,
                vanilla ? "Switch to LowCore Main Menu" : "Switch to Vanilla Look",
                vanilla, GuiUtil.hover(mx, my, gx + 16 + halfW, y + 28, halfW, 20));

        String[] styleNames = {"Frosted", "Glass", "Minimal"};
        String[] styleSubs = {"Frosted blur", "See-through glass", "Crisp minimal"};
        int thirdW = (gw - 32) / 3;
        int sy = y + 54;
        for (int i = 0; i < 3; i++) {
            int sx = gx + 10 + i * (thirdW + 6);
            boolean active = style == i;
            boolean hov = GuiUtil.hover(mx, my, sx, sy, thirdW, 46);
            int rim = active ? accent : (hov ? (t.light ? GuiUtil.alpha(t.border, 215) : 0x78FFFFFF) : glassRim(t));
            int fillA = i == 0 ? 180 : (i == 1 ? 115 : 210);
            GuiUtil.drawSmoothGlass(ctx, t, sx, sy, thirdW, 46, 7, fillA, rim);

            int pw = Math.min(44, thirdW - 14);
            int px = sx + thirdW - pw - 6;
            int py = sy + 6;
            GuiUtil.fillRounded(ctx, px, py, pw, 22, 4, i == 1 ? 0x45121826 : 0xCC111827);
            GuiUtil.fillRounded(ctx, px + 4, py + 4, pw - 14, 3, 1, 0xD0FFFFFF);
            GuiUtil.fillRounded(ctx, px + pw - 10, py + 13, 7, 5, 2, accent);

            GuiUtil.heading(ctx, styleNames[i], sx + 8, sy + 8, active ? accent : t.text);
            GuiUtil.small(ctx, styleSubs[i], sx + 8, sy + 32, t.muted);
        }

        int py = y + 106;
        drawQuickPill(ctx, t, gx + 10, py, thirdW, 18,
                "3D Player: " + (showPlayer ? "ON" : "OFF"),
                showPlayer, GuiUtil.hover(mx, my, gx + 10, py, thirdW, 18));
        drawQuickPill(ctx, t, gx + 16 + thirdW, py, thirdW, 18,
                "Status Card: " + (showWidget ? "ON" : "OFF"),
                showWidget, GuiUtil.hover(mx, my, gx + 16 + thirdW, py, thirdW, 18));
        drawQuickPill(ctx, t, gx + 22 + thirdW * 2, py, thirdW, 18,
                "Vanilla Prompt: " + (showPrompt ? "ON" : "OFF"),
                showPrompt, GuiUtil.hover(mx, my, gx + 22 + thirdW * 2, py, thirdW, 18));

        int ay = y + 128;
        cardButton(ctx, gx + 10, ay, gw - 20, 16, "Reset Menu Defaults",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, gx + 10, ay, gw - 20, 16));

        int y2 = y + card1H + 8;
        int card2H = 102;
        drawFrostedBox(ctx, t, gx, y2, gw, card2H, 10, t.light ? 215 : 148, glassRim(t));

        GuiUtil.heading(ctx, "Interface, Cosmetics & Shortcuts", gx + 10, y2 + 9, t.text);
        boolean fpOn = ConfigManager.isProCosmeticFirstPerson();

        drawQuickPill(ctx, t, gx + 10, y2 + 27, halfW, 19,
                "Font: " + (ConfigManager.useCustomFont() ? "Inter Sans" : "Minecraft"),
                ConfigManager.useCustomFont(), GuiUtil.hover(mx, my, gx + 10, y2 + 27, halfW, 19));
        drawQuickPill(ctx, t, gx + 16 + halfW, y2 + 27, halfW, 19,
                "Scale: " + menuScaleLabel(),
                false, GuiUtil.hover(mx, my, gx + 16 + halfW, y2 + 27, halfW, 19));

        drawQuickPill(ctx, t, gx + 10, y2 + 50, halfW, 19,
                "Allow Cosmetic Particles in 1st Person: " + (fpOn ? "ON" : "OFF"),
                fpOn, GuiUtil.hover(mx, my, gx + 10, y2 + 50, halfW, 19));
        drawQuickPill(ctx, t, gx + 16 + halfW, y2 + 50, halfW, 19,
                "Edit HUD Layout",
                false, GuiUtil.hover(mx, my, gx + 16 + halfW, y2 + 50, halfW, 19));

        cardButton(ctx, gx + 10, y2 + 73, thirdW, 19, "Open Cosmetics",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, gx + 10, y2 + 73, thirdW, 19));
        cardButton(ctx, gx + 16 + thirdW, y2 + 73, thirdW, 19, "Open Themes",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, gx + 16 + thirdW, y2 + 73, thirdW, 19));
        cardButton(ctx, gx + 22 + thirdW * 2, y2 + 73, thirdW, 19, "Main Menu Module",
                glassPillBg(t), t.text, GuiUtil.hover(mx, my, gx + 22 + thirdW * 2, y2 + 73, thirdW, 19));

        int totalH = card1H + 8 + card2H + 8;
        maxSettingsScroll = Math.max(0, totalH - gh);
        settingsScroll = MathHelper.clamp(settingsScroll, 0, maxSettingsScroll);

        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, settingsScroll, totalH, gh);
    }

    private static String menuScaleLabel() {
        float s = ConfigManager.menuScale();
        if (s <= 0.05f) return "Auto";
        if (s < 0.92f) return "Compact";
        if (s > 1.08f) return "Large";
        return "1.0x";
    }

    private void renderInspectorDrawer(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int ix = l.drawerX;
        int iy = l.contentY;
        int iw = l.drawerW;
        int ih = l.contentH;

        drawFrostedBox(ctx, t, ix, iy, iw, ih, 11, t.light ? 222 : 168,
                t.light ? GuiUtil.alpha(t.border, 200) : 0x4EFFFFFF);

        Module m = selectedModule;
        if (m == null) return;

        GuiUtil.enableScissor(ctx, ix + 1, iy + 1, ix + iw - 1, iy + ih - 1);

        int y = iy + 12 - inspectorScroll;
        int pad = 11;
        int cw = iw - pad * 2;
        int accent = Theme.effectiveAccent(t, 0L);

        boolean closeHov = GuiUtil.hover(mx, my, ix + iw - pad - 16, y - 2, 16, 16);
        GuiUtil.fillRounded(ctx, ix + iw - pad - 16, y - 2, 16, 16, 8,
                closeHov ? (t.light ? 0x28000000 : 0x44FFFFFF) : (t.light ? 0x14000000 : 0x20FFFFFF));
        GuiUtil.centeredSmall(ctx, "x", ix + iw - pad - 8, y + 2, t.text);

        GuiUtil.heading(ctx, GuiUtil.trimHeading(m.name, cw - 54), ix + pad, y, t.text);
        drawFrostedToggle(ctx, t, ix + iw - pad - 48, y - 1, m.enabled ? 1f : 0f);
        y += 14;
        String subMeta = m.category.label + (m.hud ? " \u00B7 HUD" : "");
        GuiUtil.small(ctx, subMeta, ix + pad, y, accent);
        if (m.premium) {
            int proX = ix + pad + GuiUtil.smallWidth(subMeta) + 6;
            GuiUtil.fillRounded(ctx, proX, y - 2, 22, 11, 5, GuiUtil.alpha(t.warning, 42));
            GuiUtil.drawRoundedBorder(ctx, proX, y - 2, 22, 11, 5, GuiUtil.alpha(t.warning, 165));
            GuiUtil.centeredSmall(ctx, "PRO", proX + 11, y, t.warning);
        }
        y += 12;

        for (String line : wrap(m.description, cw, 4)) {
            GuiUtil.small(ctx, line, ix + pad, y, t.muted);
            y += 10;
        }
        y += 6;

        String keyTxt = bindingModule == m ? "Press any key (Esc = clear)..." : "Keybind: " + m.keyName();
        cardButton(ctx, ix + pad, y, cw, 20, keyTxt,
                bindingModule == m ? GuiUtil.alpha(accent, 55) : glassPillBg(t),
                bindingModule == m ? accent : t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 20));
        y += 26;

        if (m.hud) {
            ctx.fill(ix + pad, y, ix + iw - pad, y + 1, t.light ? 0x1E000000 : 0x26FFFFFF);
            y += 6;
            GuiUtil.small(ctx, "HUD LAYOUT", ix + pad, y, t.muted);
            y += 12;

            cardButton(ctx, ix + pad, y, cw, 18, "Background: " + (m.hudPanel ? "Frosted Glass" : "Minimal"),
                    glassPillBg(t), t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 22;

            cardButton(ctx, ix + pad, y, cw, 18, "Anchor: " + m.hudAnchorLabel(),
                    glassPillBg(t), t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 22;

            int half = (cw - 4) / 2;
            cardButton(ctx, ix + pad, y, half, 18, "Scale -",
                    glassPillBg(t), t.text, GuiUtil.hover(mx, my, ix + pad, y, half, 18));
            cardButton(ctx, ix + pad + half + 4, y, half, 18, "Scale + (" + String.format(Locale.ROOT, "%.1f", m.scale) + "x)",
                    glassPillBg(t), t.text, GuiUtil.hover(mx, my, ix + pad + half + 4, y, half, 18));
            y += 22;

            cardButton(ctx, ix + pad, y, cw, 18, "Reset Position",
                    glassPillBg(t), t.muted, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 24;
        }

        if (!m.settings.isEmpty()) {
            ctx.fill(ix + pad, y, ix + iw - pad, y + 1, t.light ? 0x1E000000 : 0x26FFFFFF);
            y += 6;
            GuiUtil.small(ctx, "SETTINGS", ix + pad, y, t.muted);
            y += 13;

            for (Setting s : m.settings) {
                if (!s.isVisible()) continue;
                boolean rowHover = GuiUtil.hover(mx, my, ix + pad, y, cw, 22);
                if (rowHover && s.description != null && !s.description.isEmpty()) {
                    pendingTooltip = wrap(s.description, 170, 3);
                }

                switch (s.type) {
                    case BOOL -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 36), ix + pad, y + 4, t.text);
                        drawFrostedToggle(ctx, t, ix + iw - pad - 28, y + 2, s.getBool() ? 1f : 0f);
                        y += 22;
                    }
                    case NUMBER -> {
                        String val = Setting.formatNumber(s.getNumber());
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 40), ix + pad, y, t.text);
                        GuiUtil.small(ctx, val, ix + iw - pad - GuiUtil.smallWidth(val), y, accent);
                        y += 11;
                        float frac = (float) ((s.getNumber() - s.getMin()) / Math.max(1e-6, s.getMax() - s.getMin()));
                        frac = MathHelper.clamp(frac, 0f, 1f);
                        GuiUtil.fillRounded(ctx, ix + pad, y + 3, cw, 4, 2, t.light ? 0x24000000 : 0x30FFFFFF);
                        GuiUtil.fillRounded(ctx, ix + pad, y + 3, Math.max(4, Math.round(cw * frac)), 4, 2, accent);
                        int knobX = ix + pad + Math.round((cw - 8) * frac);
                        GuiUtil.fillRounded(ctx, knobX, y + 1, 8, 8, 4, t.light ? t.text : 0xFFFFFFFF);
                        y += 15;
                    }
                    case MODE -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 76), ix + pad, y + 5, t.text);
                        String mode = s.getMode();
                        int mw = Math.max(58, GuiUtil.smallWidth(mode) + 14);
                        cardButton(ctx, ix + iw - pad - mw, y + 1, mw, 17, mode,
                                glassPillBg(t), accent,
                                GuiUtil.hover(mx, my, ix + iw - pad - mw, y + 1, mw, 17));
                        y += 23;
                    }
                    case COLOR -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 48), ix + pad, y + 4, t.text);
                        int swX = ix + iw - pad - 34;
                        GuiUtil.fillRounded(ctx, swX, y + 1, 34, 15, 5, s.getInt());
                        GuiUtil.drawRoundedBorder(ctx, swX, y + 1, 34, 15, 5, t.light ? GuiUtil.alpha(t.border, 200) : 0x70FFFFFF);
                        y += 22;
                    }
                    case TEXT -> {
                        GuiUtil.small(ctx, s.name, ix + pad, y, t.muted);
                        y += 11;
                        boolean active = editingTextSetting == s;
                        GuiUtil.fillRounded(ctx, ix + pad, y, cw, 18, 5, glassPillBg(t));
                        GuiUtil.drawRoundedBorder(ctx, ix + pad, y, cw, 18, 5, active ? accent : (t.light ? GuiUtil.alpha(t.border, 190) : 0x38FFFFFF));
                        String disp = s.getText().isEmpty() && !active ? "(empty)" : s.getText() + (active ? "_" : "");
                        GuiUtil.small(ctx, GuiUtil.trim(disp, cw - 10), ix + pad + 5, y + 5,
                                s.getText().isEmpty() && !active ? t.muted : t.text);
                        y += 24;
                    }
                    case ACTION -> {
                        cardButton(ctx, ix + pad, y, cw, 19, s.name,
                                GuiUtil.alpha(accent, 215), t.accentText,
                                GuiUtil.hover(mx, my, ix + pad, y, cw, 19));
                        y += 24;
                    }
                }
            }
        }

        if ("auto_text".equals(m.id)) {
            y = drawMacroEditor(ctx, t, ix + pad, y + 4, cw, mx, my);
        }

        if ("waypoints".equals(m.id) && !ConfigManager.waypoints.isEmpty()) {
            ctx.fill(ix + pad, y + 2, ix + iw - pad, y + 3, t.light ? 0x1E000000 : 0x26FFFFFF);
            y += 8;
            GuiUtil.small(ctx, "SAVED WAYPOINTS", ix + pad, y, t.muted);
            y += 12;
            for (int wi = 0; wi < ConfigManager.waypoints.size(); wi++) {
                ConfigManager.Waypoint wp = ConfigManager.waypoints.get(wi);
                GuiUtil.small(ctx, String.format(Locale.ROOT, "%s (%.0f, %.0f)", wp.name, wp.x, wp.z),
                        ix + pad, y + 3, t.text);
                cardButton(ctx, ix + iw - pad - 16, y, 16, 14, "x",
                        GuiUtil.alpha(t.danger, 50), t.danger,
                        GuiUtil.hover(mx, my, ix + iw - pad - 16, y, 16, 14));
                y += 18;
            }
        }

        int totalH = (y + inspectorScroll) - (iy + 12) + 14;
        maxInspectorScroll = Math.max(0, totalH - ih);
        inspectorScroll = MathHelper.clamp(inspectorScroll, 0, maxInspectorScroll);

        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, ix + iw - 4, iy + 6, ih - 12, inspectorScroll, totalH, ih);
    }

    private int drawMacroEditor(DrawContext ctx, Theme t, int x, int y, int w, int mx, int my) {
        ctx.fill(x, y, x + w, y + 1, t.light ? 0x1E000000 : 0x26FFFFFF);
        y += 6;
        GuiUtil.small(ctx, "MACROS (" + ConfigManager.macros.size() + ")", x, y, t.muted);
        y += 13;
        for (int i = 0; i < ConfigManager.macros.size(); i++) {
            ConfigManager.Macro mac = ConfigManager.macros.get(i);
            GuiUtil.glassCard(ctx, x, y, w, 40, 5, glassPillBg(t), 0x32FFFFFF, false);
            String kLabel = bindingMacroIdx == i ? "..." : GuiUtil.keyName(mac.key);
            cardButton(ctx, x + 4, y + 4, 54, 15, kLabel,
                    GuiUtil.alpha(t.panel, 210), bindingMacroIdx == i ? t.accent : t.text,
                    GuiUtil.hover(mx, my, x + 4, y + 4, 54, 15));
            cardButton(ctx, x + w - 20, y + 4, 16, 15, "x",
                    GuiUtil.alpha(t.danger, 50), t.danger, GuiUtil.hover(mx, my, x + w - 20, y + 4, 16, 15));

            boolean ed = editingMacroIdx == i;
            GuiUtil.fillRounded(ctx, x + 4, y + 22, w - 8, 14, 3, GuiUtil.alpha(t.bg, 200));
            if (ed) GuiUtil.drawRoundedBorder(ctx, x + 4, y + 22, w - 8, 14, 3, t.accent);
            String txt = mac.text.isEmpty() && !ed ? "Click to type message/command" : mac.text + (ed ? "_" : "");
            GuiUtil.small(ctx, GuiUtil.trim(txt, w - 14), x + 8, y + 25,
                    mac.text.isEmpty() && !ed ? t.muted : t.text);
            y += 44;
        }
        cardButton(ctx, x, y, w, 18, "+ Add macro",
                GuiUtil.alpha(t.accent, 45), t.accent, GuiUtil.hover(mx, my, x, y, w, 18));
        return y + 22;
    }

    private void renderHudEditor(DrawContext ctx, Theme t, int mx, int my) {
        ctx.fill(0, 0, width, height, GuiUtil.alpha(t.bg, 96));

        if (showGrid) {
            int gCol = 0x1EFFFFFF;
            for (int gx = 0; gx < width; gx += 25) ctx.fill(gx, 0, gx + 1, height, gCol);
            for (int gy = 0; gy < height; gy += 25) ctx.fill(0, gy, width, gy + 1, gCol);
            int accent = Theme.effectiveAccent(t, 0L);
            ctx.fill(width / 2, 0, width / 2 + 1, height, GuiUtil.alpha(accent, 90));
            ctx.fill(0, height / 2, width, height / 2 + 1, GuiUtil.alpha(accent, 90));
        }

        MinecraftClient mc = MinecraftClient.getInstance();
        ModuleManager.renderingHudEditor = true;
        try {
            for (Module m : ModuleManager.modules()) {
                if (!m.hud) continue;
                if (!m.enabled && !showDisabledHud) continue;
                m.measureHud(mc);
                int rx = m.resolvedX(width);
                int ry = m.resolvedY(height);
                ModuleManager.drawHudModule(ctx, m, rx, ry, m.scale, m.hudPanel, m == selectedHud);
            }
        } finally {
            ModuleManager.renderingHudEditor = false;
        }

        int tw = Math.min(404, Math.max(260, width - 20));
        int tx = (width - tw) / 2;
        int ty = 12;
        drawFrostedBox(ctx, t, tx, ty, tw, 30, 15, t.light ? 220 : 165,
                t.light ? GuiUtil.alpha(t.border, 195) : 0x52FFFFFF);
        int bx = tx + 8;
        drawQuickPill(ctx, t, bx, ty + 5, 52, 20, "Done", true, GuiUtil.hover(mx, my, bx, ty + 5, 52, 20));
        bx += 58;
        drawQuickPill(ctx, t, bx, ty + 5, 50, 20, showGrid ? "Grid" : "NoGrid", false, GuiUtil.hover(mx, my, bx, ty + 5, 50, 20));
        bx += 55;
        drawQuickPill(ctx, t, bx, ty + 5, 64, 20, snapToGrid ? "Snap 5px" : "Free", false, GuiUtil.hover(mx, my, bx, ty + 5, 64, 20));
        bx += 69;
        drawQuickPill(ctx, t, bx, ty + 5, 76, 20, showDisabledHud ? "Hide Off" : "Show All", false, GuiUtil.hover(mx, my, bx, ty + 5, 76, 20));
        bx += 81;
        cardButton(ctx, bx, ty + 5, 76, 20, "Reset All",
                GuiUtil.alpha(t.danger, 55), t.danger, GuiUtil.hover(mx, my, bx, ty + 5, 76, 20));

        if (selectedHud != null) {
            String info = selectedHud.name + "  ·  " + String.format(Locale.ROOT, "%.1fx", selectedHud.scale) + "  (Scroll to resize · Right-click to toggle)";
            GuiUtil.centeredSmall(ctx, info, width / 2, height - 18, t.text);
        } else {
            GuiUtil.centeredSmall(ctx, "Drag any HUD widget · Scroll to resize · Esc to return", width / 2, height - 18, t.muted);
        }
    }

    @Override
    protected boolean onMouseClicked(double rawMx, double rawMy, int btn) {
        if (hudEditor) {
            return handleHudEditorClick(rawMx, rawMy, btn);
        }

        float uiScale = computeUiScale();
        double mx = rawMx / uiScale;
        double my = rawMy / uiScale;
        int vw = virtualW(uiScale);
        int vh = virtualH(uiScale);

        if (pickerSetting != null && pickerClick(mx, my, btn, vw, vh)) {
            return true;
        }

        boolean drawerVisible = inspectorOpen && activeTab != Tab.THEMES && activeTab != Tab.COSMETICS
                && activeTab != Tab.REPLAYS && activeTab != Tab.SETTINGS && activeTab != Tab.SERVERS && selectedModule != null;
        Layout l = new Layout(vw, vh, drawerVisible);

        if (clickBottomDock(l, mx, my)) {
            return true;
        }

        if (activeTab == Tab.COSMETICS) {
            if (clickCosmeticsFrame(l, mx, my, btn)) return true;
            return super.onMouseClicked(rawMx, rawMy, btn);
        }
        if (activeTab == Tab.REPLAYS) {
            if (clickReplaysFrame(l, mx, my)) return true;
            return super.onMouseClicked(rawMx, rawMy, btn);
        }

        int hy = l.headerY;
        if (GuiUtil.hover(mx, my, l.closeX, hy + 2, 22, 22)) {
            close();
            return true;
        }
        if (GuiUtil.hover(mx, my, l.settingsX, hy + 2, 22, 22)) {
            activeTab = (activeTab == Tab.SETTINGS) ? Tab.ALL : Tab.SETTINGS;
            inspectorOpen = false;
            settingsScroll = 0;
            return true;
        }
        if (GuiUtil.hover(mx, my, l.maxFpsX, hy + 2, l.maxFpsW, 21)) {
            OptimizationEngine.applyMaxFpsPreset();
            showToast("Max FPS preset applied");
            return true;
        }
        if (GuiUtil.hover(mx, my, l.searchX, hy + 2, l.searchW, 21)) {
            if (!searchQuery.isEmpty() && mx >= l.searchX + l.searchW - 18) {
                searchQuery = "";
                gridScroll = 0;
                serversScroll = 0;
            }
            searchFocused = true;
            editingTextSetting = null;
            editingMacroIdx = -1;
            return true;
        }
        searchFocused = false;

        if (activeTab == Tab.THEMES) {
            return clickThemesView(l, mx, my);
        }
        if (activeTab == Tab.SERVERS) {
            return clickServersView(l, mx, my);
        }
        if (activeTab == Tab.SETTINGS) {
            return clickSettingsView(l, mx, my);
        }

        if (l.showDrawer && GuiUtil.hover(mx, my, l.drawerX, l.contentY, l.drawerW, l.contentH)) {
            if (clickInspectorDrawer(l, selectedModule, mx, my, btn)) return true;
        }

        List<Module> list = visibleModules();
        int gx = l.contentX;
        int gy = l.contentY;
        int gw = l.gridW - 6;
        int gh = l.contentH;
        if (GuiUtil.hover(mx, my, gx, gy, gw, gh)) {
            int cols = gridCols(gw);
            int gap = 7;
            int cardW = (gw - gap * (cols - 1)) / cols;
            int cardH = 66;

            for (int i = 0; i < list.size(); i++) {
                Module m = list.get(i);
                int cx = gx + (i % cols) * (cardW + gap);
                int cy = gy + (i / cols) * (cardH + gap) - gridScroll;
                if (!GuiUtil.hover(mx, my, cx, cy, cardW, cardH)) continue;

                if (btn == 1 || GuiUtil.hover(mx, my, cx + cardW - 38, cy + 6, 34, 18)) {
                    if (m.premium && !LauncherGuard.isPremium()) {
                        showToast(m.name + " requires LowCore PRO");
                        selectedModule = m;
                        inspectorOpen = true;
                        inspectorScroll = 0;
                        return true;
                    }
                    m.toggle();
                    return true;
                }

                List<QuickPill> pills = quickPillsFor(m);
                int px = cx + 9;
                int py = cy + cardH - 18;
                int maxPillRight = cx + cardW - 25;
                for (QuickPill p : pills) {
                    int pw = Math.min(maxPillRight - px, GuiUtil.smallWidth(p.label) + 12);
                    if (pw < 26) break;
                    if (GuiUtil.hover(mx, my, px, py, pw, 14)) {
                        if (p.isHudBg) {
                            m.hudPanel = !m.hudPanel;
                            ConfigManager.save();
                        } else if (p.setting != null) {
                            p.setting.toggle();
                        }
                        return true;
                    }
                    px += pw + 5;
                }

                if (selectedModule == m && inspectorOpen && GuiUtil.hover(mx, my, cx + cardW - 25, py - 2, 20, 18)) {
                    inspectorOpen = false;
                } else {
                    selectedModule = m;
                    inspectorOpen = true;
                    inspectorScroll = 0;
                    editingTextSetting = null;
                }
                return true;
            }
        }

        return super.onMouseClicked(rawMx, rawMy, btn);
    }

    private boolean clickBottomDock(Layout l, double mx, double my) {
        List<DockItem> items = dockItems();
        int[] widths = computeDockWidths(items, l.vw - 24);
        int dockW = 21;
        for (int w : widths) dockW += w + 3;

        int dx = (l.vw - dockW) / 2;
        int dy = l.dockY;
        int dh = l.dockH;
        if (!GuiUtil.hover(mx, my, dx, dy, dockW, dh)) return false;

        int ix = dx + 8;
        for (int i = 0; i < items.size(); i++) {
            if (i == DOCK_LEFT.length) ix += 8;
            DockItem item = items.get(i);
            int iw = widths[i];
            if (GuiUtil.hover(mx, my, ix, dy + 2, iw, dh - 4)) {
                if (item.isHudBtn) {
                    hudEditor = true;
                } else {
                    activeTab = item.tab;
                    gridScroll = 0;
                    replayScroll = 0;
                    settingsScroll = 0;
                    serversScroll = 0;
                    if (activeTab == Tab.THEMES || activeTab == Tab.COSMETICS || activeTab == Tab.REPLAYS
                            || activeTab == Tab.SETTINGS || activeTab == Tab.SERVERS) {
                        inspectorOpen = false;
                    }
                    if (activeTab == Tab.SERVERS) {
                        savedServerCache.clear();
                        cachedServerList = null;
                        serversInitialPinged = false;
                    }
                }
                return true;
            }
            ix += iw + 3;
        }
        return true;
    }

    private boolean clickThemesView(Layout l, double mx, double my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;
        if (!GuiUtil.hover(mx, my, gx, gy, gw, gh)) return false;

        int barY = gy - themeScroll;
        int thirdW = (gw - 24) / 3;
        int halfW = (gw - 18) / 2;

        if (GuiUtil.hover(mx, my, gx + 6, barY + 6, thirdW, 19)) {
            ConfigManager.setCustomFont(!ConfigManager.useCustomFont());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 12 + thirdW, barY + 6, thirdW, 19)) {
            float cur = ConfigManager.menuScale();
            float next = cur <= 0.05f ? 0.85f : (cur < 0.95f ? 1.0f : (cur < 1.08f ? 1.15f : 0.0f));
            ConfigManager.setMenuScale(next);
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 18 + thirdW * 2, barY + 6, thirdW, 19)) {
            if (!LauncherGuard.isPremium()) {
                showToast("Chroma RGB requires LowCore PRO");
                return true;
            }
            ConfigManager.setChroma(!ConfigManager.isChroma());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 6, barY + 29, halfW, 19)) {
            if (!LauncherGuard.isPremium()) {
                showToast("Profile Share Codes require LowCore PRO");
                return true;
            }
            String code = ConfigManager.exportProfileCode();
            var kb = MinecraftClient.getInstance().keyboard;
            if (!code.isEmpty() && kb != null) {
                kb.setClipboard(code);
                showToast("Copied Profile Code (LC1) to clipboard");
            }
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 12 + halfW, barY + 29, halfW, 19)) {
            if (!LauncherGuard.isPremium()) {
                showToast("Profile Share Codes require LowCore PRO");
                return true;
            }
            var kb = MinecraftClient.getInstance().keyboard;
            String clip = kb != null ? kb.getClipboard() : "";
            boolean ok = ConfigManager.importProfileCode(clip);
            showToast(ok ? "Loaded Profile Code successfully" : "No valid LC1 Profile Code in clipboard");
            return true;
        }

        int startY = gy + 54 + 10;
        int cols = gw >= 540 ? 3 : (gw >= 320 ? 2 : 1);
        int gap = 10;
        int cardW = (gw - gap * (cols - 1)) / cols;
        int cardH = 76;
        for (int i = 0; i < Theme.ALL.size(); i++) {
            int cx = gx + (i % cols) * (cardW + gap);
            int cy = startY + (i / cols) * (cardH + gap) - themeScroll;
            if (GuiUtil.hover(mx, my, cx, cy, cardW, cardH)) {
                Theme picked = Theme.ALL.get(i);
                if (picked.isLockedForCurrentUser()) {
                    showToast(picked.seasonal
                            ? "Christmas holiday access ended Jan 2 — LowCore PRO keeps it year-round"
                            : (picked.name + " requires LowCore PRO"));
                    return true;
                }
                ConfigManager.setThemeId(picked.id);
                return true;
            }
        }
        return false;
    }

    private boolean clickServersView(Layout l, double mx, double my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;
        if (!GuiUtil.hover(mx, my, gx, gy, gw, gh)) return false;

        int cx = gx;
        int cy = gy;
        for (String cat : ServerDirectory.CATEGORIES) {
            int pw = GuiUtil.smallWidth(cat) + 14;
            if (cx > gx && cx + pw > gx + gw) {
                cx = gx;
                cy += 18;
            }
            if (GuiUtil.hover(mx, my, cx, cy, pw, 16)) {
                selectedServerCategory = cat;
                serversScroll = 0;
                cachedServerList = null;
                return true;
            }
            cx += pw + 4;
        }

        int actionY = cy + 20;
        int vanW = 66;
        int refW = 50;
        String sortLabel = "Sort: " + serverSort.label();
        int sortW = Math.max(72, GuiUtil.smallWidth(sortLabel) + 14);
        int vanX = gx + gw - vanW;
        int refX = vanX - 4 - refW;
        int sortX = refX - 4 - sortW;
        if (GuiUtil.hover(mx, my, sortX, actionY, sortW, 18)) {
            serverSort = serverSort.next();
            serversScroll = 0;
            cachedServerList = null;
            return true;
        }
        if (GuiUtil.hover(mx, my, refX, actionY, refW, 18)) {
            ServerDirectory.refreshAll(visibleServers());
            cachedServerList = null;
            serversInitialPinged = true;
            showToast("Refreshing server ping status...");
            return true;
        }
        if (GuiUtil.hover(mx, my, vanX, actionY, vanW, 18)) {
            VersionMenuBridge.openMultiplayer(this);
            return true;
        }
        if (ServerDirectory.looksLikeIp(searchQuery)) {
            String djLabel = "Direct Join: " + searchQuery.trim();
            int djW = Math.min(Math.max(48, sortX - gx - 6), Math.max(92, GuiUtil.smallWidth(djLabel) + 18));
            if (GuiUtil.hover(mx, my, gx, actionY, djW, 18)) {
                String ip = searchQuery.trim();
                VersionMenuBridge.joinServerDirect(this, ip, ip);
                return true;
            }
        }

        int listY = actionY + 23;
        int listH = Math.max(40, (gy + gh) - listY);
        if (!GuiUtil.hover(mx, my, gx, listY, gw, listH)) return false;

        List<ServerDirectory.Entry> list = visibleServers();
        int rowH = 42;
        int gap = 6;
        int cardW = gw - 8;
        for (int i = 0; i < list.size(); i++) {
            ServerDirectory.Entry e = list.get(i);
            int ry = listY + i * (rowH + gap) - serversScroll;
            if (ry + rowH < listY || ry > listY + listH) continue;
            if (!GuiUtil.hover(mx, my, gx, ry, cardW, rowH)) continue;

            int joinW = 40;
            int addW = 44;
            int favW = 20;
            int joinX = gx + cardW - 7 - joinW;
            int addX = joinX - 4 - addW;
            int favX = addX - 4 - favW;

            if (GuiUtil.hover(mx, my, favX, ry + 11, favW, 20)) {
                boolean nowFav = ConfigManager.toggleFavoriteServer(e.address());
                cachedServerList = null;
                showToast(nowFav ? ("Starred " + e.name()) : ("Unstarred " + e.name()));
                return true;
            }
            if (GuiUtil.hover(mx, my, addX, ry + 11, addW, 20)) {
                boolean added = VersionMenuBridge.addServerToList(e.name(), e.address());
                savedServerCache.put(e.address().trim().toLowerCase(Locale.ROOT), true);
                showToast(added ? ("Added " + e.name() + " to server list") : (e.name() + " already saved"));
                return true;
            }
            if (GuiUtil.hover(mx, my, joinX, ry + 11, joinW, 20) || GuiUtil.hover(mx, my, gx, ry, cardW, rowH)) {
                VersionMenuBridge.joinServerDirect(this, e.name(), e.address());
                return true;
            }
        }
        return false;
    }

    private boolean clickSettingsView(Layout l, double mx, double my) {
        int gx = l.contentX;
        int gy = l.titleY;
        int gw = l.contentW - 6;
        int gh = l.dockY - gy - 10;
        if (!GuiUtil.hover(mx, my, gx, gy, gw, gh)) return false;

        int y = gy - settingsScroll;
        int card1H = 148;
        int halfW = (gw - 26) / 2;
        int thirdW = (gw - 32) / 3;

        if (GuiUtil.hover(mx, my, gx + 10, y + 28, halfW, 20)) {
            ConfigManager.setMainMenuDark(!ConfigManager.isMainMenuDark());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 16 + halfW, y + 28, halfW, 20)) {
            boolean nextVanilla = !ConfigManager.isMainMenuVanillaLook();
            ConfigManager.setMainMenuVanillaLook(nextVanilla);
            showToast(nextVanilla ? "Switched Main Menu to Vanilla look" : "Enabled LowCore Custom Main Menu");
            return true;
        }
        int sy = y + 54;
        for (int i = 0; i < 3; i++) {
            int sx = gx + 10 + i * (thirdW + 6);
            if (GuiUtil.hover(mx, my, sx, sy, thirdW, 46)) {
                ConfigManager.setMainMenuStyle(i);
                return true;
            }
        }
        int py = y + 106;
        if (GuiUtil.hover(mx, my, gx + 10, py, thirdW, 18)) {
            ConfigManager.setMainMenuShowPlayer(!ConfigManager.isMainMenuShowPlayer());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 16 + thirdW, py, thirdW, 18)) {
            ConfigManager.setMainMenuShowWidget(!ConfigManager.isMainMenuShowWidget());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 22 + thirdW * 2, py, thirdW, 18)) {
            ConfigManager.setMainMenuShowPrompt(!ConfigManager.isMainMenuShowPrompt());
            return true;
        }
        int ay = y + 128;
        if (GuiUtil.hover(mx, my, gx + 10, ay, gw - 20, 16)) {
            ConfigManager.resetMainMenuDefaults();
            showToast("Reset Main Menu defaults");
            return true;
        }

        int y2 = y + card1H + 8;
        if (GuiUtil.hover(mx, my, gx + 10, y2 + 27, halfW, 19)) {
            ConfigManager.setCustomFont(!ConfigManager.useCustomFont());
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 16 + halfW, y2 + 27, halfW, 19)) {
            float cur = ConfigManager.menuScale();
            float next = cur <= 0.05f ? 0.85f : (cur < 0.95f ? 1.0f : (cur < 1.08f ? 1.15f : 0.0f));
            ConfigManager.setMenuScale(next);
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 10, y2 + 50, halfW, 19)) {
            boolean next = !ConfigManager.isProCosmeticFirstPerson();
            ConfigManager.setProCosmeticFirstPerson(next);
            showToast("Cosmetic Particles in 1st Person: " + (next ? "ON" : "OFF"));
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 16 + halfW, y2 + 50, halfW, 19)) {
            hudEditor = true;
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 10, y2 + 73, thirdW, 19)) {
            activeTab = Tab.COSMETICS;
            inspectorOpen = false;
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 16 + thirdW, y2 + 73, thirdW, 19)) {
            activeTab = Tab.THEMES;
            inspectorOpen = false;
            return true;
        }
        if (GuiUtil.hover(mx, my, gx + 22 + thirdW * 2, y2 + 73, thirdW, 19)) {
            Module mm = ModuleManager.get("custom_main_menu");
            if (mm != null) {
                selectedModule = mm;
                activeTab = Tab.ALL;
                inspectorOpen = true;
                inspectorScroll = 0;
            }
            return true;
        }
        return false;
    }

    private boolean clickCosmeticsFrame(Layout l, double mx, double my, int btn) {
        int fw = Math.min(l.contentW, 540);
        int fh = Math.min(l.dockY - 20, 296);
        int fx = (l.vw - fw) / 2;
        int fy = Math.max(10, (l.dockY - fh) / 2);

        if (presetNameModalOpen) {
            int mw = Math.min(280, fw - 36);
            int mh = 104;
            int mox = fx + (fw - mw) / 2;
            int moy = fy + (fh - mh) / 2;
            int bw = 82;
            int saveBx = mox + mw - 14 - bw;
            int cancelBx = saveBx - 8 - 68;
            int by = moy + 72;
            if (GuiUtil.hover(mx, my, cancelBx, by, 68, 22)) {
                presetNameModalOpen = false;
                return true;
            }
            if (GuiUtil.hover(mx, my, saveBx, by, bw, 22)) {
                confirmSavePreset();
                return true;
            }
            if (!GuiUtil.hover(mx, my, mox, moy, mw, mh)) {
                presetNameModalOpen = false;
            }
            return true;
        }

        if (GuiUtil.hover(mx, my, fx + 14, fy + 14, 22, 22)) {
            activeTab = Tab.ALL;
            return true;
        }

        if (cosmeticSubTab != 2) {
            boolean hdrSkins = cosmeticSubTab == 1;
            String badge = hdrSkins
                    ? (SkinManager.enabled() ? "Skin Active" : "Default Skin")
                    : (CapeManager.enabled() ? "Cape Active" : "No Cape");
            int badgeRightX = fx + fw - 16 - GuiUtil.smallWidth(badge);
            String saveLbl = "Save Preset";
            int saveW = GuiUtil.smallWidth(saveLbl) + 14;
            int saveX = badgeRightX - 8 - saveW;
            int saveY = fy + 15;
            if (GuiUtil.hover(mx, my, saveX, saveY, saveW, 18)) {
                openSavePresetModal(SkinManager.hasSkin(), CapeManager.hasCape());
                return true;
            }
        }

        int innerY = fy + 48;
        int innerH = fh - 62;
        int leftW = MathHelper.clamp(fw / 3, 132, 210);
        int leftX = fx + 16;
        int rightX = leftX + leftW + 14;
        int rightW = fw - leftW - 46;

        if (btn == 0 && GuiUtil.hover(mx, my, leftX, innerY, leftW, innerH)) {
            draggingWardrobeChar = true;
            wardrobeLastDragX = mx;
            return true;
        }

        if (GuiUtil.hover(mx, my, rightX, innerY, 44, 18)) {
            cosmeticSubTab = 0;
            lastWardrobeSubTab = 0;
            wardrobeYaw = 152f;
            wardrobeDirty3d = true;
            lastPreviewRef = null;
            return true;
        }
        if (GuiUtil.hover(mx, my, rightX + 47, innerY, 44, 18)) {
            cosmeticSubTab = 1;
            lastWardrobeSubTab = 1;
            wardrobeYaw = 22f;
            wardrobeDirty3d = true;
            lastPreviewRef = null;
            return true;
        }
        if (GuiUtil.hover(mx, my, rightX + 94, innerY, 50, 18)) {
            cosmeticSubTab = 2;
            lastWardrobeSubTab = 2;
            wardrobeYaw = 22f;
            wardrobeDirty3d = true;
            lastPreviewRef = null;
            return true;
        }

        boolean isSkins = cosmeticSubTab == 1;
        boolean isFx = cosmeticSubTab == 2;
        if (isSkins) {
            String[] models = {"Classic", "Slim"};
            int pillX = rightX + 149;
            for (int i = 0; i < 2; i++) {
                int pw = GuiUtil.smallWidth(models[i]) + 14;
                if (pillX + pw > rightX + rightW) break;
                if (GuiUtil.hover(mx, my, pillX, innerY, pw, 18)) {
                    SkinManager.setSlim(i == 1);
                    wardrobeDirty3d = true;
                    return true;
                }
                pillX += pw + 4;
            }
        } else if (isFx) {
            int pillX = rightX + 149;
            String fpLbl = "1st Person";
            int fpW = GuiUtil.smallWidth(fpLbl) + 12;
            if (pillX + fpW <= rightX + rightW) {
                if (GuiUtil.hover(mx, my, pillX, innerY, fpW, 18)) {
                    boolean next = !ConfigManager.isProCosmeticFirstPerson();
                    ConfigManager.setProCosmeticFirstPerson(next);
                    showToast("Cosmetic Particles in 1st Person: " + (next ? "ON" : "OFF"));
                    return true;
                }
                pillX += fpW + 4;
            }
            String testLbl = "Test FX";
            int testW = GuiUtil.smallWidth(testLbl) + 12;
            if (pillX + testW <= rightX + rightW) {
                if (GuiUtil.hover(mx, my, pillX, innerY, testW, 18)) {
                    if (!LauncherGuard.isPremium()) {
                        showToast("3D & Kill/Pop FX requires LowCore PRO");
                        return true;
                    }
                    Module pcMod = ModuleManager.get("pro_cosmetics");
                    if (pcMod != null && !pcMod.enabled) pcMod.setEnabled(true);
                    Setting sPop = pcMod != null ? pcMod.setting("popEffect") : null;
                    int fxMode = (sPop != null && sPop.getInt() > 0) ? sPop.getInt() : 1;
                    String fxName = (sPop != null && sPop.getInt() > 0) ? sPop.getMode() : "Lightning";
                    wardrobeFxFlashUntilMs = System.currentTimeMillis() + 1400L;
                    wardrobeDirty3d = true;
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc != null && mc.player != null && mc.world != null) {
                        VersionCosmeticBridge.spawnKillOrPopFx(mc, mc.player.getX(), mc.player.getY() + 0.3, mc.player.getZ(), fxMode, true);
                        close();
                        showToast("Spawned " + fxName + " FX in-world");
                    } else {
                        showToast("Previewing FX aura (join a world for 3D particles)");
                    }
                    return true;
                }
                pillX += testW + 4;
            }
            int availSync = rightX + rightW - pillX;
            if (availSync >= 30) {
                String syncLbl = availSync >= 78 ? "Sync Launcher" : "Sync";
                int syncW = Math.min(availSync, GuiUtil.smallWidth(syncLbl) + 12);
                if (syncW >= 30 && GuiUtil.hover(mx, my, pillX, innerY, syncW, 18)) {
                    SkinManager.syncFromLauncher();
                    wardrobeDirty3d = true;
                    showToast("Synced cosmetics from LowCore Launcher");
                    return true;
                }
            }
        } else {
            String[] fits = {"Fit", "Fill", "Stretch"};
            int pillX = rightX + 149;
            for (int i = 0; i < 3; i++) {
                int pw = GuiUtil.smallWidth(fits[i]) + 12;
                if (pillX + pw > rightX + rightW) break;
                if (GuiUtil.hover(mx, my, pillX, innerY, pw, 18)) {
                    CapeManager.setFitMode(i);
                    wardrobeDirty3d = true;
                    return true;
                }
                pillX += pw + 4;
            }
            String mirrorLbl = "Mirror";
            int mirrorW = GuiUtil.smallWidth(mirrorLbl) + 12;
            if (pillX + 2 + mirrorW <= rightX + rightW && GuiUtil.hover(mx, my, pillX + 2, innerY, mirrorW, 18)) {
                boolean next = !CapeManager.isMirrored();
                CapeManager.setMirrored(next);
                wardrobeDirty3d = true;
                showToast("Mirror Cape: " + (next ? "ON" : "OFF"));
                return true;
            }
        }

        int gridY = innerY + 26;
        int gridH = innerH - 26;

        if (isFx) {
            int cols = rightW >= 230 ? 2 : 1;
            int gap = 5;
            int tileW = cols == 2 ? (rightW - gap) / 2 : rightW;
            int tileH = Math.min(54, Math.max(40, (gridH - gap * 3) / 4));
            Module pcMod = ModuleManager.get("pro_cosmetics");

            for (int i = 0; i < 8; i++) {
                int tx = rightX + (i % cols) * (tileW + gap);
                int ty = gridY + (i / cols) * (tileH + gap);
                if (ty + tileH > innerY + innerH + 2) continue;
                if (!GuiUtil.hover(mx, my, tx, ty, tileW, tileH)) continue;

                if (i == 7) {
                    SkinManager.syncFromLauncher();
                    wardrobeDirty3d = true;
                    showToast("Synced cosmetics from LowCore Launcher");
                    return true;
                }
                if (!LauncherGuard.isPremium()) {
                    if (ConfigManager.isChristmasHatUnlocked() && (i == 0 || i == 1)) {
                        if (pcMod != null) {
                            Setting s3 = pcMod.setting("cosmetic3d");
                            int next = (s3 != null && s3.getInt() == 6) ? 0 : 6;
                            if (s3 != null) s3.setValue(next);
                            pcMod.setEnabled(next == 6);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                            wardrobeDirty3d = true;
                            showToast(next == 6 ? "Santa Hat equipped! (GitHub Star Reward)" : "Santa Hat unequipped");
                        }
                        return true;
                    }
                    showToast(ConfigManager.isChristmasHatUnlocked()
                            ? "Full 3D Studio & FX requires LowCore PRO (Santa Hat unlocked!)"
                            : "Star LowCore on GitHub in the Launcher to unlock the Santa Hat!");
                    return true;
                }
                if (pcMod == null) return true;

                Setting sEly = pcMod.setting("elytraSync");
                Setting s3d = pcMod.setting("cosmetic3d");
                Setting sCol = pcMod.setting("cosmeticColor");
                Setting sPop = pcMod.setting("popEffect");
                Setting sHit = pcMod.setting("hitColorEnabled");
                Setting sHitCol = pcMod.setting("hitColor");
                Setting sGlint = pcMod.setting("glintEnabled");
                Setting sGlintCol = pcMod.setting("glintColor");
                Setting sChroma = pcMod.setting("glintChroma");

                switch (i) {
                    case 0 -> {
                        pcMod.toggle();
                        ConfigManager.applyProCosmeticsFromModule(pcMod);
                        showToast(pcMod.enabled ? "3D Cosmetics & FX enabled" : "3D Cosmetics & FX disabled");
                    }
                    case 1 -> {
                        if (s3d != null) {
                            s3d.cycle();
                            if (s3d.getInt() > 0 && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                            showToast("3D Accessory: " + s3d.getMode());
                        }
                    }
                    case 2 -> {
                        if (sCol != null) {
                            if (!pcMod.enabled) pcMod.setEnabled(true);
                            openPicker(sCol, (int) mx - 78, (int) my - 10, l.vw, l.vh);
                        }
                    }
                    case 3 -> {
                        if (sEly != null) {
                            sEly.toggle();
                            if (sEly.getBool() && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                        }
                    }
                    case 4 -> {
                        if (sPop != null) {
                            sPop.cycle();
                            if (sPop.getInt() > 0 && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                            showToast("Kill & Pop FX: " + sPop.getMode());
                        }
                    }
                    case 5 -> {
                        boolean swatchHit = GuiUtil.hover(mx, my, tx + tileW - 56, ty + 4, 21, 19) || btn == 1;
                        if (swatchHit && sHitCol != null) {
                            if (!pcMod.enabled) pcMod.setEnabled(true);
                            if (sHit != null && !sHit.getBool()) sHit.setValue(true);
                            openPicker(sHitCol, (int) mx - 78, (int) my - 10, l.vw, l.vh);
                        } else if (sHit != null) {
                            sHit.toggle();
                            if (sHit.getBool() && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                        }
                    }
                    case 6 -> {
                        if (btn == 1 && sChroma != null) {
                            sChroma.toggle();
                            if (sChroma.getBool() && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                            showToast("Chroma Glint: " + (sChroma.getBool() ? "ON" : "OFF"));
                        } else if (GuiUtil.hover(mx, my, tx + tileW - 56, ty + 4, 21, 19) && sGlintCol != null) {
                            if (!pcMod.enabled) pcMod.setEnabled(true);
                            if (sGlint != null && !sGlint.getBool()) sGlint.setValue(true);
                            openPicker(sGlintCol, (int) mx - 78, (int) my - 10, l.vw, l.vh);
                        } else if (sGlint != null) {
                            sGlint.toggle();
                            if (sGlint.getBool() && !pcMod.enabled) pcMod.setEnabled(true);
                            ConfigManager.applyProCosmeticsFromModule(pcMod);
                        }
                    }
                }
                wardrobeDirty3d = true;
                return true;
            }
            wardrobeDirty3d = true;
            return false;
        }

        int cols = rightW >= 250 ? 2 : 1;
        int gap = 9;
        int tileW = cols == 2 ? (rightW - gap) / 2 : rightW;
        int tileH = Math.min(68, Math.max(46, (gridH - gap * 2) / 3));
        int tileCount = 6;

        for (int i = 0; i < tileCount; i++) {
            int tx = rightX + (i % cols) * (tileW + gap);
            int ty = gridY + (i / cols) * (tileH + gap);
            if (!GuiUtil.hover(mx, my, tx, ty, tileW, tileH)) continue;
            wardrobeDirty3d = true;
            if (isSkins) {
                switch (i) {
                    case 0 -> SkinManager.setEnabled(!SkinManager.enabled());
                    case 1 -> SkinManager.browseAndImport();
                    case 2 -> {
                        SkinManager.syncFromLauncher();
                        showToast("Synced skin & cosmetics from LowCore Launcher");
                    }
                    case 3 -> SkinManager.openFolder();
                    case 4 -> SkinManager.clear();
                    case 5 -> openSavePresetModal(true, CapeManager.hasCape());
                }
            } else {
                switch (i) {
                    case 0 -> CapeManager.setEnabled(!CapeManager.enabled());
                    case 1 -> CapeManager.browseAndImport();
                    case 2 -> {
                        if (!LauncherGuard.isPremium()) {
                            showToast("URL cape import requires LowCore PRO");
                            return true;
                        }
                        var kb = MinecraftClient.getInstance().keyboard;
                        String clip = kb != null ? kb.getClipboard() : "";
                        CapeManager.importFromUrl(clip);
                    }
                    case 3 -> {
                        SkinManager.syncFromLauncher();
                        showToast("Synced capes & cosmetics from LowCore Launcher");
                    }
                    case 4 -> CapeManager.openFolder();
                    case 5 -> CapeManager.clear();
                }
            }
            return true;
        }
        return false;
    }

    private void openSavePresetModal(boolean includeSkin, boolean includeCape) {
        boolean hasS = includeSkin && SkinManager.hasSkin();
        boolean hasC = includeCape && CapeManager.hasCape();
        if (!hasS && !hasC) {
            hasS = SkinManager.hasSkin();
            hasC = CapeManager.hasCape();
        }
        if (!hasS && !hasC) {
            showToast("Equip a custom skin or cape first!");
            return;
        }
        this.presetSaveIncludeSkin = hasS;
        this.presetSaveIncludeCape = hasC;
        this.presetNameInput = (hasS && hasC) ? "My Look" : (hasS ? "My Skin" : "My Cape");
        this.presetNameModalOpen = true;
        this.searchFocused = false;
        this.editingTextSetting = null;
        this.editingMacroIdx = -1;
    }

    private void confirmSavePreset() {
        String msg = CosmeticPresetManager.savePreset(presetNameInput, presetSaveIncludeSkin, presetSaveIncludeCape);
        presetNameModalOpen = false;
        showToast(msg);
    }

    private boolean clickReplaysFrame(Layout l, double mx, double my) {
        int fw = Math.min(l.contentW, 560);
        int fh = Math.min(l.dockY - 16, 336);
        int fx = (l.vw - fw) / 2;
        int fy = Math.max(8, (l.dockY - fh) / 2);

        if (GuiUtil.hover(mx, my, fx + 14, fy + 14, 22, 22)) {
            activeTab = Tab.ALL;
            return true;
        }

        int barX = fx + 16;
        int barY = fy + 44;
        int barW = fw - 32;
        int barH = 48;
        int rx = barX + barW - 10;
        int btnY = barY + 12;
        int btnH = 24;
        int openW = 68;
        int markW = 68;
        int recW = 72;
        int openX = rx - openW;
        int markX = openX - 6 - markW;
        int recX = markX - 6 - recW;

        Module rep = ModuleManager.get("replay_recorder");
        Path replayDir = ReplayEngine.replayDirectory(FabricLoader.getInstance().getGameDir());
        if (GuiUtil.hover(mx, my, recX, btnY, recW, btnH)) {
            if (ReplayEngine.isRecording()) {
                ReplayEngine.stopRecording();
                lastReplayScanMs = 0L;
                showToast("Screen video saved to lowcore_replays");
            } else {
                boolean ok = ClientState.startReplaySession(MinecraftClient.getInstance(), true);
                String fmtLbl = (rep != null && rep.setting("videoFormat") != null && ReplayEngine.isFfmpegAvailable(replayDir))
                        ? rep.setting("videoFormat").getMode() : "AVI";
                showToast(ok ? "Screen recording started (" + fmtLbl + ")" : "Join a world to start recording");
            }
            return true;
        }
        if (GuiUtil.hover(mx, my, markX, btnY, markW, btnH)) {
            if (ReplayEngine.bookmark("Clip Bookmark #" + (ReplayEngine.recordedBookmarks() + 1))) {
                showToast("Bookmark dropped at " + formatReplayDur(ReplayEngine.elapsedMs()));
            } else {
                showToast("Start recording first to drop a bookmark");
            }
            return true;
        }
        if (GuiUtil.hover(mx, my, openX, btnY, openW, btnH)) {
            openReplayFolder(replayDir);
            showToast("Opened lowcore_replays folder");
            return true;
        }

        // Interactive Recorder Options strip click handling
        int optX = fx + 16;
        int optY = barY + barH + 8;
        int optW = fw - 32;
        int optH = 62;
        int padX = 8;
        int gapX = 5;
        int row1Y = optY + 15;
        int row2Y = optY + 38;
        int pillH = 19;

        int r1Count = 5;
        int r1W = (optW - padX * 2 - gapX * (r1Count - 1)) / r1Count;
        for (int i = 0; i < r1Count; i++) {
            int px = optX + padX + i * (r1W + gapX);
            if (GuiUtil.hover(mx, my, px, row1Y, r1W, pillH)) {
                switch (i) {
                    case 0 -> {
                        boolean v = toggleBoolSetting(rep, "recordLowCoreHud", true);
                        showToast("Show LowCore HUD in Rec: " + (v ? "ON" : "OFF"));
                    }
                    case 1 -> {
                        cycleModeSetting(rep, "hz");
                        showToast("Frame Rate: " + (rep != null && rep.setting("hz") != null ? rep.setting("hz").getMode() : "20 FPS"));
                    }
                    case 2 -> {
                        cycleModeSetting(rep, "res");
                        showToast("Resolution: " + (rep != null && rep.setting("res") != null ? rep.setting("res").getMode() : "720p"));
                    }
                    case 3 -> {
                        cycleModeSetting(rep, "quality");
                        showToast("Quality: " + (rep != null && rep.setting("quality") != null ? rep.setting("quality").getMode() : "78%"));
                    }
                    case 4 -> {
                        cycleModeSetting(rep, "videoFormat");
                        String fmt = rep != null && rep.setting("videoFormat") != null ? rep.setting("videoFormat").getMode() : "MP4";
                        showToast("Format: " + fmt + (ReplayEngine.isFfmpegAvailable(replayDir) || "AVI".equalsIgnoreCase(fmt) ? "" : " (needs FFmpeg, falls back to AVI)"));
                    }
                }
                return true;
            }
        }

        int r2Count = 6;
        int r2W = (optW - padX * 2 - gapX * (r2Count - 1)) / r2Count;
        for (int i = 0; i < r2Count; i++) {
            int px = optX + padX + i * (r2W + gapX);
            if (GuiUtil.hover(mx, my, px, row2Y, r2W, pillH)) {
                switch (i) {
                    case 0 -> {
                        cycleModeSetting(rep, "audioSource");
                        showToast("Audio Source: " + (rep != null && rep.setting("audioSource") != null ? rep.setting("audioSource").getMode() : "Game + Mic"));
                    }
                    case 1 -> {
                        boolean v = toggleBoolSetting(rep, "muteGameplay", false);
                        showToast("Gameplay Audio: " + (v ? "MUTED" : "ON"));
                    }
                    case 2 -> {
                        boolean v = toggleBoolSetting(rep, "muteMic", false);
                        showToast("Microphone: " + (v ? "MUTED" : "ON"));
                    }
                    case 3 -> {
                        boolean v = toggleBoolSetting(rep, "pauseWhenUnfocused", true);
                        showToast("Alt-Tab Pause: " + (v ? "ON" : "OFF"));
                    }
                    case 4 -> {
                        boolean v = toggleBoolSetting(rep, "showIndicator", true);
                        showToast("REC Badge: " + (v ? "ON" : "OFF"));
                    }
                    case 5 -> {
                        boolean v = toggleBoolSetting(rep, "autoStopOnDisconnect", true);
                        showToast("Auto-Stop on Disconnect: " + (v ? "ON" : "OFF"));
                    }
                }
                return true;
            }
        }

        int listX = fx + 16;
        int listY = optY + optH + 9;
        int listW = fw - 32;
        int scrollY = listY + 13;
        int scrollH = Math.max(40, (fy + fh - 12) - scrollY);
        if (GuiUtil.hover(mx, my, listX, scrollY, listW, scrollH)) {
            List<ReplayEngine.ReplaySummary> clips = getCachedReplays(replayDir, false);
            int rowH = 38;
            int gap = 6;
            int cardW = listW - 10;
            for (int i = 0; i < clips.size(); i++) {
                int ry = scrollY + i * (rowH + gap) - replayScroll;
                if (ry + rowH < scrollY || ry > scrollY + scrollH) continue;
                int delX = listX + cardW - 54;
                int delY = ry + 9;
                if (GuiUtil.hover(mx, my, delX, delY, 46, 20)) {
                    String fn = clips.get(i).file;
                    if (ReplayEngine.deleteReplay(replayDir, fn)) {
                        lastReplayScanMs = 0L;
                        showToast("Deleted " + fn);
                    }
                    return true;
                }
            }
        }
        return GuiUtil.hover(mx, my, fx, fy, fw, fh);
    }

    private List<ReplayEngine.ReplaySummary> getCachedReplays(Path replayDir, boolean force) {
        long now = System.currentTimeMillis();
        if (force || (now - lastReplayScanMs) >= 1500L) {
            cachedReplayClips = ReplayEngine.listReplays(replayDir);
            lastReplayScanMs = now;
        }
        return cachedReplayClips;
    }

    private static void openReplayFolder(Path dir) {
        try {
            java.nio.file.Files.createDirectories(dir);
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String abs = dir.toAbsolutePath().toString();
            if (os.contains("win")) {
                new ProcessBuilder("explorer.exe", abs).start();
            } else if (os.contains("mac") || os.contains("darwin")) {
                new ProcessBuilder("open", abs).start();
            } else {
                new ProcessBuilder("xdg-open", abs).start();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String formatReplayDur(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long min = sec / 60L;
        long rem = sec % 60L;
        return String.format(Locale.ROOT, "%02d:%02d", min, rem);
    }

    private static String formatReplaySize(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private boolean clickInspectorDrawer(Layout l, Module m, double mx, double my, int btn) {
        if (m == null) return false;
        int ix = l.drawerX, iy = l.contentY, iw = l.drawerW;
        int y = iy + 12 - inspectorScroll;
        int pad = 11, cw = iw - pad * 2;

        if (GuiUtil.hover(mx, my, ix + iw - pad - 18, y - 4, 20, 20)) {
            inspectorOpen = false;
            return true;
        }
        if (GuiUtil.hover(mx, my, ix + iw - pad - 50, y - 3, 32, 18)) {
            if (m.premium && !LauncherGuard.isPremium()) {
                showToast(m.name + " requires LowCore PRO");
                return true;
            }
            m.toggle();
            return true;
        }
        y += 26;
        y += wrap(m.description, cw, 4).size() * 10 + 6;

        if (GuiUtil.hover(mx, my, ix + pad, y, cw, 20)) {
            bindingModule = bindingModule == m ? null : m;
            return true;
        }
        y += 26;

        if (m.hud) {
            y += 18;
            if (GuiUtil.hover(mx, my, ix + pad, y, cw, 18)) {
                m.hudPanel = !m.hudPanel;
                ConfigManager.save();
                return true;
            }
            y += 22;
            if (GuiUtil.hover(mx, my, ix + pad, y, cw, 18)) {
                Module.Anchor[] vals = Module.Anchor.values();
                m.anchor = vals[(m.anchor.ordinal() + 1) % vals.length];
                ConfigManager.save();
                return true;
            }
            y += 22;
            int half = (cw - 4) / 2;
            if (GuiUtil.hover(mx, my, ix + pad, y, half, 18)) {
                m.scale = MathHelper.clamp(m.scale - 0.1f, 0.5f, 2.5f);
                ConfigManager.save();
                return true;
            }
            if (GuiUtil.hover(mx, my, ix + pad + half + 4, y, half, 18)) {
                m.scale = MathHelper.clamp(m.scale + 0.1f, 0.5f, 2.5f);
                ConfigManager.save();
                return true;
            }
            y += 22;
            if (GuiUtil.hover(mx, my, ix + pad, y, cw, 18)) {
                m.resetHud();
                ConfigManager.save();
                return true;
            }
            y += 24;
        }

        if (!m.settings.isEmpty()) {
            y += 19;
            for (Setting s : m.settings) {
                if (!s.isVisible()) continue;
                switch (s.type) {
                    case BOOL -> {
                        if (GuiUtil.hover(mx, my, ix + pad, y, cw, 20)) {
                            s.toggle();
                            return true;
                        }
                        y += 22;
                    }
                    case NUMBER -> {
                        if (GuiUtil.hover(mx, my, ix + pad - 2, y + 9, cw + 4, 14)) {
                            draggingSlider = s;
                            sliderDragX = ix + pad;
                            sliderDragW = cw;
                            updateSlider(mx);
                            return true;
                        }
                        y += 26;
                    }
                    case MODE -> {
                        int mw = Math.max(58, GuiUtil.smallWidth(s.getMode()) + 14);
                        if (GuiUtil.hover(mx, my, ix + iw - pad - mw, y, mw, 19)) {
                            s.cycle();
                            return true;
                        }
                        y += 23;
                    }
                    case COLOR -> {
                        if (GuiUtil.hover(mx, my, ix + iw - pad - 36, y, 36, 18)) {
                            openPicker(s, ix - 166, (int) Math.min(l.vh - 175, Math.max(40, my - 40)), l.vw, l.vh);
                            return true;
                        }
                        y += 22;
                    }
                    case TEXT -> {
                        y += 11;
                        if (GuiUtil.hover(mx, my, ix + pad, y, cw, 18)) {
                            editingTextSetting = s;
                            searchFocused = false;
                            return true;
                        }
                        y += 24;
                    }
                    case ACTION -> {
                        if (GuiUtil.hover(mx, my, ix + pad, y, cw, 19)) {
                            s.runAction();
                            return true;
                        }
                        y += 24;
                    }
                }
            }
        }

        if ("auto_text".equals(m.id)) {
            y += 23;
            for (int i = 0; i < ConfigManager.macros.size(); i++) {
                if (GuiUtil.hover(mx, my, ix + pad + 4, y + 4, 54, 15)) {
                    bindingMacroIdx = bindingMacroIdx == i ? -1 : i;
                    editingMacroIdx = -1;
                    return true;
                }
                if (GuiUtil.hover(mx, my, ix + pad + cw - 20, y + 4, 16, 15)) {
                    ConfigManager.macros.remove(i);
                    ConfigManager.save();
                    return true;
                }
                if (GuiUtil.hover(mx, my, ix + pad + 4, y + 22, cw - 8, 14)) {
                    editingMacroIdx = i;
                    bindingMacroIdx = -1;
                    editingTextSetting = null;
                    searchFocused = false;
                    return true;
                }
                y += 44;
            }
            if (GuiUtil.hover(mx, my, ix + pad, y, cw, 18)) {
                ConfigManager.macros.add(new ConfigManager.Macro(-1, "", 250));
                editingMacroIdx = ConfigManager.macros.size() - 1;
                ConfigManager.save();
                return true;
            }
        }

        if ("waypoints".equals(m.id) && !ConfigManager.waypoints.isEmpty()) {
            y += 20;
            for (int wi = 0; wi < ConfigManager.waypoints.size(); wi++) {
                if (GuiUtil.hover(mx, my, ix + iw - pad - 18, y - 1, 18, 16)) {
                    ConfigManager.waypoints.remove(wi);
                    ConfigManager.save();
                    return true;
                }
                y += 18;
            }
        }
        return false;
    }

    private boolean handleHudEditorClick(double mx, double my, int btn) {
        int tw = Math.min(404, Math.max(260, width - 20));
        int tx = (width - tw) / 2, ty = 12;
        int bx = tx + 8;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 52, 20)) {
            hudEditor = false;
            return true;
        }
        bx += 58;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 50, 20)) {
            showGrid = !showGrid;
            return true;
        }
        bx += 55;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 64, 20)) {
            snapToGrid = !snapToGrid;
            return true;
        }
        bx += 69;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 76, 20)) {
            showDisabledHud = !showDisabledHud;
            return true;
        }
        bx += 81;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 76, 20)) {
            ModuleManager.resetHudAll();
            return true;
        }

        List<Module> all = ModuleManager.modules();
        for (int i = all.size() - 1; i >= 0; i--) {
            Module m = all.get(i);
            if (!m.hud || (!m.enabled && !showDisabledHud)) continue;
            if (GuiUtil.hover(mx, my, m.lastX, m.lastY, m.lastWidth, m.lastHeight)) {
                if (btn == 1) {
                    m.toggle();
                } else {
                    selectedHud = m;
                    draggingHud = m;
                    dragStartMouseX = (int) Math.round(mx);
                    dragStartMouseY = (int) Math.round(my);
                    dragStartOffsetX = m.offsetX;
                    dragStartOffsetY = m.offsetY;
                }
                return true;
            }
        }
        selectedHud = null;
        return true;
    }

    @Override
    protected boolean onMouseDragged(double rawMx, double rawMy, int btn, double dx, double dy) {
        if (hudEditor && draggingHud != null) {
            int deltaX = (int) Math.round(rawMx) - dragStartMouseX;
            int deltaY = (int) Math.round(rawMy) - dragStartMouseY;
            boolean rightAnchor = draggingHud.anchor == Module.Anchor.TOP_RIGHT || draggingHud.anchor == Module.Anchor.BOTTOM_RIGHT;
            boolean bottomAnchor = draggingHud.anchor == Module.Anchor.BOTTOM_LEFT || draggingHud.anchor == Module.Anchor.BOTTOM_CENTER || draggingHud.anchor == Module.Anchor.BOTTOM_RIGHT;
            int nx = rightAnchor ? (dragStartOffsetX - deltaX) : (dragStartOffsetX + deltaX);
            int ny = bottomAnchor ? (dragStartOffsetY - deltaY) : (dragStartOffsetY + deltaY);
            if (snapToGrid) {
                nx = Math.round(nx / 5f) * 5;
                ny = Math.round(ny / 5f) * 5;
            }
            draggingHud.offsetX = nx;
            draggingHud.offsetY = ny;
            return true;
        }
        float uiScale = computeUiScale();
        double mx = rawMx / uiScale;
        double my = rawMy / uiScale;
        if (draggingWardrobeChar) {
            double delta = mx - wardrobeLastDragX;
            wardrobeLastDragX = mx;
            wardrobeYaw += (float) (delta * 1.15);
            while (wardrobeYaw > 180f) wardrobeYaw -= 360f;
            while (wardrobeYaw < -180f) wardrobeYaw += 360f;
            wardrobeDirty3d = true;
            return true;
        }
        if (draggingSlider != null) {
            updateSlider(mx);
            return true;
        }
        if (pickerSetting != null && pickerDragMode > 0) {
            if (pickerDragMode == 1) updatePickerField(mx, my);
            else if (pickerDragMode == 2) updatePickerHue(my);
            else if (pickerDragMode == 3) updatePickerAlpha(mx);
            return true;
        }
        return super.onMouseDragged(rawMx, rawMy, btn, dx, dy);
    }

    @Override
    protected boolean onMouseReleased(double mx, double my, int btn) {
        if (draggingHud != null) {
            draggingHud = null;
            ConfigManager.save();
        }
        draggingWardrobeChar = false;
        draggingSlider = null;
        pickerDragMode = 0;
        return super.onMouseReleased(mx, my, btn);
    }

    @Override
    protected boolean onMouseScrolled(double rawMx, double rawMy, double vertical) {
        if (hudEditor) {
            if (selectedHud != null) {
                selectedHud.scale = MathHelper.clamp(selectedHud.scale + (vertical > 0 ? 0.1f : -0.1f), 0.5f, 2.5f);
                ConfigManager.save();
                return true;
            }
            return false;
        }

        float uiScale = computeUiScale();
        double mx = rawMx / uiScale;
        double my = rawMy / uiScale;
        boolean drawerVisible = inspectorOpen && activeTab != Tab.THEMES && activeTab != Tab.COSMETICS
                && activeTab != Tab.REPLAYS && activeTab != Tab.SETTINGS && activeTab != Tab.SERVERS && selectedModule != null;
        Layout l = new Layout(virtualW(uiScale), virtualH(uiScale), drawerVisible);
        int delta = (int) Math.round(-vertical * 22);
        if (l.showDrawer && GuiUtil.hover(mx, my, l.drawerX, l.contentY, l.drawerW, l.contentH)) {
            inspectorScroll = MathHelper.clamp(inspectorScroll + delta, 0, maxInspectorScroll);
            return true;
        }
        if (activeTab == Tab.THEMES) {
            themeScroll = MathHelper.clamp(themeScroll + delta, 0, maxThemeScroll);
            return true;
        }
        if (activeTab == Tab.SERVERS) {
            serversScroll = MathHelper.clamp(serversScroll + delta, 0, maxServersScroll);
            return true;
        }
        if (activeTab == Tab.REPLAYS) {
            replayScroll = MathHelper.clamp(replayScroll + delta, 0, maxReplayScroll);
            return true;
        }
        if (activeTab == Tab.SETTINGS) {
            settingsScroll = MathHelper.clamp(settingsScroll + delta, 0, maxSettingsScroll);
            return true;
        }
        gridScroll = MathHelper.clamp(gridScroll + delta, 0, maxGridScroll);
        return true;
    }

    @Override
    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (bindingModule != null) {
            bindingModule.key = keyCode == GLFW.GLFW_KEY_ESCAPE ? -1 : keyCode;
            bindingModule = null;
            ConfigManager.save();
            return true;
        }
        if (bindingMacroIdx >= 0 && bindingMacroIdx < ConfigManager.macros.size()) {
            ConfigManager.macros.get(bindingMacroIdx).key = keyCode == GLFW.GLFW_KEY_ESCAPE ? -1 : keyCode;
            bindingMacroIdx = -1;
            ConfigManager.save();
            return true;
        }

        if (pickerHexFocused && pickerSetting != null) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                applyHexInput(pickerX, pickerY);
                pickerHexFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !pickerHex.isEmpty()) {
                pickerHex = pickerHex.substring(0, pickerHex.length() - 1);
                return true;
            }
        }

        if (editingTextSetting != null) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                editingTextSetting = null;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                String cur = editingTextSetting.getText();
                if (!cur.isEmpty()) editingTextSetting.setValue(cur.substring(0, cur.length() - 1));
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && GuiUtil.controlDown()) {
                var kb = MinecraftClient.getInstance().keyboard;
                String clip = kb != null ? kb.getClipboard() : null;
                if (clip != null) editingTextSetting.setValue(editingTextSetting.getText() + clip);
                return true;
            }
            return true;
        }

        if (editingMacroIdx >= 0 && editingMacroIdx < ConfigManager.macros.size()) {
            ConfigManager.Macro mac = ConfigManager.macros.get(editingMacroIdx);
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                editingMacroIdx = -1;
                ConfigManager.save();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !mac.text.isEmpty()) {
                mac.text = mac.text.substring(0, mac.text.length() - 1);
                ConfigManager.save();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && GuiUtil.controlDown()) {
                var kb = MinecraftClient.getInstance().keyboard;
                String clip = kb != null ? kb.getClipboard() : null;
                if (clip != null) {
                    mac.text += clip;
                    ConfigManager.save();
                }
                return true;
            }
            return true;
        }

        if (presetNameModalOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                presetNameModalOpen = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) {
                confirmSavePreset();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !presetNameInput.isEmpty()) {
                presetNameInput = presetNameInput.substring(0, presetNameInput.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && GuiUtil.controlDown()) {
                var kb = MinecraftClient.getInstance().keyboard;
                String clip = kb != null ? kb.getClipboard() : null;
                if (clip != null && !clip.isEmpty()) {
                    presetNameInput = CosmeticPresetManager.sanitizeName(presetNameInput + clip, presetNameInput);
                }
                return true;
            }
            return true;
        }

        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.SERVERS && ServerDirectory.looksLikeIp(searchQuery)) {
                String ip = searchQuery.trim();
                VersionMenuBridge.joinServerDirect(this, ip, ip);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                gridScroll = 0;
                serversScroll = 0;
                return true;
            }
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (pickerSetting != null) {
                pickerSetting = null;
                return true;
            }
            if (hudEditor) {
                hudEditor = false;
                return true;
            }
            if (inspectorOpen) {
                inspectorOpen = false;
                return true;
            }
            close();
            return true;
        }

        return super.onKeyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean onCharTyped(char chr, int modifiers) {
        if (chr < 32) return false;
        if (pickerHexFocused && pickerSetting != null) {
            String up = String.valueOf(chr).toUpperCase(Locale.ROOT);
            if ("0123456789ABCDEF".contains(up) && pickerHex.length() < 6) {
                pickerHex += up;
                if (pickerHex.length() == 6) applyHexInput(pickerX, pickerY);
            }
            return true;
        }
        if (editingTextSetting != null) {
            editingTextSetting.setValue(editingTextSetting.getText() + chr);
            return true;
        }
        if (editingMacroIdx >= 0 && editingMacroIdx < ConfigManager.macros.size()) {
            ConfigManager.macros.get(editingMacroIdx).text += chr;
            ConfigManager.save();
            return true;
        }
        if (presetNameModalOpen) {
            if (presetNameInput.length() < 40) {
                presetNameInput += chr;
            }
            return true;
        }
        if (searchFocused) {
            searchQuery += chr;
            gridScroll = 0;
            serversScroll = 0;
            return true;
        }
        return false;
    }

    @Override
    protected boolean onFileDrop(List<Path> paths) {
        if (paths == null || paths.isEmpty()) return false;
        for (Path p : paths) {
            File f = p.toFile();
            String name = f.getName().toLowerCase(Locale.ROOT);
            if (cosmeticSubTab == 1 && name.endsWith(".png")) {
                SkinManager.importFile(f);
                activeTab = Tab.COSMETICS;
                inspectorOpen = false;
                return true;
            }
            if (name.endsWith(".png") || name.endsWith(".gif") || name.endsWith(".jpg") || name.endsWith(".jpeg")) {
                CapeManager.importFile(f);
                activeTab = Tab.COSMETICS;
                inspectorOpen = false;
                return true;
            }
        }
        return false;
    }

    private void openPicker(Setting s, int x, int y, int vw, int vh) {
        pickerSetting = s;
        pickerX = MathHelper.clamp(x, 8, Math.max(8, vw - 166));
        pickerY = MathHelper.clamp(y, 8, Math.max(8, vh - 170));
        int c = s.getInt();
        pickerAlpha = (c >>> 24) & 0xFF;
        if (pickerAlpha == 0) pickerAlpha = 255;
        float[] hsv = java.awt.Color.RGBtoHSB((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, null);
        pickerHue = hsv[0];
        pickerSat = hsv[1];
        pickerVal = hsv[2];
        pickerHex = String.format("%06X", c & 0xFFFFFF);
        pickerHexFocused = false;
    }

    private void drawPicker(DrawContext ctx, Theme t, int mx, int my) {
        int pw = 156, ph = 160;
        drawFrostedBox(ctx, t, pickerX, pickerY, pw, ph, 10, 240, Theme.effectiveAccent(t, 0L));

        int fx = pickerX + 10, fy = pickerY + 10, fw = 110, fh = 86;
        int steps = 10;
        for (int ix = 0; ix < steps; ix++) {
            float sat = (ix + 0.5f) / steps;
            int rx0 = fx + (ix * fw) / steps;
            int rx1 = fx + ((ix + 1) * fw) / steps;
            for (int iy = 0; iy < steps; iy++) {
                float val = 1f - (iy + 0.5f) / steps;
                int rgb = java.awt.Color.HSBtoRGB(pickerHue, sat, val);
                int ry0 = fy + (iy * fh) / steps;
                int ry1 = fy + ((iy + 1) * fh) / steps;
                ctx.fill(rx0, ry0, rx1, ry1, rgb | 0xFF000000);
            }
        }
        int cx = fx + Math.round(pickerSat * (fw - 4));
        int cy = fy + Math.round((1f - pickerVal) * (fh - 4));
        GuiUtil.drawRoundedBorder(ctx, cx - 1, cy - 1, 7, 7, 3, 0xFFFFFFFF);

        int hx = fx + fw + 8, hw = 16;
        int hueBands = 24;
        for (int i = 0; i < hueBands; i++) {
            int y0 = fy + (i * fh) / hueBands;
            int y1 = fy + ((i + 1) * fh) / hueBands;
            int rgb = java.awt.Color.HSBtoRGB((i + 0.5f) / hueBands, 1f, 1f) | 0xFF000000;
            ctx.fill(hx, y0, hx + hw, y1, rgb);
        }
        int hy = fy + Math.round(pickerHue * (fh - 2));
        GuiUtil.fillRounded(ctx, hx - 1, hy, hw + 2, 3, 1, 0xFFFFFFFF);

        int ay = fy + fh + 8, aw = pw - 20;
        GuiUtil.fillRounded(ctx, fx, ay, aw, 10, 3, GuiUtil.alpha(t.surface, 230));
        int fullRgb = java.awt.Color.HSBtoRGB(pickerHue, pickerSat, pickerVal) & 0xFFFFFF;
        int alphaBands = 24;
        for (int i = 0; i < alphaBands; i++) {
            int x0 = fx + (i * aw) / alphaBands;
            int x1 = fx + ((i + 1) * aw) / alphaBands;
            int a = Math.round(((i + 0.5f) / alphaBands) * 255);
            ctx.fill(x0, ay, x1, ay + 10, (a << 24) | fullRgb);
        }
        int ax = fx + Math.round((pickerAlpha / 255f) * (aw - 3));
        GuiUtil.fillRounded(ctx, ax, ay - 1, 3, 12, 1, 0xFFFFFFFF);

        int hby = ay + 16;
        GuiUtil.fillRounded(ctx, fx, hby, aw, 16, 4, GuiUtil.alpha(t.surface, 230));
        if (pickerHexFocused) GuiUtil.drawRoundedBorder(ctx, fx, hby, aw, 16, 4, t.accent);
        GuiUtil.small(ctx, "#" + pickerHex + (pickerHexFocused ? "_" : ""), fx + 6, hby + 4, t.text);

        int psy = hby + 20;
        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            int px = fx + i * 17;
            GuiUtil.fillRounded(ctx, px, psy, 14, 12, 3, COLOR_PRESETS[i]);
        }
    }

    private boolean pickerClick(double mx, double my, int btn, int vw, int vh) {
        int pw = 156, ph = 160;
        if (!GuiUtil.hover(mx, my, pickerX, pickerY, pw, ph)) {
            pickerSetting = null;
            return false;
        }
        int fx = pickerX + 10, fy = pickerY + 10, fw = 110, fh = 86;
        if (GuiUtil.hover(mx, my, fx, fy, fw, fh)) {
            pickerDragMode = 1;
            updatePickerField(mx, my);
            return true;
        }
        if (GuiUtil.hover(mx, my, fx + fw + 8, fy, 16, fh)) {
            pickerDragMode = 2;
            updatePickerHue(my);
            return true;
        }
        int ay = fy + fh + 8, aw = pw - 20;
        if (GuiUtil.hover(mx, my, fx, ay, aw, 10)) {
            pickerDragMode = 3;
            updatePickerAlpha(mx);
            return true;
        }
        int hby = ay + 16;
        if (GuiUtil.hover(mx, my, fx, hby, aw, 16)) {
            pickerHexFocused = true;
            return true;
        }
        int psy = hby + 20;
        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            if (GuiUtil.hover(mx, my, fx + i * 17, psy, 14, 12)) {
                pickerSetting.setValue(COLOR_PRESETS[i]);
                openPicker(pickerSetting, pickerX, pickerY, vw, vh);
                return true;
            }
        }
        return true;
    }

    private void updatePickerField(double mx, double my) {
        int fx = pickerX + 10, fy = pickerY + 10, fw = 110, fh = 86;
        pickerSat = MathHelper.clamp((float) ((mx - fx) / fw), 0f, 1f);
        pickerVal = MathHelper.clamp(1f - (float) ((my - fy) / fh), 0f, 1f);
        applyPicker();
    }

    private void updatePickerHue(double my) {
        int fy = pickerY + 10, fh = 86;
        pickerHue = MathHelper.clamp((float) ((my - fy) / fh), 0f, 0.999f);
        applyPicker();
    }

    private void updatePickerAlpha(double mx) {
        int fx = pickerX + 10;
        int aw = 156 - 20;
        pickerAlpha = MathHelper.clamp(Math.round((float) ((mx - fx) / aw) * 255f), 25, 255);
        applyPicker();
    }

    private void applyPicker() {
        if (pickerSetting == null) return;
        int rgb = java.awt.Color.HSBtoRGB(pickerHue, pickerSat, pickerVal) & 0xFFFFFF;
        pickerHex = String.format("%06X", rgb);
        pickerSetting.setValue((pickerAlpha << 24) | rgb);
        wardrobeDirty3d = true;
    }

    private void applyHexInput(int x, int y) {
        if (pickerSetting == null || pickerHex.length() != 6) return;
        try {
            int rgb = Integer.parseInt(pickerHex, 16) & 0xFFFFFF;
            pickerSetting.setValue((pickerAlpha << 24) | rgb);
            float uiScale = computeUiScale();
            openPicker(pickerSetting, x, y, virtualW(uiScale), virtualH(uiScale));
        } catch (NumberFormatException ignored) {
        }
    }

    private static int glassFill(Theme t, int darkAlpha) {
        return GuiUtil.alpha(t.panel, t.light ? Math.min(238, darkAlpha + 82) : darkAlpha);
    }

    private static int glassRim(Theme t) {
        return t.glassRim;
    }

    private static int glassPillBg(Theme t) {
        return t.light ? GuiUtil.alpha(t.surface, 224) : 0x26FFFFFF;
    }

    private static void drawFrostedBox(DrawContext ctx, Theme t, int x, int y, int w, int h, int radius, int alpha, int rimColor) {
        GuiUtil.drawSmoothGlass(ctx, t, x, y, w, h, radius, alpha, rimColor);
    }

    private static void drawFrostedToggle(DrawContext ctx, Theme t, int x, int y, float progress) {
        int w = 26, h = 13;
        int accent = Theme.effectiveAccent(t, 0L);
        int offTrack = t.light ? GuiUtil.alpha(t.border, 195) : 0x36FFFFFF;
        int onTrack = GuiUtil.alpha(accent, t.light ? 235 : 220);
        int trackCol = GuiUtil.lerpColor(offTrack, onTrack, progress);
        GuiUtil.fillRounded(ctx, x, y, w, h, 6, trackCol);
        int knobCx = x + 6 + Math.round(progress * (w - 13));
        int knobCol = progress > 0.5f ? 0xFFFFFFFF : 0xDDE2E8F0;
        GuiUtil.fillCircle(ctx, knobCx, y + 6, 4, knobCol);
    }

    private static void drawQuickPill(DrawContext ctx, Theme t, int x, int y, int w, int h, String label, boolean active, boolean hovered) {
        int r = h / 2;
        if (active) {
            int bg = t.light ? Theme.effectiveAccent(t, 0L) : (hovered ? 0xFFF4F7FC : 0xFFE5EAF2);
            int fg = t.light ? GuiUtil.contrastTextOnAccent(bg) : 0xFF0E131D;
            GuiUtil.fillRounded(ctx, x, y, w, h, r, bg);
            if (w >= 10) {
                ctx.fill(x + 4, y + 1, x + w - 4, y + 2, t.light ? 0x48FFFFFF : 0x60FFFFFF);
            }
            GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r, t.light ? GuiUtil.alpha(bg, 220) : 0x90FFFFFF);
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(label, w - 8), x + w / 2, y + (h - 7) / 2, fg);
        } else {
            int base = hovered ? (t.light ? 0x2C000000 : 0x36FFFFFF) : (t.light ? 0x16000000 : 0x1EFFFFFF);
            GuiUtil.fillRounded(ctx, x, y, w, h, r, base);
            GuiUtil.drawRoundedBorder(ctx, x, y, w, h, r,
                    hovered ? (t.light ? GuiUtil.alpha(t.border, 210) : 0x58FFFFFF) : (t.light ? 0x26000000 : 0x2CFFFFFF));
            GuiUtil.centeredSmall(ctx, GuiUtil.trim(label, w - 8), x + w / 2, y + (h - 7) / 2, hovered ? t.text : t.muted);
        }
    }

    private void updateSlider(double mx) {
        if (draggingSlider == null) return;
        double frac = MathHelper.clamp((mx - sliderDragX) / Math.max(1.0, sliderDragW), 0.0, 1.0);
        double val = draggingSlider.getMin() + frac * (draggingSlider.getMax() - draggingSlider.getMin());
        draggingSlider.setValue(val);
    }

    private List<Module> visibleModules() {
        List<Module> all = ModuleManager.modules();
        if (cachedVisibleModules != null
                && cachedVisibleTab == activeTab
                && cachedVisibleCount == all.size()
                && searchQuery.equals(cachedVisibleQuery)) {
            return cachedVisibleModules;
        }
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        List<Module> out = new ArrayList<>(all.size());
        for (Module m : all) {
            boolean tabMatch = switch (activeTab) {
                case ALL -> true;
                case PERFORMANCE -> m.category == Category.PERFORMANCE;
                case VISUALS -> m.category == Category.VISUALS;
                case HUD -> m.category == Category.HUD;
                case COMBAT -> m.category == Category.COMBAT;
                case UTILITY -> m.category == Category.UTILITY;
                default -> false;
            };
            if (!tabMatch) continue;
            if (!q.isEmpty()) {
                boolean match = m.name.toLowerCase(Locale.ROOT).contains(q)
                        || m.description.toLowerCase(Locale.ROOT).contains(q)
                        || m.id.toLowerCase(Locale.ROOT).contains(q);
                if (!match) continue;
            }
            out.add(m);
        }
        out.sort(Comparator.comparingInt(ClickGuiScreen::featuredOrder)
                .thenComparing((Module m) -> !m.favorite)
                .thenComparing(m -> m.name));
        cachedVisibleModules = out;
        cachedVisibleTab = activeTab;
        cachedVisibleQuery = searchQuery;
        cachedVisibleCount = all.size();
        return out;
    }

    private static int featuredOrder(Module m) {
        return switch (m.id) {
            case "fps" -> 0;
            case "cps" -> 1;
            case "keystrokes" -> 2;
            case "armor_status" -> 3;
            case "potion_effects" -> 4;
            case "ping" -> 5;
            case "coordinates" -> 6;
            case "clock" -> 7;
            case "target_hud" -> 8;
            case "totem_counter" -> 9;
            case "fps_booster" -> 10;
            case "chunk_optimizer" -> 11;
            case "render_optimizer" -> 12;
            case "fps_graph" -> 13;
            case "frame_pacer" -> 14;
            case "combat_timer" -> 15;
            case "multi_core" -> 16;
            default -> 24 + m.category.ordinal();
        };
    }

    private static void cardButton(DrawContext ctx, int x, int y, int w, int h, String label,
                                   int fill, int textColor, boolean hovered) {
        int bg = hovered ? GuiUtil.lerpColor(fill, 0xFFFFFFFF, 0.12f) : fill;
        GuiUtil.fillRounded(ctx, x, y, w, h, 5, bg);
        if (w >= 8 && h >= 8) {
            ctx.fill(x + 3, y + 1, x + w - 3, y + 2, hovered ? 0x44FFFFFF : 0x26FFFFFF);
        }
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, 5, hovered ? 0x64FFFFFF : 0x34FFFFFF);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(label, w - 8), x + w / 2, y + (h - 7) / 2, textColor);
    }

    private void drawPreviewImage(DrawContext ctx, BufferedImage img, int x, int y, int maxW, int maxH) {
        double sc = Math.min((double) maxW / img.getWidth(), (double) maxH / img.getHeight());
        int dw = Math.max(8, (int) Math.round(img.getWidth() * sc));
        int dh = Math.max(8, (int) Math.round(img.getHeight() * sc));
        int ox = x + (maxW - dw) / 2;
        int oy = y + (maxH - dh) / 2;
        if (img != lastPreviewRef) {
            lastPreviewRef = img;
            try {
                previewTexId = VersionTextureBackend.uploadBuffered(img, "lowcore", "dynamic/cape_preview");
            } catch (Throwable ignored) {
                previewTexId = null;
            }
        }
        if (previewTexId != null) {
            GuiUtil.drawTexture(ctx, previewTexId, ox, oy, dw, dh);
            return;
        }
        int cell = 2;
        for (int py = 0; py < dh; py += cell) {
            int sy = Math.min(img.getHeight() - 1, (py * img.getHeight()) / dh);
            for (int px = 0; px < dw; px += cell) {
                int sx = Math.min(img.getWidth() - 1, (px * img.getWidth()) / dw);
                int argb = img.getRGB(sx, sy);
                if ((argb >>> 24) > 16) {
                    ctx.fill(ox + px, oy + py, ox + Math.min(dw, px + cell), oy + Math.min(dh, py + cell), argb);
                }
            }
        }
    }

    private static List<String> wrap(String text, int maxW, int maxLines) {
        if (text == null || text.isBlank()) return List.of();
        boolean customFont = ConfigManager.useCustomFont();
        if (customFont != lastWrapCustomFont) {
            lastWrapCustomFont = customFont;
            WRAP_CACHE.clear();
        }
        String key = maxW + ":" + maxLines + ":" + text;
        List<String> cached = WRAP_CACHE.get(key);
        if (cached != null) return cached;

        List<String> lines = new ArrayList<>(maxLines);
        String[] words = text.split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            String cand = cur.isEmpty() ? w : cur + " " + w;
            if (GuiUtil.smallWidth(cand) <= maxW) {
                cur = new StringBuilder(cand);
            } else {
                if (!cur.isEmpty()) lines.add(cur.toString());
                cur = new StringBuilder(w);
                if (lines.size() >= maxLines) break;
            }
        }
        if (!cur.isEmpty() && lines.size() < maxLines) lines.add(cur.toString());
        if (WRAP_CACHE.size() > 512) WRAP_CACHE.clear();
        WRAP_CACHE.put(key, lines);
        return lines;
    }
}
