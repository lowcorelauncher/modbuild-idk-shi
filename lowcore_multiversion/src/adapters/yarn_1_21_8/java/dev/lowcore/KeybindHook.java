package dev.lowcore;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public final class KeybindHook {
    private KeybindHook() {}
    public static KeyBinding menu() {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lowcore.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.lowcore"));
    }
    public static KeyBinding hudEditor() {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lowcore.hud_editor", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_CONTROL, "category.lowcore"));
    }
}
