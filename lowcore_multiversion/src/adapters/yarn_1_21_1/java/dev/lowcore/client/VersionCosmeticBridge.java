package dev.lowcore.client;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.OptimizationEngine;
import dev.lowcore.cosmetic.GlintTextureGenerator;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import org.joml.Vector3f;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class VersionCosmeticBridge {
    private static final class ActiveFx {
        final double x, y, z;
        final int mode;
        final boolean isPop;
        final int seed;
        int step = 1;
        final int maxSteps = 18;

        ActiveFx(double x, double y, double z, int mode, boolean isPop, int seed) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.mode = mode;
            this.isPop = isPop;
            this.seed = seed;
        }
    }

    private static final List<ActiveFx> ACTIVE_FX = new ArrayList<>();
    private static int lastHitAppliedArgb = Integer.MIN_VALUE;
    private static int lastGlintAppliedRgb = Integer.MIN_VALUE;
    private static boolean lastGlintAppliedState = false;
    private static long lastGlintUploadMs = 0L;
    private static int refreshTick = 0;
    private static boolean loggedFxError = false;

    private VersionCosmeticBridge() {
    }

    public static void invalidateCaches() {
        lastHitAppliedArgb = Integer.MIN_VALUE;
        lastGlintAppliedRgb = Integer.MIN_VALUE;
        lastGlintAppliedState = false;
        refreshTick = 0;
    }

    public static void tick(MinecraftClient mc) {
        if (mc == null || mc.getOverlay() != null) return;
        boolean isPro = LauncherGuard.isPremium();

        // 1. Custom Hit-Color OverlayTexture (PRO ONLY)
        boolean wantHit = isPro && ConfigManager.isProHitColorEnabled();
        int targetHitArgb = GlintTextureGenerator.normalizeHitArgb(wantHit, ConfigManager.proHitColor());
        if (targetHitArgb != lastHitAppliedArgb && mc.gameRenderer != null) {
            applyHitOverlay(mc, targetHitArgb);
            lastHitAppliedArgb = targetHitArgb;
        }

        // 2. Enchant Glint Customizer (PRO ONLY, lazy <= 12 Hz for Chroma)
        boolean wantGlint = isPro && ConfigManager.isProGlintEnabled();
        int glintRgb;
        if (!wantGlint) {
            glintRgb = 0x9844E8;
        } else if (ConfigManager.isProGlintChroma()) {
            float hue = ((System.currentTimeMillis() % 4000L) / 4000.0f);
            glintRgb = Color.HSBtoRGB(hue, 0.88f, 1.0f) & 0x00FFFFFF;
        } else {
            glintRgb = ConfigManager.proGlintColor() & 0x00FFFFFF;
        }

        long now = System.currentTimeMillis();
        if (wantGlint != lastGlintAppliedState
                || (wantGlint && glintRgb != lastGlintAppliedRgb && (!ConfigManager.isProGlintChroma() || now - lastGlintUploadMs >= 90L))) {
            uploadGlintTextures(wantGlint, glintRgb);
            lastGlintAppliedState = wantGlint;
            lastGlintAppliedRgb = glintRgb;
            lastGlintUploadMs = now;
        }

        if (mc.player == null || mc.world == null) {
            synchronized (ACTIVE_FX) {
                ACTIVE_FX.clear();
            }
            return;
        }
        if (isPro) {
            refreshTick++;
            if ((refreshTick % 100) == 0) {
                if (wantHit) lastHitAppliedArgb = Integer.MIN_VALUE;
                if (wantGlint && !ConfigManager.isProGlintChroma()) {
                    lastGlintAppliedRgb = Integer.MIN_VALUE;
                    lastGlintAppliedState = false;
                }
            }
            tickActiveFx(mc);
        } else {
            synchronized (ACTIVE_FX) {
                ACTIVE_FX.clear();
            }
        }

        int style3d = ConfigManager.proCosmetic3d();
        if (!ConfigManager.isCosmetic3dAllowed(style3d) || mc.options == null) return;
        boolean firstPerson = mc.options.getPerspective().isFirstPerson();
        if (firstPerson && ConfigManager.isProCosmeticFirstPerson()) {
            render3dCosmetic(mc, style3d, ConfigManager.proCosmeticColor(), true);
        }
    }

    public static void spawnKillOrPopFx(MinecraftClient mc, double x, double y, double z, int mode, boolean isPop) {
        if (mc == null || mc.world == null || mode <= 0 || !LauncherGuard.isPremium()) return;
        int seed = (int) (System.nanoTime() ^ Double.doubleToRawLongBits(x * 31.0 + z * 17.0));
        emitFxStep(mc, x, y, z, mode, isPop, 0, 18, seed);
        synchronized (ACTIVE_FX) {
            if (ACTIVE_FX.size() >= 16) ACTIVE_FX.remove(0);
            ACTIVE_FX.add(new ActiveFx(x, y, z, mode, isPop, seed));
        }
    }

    private static void tickActiveFx(MinecraftClient mc) {
        synchronized (ACTIVE_FX) {
            if (ACTIVE_FX.isEmpty()) return;
            Iterator<ActiveFx> it = ACTIVE_FX.iterator();
            while (it.hasNext()) {
                ActiveFx fx = it.next();
                emitFxStep(mc, fx.x, fx.y, fx.z, fx.mode, fx.isPop, fx.step, fx.maxSteps, fx.seed);
                fx.step++;
                if (fx.step >= fx.maxSteps) {
                    it.remove();
                }
            }
        }
    }

    private static double fxHash(int a, int b) {
        int h = a * 0x27d4eb2d ^ b * 0x165667b1;
        h ^= (h >>> 15);
        h *= 0x85ebca6b;
        h ^= (h >>> 13);
        return ((h & 0xFFFF) / 65535.0) * 2.0 - 1.0;
    }

    private static void emitFxStep(MinecraftClient mc, double x, double y, double z, int mode, boolean isPop,
                                   int step, int maxSteps, int seed) {
        OptimizationEngine.bypassParticleCull = true;
        try {
            double progress = step / (double) Math.max(1, maxSteps - 1);
            switch (mode) {
                case 1 -> { // Lightning Strike: sky bolt + branching forks + dual shockwave rings
                    int primary = isPop ? 0xFFFBBF24 : 0xFF38BDF8;
                    int core = isPop ? 0xFFFFFBEB : 0xFFE0F2FE;
                    int deep = isPop ? 0xFFF59E0B : 0xFF2563EB;
                    double boltAngle = (fxHash(seed, 1) * Math.PI);

                    if (step == 0 || step == 2 || step == 4) {
                        // Full jagged vertical bolt descending from sky to impact point
                        double segs = 14.0;
                        double boltTop = 9.8;
                        double ox = 0.0;
                        double oz = 0.0;
                        int boltSeed = seed ^ (step * 7919);
                        for (int s = 0; s <= 14; s++) {
                            double frac = s / segs;
                            double by = y + 0.15 + (1.0 - frac) * boltTop;
                            double taper = Math.sin(frac * Math.PI);
                            double jx = s == 14 ? 0.0 : fxHash(boltSeed, s * 3) * (0.55 * taper + 0.08);
                            double jz = s == 14 ? 0.0 : fxHash(boltSeed, s * 3 + 1) * (0.55 * taper + 0.08);
                            double bx = x + jx;
                            double bz = z + jz;
                            if (s > 0) {
                                int subSteps = step == 0 ? 3 : 2;
                                for (int k = 0; k < subSteps; k++) {
                                    double lerp = k / (double) subSteps;
                                    double px = ox + (bx - ox) * lerp;
                                    double py = (y + 0.15 + (1.0 - (s - 1) / segs) * boltTop) + (by - (y + 0.15 + (1.0 - (s - 1) / segs) * boltTop)) * lerp;
                                    double pz = oz + (bz - oz) * lerp;
                                    addDust(mc, px, py, pz, 0, 0.0, 0, 0xFFFFFFFF, step == 0 ? 1.55f : 1.15f);
                                    if (k == 0) {
                                        addDust(mc, px, py, pz, 0, 0.01, 0, primary, step == 0 ? 1.95f : 1.35f);
                                    }
                                }
                            }
                            if (step == 0 && (s == 4 || s == 7 || s == 10)) {
                                // Crisp branching side-forks mid-bolt
                                double bAng = boltAngle + s * 2.1;
                                for (int f = 1; f <= 4; f++) {
                                    double fx = bx + Math.cos(bAng) * f * 0.28 + fxHash(boltSeed, s * 11 + f) * 0.12;
                                    double fy = by - f * 0.34;
                                    double fz = bz + Math.sin(bAng) * f * 0.28 + fxHash(boltSeed, s * 13 + f) * 0.12;
                                    addDust(mc, fx, fy, fz, 0, 0.0, 0, f < 3 ? core : primary, 1.05f - f * 0.12f);
                                    if (f == 4) {
                                        spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, fx, fy, fz, 0, -0.04, 0);
                                    }
                                }
                            }
                            ox = bx;
                            oz = bz;
                        }
                    }

                    if (step == 0) {
                        // Impact flash burst
                        spawnDirect(mc, ParticleTypes.END_ROD, x, y + 0.9, z, 0, 0.14, 0);
                        spawnDirect(mc, ParticleTypes.END_ROD, x, y + 0.3, z, 0, 0.22, 0);
                        for (int i = 0; i < 16; i++) {
                            double ang = (i / 16.0) * Math.PI * 2.0;
                            double sp = 0.22 + (i & 1) * 0.10;
                            spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, x, y + 0.55, z,
                                    Math.cos(ang) * sp, 0.08 + (i % 3) * 0.06, Math.sin(ang) * sp);
                            if ((i & 1) == 0) {
                                spawnDirect(mc, ParticleTypes.SMOKE, x + Math.cos(ang) * 0.25, y + 0.15, z + Math.sin(ang) * 0.25,
                                        Math.cos(ang) * 0.06, 0.03, Math.sin(ang) * 0.06);
                            }
                            if (isPop && (i & 3) == 0) {
                                spawnDirect(mc, ParticleTypes.TOTEM_OF_UNDYING, x, y + 1.0, z,
                                        Math.cos(ang) * 0.16, 0.18, Math.sin(ang) * 0.16);
                            }
                        }
                    }

                    // Dual expanding electric ground shockwave rings
                    double innerR = 0.35 + progress * 2.55;
                    int ringPts = 14;
                    for (int a = 0; a < ringPts; a++) {
                        double ang = (a / (double) ringPts) * Math.PI * 2.0 + step * 0.18;
                        double rx = x + Math.cos(ang) * innerR;
                        double rz = z + Math.sin(ang) * innerR;
                        int ringCol = (a & 1) == 0 ? (progress < 0.4 ? core : primary) : deep;
                        addDust(mc, rx, y + 0.16, rz, Math.cos(ang) * 0.03, 0.015, Math.sin(ang) * 0.03,
                                ringCol, (float) (1.28 - progress * 0.52));
                        if (step < 10 && (a % 3) == 0) {
                            spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, rx, y + 0.24, rz,
                                    Math.cos(ang) * 0.04, 0.07, Math.sin(ang) * 0.04);
                        }
                    }
                    if (step >= 2 && step <= 13) {
                        double trailR = Math.max(0.2, innerR - 0.55);
                        for (int a = 0; a < 8; a++) {
                            double ang = (a / 8.0) * Math.PI * 2.0 - step * 0.22;
                            addDust(mc, x + Math.cos(ang) * trailR, y + 0.12 + progress * 0.25, z + Math.sin(ang) * trailR,
                                    0, 0.03, 0, mixRgb(primary, 0xFFFFFFFF, 0.35f), (float) (0.95 - progress * 0.4));
                        }
                    }
                }
                case 2 -> { // Firework Burst: launch streak + 3D Fibonacci sphere shell + cascading willow droop
                    int primary = isPop ? 0xFFF59E0B : ConfigManager.proCosmeticColor();
                    int core = mixRgb(primary, 0xFFFFFFFF, 0.55f);
                    int accent = Color.HSBtoRGB(((Color.RGBtoHSB((primary >>> 16) & 0xFF, (primary >>> 8) & 0xFF, primary & 0xFF, null)[0]) + 0.14f) % 1.0f, 0.9f, 1.0f);
                    double apexY = y + 1.85;

                    if (step < 2) {
                        // Fast launch rocket trail
                        double baseY = y + 0.25 + step * 0.72;
                        for (int k = 0; k < 5; k++) {
                            double py = baseY + k * 0.16;
                            spawnDirect(mc, ParticleTypes.FIREWORK, x, py, z, 0, 0.06, 0);
                            addDust(mc, x, py, z, 0, 0.02, 0, k == 4 ? 0xFFFFFFFF : core, 1.15f);
                        }
                    } else if (step == 2) {
                        // Dense 3D Fibonacci sphere explosion burst
                        int n = 34;
                        double goldenAngle = 2.399963229728653;
                        for (int i = 0; i < n; i++) {
                            double ny = 1.0 - (i / (double) (n - 1)) * 2.0;
                            double radXZ = Math.sqrt(Math.max(0.0, 1.0 - ny * ny));
                            double theta = goldenAngle * i + seed * 0.01;
                            double dx = Math.cos(theta) * radXZ;
                            double dz = Math.sin(theta) * radXZ;
                            double speed = 0.24 + (i % 3) * 0.045;
                            spawnDirect(mc, ParticleTypes.FIREWORK, x + dx * 0.15, apexY + ny * 0.15, z + dz * 0.15,
                                    dx * speed, ny * speed + 0.05, dz * speed);
                            int shellCol = (i % 3 == 0) ? core : ((i % 3 == 1) ? primary : accent);
                            addDust(mc, x + dx * 0.28, apexY + ny * 0.28, z + dz * 0.28,
                                    dx * 0.08, ny * 0.08, dz * 0.08, shellCol, 1.45f);
                        }
                        // Bright inner core ring + sparkle pop
                        for (int i = 0; i < 12; i++) {
                            double ang = (i / 12.0) * Math.PI * 2.0;
                            spawnDirect(mc, ParticleTypes.END_ROD, x, apexY, z,
                                    Math.cos(ang) * 0.14, 0.04, Math.sin(ang) * 0.14);
                            if (isPop && (i & 1) == 0) {
                                spawnDirect(mc, ParticleTypes.TOTEM_OF_UNDYING, x, apexY, z,
                                        Math.cos(ang) * 0.18, 0.12, Math.sin(ang) * 0.18);
                            }
                        }
                    } else if (step <= 14) {
                        // Expanding glowing halo & drifting willow crackle trails
                        double burstP = (step - 2) / 12.0;
                        double shellR = 0.55 + burstP * 2.05;
                        double droop = burstP * burstP * 1.15;
                        int pts = 10;
                        for (int i = 0; i < pts; i++) {
                            double phi = (i / (double) pts) * Math.PI * 2.0 + step * 0.28;
                            double elev = Math.sin(i * 1.7 + seed * 0.1) * 0.72;
                            double horiz = Math.sqrt(Math.max(0.05, 1.0 - elev * elev));
                            double px = x + Math.cos(phi) * horiz * shellR;
                            double py = apexY + elev * shellR * 0.78 - droop;
                            double pz = z + Math.sin(phi) * horiz * shellR;
                            int col = (i & 1) == 0 ? primary : (burstP < 0.55 ? core : accent);
                            addDust(mc, px, py, pz, 0, -0.025, 0, col, (float) (1.22 - burstP * 0.58));
                            if ((i % 3) == 0 && step < 12) {
                                spawnDirect(mc, (step & 1) == 0 ? ParticleTypes.GLOW : ParticleTypes.END_ROD,
                                        px, py, pz, 0, -0.03, 0);
                            }
                            if (step == 7 && (i & 1) == 0) {
                                spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, px, py, pz, 0, -0.02, 0);
                            }
                        }
                    }
                }
                case 3 -> { // Ember Vortex: 3-strand fire tornado funnel + scorch ring + flying lava sparks
                    int cHot = isPop ? 0xFFFFF7CC : 0xFFFFE599;
                    int cGold = isPop ? 0xFFFDE047 : 0xFFFBBF24;
                    int cMid = isPop ? 0xFFFB923C : 0xFFFF6B35;
                    int cDeep = isPop ? 0xFFF59E0B : 0xFFDC2626;
                    double baseAng = step * 0.72 + fxHash(seed, 5) * Math.PI;

                    // 3 rising spiral fire ribbons expanding into a graceful vortex funnel
                    for (int arm = 0; arm < 3; arm++) {
                        for (int sub = 0; sub < 2; sub++) {
                            double sp = Math.min(1.0, progress + sub * 0.045);
                            double ang = baseAng + arm * ((Math.PI * 2.0) / 3.0) + sub * 0.28;
                            double rad = 0.26 + Math.pow(sp, 0.75) * 1.15;
                            double py = y + 0.14 + sp * 3.15;
                            double px = x + Math.cos(ang) * rad;
                            double pz = z + Math.sin(ang) * rad;
                            double tanX = -Math.sin(ang) * 0.05;
                            double tanZ = Math.cos(ang) * 0.05;
                            int col = sp < 0.25 ? cHot : (sp < 0.55 ? cGold : (sp < 0.80 ? cMid : cDeep));
                            addDust(mc, px, py, pz, tanX, 0.065, tanZ, col, (float) (1.38 - sp * 0.32));
                            if (sub == 0) {
                                spawnDirect(mc, (isPop && arm == 2) ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME,
                                        px, py, pz, tanX * 0.9, 0.08, tanZ * 0.9);
                            }
                        }
                    }

                    // Swirling ground scorch ring
                    if (step < 11) {
                        double ringR = 0.45 + (step / 10.0) * 1.25;
                        for (int a = 0; a < 8; a++) {
                            double ang = (a / 8.0) * Math.PI * 2.0 - step * 0.35;
                            double rx = x + Math.cos(ang) * ringR;
                            double rz = z + Math.sin(ang) * ringR;
                            addDust(mc, rx, y + 0.12, rz, -Math.sin(ang) * 0.04, 0.02, Math.cos(ang) * 0.04,
                                    (a & 1) == 0 ? cMid : cDeep, 1.0f);
                            if (step < 6 && (a & 3) == 0) {
                                spawnDirect(mc, ParticleTypes.SMOKE, rx, y + 0.18, rz, 0, 0.04, 0);
                            }
                        }
                    }

                    // Molten ember sparks thrown outward from the funnel crown
                    if (step >= 2 && step <= 13 && (step & 1) == 0) {
                        for (int k = 0; k < 2; k++) {
                            double ang = fxHash(seed, step * 7 + k) * Math.PI;
                            spawnDirect(mc, isPop ? ParticleTypes.TOTEM_OF_UNDYING : ParticleTypes.LAVA,
                                    x + Math.cos(ang) * 0.55, y + 0.8 + progress * 2.1, z + Math.sin(ang) * 0.55,
                                    Math.cos(ang) * 0.10, 0.14, Math.sin(ang) * 0.10);
                        }
                    }
                    if (step == 0) {
                        spawnDirect(mc, ParticleTypes.END_ROD, x, y + 0.8, z, 0, 0.18, 0);
                    }
                }
                case 4 -> { // Chroma Confetti: neon rainbow shockwave + tumbling confetti fountain + glints
                    long base = System.currentTimeMillis();
                    float hueBase = (base % 2200L) / 2200.0f;
                    double golden = 2.399963229728653;

                    if (step == 0) {
                        // Crisp rainbow supernova ring + central sparkle
                        spawnDirect(mc, ParticleTypes.END_ROD, x, y + 1.25, z, 0, 0.16, 0);
                        for (int i = 0; i < 18; i++) {
                            double ang = (i / 18.0) * Math.PI * 2.0;
                            int col = Color.HSBtoRGB((hueBase + i / 18.0f) % 1.0f, 0.92f, 1.0f);
                            addDust(mc, x + Math.cos(ang) * 0.35, y + 1.0, z + Math.sin(ang) * 0.35,
                                    Math.cos(ang) * 0.16, 0.10, Math.sin(ang) * 0.16, col, 1.45f);
                            if ((i % 3) == 0) {
                                spawnDirect(mc, ParticleTypes.TOTEM_OF_UNDYING, x, y + 1.15, z,
                                        Math.cos(ang) * 0.18, 0.22, Math.sin(ang) * 0.18);
                            }
                        }
                    }

                    // Tumbling fountain of vibrant golden-angle confetti pieces
                    int count = step < 10 ? 9 : 6;
                    for (int i = 0; i < count; i++) {
                        int id = step * 13 + i;
                        double ang = id * golden + fxHash(seed, id) * 0.25;
                        double rad = 0.22 + progress * (1.55 + (i % 3) * 0.42);
                        double arcH = Math.sin(progress * Math.PI * (0.92 + (i % 3) * 0.08)) * (1.55 + (i % 4) * 0.32);
                        double flutter = Math.sin(step * 1.1 + i * 1.9) * 0.12;
                        double px = x + Math.cos(ang) * rad;
                        double py = Math.max(y + 0.12, y + 0.72 + arcH + flutter);
                        double pz = z + Math.sin(ang) * rad;
                        int col = Color.HSBtoRGB((hueBase + id * 0.09f + (float) progress * 0.35f) % 1.0f, 0.95f, 1.0f);
                        float sz = 0.95f + (i % 3) * 0.22f - (float) progress * 0.25f;
                        addDust(mc, px, py, pz, Math.cos(ang) * 0.035, 0.025 - progress * 0.075, Math.sin(ang) * 0.035,
                                col, Math.max(0.65f, sz));
                        if (step < 11 && i == 0) {
                            spawnDirect(mc, (step & 1) == 0 ? ParticleTypes.GLOW : ParticleTypes.END_ROD,
                                    px, py, pz, 0, 0.02, 0);
                        }
                        if (step < 6 && i == 2) {
                            spawnDirect(mc, ParticleTypes.CRIT, px, py, pz, Math.cos(ang) * 0.06, 0.08, Math.sin(ang) * 0.06);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (!loggedFxError) {
                loggedFxError = true;
                System.err.println("[LowCore/FX] Particle step error: " + t);
            }
        } finally {
            OptimizationEngine.bypassParticleCull = false;
        }
    }

    private static int mixRgb(int a, int b, float t) {
        int r1 = (a >>> 16) & 0xFF, g1 = (a >>> 8) & 0xFF, b1 = a & 0xFF;
        int r2 = (b >>> 16) & 0xFF, g2 = (b >>> 8) & 0xFF, b2 = b & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(r1 + (r2 - r1) * t)));
        int g = Math.max(0, Math.min(255, Math.round(g1 + (g2 - g1) * t)));
        int bl = Math.max(0, Math.min(255, Math.round(b1 + (b2 - b1) * t)));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static void render3dCosmetic(MinecraftClient mc, int style, int argb, boolean firstPerson) {
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        double h = mc.player.getHeight();
        double yawRad = Math.toRadians(mc.player.getYaw());
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = Math.cos(yawRad);
        double rightZ = Math.sin(yawRad);
        double t = (System.currentTimeMillis() % 6000L) / 1000.0;
        double bob = Math.sin(t * 2.8) * 0.04;

        int tint = argb | 0xFF000000;
        OptimizationEngine.bypassParticleCull = true;
        try {
            switch (style) {
                case 1 -> { // Multi-tone celestial Halo + inner highlight + orbiting sparkle
                    double yOff = firstPerson ? (py + h + 0.28 + bob) : (py + h + 0.34 + bob);
                    double rad = firstPerson ? 0.35 : 0.32;
                    double ox = firstPerson ? px + fwdX * 0.05 : px;
                    double oz = firstPerson ? pz + fwdZ * 0.05 : pz;
                    int innerCore = mixRgb(tint, 0xFFFFF8DC, 0.45f);
                    for (int i = 0; i < 12; i++) {
                        double a = (i / 12.0) * Math.PI * 2.0 + t * 0.7;
                        addDust(mc, ox + Math.cos(a) * rad, yOff, oz + Math.sin(a) * rad, 0, 0, 0, tint, 0.74f);
                        if ((i & 1) == 0) {
                            addDust(mc, ox + Math.cos(a) * (rad * 0.80), yOff + 0.01, oz + Math.sin(a) * (rad * 0.80),
                                    0, 0, 0, innerCore, 0.56f);
                        }
                    }
                    double spAng = -t * 1.5;
                    addDust(mc, ox + Math.cos(spAng) * (rad + 0.08), yOff + 0.04, oz + Math.sin(spAng) * (rad + 0.08),
                            0, 0, 0, 0xFFFFFFFF, 0.55f);
                }
                case 2 -> { // Royal Crown
                    double yOff = py + h + 0.08;
                    int bandPrimary = mixRgb(0xFFF59E0B, tint, 0.38f);
                    int bandSecondary = mixRgb(0xFFD97706, tint, 0.38f);
                    int spireCol = mixRgb(0xFFFDE68A, tint, 0.32f);
                    int[] gems = {tint, 0xFF10B981, tint, 0xFF38BDF8};
                    for (int i = 0; i < 8; i++) {
                        double a = (i / 8.0) * Math.PI * 2.0;
                        double cx = px + Math.cos(a) * 0.29;
                        double cz = pz + Math.sin(a) * 0.29;
                        addDust(mc, cx, yOff, cz, 0, 0, 0, (i & 1) == 0 ? bandPrimary : bandSecondary, 0.68f);
                        if ((i & 1) == 0) {
                            addDust(mc, cx, yOff + 0.09, cz, 0, 0, 0, gems[(i / 2) % 4], 0.62f);
                            addDust(mc, cx, yOff + 0.18, cz, 0, 0, 0, spireCol, 0.60f);
                        }
                    }
                    addDust(mc, px, yOff + 0.03, pz, 0, 0, 0, mixRgb(0xFF7F1D1D, tint, 0.52f), 0.82f);
                }
                case 3 -> { // Dragon Wings
                    double backAnchor = firstPerson ? 0.44 : 0.22;
                    double bx = px - fwdX * backAnchor;
                    double bz = pz - fwdZ * backAnchor;
                    double by = py + h * 0.68;
                    double flap = Math.sin(t * 3.8) * 0.04;
                    int darkLeather = mixRgb(0xFF141722, tint, 0.48f);
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * (firstPerson ? 0.26 : 0.24);
                            double arch = Math.sin(k * 0.65) * 0.28 - (k * 0.04) + flap * k * 0.35;
                            double back = k * 0.09;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + arch + 0.07 + bob * 0.6,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, 0xFF1E2433, 0.76f);
                            addDust(mc,
                                    bx + rightX * (s * span * 0.94) - fwdX * (back + 0.03),
                                    by + arch - 0.12 + bob * 0.6,
                                    bz + rightZ * (s * span * 0.94) - fwdZ * (back + 0.03),
                                    0, 0, 0, tint, 0.78f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.88) - fwdX * (back + 0.06),
                                        by + arch - 0.29 + bob * 0.6,
                                        bz + rightZ * (s * span * 0.88) - fwdZ * (back + 0.06),
                                        0, 0, 0, darkLeather, 0.72f);
                            }
                        }
                    }
                }
                case 4 -> { // Angel Wings
                    double backAnchor = firstPerson ? 0.44 : 0.22;
                    double bx = px - fwdX * backAnchor;
                    double bz = pz - fwdZ * backAnchor;
                    double by = py + h * 0.70;
                    double flap = Math.sin(t * 3.4) * 0.045;
                    int ridgeCol = mixRgb(0xFFFFFFFF, tint, 0.35f);
                    int midCol = mixRgb(0xFFF1F5F9, tint, 0.72f);
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * (firstPerson ? 0.25 : 0.23);
                            double lift = k * 0.11 + flap * k * 0.35;
                            double back = k * 0.08;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + lift + 0.06 + bob,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, ridgeCol, 0.82f);
                            addDust(mc,
                                    bx + rightX * (s * span * 0.90) - fwdX * (back + 0.03),
                                    by + lift - 0.12 + bob,
                                    bz + rightZ * (s * span * 0.90) - fwdZ * (back + 0.03),
                                    0, 0, 0, midCol, 0.74f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.82) - fwdX * (back + 0.05),
                                        by + lift - 0.28 + bob,
                                        bz + rightZ * (s * span * 0.82) - fwdZ * (back + 0.05),
                                        0, 0, 0, tint, 0.70f);
                            }
                        }
                    }
                }
                case 5 -> { // Shoulder Companion
                    double fwdAmt = firstPerson ? 0.22 : -0.06;
                    double rightAmt = firstPerson ? 0.56 : 0.45;
                    double sx = px + rightX * rightAmt + fwdX * fwdAmt;
                    double sy = py + h * (firstPerson ? 0.74 : 0.79) + bob * 1.6;
                    double sz = pz + rightZ * rightAmt + fwdZ * fwdAmt;
                    addDust(mc, sx, sy, sz, 0, 0, 0, tint, 0.95f);
                    addDust(mc, sx, sy - 0.12, sz, 0, 0, 0, mixRgb(tint, 0xFF0F172A, 0.45f), 0.70f);
                    addDust(mc, sx + fwdX * 0.09 + rightX * 0.05, sy + 0.03, sz + fwdZ * 0.09 + rightZ * 0.05, 0, 0, 0, 0xFFE0F2FE, 0.42f);
                    addDust(mc, sx + fwdX * 0.09 - rightX * 0.05, sy + 0.03, sz + fwdZ * 0.09 - rightZ * 0.05, 0, 0, 0, 0xFFE0F2FE, 0.42f);
                    addDust(mc, sx + rightX * 0.13 - fwdX * 0.06, sy + 0.07, sz + rightZ * 0.13 - fwdZ * 0.06, 0, 0, 0, mixRgb(0xFFFFFFFF, tint, 0.35f), 0.54f);
                    addDust(mc, sx - rightX * 0.13 - fwdX * 0.06, sy + 0.07, sz - rightZ * 0.13 - fwdZ * 0.06, 0, 0, 0, mixRgb(0xFFFFFFFF, tint, 0.35f), 0.54f);
                }
                case 6 -> { // Festive Santa Hat
                    double yOff = firstPerson ? (py + h + 0.18) : (py + h + 0.08);
                    double rad = firstPerson ? 0.34 : 0.30;
                    for (int i = 0; i < 8; i++) {
                        double a = (i / 8.0) * Math.PI * 2.0;
                        addDust(mc, px + Math.cos(a) * rad, yOff, pz + Math.sin(a) * rad, 0, 0, 0, 0xFFF8FAFC, 0.56f);
                    }
                    double pomBob = Math.sin(t * 3.0) * 0.03;
                    addDust(mc, px + rightX * 0.18 + fwdX * 0.24, yOff + 0.22 + pomBob, pz + rightZ * 0.18 + fwdZ * 0.24,
                            0, 0, 0, 0xFFDC2626, 0.60f);
                    addDust(mc, px + rightX * 0.26 + fwdX * 0.30, yOff + 0.10 + pomBob, pz + rightZ * 0.26 + fwdZ * 0.30,
                            0, 0, 0, 0xFFFFFFFF, 0.64f);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            OptimizationEngine.bypassParticleCull = false;
        }
    }

    private static void spawnDirect(MinecraftClient mc, ParticleEffect effect,
                                    double x, double y, double z, double vx, double vy, double vz) {
        if (mc.particleManager != null) {
            mc.particleManager.addParticle(effect, x, y, z, vx, vy, vz);
        } else if (mc.world != null) {
            mc.world.addParticle(effect, x, y, z, vx, vy, vz);
        }
    }

    private static void addDust(MinecraftClient mc, double x, double y, double z,
                                double vx, double vy, double vz, int argb, float scale) {
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        spawnDirect(mc, new DustParticleEffect(new Vector3f(r, g, b), scale), x, y, z, vx, vy, vz);
    }

    private static void applyHitOverlay(MinecraftClient mc, int argb) {
        try {
            Object ov = mc.gameRenderer.getOverlayTexture();
            if (ov == null) return;
            for (Field f : ov.getClass().getDeclaredFields()) {
                if (NativeImageBackedTexture.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    NativeImageBackedTexture tex = (NativeImageBackedTexture) f.get(ov);
                    if (tex != null && tex.getImage() != null) {
                        NativeImage img = tex.getImage();
                        int a = (argb >>> 24) & 0xFF;
                        int r = (argb >>> 16) & 0xFF;
                        int g = (argb >>> 8) & 0xFF;
                        int b = argb & 0xFF;
                        int abgr = (a << 24) | (b << 16) | (g << 8) | r;
                        for (int y = 0; y < 8; y++) {
                            for (int x = 0; x < 16; x++) {
                                img.setColor(x, y, abgr);
                            }
                        }
                        tex.upload();
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void uploadGlintTextures(boolean enabled, int rgb) {
        try {
            BufferedImage img = enabled
                    ? GlintTextureGenerator.buildGlintTexture(rgb)
                    : GlintTextureGenerator.buildVanillaGlintTexture();
            VersionTextureBackend.uploadBuffered(img, "minecraft", "textures/misc/enchanted_glint_entity.png");
            VersionTextureBackend.uploadBuffered(img, "minecraft", "textures/misc/enchanted_glint_item.png");
            VersionTextureBackend.uploadBuffered(img, "minecraft", "textures/misc/enchanted_item_glint.png");
        } catch (Throwable ignored) {
        }
    }
}
