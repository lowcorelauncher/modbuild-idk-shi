package dev.lowcore.gui;

import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.Category;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import dev.lowcore.core.Setting;
import dev.lowcore.core.Theme;
import dev.lowcore.cosmetic.CapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class ClickGuiScreen extends LowCoreScreen {
    private enum Tab {
        ALL("All"),
        PERFORMANCE("Optimize"),
        VISUALS("Visuals"),
        HUD("HUD"),
        COMBAT("PvP"),
        UTILITY("Utility"),
        THEMES("Themes"),
        COSMETICS("Capes");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private static Tab activeTab = Tab.ALL;
    private static String searchQuery = "";
    private static Module selectedModule;

    private boolean hudEditor;
    private boolean showGrid = true;
    private boolean snapToGrid = true;
    private boolean showDisabledHud = false;

    private int gridScroll;
    private int inspectorScroll;
    private int themeScroll;
    private int cosmeticsScroll;
    private int maxGridScroll;
    private int maxInspectorScroll;
    private int maxThemeScroll;
    private int maxCosmeticsScroll;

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

    private long openedAtMs = System.currentTimeMillis();
    private long lastFrameMs = System.currentTimeMillis();
    private List<String> pendingTooltip;
    private int tooltipX;
    private int tooltipY;
    private String toastMsg = "";
    private long toastUntil;

    private void showToast(String msg) {
        this.toastMsg = msg == null ? "" : msg;
        this.toastUntil = System.currentTimeMillis() + 2600L;
    }

    private static final int[] COLOR_PRESETS = {
            0xFFFF6B35, 0xFFF87171, 0xFFFBBF24, 0xFF34D399,
            0xFF38BDF8, 0xFF818CF8, 0xFFC084FC, 0xFFFFFFFF
    };

    public ClickGuiScreen(boolean hudEditor) {
        super(Text.literal("LowCore"));
        LauncherGuard.verifyOrThrow();
        this.hudEditor = hudEditor;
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

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Custom glass overlay rendered directly in render()
    }

    @Override
    public void close() {
        ConfigManager.flushImmediate();
        super.close();
    }

    // -------------------------------------------------------------------------
    // ADAPTIVE FULLSCREEN & DPI SCALE NORMALIZATION
    // -------------------------------------------------------------------------
    private float computeUiScale() {
        if (hudEditor) return 1.0f;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.getWindow() == null) return 1.0f;
        int fbH = Math.max(240, mc.getWindow().getFramebufferHeight());
        double mcScale = Math.max(1.0, mc.getWindow().getScaleFactor());
        float pref = ConfigManager.menuScale();
        double targetPhysical = pref > 0.05f
                ? (pref * MathHelper.clamp(fbH / 520.0, 1.15, 2.75))
                : MathHelper.clamp(fbH / 520.0, 1.15, 2.75);
        float rel = (float) (targetPhysical / mcScale);
        if (Math.abs(rel - 1.0f) < 0.06f) rel = 1.0f;
        return MathHelper.clamp(rel, 0.42f, 1.45f);
    }

    private int virtualW(float uiScale) {
        return Math.max(320, Math.round(width / uiScale));
    }

    private int virtualH(float uiScale) {
        return Math.max(220, Math.round(height / uiScale));
    }

    // -------------------------------------------------------------------------
    // RESPONSIVE LAYOUT GEOMETRY
    // -------------------------------------------------------------------------
    private static final class Layout {
        final int vw, vh;
        final int wx, wy, ww, wh;
        final int headerH = 44;
        final int navW;
        final int inspectorW;
        final int bodyY, bodyH;
        final int gridX, gridW;
        final int inspX;

        Layout(int vw, int vh) {
            this.vw = vw;
            this.vh = vh;
            int maxW = Math.max(320, vw - 20);
            int maxH = Math.max(200, vh - 20);
            ww = Math.min(maxW, MathHelper.clamp((int) Math.round(vw * 0.78), 440, 820));
            wh = Math.min(maxH, MathHelper.clamp((int) Math.round(vh * 0.80), 260, 500));
            wx = Math.max(8, (vw - ww) / 2);
            wy = Math.max(8, (vh - wh) / 2);
            navW = ww < 600 ? 98 : 118;
            inspectorW = ww < 600 ? 186 : 224;
            bodyY = wy + headerH;
            bodyH = wh - headerH;
            gridX = wx + navW + 10;
            inspX = wx + ww - inspectorW - 8;
            gridW = Math.max(150, inspX - gridX - 10);
        }
    }

    // -------------------------------------------------------------------------
    // MAIN RENDER
    // -------------------------------------------------------------------------
    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        float dt = MathHelper.clamp((now - lastFrameMs) / 1000f, 0.001f, 0.05f);
        lastFrameMs = now;
        pendingTooltip = null;

        Theme t = ModuleManager.theme();
        if (hudEditor) {
            renderHudEditor(ctx, t, mouseX, mouseY);
            return;
        }

        float openT = MathHelper.clamp((now - openedAtMs) / 140f, 0f, 1f);
        float ease = 1f - (1f - openT) * (1f - openT);

        ctx.fill(0, 0, width, height, GuiUtil.alpha(t.overlay, Math.round(((t.overlay >>> 24) & 0xFF) * ease)));

        float uiScale = computeUiScale();
        int vw = virtualW(uiScale);
        int vh = virtualH(uiScale);
        int vmx = Math.round(mouseX / uiScale);
        int vmy = Math.round(mouseY / uiScale);
        Layout l = new Layout(vw, vh);

        MinecraftClient mc = MinecraftClient.getInstance();
        float mcScale = mc != null && mc.getWindow() != null ? (float) mc.getWindow().getScaleFactor() : 1.0f;
        float physicalScale = uiScale * mcScale;

        GuiUtil.push(ctx);
        if (Math.abs(uiScale - 1.0f) > 0.001f) {
            GuiUtil.scale(ctx, uiScale, uiScale);
        }
        if (ease < 0.999f) {
            float sc = 0.95f + 0.05f * ease;
            float cx = l.wx + l.ww / 2f;
            float cy = l.wy + l.wh / 2f;
            GuiUtil.translate(ctx, cx, cy);
            GuiUtil.scale(ctx, sc, sc);
            GuiUtil.translate(ctx, -cx, -cy);
        }

        int shellFill = GuiUtil.alpha(t.bg, t.light ? 248 : 238);
        int shellBorder = GuiUtil.alpha(t.border, t.light ? 220 : 190);
        GuiUtil.glassCard(ctx, l.wx, l.wy, l.ww, l.wh, 9, shellFill, shellBorder, true);

        renderHeader(ctx, t, l, vmx, vmy, physicalScale);
        renderNav(ctx, t, l, vmx, vmy);

        if (activeTab == Tab.THEMES) {
            renderThemesView(ctx, t, l, vmx, vmy);
        } else if (activeTab == Tab.COSMETICS) {
            renderCosmeticsView(ctx, t, l, vmx, vmy);
        } else {
            renderModulesGrid(ctx, t, l, vmx, vmy, dt);
        }

        renderInspector(ctx, t, l, vmx, vmy);

        if (pickerSetting != null) {
            drawPicker(ctx, t, vmx, vmy);
        }

        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            GuiUtil.tooltip(ctx, pendingTooltip, vmx, vmy, vw, vh, t);
        }

        if (toastMsg != null && !toastMsg.isEmpty() && now < toastUntil) {
            int tw = GuiUtil.smallWidth(toastMsg) + 22;
            int tx = l.wx + (l.ww - tw) / 2;
            int ty = l.wy + l.wh - 28;
            GuiUtil.glassCard(ctx, tx, ty, tw, 20, 5, GuiUtil.alpha(t.panel, 245), Theme.effectiveAccent(t, 0L), true);
            GuiUtil.centeredSmall(ctx, toastMsg, tx + tw / 2, ty + 6, t.text);
        }

        GuiUtil.pop(ctx);
    }

    private void renderHeader(DrawContext ctx, Theme t, Layout l, int mx, int my, float physicalScale) {
        int hy = l.wy;
        GuiUtil.fillRounded(ctx, l.wx + 1, hy + 1, l.ww - 2, l.headerH - 2, 8, GuiUtil.alpha(t.header, 240));
        ctx.fill(l.wx + 1, hy + l.headerH - 1, l.wx + l.ww - 1, hy + l.headerH, GuiUtil.alpha(t.border, 180));

        GuiUtil.drawLogo(ctx, l.wx + 11, hy + 11, 22, physicalScale, t.accent);
        GuiUtil.heading(ctx, "LOWCORE", l.wx + 39, hy + 12, t.text);
        String ver = net.fabricmc.loader.api.FabricLoader.getInstance()
                .getModContainer("minecraft")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("2.0");
        GuiUtil.small(ctx, ver, l.wx + 39, hy + 24, t.accent);

        int sx = l.wx + l.navW + 10;
        int sy = hy + 10;
        int sw = Math.min(185, Math.max(96, l.gridW - 10));
        int sh = 24;
        boolean sHover = GuiUtil.hover(mx, my, sx, sy, sw, sh);
        GuiUtil.fillRounded(ctx, sx, sy, sw, sh, 6, GuiUtil.alpha(t.surface, 230));
        GuiUtil.drawRoundedBorder(ctx, sx, sy, sw, sh, 6,
                searchFocused ? t.accent : (sHover ? GuiUtil.alpha(t.muted, 200) : GuiUtil.alpha(t.border, 190)));
        String displaySearch = searchQuery.isEmpty() && !searchFocused ? "Search modules..." : searchQuery;
        int searchCol = searchQuery.isEmpty() && !searchFocused ? t.muted : t.text;
        GuiUtil.small(ctx, GuiUtil.trim(displaySearch, sw - 26), sx + 9, sy + 8, searchCol);
        if (!searchQuery.isEmpty()) {
            GuiUtil.small(ctx, "x", sx + sw - 13, sy + 8, t.muted);
        }

        int closeX = l.wx + l.ww - 30;
        int btnY = hy + 10;
        boolean closeHover = GuiUtil.hover(mx, my, closeX, btnY, 22, 24);
        GuiUtil.fillRounded(ctx, closeX, btnY, 22, 24, 5,
                closeHover ? GuiUtil.alpha(t.danger, 200) : GuiUtil.alpha(t.surface, 210));
        GuiUtil.centeredSmall(ctx, "x", closeX + 11, btnY + 8, closeHover ? 0xFFFFFFFF : t.muted);

        int hudBtnW = 74;
        int hudBtnX = closeX - hudBtnW - 6;
        boolean hudHover = GuiUtil.hover(mx, my, hudBtnX, btnY, hudBtnW, 24);
        GuiUtil.fillRounded(ctx, hudBtnX, btnY, hudBtnW, 24, 5,
                hudHover ? GuiUtil.alpha(t.accent, 230) : GuiUtil.alpha(t.surface, 220));
        GuiUtil.drawRoundedBorder(ctx, hudBtnX, btnY, hudBtnW, 24, 5, hudHover ? t.accent : GuiUtil.alpha(t.border, 180));
        GuiUtil.centeredSmall(ctx, "HUD Layout", hudBtnX + hudBtnW / 2, btnY + 8, hudHover ? t.accentText : t.text);

        int optBtnW = 76;
        int optBtnX = hudBtnX - optBtnW - 6;
        boolean optHover = GuiUtil.hover(mx, my, optBtnX, btnY, optBtnW, 24);
        GuiUtil.fillRounded(ctx, optBtnX, btnY, optBtnW, 24, 5,
                optHover ? GuiUtil.alpha(t.success, 210) : GuiUtil.alpha(t.surface, 220));
        GuiUtil.drawRoundedBorder(ctx, optBtnX, btnY, optBtnW, 24, 5, GuiUtil.alpha(t.success, 180));
        GuiUtil.centeredSmall(ctx, "Max FPS", optBtnX + optBtnW / 2, btnY + 8, optHover ? 0xFF0A1014 : t.success);

        int fps = MinecraftClient.getInstance().getCurrentFps();
        String fpsStr = fps + " FPS";
        int fpsW = GuiUtil.smallWidth(fpsStr) + 14;
        int fpsX = optBtnX - fpsW - 8;
        if (fpsX > sx + sw + 6) {
            GuiUtil.fillRounded(ctx, fpsX, btnY + 2, fpsW, 20, 5, GuiUtil.alpha(t.panel, 210));
            GuiUtil.centeredSmall(ctx, fpsStr, fpsX + fpsW / 2, btnY + 8, fps >= 100 ? t.success : t.warning);
        }
    }

    private void renderNav(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int nx = l.wx + 1;
        int ny = l.bodyY;
        ctx.fill(nx + l.navW - 1, ny, nx + l.navW, l.wy + l.wh - 1, GuiUtil.alpha(t.border, 150));

        int iy = ny + 10;
        for (Tab tab : Tab.values()) {
            if (tab == Tab.THEMES) {
                ctx.fill(nx + 12, iy + 2, nx + l.navW - 12, iy + 3, GuiUtil.alpha(t.border, 150));
                iy += 10;
            }
            boolean active = tab == activeTab;
            boolean hovered = GuiUtil.hover(mx, my, nx + 8, iy, l.navW - 16, 24);
            if (active || hovered) {
                int fill = active ? GuiUtil.alpha(t.accent, 36) : GuiUtil.alpha(t.surface, 170);
                GuiUtil.fillRounded(ctx, nx + 8, iy, l.navW - 16, 24, 5, fill);
                if (active) {
                    GuiUtil.fillRounded(ctx, nx + 8, iy + 4, 3, 16, 1, t.accent);
                }
            }
            GuiUtil.small(ctx, tab.label, nx + 18, iy + 8, active ? t.accent : (hovered ? t.text : t.muted));

            int count = countForTab(tab);
            if (count > 0) {
                String cs = String.valueOf(count);
                GuiUtil.small(ctx, cs, nx + l.navW - 16 - GuiUtil.smallWidth(cs), iy + 8,
                        active ? t.accent : GuiUtil.alpha(t.muted, 170));
            }
            iy += 28;
        }

        if (l.bodyH >= 280) {
            GuiUtil.small(ctx, "RShift  Menu", nx + 14, l.wy + l.wh - 28, GuiUtil.alpha(t.muted, 170));
            GuiUtil.small(ctx, "RCtrl   HUD", nx + 14, l.wy + l.wh - 16, GuiUtil.alpha(t.muted, 170));
        }
    }

    private void renderModulesGrid(DrawContext ctx, Theme t, Layout l, int mx, int my, float dt) {
        List<Module> list = visibleModules();
        int gx = l.gridX;
        int gy = l.bodyY + 8;
        int gw = l.gridW - 6;
        int gh = l.bodyH - 16;

        GuiUtil.enableScissor(ctx, gx, gy, gx + gw, gy + gh);
        if (list.isEmpty()) {
            GuiUtil.centered(ctx, "No modules match \"" + searchQuery + "\"", gx + gw / 2, gy + 44, t.muted);
            maxGridScroll = 0;
            GuiUtil.disableScissor(ctx);
            return;
        }

        int cols = gw >= 280 ? 2 : 1;
        int gap = 8;
        int cardW = cols == 2 ? (gw - gap) / 2 : gw;
        int cardH = 68;
        int rows = (list.size() + cols - 1) / cols;
        int totalH = rows * (cardH + gap);
        maxGridScroll = Math.max(0, totalH - gh);
        gridScroll = MathHelper.clamp(gridScroll, 0, maxGridScroll);

        for (int i = 0; i < list.size(); i++) {
            Module m = list.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = gx + col * (cardW + gap);
            int cy = gy + row * (cardH + gap) - gridScroll;
            if (cy + cardH < gy || cy > gy + gh) continue;

            boolean hovered = GuiUtil.hover(mx, my, cx, cy, cardW, cardH);
            boolean isSelected = m == selectedModule;
            boolean lockedPro = m.premium && !LauncherGuard.isPremium();
            int accentCol = Theme.effectiveAccent(t, row * 120L);
            m.hoverAnim += ((hovered ? 1f : 0f) - m.hoverAnim) * Math.min(1f, dt * 14f);
            m.toggleAnim += ((m.enabled ? 1f : 0f) - m.toggleAnim) * Math.min(1f, dt * 14f);

            int baseFill = GuiUtil.alpha(t.panel, t.light ? 245 : 220);
            int hoverFill = GuiUtil.alpha(t.surface, 235);
            int fill = GuiUtil.lerpColor(baseFill, hoverFill, m.hoverAnim);
            int brd = isSelected ? accentCol
                    : (m.enabled ? GuiUtil.alpha(accentCol, 155) : GuiUtil.alpha(t.border, 165));
            GuiUtil.glassCard(ctx, cx, cy, cardW, cardH, 6, fill, brd, true);

            int iconBg = m.enabled ? GuiUtil.alpha(accentCol, 34) : GuiUtil.alpha(t.surface, 210);
            int iconFg = m.enabled ? accentCol : (lockedPro ? t.warning : t.muted);
            GuiUtil.fillRounded(ctx, cx + 8, cy + 8, 22, 22, 5, iconBg);
            if (!GuiUtil.drawModuleIcon(ctx, m.id, cx + 10, cy + 10, 18, iconFg)) {
                drawBits(ctx, ModuleIcons.forModule(m.id), cx + 11, cy + 11, 2, iconFg);
            }

            GuiUtil.heading(ctx, GuiUtil.trimHeading(m.name, cardW - 92), cx + 36, cy + 9, t.text);
            String meta = (m.premium ? "PRO · " : "") + m.category.label + (m.key >= 0 ? " · " + m.keyName() : "");
            GuiUtil.small(ctx, GuiUtil.trim(meta, cardW - 92), cx + 36, cy + 21, m.premium ? t.warning : t.muted);

            int starX = cx + cardW - 50;
            int starY = cy + 10;
            boolean starHover = GuiUtil.hover(mx, my, starX - 2, starY - 2, 14, 14);
            GuiUtil.small(ctx, m.favorite ? "*" : ".", starX + 2, starY + 1,
                    m.favorite ? t.warning : (starHover ? t.text : GuiUtil.alpha(t.muted, 140)));

            if (lockedPro) {
                GuiUtil.fillRounded(ctx, cx + cardW - 36, cy + 9, 28, 14, 4, GuiUtil.alpha(t.warning, 35));
                GuiUtil.drawRoundedBorder(ctx, cx + cardW - 36, cy + 9, 28, 14, 4, GuiUtil.alpha(t.warning, 175));
                GuiUtil.centeredSmall(ctx, "PRO", cx + cardW - 22, cy + 12, t.warning);
            } else {
                drawToggleSwitch(ctx, t, cx + cardW - 34, cy + 9, m.toggleAnim);
            }

            List<String> wrapped = wrap(m.description, cardW - 16, 2);
            int dy = cy + 37;
            for (String line : wrapped) {
                GuiUtil.small(ctx, line, cx + 8, dy, GuiUtil.alpha(t.muted, 220));
                dy += 11;
            }
        }
        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, gridScroll, totalH, gh);
    }

    private void renderThemesView(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int gx = l.gridX;
        int gy = l.bodyY + 8;
        int gw = l.gridW - 6;
        int gh = l.bodyH - 16;

        GuiUtil.enableScissor(ctx, gx, gy, gx + gw, gy + gh);
        int barH = 60;
        int barY = gy - themeScroll;
        GuiUtil.glassCard(ctx, gx, barY, gw, barH, 6, GuiUtil.alpha(t.panel, 235), GuiUtil.alpha(t.border, 180), true);
        int thirdW = (gw - 24) / 3;
        String fontLabel = "Font: " + (ConfigManager.useCustomFont() ? "Inter Sans" : "Minecraft");
        cardButton(ctx, gx + 6, barY + 6, thirdW, 22, fontLabel,
                GuiUtil.alpha(t.surface, 230), ConfigManager.useCustomFont() ? t.accent : t.text,
                GuiUtil.hover(mx, my, gx + 6, barY + 6, thirdW, 22));
        String scaleLabel = "Scale: " + menuScaleLabel();
        cardButton(ctx, gx + 12 + thirdW, barY + 6, thirdW, 22, scaleLabel,
                GuiUtil.alpha(t.surface, 230), t.text,
                GuiUtil.hover(mx, my, gx + 12 + thirdW, barY + 6, thirdW, 22));
        boolean isPro = LauncherGuard.isPremium();
        boolean chromaOn = ConfigManager.isChroma();
        String chromaLabel = isPro ? ("Chroma: " + (chromaOn ? "ON" : "OFF")) : "Chroma [PRO]";
        cardButton(ctx, gx + 18 + thirdW * 2, barY + 6, thirdW, 22, chromaLabel,
                chromaOn ? GuiUtil.alpha(Theme.chromaRgb(0L), 60) : GuiUtil.alpha(t.surface, 230),
                chromaOn ? Theme.chromaRgb(0L) : (isPro ? t.text : t.warning),
                GuiUtil.hover(mx, my, gx + 18 + thirdW * 2, barY + 6, thirdW, 22));

        int halfW = (gw - 18) / 2;
        cardButton(ctx, gx + 6, barY + 32, halfW, 22,
                isPro ? "Copy Profile Code" : "Copy Profile [PRO]",
                GuiUtil.alpha(t.surface, 230), isPro ? t.accent : t.warning,
                GuiUtil.hover(mx, my, gx + 6, barY + 32, halfW, 22));
        cardButton(ctx, gx + 12 + halfW, barY + 32, halfW, 22,
                isPro ? "Load Profile Code" : "Load Profile [PRO]",
                GuiUtil.alpha(t.surface, 230), isPro ? t.success : t.warning,
                GuiUtil.hover(mx, my, gx + 12 + halfW, barY + 32, halfW, 22));

        int startY = gy + barH + 8;
        int cols = gw >= 280 ? 2 : 1;
        int gap = 8;
        int cardW = cols == 2 ? (gw - gap) / 2 : gw;
        int cardH = 54;
        int rows = (Theme.ALL.size() + cols - 1) / cols;
        int totalH = barH + 8 + rows * (cardH + gap);
        maxThemeScroll = Math.max(0, totalH - gh);
        themeScroll = MathHelper.clamp(themeScroll, 0, maxThemeScroll);

        for (int i = 0; i < Theme.ALL.size(); i++) {
            Theme th = Theme.ALL.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = gx + col * (cardW + gap);
            int cy = startY + row * (cardH + gap) - themeScroll;
            if (cy + cardH < gy || cy > gy + gh) continue;

            boolean active = th.id.equals(t.id);
            boolean hovered = GuiUtil.hover(mx, my, cx, cy, cardW, cardH);
            boolean lockedPro = th.premium && !isPro;
            GuiUtil.glassCard(ctx, cx, cy, cardW, cardH, 6,
                    GuiUtil.alpha(th.panel, 240), active ? th.accent : (hovered ? th.muted : th.border), true);

            GuiUtil.fillRounded(ctx, cx + 8, cy + 8, 14, 14, 3, th.bg);
            GuiUtil.fillRounded(ctx, cx + 24, cy + 8, 14, 14, 3, th.surface);
            GuiUtil.fillRounded(ctx, cx + 40, cy + 8, 14, 14, 3, th.accent);
            GuiUtil.fillRounded(ctx, cx + 56, cy + 8, 14, 14, 3, th.success);

            GuiUtil.heading(ctx, GuiUtil.trimHeading(th.name, cardW - 20), cx + 8, cy + 28, th.text);
            String sub = active ? "ACTIVE" : (lockedPro ? "PRO ONLY" : (th.premium ? "PRO Theme" : (th.light ? "Light theme" : "Dark theme")));
            int subCol = active ? th.accent : (th.premium ? t.warning : th.muted);
            GuiUtil.small(ctx, sub, cx + 8, cy + 40, subCol);
        }
        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, themeScroll, totalH, gh);
    }

    private static String menuScaleLabel() {
        float s = ConfigManager.menuScale();
        if (s <= 0.05f) return "Auto";
        if (s < 0.92f) return "Compact";
        if (s > 1.08f) return "Large";
        return "1.0x";
    }

    private void renderCosmeticsView(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int gx = l.gridX;
        int gy = l.bodyY + 8;
        int gw = l.gridW - 6;
        int gh = l.bodyH - 16;

        GuiUtil.enableScissor(ctx, gx, gy, gx + gw, gy + gh);
        int contentH = 290;
        maxCosmeticsScroll = Math.max(0, contentH - gh);
        cosmeticsScroll = MathHelper.clamp(cosmeticsScroll, 0, maxCosmeticsScroll);
        int cy = gy - cosmeticsScroll;

        GuiUtil.glassCard(ctx, gx, cy, gw, 44, 6, GuiUtil.alpha(t.panel, 235), GuiUtil.alpha(t.accent, 140), true);
        GuiUtil.heading(ctx, "Cosmetics · Local Capes", gx + 12, cy + 9, t.text);
        GuiUtil.small(ctx, "Free forever. Local PNG/GIF capes free; PRO adds URL import.", gx + 12, cy + 24, t.muted);
        cy += 52;

        GuiUtil.glassCard(ctx, gx, cy, gw, 224, 6, GuiUtil.alpha(t.panel, 235), GuiUtil.alpha(t.border, 180), true);

        int px = gx + 12;
        int py = cy + 12;
        int pw = 88;
        int ph = 136;
        GuiUtil.fillRounded(ctx, px, py, pw, ph, 6, GuiUtil.alpha(t.surface, 230));
        GuiUtil.drawRoundedBorder(ctx, px, py, pw, ph, 6, GuiUtil.alpha(t.border, 190));

        BufferedImage prev = CapeManager.previewFrame();
        if (prev != null) {
            drawPreviewImage(ctx, prev, px + 6, py + 6, pw - 12, ph - 12);
        } else {
            GuiUtil.centeredSmall(ctx, "No cape", px + pw / 2, py + ph / 2 - 4, t.muted);
        }

        int rx = px + pw + 14;
        int rw = Math.max(110, gw - pw - 38);
        GuiUtil.heading(ctx, "Local & URL capes", rx, py + 2, t.text);
        GuiUtil.small(ctx, GuiUtil.trim(CapeManager.status(), rw), rx, py + 16, t.muted);

        cardButton(ctx, rx, py + 34, rw, 22, "Cape: " + (CapeManager.enabled() ? "ON" : "OFF"),
                CapeManager.enabled() ? GuiUtil.alpha(t.accent, 220) : GuiUtil.alpha(t.surface, 220),
                CapeManager.enabled() ? t.accentText : t.text, GuiUtil.hover(mx, my, rx, py + 34, rw, 22));

        String[] fits = {"Fit", "Fill", "Stretch"};
        int fw = (rw - 8) / 3;
        for (int i = 0; i < 3; i++) {
            int fx = rx + i * (fw + 4);
            boolean active = CapeManager.fitMode() == i;
            cardButton(ctx, fx, py + 62, fw, 20, fits[i],
                    active ? GuiUtil.alpha(t.accent, 210) : GuiUtil.alpha(t.surface, 220),
                    active ? t.accentText : t.muted, GuiUtil.hover(mx, my, fx, py + 62, fw, 20));
        }

        cardButton(ctx, rx, py + 88, rw, 22, "Browse PNG / GIF",
                GuiUtil.alpha(t.surface, 230), t.text, GuiUtil.hover(mx, my, rx, py + 88, rw, 22));
        boolean isPro = LauncherGuard.isPremium();
        cardButton(ctx, rx, py + 114, rw, 22, isPro ? "Import URL (Clipboard)" : "Import URL [PRO]",
                GuiUtil.alpha(t.surface, 230), isPro ? t.accent : t.warning, GuiUtil.hover(mx, my, rx, py + 114, rw, 22));
        cardButton(ctx, rx, py + 140, rw, 22, "Open Capes Folder",
                GuiUtil.alpha(t.surface, 230), t.text, GuiUtil.hover(mx, my, rx, py + 140, rw, 22));
        cardButton(ctx, rx, py + 166, rw, 20, "Clear Cape",
                GuiUtil.alpha(t.danger, 45), t.danger, GuiUtil.hover(mx, my, rx, py + 166, rw, 20));

        GuiUtil.small(ctx, "Tip: Drag a PNG or GIF anywhere onto this window.", gx + 12, cy + 202, t.muted);

        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, gx + gw + 2, gy, gh, cosmeticsScroll, contentH, gh);
    }

    private void renderInspector(DrawContext ctx, Theme t, Layout l, int mx, int my) {
        int ix = l.inspX;
        int iy = l.bodyY + 8;
        int iw = l.inspectorW - 6;
        int ih = l.bodyH - 16;

        GuiUtil.glassCard(ctx, ix, iy, iw, ih, 6, GuiUtil.alpha(t.panel, 220), GuiUtil.alpha(t.border, 175), true);

        if (selectedModule == null) {
            GuiUtil.centered(ctx, "Select a module", ix + iw / 2, iy + 40, t.muted);
            return;
        }

        Module m = selectedModule;
        GuiUtil.enableScissor(ctx, ix + 1, iy + 1, ix + iw - 1, iy + ih - 1);

        int y = iy + 10 - inspectorScroll;
        int pad = 10;
        int cw = iw - pad * 2;

        GuiUtil.heading(ctx, GuiUtil.trimHeading(m.name, cw - 44), ix + pad, y, t.text);
        drawToggleSwitch(ctx, t, ix + iw - pad - 28, y - 1, m.enabled ? 1f : 0f);
        y += 14;
        GuiUtil.small(ctx, m.category.label + (m.hud ? " · HUD" : ""), ix + pad, y, t.accent);
        y += 12;

        for (String line : wrap(m.description, cw, 4)) {
            GuiUtil.small(ctx, line, ix + pad, y, t.muted);
            y += 10;
        }
        y += 6;

        String keyTxt = bindingModule == m ? "Press any key (Esc = clear)..." : "Keybind: " + m.keyName();
        cardButton(ctx, ix + pad, y, cw, 20, keyTxt,
                bindingModule == m ? GuiUtil.alpha(t.accent, 50) : GuiUtil.alpha(t.surface, 220),
                bindingModule == m ? t.accent : t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 20));
        y += 26;

        if (m.hud) {
            ctx.fill(ix + pad, y, ix + iw - pad, y + 1, GuiUtil.alpha(t.border, 140));
            y += 6;
            GuiUtil.small(ctx, "HUD LAYOUT", ix + pad, y, t.muted);
            y += 12;

            cardButton(ctx, ix + pad, y, cw, 18, "Background: " + (m.hudPanel ? "Glass Card" : "Minimal"),
                    GuiUtil.alpha(t.surface, 215), t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 22;

            cardButton(ctx, ix + pad, y, cw, 18, "Anchor: " + m.hudAnchorLabel(),
                    GuiUtil.alpha(t.surface, 215), t.text, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 22;

            int half = (cw - 4) / 2;
            cardButton(ctx, ix + pad, y, half, 18, "Scale -",
                    GuiUtil.alpha(t.surface, 215), t.text, GuiUtil.hover(mx, my, ix + pad, y, half, 18));
            cardButton(ctx, ix + pad + half + 4, y, half, 18, "Scale + (" + String.format(Locale.ROOT, "%.1f", m.scale) + "x)",
                    GuiUtil.alpha(t.surface, 215), t.text, GuiUtil.hover(mx, my, ix + pad + half + 4, y, half, 18));
            y += 22;

            cardButton(ctx, ix + pad, y, cw, 18, "Reset Position",
                    GuiUtil.alpha(t.surface, 215), t.muted, GuiUtil.hover(mx, my, ix + pad, y, cw, 18));
            y += 24;
        }

        if (!m.settings.isEmpty()) {
            ctx.fill(ix + pad, y, ix + iw - pad, y + 1, GuiUtil.alpha(t.border, 140));
            y += 6;
            GuiUtil.small(ctx, "SETTINGS", ix + pad, y, t.muted);
            y += 13;

            for (Setting s : m.settings) {
                if (!s.isVisible()) continue;
                boolean rowHover = GuiUtil.hover(mx, my, ix + pad, y, cw, 22);
                if (rowHover && s.description != null && !s.description.isEmpty()) {
                    pendingTooltip = wrap(s.description, 170, 3);
                    tooltipX = mx;
                    tooltipY = my;
                }

                switch (s.type) {
                    case BOOL -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 36), ix + pad, y + 4, t.text);
                        drawToggleSwitch(ctx, t, ix + iw - pad - 28, y + 2, s.getBool() ? 1f : 0f);
                        y += 22;
                    }
                    case NUMBER -> {
                        String val = Setting.formatNumber(s.getNumber());
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 40), ix + pad, y, t.text);
                        GuiUtil.small(ctx, val, ix + iw - pad - GuiUtil.smallWidth(val), y, t.accent);
                        y += 11;
                        float frac = (float) ((s.getNumber() - s.getMin()) / Math.max(1e-6, s.getMax() - s.getMin()));
                        frac = MathHelper.clamp(frac, 0f, 1f);
                        GuiUtil.fillRounded(ctx, ix + pad, y + 3, cw, 4, 2, GuiUtil.alpha(t.surface, 230));
                        GuiUtil.fillRounded(ctx, ix + pad, y + 3, Math.max(4, Math.round(cw * frac)), 4, 2, t.accent);
                        int knobX = ix + pad + Math.round((cw - 8) * frac);
                        GuiUtil.fillRounded(ctx, knobX, y + 1, 8, 8, 4, 0xFFFFFFFF);
                        y += 15;
                    }
                    case MODE -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 80), ix + pad, y + 5, t.text);
                        String mode = s.getMode();
                        int mw = Math.max(64, GuiUtil.smallWidth(mode) + 14);
                        cardButton(ctx, ix + iw - pad - mw, y + 1, mw, 17, mode,
                                GuiUtil.alpha(t.surface, 230), t.accent,
                                GuiUtil.hover(mx, my, ix + iw - pad - mw, y + 1, mw, 17));
                        y += 23;
                    }
                    case COLOR -> {
                        GuiUtil.small(ctx, GuiUtil.trim(s.name, cw - 48), ix + pad, y + 4, t.text);
                        int swX = ix + iw - pad - 34;
                        GuiUtil.fillRounded(ctx, swX, y + 1, 34, 15, 4, s.getInt());
                        GuiUtil.drawRoundedBorder(ctx, swX, y + 1, 34, 15, 4, GuiUtil.alpha(t.border, 220));
                        y += 22;
                    }
                    case TEXT -> {
                        GuiUtil.small(ctx, s.name, ix + pad, y, t.muted);
                        y += 11;
                        boolean active = editingTextSetting == s;
                        GuiUtil.fillRounded(ctx, ix + pad, y, cw, 18, 4, GuiUtil.alpha(t.surface, 230));
                        GuiUtil.drawRoundedBorder(ctx, ix + pad, y, cw, 18, 4, active ? t.accent : GuiUtil.alpha(t.border, 190));
                        String disp = s.getText().isEmpty() && !active ? "(empty)" : s.getText() + (active ? "_" : "");
                        GuiUtil.small(ctx, GuiUtil.trim(disp, cw - 10), ix + pad + 5, y + 5,
                                s.getText().isEmpty() && !active ? t.muted : t.text);
                        y += 24;
                    }
                    case ACTION -> {
                        cardButton(ctx, ix + pad, y, cw, 19, s.name,
                                GuiUtil.alpha(t.accent, 210), t.accentText,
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
            ctx.fill(ix + pad, y + 2, ix + iw - pad, y + 3, GuiUtil.alpha(t.border, 140));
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

        int totalH = (y + inspectorScroll) - (iy + 10) + 12;
        maxInspectorScroll = Math.max(0, totalH - ih);
        inspectorScroll = MathHelper.clamp(inspectorScroll, 0, maxInspectorScroll);

        GuiUtil.disableScissor(ctx);
        GuiUtil.drawScrollbar(ctx, t, ix + iw - 4, iy + 4, ih - 8, inspectorScroll, totalH, ih);
    }

    private int drawMacroEditor(DrawContext ctx, Theme t, int x, int y, int w, int mx, int my) {
        ctx.fill(x, y, x + w, y + 1, GuiUtil.alpha(t.border, 140));
        y += 6;
        GuiUtil.small(ctx, "MACROS (" + ConfigManager.macros.size() + ")", x, y, t.muted);
        y += 13;
        for (int i = 0; i < ConfigManager.macros.size(); i++) {
            ConfigManager.Macro mac = ConfigManager.macros.get(i);
            GuiUtil.glassCard(ctx, x, y, w, 40, 4, GuiUtil.alpha(t.surface, 210), GuiUtil.alpha(t.border, 160), false);
            String kLabel = bindingMacroIdx == i ? "..." : GuiUtil.keyName(mac.key);
            cardButton(ctx, x + 4, y + 4, 54, 15, kLabel,
                    GuiUtil.alpha(t.panel, 230), bindingMacroIdx == i ? t.accent : t.text,
                    GuiUtil.hover(mx, my, x + 4, y + 4, 54, 15));
            cardButton(ctx, x + w - 20, y + 4, 16, 15, "x",
                    GuiUtil.alpha(t.danger, 50), t.danger, GuiUtil.hover(mx, my, x + w - 20, y + 4, 16, 15));

            boolean ed = editingMacroIdx == i;
            GuiUtil.fillRounded(ctx, x + 4, y + 22, w - 8, 14, 3, GuiUtil.alpha(t.bg, 220));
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

    // -------------------------------------------------------------------------
    // HUD EDITOR OVERLAY
    // -------------------------------------------------------------------------
    private void renderHudEditor(DrawContext ctx, Theme t, int mx, int my) {
        ctx.fill(0, 0, width, height, GuiUtil.alpha(t.overlay, 120));

        if (showGrid) {
            int gCol = GuiUtil.alpha(t.border, 65);
            for (int gx = 0; gx < width; gx += 25) ctx.fill(gx, 0, gx + 1, height, gCol);
            for (int gy = 0; gy < height; gy += 25) ctx.fill(0, gy, width, gy + 1, gCol);
            ctx.fill(width / 2, 0, width / 2 + 1, height, GuiUtil.alpha(t.accent, 90));
            ctx.fill(0, height / 2, width, height / 2 + 1, GuiUtil.alpha(t.accent, 90));
        }

        MinecraftClient mc = MinecraftClient.getInstance();
        for (Module m : ModuleManager.modules()) {
            if (!m.hud) continue;
            if (!m.enabled && !showDisabledHud) continue;
            m.measureHud(mc);
            int rx = m.resolvedX(width);
            int ry = m.resolvedY(height);
            ModuleManager.drawHudModule(ctx, m, rx, ry, m.scale, m.hudPanel, m == selectedHud);
        }

        int tw = Math.min(420, Math.max(260, width - 20));
        int tx = (width - tw) / 2;
        int ty = 10;
        GuiUtil.glassCard(ctx, tx, ty, tw, 30, 7, GuiUtil.alpha(t.panel, 240), GuiUtil.alpha(t.border, 200), true);
        int bx = tx + 8;
        cardButton(ctx, bx, ty + 5, 52, 20, "Done", t.accent, t.accentText, GuiUtil.hover(mx, my, bx, ty + 5, 52, 20));
        bx += 58;
        cardButton(ctx, bx, ty + 5, 48, 20, showGrid ? "Grid" : "NoGrid",
                GuiUtil.alpha(t.surface, 225), t.text, GuiUtil.hover(mx, my, bx, ty + 5, 48, 20));
        bx += 54;
        cardButton(ctx, bx, ty + 5, 62, 20, snapToGrid ? "Snap 5px" : "Free",
                GuiUtil.alpha(t.surface, 225), t.text, GuiUtil.hover(mx, my, bx, ty + 5, 62, 20));
        bx += 68;
        cardButton(ctx, bx, ty + 5, 86, 20, showDisabledHud ? "Hide Off" : "Show All",
                GuiUtil.alpha(t.surface, 225), t.text, GuiUtil.hover(mx, my, bx, ty + 5, 86, 20));
        bx += 92;
        cardButton(ctx, bx, ty + 5, 76, 20, "Reset All",
                GuiUtil.alpha(t.danger, 55), t.danger, GuiUtil.hover(mx, my, bx, ty + 5, 76, 20));

        if (selectedHud != null) {
            String info = selectedHud.name + "  ·  " + String.format(Locale.ROOT, "%.1fx", selectedHud.scale) + "  (Scroll to resize)";
            GuiUtil.centeredSmall(ctx, info, width / 2, height - 18, t.text);
        } else {
            GuiUtil.centeredSmall(ctx, "Drag any HUD element · Scroll to resize · Esc to return", width / 2, height - 18, t.muted);
        }
    }

    // -------------------------------------------------------------------------
    // INPUT HANDLING (VIRTUAL-SCALED TO MATCH SCREEN LAYOUT)
    // -------------------------------------------------------------------------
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

        Layout l = new Layout(vw, vh);
        int hy = l.wy;

        int closeX = l.wx + l.ww - 30;
        if (GuiUtil.hover(mx, my, closeX, hy + 10, 22, 24)) {
            close();
            return true;
        }

        int hudBtnX = closeX - 80;
        if (GuiUtil.hover(mx, my, hudBtnX, hy + 10, 74, 24)) {
            hudEditor = true;
            return true;
        }

        int optBtnX = hudBtnX - 82;
        if (GuiUtil.hover(mx, my, optBtnX, hy + 10, 76, 24)) {
            OptimizationEngine.applyMaxFpsPreset();
            return true;
        }

        int sx = l.wx + l.navW + 10;
        int sw = Math.min(185, Math.max(96, l.gridW - 10));
        if (GuiUtil.hover(mx, my, sx, hy + 10, sw, 24)) {
            if (!searchQuery.isEmpty() && mx >= sx + sw - 18) {
                searchQuery = "";
                gridScroll = 0;
            }
            searchFocused = true;
            editingTextSetting = null;
            editingMacroIdx = -1;
            return true;
        }
        searchFocused = false;

        int nx = l.wx + 1;
        int iy = l.bodyY + 10;
        for (Tab tab : Tab.values()) {
            if (tab == Tab.THEMES) iy += 10;
            if (GuiUtil.hover(mx, my, nx + 8, iy, l.navW - 16, 24)) {
                activeTab = tab;
                gridScroll = 0;
                return true;
            }
            iy += 28;
        }

        if (GuiUtil.hover(mx, my, l.inspX, l.bodyY + 8, l.inspectorW - 6, l.bodyH - 16)) {
            if (clickInspector(l, selectedModule, mx, my, btn)) return true;
        }

        if (activeTab == Tab.THEMES) {
            int gx = l.gridX, gy = l.bodyY + 8, gw = l.gridW - 6, gh = l.bodyH - 16;
            if (GuiUtil.hover(mx, my, gx, gy, gw, gh)) {
                int thirdW = (gw - 24) / 3;
                int halfW = (gw - 18) / 2;
                int barY = gy - themeScroll;
                if (GuiUtil.hover(mx, my, gx + 6, barY + 6, thirdW, 22)) {
                    ConfigManager.setCustomFont(!ConfigManager.useCustomFont());
                    return true;
                }
                if (GuiUtil.hover(mx, my, gx + 12 + thirdW, barY + 6, thirdW, 22)) {
                    float cur = ConfigManager.menuScale();
                    float next = cur <= 0.05f ? 0.85f : (cur < 0.95f ? 1.0f : (cur < 1.08f ? 1.15f : 0.0f));
                    ConfigManager.setMenuScale(next);
                    return true;
                }
                if (GuiUtil.hover(mx, my, gx + 18 + thirdW * 2, barY + 6, thirdW, 22)) {
                    if (!LauncherGuard.isPremium()) {
                        showToast("Chroma RGB requires LowCore PRO");
                        return true;
                    }
                    ConfigManager.setChroma(!ConfigManager.isChroma());
                    return true;
                }
                if (GuiUtil.hover(mx, my, gx + 6, barY + 32, halfW, 22)) {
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
                if (GuiUtil.hover(mx, my, gx + 12 + halfW, barY + 32, halfW, 22)) {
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

                int startY = gy + 60 + 8;
                int cols = gw >= 280 ? 2 : 1, gap = 8;
                int cardW = cols == 2 ? (gw - gap) / 2 : gw, cardH = 54;
                for (int i = 0; i < Theme.ALL.size(); i++) {
                    int cx = gx + (i % cols) * (cardW + gap);
                    int cy = startY + (i / cols) * (cardH + gap) - themeScroll;
                    if (GuiUtil.hover(mx, my, cx, cy, cardW, cardH)) {
                        Theme picked = Theme.ALL.get(i);
                        if (picked.premium && !LauncherGuard.isPremium()) {
                            showToast(picked.name + " requires LowCore PRO");
                            return true;
                        }
                        ConfigManager.setThemeId(picked.id);
                        return true;
                    }
                }
            }
        } else if (activeTab == Tab.COSMETICS) {
            return clickCosmetics(l, mx, my);
        } else {
            List<Module> list = visibleModules();
            int gx = l.gridX, gy = l.bodyY + 8, gw = l.gridW - 6, gh = l.bodyH - 16;
            if (GuiUtil.hover(mx, my, gx, gy, gw, gh)) {
                int cols = gw >= 280 ? 2 : 1, gap = 8;
                int cardW = cols == 2 ? (gw - gap) / 2 : gw, cardH = 68;
                for (int i = 0; i < list.size(); i++) {
                    Module m = list.get(i);
                    int cx = gx + (i % cols) * (cardW + gap);
                    int cy = gy + (i / cols) * (cardH + gap) - gridScroll;
                    if (!GuiUtil.hover(mx, my, cx, cy, cardW, cardH)) continue;

                    if (GuiUtil.hover(mx, my, cx + cardW - 52, cy + 8, 14, 14)) {
                        m.favorite = !m.favorite;
                        ConfigManager.save();
                        return true;
                    }
                    if (btn == 1 || GuiUtil.hover(mx, my, cx + cardW - 38, cy + 7, 32, 18)) {
                        if (m.premium && !LauncherGuard.isPremium()) {
                            showToast(m.name + " requires LowCore PRO (Experimental)");
                            selectedModule = m;
                            return true;
                        }
                        m.toggle();
                        selectedModule = m;
                        return true;
                    }
                    selectedModule = m;
                    inspectorScroll = 0;
                    editingTextSetting = null;
                    return true;
                }
            }
        }
        return super.onMouseClicked(rawMx, rawMy, btn);
    }

    private boolean clickInspector(Layout l, Module m, double mx, double my, int btn) {
        if (m == null) return false;
        int ix = l.inspX, iy = l.bodyY + 8, iw = l.inspectorW - 6;
        int y = iy + 10 - inspectorScroll;
        int pad = 10, cw = iw - pad * 2;

        if (GuiUtil.hover(mx, my, ix + iw - pad - 32, y - 3, 32, 18)) {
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
                        int mw = Math.max(64, GuiUtil.smallWidth(s.getMode()) + 14);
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
                ConfigManager.Macro mac = ConfigManager.macros.get(i);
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

    private boolean clickCosmetics(Layout l, double mx, double my) {
        int gx = l.gridX;
        int py = l.bodyY + 8 - cosmeticsScroll + 52 + 12;
        int gw = l.gridW - 6;
        int px = gx + 12;
        int pw = 88;
        int rx = px + pw + 14;
        int rw = Math.max(110, gw - pw - 38);

        if (GuiUtil.hover(mx, my, rx, py + 34, rw, 22)) {
            CapeManager.setEnabled(!CapeManager.enabled());
            return true;
        }
        int fw = (rw - 8) / 3;
        for (int i = 0; i < 3; i++) {
            if (GuiUtil.hover(mx, my, rx + i * (fw + 4), py + 62, fw, 20)) {
                CapeManager.setFitMode(i);
                return true;
            }
        }
        if (GuiUtil.hover(mx, my, rx, py + 88, rw, 22)) {
            CapeManager.browseAndImport();
            return true;
        }
        if (GuiUtil.hover(mx, my, rx, py + 114, rw, 22)) {
            if (!LauncherGuard.isPremium()) {
                showToast("URL cape import requires LowCore PRO");
                return true;
            }
            var kb = MinecraftClient.getInstance().keyboard;
            String clip = kb != null ? kb.getClipboard() : "";
            CapeManager.importFromUrl(clip);
            return true;
        }
        if (GuiUtil.hover(mx, my, rx, py + 140, rw, 22)) {
            CapeManager.openFolder();
            return true;
        }
        if (GuiUtil.hover(mx, my, rx, py + 166, rw, 20)) {
            CapeManager.clear();
            return true;
        }
        return false;
    }

    private boolean handleHudEditorClick(double mx, double my, int btn) {
        int tw = Math.min(420, Math.max(260, width - 20));
        int tx = (width - tw) / 2, ty = 10;
        int bx = tx + 8;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 52, 20)) {
            hudEditor = false;
            return true;
        }
        bx += 58;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 48, 20)) {
            showGrid = !showGrid;
            return true;
        }
        bx += 54;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 62, 20)) {
            snapToGrid = !snapToGrid;
            return true;
        }
        bx += 68;
        if (GuiUtil.hover(mx, my, bx, ty + 5, 86, 20)) {
            showDisabledHud = !showDisabledHud;
            return true;
        }
        bx += 92;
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
        Layout l = new Layout(virtualW(uiScale), virtualH(uiScale));
        int delta = (int) Math.round(-vertical * 20);
        if (GuiUtil.hover(mx, my, l.inspX, l.bodyY + 8, l.inspectorW - 6, l.bodyH - 16)) {
            inspectorScroll = MathHelper.clamp(inspectorScroll + delta, 0, maxInspectorScroll);
            return true;
        }
        if (activeTab == Tab.THEMES) {
            themeScroll = MathHelper.clamp(themeScroll + delta, 0, maxThemeScroll);
            return true;
        }
        if (activeTab == Tab.COSMETICS) {
            cosmeticsScroll = MathHelper.clamp(cosmeticsScroll + delta, 0, maxCosmeticsScroll);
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

        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                gridScroll = 0;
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
        if (searchFocused) {
            searchQuery += chr;
            gridScroll = 0;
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
            if (name.endsWith(".png") || name.endsWith(".gif") || name.endsWith(".jpg") || name.endsWith(".jpeg")) {
                CapeManager.importFile(f);
                activeTab = Tab.COSMETICS;
                return true;
            }
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // COLOR PICKER POPOVER
    // -------------------------------------------------------------------------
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
        GuiUtil.glassCard(ctx, pickerX, pickerY, pw, ph, 7, GuiUtil.alpha(t.panel, 248), t.accent, true);

        int fx = pickerX + 10, fy = pickerY + 10, fw = 110, fh = 86;
        int steps = 16;
        for (int ix = 0; ix < steps; ix++) {
            float sat = (ix + 0.5f) / steps;
            for (int iy = 0; iy < steps; iy++) {
                float val = 1f - (iy + 0.5f) / steps;
                int rgb = java.awt.Color.HSBtoRGB(pickerHue, sat, val);
                int rx0 = fx + (ix * fw) / steps;
                int ry0 = fy + (iy * fh) / steps;
                int rx1 = fx + ((ix + 1) * fw) / steps;
                int ry1 = fy + ((iy + 1) * fh) / steps;
                ctx.fill(rx0, ry0, rx1, ry1, rgb | 0xFF000000);
            }
        }
        int cx = fx + Math.round(pickerSat * (fw - 4));
        int cy = fy + Math.round((1f - pickerVal) * (fh - 4));
        GuiUtil.border(ctx, cx, cy, 5, 5, 0xFFFFFFFF);

        int hx = fx + fw + 8, hw = 16;
        for (int i = 0; i < fh; i++) {
            int rgb = java.awt.Color.HSBtoRGB((float) i / fh, 1f, 1f) | 0xFF000000;
            ctx.fill(hx, fy + i, hx + hw, fy + i + 1, rgb);
        }
        int hy = fy + Math.round(pickerHue * (fh - 2));
        ctx.fill(hx - 1, hy, hx + hw + 1, hy + 2, 0xFFFFFFFF);

        int ay = fy + fh + 8, aw = pw - 20;
        GuiUtil.fillRounded(ctx, fx, ay, aw, 10, 3, GuiUtil.alpha(t.surface, 230));
        int fullRgb = java.awt.Color.HSBtoRGB(pickerHue, pickerSat, pickerVal) & 0xFFFFFF;
        for (int i = 0; i < aw; i++) {
            int a = Math.round((i / (float) aw) * 255);
            ctx.fill(fx + i, ay, fx + i + 1, ay + 10, (a << 24) | fullRgb);
        }
        int ax = fx + Math.round((pickerAlpha / 255f) * (aw - 3));
        ctx.fill(ax, ay - 1, ax + 3, ay + 11, 0xFFFFFFFF);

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

    // -------------------------------------------------------------------------
    // HELPERS
    // -------------------------------------------------------------------------
    private void updateSlider(double mx) {
        if (draggingSlider == null) return;
        double frac = MathHelper.clamp((mx - sliderDragX) / Math.max(1.0, sliderDragW), 0.0, 1.0);
        double val = draggingSlider.getMin() + frac * (draggingSlider.getMax() - draggingSlider.getMin());
        draggingSlider.setValue(val);
    }

    private List<Module> visibleModules() {
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        List<Module> out = new ArrayList<>();
        for (Module m : ModuleManager.modules()) {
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
        out.sort(Comparator.comparing((Module m) -> !m.favorite)
                .thenComparingInt(m -> m.category.ordinal())
                .thenComparing(m -> m.name));
        return out;
    }

    private int countForTab(Tab tab) {
        if (tab == Tab.THEMES) return Theme.ALL.size();
        if (tab == Tab.COSMETICS) return 0;
        if (tab == Tab.ALL) return ModuleManager.modules().size();
        int c = 0;
        for (Module m : ModuleManager.modules()) {
            if ((tab == Tab.PERFORMANCE && m.category == Category.PERFORMANCE)
                    || (tab == Tab.VISUALS && m.category == Category.VISUALS)
                    || (tab == Tab.HUD && m.category == Category.HUD)
                    || (tab == Tab.COMBAT && m.category == Category.COMBAT)
                    || (tab == Tab.UTILITY && m.category == Category.UTILITY)) {
                c++;
            }
        }
        return c;
    }

    private static void drawToggleSwitch(DrawContext ctx, Theme t, int x, int y, float progress) {
        int w = 28, h = 14;
        int trackCol = GuiUtil.lerpColor(GuiUtil.alpha(t.surface, 230), t.accent, progress);
        int borderCol = GuiUtil.lerpColor(GuiUtil.alpha(t.border, 200), t.accent, progress);
        GuiUtil.fillRounded(ctx, x, y, w, h, 7, trackCol);
        GuiUtil.drawRoundedBorder(ctx, x, y, w, h, 7, borderCol);
        int thumbX = x + 2 + Math.round(progress * (w - 14));
        GuiUtil.fillRounded(ctx, thumbX, y + 2, 10, 10, 5, 0xFFFFFFFF);
    }

    private static void cardButton(DrawContext ctx, int x, int y, int w, int h, String label,
                                   int fill, int textColor, boolean hovered) {
        int bg = hovered ? GuiUtil.lerpColor(fill, 0xFFFFFFFF, 0.08f) : fill;
        GuiUtil.fillRounded(ctx, x, y, w, h, 4, bg);
        GuiUtil.centeredSmall(ctx, GuiUtil.trim(label, w - 8), x + w / 2, y + (h - 7) / 2, textColor);
    }

    private static void drawBits(DrawContext ctx, String[] bits, int x, int y, int scale, int color) {
        if (bits == null) return;
        for (int row = 0; row < bits.length; row++) {
            String line = bits[row];
            for (int col = 0; col < line.length(); col++) {
                if (line.charAt(col) == '#') {
                    ctx.fill(x + col * scale, y + row * scale,
                            x + (col + 1) * scale, y + (row + 1) * scale, color);
                }
            }
        }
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
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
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
        return lines;
    }
}
