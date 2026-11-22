package dev.lowcore.mixin;

import dev.lowcore.gui.ScreenWatermark;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Renders the bottom-right LowCore watermark on Inventory (E / containers) and Pause (ESC) screens on MC 26.x. */
@Mixin(Screen.class)
public abstract class ScreenWatermarkMixin {
    @Shadow public int width;
    @Shadow public int height;

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("TAIL"), require = 0)
    private void lowcore$renderWatermark(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        Object self = this;
        boolean isPause = self instanceof PauseScreen;
        boolean isInv = self instanceof AbstractContainerScreen<?>;
        if (!isPause && !isInv) return;
        ScreenWatermark.render(ctx, this.width, this.height, isPause);
    }
}
