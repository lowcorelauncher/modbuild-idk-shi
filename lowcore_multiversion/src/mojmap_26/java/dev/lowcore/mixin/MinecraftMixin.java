package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "startAttack()Z", at = @At("HEAD"), require = 0)
    private void lowcore$attack(CallbackInfoReturnable<Boolean> info) {
        ClientState.recordClick(true);
        Minecraft self = (Minecraft) (Object) this;
        if (self.player == null) return;
        if (self.hitResult instanceof EntityHitResult hit && self.player.getAttackStrengthScale(0.5f) > 0.2f) {
            ClientState.onAttack(hit.getEntity(), self.player);
        }
    }

    @Inject(method = "startUseItem()V", at = @At("HEAD"), require = 0)
    private void lowcore$use(CallbackInfo info) {
        ClientState.recordClick(false);
    }
}
