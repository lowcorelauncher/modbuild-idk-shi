package dev.lowcore.core;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Zero-overhead client optimization engine:
 * - O(1) volatile primitive caches refreshed once per tick
 * - Compact L1-cache-friendly 65536-entry FastMath sin/cos lookup table
 * - Zero-allocation 3D DDA Wall-Occlusion culling (Entities + Block Entities) with primitive ring cache
 * - Entity, Dropped-Item render cap, Sign culling, Behind-Camera cone, and Frustum culling
 * - Pre-allocation particle distance culling + ambient particle culling + per-tick burst cap
 * - BadOptimizations-style Lightmap GPU update throttling (skips redundant unchanged uploads)
 * - Dynamic Adaptive Frame Pacer (auto-tightens culling & shadows during FPS dips)
 * - Half-Rate / Paused animated texture atlas uploads
 * - Weather suppression, Vanilla duplicate HUD skipping, Combat-safe GC & Static FOV sync
 */
public final class OptimizationEngine {
    public static final boolean SODIUM_LOADED = FabricLoader.getInstance().isModLoaded("sodium");

    private static final int LUT_SIZE = 65536;
    private static final int LUT_MASK = LUT_SIZE - 1;
    private static final float RAD_TO_INDEX = LUT_SIZE / (float) (Math.PI * 2.0);
    private static final double RAD_TO_INDEX_D = LUT_SIZE / (Math.PI * 2.0);
    private static final float[] SIN_LUT = new float[LUT_SIZE];

    // Zero-allocation open-addressed occlusion cache (power-of-two size)
    private static final int OCC_CACHE_SIZE = 1024;
    private static final int OCC_CACHE_MASK = OCC_CACHE_SIZE - 1;
    private static final int[] OCC_KEYS = new int[OCC_CACHE_SIZE];
    private static final long[] OCC_EXPIRE = new long[OCC_CACHE_SIZE];
    private static final byte[] OCC_RESULT = new byte[OCC_CACHE_SIZE]; // 1 = visible, 2 = occluded
    private static final Object OCC_LOCK = new Object();
    private static final ThreadLocal<BlockPos.Mutable> RAY_POS = ThreadLocal.withInitial(BlockPos.Mutable::new);
    private static double lastOccCamX, lastOccCamY, lastOccCamZ;
    private static volatile ClientWorld cWorld;

    static {
        for (int i = 0; i < LUT_SIZE; i++) {
            SIN_LUT[i] = (float) Math.sin((i + 0.5f) * (Math.PI * 2.0) / LUT_SIZE);
        }
    }

    // O(1) volatile hot-path caches refreshed once per tick
    private static volatile boolean cAuthorized = true;
    private static volatile boolean cFastMath;
    private static volatile boolean cSkipVignette;
    private static volatile boolean cDisableFog;
    private static volatile int cAnimTexMode; // 0 = normal, 1 = quarter-rate, 2 = paused
    private static volatile int cUnfocusedFps = -1;
    private static volatile int cMenuFps = -1;
    private static volatile boolean cBoostEnabled;
    private static volatile boolean cItemCull;
    private static volatile double cItemDistSq;
    private static volatile int cMaxItemsPerFrame = 96;
    private static volatile boolean cEntityCull;
    private static volatile double cEntityDistSq;
    private static volatile boolean cBehindCamCull;
    private static volatile boolean cWallOcclusion;
    private static volatile boolean cBlockEntityCull;
    private static volatile double cBlockEntityDistSq;
    private static volatile boolean cSignCull;
    private static volatile double cSignDistSq;
    private static volatile boolean cParticleDistCull;
    private static volatile double cParticleDistSq;
    private static volatile boolean cAmbientParticleCull;
    private static volatile double cAmbientParticleDistSq;
    private static volatile boolean cParticleLimit;
    private static volatile int cMaxParticles;
    private static volatile int cMaxParticlesPerTick = 64;
    private static volatile boolean cLightmapCache;
    private static volatile boolean cLightmapDirty = true;
    private static volatile boolean cSkipVanillaPotions;
    private static volatile float cWeatherRain = -1f;
    private static volatile float cWeatherThunder = -1f;
    private static volatile boolean cClearPortal;
    private static volatile boolean cClearSpyglass;
    private static volatile boolean cClearOverlay;
    private static volatile long cTimeOverride = -1L;
    private static volatile boolean cGraphHudActive;
    private static volatile boolean cHideCrosshair;
    private static volatile boolean cHideScoreboard;

