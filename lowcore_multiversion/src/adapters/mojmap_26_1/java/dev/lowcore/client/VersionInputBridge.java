package dev.lowcore.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.lwjgl.glfw.GLFW;

/** Keyboard & entity input bridge for MC 26.1.x (GLFW / InputConstants.Type.KEYSYM). */
public final class VersionInputBridge {
    private VersionInputBridge() {
    }

    public static InputConstants.Type keyboardType() {
        return InputConstants.Type.KEYSYM;
    }

    public static boolean isKeyDown(Minecraft client, int key) {
        if (key < 0 || client == null || client.getWindow() == null) return false;
        return GLFW.glfwGetKey(client.getWindow().handle(), key) == GLFW.GLFW_PRESS;
    }

    public static boolean isEntitySwinging(LivingEntity le) {
        return le != null && le.swinging;
    }
}
