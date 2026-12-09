package dev.lowcore.mixin;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.gui.LowCoreTitleScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replaces Vanilla TitleScreen with LowCore's customizable OneClient-style menu or adds a quick return switch on MC 26.x. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
    protected TitleScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init()V", at = @At("TAIL"), require = 0)
    private void lowcore$afterInit(CallbackInfo ci) {
        if (!ConfigManager.isMainMenuVanillaLook()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(() -> {
                    if (!ConfigManager.isMainMenuVanillaLook() && VersionScreenBridge.get(mc) instanceof TitleScreen) {
                        VersionScreenBridge.set(mc, new LowCoreTitleScreen());
                    }
                });
            }
            return;
        }
        this.addRenderableWidget(Button.builder(
                        Component.literal("LowCore Menu"),
                        btn -> {
                            ConfigManager.setMainMenuVanillaLook(false);
                            Minecraft mc = Minecraft.getInstance();
                            if (mc != null) {
                                VersionScreenBridge.set(mc, new LowCoreTitleScreen());
                            }
                        })
                .bounds(Math.max(8, this.width - 104), 8, 96, 20)
                .build());
    }
}
