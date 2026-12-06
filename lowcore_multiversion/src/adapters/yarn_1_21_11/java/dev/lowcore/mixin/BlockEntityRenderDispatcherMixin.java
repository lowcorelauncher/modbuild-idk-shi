package dev.lowcore.mixin;

import net.minecraft.client.render.block.entity.BlockEntityRenderManager;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockEntityRenderManager.class)
public class BlockEntityRenderDispatcherMixin {
    // Intentionally left empty: returning null from get() crashes MC 1.21.11 render state extraction on multiplayer hubs.
}
