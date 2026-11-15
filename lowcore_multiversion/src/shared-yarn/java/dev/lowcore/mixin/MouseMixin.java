package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fixes Zoom scroll-wheel level tuning and prevents hotbar switching while zooming. */
@Mixin(Mouse.class)
public class MouseMixin {
    @Inject(method = "onMouseScroll(JDD)V", at = @At("HEAD"), cancellable = true)
    private void lowcore$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (vertical == 0.0) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.currentScreen != null) return;
        Module zoom = ModuleManager.get("zoom");
        if (zoom != null && zoom.enabled && zoom.bool("scroll")) {
            Setting level = zoom.setting("level");
            if (level != null) {
                double step = vertical > 0 ? 0.5 : -0.5;
                level.setValue(level.getNumber() + step);
                ci.cancel();
            }
        }
    }
}
