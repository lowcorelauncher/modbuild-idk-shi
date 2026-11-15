package dev.lowcore;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public final class KeybindHook {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lowcore", "main"));

    private KeybindHook() {
    }

    public static KeyMapping menu() {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.lowcore.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, CATEGORY));
    }

    public static KeyMapping hudEditor() {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.lowcore.hud_editor", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_CONTROL, CATEGORY));
    }
}
