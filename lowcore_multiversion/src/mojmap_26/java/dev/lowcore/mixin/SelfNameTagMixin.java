package dev.lowcore.mixin;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Allows the local player's own LowCore nametag & icon to display in F5 third-person on MC 26.x. */
@Mixin(LivingEntityRenderer.class)
public abstract class SelfNameTagMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$showOwnNameTag(LivingEntity entity, double distanceToCameraSq, CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || entity != mc.player) return;
        if (VersionScreenBridge.isHudHidden(mc) || mc.options.getCameraType().isFirstPerson() || entity.isInvisible()) return;
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod != null && mod.enabled && (mod.setting("showNametag") == null || mod.bool("showNametag")) && mod.bool("showSelf")) {
            cir.setReturnValue(true);
        }
    }
}
