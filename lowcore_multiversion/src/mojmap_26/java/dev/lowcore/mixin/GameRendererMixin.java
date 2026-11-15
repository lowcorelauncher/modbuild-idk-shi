package dev.lowcore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.lowcore.core.ClientState;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "getFov(Lnet/minecraft/client/Camera;FZ)F",
            at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$zoom(Camera camera, float tickDelta, boolean changingFov,
                              CallbackInfoReturnable<Float> info) {
        float factor = ClientState.currentZoomFactor;
        if (factor > 1.01f) {
            info.setReturnValue(info.getReturnValue() / factor);
        }
    }

    @Inject(method = "bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$noHurtCam(PoseStack matrices, float tickDelta, CallbackInfo ci) {
        Module hurt = ModuleManager.get("no_hurt_cam");
        if (hurt != null && hurt.enabled && hurt.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }

    @Inject(method = "bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$viewBobbing(PoseStack matrices, float tickDelta, CallbackInfo ci) {
        Module bob = ModuleManager.get("view_bobbing_mod");
        if (bob != null && bob.enabled && bob.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }
}
