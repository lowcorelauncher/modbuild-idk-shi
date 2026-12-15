package dev.lowcore.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.lowcore.core.ClientState;
import dev.lowcore.replay.VideoScreenCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Unique
    private static volatile boolean lowcore$winResolved = false;
    @Unique
    private static Method lowcore$getWindowMethod = null;
    @Unique
    private static Field lowcore$windowField = null;
    @Unique
    private static Method lowcore$handleMethod = null;
    @Unique
    private static Field lowcore$handleField = null;

    @Unique
    private static Window lowcore$resolveWindow(Minecraft mc) {
        if (mc == null) return null;
        if (!lowcore$winResolved) {
            try {
                lowcore$getWindowMethod = Minecraft.class.getMethod("getWindow");
            } catch (Throwable ignored) {
                try {
                    Field f = Minecraft.class.getDeclaredField("window");
                    if (Window.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        lowcore$windowField = f;
                    }
                } catch (Throwable ignored2) {
                }
            }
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
            lowcore$winResolved = true;
        }
        try {
            if (lowcore$getWindowMethod != null) {
                return (Window) lowcore$getWindowMethod.invoke(mc);
            }
            if (lowcore$windowField != null) {
                return (Window) lowcore$windowField.get(mc);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Unique
    private static long lowcore$resolveHandle(Window w) {
        if (w == null) return 0L;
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

    @Inject(method = "startAttack()Z", at = @At("HEAD"), require = 0)
    private void lowcore$attack(CallbackInfoReturnable<Boolean> info) {
        ClientState.recordClick(true);
        Minecraft self = (Minecraft) (Object) this;
        if (self.player == null) return;
        if (self.hitResult instanceof EntityHitResult hit) {
            ClientState.onAttack(hit.getEntity(), self.player);
        }
    }

    @Inject(method = "startUseItem()V", at = @At("HEAD"), require = 0)
    private void lowcore$use(CallbackInfo info) {
        ClientState.recordClick(false);
    }

    @Inject(method = "runTick(Z)V", at = @At("TAIL"), require = 0)
    private void lowcore$renderTailCaptureFallback(boolean renderLevel, CallbackInfo info) {
        if (!VideoScreenCapture.shouldRunHooks()) return;
        Minecraft self = (Minecraft) (Object) this;
        Window w = lowcore$resolveWindow(self);
        if (w != null) {
            VideoScreenCapture.onRenderLoopFallback(lowcore$resolveHandle(w), w.getWidth(), w.getHeight());
        }
    }
}
