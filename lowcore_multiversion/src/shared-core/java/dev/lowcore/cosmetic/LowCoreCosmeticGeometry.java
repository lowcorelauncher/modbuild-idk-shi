package dev.lowcore.cosmetic;

/**
 * Pure-Java 3D geometry builder for LowCore PRO player cosmetics:
 * 1 = Halo, 2 = Royal Crown, 3 = Dragon Wings, 4 = Angel Wings, 5 = Shoulder Companion.
 * Coordinates are in Minecraft player model space where (0, 0, 0) is neck pivot,
 * -Y is up (head: -0.50 .. 0.00), +Y is down (torso: 0.00 .. 0.75), -Z is front, +Z is back.
 */
public final class LowCoreCosmeticGeometry {
    @FunctionalInterface
    public interface QuadConsumer {
        void quad(float x0, float y0, float z0,
                  float x1, float y1, float z1,
                  float x2, float y2, float z2,
                  float x3, float y3, float z3,
                  float nx, float ny, float nz,
                  int argb);
    }

    private LowCoreCosmeticGeometry() {
    }

    public static boolean isHeadMounted(int style) {
        return style == 1 || style == 2;
    }

    public static void build(int style, int argb, double timeSec, QuadConsumer out) {
        if (out == null || style <= 0) return;
        int tint = argb | 0xFF000000;
        switch (style) {
            case 1 -> buildHalo(tint, timeSec, out);
            case 2 -> buildCrown(tint, timeSec, out);
            case 3 -> buildDragonWings(tint, timeSec, out);
            case 4 -> buildAngelWings(tint, timeSec, out);
            case 5 -> buildCompanion(tint, timeSec, out);
        }
    }

    private static void buildHalo(int tint, double timeSec, QuadConsumer out) {
        float bob = (float) (Math.sin(timeSec * 2.8) * 0.032);
        float y = -0.68f + bob;
        float radius = 0.30f;
        int coreCol = mix(tint, 0xFFFFF8DC, 0.42f);
        int rimCol = shade(tint, 0.84f);
        int segs = 8;
        float spin = (float) (timeSec * 0.55);
        for (int i = 0; i < segs; i++) {
            double ang = (i / (double) segs) * Math.PI * 2.0 + spin;
            float cx = (float) (Math.cos(ang) * radius);
            float cz = (float) (Math.sin(ang) * radius);
            float yaw = (float) (-ang);
            addBox(cx, y, cz, 0.030f, 0.026f, 0.132f, yaw, 0f, 0f,
                    (i & 1) == 0 ? coreCol : tint, rimCol, out);
        }
        double spAng = -timeSec * 1.45;
        float sx = (float) (Math.cos(spAng) * (radius + 0.085f));
        float sz = (float) (Math.sin(spAng) * (radius + 0.085f));
        addBox(sx, y - 0.025f, sz, 0.028f, 0.028f, 0.028f, (float) -spAng, 0.35f, 0.35f,
                0xFFFFFFFF, coreCol, out);
    }

    private static void buildCrown(int tint, double timeSec, QuadConsumer out) {
        int bandGold = mix(0xFFF59E0B, tint, 0.34f);
        int darkGold = mix(0xFFB45309, tint, 0.30f);
        int brightGold = mix(0xFFFDE68A, tint, 0.30f);
        int velvet = mix(0xFF7F1D1D, tint, 0.46f);
        float yBand = -0.525f;

        // Velvet inner cap + metallic gold headband
        addBox(0f, -0.515f, 0f, 0.245f, 0.032f, 0.245f, 0f, 0f, 0f, velvet, shade(velvet, 0.85f), out);
        addBox(0f, yBand, -0.268f, 0.278f, 0.046f, 0.020f, 0f, 0f, 0f, bandGold, darkGold, out);
        addBox(0f, yBand, 0.268f, 0.278f, 0.046f, 0.020f, 0f, 0f, 0f, bandGold, darkGold, out);
        addBox(-0.268f, yBand, 0f, 0.020f, 0.046f, 0.278f, 0f, 0f, 0f, bandGold, darkGold, out);
        addBox(0.268f, yBand, 0f, 0.020f, 0.046f, 0.278f, 0f, 0f, 0f, bandGold, darkGold, out);

        // Raised spires around perimeter
        float[][] spires = {
                {0f, -0.268f, 0.105f},
                {-0.22f, -0.268f, 0.075f},
                {0.22f, -0.268f, 0.075f},
                {-0.268f, 0f, 0.090f},
                {0.268f, 0f, 0.090f},
                {0f, 0.268f, 0.090f},
                {-0.22f, 0.268f, 0.070f},
                {0.22f, 0.268f, 0.070f}
        };
        int[] gems = {tint, 0xFF10B981, 0xFF38BDF8, 0xFFEF4444};
        for (int i = 0; i < spires.length; i++) {
            float sx = spires[i][0];
            float sz = spires[i][1];
            float sh = spires[i][2];
            addBox(sx, yBand - 0.042f - sh * 0.5f, sz, 0.032f, sh * 0.5f, 0.032f,
                    0f, 0f, 0f, brightGold, bandGold, out);
            int gem = gems[i % gems.length];
            addBox(sx * 1.04f, yBand - 0.028f, sz * 1.04f, 0.024f, 0.024f, 0.024f,
                    0f, 0f, 0f, gem, shade(gem, 0.85f), out);
        }
    }

