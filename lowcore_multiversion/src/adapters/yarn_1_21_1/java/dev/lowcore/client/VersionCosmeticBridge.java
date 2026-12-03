package dev.lowcore.client;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.OptimizationEngine;
import dev.lowcore.cosmetic.GlintTextureGenerator;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import org.joml.Vector3f;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;

public final class VersionCosmeticBridge {
    private static int lastHitAppliedArgb = Integer.MIN_VALUE;
    private static int lastGlintAppliedRgb = Integer.MIN_VALUE;
    private static boolean lastGlintAppliedState = false;
    private static long lastGlintUploadMs = 0L;
    private static int cosmeticTick = 0;

    private VersionCosmeticBridge() {
    }

    public static void tick(MinecraftClient mc) {
        if (mc == null) return;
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

        // 3. F5 3D Particle Cosmetics (PRO ONLY, third-person only)
        if (!isPro || mc.player == null || mc.world == null) return;
        int style3d = ConfigManager.proCosmetic3d();
        if (style3d <= 0 || mc.options == null || mc.options.getPerspective().isFirstPerson()) return;
        cosmeticTick++;
        if ((cosmeticTick & 1) != 0) return; // 10 Hz crisp refresh, zero particle bloat
        render3dCosmetic(mc, style3d, ConfigManager.proCosmeticColor());
    }

