package dev.lowcore.mixin;

import dev.lowcore.replay.VideoScreenCapture;
import net.minecraft.client.util.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures the rendered game framebuffer right before buffer swap when screen recording is active. */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Inject(method = "swapBuffers", at = @At("HEAD"), require = 0)
    private void lowcore$captureVideoFrame(CallbackInfo ci) {
        if (!VideoScreenCapture.shouldRunHooks()) return;
        Window self = (Window) (Object) this;
        int fbW = self.getFramebufferWidth();
        int fbH = self.getFramebufferHeight();
        VideoScreenCapture.onBeforeSwapBuffers(self.getHandle(), fbW, fbH);
        VideoScreenCapture.renderUnrecordedIndicator(fbW, fbH);
    }
}
