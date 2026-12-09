package dev.lowcore.mixin;

import dev.lowcore.gui.ClickGuiScreen;
import dev.lowcore.gui.LowCoreTitleScreen;
import dev.lowcore.gui.ScreenWatermark;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Renders the bottom-right LowCore watermark and one-time first-launch menu hint on screens. */
@Mixin(Screen.class)
public abstract class ScreenWatermarkMixin {
    @Shadow public int width;
    @Shadow public int height;

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("TAIL"), require = 0)
    private void lowcore$renderWatermark(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        Object self = this;
        if (!(self instanceof ClickGuiScreen) && !(self instanceof LowCoreTitleScreen)) {
            ScreenWatermark.renderFirstLaunchHint(ctx, this.width, this.height, false);
        }
        boolean isPause = self instanceof GameMenuScreen;
        boolean isInv = self instanceof HandledScreen<?>;
        if (!isPause && !isInv) return;
        ScreenWatermark.render(ctx, this.width, this.height, isPause);
    }
}