    // Cached camera vectors & per-frame counters (render/client thread only — no AtomicInteger CAS needed)
    private static volatile double cCamX, cCamY, cCamZ;
    private static volatile double cLookX, cLookY, cLookZ = 1.0;
    private static volatile boolean cHasPlayer;
    private static volatile int cAnimTickCounter;
    private static volatile long cNowMs = System.currentTimeMillis();
    private static int cLightmapSkipCounter;
    private static int cItemsRenderedWindow;
    private static int cParticlesThisTick;
    private static int cLastLightmapSignature;
    private static int cRaycastsThisTick;
    private static final int MAX_RAYCASTS_PER_TICK = 4;

    // Dynamic Adaptive Frame Pacer state
    public static volatile float dynamicScaleFactor = 1.0f;
    public static volatile boolean bypassParticleCull = false;
    private static Double savedFovEffectScale;
    private static Boolean savedShadowsByPacer;

    private static long lastGcAt;
    private static final AtomicInteger WORKER_IDS = new AtomicInteger(1);
    private static volatile ExecutorService workerPool;
    private static volatile int workerPoolSize;

    private OptimizationEngine() {
    }

    public static boolean isMulticoreEnabled() {
        if (!cAuthorized) return false;
        String prop = System.getProperty("lowcore.multicore");
        if ("false".equalsIgnoreCase(prop)) return false;
        Module multiCore = ModuleManager.get("multi_core");
        return multiCore == null || multiCore.enabled;
    }

    public static boolean isMulticoreCosmeticsEnabled() {
        if (!isMulticoreEnabled()) return false;
        Module multiCore = ModuleManager.get("multi_core");
        return multiCore == null || multiCore.bool("asyncCosmetics");
    }

    public static int workerThreads() {
        if (!isMulticoreEnabled()) return 1;
        int requested = 0;
        Module multiCore = ModuleManager.get("multi_core");
        if (multiCore != null) {
            requested = (int) Math.round(multiCore.number("threads"));
        }
        if (requested <= 0) {
            try {
                requested = Integer.parseInt(System.getProperty("lowcore.threads", "0"));
            } catch (NumberFormatException ignored) {
                requested = 0;
            }
        }
        if (requested > 0) return Math.max(1, Math.min(16, requested));
        int cpus = Runtime.getRuntime().availableProcessors();
        return Math.max(2, Math.min(16, cpus > 2 ? cpus - 1 : cpus));
    }

    public static void submitBackground(Runnable task) {
        if (task == null) return;
        ensureWorkerPool(workerThreads()).execute(task);
    }

