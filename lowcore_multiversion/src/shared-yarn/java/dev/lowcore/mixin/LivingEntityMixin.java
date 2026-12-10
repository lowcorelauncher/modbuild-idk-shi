package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks entity status 35 (Totem of Undying pop) for live PvP Totem Counter HUD. */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "handleStatus(B)V", at = @At("HEAD"), require = 0)
    private void lowcore$onEntityStatus(byte status, CallbackInfo ci) {
        if (status == 35) {
            ClientState.recordTotemPop((LivingEntity) (Object) this);
        } else if (status == 3) {
            ClientState.onEntityDeathStatus((LivingEntity) (Object) this);
        }
    }
}
