package dev.lowcore;

import dev.lowcore.core.ModuleManager;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

public final class HudHook {
    private HudHook() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((context, tickCounter) ->
                ModuleManager.renderHud(context, tickCounter.getTickProgress(false)));
    }
}
