package dev.lowcore.mixin;

import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {
    // Intentionally left empty: returning null from get() causes NPEs with Sodium, EBE, and multiplayer block-entity hubs.
}
