package dev.lowcore.mixin;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;

@Mixin(AbstractClientPlayer.class)
public class PlayerCapeMixin {
    private static PlayerSkin baseSkin;
    private static PlayerSkin capeSkin;
    private static Identifier lastSkin;
    private static Identifier lastCape;
    private static boolean lastSlim;
    private static boolean lastElytraSync;
    private static boolean loggedError;

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$cape(CallbackInfoReturnable<PlayerSkin> info) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || (Object) this != mc.player) return;
            Object skinObj = SkinManager.activeIdentifier();
            Object capeObj = CapeManager.activeIdentifier();
            Identifier customSkin = (skinObj instanceof Identifier s) ? s : null;
            Identifier customCape = (capeObj instanceof Identifier c) ? c : null;
            if (customSkin == null && customCape == null) {
                baseSkin = null;
                capeSkin = null;
                lastSkin = null;
                lastCape = null;
                return;
            }

            PlayerSkin base = info.getReturnValue();
            if (base == null) return;

            boolean wantSlim = customSkin != null && SkinManager.isSlim();
            boolean wantElytra = customCape != null && ConfigManager.isProElytraSync();
            if (base != baseSkin
                    || !Objects.equals(customSkin, lastSkin)
                    || !Objects.equals(customCape, lastCape)
                    || wantSlim != lastSlim
                    || wantElytra != lastElytraSync) {
                baseSkin = base;
                lastSkin = customSkin;
                lastCape = customCape;
                lastSlim = wantSlim;
                lastElytraSync = wantElytra;
                ClientAsset.Texture body = customSkin != null ? new ClientAsset.ResourceTexture(customSkin, customSkin) : base.body();
                ClientAsset.Texture cape = customCape != null ? new ClientAsset.ResourceTexture(customCape, customCape) : base.cape();
                ClientAsset.Texture elytra = wantElytra ? new ClientAsset.ResourceTexture(customCape, customCape) : base.elytra();
                var model = customSkin != null ? resolveModel(base.model(), wantSlim) : base.model();
                capeSkin = new PlayerSkin(body, cape, elytra, model, base.secure());
            }
            if (capeSkin != null) info.setReturnValue(capeSkin);
        } catch (Throwable t) {
            if (!loggedError) {
                loggedError = true;
                System.err.println("[LowCore/PlayerCapeMixin] Failed applying skin/cape: " + t);
            }
        }
    }

    private static <E extends Enum<E>> E resolveModel(E fallback, boolean slim) {
        if (fallback == null) return null;
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), slim ? "SLIM" : "WIDE");
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
