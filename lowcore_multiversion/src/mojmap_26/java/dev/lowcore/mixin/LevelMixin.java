package dev.lowcore.mixin;

import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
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
}
