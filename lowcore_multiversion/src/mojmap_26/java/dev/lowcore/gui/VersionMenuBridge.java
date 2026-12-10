package dev.lowcore.gui;

import dev.lowcore.client.VersionScreenBridge;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

public final class VersionMenuBridge {
    private static String cachedMcVersion;
    private static String cachedModVersion;

    private VersionMenuBridge() {
    }

    public static void openSingleplayer(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new SelectWorldScreen(parent));
    }

    public static void openMultiplayer(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new JoinMultiplayerScreen(parent));
    }

    public static void openRealms(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        try {
            Class<?> cls = Class.forName("com.mojang.realmsclient.RealmsMainScreen");
            Object scr = cls.getConstructor(Screen.class).newInstance(parent);
            VersionScreenBridge.set(mc, (Screen) scr);
            return;
        } catch (Throwable ignored) {
        }
        VersionScreenBridge.set(mc, new JoinMultiplayerScreen(parent));
    }

    public static void openOptions(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        String[] candidates = {
                "net.minecraft.client.gui.screens.options.OptionsScreen",
                "net.minecraft.client.gui.screens.OptionsScreen"
        };
        for (String cname : candidates) {
            try {
                Class<?> cls = Class.forName(cname);
                Object scr = cls.getConstructor(Screen.class, Options.class).newInstance(parent, mc.options);
                VersionScreenBridge.set(mc, (Screen) scr);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    public static void openVanillaTitleScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new TitleScreen());
    }

    public static void setScreen(Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, screen);
    }

    public static Screen currentScreen() {
        return VersionScreenBridge.get(Minecraft.getInstance());
    }

    public static void quitGame() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) mc.stop();
    }

    public static int fps() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.getFps() : 0;
    }

    public static String playerName() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getUser() != null) {
            String u = mc.getUser().getName();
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
                    .orElse("26.1");
        } catch (Throwable ignored) {
            cachedMcVersion = "26.1";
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
