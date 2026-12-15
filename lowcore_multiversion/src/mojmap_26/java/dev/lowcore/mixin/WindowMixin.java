package dev.lowcore.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.lowcore.replay.VideoScreenCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Captures the rendered game framebuffer right before display update when screen recording is active (MC 26.x). */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Unique
    private static volatile boolean lowcore$handleResolved = false;
    @Unique
    private static Method lowcore$handleMethod = null;
    @Unique
    private static Field lowcore$handleField = null;

    @Unique
    private static long lowcore$resolveGlfwHandle(Window w) {
        if (w == null) return 0L;
        if (!lowcore$handleResolved) {
            try {
                lowcore$handleMethod = Window.class.getMethod("handle");
            } catch (Throwable ignored) {
                for (String fn : new String[]{"window", "handle"}) {
                    try {
                        Field f = Window.class.getDeclaredField(fn);
                        if (f.getType() == long.class) {
                            f.setAccessible(true);
                            lowcore$handleField = f;
                            break;
                        }
                    } catch (Throwable ignored2) {
                    }
                }
            }
            lowcore$handleResolved = true;
        }
        try {
            if (lowcore$handleMethod != null) {
                Object res = lowcore$handleMethod.invoke(w);
                if (res instanceof Long l) return l;
            }
            if (lowcore$handleField != null) {
                return lowcore$handleField.getLong(w);
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    @Inject(method = "updateDisplay", at = @At("HEAD"), require = 0)
    private void lowcore$captureVideoFrame(CallbackInfo ci) {
        if (!VideoScreenCapture.shouldRunHooks()) return;
        Window self = (Window) (Object) this;
        int fbW = self.getWidth();
        int fbH = self.getHeight();
        long handle = lowcore$resolveGlfwHandle(self);
        VideoScreenCapture.onBeforeSwapBuffers(handle, fbW, fbH);
        VideoScreenCapture.renderUnrecordedIndicator(fbW, fbH);
    }
}
