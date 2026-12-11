package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.OptimizationEngine;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public class LevelMixin {
    @Inject(method = {"getOverworldClockTime()J", "getDefaultClockTime()J"},
            at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$timeOfDay(CallbackInfoReturnable<Long> info) {
        if (!((Object) this instanceof net.minecraft.client.multiplayer.ClientLevel)) return;
        Module time = ModuleManager.get("time_changer");
        if (time == null || !time.enabled) return;
        int mode = time.setting("mode").getInt();
        long ticks = switch (mode) {
            case 0 -> 1000L;
            case 1 -> 6000L;
            case 2 -> 12000L;
            case 3 -> 13000L;
            case 4 -> 18000L;
            default -> Math.round(time.number("custom"));
        };
        info.setReturnValue(ticks);
    }

    @Inject(method = "getRainLevel(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$rainLevel(float delta, CallbackInfoReturnable<Float> info) {
        if (!((Object) this instanceof net.minecraft.client.multiplayer.ClientLevel)) return;
        float override = OptimizationEngine.weatherOverrideRain();
        if (override >= 0f) info.setReturnValue(override);
    }

    @Inject(method = "getThunderLevel(F)F", at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$thunderLevel(float delta, CallbackInfoReturnable<Float> info) {
        if (!((Object) this instanceof net.minecraft.client.multiplayer.ClientLevel)) return;
        float override = OptimizationEngine.weatherOverrideThunder();
        if (override >= 0f) info.setReturnValue(override);
    }
}
