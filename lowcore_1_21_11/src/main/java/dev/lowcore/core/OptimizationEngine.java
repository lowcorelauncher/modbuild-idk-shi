package dev.lowcore.core;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.entity.Entity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;

/**
 * High-performance client optimization engine:
 * - Compact L1-cache-friendly 4096-entry FastMath sin/cos lookup table (~16 KB vs vanilla 256 KB)
 * - Entity distance + optional frustum/occlusion culling
 * - Particle cap & throttling
 * - Unfocused FPS throttling
 * - Smart heap memory trimming with cooldown to avoid GC stutters
 */
public final class OptimizationEngine {
    private static final int LUT_SIZE = 4096;
    private static final int LUT_MASK = LUT_SIZE - 1;
    private static final float RAD_TO_INDEX = LUT_SIZE / (float) (Math.PI * 2.0);
    private static final float[] SIN_LUT = new float[LUT_SIZE];

    static {
        for (int i = 0; i < LUT_SIZE; i++) {
            SIN_LUT[i] = (float) Math.sin((i + 0.5f) * (Math.PI * 2.0) / LUT_SIZE);
        }
    }

    private static long lastGcAt;

    private OptimizationEngine() {
    }

    public static float fastSin(float rad) {
        return SIN_LUT[(int) (rad * RAD_TO_INDEX) & LUT_MASK];
    }

    public static float fastCos(float rad) {
        return SIN_LUT[(int) (rad * RAD_TO_INDEX + (LUT_SIZE >> 2)) & LUT_MASK];
    }

    public static boolean useFastMath() {
        Module boost = ModuleManager.get("fps_booster");
        return boost != null && boost.enabled && boost.bool("fastMath");
    }

    public static boolean shouldSkipVignette() {
        Module boost = ModuleManager.get("fps_booster");
        return boost != null && boost.enabled && boost.bool("skipVignette");
    }

    public static boolean shouldDisableFog() {
        Module renderOpt = ModuleManager.get("render_optimizer");
        return renderOpt != null && renderOpt.enabled && renderOpt.bool("noFog");
    }

    public static int getUnfocusedFpsLimit() {
        Module boost = ModuleManager.get("fps_booster");
        if (boost != null && boost.enabled && boost.bool("unfocusedCap")) {
            return Math.max(5, Math.min(60, (int) Math.round(boost.number("unfocusedFps"))));
        }
        return -1;
    }

    public static boolean shouldSkipEntityRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        Module boost = ModuleManager.get("fps_booster");
        if (boost == null || !boost.enabled || !boost.bool("entityCulling")) return false;
        if (entity == null) return false;
        // Never cull players, bosses, or glowing/named entities
        if (entity instanceof PlayerEntity || entity instanceof EnderDragonEntity || entity instanceof WitherEntity) {
            return false;
        }
        if (entity.hasCustomName() || entity.isGlowing()) {
            return false;
        }

        double maxDist = boost.number("entityDistance");
        if (maxDist > 0) {
            double dx = entity.getX() - camX;
            double dy = entity.getY() - camY;
            double dz = entity.getZ() - camZ;
            if ((dx * dx + dy * dy + dz * dz) > (maxDist * maxDist)) {
                ClientState.entitiesCulledThisFrame++;
                return true;
            }
        }

        if (frustum != null) {
            Box box = entity.getBoundingBox();
            if (box != null && !frustum.isVisible(box)) {
                ClientState.entitiesCulledThisFrame++;
                return true;
            }
        }
        return false;
    }

    public static boolean shouldThrottleParticle(int currentTotalParticles) {
        Module boost = ModuleManager.get("fps_booster");
        if (boost == null || !boost.enabled || !boost.bool("particleLimit")) return false;
        int cap = (int) Math.round(boost.number("maxParticles"));
        if (cap > 0 && currentTotalParticles >= cap) {
            ClientState.particlesSkippedThisSec++;
            return true;
        }
        return false;
    }

    public static void tick(MinecraftClient client) {
        ClientState.entitiesCulledThisFrame = 0;

        // Render Optimizer vanilla option sync (safe entity shadows toggle)
        Module renderOpt = ModuleManager.get("render_optimizer");
        if (renderOpt != null && renderOpt.enabled && renderOpt.bool("disableShadows")) {
            if (Boolean.TRUE.equals(client.options.getEntityShadows().getValue())) {
                client.options.getEntityShadows().setValue(false);
            }
        }

        // Smart Memory Optimizer (only runs GC when heap exceeds threshold & outside cooldown)
        Module memOpt = ModuleManager.get("memory_optimizer");
        if (memOpt != null && memOpt.enabled) {
            long now = System.currentTimeMillis();
            long cooldownMs = Math.max(10_000L, (long) memOpt.number("cooldownSec") * 1000L);
            if (now - lastGcAt >= cooldownMs) {
                Runtime rt = Runtime.getRuntime();
                long max = rt.maxMemory();
                long used = rt.totalMemory() - rt.freeMemory();
                double pct = max > 0 ? (used * 100.0) / max : 0.0;
                if (pct >= memOpt.number("threshold")) {
                    lastGcAt = now;
                    System.gc();
                }
            }
        }
    }

    public static void applyMaxFpsPreset() {
        Module boost = ModuleManager.get("fps_booster");
        if (boost != null) {
            boost.setEnabled(true);
            boost.setting("fastMath").setValue(true);
            boost.setting("entityCulling").setValue(true);
            boost.setting("entityDistance").setValue(48.0);
            boost.setting("particleLimit").setValue(true);
            boost.setting("maxParticles").setValue(600.0);
            boost.setting("skipVignette").setValue(true);
            boost.setting("unfocusedCap").setValue(true);
            boost.setting("unfocusedFps").setValue(15.0);
        }
        Module renderOpt = ModuleManager.get("render_optimizer");
        if (renderOpt != null) {
            renderOpt.setEnabled(true);
            renderOpt.setting("disableShadows").setValue(true);
            renderOpt.setting("noFog").setValue(true);
        }
        Module memOpt = ModuleManager.get("memory_optimizer");
        if (memOpt != null) {
            memOpt.setEnabled(true);
            memOpt.setting("threshold").setValue(82.0);
        }
        ConfigManager.save();
    }
}
