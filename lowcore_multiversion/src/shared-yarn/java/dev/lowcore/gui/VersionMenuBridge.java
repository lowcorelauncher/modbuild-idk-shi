package dev.lowcore.gui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;

public final class VersionMenuBridge {
    private static String cachedMcVersion;
    private static String cachedModVersion;

    private VersionMenuBridge() {
    }

    public static void openSingleplayer(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new SelectWorldScreen(parent));
    }

    public static void openMultiplayer(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new MultiplayerScreen(parent));
    }

    public static void openRealms(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        try {
            Class<?> cls = Class.forName("net.minecraft.client.realms.gui.screen.RealmsMainScreen");
            Object scr = cls.getConstructor(Screen.class).newInstance(parent);
            mc.setScreen((Screen) scr);
            return;
        } catch (Throwable ignored) {
        }
        mc.setScreen(new MultiplayerScreen(parent));
    }

    public static void openOptions(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new OptionsScreen(parent, mc.options));
    }

    public static void openVanillaTitleScreen() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new TitleScreen());
    }

    public static void setScreen(Screen screen) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(screen);
    }

    public static Screen currentScreen() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null ? mc.currentScreen : null;
    }

    public static void quitGame() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.scheduleStop();
    }

    public static int fps() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null ? mc.getCurrentFps() : 0;
    }

    public static String playerName() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.getSession() != null) {
            String u = mc.getSession().getUsername();
            if (u != null && !u.isBlank()) return u;
        }
        return "Player";
    }

    public static String mcVersion() {
        if (cachedMcVersion != null) return cachedMcVersion;
        try {
            cachedMcVersion = FabricLoader.getInstance()
                    .getModContainer("minecraft")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("1.21");
        } catch (Throwable ignored) {
            cachedMcVersion = "1.21";
        }
        return cachedMcVersion;
    }

    public static String modVersion() {
        if (cachedModVersion != null) return cachedModVersion;
        try {
            String raw = FabricLoader.getInstance()
                    .getModContainer("lowcore")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("2.0.0");
            int plus = raw.indexOf('+');
            cachedModVersion = plus > 0 ? raw.substring(0, plus) : raw;
        } catch (Throwable ignored) {
            cachedModVersion = "2.0.0";
        }
        return cachedModVersion;
    }
}
