package dev.lowcore.mixin;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.SkinManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;

/** Shows the selected local or Ely.by skin and cape on the local player. */
@Mixin(AbstractClientPlayerEntity.class)
public class PlayerCapeMixin {
    private static SkinTextures baseSkin;
    private static SkinTextures capeSkin;
    private static Identifier lastSkin;
    private static Identifier lastCape;
    private static boolean lastSlim;
    private static boolean lastElytraSync;
    private static boolean loggedError;

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void lowcore$cape(CallbackInfoReturnable<SkinTextures> info) {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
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

            SkinTextures base = info.getReturnValue();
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
                AssetInfo.TextureAsset body = customSkin != null ? new AssetInfo.TextureAssetInfo(customSkin, customSkin) : base.body();
                AssetInfo.TextureAsset cape = customCape != null ? new AssetInfo.TextureAssetInfo(customCape, customCape) : base.cape();
                AssetInfo.TextureAsset elytra = wantElytra ? new AssetInfo.TextureAssetInfo(customCape, customCape) : base.elytra();
                var model = customSkin != null ? resolveModel(base.model(), wantSlim) : base.model();
                capeSkin = new SkinTextures(body, cape, elytra, model, base.secure());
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
