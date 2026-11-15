package dev.lowcore.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.util.function.Consumer;

@Mixin(Screenshot.class)
public class ScreenshotMixin {
    @Inject(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V",
            at = @At("TAIL"), require = 0)
    private static void lowcore$afterSave(File gameDirectory, String fileName, RenderTarget renderTarget,
                                          int downscale, Consumer<Component> messageConsumer, CallbackInfo info) {
        Module module = ModuleManager.get("screenshot_utility");
        if (module == null || !module.enabled) return;
        Minecraft client = Minecraft.getInstance();
        String safeName = fileName != null ? fileName : "";
        File file = new File(new File(gameDirectory, "screenshots"), safeName);
        if (module.bool("copy") && client.keyboardHandler != null) {
            try {
                client.keyboardHandler.setClipboard(file.getAbsolutePath());
            } catch (RuntimeException ignored) {
            }
        }
        if (module.bool("chat") && client.player != null) {
            client.player.sendSystemMessage(Component.literal("Screenshot saved: " + safeName));
        }
    }
}
