package dev.lowcore.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.lowcore.replay.VideoScreenCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures the rendered game framebuffer right before display update when screen recording is active (MC 26.x). */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"), require = 0)
    private void lowcore$captureVideoFrame(CallbackInfo ci) {
        Window self = (Window) (Object) this;
        int fbW = self.getWidth();
        int fbH = self.getHeight();
        VideoScreenCapture.onBeforeSwapBuffers(fbW, fbH);
        VideoScreenCapture.renderUnrecordedIndicator(fbW, fbH);
    }
}
