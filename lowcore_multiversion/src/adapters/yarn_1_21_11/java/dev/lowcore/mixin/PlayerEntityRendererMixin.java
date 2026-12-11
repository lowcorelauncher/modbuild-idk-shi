package dev.lowcore.mixin;

import dev.lowcore.client.LowCore3dCosmeticFeature;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.PlayerLikeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Attaches LowCore's solid 3D cosmetic layer and ensures equipped LowCore capes render in MC 1.21.11. */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEntityRendererMixin {
    @Unique
    private boolean lowcore$cosmeticAdded;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void lowcore$addCosmeticFeature(EntityRendererFactory.Context ctx, boolean slim, CallbackInfo ci) {
        if (lowcore$cosmeticAdded) return;
        lowcore$cosmeticAdded = true;
        @SuppressWarnings("unchecked")
        FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> feature =
                new LowCore3dCosmeticFeature((FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel>) (Object) this);
        ((LivingEntityRendererAccessor) this).lowcore$addFeature(feature);
    }

    @Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void lowcore$markLocalState(PlayerLikeEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean isLocal = mc != null && mc.player != null && player == mc.player;
        if (state instanceof LowCorePlayerState lp) {
            lp.lowcore$setLocal(isLocal);
        }
        if (isLocal && CapeManager.activeIdentifier() != null) {
            state.capeVisible = true;
        }
    }
}
