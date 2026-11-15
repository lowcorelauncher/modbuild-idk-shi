package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(FogRenderer.class)
public class FogRendererMixin {
    @ModifyVariable(method = "setupFog", at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private int lowcore$disableDistanceFog(int renderDistance) {
        return OptimizationEngine.shouldDisableFog() ? 256 : renderDistance;
    }
}
