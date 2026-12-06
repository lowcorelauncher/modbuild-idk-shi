package dev.lowcore.mixin;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {
    // Intentionally left empty: returning null from getRenderer() crashes MC 26.x render state extraction on multiplayer hubs.
}
