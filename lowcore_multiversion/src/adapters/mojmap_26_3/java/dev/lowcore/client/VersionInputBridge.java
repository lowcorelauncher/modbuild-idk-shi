package dev.lowcore.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/** Keyboard input bridge for MC 26.3+ (SDL / InputConstants.Type.KEYBOARD). */
public final class VersionInputBridge {
    private VersionInputBridge() {
    }

    public static InputConstants.Type keyboardType() {
        return InputConstants.Type.KEYBOARD;
    }

    public static boolean isKeyDown(Minecraft client, int key) {
        return key >= 0 && InputConstants.isKeyDown(key);
    }
}
