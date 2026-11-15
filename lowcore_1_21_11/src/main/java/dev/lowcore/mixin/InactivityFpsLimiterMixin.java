package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.InactivityFpsLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InactivityFpsLimiter.class)
public class InactivityFpsLimiterMixin {
    @Inject(method = "update()I", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$unfocusedFps(CallbackInfoReturnable<Integer> cir) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) {
            if (!client.isWindowFocused()) {
                int limit = OptimizationEngine.getUnfocusedFpsLimit();
                if (limit > 0) {
                    cir.setReturnValue(Math.min(cir.getReturnValue(), limit));
                }
            }
            if (client.world == null) {
                int menuLimit = OptimizationEngine.getMenuFpsLimit();
                if (menuLimit > 0) {
                    cir.setReturnValue(Math.min(cir.getReturnValue(), menuLimit));
                }
            }
        }
    }
}
