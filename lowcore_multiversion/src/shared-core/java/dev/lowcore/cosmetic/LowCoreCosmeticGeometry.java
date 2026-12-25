package dev.lowcore.cosmetic;

/**
 * Pure-Java 3D geometry builder for LowCore PRO player cosmetics, unified across Launcher,
 * Main Menu, Wardrobe, and all 8 in-game Minecraft adapters:
 * 1 = Halo, 2 = Royal Crown, 3 = Dragon Wings, 4 = Angel Wings, 5 = Shoulder Companion, 6 = Santa Hat.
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
                  float u0, float v0, float u1, float v1,
                  float nx, float ny, float nz,
                  int shadeArgb);
    }

    private static final float PX = 0.0625f;

    private LowCoreCosmeticGeometry() {
    }

    public static boolean isHeadMounted(int style) {
        return style == 1 || style == 2 || style == 6;
    }

    public static void build(int style, int argb, double timeSec, QuadConsumer out) {
        if (out == null || style <= 0) return;
        switch (style) {
            case 1 -> buildHalo(timeSec, out);
            case 2 -> buildCrown(out);
            case 3 -> buildDragonWings(timeSec, out);
            case 4 -> buildAngelWings(timeSec, out);
            case 5 -> buildCompanion(timeSec, out);
            case 6 -> buildSantaHat(timeSec, out);
        }
    }

    // --- 1) Halo (seamless watertight 16-segment glowing ring + orbiting star sparkles) ---
    private static void buildHalo(double timeSec, QuadConsumer out) {
        double phase = timeSec * 2.0;
        float bobPx = (float) (Math.sin(phase * 1.6) * 0.25);
        float spin = (float) ((phase * 0.35) % (Math.PI * 2.0));
        float rIn = 4.10f;
        float rOut = 5.10f;
        float yTop = -2.85f + bobPx;
        float yBot = -1.95f + bobPx;
        int segs = 16;

        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Math.PI * 2.0 + spin;
            double a1 = ((i + 1) / (double) segs) * Math.PI * 2.0 + spin;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            float[] o0Top = px(c0 * rOut, yTop, s0 * rOut);
            float[] o1Top = px(c1 * rOut, yTop, s1 * rOut);
            float[] o1Bot = px(c1 * rOut, yBot, s1 * rOut);
            float[] o0Bot = px(c0 * rOut, yBot, s0 * rOut);

            float[] i0Top = px(c0 * rIn, yTop, s0 * rIn);
            float[] i1Top = px(c1 * rIn, yTop, s1 * rIn);
            float[] i1Bot = px(c1 * rIn, yBot, s1 * rIn);
            float[] i0Bot = px(c0 * rIn, yBot, s0 * rIn);

            emitDoubleQuad(o0Top, o1Top, o1Bot, o0Bot, CosmeticTextureAtlas.UV_HALO_SEG, 0xFFFFFFFF, 0xFFEFEFEF, out);
            emitDoubleQuad(i1Top, i0Top, i0Bot, i1Bot, CosmeticTextureAtlas.UV_HALO_SEG, 0xFFF5F5F5, 0xFFE5E5E5, out);
            emitDoubleQuad(i0Top, i1Top, o1Top, o0Top, CosmeticTextureAtlas.UV_HALO_SEG, 0xFFFFFFFF, 0xFFFFFFFF, out);
            emitDoubleQuad(o0Bot, o1Bot, i1Bot, i0Bot, CosmeticTextureAtlas.UV_HALO_SEG, 0xFFE4E4E4, 0xFFDCDCDC, out);
        }

        for (int i = 0; i < 4; i++) {
            double angS = (i / 4.0) * Math.PI * 2.0 - spin * 1.4;
            float sx = (float) (Math.cos(angS) * 5.95);
            float sz = (float) (Math.sin(angS) * 5.95);
            float sy = (float) (-2.40 + bobPx + Math.sin(phase * 2.2 + i) * 0.30);
            emitCrossSparklePx(sx, sy, sz, 0.55f, CosmeticTextureAtlas.UV_HALO_SPARK, out);
        }
    }

    // --- 2) Royal Crown (filigree gem band, velvet interior cap, 8 tapered spires) ---
    private static void buildCrown(QuadConsumer out) {
        // Band sits cleanly atop head [-0.584 .. -0.477] overlapping top head pixels neatly
        addBoxMinPx(-4.62f, -1.35f, -4.62f, 9.24f, 1.72f, 9.24f,
                CosmeticTextureAtlas.UV_CROWN_BAND, CosmeticTextureAtlas.UV_CROWN_VELVET,
                0xFFFFFFFF, 0xFFE6E6E6, out);

        float[][] spires = {
                {-4.65f, -4.65f, 1.45f, 1.72f},
                { 3.20f, -4.65f, 1.45f, 1.72f},
                {-4.65f,  3.20f, 1.45f, 1.72f},
                { 3.20f,  3.20f, 1.45f, 1.72f},
                {-0.78f, -4.65f, 1.56f, 2.05f},
                {-0.78f,  3.09f, 1.56f, 2.05f},
                {-4.65f, -0.78f, 1.56f, 2.05f},
                { 3.09f, -0.78f, 1.56f, 2.05f}
        };
        for (float[] s : spires) {
            float sx = s[0], sz = s[1], sw = s[2], sh = s[3];
            addBoxMinPx(sx, -1.35f - sh, sz, sw, sh, sw,
                    CosmeticTextureAtlas.UV_CROWN_SPIRE, CosmeticTextureAtlas.UV_CROWN_SPIRE,
                    0xFFFFFFFF, 0xFFEDEDED, out);
        }
    }

    // --- 3) Dragon Wings (articulated obsidian wing spars + scalloped translucent veined membranes) ---
    private static void buildDragonWings(double timeSec, QuadConsumer out) {
        double phase = timeSec * 2.0;
        float flap = (float) (Math.sin(phase * 1.4) * 1.35);

        for (float side = -1f; side <= 1f; side += 2f) {
            float[] shPt  = px(side * 2.1f,  9.2f,                -2.4f);
            float[] elb   = px(side * 6.8f,  5.4f + flap * 0.45f, -5.0f);
            float[] tip   = px(side * 15.2f, 4.1f + flap,         -7.8f);
            float[] midF  = px(side * 11.4f, 15.8f + flap * 0.65f,-6.5f);
            float[] innF  = px(side * 6.8f,  17.6f + flap * 0.30f,-5.0f);
            float[] rootL = px(side * 2.1f,  16.0f,               -2.4f);
            float[] horn  = px(side * 7.1f,  3.8f + flap * 0.50f, -5.3f);

            addBeam(shPt, elb,   0.56f * PX, CosmeticTextureAtlas.UV_DRAGON_BONE, out);
            addBeam(elb,  tip,   0.44f * PX, CosmeticTextureAtlas.UV_DRAGON_BONE, out);
            addBeam(elb,  midF,  0.32f * PX, CosmeticTextureAtlas.UV_DRAGON_BONE, out);
            addBeam(elb,  innF,  0.30f * PX, CosmeticTextureAtlas.UV_DRAGON_BONE, out);
            addBeam(elb,  horn,  0.34f * PX, CosmeticTextureAtlas.UV_DRAGON_BONE, out);

            emitDoubleQuad(shPt, elb, innF, rootL, CosmeticTextureAtlas.UV_DRAGON_MEM, 0xFFFFFFFF, 0xFFB8B8B8, out);
            emitDoubleQuad(elb,  tip, midF, innF,  CosmeticTextureAtlas.UV_DRAGON_MEM, 0xFFFFFFFF, 0xFFB8B8B8, out);
        }
    }

    // --- 4) Angel Wings (layered feathered primary sheet + upper covert plume) ---
    private static void buildAngelWings(double timeSec, QuadConsumer out) {
        double phase = timeSec * 2.0;
        float flap = (float) (Math.sin(phase * 1.4) * 1.15);

        for (float side = -1f; side <= 1f; side += 2f) {
            float[] shPt  = px(side * 2.0f,  9.1f,                -2.45f);
            float[] upOut = px(side * 13.8f, 4.0f + flap,         -7.20f);
            float[] loOut = px(side * 12.6f, 18.8f + flap * 0.55f,-6.60f);
            float[] loIn  = px(side * 2.2f,  17.2f,               -2.80f);
            emitDoubleQuad(shPt, upOut, loOut, loIn, CosmeticTextureAtlas.UV_ANGEL_PRIM, 0xFFFFFFFF, 0xFFCCCCCC, out);

            float[] cSh  = px(side * 2.2f, 8.6f,                -2.75f);
            float[] cOut = px(side * 9.8f, 5.2f + flap * 0.65f, -6.40f);
            float[] cLo  = px(side * 9.0f, 13.2f + flap * 0.40f,-5.80f);
            float[] cIn  = px(side * 2.3f, 12.6f,               -3.00f);
            emitDoubleQuad(cSh, cOut, cLo, cIn, CosmeticTextureAtlas.UV_ANGEL_COV, 0xFFFFFFFF, 0xFFD2D2D2, out);
        }
    }

    // --- 5) Shoulder Companion (textured cute spirit with glowing eyes, horns & fluttering wings) ---
    private static void buildCompanion(double timeSec, QuadConsumer out) {
        double phase = timeSec * 2.0;
        float bobC = (float) (Math.sin(phase * 2.0) * 0.65);
        float cx = -7.0f;
        float cy = 4.6f + bobC;
        float cz = 0.3f;
        float yaw = (float) Math.toRadians(12.0);

        addCompanionBox(cx, cy, cz, 1.8f, 1.8f, 1.8f, yaw,
                CosmeticTextureAtlas.UV_COMP_FACE, CosmeticTextureAtlas.UV_COMP_SIDE, out);

        for (float es : new float[]{-0.675f, 0.725f}) {
            addCompanionBox(cx + es, cy - 2.15f, cz + 0.025f, 0.375f, 0.45f, 0.375f, yaw,
                    CosmeticTextureAtlas.UV_COMP_SIDE, CosmeticTextureAtlas.UV_COMP_SIDE, out);
        }

        addCompanionBox(cx, cy + 3.15f, cz, 1.15f, 1.3f, 0.95f, yaw,
                CosmeticTextureAtlas.UV_COMP_BODY, CosmeticTextureAtlas.UV_COMP_BODY, out);

        float wFlap = (float) (Math.sin(phase * 4.5) * 0.70);
        for (float ws = -1f; ws <= 1f; ws += 2f) {
            float[] p0 = px(cx + ws * 0.5f, cy + 1.9f,               cz - 1.0f);
            float[] p1 = px(cx + ws * 3.1f, cy + 0.6f + wFlap,       cz - 2.3f);
            float[] p2 = px(cx + ws * 2.8f, cy + 3.6f + wFlap * 0.6f,cz - 2.1f);
            float[] p3 = px(cx + ws * 0.6f, cy + 3.8f,               cz - 1.0f);
            emitDoubleQuad(p0, p1, p2, p3, CosmeticTextureAtlas.UV_COMP_WING, 0xFFFFFFFF, 0xFFD8D8D8, out);
        }
    }

    // --- 6) Festive 3D Santa Hat (plush fur brim, velvet crimson cap, drooping tip & pom-pom) ---
    private static void buildSantaHat(double timeSec, QuadConsumer out) {
        float tailBob = (float) (Math.sin(timeSec * 3.0) * 0.16);
        addBoxMinPx(-4.85f, -1.75f, -4.85f, 9.70f, 2.15f, 9.70f,
                CosmeticTextureAtlas.UV_SANTA_FUR, CosmeticTextureAtlas.UV_SANTA_FUR,
                0xFFFFFFFF, 0xFFEDEDED, out);
        addBoxMinPx(-4.15f, -3.55f, -4.15f, 8.30f, 1.85f, 8.30f,
                CosmeticTextureAtlas.UV_SANTA_RED, CosmeticTextureAtlas.UV_SANTA_RED,
                0xFFFFFFFF, 0xFFE5E5E5, out);
        addBoxMinPx(-3.05f, -5.25f, -3.45f, 6.50f, 1.80f, 6.50f,
                CosmeticTextureAtlas.UV_SANTA_RED, CosmeticTextureAtlas.UV_SANTA_RED,
                0xFFFFFFFF, 0xFFE5E5E5, out);
        addBoxMinPx(-1.75f, -6.65f, -3.20f, 4.40f, 1.55f, 4.40f,
                CosmeticTextureAtlas.UV_SANTA_RED, CosmeticTextureAtlas.UV_SANTA_RED,
                0xFFFFFFFF, 0xFFE2E2E2, out);
        addBoxMinPx(-0.10f, -6.10f + tailBob * 0.5f, -4.80f, 2.50f, 2.30f, 2.50f,
                CosmeticTextureAtlas.UV_SANTA_RED, CosmeticTextureAtlas.UV_SANTA_RED,
                0xFFFFFFFF, 0xFFE2E2E2, out);
        addBoxMinPx(0.20f, -4.25f + tailBob, -5.85f, 2.20f, 2.20f, 2.20f,
                CosmeticTextureAtlas.UV_SANTA_POM, CosmeticTextureAtlas.UV_SANTA_POM,
                0xFFFFFFFF, 0xFFF2F2F2, out);
    }

    // Converts wardrobe_view.py pixel coordinates (neck at y=8, +Z front) into MC model coordinates (neck at y=0, -Z front)
    private static float[] px(float xPx, float yPx, float zPx) {
        return new float[]{xPx * PX, (yPx - 8.0f) * PX, -zPx * PX};
    }

    private static void addBoxMinPx(float xMin, float yMin, float zMin,
                                    float w, float h, float d,
                                    float[] sideUv, float[] capUv,
                                    int colMain, int colShade, QuadConsumer out) {
        float cx = xMin + w * 0.5f;
        float cy = yMin + h * 0.5f;
        float cz = zMin + d * 0.5f;
        addBoxPx(cx, cy, cz, w * 0.5f, h * 0.5f, d * 0.5f, 0f, 0f, 0f, sideUv, capUv, colMain, colShade, out);
    }

    private static void addBoxPx(float cxPx, float cyPx, float czPx,
                                 float hxPx, float hyPx, float hzPx,
                                 float yaw, float pitch, float roll,
                                 float[] sideUv, float[] capUv,
                                 int colMain, int colShade, QuadConsumer out) {
        addBox(cxPx * PX, (cyPx - 8.0f) * PX, -czPx * PX,
                hxPx * PX, hyPx * PX, hzPx * PX,
                yaw, pitch, roll,
                sideUv, sideUv, sideUv, sideUv, capUv, capUv,
                colMain, colShade, out);
    }

    private static void addCompanionBox(float cxPx, float cyPx, float czPx,
                                        float hxPx, float hyPx, float hzPx,
                                        float yaw, float[] frontUv, float[] otherUv, QuadConsumer out) {
        addBox(cxPx * PX, (cyPx - 8.0f) * PX, -czPx * PX,
                hxPx * PX, hyPx * PX, hzPx * PX,
                yaw, 0f, 0f,
                frontUv, otherUv, otherUv, otherUv, otherUv, otherUv,
                0xFFFFFFFF, 0xFFEAEAEA, out);
    }

    private static void addBox(float cx, float cy, float cz,
                               float hx, float hy, float hz,
                               float yaw, float pitch, float roll,
                               float[] uvFront, float[] uvBack, float[] uvLeft, float[] uvRight, float[] uvTop, float[] uvBottom,
                               int colMain, int colShade, QuadConsumer out) {
        float[][] corners = {
                {-hx, -hy, -hz}, // 0: -X -Y -Z (front)
                { hx, -hy, -hz}, // 1: +X -Y -Z (front)
                { hx,  hy, -hz}, // 2: +X +Y -Z (front)
                {-hx,  hy, -hz}, // 3: -X +Y -Z (front)
                {-hx, -hy,  hz}, // 4: -X -Y +Z (back)
                { hx, -hy,  hz}, // 5: +X -Y +Z (back)
                { hx,  hy,  hz}, // 6: +X +Y +Z (back)
                {-hx,  hy,  hz}  // 7: -X +Y +Z (back)
        };
        float cosY = (float) Math.cos(yaw), sinY = (float) Math.sin(yaw);
        float cosP = (float) Math.cos(pitch), sinP = (float) Math.sin(pitch);
        float cosR = (float) Math.cos(roll), sinR = (float) Math.sin(roll);

        for (int i = 0; i < 8; i++) {
            float x = corners[i][0];
            float y = corners[i][1];
            float z = corners[i][2];
            float x1 = x * cosR - y * sinR;
            float y1 = x * sinR + y * cosR;
            float y2 = y1 * cosP - z * sinP;
            float z2 = y1 * sinP + z * cosP;
            float x3 = x1 * cosY + z2 * sinY;
            float z3 = -x1 * sinY + z2 * cosY;
            corners[i][0] = cx + x3;
            corners[i][1] = cy + y2;
            corners[i][2] = cz + z3;
        }

        int sideCol = shade(colMain, 0.90f);
        int botCol  = shade(colShade, 0.78f);

        emitFace(corners, 0, 1, 2, 3, uvFront,  0f,  0f, -1f, colMain, out);  // -Z Front
        emitFace(corners, 5, 4, 7, 6, uvBack,   0f,  0f,  1f, colShade, out); // +Z Back
        emitFace(corners, 4, 0, 3, 7, uvLeft,  -1f,  0f,  0f, sideCol, out);  // -X Left
        emitFace(corners, 1, 5, 6, 2, uvRight,  1f,  0f,  0f, sideCol, out);  // +X Right
        emitFace(corners, 4, 5, 1, 0, uvTop,    0f, -1f,  0f, colMain, out);  // -Y Top
        emitFace(corners, 3, 2, 6, 7, uvBottom, 0f,  1f,  0f, botCol, out);   // +Y Bottom
    }

    private static void addBeam(float[] a, float[] b, float radius, float[] uv, QuadConsumer out) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5f) return;
        float tx = dx / len, ty = dy / len, tz = dz / len;
        float upX = 0f, upY = Math.abs(ty) < 0.9f ? 1f : 0f, upZ = Math.abs(ty) < 0.9f ? 0f : 0f;
        float rX = Math.abs(ty) < 0.9f ? 0f : 1f;
        float nx = ty * upZ - tz * upY;
        float ny = tz * rX  - tx * upZ;
        float nz = tx * upY - ty * rX;
        float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-5f) return;
        nx /= nl; ny /= nl; nz /= nl;
        float bx = ty * nz - tz * ny;
        float by = tz * nx - tx * nz;
        float bz = tx * ny - ty * nx;

        float[][] off = {
                {(nx + bx) * radius, (ny + by) * radius, (nz + bz) * radius},
                {(-nx + bx) * radius, (-ny + by) * radius, (-nz + bz) * radius},
                {(-nx - bx) * radius, (-ny - by) * radius, (-nz - bz) * radius},
                {(nx - bx) * radius, (ny - by) * radius, (nz - bz) * radius}
        };
        for (int s = 0; s < 4; s++) {
            int n = (s + 1) % 4;
            float[] p0 = {a[0] + off[s][0], a[1] + off[s][1], a[2] + off[s][2]};
            float[] p1 = {b[0] + off[s][0], b[1] + off[s][1], b[2] + off[s][2]};
            float[] p2 = {b[0] + off[n][0], b[1] + off[n][1], b[2] + off[n][2]};
            float[] p3 = {a[0] + off[n][0], a[1] + off[n][1], a[2] + off[n][2]};
            emitDoubleQuad(p0, p1, p2, p3, uv, 0xFFFFFFFF, 0xFFDCDCDC, out);
        }
    }

    private static void emitCrossSparklePx(float sx, float sy, float sz, float halfPx, float[] uv, QuadConsumer out) {
        float h = halfPx * PX;
        float cx = sx * PX, cy = (sy - 8.0f) * PX, cz = -sz * PX;
        emitDoubleQuad(
                new float[]{cx - h, cy - h, cz},
                new float[]{cx + h, cy - h, cz},
                new float[]{cx + h, cy + h, cz},
                new float[]{cx - h, cy + h, cz},
                uv, 0xFFFFFFFF, 0xFFFFFFFF, out);
        emitDoubleQuad(
                new float[]{cx, cy - h, cz - h},
                new float[]{cx, cy - h, cz + h},
                new float[]{cx, cy + h, cz + h},
                new float[]{cx, cy + h, cz - h},
                uv, 0xFFFFFFFF, 0xFFFFFFFF, out);
    }

    private static void emitFace(float[][] c, int a, int b, int d, int e,
                                 float[] uv, float nx, float ny, float nz,
                                 int shadeArgb, QuadConsumer out) {
        out.quad(
                c[a][0], c[a][1], c[a][2],
                c[b][0], c[b][1], c[b][2],
                c[d][0], c[d][1], c[d][2],
                c[e][0], c[e][1], c[e][2],
                uv[0], uv[1], uv[2], uv[3],
                nx, ny, nz, shadeArgb
        );
    }

    private static void emitDoubleQuad(float[] p0, float[] p1, float[] p2, float[] p3,
                                       float[] uv, int frontShade, int backShade, QuadConsumer out) {
        float ux = p1[0] - p0[0], uy = p1[1] - p0[1], uz = p1[2] - p0[2];
        float vx = p3[0] - p0[0], vy = p3[1] - p0[1], vz = p3[2] - p0[2];
        float nx = uy * vz - uz * vy;
        float ny = uz * vx - ux * vz;
        float nz = ux * vy - uy * vx;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l > 1e-5f) {
            nx /= l; ny /= l; nz /= l;
        } else {
            nx = 0f; ny = 0f; nz = 1f;
        }
        out.quad(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], p3[0], p3[1], p3[2],
                uv[0], uv[1], uv[2], uv[3], nx, ny, nz, frontShade);
        out.quad(p1[0], p1[1], p1[2], p0[0], p0[1], p0[2], p3[0], p3[1], p3[2], p2[0], p2[1], p2[2],
                uv[0], uv[1], uv[2], uv[3], -nx, -ny, -nz, backShade);
    }

    private static int shade(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.max(0, Math.round(((argb >>> 16) & 0xFF) * factor)));
        int g = Math.min(255, Math.max(0, Math.round(((argb >>> 8) & 0xFF) * factor)));
        int b = Math.min(255, Math.max(0, Math.round((argb & 0xFF) * factor)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
