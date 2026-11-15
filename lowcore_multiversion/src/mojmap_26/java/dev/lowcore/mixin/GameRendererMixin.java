package dev.lowcore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$noHurtCam(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
        Module hurt = ModuleManager.get("no_hurt_cam");
        if (hurt != null && hurt.enabled && hurt.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }

    @Inject(method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$viewBobbing(CameraRenderState cameraState, PoseStack matrices, CallbackInfo ci) {
        Module bob = ModuleManager.get("view_bobbing_mod");
        if (bob != null && bob.enabled && bob.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }
}
