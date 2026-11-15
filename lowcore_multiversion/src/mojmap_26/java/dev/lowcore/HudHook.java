package dev.lowcore;

import dev.lowcore.core.ModuleManager;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;

public final class HudHook {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath("lowcore", "hud_overlay");

    private HudHook() {
    }

    public static void register() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, HUD_ID,
                (graphics, deltaTracker) -> ModuleManager.renderHud(
                        graphics, deltaTracker.getGameTimeDeltaPartialTick(false)));
    }
}
