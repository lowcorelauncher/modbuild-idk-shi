package dev.lowcore.mixin;

import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** HUD hooks: custom crosshair override, scoreboard hide, vignette skip, and Clear Overlays. */
@Mixin(InGameHud.class)
public class InGameHudMixin {
    @Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$crosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo info) {
        if (ModuleManager.isEnabled("crosshair")) info.cancel();
    }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/scoreboard/ScoreboardObjective;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$scoreboard(DrawContext context, ScoreboardObjective objective, CallbackInfo info) {
        if (ModuleManager.isEnabled("scoreboard_hud")) info.cancel();
    }

    @Inject(method = "renderVignetteOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipVignette(DrawContext context, Entity entity, CallbackInfo info) {
        if (OptimizationEngine.shouldSkipVignette()) info.cancel();
    }

    @Inject(method = "renderPortalOverlay(Lnet/minecraft/client/gui/DrawContext;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearPortal(DrawContext context, float nauseaStrength, CallbackInfo info) {
        if (OptimizationEngine.shouldClearPortal()) info.cancel();
    }

    @Inject(method = "renderSpyglassOverlay(Lnet/minecraft/client/gui/DrawContext;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearSpyglass(DrawContext context, float scale, CallbackInfo info) {
        if (OptimizationEngine.shouldClearSpyglass()) info.cancel();
    }

    @Inject(method = "renderOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/util/Identifier;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearScreenOverlay(DrawContext context, Identifier texture, float opacity, CallbackInfo info) {
        if (OptimizationEngine.shouldClearScreenOverlay()) info.cancel();
    }

    @Inject(method = "renderStatusEffectOverlay(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipVanillaPotions(DrawContext context, RenderTickCounter tickCounter, CallbackInfo info) {
        if (OptimizationEngine.shouldSkipVanillaPotions()) info.cancel();
    }
}
