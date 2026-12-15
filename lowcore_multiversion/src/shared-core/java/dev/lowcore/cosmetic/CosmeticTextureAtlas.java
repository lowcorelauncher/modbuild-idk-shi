package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generates and caches a 64x64 procedural pixel-art texture atlas for all LowCore PRO 3D cosmetics,
 * matching the launcher's 3D Wardrobe viewport textures pixel-for-pixel.
 */
public final class CosmeticTextureAtlas {
    public static final int ATLAS_SIZE = 64;

    public static final float[] UV_CROWN_BAND   = uv(0, 0, 16, 4);
    public static final float[] UV_CROWN_SPIRE  = uv(16, 0, 3, 4);
    public static final float[] UV_CROWN_VELVET = uv(20, 0, 8, 8);
    public static final float[] UV_DRAGON_BONE  = uv(28, 0, 8, 4);
    public static final float[] UV_HALO_SEG     = uv(36, 0, 8, 4);
    public static final float[] UV_HALO_SPARK   = uv(44, 0, 5, 5);
    public static final float[] UV_COMP_BODY    = uv(50, 0, 6, 6);
    public static final float[] UV_COMP_FACE    = uv(0, 8, 8, 8);
    public static final float[] UV_COMP_SIDE    = uv(8, 8, 8, 8);
    public static final float[] UV_COMP_WING    = uv(16, 8, 8, 8);
    public static final float[] UV_ANGEL_COV    = uv(32, 8, 16, 14);
    public static final float[] UV_DRAGON_MEM   = uv(0, 24, 24, 24);
    public static final float[] UV_ANGEL_PRIM   = uv(24, 24, 24, 24);
    public static final float[] UV_SANTA_FUR    = uv(48, 8, 8, 8);
    public static final float[] UV_SANTA_RED    = uv(56, 8, 8, 8);
    public static final float[] UV_SANTA_POM    = uv(48, 16, 6, 6);

    private static final Map<Integer, BufferedImage> ATLAS_CACHE = new ConcurrentHashMap<>();

    private CosmeticTextureAtlas() {
    }

    private static float[] uv(int x, int y, int w, int h) {
        float s = ATLAS_SIZE;
        return new float[]{x / s, y / s, (x + w) / s, (y + h) / s};
    }

    public static BufferedImage getAtlas(int accentRgb) {
        int key = accentRgb & 0x00FFFFFF;
        return ATLAS_CACHE.computeIfAbsent(key, CosmeticTextureAtlas::buildAtlas);
    }

