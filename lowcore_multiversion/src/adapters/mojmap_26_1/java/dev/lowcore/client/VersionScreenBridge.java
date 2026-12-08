package dev.lowcore.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Screen access bridge for MC 26.1.x (Minecraft#screen / setScreen). */
public final class VersionScreenBridge {
    private VersionScreenBridge() {}

    public static Screen get(Minecraft client) {
        return client == null ? null : client.screen;
    }

    public static void set(Minecraft client, Screen screen) {
        if (client != null) {
            client.setScreen(screen);
        }
    }

    public static boolean isHudHidden(Minecraft client) {
        return client != null && client.options != null && client.options.hideGui;
    }

    public static boolean hasOverlay(Minecraft client) {
        return client != null && client.getOverlay() != null;
    }
}
