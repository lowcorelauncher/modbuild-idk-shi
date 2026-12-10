package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts ClientboundEntityEventPacket event 35 (Totem of Undying pop) at TAIL on the main client thread.
 * Vanilla handles event 35 directly inside handleEntityEvent without calling LivingEntity.handleEntityEvent.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
    @Inject(method = "handleEntityEvent(Lnet/minecraft/network/protocol/game/ClientboundEntityEventPacket;)V",
            at = @At("TAIL"), require = 0)
    private void lowcore$onEntityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        if (packet == null) return;
        byte eventId = packet.getEventId();
        if (eventId != 35 && eventId != 3) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        Entity entity = packet.getEntity(mc.level);
        if (entity instanceof LivingEntity living) {
            if (eventId == 35) {
                ClientState.recordTotemPop(living);
            } else {
                ClientState.onEntityDeathStatus(living);
            }
        }
    }
}
