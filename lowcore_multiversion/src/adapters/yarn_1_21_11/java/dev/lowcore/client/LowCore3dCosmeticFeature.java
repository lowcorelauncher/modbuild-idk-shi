package dev.lowcore.client;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.cosmetic.CosmeticTextureAtlas;
import dev.lowcore.cosmetic.LowCoreCosmeticGeometry;
import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

/** Renders textured 3D LowCore PRO cosmetics on the local player's 3D model in MC 1.21.11. */
public final class LowCore3dCosmeticFeature
        extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {

    private static int cachedTint = Integer.MIN_VALUE;
    private static Identifier cachedAtlasTex;

    public LowCore3dCosmeticFeature(
            FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
        super(context);
    }

    private static Identifier getAtlasTex(int tint) {
        int rgb = tint & 0x00FFFFFF;
        if (cachedAtlasTex != null && cachedTint == rgb) return cachedAtlasTex;
        try {
            cachedAtlasTex = VersionTextureBackend.uploadDynamic(
                    CosmeticTextureAtlas.getAtlas(rgb), "lowcore", "textures/gui/cosmetic_atlas.png");
            cachedTint = rgb;
            return cachedAtlasTex;
        } catch (Throwable ignored) {
            return VersionTextureBackend.ensureWhiteTexture();
        }
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light,
                       PlayerEntityRenderState state, float limbAngle, float limbDistance) {
        if (!(state instanceof LowCorePlayerState lp && lp.lowcore$isLocal()) || state.invisible) return;
        if (!LauncherGuard.isPremium()) return;
        int style = ConfigManager.proCosmetic3d();
        if (style <= 0) return;

        int tint = ConfigManager.proCosmeticColor();
        Identifier atlasTex = getAtlasTex(tint);
        if (atlasTex == null) return;

        matrices.push();
        if (state.isInSneakingPose) {
            matrices.translate(0f, 0.26f, 0f);
        }
        if (LowCoreCosmeticGeometry.isHeadMounted(style)) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(state.relativeHeadYaw));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(state.pitch));
        } else if (state.isInSneakingPose && (style == 3 || style == 4)) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotation(0.45f));
        }

        double timeSec = (System.currentTimeMillis() % 60_000L) / 1000.0;

        queue.submitCustom(matrices, RenderLayers.entityCutoutNoCull(atlasTex), (entry, vc) ->
                LowCoreCosmeticGeometry.build(style, tint, timeSec,
                        (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, u0, v0, u1, v1, nx, ny, nz, shadeArgb) -> {
                            int a = (shadeArgb >>> 24) & 0xFF;
                            int r = (shadeArgb >>> 16) & 0xFF;
                            int g = (shadeArgb >>> 8) & 0xFF;
                            int b = shadeArgb & 0xFF;
                            vc.vertex(entry.getPositionMatrix(), x0, y0, z0)
                                    .color(r, g, b, a).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                            vc.vertex(entry.getPositionMatrix(), x1, y1, z1)
                                    .color(r, g, b, a).texture(u1, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                            vc.vertex(entry.getPositionMatrix(), x2, y2, z2)
                                    .color(r, g, b, a).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                            vc.vertex(entry.getPositionMatrix(), x3, y3, z3)
                                    .color(r, g, b, a).texture(u0, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, nx, ny, nz);
                        })
        );
        matrices.pop();
    }
}
