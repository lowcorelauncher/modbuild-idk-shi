package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;

/**
 * Generates ultra-fast 64x64 Enchant Glint and 16x16 Entity Hurt Overlay textures
 * for PRO In-Game Cosmetics Studio without requiring resource reloads.
 */
public final class GlintTextureGenerator {
    private static final int VANILLA_GLINT_RGB = 0x9844E8;
    private static final int VANILLA_HURT_ARGB = 0xB2FF0000;

    private GlintTextureGenerator() {
    }

    public static BufferedImage buildVanillaGlintTexture() {
        return buildGlintTexture(VANILLA_GLINT_RGB);
    }

    public static BufferedImage buildGlintTexture(int argbOrRgb) {
        int rBase = (argbOrRgb >>> 16) & 0xFF;
        int gBase = (argbOrRgb >>> 8) & 0xFF;
        int bBase = argbOrRgb & 0xFF;

        final int size = 64;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = new int[size * size];

        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // Tileable diagonal shimmer bands
                double phaseA = ((x + y * 1.0) % 16.0) / 16.0;
                double bandA = Math.max(0.0, 1.0 - Math.abs(phaseA - 0.5) * 4.2);

                double phaseB = ((x * 2 + y * 3) % 32.0) / 32.0;
                double bandB = Math.max(0.0, 1.0 - Math.abs(phaseB - 0.5) * 3.2) * 0.65;

                double intensity = Math.min(1.0, bandA * 0.85 + bandB * 0.55 + 0.14);
                int r = clampByte((int) Math.round(rBase * intensity + bandA * 60.0));
                int g = clampByte((int) Math.round(gBase * intensity + bandA * 60.0));
                int b = clampByte((int) Math.round(bBase * intensity + bandA * 60.0));
                int a = clampByte((int) Math.round(90.0 + intensity * 165.0));
                pixels[y * size + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        img.setRGB(0, 0, size, size, pixels, 0, size);
        return img;
    }

    /**
     * Normalized ARGB hurt flash color matching Minecraft's OverlayTexture shader mix(overlay, tex, alpha).
     * When user supplies full-opaque RGB (alpha >= 0xF0), maps alpha to 0x9E (~38% flash tint) so hits remain crisp and readable.
     */
    public static int normalizeHitArgb(boolean enabled, int customArgb) {
        if (!enabled) return VANILLA_HURT_ARGB;
        int a = (customArgb >>> 24) & 0xFF;
        if (a == 0 || a >= 0xF0) {
            a = 0x9E;
        }
        a = Math.max(0x40, Math.min(0xD8, a));
        return (a << 24) | (customArgb & 0x00FFFFFF);
    }

    public static int vanillaHurtArgb() {
        return VANILLA_HURT_ARGB;
    }

    /** Builds the 16x16 OverlayTexture (rows 0..7 = hit flash color, rows 8..15 = vanilla white flash gradient). */
    public static BufferedImage buildOverlayTexture(int normalizedHurtArgb) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if (y < 8) {
                    img.setRGB(x, y, normalizedHurtArgb);
                } else {
                    int k = (int) ((1.0f - (float) x / 15.0f * 0.75f) * 255.0f);
                    img.setRGB(x, y, (k << 24) | 0x00FFFFFF);
                }
            }
        }
        return img;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
