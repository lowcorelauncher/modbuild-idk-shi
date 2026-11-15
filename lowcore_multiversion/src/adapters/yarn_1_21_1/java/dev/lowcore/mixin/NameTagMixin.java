package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the configurable LowCore badge to the local player's nametag on MC 1.21.1. */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin<T extends Entity> {
    @Unique
    private static boolean lowcore$reentering;

    @Shadow
    protected abstract void renderLabelIfPresent(T entity, Text text, MatrixStack matrices,
                                                 VertexConsumerProvider vertexConsumers, int light, float tickDelta);

    @Inject(method = "renderLabelIfPresent(Lnet/minecraft/entity/Entity;Lnet/minecraft/text/Text;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$nameTag(T entity, Text text, MatrixStack matrices,
                                 VertexConsumerProvider vertexConsumers, int light, float tickDelta,
                                 CallbackInfo ci) {
        if (lowcore$reentering || (Object) entity != MinecraftClient.getInstance().player || text == null) return;
        Text tagged = GuiUtil.nameTag(text);
        if (tagged == text) return;
        lowcore$reentering = true;
        try {
            this.renderLabelIfPresent(entity, tagged, matrices, vertexConsumers, light, tickDelta);
        } finally {
            lowcore$reentering = false;
        }
        ci.cancel();
    }
}
