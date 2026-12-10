package dev.lowcore.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;

/** Cape visibility in MC 1.21.11 is forced via PlayerEntityRendererMixin#updateRenderState. */
@Mixin(MinecraftClient.class)
public abstract class CapeVisibleMixin {
}
