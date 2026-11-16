package dev.lowcore.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Screen access bridge for MC 26.3+ (Minecraft#gui.screen() / setScreen). */
public final class VersionScreenBridge {
    private VersionScreenBridge() {
    }

    public static Screen get(Minecraft client) {
        return (client == null || client.gui == null) ? null : client.gui.screen();
    }

    public static void set(Minecraft client, Screen screen) {
        if (client != null && client.gui != null) {
            client.gui.setScreen(screen);
        }
    }

    public static boolean isHudHidden(Minecraft client) {
        return client != null && client.gui != null && client.gui.hud != null && client.gui.hud.isHidden();
    }
}
