package dev.lowcore.mixin;

import dev.lowcore.cosmetic.CapeManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shows the selected local image as the local player's cape. */
@Mixin(AbstractClientPlayerEntity.class)
public class PlayerCapeMixin {
    private static SkinTextures baseSkin;
    private static SkinTextures capeSkin;
    private static Identifier lastCape;

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void lowcore$cape(CallbackInfoReturnable<SkinTextures> info) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        Object idObject = CapeManager.activeIdentifier();
        if (!(idObject instanceof Identifier id)) return;
        SkinTextures base = info.getReturnValue();
        if (base == null) return;
        if (base != baseSkin || !id.equals(lastCape)) {
            baseSkin = base;
            lastCape = id;
            AssetInfo.TextureAssetInfo cape = new AssetInfo.TextureAssetInfo(id, id);
            capeSkin = new SkinTextures(base.body(), cape, base.elytra(), base.model(), base.secure());
        }
        info.setReturnValue(capeSkin);
    }
}
