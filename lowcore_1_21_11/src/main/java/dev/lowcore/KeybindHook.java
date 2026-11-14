package dev.lowcore;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/** 1.21.11 replaced string keybind categories with KeyBinding.Category. */
public final class KeybindHook {
    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("lowcore", "main"));

    private KeybindHook() {
    }

    public static KeyBinding menu() {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lowcore.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, CATEGORY));
    }

    public static KeyBinding hudEditor() {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lowcore.hud_editor", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_CONTROL, CATEGORY));
    }
}
