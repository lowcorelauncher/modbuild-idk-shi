package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MathHelper.class)
public class MathHelperMixin {
    @Inject(method = "sin(D)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastSin(double value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastSin(value));
        }
    }

    @Inject(method = "cos(D)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastCos(double value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastCos(value));
        }
    }
}