    private static synchronized ExecutorService ensureWorkerPool(int desired) {
        if (workerPool == null || workerPool.isShutdown() || workerPoolSize != desired) {
            if (workerPool != null && !workerPool.isShutdown()) {
                workerPool.shutdown();
            }
            workerPoolSize = desired;
            workerPool = Executors.newFixedThreadPool(desired, r -> {
                Thread t = new Thread(r, "LowCore-Worker-" + WORKER_IDS.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
                return t;
            });
        }
        return workerPool;
    }

    public static float fastSin(float rad) {
        return SIN_LUT[(int) Math.floor(rad * RAD_TO_INDEX) & LUT_MASK];
    }

    public static float fastCos(float rad) {
        return SIN_LUT[(int) Math.floor(rad * RAD_TO_INDEX + (LUT_SIZE >> 2)) & LUT_MASK];
    }

    public static float fastSin(double rad) {
        return SIN_LUT[(int) ((long) Math.floor(rad * RAD_TO_INDEX_D) & LUT_MASK)];
    }

    public static float fastCos(double rad) {
        return SIN_LUT[(int) (((long) Math.floor(rad * RAD_TO_INDEX_D) + (LUT_SIZE >> 2)) & LUT_MASK)];
    }

    // ---- O(1) Zero-Allocation Hot-Path Queries ----

    public static boolean useFastMath() { return cFastMath; }
    public static boolean shouldSkipVignette() { return cSkipVignette; }
    public static boolean shouldDisableFog() { return cDisableFog; }
    public static boolean shouldSkipVanillaPotions() { return cSkipVanillaPotions; }

    public static boolean shouldSkipAnimatedTextures() {
        int mode = cAnimTexMode;
        if (mode == 0) return false;
        if (mode >= 2) return true;
        return (cAnimTickCounter & 3) != 0;
    }

    public static boolean shouldSkipLightmapUpdate() {
        if (!cLightmapCache || cLightmapDirty) {
            cLightmapDirty = false;
            cLightmapSkipCounter = 0;
            return false;
        }
        cLightmapSkipCounter++;
        if ((cLightmapSkipCounter & 3) != 0) {
            return true;
        }
        return false;
    }

    public static float weatherOverrideRain() { return cWeatherRain; }
    public static float weatherOverrideThunder() { return cWeatherThunder; }
    public static boolean shouldClearPortal() { return cClearPortal; }
    public static boolean shouldClearSpyglass() { return cClearSpyglass; }
    public static boolean shouldClearScreenOverlay() { return cClearOverlay; }
    public static int getUnfocusedFpsLimit() { return cUnfocusedFps; }
    public static int getMenuFpsLimit() { return cMenuFps; }
    public static long timeOverride() { return cTimeOverride; }
    public static boolean isGraphHudActive() { return cGraphHudActive; }
    public static boolean shouldHideCrosshair() { return cHideCrosshair; }
    public static boolean shouldHideScoreboard() { return cHideScoreboard; }
    public static long cachedNowMs() { return cNowMs; }
    public static boolean isParticleLimitEnabled() { return cParticleLimit && !bypassParticleCull; }

    /**
     * Zero-allocation voxel raymarch checking if a solid opaque wall blocks line-of-sight
     * from camera eye to target point. Uses BlockState.isSolidBlock && isOpaque so glass,
     * leaves, slabs, stairs, water, and fences NEVER falsely occlude.
     */
    private static boolean isPointBlockedByWall(ClientWorld world, double tx, double ty, double tz, double dist) {
        if (world == null || dist < 6.0) return false;
        try {
            double startX = cCamX;
            double startY = cCamY;
            double startZ = cCamZ;
            double invDist = 1.0 / dist;
            double stepX = (tx - startX) * invDist * 1.45;
            double stepY = (ty - startY) * invDist * 1.45;
            double stepZ = (tz - startZ) * invDist * 1.45;
            int steps = Math.min(18, (int) ((dist - 2.0) / 1.45));
            double rx = startX + stepX;
            double ry = startY + stepY;
            double rz = startZ + stepZ;
            int lastBx = Integer.MIN_VALUE, lastBy = Integer.MIN_VALUE, lastBz = Integer.MIN_VALUE;
            BlockPos.Mutable rayPos = RAY_POS.get();
            for (int i = 0; i < steps; i++) {
                int bx = (int) Math.floor(rx);
                int by = (int) Math.floor(ry);
                int bz = (int) Math.floor(rz);
                if (bx != lastBx || by != lastBy || bz != lastBz) {
                    lastBx = bx;
                    lastBy = by;
                    lastBz = bz;
                    rayPos.set(bx, by, bz);
                    BlockState state = world.getBlockState(rayPos);
                    if (state.isOpaque() && state.isSolidBlock(world, rayPos)) {
                        return true;
                    }
                }
                rx += stepX;
                ry += stepY;
                rz += stepZ;
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    private static boolean isOccludedCached(int key, double tx, double ty1, double ty2, double tz, double distSq) {
        if (!cWallOcclusion || !cHasPlayer || distSq < 49.0 || ClientState.isRecentlyFighting()) return false;
        ClientWorld world = cWorld;
        if (world == null) return false;

        int slot = (key * 0x9E3779B9) & OCC_CACHE_MASK;
        long now = cNowMs;
        synchronized (OCC_LOCK) {
            if (OCC_KEYS[slot] == key && now < OCC_EXPIRE[slot]) {
                return OCC_RESULT[slot] == 2;
            }
        }

        // Strict per-tick raycast budget prevents single-frame stutter spikes
        if (cRaycastsThisTick++ >= MAX_RAYCASTS_PER_TICK) {
            return false;
        }

        double dist = Math.sqrt(distSq);
        boolean occluded = isPointBlockedByWall(world, tx, ty1, tz, dist)
                && (ty2 == ty1 || isPointBlockedByWall(world, tx, ty2, tz, dist));
        synchronized (OCC_LOCK) {
            OCC_KEYS[slot] = key;
            OCC_EXPIRE[slot] = now + 180L + (slot & 127);
            OCC_RESULT[slot] = occluded ? (byte) 2 : (byte) 1;
        }
        return occluded;
    }

    public static boolean shouldSkipEntityRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        if (!cBoostEnabled || entity == null) return false;
        try {
            if (entity instanceof PlayerEntity || entity instanceof EnderDragonEntity || entity instanceof WitherEntity) {
                return false;
            }
            if (entity.hasCustomName() || entity.isGlowing()) {
                return false;
            }

            double dx = entity.getX() - camX;
            double dy = entity.getY() - camY;
            double dz = entity.getZ() - camZ;
            double distSq = dx * dx + dy * dy + dz * dz;

            boolean isDropped = entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity;
            if (cItemCull && (isDropped || entity instanceof ItemFrameEntity || entity instanceof ArmorStandEntity)) {
                if (distSq > cItemDistSq) {
                    ClientState.entitiesCulledThisFrame++;
                    return true;
                }
                if (isDropped) {
                    if (cItemsRenderedWindow++ >= (cMaxItemsPerFrame << 1) && distSq > 49.0) {
                        ClientState.entitiesCulledThisFrame++;
                        return true;
                    }
                }
            }

            if (cEntityCull) {
                if (distSq > cEntityDistSq) {
                    ClientState.entitiesCulledThisFrame++;
                    return true;
                }
                if (cBehindCamCull && distSq > 196.0) {
                    double dot = dx * cLookX + dy * cLookY + dz * cLookZ;
                    if (dot < 0.0 && (dot * dot) > (0.09 * distSq)) {
                        ClientState.entitiesCulledThisFrame++;
                        return true;
                    }
                }
                if (!SODIUM_LOADED && frustum != null) {
                    Box box = entity.getBoundingBox();
                    if (box != null && !frustum.isVisible(box)) {
                        ClientState.entitiesCulledThisFrame++;
                        return true;
                    }
                }
                if (cWallOcclusion && distSq > 49.0) {
                    double halfH = Math.max(0.35, entity.getHeight() * 0.5);
                    if (isOccludedCached(entity.getId() ^ 0x13579BDF,
                            entity.getX(), entity.getY() + 0.35, entity.getY() + halfH * 1.7, entity.getZ(), distSq)) {
                        ClientState.entitiesCulledThisFrame++;
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    public static boolean shouldSkipBlockEntity(BlockEntity blockEntity) {
        if (!cHasPlayer || blockEntity == null || (!cBlockEntityCull && !cSignCull && !cWallOcclusion) || blockEntity instanceof BeaconBlockEntity) {
            return false;
        }
        try {
            BlockPos pos = blockEntity.getPos();
            double bx = pos.getX() + 0.5;
            double by = pos.getY() + 0.5;
            double bz = pos.getZ() + 0.5;
            double dx = bx - cCamX;
            double dy = by - cCamY;
            double dz = bz - cCamZ;
            double distSq = dx * dx + dy * dy + dz * dz;

            if (cSignCull && blockEntity instanceof SignBlockEntity && distSq > cSignDistSq) {
                ClientState.blockEntitiesCulledThisFrame++;
                return true;
            }
            if (cBlockEntityCull && distSq > cBlockEntityDistSq) {
                ClientState.blockEntitiesCulledThisFrame++;
                return true;
            }
            if (cWallOcclusion && distSq > 64.0) {
                int key = (pos.getX() * 73856093) ^ (pos.getY() * 19349663) ^ (pos.getZ() * 83492791);
                if (isOccludedCached(key, bx, by, by, bz, distSq)) {
                    ClientState.blockEntitiesCulledThisFrame++;
                    return true;
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    public static boolean shouldCullParticleAt(double x, double y, double z) {
        return shouldCullParticle(null, x, y, z);
    }

    public static boolean shouldCullParticle(ParticleEffect effect, double x, double y, double z) {
        if (!cBoostEnabled || bypassParticleCull || !cHasPlayer) return false;
        try {
            if (cParticleLimit) {
                if (cParticlesThisTick >= cMaxParticlesPerTick) {
                    ClientState.particlesSkippedThisSec++;
                    return true;
                }
            }
            double dx = x - cCamX;
            double dy = y - cCamY;
            double dz = z - cCamZ;
            double distSq = dx * dx + dy * dy + dz * dz;

            if (cParticleDistCull && distSq > cParticleDistSq) {
                ClientState.particlesSkippedThisSec++;
                return true;
            }
            if (cAmbientParticleCull && effect != null && distSq > cAmbientParticleDistSq) {
                var type = effect.getType();
                if (type == ParticleTypes.RAIN
                        || type == ParticleTypes.SMOKE
                        || type == ParticleTypes.LARGE_SMOKE
                        || type == ParticleTypes.CAMPFIRE_COSY_SMOKE
                        || type == ParticleTypes.CAMPFIRE_SIGNAL_SMOKE
                        || type == ParticleTypes.PORTAL
                        || type == ParticleTypes.DRIPPING_WATER
                        || type == ParticleTypes.FALLING_WATER
                        || type == ParticleTypes.DRIPPING_LAVA
                        || type == ParticleTypes.FALLING_LAVA
                        || type == ParticleTypes.BUBBLE
                        || type == ParticleTypes.UNDERWATER
                        || type == ParticleTypes.ASH
                        || type == ParticleTypes.WHITE_ASH
                        || type == ParticleTypes.MYCELIUM
                        || type == ParticleTypes.SPORE_BLOSSOM_AIR) {
                    ClientState.particlesSkippedThisSec++;
                    return true;
                }
            }
            cParticlesThisTick++;
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    public static boolean shouldThrottleParticle(int currentTotalParticles) {
        if (bypassParticleCull || !cParticleLimit) return false;
        if (currentTotalParticles >= cMaxParticles) {
            ClientState.particlesSkippedThisSec++;
            return true;
        }
        return false;
    }

    public static void tick(MinecraftClient client) {
        cAuthorized = LauncherGuard.checkGate(0x7A);
        if (!cAuthorized) {
            cFastMath = false;
            cBoostEnabled = false;
            cTimeOverride = -1L;
            cGraphHudActive = false;
            return;
        }
        cNowMs = System.currentTimeMillis();
        cAnimTickCounter++;
        cItemsRenderedWindow = 0;
        cParticlesThisTick = 0;
        cRaycastsThisTick = 0;
        ClientState.entitiesCulledThisFrame = 0;
        ClientState.blockEntitiesCulledThisFrame = 0;
        cWorld = client.world;

        // Dynamic Adaptive Frame Pacer
        Module pacer = ModuleManager.get("frame_pacer");
        if (pacer != null && pacer.enabled) {
            int targetFps = Math.max(30, (int) Math.round(pacer.number("targetFps")));
            float minScale = (float) Math.max(0.45, Math.min(0.95, pacer.number("minScale") / 100.0));
            int fps = client.getCurrentFps();
            if (fps > 0 && fps < targetFps * 0.90) {
                dynamicScaleFactor = Math.max(minScale, dynamicScaleFactor - 0.035f);
            } else if (fps >= targetFps * 0.98) {
                dynamicScaleFactor = Math.min(1.0f, dynamicScaleFactor + 0.015f);
            }
        } else {
            dynamicScaleFactor = 1.0f;
        }
        float scale = dynamicScaleFactor;

        // Refresh camera vectors; only wipe occlusion cache on large teleports (>16 blocks)
        if (client.player != null) {
            cHasPlayer = true;
            cCamX = client.player.getX();
            cCamY = client.player.getEyeY();
            cCamZ = client.player.getZ();
            Vec3d look = client.player.getRotationVec(1.0f);
            cLookX = look.x;
            cLookY = look.y;
            cLookZ = look.z;

            double cdx = cCamX - lastOccCamX;
            double cdy = cCamY - lastOccCamY;
            double cdz = cCamZ - lastOccCamZ;
            if ((cdx * cdx + cdy * cdy + cdz * cdz) > 256.0) {
                lastOccCamX = cCamX;
                lastOccCamY = cCamY;
                lastOccCamZ = cCamZ;
                synchronized (OCC_LOCK) {
                    Arrays.fill(OCC_EXPIRE, 0L);
                }
            }
        } else {
            cHasPlayer = false;
        }

        // Cache FPS Booster flags
        Module boost = ModuleManager.get("fps_booster");
        boolean boostOn = boost != null && boost.enabled;
        cBoostEnabled = boostOn;
        cFastMath = boostOn && boost.bool("fastMath");
        cSkipVignette = boostOn && boost.bool("skipVignette");
        cItemCull = boostOn && boost.bool("itemCulling");
        double itemD = boostOn ? Math.max(4.0, boost.number("itemDistance") * scale) : 64.0;
        cItemDistSq = itemD * itemD;
        cMaxItemsPerFrame = boostOn ? Math.max(16, (int) Math.round(boost.number("maxItems") * scale)) : 256;
        cEntityCull = boostOn && boost.bool("entityCulling");
        double entD = boostOn ? Math.max(12.0, boost.number("entityDistance") * scale) : 128.0;
        cEntityDistSq = entD * entD;
        cBlockEntityCull = boostOn && boost.bool("blockEntityCulling");
        double beD = boostOn ? Math.max(10.0, boost.number("blockEntityDistance") * scale) : 128.0;
        cBlockEntityDistSq = beD * beD;
        cParticleDistCull = boostOn && boost.bool("particleDistanceCull");
        double pD = boostOn ? Math.max(6.0, boost.number("particleDistance") * scale) : 64.0;
        cParticleDistSq = pD * pD;
        cAmbientParticleCull = boostOn && boost.bool("ambientParticleCull");
        double ambD = Math.max(4.0, 11.0 * scale);
        cAmbientParticleDistSq = ambD * ambD;
        cParticleLimit = boostOn && boost.bool("particleLimit");
        cMaxParticles = boostOn ? Math.max(40, (int) Math.round(boost.number("maxParticles") * scale)) : 4000;
        cMaxParticlesPerTick = boostOn ? Math.max(12, Math.min(120, cMaxParticles / 8)) : 256;
        cUnfocusedFps = (boostOn && boost.bool("unfocusedCap"))
                ? Math.max(5, Math.min(60, (int) Math.round(boost.number("unfocusedFps")))) : -1;
        cMenuFps = (boostOn && boost.bool("menuFpsCap"))
                ? Math.max(15, Math.min(120, (int) Math.round(boost.number("menuFps")))) : -1;

        // Render Optimizer + Chunk & Mesh Optimizer
        Module renderOpt = ModuleManager.get("render_optimizer");
        Module chunkOpt = ModuleManager.get("chunk_optimizer");
        boolean renderOn = renderOpt != null && renderOpt.enabled;
        boolean chunkOn = chunkOpt != null && chunkOpt.enabled;

        cDisableFog = renderOn && renderOpt.bool("noFog");
        cBehindCamCull = chunkOn && chunkOpt.bool("behindCamCull");
        cWallOcclusion = chunkOn && chunkOpt.bool("wallOcclusion");
        cSignCull = renderOn && renderOpt.bool("signCulling");
        double signD = renderOn ? Math.max(6.0, renderOpt.number("signDistance") * scale) : 64.0;
        cSignDistSq = signD * signD;
        cLightmapCache = chunkOn && chunkOpt.bool("lightmapCache");

        // Compute lightweight lightmap state signature so real lighting changes update immediately
        int lmSig = (ModuleManager.isEnabled("fullbright") ? 1 : 0)
                | (client.player != null && !client.player.getStatusEffects().isEmpty() ? 2 : 0)
                | (client.world != null
                    ? ((int) (client.world.isThundering() ? client.world.getTimeOfDay() : (client.world.getTimeOfDay() / 20L)) << 2)
                    : 0);
        if (lmSig != cLastLightmapSignature) {
            cLastLightmapSignature = lmSig;
            cLightmapDirty = true;
        }

        if (renderOn && renderOpt.bool("skipAnimatedTextures")) {
            cAnimTexMode = 2;
        } else if (chunkOn && chunkOpt.bool("halfRateTextures")) {
            cAnimTexMode = 1;
        } else {
            cAnimTexMode = 0;
        }

        // Duplicate vanilla HUD skipping
        Module potHud = ModuleManager.get("potion_effects");
        cSkipVanillaPotions = potHud != null && potHud.enabled && potHud.bool("hideVanilla");

        // Weather override
        Module weather = ModuleManager.get("no_weather");
        if (weather != null && weather.enabled) {
            int mode = weather.setting("mode").getInt();
            if (mode == 0) {
                cWeatherRain = 0.0f;
                cWeatherThunder = 0.0f;
            } else if (mode == 1) {
                cWeatherRain = 1.0f;
                cWeatherThunder = 0.0f;
            } else {
                cWeatherRain = 1.0f;
                cWeatherThunder = 1.0f;
            }
        } else if (chunkOn && chunkOpt.bool("hideWeather")) {
            cWeatherRain = 0.0f;
            cWeatherThunder = 0.0f;
        } else {
            cWeatherRain = -1.0f;
            cWeatherThunder = -1.0f;
        }

        // Cached Time Changer + Graph HUD active flags (avoids per-frame HashMap / System.nanoTime work)
        Module timeMod = ModuleManager.get("time_changer");
        if (timeMod != null && timeMod.enabled) {
            int mode = timeMod.setting("mode").getInt();
            cTimeOverride = switch (mode) {
                case 0 -> 1000L;
                case 1 -> 6000L;
                case 2 -> 12000L;
                case 3 -> 13000L;
                case 4 -> 18000L;
                default -> Math.round(timeMod.number("custom"));
            };
        } else {
            cTimeOverride = -1L;
        }
        cGraphHudActive = ModuleManager.isEnabled("fps_graph") || ModuleManager.isEnabled("cps_graph");
        cHideCrosshair = ModuleManager.isEnabled("crosshair");
        cHideScoreboard = ModuleManager.isEnabled("scoreboard_hud");

        // Clear Overlays
        Module clearOv = ModuleManager.get("clear_overlays");
        boolean ovOn = clearOv != null && clearOv.enabled;
        cClearPortal = ovOn && clearOv.bool("portal");
        cClearSpyglass = ovOn && clearOv.bool("spyglass");
        cClearOverlay = ovOn && clearOv.bool("pumpkin");

        // Vanilla option sync: Entity Shadows (including dynamic pacer suppression), Biome Blend, Static FOV
        boolean forceNoShadows = (renderOn && renderOpt.bool("disableShadows")) || (chunkOn && chunkOpt.bool("noShadows"));
        if (forceNoShadows) {
            savedShadowsByPacer = null;
            if (Boolean.TRUE.equals(client.options.getEntityShadows().getValue())) {
                client.options.getEntityShadows().setValue(false);
            }
        } else if (pacer != null && pacer.enabled && dynamicScaleFactor < 0.78f) {
            if (Boolean.TRUE.equals(client.options.getEntityShadows().getValue())) {
                savedShadowsByPacer = Boolean.TRUE;
                client.options.getEntityShadows().setValue(false);
            }
        } else if (Boolean.TRUE.equals(savedShadowsByPacer) && dynamicScaleFactor >= 0.92f) {
            client.options.getEntityShadows().setValue(true);
            savedShadowsByPacer = null;
        }

        if (chunkOn && chunkOpt.bool("lowBiomeBlend")) {
            Integer curBlend = client.options.getBiomeBlendRadius().getValue();
            if (curBlend != null && curBlend > 1) {
                client.options.getBiomeBlendRadius().setValue(1);
            }
        }
        Module staticFov = ModuleManager.get("static_fov");
        if (staticFov != null && staticFov.enabled) {
            if (savedFovEffectScale == null) {
                savedFovEffectScale = client.options.getFovEffectScale().getValue();
            }
            double desired = Math.max(0.0, Math.min(1.0, staticFov.number("scale") / 100.0));
            Double cur = client.options.getFovEffectScale().getValue();
            if (cur == null || Math.abs(cur - desired) > 0.01) {
                client.options.getFovEffectScale().setValue(desired);
            }
        } else if (savedFovEffectScale != null) {
            client.options.getFovEffectScale().setValue(savedFovEffectScale);
            savedFovEffectScale = null;
        }

        // Non-blocking Smart Cache Trimmer (NEVER calls System.gc() on the game thread!)
        Module memOpt = ModuleManager.get("memory_optimizer");
        if (memOpt != null && memOpt.enabled && !ClientState.isRecentlyFighting()) {
            long now = System.currentTimeMillis();
            long cooldownMs = Math.max(20_000L, (long) memOpt.number("cooldownSec") * 1000L);
            if (now - lastGcAt >= cooldownMs) {
                Runtime rt = Runtime.getRuntime();
                long max = rt.maxMemory();
                long used = rt.totalMemory() - rt.freeMemory();
                double pct = max > 0 ? (used * 100.0) / max : 0.0;
                if (pct >= memOpt.number("threshold")) {
                    lastGcAt = now;
                    synchronized (OCC_LOCK) {
                        Arrays.fill(OCC_EXPIRE, 0L);
                    }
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
            boost.setting("entityDistance").setValue(42.0);
            boost.setting("itemCulling").setValue(true);
            boost.setting("itemDistance").setValue(18.0);
            boost.setting("maxItems").setValue(48.0);
            boost.setting("blockEntityCulling").setValue(true);
            boost.setting("blockEntityDistance").setValue(30.0);
            boost.setting("particleLimit").setValue(true);
            boost.setting("maxParticles").setValue(400.0);
            boost.setting("particleDistanceCull").setValue(true);
            boost.setting("particleDistance").setValue(22.0);
            boost.setting("ambientParticleCull").setValue(true);
            boost.setting("skipVignette").setValue(true);
            boost.setting("unfocusedCap").setValue(true);
            boost.setting("unfocusedFps").setValue(15.0);
            boost.setting("menuFpsCap").setValue(true);
            boost.setting("menuFps").setValue(60.0);
        }
        Module renderOpt = ModuleManager.get("render_optimizer");
        if (renderOpt != null) {
            renderOpt.setEnabled(true);
            renderOpt.setting("disableShadows").setValue(true);
            renderOpt.setting("noFog").setValue(true);
            renderOpt.setting("signCulling").setValue(true);
            renderOpt.setting("signDistance").setValue(18.0);
            renderOpt.setting("skipAnimatedTextures").setValue(false);
        }
        Module chunkOpt = ModuleManager.get("chunk_optimizer");
        if (chunkOpt != null) {
            chunkOpt.setEnabled(true);
            chunkOpt.setting("behindCamCull").setValue(true);
            chunkOpt.setting("wallOcclusion").setValue(false);
            chunkOpt.setting("lightmapCache").setValue(true);
            chunkOpt.setting("halfRateTextures").setValue(true);
            chunkOpt.setting("hideWeather").setValue(true);
            chunkOpt.setting("noShadows").setValue(true);
            chunkOpt.setting("lowBiomeBlend").setValue(true);
        }
        Module multiCore = ModuleManager.get("multi_core");
        if (multiCore != null) {
            multiCore.setEnabled(true);
            multiCore.setting("asyncCosmetics").setValue(true);
        }
        ConfigManager.save();
    }
}
