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
        int step = 1;
        final int maxSteps = 14;

        ActiveFx(double x, double y, double z, int mode, boolean isPop) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.mode = mode;
            this.isPop = isPop;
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
        emitFxStep(mc, x, y, z, mode, isPop, 0, 14);
        synchronized (ACTIVE_FX) {
            if (ACTIVE_FX.size() >= 16) ACTIVE_FX.remove(0);
            ACTIVE_FX.add(new ActiveFx(x, y, z, mode, isPop));
        }
    }

    private static void tickActiveFx(MinecraftClient mc) {
        synchronized (ACTIVE_FX) {
            if (ACTIVE_FX.isEmpty()) return;
            Iterator<ActiveFx> it = ACTIVE_FX.iterator();
            while (it.hasNext()) {
                ActiveFx fx = it.next();
                emitFxStep(mc, fx.x, fx.y, fx.z, fx.mode, fx.isPop, fx.step, fx.maxSteps);
                fx.step++;
                if (fx.step >= fx.maxSteps) {
                    it.remove();
                }
            }
        }
    }

    private static void emitFxStep(MinecraftClient mc, double x, double y, double z, int mode, boolean isPop,
                                   int step, int maxSteps) {
        OptimizationEngine.bypassParticleCull = true;
        try {
            double progress = step / (double) Math.max(1, maxSteps - 1);
            switch (mode) {
                case 1 -> { // Lightning Strike: tall jagged sky bolt + ground shockwave ring
                    int tint = isPop ? 0xFFFBBF24 : 0xFF38BDF8;
                    if (step < 8) {
                        for (int k = 0; k < 4; k++) {
                            double height = (step * 0.72) + k * 0.24;
                            double jx = Math.sin((step * 4 + k) * 1.9) * 0.22;
                            double jz = Math.cos((step * 4 + k) * 2.3) * 0.22;
                            addDust(mc, x + jx, y + 0.2 + height, z + jz, 0, 0.01, 0,
                                    (k % 2 == 0) ? 0xFFFFFFFF : tint, 1.35f);
                            spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, x + jx, y + 0.2 + height, z + jz, 0.0, 0.03, 0.0);
                        }
                    }
                    double ringR = 0.4 + progress * 2.2;
                    for (int a = 0; a < 8; a++) {
                        double ang = (a / 8.0) * Math.PI * 2.0 + step * 0.25;
                        double rx = x + Math.cos(ang) * ringR;
                        double rz = z + Math.sin(ang) * ringR;
                        addDust(mc, rx, y + 0.18, rz, Math.cos(ang) * 0.04, 0.02, Math.sin(ang) * 0.04, tint, 1.05f);
                        if ((a & 1) == 0) {
                            spawnDirect(mc, ParticleTypes.ELECTRIC_SPARK, rx, y + 0.22, rz, 0, 0.05, 0);
                        }
                    }
                    if (step == 0) {
                        spawnDirect(mc, ParticleTypes.END_ROD, x, y + 1.1, z, 0, 0.08, 0);
                    }
                }
                case 2 -> { // Firework Burst: layered expanding spherical shell
                    int tint = isPop ? 0xFFF59E0B : ConfigManager.proCosmeticColor();
                    int core = mixRgb(tint, 0xFFFFFFFF, 0.45f);
                    if (step < 5) {
                        double rad = 0.25 + step * 0.36;
                        for (int i = 0; i < 12; i++) {
                            double phi = (i / 12.0) * Math.PI * 2.0 + step * 0.4;
                            double elev = ((i % 4) - 1.5) * 0.42;
                            double vx = Math.cos(phi) * 0.18;
                            double vy = 0.08 + elev * 0.14;
                            double vz = Math.sin(phi) * 0.18;
                            double px = x + Math.cos(phi) * rad;
                            double py = y + 1.05 + elev * rad * 0.65;
                            double pz = z + Math.sin(phi) * rad;
                            spawnDirect(mc, ParticleTypes.FIREWORK, px, py, pz, vx, vy, vz);
                            addDust(mc, px, py, pz, vx * 0.3, vy * 0.3, vz * 0.3, (i & 1) == 0 ? tint : core, 1.25f);
                        }
                    } else if ((step & 1) == 0) {
                        double rad = 1.4 + progress * 0.8;
                        for (int i = 0; i < 6; i++) {
                            double phi = (i / 6.0) * Math.PI * 2.0 + step * 0.6;
                            spawnDirect(mc, ParticleTypes.END_ROD,
                                    x + Math.cos(phi) * rad, y + 1.2 + (i % 3) * 0.25, z + Math.sin(phi) * rad,
                                    0, -0.02, 0);
                        }
                    }
                }
                case 3 -> { // Ember Vortex: rising twin spiral helix
                    double baseAng = step * 0.78;
                    for (int arm = 0; arm < 2; arm++) {
                        double ang = baseAng + arm * Math.PI;
                        double rad = 0.35 + Math.sin(progress * Math.PI) * 0.65;
                        double py = y + 0.15 + progress * 2.4;
                        double px = x + Math.cos(ang) * rad;
                        double pz = z + Math.sin(ang) * rad;
                        spawnDirect(mc, ParticleTypes.FLAME, px, py, pz, 0.0, 0.05, 0.0);
                        addDust(mc, px, py, pz, 0, 0.04, 0, arm == 0 ? 0xFFFF6B35 : 0xFFFBBF24, 1.15f);
                    }
                }
                case 4 -> { // Chroma Confetti: full-spectrum swirling shower
                    long base = System.currentTimeMillis();
                    for (int i = 0; i < 6; i++) {
                        double ang = (i / 6.0) * Math.PI * 2.0 + step * 0.55;
                        double rad = 0.28 + progress * 1.15;
                        int col = Color.HSBtoRGB(((base % 2500L) / 2500.0f + i / 6.0f + (float) progress * 0.4f) % 1.0f, 0.94f, 1.0f);
                        addDust(mc,
                                x + Math.cos(ang) * rad,
                                y + 0.85 + Math.sin(progress * Math.PI) * 1.5 + (i % 2) * 0.18,
                                z + Math.sin(ang) * rad,
                                Math.cos(ang) * 0.06, 0.08, Math.sin(ang) * 0.06,
                                col, 1.25f);
                        if (step < 5 && i == 0) {
                            spawnDirect(mc, ParticleTypes.END_ROD, x, y + 1.4, z, 0, 0.09, 0);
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
