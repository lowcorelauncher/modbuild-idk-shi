package dev.lowcore.mixin;

import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MC 26.1.x HUD hooks targeting Gui. */
@Mixin(Gui.class)
public class GuiMixin {
    @Inject(method = "extractCrosshair(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$crosshair(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo info) {
        if (ModuleManager.isEnabled("crosshair")) info.cancel();
    }

    @Inject(method = "extractScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$scoreboard(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo info) {
        if (ModuleManager.isEnabled("scoreboard_hud")) info.cancel();
    }

    @Inject(method = "extractVignette(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipVignette(GuiGraphicsExtractor graphics, Entity entity, CallbackInfo info) {
        if (OptimizationEngine.shouldSkipVignette()) info.cancel();
    }

    @Inject(method = "extractPortalOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearPortal(GuiGraphicsExtractor graphics, float alpha, CallbackInfo info) {
        if (OptimizationEngine.shouldClearPortal()) info.cancel();
    }

    @Inject(method = "extractSpyglassOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearSpyglass(GuiGraphicsExtractor graphics, float scale, CallbackInfo info) {
        if (OptimizationEngine.shouldClearSpyglass()) info.cancel();
    }

    @Inject(method = "extractTextureOverlay(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$clearTextureOverlay(GuiGraphicsExtractor graphics, Identifier texture, float alpha, CallbackInfo info) {
        if (OptimizationEngine.shouldClearScreenOverlay()) info.cancel();
    }

    @Inject(method = "extractEffects(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$skipVanillaPotions(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo info) {
        if (OptimizationEngine.shouldSkipVanillaPotions()) info.cancel();
    }
}
