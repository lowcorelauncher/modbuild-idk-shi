package dev.lowcore.mixin;

import dev.lowcore.cosmetic.CapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ensures custom LowCore capes render even when vanilla Skin Customization -> Cape is OFF. */
@Mixin(PlayerEntity.class)
public abstract class CapeVisibleMixin {
    @Inject(method = "isPartVisible(Lnet/minecraft/entity/player/PlayerModelPart;)Z",
            at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$forceCustomCapeVisible(PlayerModelPart modelPart, CallbackInfoReturnable<Boolean> cir) {
        if (modelPart != PlayerModelPart.CAPE) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && (Object) this == mc.player && CapeManager.activeIdentifier() != null) {
            cir.setReturnValue(true);
        }
    }
}
