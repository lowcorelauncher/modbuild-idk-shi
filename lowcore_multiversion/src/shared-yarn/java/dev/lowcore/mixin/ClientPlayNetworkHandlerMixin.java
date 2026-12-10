package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts S2C EntityStatus packet 35 (Totem of Undying pop) at TAIL on the main client thread.
 * Vanilla consumes status 35 inside onEntityStatus without forwarding to LivingEntity.handleStatus.
 */
@Mixin(ClientPlayNetworkHandler.class)
public class ClientPlayNetworkHandlerMixin {
    @Inject(method = "onEntityStatus(Lnet/minecraft/network/packet/s2c/play/EntityStatusS2CPacket;)V",
            at = @At("TAIL"), require = 0)
    private void lowcore$onEntityStatus(EntityStatusS2CPacket packet, CallbackInfo ci) {
        if (packet == null) return;
        byte status = packet.getStatus();
        if (status != 35 && status != 3) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null) return;
        Entity entity = packet.getEntity(mc.world);
        if (entity instanceof LivingEntity living) {
            if (status == 35) {
                ClientState.recordTotemPop(living);
            } else {
                ClientState.onEntityDeathStatus(living);
            }
        }
    }
}
