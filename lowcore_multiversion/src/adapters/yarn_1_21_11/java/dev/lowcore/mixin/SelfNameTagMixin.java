package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Allows the local player's own LowCore nametag & icon to display in F5 third-person on MC 1.21.11. */
@Mixin(LivingEntityRenderer.class)
public abstract class SelfNameTagMixin {
    @Inject(method = "hasLabel(Lnet/minecraft/entity/LivingEntity;D)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$showOwnNameTag(LivingEntity entity, double squaredDistanceToCamera, CallbackInfoReturnable<Boolean> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || entity != mc.player) return;
        if (mc.options.hudHidden || mc.options.getPerspective().isFirstPerson() || entity.isInvisible()) return;
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod != null && mod.enabled && (mod.setting("showNametag") == null || mod.bool("showNametag")) && mod.bool("showSelf")) {
            cir.setReturnValue(true);
        }
    }
}
