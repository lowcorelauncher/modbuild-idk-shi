package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mth.class)
public class MathHelperMixin {
    @Inject(method = "sin(D)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastSinDouble(double value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastSin(value));
        }
    }

    @Inject(method = "cos(D)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastCosDouble(double value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastCos(value));
        }
    }

    @Inject(method = "sin(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastSinFloat(float value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastSin(value));
        }
    }

    @Inject(method = "cos(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private static void lowcore$fastCosFloat(float value, CallbackInfoReturnable<Float> cir) {
        if (OptimizationEngine.useFastMath() && !Thread.currentThread().getName().contains("Server")) {
            cir.setReturnValue(OptimizationEngine.fastCos(value));
        }
    }
}
