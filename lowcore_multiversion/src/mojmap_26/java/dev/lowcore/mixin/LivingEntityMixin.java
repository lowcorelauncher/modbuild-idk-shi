package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks entity event 35 (Totem of Undying pop) for live PvP Totem Counter HUD on MC 26.x. */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "handleEntityEvent(B)V", at = @At("HEAD"), require = 0)
    private void lowcore$onEntityEvent(byte id, CallbackInfo ci) {
        if (id == 35) {
            ClientState.recordTotemPop((LivingEntity) (Object) this);
        } else if (id == 3) {
            ClientState.onEntityDeathStatus((LivingEntity) (Object) this);
        }
    }
}
