package dev.lowcore.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;

/** No-op placeholder for MC 1.21.1 (PlayerEntityRenderState was introduced in 1.21.2+). */
@Mixin(MinecraftClient.class)
public class PlayerRenderStateMixin {
}
