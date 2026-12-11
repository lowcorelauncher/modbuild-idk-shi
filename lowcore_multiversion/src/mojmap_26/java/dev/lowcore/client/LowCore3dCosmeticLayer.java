package dev.lowcore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.cosmetic.CosmeticTextureAtlas;
import dev.lowcore.cosmetic.LowCoreCosmeticGeometry;
import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/** Renders textured 3D LowCore PRO cosmetics on the local player's 3D model in MC 26.x. */
public final class LowCore3dCosmeticLayer extends RenderLayer<AvatarRenderState, PlayerModel> {

    private static int cachedTint = Integer.MIN_VALUE;
    private static Identifier cachedAtlasTex;

    public LowCore3dCosmeticLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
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
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int packedLight,
                       AvatarRenderState state, float yRot, float xRot) {
        if (!(state instanceof LowCorePlayerState lp && lp.lowcore$isLocal()) || state.isInvisible) return;
        if (!LauncherGuard.isPremium()) return;
        int style = ConfigManager.proCosmetic3d();
        if (style <= 0) return;

        int tint = ConfigManager.proCosmeticColor();
        Identifier atlasTex = getAtlasTex(tint);
        if (atlasTex == null) return;

        poseStack.pushPose();
        if (state.isCrouching) {
            poseStack.translate(0f, 0.26f, 0f);
        }
        if (LowCoreCosmeticGeometry.isHeadMounted(style)) {
            poseStack.mulPose(new Matrix4f().rotation(Axis.YP.rotationDegrees(state.yRot)));
            poseStack.mulPose(new Matrix4f().rotation(Axis.XP.rotationDegrees(state.xRot)));
        } else if (state.isCrouching && (style == 3 || style == 4)) {
            poseStack.mulPose(new Matrix4f().rotation(Axis.XP.rotation(0.45f)));
        }

        double timeSec = (System.currentTimeMillis() % 60_000L) / 1000.0;

        collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(atlasTex), (pose, vc) ->
                LowCoreCosmeticGeometry.build(style, tint, timeSec,
                        (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, u0, v0, u1, v1, nx, ny, nz, shadeArgb) -> {
                            int a = (shadeArgb >>> 24) & 0xFF;
                            int r = (shadeArgb >>> 16) & 0xFF;
                            int g = (shadeArgb >>> 8) & 0xFF;
                            int b = shadeArgb & 0xFF;
                            vc.addVertex(pose, x0, y0, z0)
                                    .setColor(r, g, b, a).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(pose, nx, ny, nz);
                            vc.addVertex(pose, x1, y1, z1)
                                    .setColor(r, g, b, a).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(pose, nx, ny, nz);
                            vc.addVertex(pose, x2, y2, z2)
                                    .setColor(r, g, b, a).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(pose, nx, ny, nz);
                            vc.addVertex(pose, x3, y3, z3)
                                    .setColor(r, g, b, a).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(pose, nx, ny, nz);
                        })
        );
        poseStack.popPose();
    }
}
