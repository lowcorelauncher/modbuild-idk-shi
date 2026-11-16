package dev.lowcore;

import com.mojang.blaze3d.platform.InputConstants;
import dev.lowcore.client.VersionInputBridge;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class KeybindHook {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lowcore", "main"));

    private KeybindHook() {
    }

    public static KeyMapping menu() {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.lowcore.menu", VersionInputBridge.keyboardType(), InputConstants.KEY_RSHIFT, CATEGORY));
    }

    public static KeyMapping hudEditor() {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.lowcore.hud_editor", VersionInputBridge.keyboardType(), InputConstants.KEY_RCONTROL, CATEGORY));
    }
}
