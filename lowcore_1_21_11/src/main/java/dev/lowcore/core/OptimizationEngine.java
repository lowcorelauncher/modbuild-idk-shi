package dev.lowcore.core;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-performance client optimization engine:
 * - Compact L1-cache-friendly 4096-entry FastMath sin/cos lookup table (~16 KB vs vanilla 256 KB)
 * - Entity + Item/Decor distance & frustum culling
 * - Block Entity distance culling (keeps beacons visible)
 * - Particle spawn distance culling (pre-allocation) + 250ms rolling burst limiter
 * - Unfocused + idle main-menu FPS limiting
 * - Optional animated texture tick skipping
 * - Multi-core background worker pool for async HD cape & cosmetic preparation
 * - Smart heap memory trimming with cooldown to avoid GC stutters
 * - Sodium load awareness
 */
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

    private static long lastGcAt;
    private static final AtomicInteger WORKER_IDS = new AtomicInteger(1);
    private static volatile ExecutorService workerPool;
    private static volatile int workerPoolSize;

    private OptimizationEngine() {
    }

    public static boolean isMulticoreEnabled() {
        if (!LauncherGuard.isAuthorized()) return false;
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
        if (requested > 0) {
            return Math.max(1, Math.min(16, requested));
        }
        int cpus = Runtime.getRuntime().availableProcessors();
        return Math.max(2, Math.min(16, cpus > 2 ? cpus - 1 : cpus));
    }

    public static void submitBackground(Runnable task) {
        if (task == null) return;
        int desired = workerThreads();
        ExecutorService pool = ensureWorkerPool(desired);
        pool.execute(task);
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

    public static boolean useFastMath() {
        if (!LauncherGuard.isAuthorized()) return false;
        Module boost = ModuleManager.get("fps_booster");
        return boost != null && boost.enabled && boost.bool("fastMath");
    }

    public static boolean shouldSkipVignette() {
        if (!LauncherGuard.isAuthorized()) return false;
        Module boost = ModuleManager.get("fps_booster");
        return boost != null && boost.enabled && boost.bool("skipVignette");
    }

    public static boolean shouldDisableFog() {
        if (!LauncherGuard.isAuthorized()) return false;
        Module renderOpt = ModuleManager.get("render_optimizer");
        return renderOpt != null && renderOpt.enabled && renderOpt.bool("noFog");
    }

    public static boolean shouldSkipAnimatedTextures() {
        if (!LauncherGuard.isAuthorized()) return false;
        Module renderOpt = ModuleManager.get("render_optimizer");
        return renderOpt != null && renderOpt.enabled && renderOpt.bool("skipAnimatedTextures");
    }

    public static int getUnfocusedFpsLimit() {
        if (!LauncherGuard.isAuthorized()) return -1;
        Module boost = ModuleManager.get("fps_booster");
        if (boost != null && boost.enabled && boost.bool("unfocusedCap")) {
            return Math.max(5, Math.min(60, (int) Math.round(boost.number("unfocusedFps"))));
        }
        return -1;
    }

    public static int getMenuFpsLimit() {
        if (!LauncherGuard.isAuthorized()) return -1;
        Module boost = ModuleManager.get("fps_booster");
        if (boost != null && boost.enabled && boost.bool("menuFpsCap")) {
            return Math.max(15, Math.min(120, (int) Math.round(boost.number("menuFps"))));
        }
        return -1;
    }

    public static boolean shouldSkipEntityRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        if (!LauncherGuard.isAuthorized()) return false;
        Module boost = ModuleManager.get("fps_booster");
        if (boost == null || !boost.enabled) return false;
        if (entity == null) return false;
        // Never cull players, bosses, or glowing/named entities
        if (entity instanceof PlayerEntity || entity instanceof EnderDragonEntity || entity instanceof WitherEntity) {
            return false;
        }
        if (entity.hasCustomName() || entity.isGlowing()) {
            return false;
        }

        boolean isItemOrDecor = entity instanceof ItemEntity
                || entity instanceof ExperienceOrbEntity
                || entity instanceof ItemFrameEntity
                || entity instanceof ArmorStandEntity;

        if (isItemOrDecor && boost.bool("itemCulling")) {
            double itemDist = boost.number("itemDistance");
            if (itemDist > 0) {
                double dx = entity.getX() - camX;
                double dy = entity.getY() - camY;
                double dz = entity.getZ() - camZ;
                if ((dx * dx + dy * dy + dz * dz) > (itemDist * itemDist)) {
                    ClientState.entitiesCulledThisFrame++;
                    return true;
                }
            }
        }

        if (!boost.bool("entityCulling")) {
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

    public static boolean shouldSkipBlockEntity(BlockEntity blockEntity) {
        if (blockEntity == null || blockEntity instanceof BeaconBlockEntity) return false;
        Module boost = ModuleManager.get("fps_booster");
        if (boost == null || !boost.enabled || !boost.bool("blockEntityCulling")) return false;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null) return false;

        double maxDist = boost.number("blockEntityDistance");
        if (maxDist <= 0) return false;

        BlockPos pos = blockEntity.getPos();
        double dx = (pos.getX() + 0.5) - client.player.getX();
        double dy = (pos.getY() + 0.5) - client.player.getEyeY();
        double dz = (pos.getZ() + 0.5) - client.player.getZ();
        if ((dx * dx + dy * dy + dz * dz) > (maxDist * maxDist)) {
            ClientState.blockEntitiesCulledThisFrame++;
            return true;
        }
        return false;
    }

    public static boolean shouldCullParticleAt(double x, double y, double z) {
        Module boost = ModuleManager.get("fps_booster");
        if (boost == null || !boost.enabled || !boost.bool("particleDistanceCull")) return false;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null) return false;

        double maxDist = boost.number("particleDistance");
        if (maxDist <= 0) return false;

        double dx = x - client.player.getX();
        double dy = y - client.player.getEyeY();
        double dz = z - client.player.getZ();
        if ((dx * dx + dy * dy + dz * dz) > (maxDist * maxDist)) {
            ClientState.particlesSkippedThisSec++;
            return true;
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
        if (!LauncherGuard.checkGate(0x7A)) return;
        ClientState.entitiesCulledThisFrame = 0;
        ClientState.blockEntitiesCulledThisFrame = 0;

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
            boost.setting("entityDistance").setValue(44.0);
            boost.setting("itemCulling").setValue(true);
            boost.setting("itemDistance").setValue(18.0);
            boost.setting("blockEntityCulling").setValue(true);
            boost.setting("blockEntityDistance").setValue(32.0);
            boost.setting("particleLimit").setValue(true);
            boost.setting("maxParticles").setValue(500.0);
            boost.setting("particleDistanceCull").setValue(true);
            boost.setting("particleDistance").setValue(24.0);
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
            renderOpt.setting("skipAnimatedTextures").setValue(true);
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
