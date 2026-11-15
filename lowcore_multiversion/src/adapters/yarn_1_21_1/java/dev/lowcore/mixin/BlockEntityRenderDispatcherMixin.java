package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {
    @SuppressWarnings("rawtypes")
    @Inject(method = "get", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$cullDistantBlockEntity(BlockEntity blockEntity, CallbackInfoReturnable<BlockEntityRenderer> cir) {
        if (OptimizationEngine.shouldSkipBlockEntity(blockEntity)) {
            cir.setReturnValue(null);
        }
    }
}
