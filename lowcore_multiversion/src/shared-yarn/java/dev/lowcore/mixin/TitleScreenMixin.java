package dev.lowcore.mixin;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.gui.LowCoreTitleScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replaces Vanilla TitleScreen with LowCore's customizable OneClient-style menu or adds a quick return switch. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
    protected TitleScreenMixin(Text title) {
        super(title);
    }

    @Inject(method = "init()V", at = @At("TAIL"), require = 0)
    private void lowcore$afterInit(CallbackInfo ci) {
        if (!ConfigManager.isMainMenuVanillaLook()) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null) {
                mc.execute(() -> {
                    if (!ConfigManager.isMainMenuVanillaLook() && mc.currentScreen instanceof TitleScreen) {
                        mc.setScreen(new LowCoreTitleScreen());
                    }
                });
            }
            return;
        }
        this.addDrawableChild(ButtonWidget.builder(
                        Text.literal("LowCore Menu"),
                        btn -> {
                            ConfigManager.setMainMenuVanillaLook(false);
                            MinecraftClient mc = MinecraftClient.getInstance();
                            if (mc != null) {
                                mc.setScreen(new LowCoreTitleScreen());
                            }
                        })
                .dimensions(Math.max(8, this.width - 104), 8, 96, 20)
                .build());
    }
}
