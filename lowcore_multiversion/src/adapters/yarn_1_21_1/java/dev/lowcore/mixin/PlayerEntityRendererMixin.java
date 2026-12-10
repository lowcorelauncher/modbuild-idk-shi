package dev.lowcore.mixin;

import dev.lowcore.client.LowCore3dCosmeticFeature;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Attaches LowCore's solid 3D cosmetic FeatureRenderer on MC 1.21.1. */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEntityRendererMixin {
    @Unique
    private boolean lowcore$cosmeticAdded;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void lowcore$addCosmeticFeature(EntityRendererFactory.Context ctx, boolean slim, CallbackInfo ci) {
        if (lowcore$cosmeticAdded) return;
        lowcore$cosmeticAdded = true;
        @SuppressWarnings("unchecked")
        FeatureRenderer<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> feature =
                new LowCore3dCosmeticFeature((FeatureRendererContext<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>>) (Object) this);
        ((LivingEntityRendererAccessor) this).lowcore$addFeature(feature);
    }
}
