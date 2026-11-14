package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.util.function.Consumer;

@Mixin(ScreenshotRecorder.class)
public class ScreenshotRecorderMixin {
    @Inject(method = "saveScreenshot(Ljava/io/File;Ljava/lang/String;Lnet/minecraft/client/gl/Framebuffer;ILjava/util/function/Consumer;)V",
            at = @At("TAIL"))
    private static void lowcore$afterSave(File gameDirectory, String fileName, Framebuffer framebuffer,
                                          int downscale, Consumer<Text> messageReceiver, CallbackInfo info) {
        Module module = ModuleManager.get("screenshot_utility");
        if (module == null || !module.enabled) return;
        MinecraftClient client = MinecraftClient.getInstance();
        File file = new File(new File(gameDirectory, "screenshots"), fileName);
        if (module.bool("copy")) {
            try {
                client.keyboard.setClipboard(file.getAbsolutePath());
            } catch (RuntimeException ignored) {
            }
        }
        if (module.bool("chat") && client.player != null) {
            client.player.sendMessage(Text.literal("Screenshot saved: " + fileName), false);
        }
    }
}