    public static void spawnKillOrPopFx(MinecraftClient mc, double x, double y, double z, int mode, boolean isPop) {
        if (mc == null || mc.world == null || mode <= 0 || !LauncherGuard.isPremium()) return;
        OptimizationEngine.bypassParticleCull = true;
        try {
            switch (mode) {
                case 1 -> { // Lightning Strike
                    int tint = isPop ? 0xFFFBBF24 : 0xFF38BDF8;
                    for (int i = 0; i < 14; i++) {
                        double yy = y + 0.15 + i * 0.36;
                        double jx = Math.sin(i * 1.9) * 0.16;
                        double jz = Math.cos(i * 2.1) * 0.16;
                        addDust(mc, x + jx, yy, z + jz, 0, 0.02, 0, (i % 3 == 0) ? 0xFFFFFFFF : tint, 1.15f);
                        if ((i & 1) == 0) {
                            mc.world.addParticle(ParticleTypes.ELECTRIC_SPARK, x + jx, yy, z + jz, 0.0, 0.04, 0.0);
                        }
                    }
                    for (int a = 0; a < 10; a++) {
                        double ang = (a / 10.0) * Math.PI * 2.0;
                        mc.world.addParticle(ParticleTypes.ELECTRIC_SPARK,
                                x + Math.cos(ang) * 0.45, y + 0.1, z + Math.sin(ang) * 0.45,
                                Math.cos(ang) * 0.25, 0.06, Math.sin(ang) * 0.25);
                    }
                }
                case 2 -> { // Firework Burst
                    int tint = isPop ? 0xFFF59E0B : ConfigManager.proCosmeticColor();
                    for (int i = 0; i < 18; i++) {
                        double phi = (i / 18.0) * Math.PI * 2.0;
                        double elev = ((i % 5) - 2) * 0.35;
                        double vx = Math.cos(phi) * 0.22;
                        double vy = 0.12 + elev * 0.18;
                        double vz = Math.sin(phi) * 0.22;
                        mc.world.addParticle(ParticleTypes.FIREWORK, x, y + 1.0, z, vx, vy, vz);
                        if ((i & 1) == 0) {
                            addDust(mc, x, y + 1.0, z, vx * 0.5, vy * 0.5, vz * 0.5, tint, 1.1f);
                        }
                    }
                }
                case 3 -> { // Ember Vortex
                    for (int i = 0; i < 16; i++) {
                        double ang = i * 0.72;
                        double rad = 0.25 + (i / 16.0) * 0.75;
                        double px = x + Math.cos(ang) * rad;
                        double py = y + 0.15 + i * 0.11;
                        double pz = z + Math.sin(ang) * rad;
                        mc.world.addParticle(ParticleTypes.FLAME, px, py, pz, 0.0, 0.04, 0.0);
                        addDust(mc, px, py, pz, 0, 0.03, 0, 0xFFFF6B35, 0.95f);
                    }
                }
                case 4 -> { // Chroma Confetti
                    long base = System.currentTimeMillis();
                    for (int i = 0; i < 18; i++) {
                        double ang = (i / 18.0) * Math.PI * 2.0;
                        int col = Color.HSBtoRGB(((base % 3000L) / 3000.0f + i / 18.0f) % 1.0f, 0.92f, 1.0f);
                        addDust(mc,
                                x + Math.cos(ang) * 0.35,
                                y + 1.15 + (i % 4) * 0.18,
                                z + Math.sin(ang) * 0.35,
                                Math.cos(ang) * 0.14, 0.12 + (i % 3) * 0.05, Math.sin(ang) * 0.14,
                                col, 1.05f);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            OptimizationEngine.bypassParticleCull = false;
        }
    }

    private static void render3dCosmetic(MinecraftClient mc, int style, int argb) {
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
        double bob = Math.sin(t * 2.6) * 0.04;

        OptimizationEngine.bypassParticleCull = true;
        try {
            switch (style) {
                case 1 -> { // Halo
                    for (int i = 0; i < 8; i++) {
                        double a = (i / 8.0) * Math.PI * 2.0 + t * 0.8;
                        addDust(mc, px + Math.cos(a) * 0.30, py + h + 0.34 + bob, pz + Math.sin(a) * 0.30,
                                0, 0, 0, argb, 0.65f);
                    }
                }
                case 2 -> { // Royal Crown
                    for (int i = 0; i < 8; i++) {
                        double a = (i / 8.0) * Math.PI * 2.0;
                        double cx = px + Math.cos(a) * 0.27;
                        double cz = pz + Math.sin(a) * 0.27;
                        addDust(mc, cx, py + h + 0.06, cz, 0, 0, 0, argb, 0.6f);
                        if ((i & 1) == 0) {
                            addDust(mc, cx, py + h + 0.20, cz, 0, 0, 0, 0xFFFFE566, 0.72f);
                        }
                    }
                }
                case 3 -> { // Dragon Wings
                    double bx = px - fwdX * 0.24;
                    double bz = pz - fwdZ * 0.24;
                    double by = py + h * 0.68;
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * 0.22;
                            double arch = Math.sin(k * 0.65) * 0.26 - (k * 0.04);
                            double back = k * 0.08;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + arch + bob * 0.6,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, argb, 0.76f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.92) - fwdX * (back + 0.06),
                                        by + arch - 0.24 + bob * 0.6,
                                        bz + rightZ * (s * span * 0.92) - fwdZ * (back + 0.06),
                                        0, 0, 0, 0xFF1F2430, 0.68f);
                            }
                        }
                    }
                }
                case 4 -> { // Angel Wings
                    double bx = px - fwdX * 0.24;
                    double bz = pz - fwdZ * 0.24;
                    double by = py + h * 0.70;
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * 0.21;
                            double lift = k * 0.10;
                            double back = k * 0.07;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + lift + bob,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, 0xFFF8FAFC, 0.78f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.85) - fwdX * (back + 0.04),
                                        by + lift - 0.22 + bob,
                                        bz + rightZ * (s * span * 0.85) - fwdZ * (back + 0.04),
                                        0, 0, 0, argb, 0.68f);
                            }
                        }
                    }
                }
                case 5 -> { // Shoulder Companion
                    double sx = px + rightX * 0.44 - fwdX * 0.08;
                    double sy = py + h * 0.76 + bob * 1.6;
                    double sz = pz + rightZ * 0.44 - fwdZ * 0.08;
                    addDust(mc, sx, sy, sz, 0, 0, 0, argb, 1.0f);
                    addDust(mc, sx + rightX * 0.11, sy + 0.08, sz + rightZ * 0.11, 0, 0, 0, 0xFFFFFFFF, 0.55f);
                    addDust(mc, sx - rightX * 0.11, sy + 0.08, sz - rightZ * 0.11, 0, 0, 0, 0xFFFFFFFF, 0.55f);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            OptimizationEngine.bypassParticleCull = false;
        }
    }

    private static void addDust(MinecraftClient mc, double x, double y, double z,
                                double vx, double vy, double vz, int argb, float scale) {
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        mc.world.addParticle(new DustParticleEffect(new Vector3f(r, g, b), scale), x, y, z, vx, vy, vz);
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
