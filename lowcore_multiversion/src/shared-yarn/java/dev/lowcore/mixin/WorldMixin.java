package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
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
        Module time = ModuleManager.get("time_changer");
        if (time == null || !time.enabled) return;
        int mode = time.setting("mode").getInt();
        long ticks = switch (mode) {
            case 0 -> 1000L;   // Day
            case 1 -> 6000L;   // Noon
            case 2 -> 12000L;  // Sunset
            case 3 -> 13000L;  // Night
            case 4 -> 18000L;  // Midnight
            default -> Math.round(time.number("custom"));
        };
        info.setReturnValue(ticks);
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
