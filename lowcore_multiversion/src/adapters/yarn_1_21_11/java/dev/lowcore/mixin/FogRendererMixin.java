package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.render.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(FogRenderer.class)
public class FogRendererMixin {
    @ModifyVariable(method = "applyFog", at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private int lowcore$disableDistanceFog(int viewDistance) {
        if (OptimizationEngine.shouldDisableFog()) {
            return 4096;
        }
        return viewDistance;
    }
}