    private static void buildDragonWings(int tint, double timeSec, QuadConsumer out) {
        float flap = (float) (Math.sin(timeSec * 3.4) * 0.14);
        int boneCol = 0xFF1A202E;
        int boneHighlight = 0xFF334155;
        int membrane = tint;
        int darkMembrane = mix(0xFF111827, tint, 0.52f);

        // Spine mount
        addBox(0f, 0.17f, 0.145f, 0.075f, 0.075f, 0.036f, 0f, 0f, 0f, boneHighlight, boneCol, out);

        for (int s = -1; s <= 1; s += 2) {
            float rootYaw = s * (-0.34f - flap * 0.65f);
            float midYaw = s * (-0.52f - flap * 0.95f);

            // Inner bone spar + membrane
            float bx1 = s * 0.24f;
            float by1 = 0.04f;
            float bz1 = 0.24f;
            addBox(bx1, by1, bz1, 0.20f, 0.030f, 0.030f, rootYaw, 0f, s * -0.28f, boneHighlight, boneCol, out);
            addBox(bx1, by1 + 0.16f, bz1 + 0.02f, 0.19f, 0.145f, 0.012f, rootYaw, 0f, s * -0.22f, membrane, darkMembrane, out);

            // Outer swept wing tip + spiked claw + membrane
            float bx2 = s * 0.62f;
            float by2 = -0.05f - flap * 0.12f;
            float bz2 = 0.39f;
            addBox(bx2, by2, bz2, 0.24f, 0.026f, 0.026f, midYaw, 0f, s * 0.16f, boneHighlight, boneCol, out);
            addBox(bx2, by2 + 0.18f, bz2 + 0.03f, 0.23f, 0.165f, 0.010f, midYaw, 0f, s * 0.14f, darkMembrane, membrane, out);
            // Wing horn tip
            addBox(s * 0.85f, by2 - 0.05f, bz2 + 0.08f, 0.045f, 0.022f, 0.022f, midYaw, 0f, s * -0.30f, membrane, boneCol, out);
        }
    }

    private static void buildAngelWings(int tint, double timeSec, QuadConsumer out) {
        float flap = (float) (Math.sin(timeSec * 2.9) * 0.12);
        int ridgeCol = mix(0xFFFFFFFF, tint, 0.24f);
        int midCol = mix(0xFFF8FAFC, tint, 0.56f);
        int tipCol = mix(0xFFE2E8F0, tint, 0.84f);

        // Shoulder halo clasp
        addBox(0f, 0.16f, 0.145f, 0.070f, 0.055f, 0.032f, 0f, 0f, 0f, ridgeCol, tipCol, out);

        for (int s = -1; s <= 1; s += 2) {
            float y1 = s * (-0.30f - flap * 0.65f);
            float y2 = s * (-0.48f - flap * 0.90f);

            // Upper primary feather ridge
            addBox(s * 0.24f, 0.07f, 0.22f, 0.20f, 0.075f, 0.024f, y1, 0f, s * -0.25f, ridgeCol, midCol, out);
            // Middle plumage layer
            addBox(s * 0.46f, 0.03f - flap * 0.10f, 0.34f, 0.21f, 0.115f, 0.020f, y2, 0f, s * 0.12f, midCol, tipCol, out);
            // Lower trailing secondary feathers
            addBox(s * 0.34f, 0.23f - flap * 0.08f, 0.29f, 0.18f, 0.105f, 0.016f, y1 * 1.15f, 0f, s * 0.22f, tipCol, tint, out);
            // Tapered outer wingtip plume
            addBox(s * 0.68f, 0.09f - flap * 0.14f, 0.44f, 0.14f, 0.075f, 0.014f, y2, 0f, s * 0.32f, ridgeCol, tint, out);
        }
    }

