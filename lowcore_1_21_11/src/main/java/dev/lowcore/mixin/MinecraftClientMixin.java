package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "doAttack()Z", at = @At("HEAD"))
    private void lowcore$attack(CallbackInfoReturnable<Boolean> info) {
        ClientState.recordClick(true);
        MinecraftClient self = (MinecraftClient) (Object) this;
        if (self.player == null) return;
        if (self.crosshairTarget instanceof EntityHitResult hit && self.player.getAttackCooldownProgress(0.5f) > 0.2f) {
            ClientState.onAttack(hit.getEntity(), self.player);
        }
    }

    @Inject(method = "doItemUse()V", at = @At("HEAD"))
    private void lowcore$use(CallbackInfo info) {
        ClientState.recordClick(false);
    }
}
