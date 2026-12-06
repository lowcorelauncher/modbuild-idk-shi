package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the LowCore icon & PRO badge to the local player and all other LowCore players on MC 1.21.1. */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin<T extends Entity> {
    @Unique
    private static final ThreadLocal<Boolean> lowcore$reentering = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Shadow
    protected abstract void renderLabelIfPresent(T entity, Text text, MatrixStack matrices,
                                                 VertexConsumerProvider vertexConsumers, int light, float tickDelta);

    @Inject(method = "renderLabelIfPresent(Lnet/minecraft/entity/Entity;Lnet/minecraft/text/Text;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$nameTag(T entity, Text text, MatrixStack matrices,
                                 VertexConsumerProvider vertexConsumers, int light, float tickDelta,
                                 CallbackInfo ci) {
        if (Boolean.TRUE.equals(lowcore$reentering.get()) || !(entity instanceof PlayerEntity player) || text == null) return;
        try {
            String pname = player.getName() != null ? player.getName().getString() : "";
            Text tagged = GuiUtil.nameTagForPlayer(player.getUuid(), pname, text, false);
            if (tagged == null || tagged == text) return;
            lowcore$reentering.set(Boolean.TRUE);
            try {
                this.renderLabelIfPresent(entity, tagged, matrices, vertexConsumers, light, tickDelta);
            } finally {
                lowcore$reentering.set(Boolean.FALSE);
            }
            ci.cancel();
        } catch (Throwable ignored) {
            lowcore$reentering.set(Boolean.FALSE);
        }
    }
}
