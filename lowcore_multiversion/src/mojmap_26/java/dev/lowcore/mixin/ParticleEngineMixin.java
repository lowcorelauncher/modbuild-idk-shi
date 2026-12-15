package dev.lowcore.mixin;

import dev.lowcore.core.OptimizationEngine;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
public class ParticleEngineMixin {
    @Unique
    private static long lowcore$windowStart;
    @Unique
    private static int lowcore$windowSpawned;

    @Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$cullDistantParticle(ParticleOptions options, double x, double y, double z,
                                            double xSpeed, double ySpeed, double zSpeed,
                                            CallbackInfoReturnable<Particle> cir) {
        if (OptimizationEngine.shouldCullParticle(options, x, y, z)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$limitParticles(Particle particle, CallbackInfo ci) {
        if (!OptimizationEngine.isParticleLimitEnabled()) return;
        long now = OptimizationEngine.cachedNowMs();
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
