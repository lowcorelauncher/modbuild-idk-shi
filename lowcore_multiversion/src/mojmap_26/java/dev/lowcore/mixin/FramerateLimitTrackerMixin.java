package dev.lowcore.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FramerateLimitTracker.class)
public class FramerateLimitTrackerMixin {
    @Inject(method = "getFramerateLimit()I", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$unfocusedFps(CallbackInfoReturnable<Integer> cir) {
        Minecraft client = Minecraft.getInstance();
        if (client != null) {
            if (!client.isWindowActive()) {
                int limit = OptimizationEngine.getUnfocusedFpsLimit();
                if (limit > 0) {
                    cir.setReturnValue(Math.min(cir.getReturnValue(), limit));
                }
            }
            if (client.level == null) {
                int menuLimit = OptimizationEngine.getMenuFpsLimit();
                if (menuLimit > 0) {
                    cir.setReturnValue(Math.min(cir.getReturnValue(), menuLimit));
                }
            }
        }
    }
}
