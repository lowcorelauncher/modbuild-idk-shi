package dev.lowcore.core;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class Module {
    public enum Anchor {
        TOP_LEFT,
        TOP_CENTER,
        TOP_RIGHT,
        CENTER,
        BOTTOM_LEFT,
        BOTTOM_CENTER,
        BOTTOM_RIGHT
    }

    @FunctionalInterface
    public interface HudRenderer {
        void render(DrawContext context, int x, int y, int width, int height);
    }

    @FunctionalInterface
    public interface HudMeasure {
        void measure(Module module, MinecraftClient client);
    }

    public final String id;
    public final String name;
    public final String description;
    public final Category category;
    public final List<Setting> settings = new ArrayList<>();
    private final Map<String, Setting> settingMap = new HashMap<>();

    public boolean enabled;
    public boolean premium;
    public boolean favorite;
    public int key = -1;
    public boolean hud;
    public boolean momentary;
    public boolean hudPanel = true;
    public Anchor anchor = Anchor.TOP_LEFT;
    public int offsetX = 10;
    public int offsetY = 10;
    public float scale = 1.0f;
    public int hudWidth = 90;
    public int hudHeight = 20;

    public Anchor defaultAnchor = Anchor.TOP_LEFT;
    public int defaultOffsetX = 10;
    public int defaultOffsetY = 10;
    public float defaultScale = 1.0f;
    public boolean defaultHudPanel = true;

    public int lastX;
    public int lastY;
    public int lastWidth;
    public int lastHeight;
    public float hoverAnim;
    public float toggleAnim;

    private Consumer<MinecraftClient> ticker;
    private HudRenderer hudRenderer;
    private HudMeasure hudMeasure;
    private Predicate<MinecraftClient> hudVisible;
    private Runnable enableAction;
    private Runnable disableAction;

    public Module(String id, String name, String description, Category category) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.category = category;
    }

    public Module key(int key) {
        this.key = key;
        return this;
    }

    public Module premium() {
        this.premium = true;
        return this;
    }

    public Module hud(int width, int height, Anchor anchor, int offsetX, int offsetY) {
        this.hud = true;
        this.hudWidth = width;
        this.hudHeight = height;
        this.anchor = anchor;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.defaultAnchor = anchor;
        this.defaultOffsetX = offsetX;
        this.defaultOffsetY = offsetY;
        this.defaultScale = 1.0f;
        this.defaultHudPanel = true;
        return this;
    }

    public Module tick(Consumer<MinecraftClient> ticker) {
        this.ticker = ticker;
        return this;
    }

    public Module renderer(HudRenderer renderer) {
        this.hudRenderer = renderer;
        return this;
    }

    public Module measure(HudMeasure measure) {
        this.hudMeasure = measure;
        return this;
    }

    public Module visibleWhen(Predicate<MinecraftClient> predicate) {
        this.hudVisible = predicate;
        return this;
    }

    public Module onEnable(Runnable action) {
        this.enableAction = action;
        return this;
    }

    public Module onDisable(Runnable action) {
        this.disableAction = action;
        return this;
    }

    public Setting add(Setting setting) {
        setting.onChange(s -> {
            if (!ConfigManager.isLoading()) ConfigManager.save();
        });
        settings.add(setting);
        settingMap.put(setting.id, setting);
        return setting;
    }

    public Setting setting(String id) {
        return settingMap.get(id);
    }

    public boolean bool(String id) {
        Setting s = settingMap.get(id);
        return s != null && s.getBool();
    }

    public double number(String id) {
        Setting s = settingMap.get(id);
        return s == null ? 0.0 : s.getNumber();
    }

    public int color(String id) {
        Setting s = settingMap.get(id);
        return s == null ? 0xFFFFFFFF : s.getInt();
    }

    public String text(String id) {
        Setting s = settingMap.get(id);
        return s == null ? "" : s.getText();
    }

    public String mode(String id) {
        Setting s = settingMap.get(id);
        return s == null ? "" : s.getMode();
    }

    public void setEnabled(boolean value) {
        if (value && premium && !LauncherGuard.checkPremiumGate(id.hashCode())) {
            this.enabled = false;
            return;
        }
        if (this.enabled == value) return;
        this.enabled = value;
        if (value) {
            if (enableAction != null) enableAction.run();
        } else {
            if (disableAction != null) disableAction.run();
        }
        if (!ConfigManager.isLoading() && !momentary) ConfigManager.save();
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public void onTick(MinecraftClient client) {
        if (ticker != null) ticker.accept(client);
    }

    public boolean hasHudRenderer() {
        return hudRenderer != null;
    }

    public boolean shouldRenderHud(MinecraftClient client) {
        return hudVisible == null || hudVisible.test(client);
    }

    public void measureHud(MinecraftClient client) {
        if (hudMeasure != null) hudMeasure.measure(this, client);
    }

    public void renderHud(DrawContext context, int x, int y, int width, int height) {
        this.lastX = x;
        this.lastY = y;
        this.lastWidth = width;
        this.lastHeight = height;
        if (hudRenderer != null) {
            hudRenderer.render(context, x, y, width, height);
        }
    }

    public int resolvedX(int screenWidth) {
        int scaledW = Math.max(8, Math.round(hudWidth * scale));
        return switch (anchor) {
            case TOP_LEFT, BOTTOM_LEFT -> offsetX;
            case TOP_CENTER, CENTER, BOTTOM_CENTER -> (screenWidth - scaledW) / 2 + offsetX;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenWidth - scaledW - offsetX;
        };
    }

    public int resolvedY(int screenHeight) {
        int scaledH = Math.max(8, Math.round(hudHeight * scale));
        return switch (anchor) {
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> offsetY;
            case CENTER -> (screenHeight - scaledH) / 2 + offsetY;
            case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> screenHeight - scaledH - offsetY;
        };
    }

    public void resetHud() {
        this.anchor = defaultAnchor;
        this.offsetX = defaultOffsetX;
        this.offsetY = defaultOffsetY;
        this.scale = defaultScale;
        this.hudPanel = defaultHudPanel;
    }

    public String keyName() {
        if (key < 0) return "NONE";
        try {
            return InputUtil.Type.KEYSYM.createFromCode(key).getLocalizedText().getString().toUpperCase();
        } catch (Throwable ignored) {
            return "KEY " + key;
        }
    }

    public String hudAnchorLabel() {
        return switch (anchor) {
            case TOP_LEFT -> "Top left";
            case TOP_CENTER -> "Top center";
            case TOP_RIGHT -> "Top right";
            case CENTER -> "Center";
            case BOTTOM_LEFT -> "Bottom left";
            case BOTTOM_CENTER -> "Bottom center";
            case BOTTOM_RIGHT -> "Bottom right";
        };
    }
}
