package dev.lowcore.core;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.gui.GuiUtil;
import dev.lowcore.gui.ScreenWatermark;
import dev.lowcore.replay.ReplayEngine;
import dev.lowcore.replay.VideoScreenCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ModuleManager {
    private static final List<Module> MODULES = new ArrayList<>();
    private static final List<Module> HUD_MODULES = new ArrayList<>();
    private static final Map<String, Module> BY_ID = new HashMap<>();
    private static final Set<Integer> PRESSED = new HashSet<>();
    private static final Set<Integer> NEXT_PRESSED = new HashSet<>();
    private static boolean initialized;
    private static boolean initialSynced;
    private static Module cachedZoomMod;
    private static Module cachedAutoTextMod;
    private static Module cachedHitboxMod;
    public static volatile boolean renderingHudEditor;

    private ModuleManager() {
    }

    public static void init() {
        LauncherGuard.verifyOrThrow();
        if (initialized) return;
        initialized = true;
        Modules.registerAll();
        rebuildHudModules();
        ConfigManager.load();
    }

    public static void rebuildHudModules() {
        HUD_MODULES.clear();
        for (Module m : MODULES) {
            if (m.hud && m.hasHudRenderer()) {
                HUD_MODULES.add(m);
            }
        }
    }

    public static Module register(Module module) {
        MODULES.add(module);
        BY_ID.put(module.id, module);
        if (module.hud && module.hasHudRenderer() && !HUD_MODULES.contains(module)) {
            HUD_MODULES.add(module);
        }
        if ("zoom".equals(module.id)) cachedZoomMod = module;
        else if ("auto_text".equals(module.id)) cachedAutoTextMod = module;
        else if ("hitbox".equals(module.id)) cachedHitboxMod = module;
        return module;
    }

    public static List<Module> modules() {
        return MODULES;
    }

    public static Module get(String id) {
        return BY_ID.get(id);
    }

    public static boolean isEnabled(String id) {
        Module m = BY_ID.get(id);
        return m != null && m.enabled;
    }

    public static Theme theme() {
        return Theme.byId(ConfigManager.themeId());
    }

    public static void resetHudAll() {
        for (Module m : MODULES) {
            if (m.hud) m.resetHud();
        }
        ConfigManager.save();
    }

    public static void tick(Minecraft client) {
        if (!LauncherGuard.checkGate(0x3F)) return;
        if (!initialSynced && client.debugEntries != null) {
            initialSynced = true;
            Module hitbox = cachedHitboxMod != null ? cachedHitboxMod : get("hitbox");
            if (hitbox != null && hitbox.enabled) {
                Modules.setEntityHitboxes(client, true);
            }
        }
        ConfigManager.flush();
        ClientState.tick(client);
        OptimizationEngine.tick(client);

        NEXT_PRESSED.clear();
        boolean inGame = VersionScreenBridge.get(client) == null;

        for (Module m : MODULES) {
            if (m.key >= 0 && GuiUtil.isKeyDown(m.key)) {
                NEXT_PRESSED.add(m.key);
                if (m.momentary) {
                    if (inGame && !m.enabled) m.setEnabled(true);
                } else if (!PRESSED.contains(m.key) && inGame) {
                    m.toggle();
                }
            } else if (m.momentary && m.enabled && m.key >= 0) {
                m.setEnabled(false);
            }

            if (m.enabled) {
                m.onTick(client);
            }
        }

        Module zoom = cachedZoomMod != null ? cachedZoomMod : get("zoom");
        float targetZoom = (zoom != null && zoom.enabled)
                ? (float) Math.max(1.2, zoom.number("level"))
                : 1.0f;
        float lerpSpeed = (zoom != null && zoom.bool("smooth")) ? 0.35f : 1.0f;
        ClientState.currentZoomFactor += (targetZoom - ClientState.currentZoomFactor) * lerpSpeed;
        if (Math.abs(targetZoom - ClientState.currentZoomFactor) < 0.01f) {
            ClientState.currentZoomFactor = targetZoom;
        }

        Module autoText = cachedAutoTextMod != null ? cachedAutoTextMod : get("auto_text");
        if (autoText != null && autoText.enabled && inGame) {
            long now = System.currentTimeMillis();
            for (ConfigManager.Macro macro : ConfigManager.macros) {
                if (macro.key >= 0 && GuiUtil.isKeyDown(macro.key)) {
                    NEXT_PRESSED.add(macro.key);
                    if (!PRESSED.contains(macro.key) && macro.text != null && !macro.text.isBlank()) {
                        long cooldown = Math.max(80L, macro.delayMs);
                        if (now - macro.lastSent >= cooldown) {
                            sendMacro(client, macro.text);
                            macro.lastSent = now;
                        }
                    }
                }
            }
        }

        PRESSED.clear();
        PRESSED.addAll(NEXT_PRESSED);
    }

    public static void sendMacro(Minecraft client, String text) {
        ClientPacketListener connection = client.getConnection();
        if (connection == null || text == null || text.isBlank()) return;
        String trimmed = text.trim();
        if (trimmed.startsWith("/")) {
            Module autoText = get("auto_text");
            if (autoText == null || autoText.bool("commands")) {
                connection.sendCommand(trimmed.substring(1));
            }
        } else {
            connection.sendChat(trimmed);
        }
    }

    private static long lastHudMeasureMs;

    public static void renderHud(GuiGraphicsExtractor graphics, float tickDelta) {
        ClientState.recordFrame();
        Minecraft client = Minecraft.getInstance();
        if (VersionScreenBridge.isHudHidden(client) || VersionScreenBridge.get(client) != null) return;

        boolean hideLowCoreHudForRec = ReplayEngine.isRecording() && !ReplayEngine.showLowCoreHudInRecording();
        if (!hideLowCoreHudForRec) {
            Modules.renderFullScreenEffects(graphics, client);
        }

        long now = System.currentTimeMillis();
        boolean doMeasure = (now - lastHudMeasureMs) >= 200L;
        if (doMeasure) lastHudMeasureMs = now;

        int sw = graphics.guiWidth();
        int sh = graphics.guiHeight();
        for (int i = 0, n = HUD_MODULES.size(); i < n; i++) {
            Module m = HUD_MODULES.get(i);
            if (!m.enabled) continue;
            if (hideLowCoreHudForRec && !("replay_recorder".equals(m.id) && VideoScreenCapture.isNonGlRendererActive())) continue;
            if (!m.shouldRenderHud(client)) continue;
            if (doMeasure || m.hudWidth <= 0) m.measureHud(client);
            int rx = m.resolvedX(sw);
            int ry = m.resolvedY(sh);
            drawHudModule(graphics, m, rx, ry, m.scale, m.hudPanel, false);
        }
        if (!hideLowCoreHudForRec && !ConfigManager.hasSeenWelcomeHint()) {
            ScreenWatermark.renderFirstLaunchHint(graphics, sw, sh, true);
        }
    }

    public static void drawHudModule(GuiGraphicsExtractor graphics, Module m, int x, int y, float scale, boolean drawPanel, boolean selectedInEditor) {
        Theme t = theme();
        int w = Math.max(20, m.hudWidth);
        int h = Math.max(12, m.hudHeight);
        boolean isTarget = "target_hud".equals(m.id);

        GuiUtil.push(graphics);
        GuiUtil.translate(graphics, (float) x, (float) y);
        if (Math.abs(scale - 1.0f) > 0.005f) {
            GuiUtil.scale(graphics, scale, scale);
        }

        if (drawPanel) {
            int accent = Theme.effectiveAccent(t, 0L);
            int radius = isTarget ? 9 : 6;
            int alphaVal = t.light ? 196 : (isTarget ? 156 : 126);
            int rim = selectedInEditor ? GuiUtil.alpha(accent, 235) : GuiUtil.alpha(t.glassRim, t.light ? 130 : 90);
            GuiUtil.fillRounded(graphics, 0, 0, w, h, radius, GuiUtil.alpha(t.panel, alphaVal));
            GuiUtil.drawRoundedBorder(graphics, 0, 0, w, h, radius, rim);
            if (isTarget) {
                GuiUtil.fillRounded(graphics, -4, 7, 2, h - 14, 1, GuiUtil.alpha(accent, 240));
            }
        } else if (selectedInEditor) {
            GuiUtil.drawRoundedBorder(graphics, -1, -1, w + 2, h + 2, 6, GuiUtil.alpha(Theme.effectiveAccent(t, 0L), 225));
        }

        m.renderHud(graphics, 0, 0, w, h);
        GuiUtil.pop(graphics);

        m.lastX = x;
        m.lastY = y;
        m.lastWidth = Math.max(8, Math.round(w * scale));
        m.lastHeight = Math.max(8, Math.round(h * scale));
    }
}