    private static BufferedImage buildAtlas(int rgbKey) {
        if (ATLAS_CACHE.size() > 24) {
            ATLAS_CACHE.clear();
        }
        BufferedImage img = new BufferedImage(ATLAS_SIZE, ATLAS_SIZE, BufferedImage.TYPE_INT_ARGB);

        int uc = 0xFF000000 | rgbKey;
        int ucBright = mix(uc, 0xFFFFFFFF, 0.45f, 255);
        int ucDark = mix(uc, 0xFF0A0F1A, 0.50f, 255);
        int ucDeep = mix(uc, 0xFF05070D, 0.72f, 255);

        // 1) Royal Crown (band 16x4 at 0,0; spire 3x4 at 16,0; velvet 8x8 at 20,0)
        int goldOutline = 0xFF743E0C;
        int goldDark    = 0xFFAC660E;
        int goldMid     = 0xFFEAA81C;
        int goldHi      = 0xFFFDE066;
        int goldSpec    = 0xFFFFF8C8;
        int[] gemBase = {0xFFEF4444, 0xFF10B981, 0xFF38BDF8, mix(uc, ucBright, 0.35f, 255)};
        int[] gemHi   = {0xFFFCA5A5, 0xFFA7F3D0, 0xFFBAE6FD, mix(ucBright, 0xFFFFFFFF, 0.45f, 255)};

        for (int x = 0; x < 16; x++) {
            put(img, x, 0, (x % 4 == 1 || x % 4 == 2) ? goldHi : goldMid);
            put(img, x, 1, (x == 7 || x == 8) ? goldSpec : ((x + 1) % 3 != 0 ? goldMid : goldHi));
            put(img, x, 2, (x % 2 == 0) ? goldDark : goldMid);
            put(img, x, 3, (x % 4 == 0 || x % 4 == 3) ? goldOutline : goldDark);
        }
        int[] gxPts = {2, 6, 9, 13};
        for (int i = 0; i < gxPts.length; i++) {
            int gx = gxPts[i];
            int gi = (gx == 6 || gx == 9) ? 3 : (i % 3);
            put(img, gx, 1, gemHi[gi]);
            put(img, gx, 2, gemBase[gi]);
        }

        for (int yy = 0; yy < 4; yy++) {
            for (int xx = 0; xx < 3; xx++) {
                if (yy == 0 && xx != 1) continue;
                int c;
                if (yy == 0) c = goldSpec;
                else if (yy == 1 && xx == 1) c = mix(uc, 0xFFFFFFFF, 0.28f, 255);
                else if (xx == 1) c = goldHi;
                else c = (yy == 3) ? goldDark : goldMid;
                put(img, 16 + xx, yy, c);
            }
        }

        int vDark = mix(0xFF4C0519, ucDeep, 0.45f, 255);
        int vMid  = mix(0xFF7F0F2D, ucDark, 0.45f, 255);
        int vHi   = mix(0xFFA81C42, uc, 0.40f, 255);
        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                int c;
                if (xx == 0 || xx == 7 || yy == 0 || yy == 7) {
                    c = ((xx + yy) % 2 == 0) ? goldMid : goldHi;
                } else if (xx >= 2 && xx <= 5 && yy >= 2 && yy <= 5) {
                    c = ((xx + yy) % 2 != 0) ? vHi : vMid;
                } else {
                    c = ((xx + yy) % 2 != 0) ? vDark : vMid;
                }
                put(img, 20 + xx, yy, c);
            }
        }

        // 2) Dragon Wing Obsidian Bone (8x4 at 28,0)
        for (int yy = 0; yy < 4; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                int c;
                if (yy == 0) c = (xx % 3 == 1) ? 0xFF444C66 : 0xFF30364A;
                else if (yy == 3) c = 0xFF0C0E14;
                else c = ((xx + yy) % 2 == 0) ? 0xFF1C202E : 0xFF141722;
                put(img, 28 + xx, yy, c);
            }
        }

        // 3) Halo Ring Segment (8x4 at 36,0) & Sparkle (5x5 at 44,0)
        for (int yy = 0; yy < 4; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                int c = (yy == 1 || yy == 2)
                        ? mix(0xFFFFFCE4, ucBright, (xx % 2 == 0) ? 0.35f : 0.20f, 250)
                        : mix(uc, ucDark, 0.25f, 235);
                put(img, 36 + xx, yy, c);
            }
        }
        for (int yy = 0; yy < 5; yy++) {
            for (int xx = 0; xx < 5; xx++) {
                int dist = Math.abs(xx - 2) + Math.abs(yy - 2);
                if (dist == 0) {
                    put(img, 44 + xx, yy, 0xFFFFFFFF);
                } else if (dist == 1) {
                    put(img, 44 + xx, yy, mix(ucBright, 0xFFFFFFFF, 0.55f, 230));
                } else if (dist == 2 && (xx == 2 || yy == 2)) {
                    put(img, 44 + xx, yy, mix(uc, ucBright, 0.30f, 150));
                }
            }
        }

        // 4) Shoulder Companion (body 6x6 at 50,0; face 8x8 at 0,8; side 8x8 at 8,8; wing 8x8 at 16,8)
        for (int yy = 0; yy < 6; yy++) {
            for (int xx = 0; xx < 6; xx++) {
                int c = ((xx == 2 || xx == 3) && yy >= 1 && yy <= 3)
                        ? mix(ucBright, 0xFFFFFFFF, 0.35f, 255)
                        : mix(uc, ucDark, yy > 3 ? 0.35f : 0.12f, 255);
                put(img, 50 + xx, yy, c);
            }
        }
        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                boolean rim = (xx == 0 || xx == 7 || yy == 0 || yy == 7);
                int c = rim
                        ? mix(ucDark, uc, 0.45f, 255)
                        : mix(uc, ucBright, Math.max(0.0f, 0.42f - yy * 0.06f), 255);
                put(img, xx, 8 + yy, c);
            }
        }
        int eyeSocket = 0xFF0F1420;
        int eyeGlow = 0xFFE0F8FF;
        int eyeWhite = 0xFFFFFFFF;
        for (int ex : new int[]{1, 5}) {
            put(img, ex, 8 + 3, eyeWhite);
            put(img, ex + 1, 8 + 3, eyeGlow);
            put(img, ex, 8 + 4, eyeGlow);
            put(img, ex + 1, 8 + 4, eyeSocket);
        }
        int blush = mix(ucBright, 0xFFFF91AF, 0.45f, 255);
        put(img, 1, 8 + 5, blush);
        put(img, 6, 8 + 5, blush);
        put(img, 3, 8 + 6, ucDeep);
        put(img, 4, 8 + 6, ucDeep);

        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                float t = ((xx + yy) % 2 == 0) ? (0.55f - yy * 0.04f) : (0.72f - yy * 0.04f);
                put(img, 8 + xx, 8 + yy, mix(ucDark, uc, t, 255));
            }
        }
        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                if (xx + yy < 2 || yy > 6 || (xx > 5 && yy > 4)) continue;
                put(img, 16 + xx, 8 + yy, mix(ucBright, 0xFFFFFFFF, 0.65f, yy < 5 ? 215 : 185));
            }
        }

        // 5) Angel Covert Plume (16x14 at 32,8)
        for (int yy = 0; yy < 14; yy++) {
            double ty = yy / 13.0;
            for (int xx = 0; xx < 16; xx++) {
                double stepCap = 0.92 - ((xx / 4) * 0.07);
                if (ty > stepCap) continue;
                int c;
                if (yy == 0) c = 0xFAFFFFFF;
                else if (ty > stepCap - 0.16) c = mix(0xFFD2E0F2, uc, 0.28f, 240);
                else if (xx % 4 == 3) c = 0xECB0C0D6;
                else c = 0xF6F8FBFF;
                put(img, 32 + xx, 8 + yy, c);
            }
        }

        // 6) Dragon Wing Veined Membrane (24x24 scalloped silhouette at 0,24)
        for (int yy = 0; yy < 24; yy++) {
            double ty = yy / 23.0;
            for (int xx = 0; xx < 24; xx++) {
                double tx = xx / 23.0;
                double scallop = 0.08 * Math.abs(Math.sin(tx * Math.PI * 2.5));
                if (ty > 0.94 - scallop - (1.0 - tx) * 0.14) continue;
                if (tx < 0.06 && ty > 0.72) continue;
                boolean rib1 = Math.abs(yy - (int) (xx * 0.48)) == 0;
                boolean rib2 = Math.abs(yy - (int) (xx * 0.88)) == 0;
                boolean rib3 = xx == 1 && yy < 18;
                boolean trim = ty > 0.87 - scallop - (1.0 - tx) * 0.14;
                double noise = ((xx * 17 + yy * 31) % 5) / 14.0;
                int c;
                if (trim) {
                    c = 0xF50A0B11;
                } else if (rib1 || rib2 || rib3) {
                    c = mix(uc, ucBright, Math.max(0.0f, (float) (0.75 - tx * 0.5)), 240);
                } else {
                    float baseMix = Math.max(0.0f, (float) (0.65 - ty * 0.70 - noise * 0.35));
                    c = mix(0xFF121520, ucDark, baseMix * 0.85f, 224);
                    if (baseMix > 0.25f) {
                        c = mix(0xFF161824, uc, (baseMix - 0.15f) * 0.65f, 228);
                    }
                }
                put(img, xx, 24 + yy, c);
            }
        }

        // 7) Angel Wing Primary Feather Sheet (24x24 at 24,24)
        for (int yy = 0; yy < 24; yy++) {
            double ty = yy / 23.0;
            for (int xx = 0; xx < 24; xx++) {
                double tx = xx / 23.0;
                int fIdx = xx / 4;
                double maxYf = 0.96 - (xx < 12 ? fIdx * 0.045 : (23 - xx) * 0.025);
                if (yy % 4 == 0 && ty > maxYf - 0.10) continue;
                if (ty > maxYf) continue;
                if (tx > 0.88 && ty > 0.55 - (tx - 0.88) * 2.4) continue;
                boolean quill = (xx % 4 == 1);
                boolean edgeShadow = (xx % 4 == 3) || (ty > maxYf - 0.08);
                boolean tipGlow = ty > maxYf - 0.18;
                int c;
                if (quill && yy < 18) c = 0xF8FFFFFF;
                else if (tipGlow) c = mix(0xFFE4EEFA, ucBright, 0.35f, 238);
                else if (edgeShadow) c = 0xEBA8B8D0;
                else c = ((xx + yy) % 2 == 0) ? 0xF4F1F6FC : 0xF2E2EAF6;
                put(img, 24 + xx, 24 + yy, c);
            }
        }

        // 8) Festive 3D Santa Hat Fur Brim (8x8 at 48,8), Velvet Cap (8x8 at 56,8) & Pom-Pom (6x6 at 48,16)
        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 8; xx++) {
                int noise = (xx * 7 + yy * 13) % 5;
                int fur;
                if (yy <= 1) fur = (noise != 0) ? 0xFFFFFFFF : 0xFFF1F5F9;
                else if (yy >= 6) fur = (xx % 2 == 0) ? 0xFFCBD5E1 : 0xFFE2E8F0;
                else fur = (noise > 1) ? 0xFFF8FAFC : 0xFFE5ECF4;
                put(img, 48 + xx, 8 + yy, fur);

                boolean stripe = ((xx + yy) % 4 == 0);
                int red;
                if (yy <= 1) red = stripe ? 0xFFEF4444 : 0xFFDC2626;
                else if (yy == 7) red = 0xFF991B1B;
                else red = stripe ? 0xFFDC2626 : 0xFFB91C1C;
                put(img, 56 + xx, 8 + yy, red);
            }
        }
        for (int yy = 0; yy < 6; yy++) {
            for (int xx = 0; xx < 6; xx++) {
                boolean edge = (xx == 0 || xx == 5 || yy == 0 || yy == 5);
                int pom = edge ? 0xFFD6DEE8 : ((xx >= 2 && xx <= 3 && yy >= 1 && yy <= 3) ? 0xFFFFFFFF : 0xFFF1F5F9);
                put(img, 48 + xx, 16 + yy, pom);
            }
        }

        return img;
    }

    private static void put(BufferedImage img, int x, int y, int argb) {
        if (x >= 0 && x < ATLAS_SIZE && y >= 0 && y < ATLAS_SIZE) {
            img.setRGB(x, y, argb);
        }
    }

    private static int mix(int a, int b, float t, int alphaOut) {
        float clamped = Math.max(0f, Math.min(1f, t));
        int r1 = (a >>> 16) & 0xFF, g1 = (a >>> 8) & 0xFF, b1 = a & 0xFF;
        int r2 = (b >>> 16) & 0xFF, g2 = (b >>> 8) & 0xFF, b2 = b & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(r1 + (r2 - r1) * clamped)));
        int g = Math.max(0, Math.min(255, Math.round(g1 + (g2 - g1) * clamped)));
        int bl = Math.max(0, Math.min(255, Math.round(b1 + (b2 - b1) * clamped)));
        return ((alphaOut & 0xFF) << 24) | (r << 16) | (g << 8) | bl;
    }
}
