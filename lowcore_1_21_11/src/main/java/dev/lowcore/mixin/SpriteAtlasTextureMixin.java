package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.texture.SpriteAtlasTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpriteAtlasTexture.class)
public class SpriteAtlasTextureMixin {
    @Inject(method = "tickAnimatedSprites()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipAnimatedSprites(CallbackInfo ci) {
        if (OptimizationEngine.shouldSkipAnimatedTextures()) {
            ci.cancel();
        }
    }
}
