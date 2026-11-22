package dev.lowcore.core;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class OptimizationEngine {
    public static final boolean SODIUM_LOADED = FabricLoader.getInstance().isModLoaded("sodium");

    private static final int LUT_SIZE = 4096;
    private static final int LUT_MASK = LUT_SIZE - 1;
    private static final float RAD_TO_INDEX = LUT_SIZE / (float) (Math.PI * 2.0);
    private static final float[] SIN_LUT = new float[LUT_SIZE];

    static {
        for (int i = 0; i < LUT_SIZE; i++) {
            SIN_LUT[i] = (float) Math.sin((i + 0.5f) * (Math.PI * 2.0) / LUT_SIZE);
        }
    }

    private static volatile boolean cAuthorized = true;
    private static volatile boolean cFastMath;
    private static volatile boolean cSkipVignette;
    private static volatile boolean cDisableFog;
    private static volatile int cAnimTexMode;
    private static volatile int cUnfocusedFps = -1;
    private static volatile int cMenuFps = -1;
    private static volatile boolean cBoostEnabled;
    private static volatile boolean cItemCull;
    private static volatile double cItemDistSq;
    private static volatile boolean cEntityCull;
    private static volatile double cEntityDistSq;
    private static volatile boolean cBehindCamCull;
    private static volatile boolean cBlockEntityCull;
    private static volatile double cBlockEntityDistSq;
    private static volatile boolean cParticleDistCull;
    private static volatile double cParticleDistSq;
    private static volatile boolean cParticleLimit;
    private static volatile int cMaxParticles;
    private static volatile float cWeatherRain = -1f;
    private static volatile float cWeatherThunder = -1f;
    private static volatile boolean cClearPortal;
    private static volatile boolean cClearSpyglass;
    private static volatile boolean cClearOverlay;

    private static volatile double cCamX, cCamY, cCamZ;
    private static volatile double cLookX, cLookY, cLookZ = 1.0;
    private static volatile boolean cHasPlayer;
    private static volatile int cAnimTickCounter;

    public static volatile float dynamicScaleFactor = 1.0f;
    private static Double savedFovEffectScale;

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
        return SIN_LUT[(int) (rad * RAD_TO_INDEX) & LUT_MASK];
    }

    public static float fastCos(float rad) {
        return SIN_LUT[(int) (rad * RAD_TO_INDEX + (LUT_SIZE >> 2)) & LUT_MASK];
    }

    public static boolean useFastMath() { return cFastMath; }
    public static boolean shouldSkipVignette() { return cSkipVignette; }
    public static boolean shouldDisableFog() { return cDisableFog; }

    public static boolean shouldSkipAnimatedTextures() {
        int mode = cAnimTexMode;
        if (mode == 0) return false;
        if (mode >= 2) return true;
        return (cAnimTickCounter & 3) != 0;
    }

    public static float weatherOverrideRain() { return cWeatherRain; }
    public static float weatherOverrideThunder() { return cWeatherThunder; }
    public static boolean shouldClearPortal() { return cClearPortal; }
    public static boolean shouldClearSpyglass() { return cClearSpyglass; }
    public static boolean shouldClearScreenOverlay() { return cClearOverlay; }
    public static int getUnfocusedFpsLimit() { return cUnfocusedFps; }
    public static int getMenuFpsLimit() { return cMenuFps; }

    public static boolean shouldSkipEntityRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        if (!cBoostEnabled || entity == null) return false;
        if (entity instanceof Player || entity instanceof EnderDragon || entity instanceof WitherBoss) {
            return false;
        }
        if (entity.hasCustomName() || entity.isCurrentlyGlowing()) {
            return false;
        }

        double dx = entity.getX() - camX;
        double dy = entity.getY() - camY;
        double dz = entity.getZ() - camZ;
        double distSq = dx * dx + dy * dy + dz * dz;

        if (cItemCull && (entity instanceof ItemEntity
                || entity instanceof ExperienceOrb
                || entity instanceof ItemFrame
                || entity instanceof ArmorStand)) {
            if (distSq > cItemDistSq) {
                ClientState.entitiesCulledThisFrame++;
                return true;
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
            if (frustum != null) {
                AABB box = entity.getBoundingBox();
                if (box != null && !frustum.isVisible(box)) {
                    ClientState.entitiesCulledThisFrame++;
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldSkipBlockEntity(BlockEntity blockEntity) {
        if (!cBlockEntityCull || !cHasPlayer || blockEntity == null || blockEntity instanceof BeaconBlockEntity) {
            return false;
        }
        BlockPos pos = blockEntity.getBlockPos();
        double dx = (pos.getX() + 0.5) - cCamX;
        double dy = (pos.getY() + 0.5) - cCamY;
        double dz = (pos.getZ() + 0.5) - cCamZ;
        if ((dx * dx + dy * dy + dz * dz) > cBlockEntityDistSq) {
            ClientState.blockEntitiesCulledThisFrame++;
            return true;
        }
        return false;
    }

    public static boolean shouldCullParticleAt(double x, double y, double z) {
        if (!cParticleDistCull || !cHasPlayer) return false;
        double dx = x - cCamX;
        double dy = y - cCamY;
        double dz = z - cCamZ;
        if ((dx * dx + dy * dy + dz * dz) > cParticleDistSq) {
            ClientState.particlesSkippedThisSec++;
            return true;
        }
        return false;
    }

    public static boolean shouldThrottleParticle(int currentTotalParticles) {
        if (!cParticleLimit) return false;
        if (currentTotalParticles >= cMaxParticles) {
            ClientState.particlesSkippedThisSec++;
            return true;
        }
        return false;
    }

    public static void tick(Minecraft client) {
        cAuthorized = LauncherGuard.checkGate(0x7A);
        if (!cAuthorized) {
            cFastMath = false;
            cBoostEnabled = false;
            return;
        }
        cAnimTickCounter++;
        ClientState.entitiesCulledThisFrame = 0;
        ClientState.blockEntitiesCulledThisFrame = 0;

        Module pacer = ModuleManager.get("frame_pacer");
        if (pacer != null && pacer.enabled) {
            int targetFps = Math.max(30, (int) Math.round(pacer.number("targetFps")));
            float minScale = (float) Math.max(0.45, Math.min(0.95, pacer.number("minScale") / 100.0));
            int fps = client.getFps();
            if (fps > 0 && fps < targetFps * 0.90) {
                dynamicScaleFactor = Math.max(minScale, dynamicScaleFactor - 0.03f);
            } else if (fps >= targetFps * 0.98) {
                dynamicScaleFactor = Math.min(1.0f, dynamicScaleFactor + 0.015f);
            }
        } else {
            dynamicScaleFactor = 1.0f;
        }
        float scale = dynamicScaleFactor;

        if (client.player != null) {
            cHasPlayer = true;
            cCamX = client.player.getX();
            cCamY = client.player.getEyeY();
            cCamZ = client.player.getZ();
            Vec3 look = client.player.getLookAngle();
            cLookX = look.x;
            cLookY = look.y;
            cLookZ = look.z;
        } else {
            cHasPlayer = false;
        }

        Module boost = ModuleManager.get("fps_booster");
        boolean boostOn = boost != null && boost.enabled;
        cBoostEnabled = boostOn;
        cFastMath = boostOn && boost.bool("fastMath");
        cSkipVignette = boostOn && boost.bool("skipVignette");
        cItemCull = boostOn && boost.bool("itemCulling");
        double itemD = boostOn ? Math.max(4.0, boost.number("itemDistance") * scale) : 64.0;
        cItemDistSq = itemD * itemD;
        cEntityCull = boostOn && boost.bool("entityCulling");
        double entD = boostOn ? Math.max(12.0, boost.number("entityDistance") * scale) : 128.0;
        cEntityDistSq = entD * entD;
        cBlockEntityCull = boostOn && boost.bool("blockEntityCulling");
        double beD = boostOn ? Math.max(10.0, boost.number("blockEntityDistance") * scale) : 128.0;
        cBlockEntityDistSq = beD * beD;
        cParticleDistCull = boostOn && boost.bool("particleDistanceCull");
        double pD = boostOn ? Math.max(6.0, boost.number("particleDistance") * scale) : 64.0;
        cParticleDistSq = pD * pD;
        cParticleLimit = boostOn && boost.bool("particleLimit");
        cMaxParticles = boostOn ? Math.max(40, (int) Math.round(boost.number("maxParticles") * scale)) : 4000;
        cUnfocusedFps = (boostOn && boost.bool("unfocusedCap"))
                ? Math.max(5, Math.min(60, (int) Math.round(boost.number("unfocusedFps")))) : -1;
        cMenuFps = (boostOn && boost.bool("menuFpsCap"))
                ? Math.max(15, Math.min(120, (int) Math.round(boost.number("menuFps")))) : -1;

        Module renderOpt = ModuleManager.get("render_optimizer");
        Module chunkOpt = ModuleManager.get("chunk_optimizer");
        boolean renderOn = renderOpt != null && renderOpt.enabled;
        boolean chunkOn = chunkOpt != null && chunkOpt.enabled;

        cDisableFog = renderOn && renderOpt.bool("noFog");
        cBehindCamCull = chunkOn && chunkOpt.bool("behindCamCull");
        if (renderOn && renderOpt.bool("skipAnimatedTextures")) {
            cAnimTexMode = 2;
        } else if (chunkOn && chunkOpt.bool("halfRateTextures")) {
            cAnimTexMode = 1;
        } else {
            cAnimTexMode = 0;
        }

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

        Module clearOv = ModuleManager.get("clear_overlays");
        boolean ovOn = clearOv != null && clearOv.enabled;
        cClearPortal = ovOn && clearOv.bool("portal");
        cClearSpyglass = ovOn && clearOv.bool("spyglass");
        cClearOverlay = ovOn && clearOv.bool("pumpkin");

        if ((renderOn && renderOpt.bool("disableShadows")) || (chunkOn && chunkOpt.bool("noShadows"))) {
            if (Boolean.TRUE.equals(client.options.entityShadows().get())) {
                client.options.entityShadows().set(false);
            }
        }
        if (chunkOn && chunkOpt.bool("lowBiomeBlend")) {
            Integer curBlend = client.options.biomeBlendRadius().get();
            if (curBlend != null && curBlend > 1) {
                client.options.biomeBlendRadius().set(1);
            }
        }
        Module staticFov = ModuleManager.get("static_fov");
        if (staticFov != null && staticFov.enabled) {
            if (savedFovEffectScale == null) {
                savedFovEffectScale = client.options.fovEffectScale().get();
            }
            double desired = Math.max(0.0, Math.min(1.0, staticFov.number("scale") / 100.0));
            Double cur = client.options.fovEffectScale().get();
            if (cur == null || Math.abs(cur - desired) > 0.01) {
                client.options.fovEffectScale().set(desired);
            }
        } else if (savedFovEffectScale != null) {
            client.options.fovEffectScale().set(savedFovEffectScale);
            savedFovEffectScale = null;
        }

        Module memOpt = ModuleManager.get("memory_optimizer");
        if (memOpt != null && memOpt.enabled) {
            long now = System.currentTimeMillis();
            long cooldownMs = Math.max(10_000L, (long) memOpt.number("cooldownSec") * 1000L);
            if (now - lastGcAt >= cooldownMs) {
                Runtime rt = Runtime.getRuntime();
                long max = rt.maxMemory();
                long used = rt.totalMemory() - rt.freeMemory();
                double pct = max > 0 ? (used * 100.0) / max : 0.0;
                double threshold = ClientState.isInCombat() ? Math.max(92.0, memOpt.number("threshold")) : memOpt.number("threshold");
                if (pct >= threshold) {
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
            boost.setting("entityDistance").setValue(42.0);
            boost.setting("itemCulling").setValue(true);
            boost.setting("itemDistance").setValue(18.0);
            boost.setting("blockEntityCulling").setValue(true);
            boost.setting("blockEntityDistance").setValue(30.0);
            boost.setting("particleLimit").setValue(true);
            boost.setting("maxParticles").setValue(450.0);
            boost.setting("particleDistanceCull").setValue(true);
            boost.setting("particleDistance").setValue(22.0);
            boost.setting("skipVignette").setValue(true);
            boost.setting("unfocusedCap").setValue(true);
            boost.setting("unfocusedFps").setValue(15.0);
            boost.setting("menuFpsCap").setValue(true);
            boost.setting("menuFps").setValue(30.0);
        }
        Module renderOpt = ModuleManager.get("render_optimizer");
        if (renderOpt != null) {
            renderOpt.setEnabled(true);
            renderOpt.setting("disableShadows").setValue(true);
            renderOpt.setting("noFog").setValue(true);
            renderOpt.setting("skipAnimatedTextures").setValue(false);
        }
        Module chunkOpt = ModuleManager.get("chunk_optimizer");
        if (chunkOpt != null) {
            chunkOpt.setEnabled(true);
            chunkOpt.setting("behindCamCull").setValue(true);
            chunkOpt.setting("halfRateTextures").setValue(true);
            chunkOpt.setting("hideWeather").setValue(true);
            chunkOpt.setting("noShadows").setValue(true);
            chunkOpt.setting("lowBiomeBlend").setValue(true);
        }
        Module memOpt = ModuleManager.get("memory_optimizer");
        if (memOpt != null) {
            memOpt.setEnabled(true);
            memOpt.setting("threshold").setValue(82.0);
        }
        Module multiCore = ModuleManager.get("multi_core");
        if (multiCore != null) {
            multiCore.setEnabled(true);
            multiCore.setting("asyncCosmetics").setValue(true);
        }
        ConfigManager.save();
    }
}
