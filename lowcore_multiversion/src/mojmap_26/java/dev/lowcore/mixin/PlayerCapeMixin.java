package dev.lowcore.mixin;

import dev.lowcore.cosmetic.CapeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public class PlayerCapeMixin {
    private static PlayerSkin baseSkin;
    private static PlayerSkin capeSkin;
    private static Identifier lastCape;

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$cape(CallbackInfoReturnable<PlayerSkin> info) {
        if ((Object) this != Minecraft.getInstance().player) return;
        Object idObject = CapeManager.activeIdentifier();
        if (!(idObject instanceof Identifier id)) return;
        PlayerSkin base = info.getReturnValue();
        if (base == null) return;
        if (base != baseSkin || !id.equals(lastCape)) {
            baseSkin = base;
            lastCape = id;
            ClientAsset.ResourceTexture cape = new ClientAsset.ResourceTexture(id, id);
            capeSkin = new PlayerSkin(base.body(), cape, base.elytra(), base.model(), base.secure());
        }
        info.setReturnValue(capeSkin);
    }
}
