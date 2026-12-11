package dev.lowcore.client;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.cosmetic.LowCoreCosmeticGeometry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/** Renders solid 3D LowCore PRO cosmetics directly on the local player's 3D model in MC 1.21.1. */
public final class LowCore3dCosmeticFeature
        extends FeatureRenderer<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> {

    public LowCore3dCosmeticFeature(
            FeatureRendererContext<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> context) {
        super(context);
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
                       AbstractClientPlayerEntity player, float limbAngle, float limbDistance,
                       float tickDelta, float animationProgress, float headYaw, float headPitch) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || player != mc.player || player.isInvisible()) return;
        if (!LauncherGuard.isPremium()) return;
        int style = ConfigManager.proCosmetic3d();
        if (style <= 0) return;

        Identifier whiteTex = VersionTextureBackend.ensureWhiteTexture();
        if (whiteTex == null) return;

        matrices.push();
        if (player.isInSneakingPose()) {
            matrices.translate(0f, 0.26f, 0f);
        }
        if (LowCoreCosmeticGeometry.isHeadMounted(style)) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(headYaw));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(headPitch));
        } else if (player.isInSneakingPose() && (style == 3 || style == 4)) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotation(0.45f));
        }

        MatrixStack.Entry entry = matrices.peek();
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(whiteTex));
        double timeSec = (System.currentTimeMillis() % 60_000L) / 1000.0;
        int tint = ConfigManager.proCosmeticColor();

        LowCoreCosmeticGeometry.build(style, tint, timeSec,
                (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz, argb) -> {
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >>> 16) & 0xFF;
                    int g = (argb >>> 8) & 0xFF;
                    int b = argb & 0xFF;
                    vc.vertex(entry.getPositionMatrix(), x0, y0, z0)
                            .color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                    vc.vertex(entry.getPositionMatrix(), x1, y1, z1)
                            .color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                    vc.vertex(entry.getPositionMatrix(), x2, y2, z2)
                            .color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                    vc.vertex(entry.getPositionMatrix(), x3, y3, z3)
                            .color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                });
        matrices.pop();
    }
}
