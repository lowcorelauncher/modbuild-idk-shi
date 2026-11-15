package dev.lowcore.mixin;

import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.21.11 HUD hooks: custom crosshair override, scoreboard hide, and vignette skip optimization. */
@Mixin(InGameHud.class)
public class InGameHudMixin {
    @Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
            at = @At("HEAD"), cancellable = true)
    private void lowcore$crosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo info) {
        if (ModuleManager.isEnabled("crosshair")) info.cancel();
    }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/scoreboard/ScoreboardObjective;)V",
            at = @At("HEAD"), cancellable = true)
    private void lowcore$scoreboard(DrawContext context, ScoreboardObjective objective, CallbackInfo info) {
        if (ModuleManager.isEnabled("scoreboard_hud")) info.cancel();
    }

    @Inject(method = "renderVignetteOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipVignette(DrawContext context, Entity entity, CallbackInfo info) {
        if (OptimizationEngine.shouldSkipVignette()) info.cancel();
    }
}
