package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
public class WorldMixin {
    @Inject(method = "getTimeOfDay()J", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$timeOfDay(CallbackInfoReturnable<Long> info) {
        if (!((Object) this instanceof net.minecraft.client.world.ClientWorld)) return;
        long ticks = OptimizationEngine.timeOverride();
        if (ticks >= 0L) info.setReturnValue(ticks);
    }

    @Inject(method = "getRainGradient(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$rainGradient(float delta, CallbackInfoReturnable<Float> info) {
        if (!((Object) this instanceof net.minecraft.client.world.ClientWorld)) return;
        float override = OptimizationEngine.weatherOverrideRain();
        if (override >= 0f) info.setReturnValue(override);
    }

    @Inject(method = "getThunderGradient(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$thunderGradient(float delta, CallbackInfoReturnable<Float> info) {
        if (!((Object) this instanceof net.minecraft.client.world.ClientWorld)) return;
        float override = OptimizationEngine.weatherOverrideThunder();
        if (override >= 0f) info.setReturnValue(override);
    }
}
