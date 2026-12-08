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
    private static int refreshTick = 0;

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

        // 3. F5 3D Particle Cosmetics (PRO ONLY, third-person only)
        if (!isPro || mc.player == null || mc.world == null) return;
        refreshTick++;
        if ((refreshTick % 100) == 0) {
            if (wantHit) lastHitAppliedArgb = Integer.MIN_VALUE;
            if (wantGlint && !ConfigManager.isProGlintChroma()) {
                lastGlintAppliedRgb = Integer.MIN_VALUE;
                lastGlintAppliedState = false;
            }
        }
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

    private static int mixRgb(int a, int b, float t) {
        int r1 = (a >>> 16) & 0xFF, g1 = (a >>> 8) & 0xFF, b1 = a & 0xFF;
        int r2 = (b >>> 16) & 0xFF, g2 = (b >>> 8) & 0xFF, b2 = b & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(r1 + (r2 - r1) * t)));
        int g = Math.max(0, Math.min(255, Math.round(g1 + (g2 - g1) * t)));
        int bl = Math.max(0, Math.min(255, Math.round(b1 + (b2 - b1) * t)));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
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

        int tint = argb | 0xFF000000;
        OptimizationEngine.bypassParticleCull = true;
        try {
            switch (style) {
                case 1 -> { // Multi-tone celestial Halo with inner highlight core + orbiting sparkles
                    int innerCore = mixRgb(tint, 0xFFFFF8DC, 0.45f);
                    for (int i = 0; i < 10; i++) {
                        double a = (i / 10.0) * Math.PI * 2.0 + t * 0.7;
                        addDust(mc, px + Math.cos(a) * 0.31, py + h + 0.34 + bob, pz + Math.sin(a) * 0.31,
                                0, 0, 0, tint, 0.64f);
                        if ((i & 1) == 0) {
                            addDust(mc, px + Math.cos(a) * 0.25, py + h + 0.35 + bob, pz + Math.sin(a) * 0.25,
                                    0, 0, 0, innerCore, 0.50f);
                        }
                    }
                    double spAng = -t * 1.4;
                    addDust(mc, px + Math.cos(spAng) * 0.40, py + h + 0.38 + bob, pz + Math.sin(spAng) * 0.40,
                            0, 0, 0, 0xFFFFFFFF, 0.48f);
                }
                case 2 -> { // Royal Crown: brushed gold + accent band, jewels, crimson/accent velvet & spires
                    int bandPrimary = mixRgb(0xFFF59E0B, tint, 0.38f);
                    int bandSecondary = mixRgb(0xFFD97706, tint, 0.38f);
                    int spireCol = mixRgb(0xFFFDE68A, tint, 0.32f);
                    int[] gems = {tint, 0xFF10B981, tint, 0xFF38BDF8};
                    for (int i = 0; i < 8; i++) {
                        double a = (i / 8.0) * Math.PI * 2.0;
                        double cx = px + Math.cos(a) * 0.28;
                        double cz = pz + Math.sin(a) * 0.28;
                        addDust(mc, cx, py + h + 0.06, cz, 0, 0, 0, (i & 1) == 0 ? bandPrimary : bandSecondary, 0.58f);
                        if ((i & 1) == 0) {
                            addDust(mc, cx, py + h + 0.14, cz, 0, 0, 0, gems[(i / 2) % 4], 0.54f);
                            addDust(mc, cx, py + h + 0.23, cz, 0, 0, 0, spireCol, 0.54f);
                        }
                    }
                    addDust(mc, px, py + h + 0.09, pz, 0, 0, 0, mixRgb(0xFF7F1D1D, tint, 0.52f), 0.76f);
                }
                case 3 -> { // Dragon Wings: charcoal/obsidian bone arm + richly tinted membrane
                    double bx = px - fwdX * 0.24;
                    double bz = pz - fwdZ * 0.24;
                    double by = py + h * 0.68;
                    int darkLeather = mixRgb(0xFF141722, tint, 0.48f);
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * 0.23;
                            double arch = Math.sin(k * 0.65) * 0.26 - (k * 0.04);
                            double back = k * 0.09;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + arch + 0.06 + bob * 0.6,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, 0xFF1E2433, 0.66f);
                            addDust(mc,
                                    bx + rightX * (s * span * 0.94) - fwdX * (back + 0.03),
                                    by + arch - 0.12 + bob * 0.6,
                                    bz + rightZ * (s * span * 0.94) - fwdZ * (back + 0.03),
                                    0, 0, 0, tint, 0.66f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.88) - fwdX * (back + 0.06),
                                        by + arch - 0.29 + bob * 0.6,
                                        bz + rightZ * (s * span * 0.88) - fwdZ * (back + 0.06),
                                        0, 0, 0, darkLeather, 0.64f);
                            }
                        }
                    }
                }
                case 4 -> { // Angel Wings: luminous pearl ridge + strongly tinted coverts + full-color flight tips
                    double bx = px - fwdX * 0.24;
                    double bz = pz - fwdZ * 0.24;
                    double by = py + h * 0.70;
                    int ridgeCol = mixRgb(0xFFFFFFFF, tint, 0.35f);
                    int midCol = mixRgb(0xFFF1F5F9, tint, 0.72f);
                    for (int s = -1; s <= 1; s += 2) {
                        for (int k = 1; k <= 4; k++) {
                            double span = k * 0.22;
                            double lift = k * 0.10;
                            double back = k * 0.08;
                            addDust(mc,
                                    bx + rightX * (s * span) - fwdX * back,
                                    by + lift + 0.05 + bob,
                                    bz + rightZ * (s * span) - fwdZ * back,
                                    0, 0, 0, ridgeCol, 0.72f);
                            addDust(mc,
                                    bx + rightX * (s * span * 0.90) - fwdX * (back + 0.03),
                                    by + lift - 0.12 + bob,
                                    bz + rightZ * (s * span * 0.90) - fwdZ * (back + 0.03),
                                    0, 0, 0, midCol, 0.64f);
                            if (k >= 2) {
                                addDust(mc,
                                        bx + rightX * (s * span * 0.82) - fwdX * (back + 0.05),
                                        by + lift - 0.28 + bob,
                                        bz + rightZ * (s * span * 0.82) - fwdZ * (back + 0.05),
                                        0, 0, 0, tint, 0.62f);
                            }
                        }
                    }
                }
                case 5 -> { // Shoulder Companion: shaded voxel body + bright eyes + flapping wings
                    double sx = px + rightX * 0.44 - fwdX * 0.06;
                    double sy = py + h * 0.78 + bob * 1.6;
                    double sz = pz + rightZ * 0.44 - fwdZ * 0.06;
                    addDust(mc, sx, sy, sz, 0, 0, 0, tint, 0.88f);
                    addDust(mc, sx, sy - 0.12, sz, 0, 0, 0, mixRgb(tint, 0xFF0F172A, 0.45f), 0.64f);
                    addDust(mc, sx + fwdX * 0.09 + rightX * 0.05, sy + 0.03, sz + fwdZ * 0.09 + rightZ * 0.05, 0, 0, 0, 0xFFE0F2FE, 0.36f);
                    addDust(mc, sx + fwdX * 0.09 - rightX * 0.05, sy + 0.03, sz + fwdZ * 0.09 - rightZ * 0.05, 0, 0, 0, 0xFFE0F2FE, 0.36f);
                    addDust(mc, sx + rightX * 0.13 - fwdX * 0.06, sy + 0.07, sz + rightZ * 0.13 - fwdZ * 0.06, 0, 0, 0, mixRgb(0xFFFFFFFF, tint, 0.35f), 0.48f);
                    addDust(mc, sx - rightX * 0.13 - fwdX * 0.06, sy + 0.07, sz - rightZ * 0.13 - fwdZ * 0.06, 0, 0, 0, mixRgb(0xFFFFFFFF, tint, 0.35f), 0.48f);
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
