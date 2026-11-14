package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleManager.class)
public class ParticleManagerMixin {
    @Unique
    private static long lowcore$windowStart;
    @Unique
    private static int lowcore$windowSpawned;

    @Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$limitParticles(Particle particle, CallbackInfo ci) {
        long now = System.currentTimeMillis();
        if (now - lowcore$windowStart > 250L) {
            lowcore$windowStart = now;
            lowcore$windowSpawned = 0;
        }
        lowcore$windowSpawned++;
        if (OptimizationEngine.shouldThrottleParticle(lowcore$windowSpawned)) {
            ci.cancel();
        }
    }
}
