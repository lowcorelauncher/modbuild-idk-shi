package dev.lowcore.mixin;

import dev.lowcore.client.LowCore3dCosmeticLayer;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Attaches LowCore's solid 3D cosmetic layer and ensures equipped LowCore capes render in MC 26.x. */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    @Unique
    private boolean lowcore$cosmeticAdded;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void lowcore$addCosmeticLayer(EntityRendererProvider.Context ctx, boolean slim, CallbackInfo ci) {
        if (lowcore$cosmeticAdded) return;
        lowcore$cosmeticAdded = true;
        @SuppressWarnings("unchecked")
        RenderLayer<AvatarRenderState, PlayerModel> layer =
                new LowCore3dCosmeticLayer((RenderLayerParent<AvatarRenderState, PlayerModel>) (Object) this);
        ((LivingEntityRendererAccessor) this).lowcore$addLayer(layer);
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void lowcore$markLocalState(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        boolean isLocal = mc != null && mc.player != null && entity == mc.player;
        if (state instanceof LowCorePlayerState lp) {
            lp.lowcore$setLocal(isLocal);
        }
        if (isLocal && CapeManager.activeIdentifier() != null) {
            state.showCape = true;
        }
    }
}