    private static void buildCompanion(int tint, double timeSec, QuadConsumer out) {
        float bob = (float) (Math.sin(timeSec * 3.1) * 0.040);
        float cx = 0.44f;
        float cy = -0.15f + bob;
        float cz = 0.02f;
        int darkAccent = mix(tint, 0xFF0F172A, 0.48f);
        int brightAccent = mix(0xFFFFFFFF, tint, 0.34f);

        // Main cute cube body
        addBox(cx, cy, cz, 0.125f, 0.125f, 0.125f, 0.10f, 0f, 0f, tint, darkAccent, out);
        // Top crest / horn
        addBox(cx, cy - 0.155f, cz, 0.055f, 0.040f, 0.055f, 0.10f, 0f, 0f, brightAccent, tint, out);
        // Eyes facing front (-Z)
        addBox(cx - 0.048f, cy - 0.01f, cz - 0.130f, 0.024f, 0.028f, 0.010f, 0f, 0f, 0f, 0xFFE0F2FE, 0xFFFFFFFF, out);
        addBox(cx + 0.048f, cy - 0.01f, cz - 0.130f, 0.024f, 0.028f, 0.010f, 0f, 0f, 0f, 0xFFE0F2FE, 0xFFFFFFFF, out);
        // Tiny fluttering side winglets
        float wingRoll = (float) (Math.sin(timeSec * 7.5) * 0.35);
        addBox(cx - 0.155f, cy - 0.01f, cz + 0.02f, 0.045f, 0.022f, 0.065f, 0.25f, 0f, wingRoll, brightAccent, tint, out);
        addBox(cx + 0.155f, cy - 0.01f, cz + 0.02f, 0.045f, 0.022f, 0.065f, -0.25f, 0f, -wingRoll, brightAccent, tint, out);
    }

    private static void addBox(float cx, float cy, float cz,
                               float hx, float hy, float hz,
                               float yaw, float pitch, float roll,
                               int colMain, int colShade, QuadConsumer out) {
        float[][] corners = {
                {-hx, -hy, -hz}, // 0
                { hx, -hy, -hz}, // 1
                { hx,  hy, -hz}, // 2
                {-hx,  hy, -hz}, // 3
                {-hx, -hy,  hz}, // 4
                { hx, -hy,  hz}, // 5
                { hx,  hy,  hz}, // 6
                {-hx,  hy,  hz}  // 7
        };
        float cosY = (float) Math.cos(yaw), sinY = (float) Math.sin(yaw);
        float cosP = (float) Math.cos(pitch), sinP = (float) Math.sin(pitch);
        float cosR = (float) Math.cos(roll), sinR = (float) Math.sin(roll);

        for (int i = 0; i < 8; i++) {
            float x = corners[i][0];
            float y = corners[i][1];
            float z = corners[i][2];
            // Roll (Z)
            float x1 = x * cosR - y * sinR;
            float y1 = x * sinR + y * cosR;
            // Pitch (X)
            float y2 = y1 * cosP - z * sinP;
            float z2 = y1 * sinP + z * cosP;
            // Yaw (Y)
            float x3 = x1 * cosY + z2 * sinY;
            float z3 = -x1 * sinY + z2 * cosY;

            corners[i][0] = cx + x3;
            corners[i][1] = cy + y2;
            corners[i][2] = cz + z3;
        }

        int topCol = mix(colMain, 0xFFFFFFFF, 0.18f);
        int sideCol = shade(colMain, 0.88f);
        int botCol = shade(colShade, 0.72f);

        emitFace(corners, 0, 1, 2, 3,  0f,  0f, -1f, colMain, out); // -Z Front
        emitFace(corners, 5, 4, 7, 6,  0f,  0f,  1f, colShade, out); // +Z Back
        emitFace(corners, 4, 0, 3, 7, -1f,  0f,  0f, sideCol, out); // -X Left
        emitFace(corners, 1, 5, 6, 2,  1f,  0f,  0f, sideCol, out); // +X Right
        emitFace(corners, 4, 5, 1, 0,  0f, -1f,  0f, topCol, out);  // -Y Top
        emitFace(corners, 3, 2, 6, 7,  0f,  1f,  0f, botCol, out);  // +Y Bottom
    }

    private static void emitFace(float[][] c, int a, int b, int d, int e,
                                 float nx, float ny, float nz, int argb, QuadConsumer out) {
        out.quad(
                c[a][0], c[a][1], c[a][2],
                c[b][0], c[b][1], c[b][2],
                c[d][0], c[d][1], c[d][2],
                c[e][0], c[e][1], c[e][2],
                nx, ny, nz, argb
        );
    }

    private static int shade(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.max(0, Math.round(((argb >>> 16) & 0xFF) * factor)));
        int g = Math.min(255, Math.max(0, Math.round(((argb >>> 8) & 0xFF) * factor)));
        int b = Math.min(255, Math.max(0, Math.round((argb & 0xFF) * factor)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int mix(int a, int b, float t) {
        int r1 = (a >>> 16) & 0xFF, g1 = (a >>> 8) & 0xFF, b1 = a & 0xFF;
        int r2 = (b >>> 16) & 0xFF, g2 = (b >>> 8) & 0xFF, b2 = b & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(r1 + (r2 - r1) * t)));
        int g = Math.max(0, Math.min(255, Math.round(g1 + (g2 - g1) * t)));
        int bl = Math.max(0, Math.min(255, Math.round(b1 + (b2 - b1) * t)));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
