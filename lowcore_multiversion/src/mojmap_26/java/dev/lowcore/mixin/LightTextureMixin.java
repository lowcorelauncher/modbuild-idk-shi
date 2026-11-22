package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Lightmap.class)
public class LightTextureMixin {
    @Inject(method = "updateLightTexture(F)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$cacheLightmap(float delta, CallbackInfo ci) {
        if (OptimizationEngine.shouldSkipLightmapUpdate()) {
            ci.cancel();
        }
    }

    @Inject(method = "getBrightness(Lnet/minecraft/world/level/dimension/DimensionType;I)F",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void lowcore$fullbright(DimensionType type, int lightLevel, CallbackInfoReturnable<Float> cir) {
        Module fb = ModuleManager.get("fullbright");
        if (fb != null && fb.enabled) {
            float boost = (float) Math.max(0.2, Math.min(1.0, fb.number("strength")));
            cir.setReturnValue(Math.max(cir.getReturnValue(), boost));
        }
    }
}
