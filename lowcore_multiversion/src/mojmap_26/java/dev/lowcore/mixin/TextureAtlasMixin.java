package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureAtlas.class)
public class TextureAtlasMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipAnimatedSpritesTick(CallbackInfo ci) {
        if (OptimizationEngine.shouldSkipAnimatedTextures()) {
            ci.cancel();
        }
    }

    @Inject(method = "cycleAnimationFrames()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipAnimatedSpritesCycle(CallbackInfo ci) {
        if (OptimizationEngine.shouldSkipAnimatedTextures()) {
            ci.cancel();
        }
    }
}
