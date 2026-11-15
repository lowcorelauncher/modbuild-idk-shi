package dev.lowcore.mixin;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (vertical == 0.0) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || VersionScreenBridge.get(client) != null) return;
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
