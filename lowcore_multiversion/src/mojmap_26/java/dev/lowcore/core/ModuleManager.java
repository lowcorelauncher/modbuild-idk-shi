package dev.lowcore.core;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ModuleManager {
    private static final List<Module> MODULES = new ArrayList<>();
    private static final Set<Integer> PRESSED = new HashSet<>();
    private static boolean initialized;
    private static boolean initialSynced;

    private ModuleManager() {
    }

    public static void init() {
        LauncherGuard.verifyOrThrow();
        if (initialized) return;
        initialized = true;
        Modules.registerAll();
        ConfigManager.load();
    }

    public static Module register(Module module) {
        MODULES.add(module);
        return module;
    }

    public static List<Module> modules() {
        return MODULES;
    }

    public static Module get(String id) {
        for (Module m : MODULES) {
            if (m.id.equals(id)) return m;
        }
        return null;
    }

    public static boolean isEnabled(String id) {
        Module m = get(id);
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
            Module hitbox = get("hitbox");
            if (hitbox != null && hitbox.enabled) {
                Modules.setEntityHitboxes(client, true);
            }
        }
        ConfigManager.flush();
        ClientState.tick(client);
        OptimizationEngine.tick(client);

        Set<Integer> nextPressed = new HashSet<>();
        boolean inGame = VersionScreenBridge.get(client) == null;

        for (Module m : MODULES) {
            if (m.key >= 0 && GuiUtil.isKeyDown(m.key)) {
                nextPressed.add(m.key);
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

        Module zoom = get("zoom");
        float targetZoom = (zoom != null && zoom.enabled)
                ? (float) Math.max(1.2, zoom.number("level"))
                : 1.0f;
        float lerpSpeed = (zoom != null && zoom.bool("smooth")) ? 0.35f : 1.0f;
        ClientState.currentZoomFactor += (targetZoom - ClientState.currentZoomFactor) * lerpSpeed;
        if (Math.abs(targetZoom - ClientState.currentZoomFactor) < 0.01f) {
            ClientState.currentZoomFactor = targetZoom;
        }

        Module autoText = get("auto_text");
        if (autoText != null && autoText.enabled && inGame) {
            long now = System.currentTimeMillis();
            for (ConfigManager.Macro macro : ConfigManager.macros) {
                if (macro.key >= 0 && GuiUtil.isKeyDown(macro.key)) {
                    nextPressed.add(macro.key);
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
        PRESSED.addAll(nextPressed);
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

    public static void renderHud(GuiGraphicsExtractor graphics, float tickDelta) {
        Minecraft client = Minecraft.getInstance();
        if (VersionScreenBridge.isHudHidden(client) || VersionScreenBridge.get(client) != null) return;

        int sw = graphics.guiWidth();
        int sh = graphics.guiHeight();
        for (Module m : MODULES) {
            if (!m.enabled || !m.hud || !m.hasHudRenderer()) continue;
            m.measureHud(client);
            int rx = m.resolvedX(sw);
            int ry = m.resolvedY(sh);
            drawHudModule(graphics, m, rx, ry, m.scale, m.hudPanel, false);
        }
    }

    public static void drawHudModule(GuiGraphicsExtractor graphics, Module m, int x, int y, float scale, boolean drawPanel, boolean selectedInEditor) {
        Theme t = theme();
        int w = Math.max(20, m.hudWidth);
        int h = Math.max(12, m.hudHeight);

        GuiUtil.push(graphics);
        GuiUtil.translate(graphics, (float) x, (float) y);
        if (Math.abs(scale - 1.0f) > 0.005f) {
            GuiUtil.scale(graphics, scale, scale);
        }

        if (drawPanel) {
            int accent = Theme.effectiveAccent(t, 0L);
            int bg = GuiUtil.alpha(t.panel, t.light ? 225 : 190);
            int brd = selectedInEditor ? GuiUtil.alpha(accent, 235) : GuiUtil.alpha(t.border, t.light ? 170 : 140);
            GuiUtil.glassCard(graphics, 0, 0, w, h, 5, bg, brd, true);
            graphics.fill(1, 3, 3, h - 3, GuiUtil.alpha(accent, selectedInEditor ? 255 : 200));
        } else if (selectedInEditor) {
            GuiUtil.drawRoundedBorder(graphics, -1, -1, w + 2, h + 2, 5, GuiUtil.alpha(Theme.effectiveAccent(t, 0L), 210));
        }

        m.renderHud(graphics, 0, 0, w, h);
        GuiUtil.pop(graphics);

        m.lastX = x;
        m.lastY = y;
        m.lastWidth = Math.max(8, Math.round(w * scale));
        m.lastHeight = Math.max(8, Math.round(h * scale));
    }
}
