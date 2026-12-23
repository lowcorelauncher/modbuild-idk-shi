package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.WeakHashMap;

/**
 * Software Z-buffered 3D perspective renderer for Minecraft player skins, animated capes,
 * and textured LowCore PRO 3D accessories (Halo, Crown, Dragon Wings, Angel Wings, Companion).
 * Produces smooth, panorama-blended ARGB BufferedImages shared by Main Menu and Wardrobe.
 */
public final class Player3DRenderer {
    public static final int DEFAULT_W = 280;
    public static final int DEFAULT_H = 320;
    public static final int MENU_W = 210;
    public static final int MENU_H = 240;

    private static BufferedImage fallbackSkinCache;
    private static int lastDefaultCapeAccent = Integer.MIN_VALUE;
    private static BufferedImage lastDefaultCapeImg;
    private static BufferedImage lastAvatarSkinRef;
    private static int lastAvatarSize = -1;
    private static BufferedImage lastAvatarImg;
    private static final WeakHashMap<BufferedImage, int[]> PIXEL_CACHE = new WeakHashMap<>();

    private final int width;
    private final int height;
    private final boolean supersample;
    private final int ssW;
    private final int ssH;
    private final int[] colorBuf;
    private final int[] ssColorBuf;
    private final float[] ssDepthBuf;
    private BufferedImage reusableOut;

    private double yawRad;
    private double headLookYawRad;
    private double headLookPitchRad;
    private double cx, cy, focal;
    private double camDist = 58.0;
    private int rimGlowRgb;

    public Player3DRenderer() {
        this(DEFAULT_W, DEFAULT_H, true);
    }

    public Player3DRenderer(int width, int height) {
        this(width, height, true);
    }

    public Player3DRenderer(int width, int height, boolean supersample) {
        this.width = width;
        this.height = height;
        this.supersample = supersample;
        this.ssW = supersample ? width * 2 : width;
        this.ssH = supersample ? height * 2 : height;
        this.colorBuf = new int[width * height];
        this.ssColorBuf = supersample ? new int[ssW * ssH] : this.colorBuf;
        this.ssDepthBuf = new float[ssW * ssH];
    }

    /**
     * Extracts a crisp square head avatar (face + alpha-blended hat overlay) from a 64x64 / 64x32 skin.
     */
    public static synchronized BufferedImage extractHeadAvatar(BufferedImage skin, int outSize) {
        BufferedImage resolved = (skin != null && skin.getWidth() >= 64 && skin.getHeight() >= 32)
                ? skin
                : defaultAgentSkin();
        if (resolved == lastAvatarSkinRef && outSize == lastAvatarSize && lastAvatarImg != null) {
            return lastAvatarImg;
        }
        int sw = resolved.getWidth();
        int sh = resolved.getHeight();
        boolean hasHat = sh >= sw;
        BufferedImage out = new BufferedImage(outSize, outSize, BufferedImage.TYPE_INT_ARGB);
        for (int py = 0; py < outSize; py++) {
            int sy = Math.min(7, (py * 8) / outSize);
            int uY = (8 + sy) * Math.max(1, sw / 64);
            int hatY = (8 + sy) * Math.max(1, sw / 64);
            for (int px = 0; px < outSize; px++) {
                int sx = Math.min(7, (px * 8) / outSize);
                int uX = (8 + sx) * Math.max(1, sw / 64);
                int base = resolved.getRGB(Math.min(sw - 1, uX), Math.min(sh - 1, uY)) | 0xFF000000;
                if (hasHat) {
                    int hatX = (40 + sx) * Math.max(1, sw / 64);
                    int hat = resolved.getRGB(Math.min(sw - 1, hatX), Math.min(sh - 1, hatY));
                    int ha = (hat >>> 24) & 0xFF;
                    if (ha > 12) {
                        base = blendArgb(base, hat);
                    }
                }
                out.setRGB(px, py, base);
            }
        }
        lastAvatarSkinRef = resolved;
        lastAvatarSize = outSize;
        lastAvatarImg = out;
        return out;
    }

    public synchronized BufferedImage render(
            BufferedImage skin,
            boolean slimArms,
            BufferedImage cape,
            boolean showCape,
            int accessoryId,
            int accessoryArgb,
            float yawDeg,
            float lookYawDeg,
            float lookPitchDeg,
            float animSeconds,
            int accentGlowArgb
    ) {
        return render(skin, slimArms, cape, showCape, accessoryId, accessoryArgb,
                yawDeg, lookYawDeg, lookPitchDeg, animSeconds, accentGlowArgb, false);
    }

    public synchronized BufferedImage render(
            BufferedImage skin,
            boolean slimArms,
            BufferedImage cape,
            boolean showCape,
            int accessoryId,
            int accessoryArgb,
            float yawDeg,
            float lookYawDeg,
            float lookPitchDeg,
            float animSeconds,
            int accentGlowArgb,
            boolean wavePose
    ) {
        Arrays.fill(ssColorBuf, 0);
        Arrays.fill(ssDepthBuf, Float.MAX_VALUE);

        BufferedImage texSkin = (skin != null && skin.getWidth() >= 64 && skin.getHeight() >= 32)
                ? skin
                : defaultAgentSkin();

        this.yawRad = Math.toRadians(yawDeg);
        this.headLookYawRad = Math.toRadians(Math.max(-38f, Math.min(38f, lookYawDeg)));
        this.headLookPitchRad = Math.toRadians(Math.max(-26f, Math.min(26f, lookPitchDeg)));
        this.cx = ssW * 0.5;
        this.cy = ssH * 0.53;
        this.camDist = 58.0;
        boolean hasWings = (accessoryId == 3 || accessoryId == 4);
        this.focal = hasWings ? ssH * 1.06 : (accessoryId == 6 ? ssH * 1.13 : ssH * 1.22);
        this.rimGlowRgb = accentGlowArgb & 0x00FFFFFF;

        // Soft world-grounded contact shadow beneath feet
        drawGroundShadow(accentGlowArgb, animSeconds);

        float bob = (float) Math.sin(animSeconds * 2.2) * 0.22f;
        float breath = (float) Math.sin(animSeconds * 2.2) * 0.04f;
        float armW = slimArms ? 3.0f : 4.0f;
        float armOffX = slimArms ? 5.5f : 6.0f;
        float armSw = (float) Math.sin(animSeconds * 1.6) * 0.05f;

        // 1. Torso
        drawSkinBox(texSkin, -4, -8 + bob, -2, 8, 12, 4,
                20, 20, 16, 20, 28, 20, 32, 20, 20, 16, 28, 16,
                0, 0, false, false);
        if (texSkin.getHeight() >= texSkin.getWidth()) {
            drawSkinBox(texSkin, -4.35f, -8.35f + bob, -2.35f, 8.7f, 12.7f, 4.7f,
                    20, 36, 16, 36, 28, 36, 32, 36, 20, 32, 28, 32,
                    0, 0, false, true);
        }

        // 2. Legs
        drawSkinBox(texSkin, -4, 4, -2, 4, 12, 4,
                4, 20, 0, 20, 8, 20, 12, 20, 4, 16, 8, 16,
                0, 0, false, false);
        drawSkinBox(texSkin, 0, 4, -2, 4, 12, 4,
                20, 52, 16, 52, 24, 52, 28, 52, 20, 48, 24, 48,
                0, 0, false, false);
        if (texSkin.getHeight() >= texSkin.getWidth()) {
            drawSkinBox(texSkin, -4.3f, 3.75f, -2.3f, 4.6f, 12.5f, 4.6f,
                    4, 36, 0, 36, 8, 36, 12, 36, 4, 32, 8, 32,
                    0, 0, false, true);
            drawSkinBox(texSkin, -0.3f, 3.75f, -2.3f, 4.6f, 12.5f, 4.6f,
                    4, 52, 0, 52, 8, 52, 12, 52, 4, 48, 8, 48,
                    0, 0, false, true);
        }

        // 3. Arms with natural idle sway (and periodic friendly wave on homescreen)
        float rightArmRx = -(armSw + breath);
        float rightArmRz = (float) (0.04 + breath * 0.5);
        if (wavePose) {
            float cycle = ((animSeconds % 7.0f) + 7.0f) % 7.0f;
            if (cycle < 2.8f) {
                float lift;
                if (cycle < 0.45f) {
                    float t = cycle / 0.45f;
                    lift = t * t * (3.0f - 2.0f * t);
                } else if (cycle < 2.35f) {
                    lift = 1.0f;
                } else {
                    float t = (2.8f - cycle) / 0.45f;
                    lift = t * t * (3.0f - 2.0f * t);
                }
                float waveOsc = (float) Math.sin(cycle * 9.5f) * lift;
                rightArmRz = 2.42f * lift + waveOsc * 0.34f;
                rightArmRx = 0.22f * lift;
            }
        }
        drawRotatedSkinBox(texSkin, -4 - armW, -8 + bob, -2, armW, 12, 4,
                -armOffX, -6 + bob, 0, rightArmRx, 0, rightArmRz,
                44, 20, 40, 20, slimArms ? 47 : 48, 20, slimArms ? 51 : 52, 20, 44, 16, slimArms ? 47 : 48, 16,
                false, slimArms);
        drawRotatedSkinBox(texSkin, 4, -8 + bob, -2, armW, 12, 4,
                armOffX, -6 + bob, 0, armSw + breath, 0, (float) -(0.04 + breath * 0.5),
                36, 52, 32, 52, slimArms ? 39 : 40, 52, slimArms ? 43 : 44, 52, 36, 48, slimArms ? 39 : 40, 48,
                false, slimArms);
        if (texSkin.getHeight() >= texSkin.getWidth()) {
            drawRotatedSkinBox(texSkin, -4 - armW - 0.3f, -8.3f + bob, -2.3f, armW + 0.6f, 12.6f, 4.6f,
                    -armOffX, -6 + bob, 0, rightArmRx, 0, rightArmRz,
                    44, 36, 40, 36, slimArms ? 47 : 48, 36, slimArms ? 51 : 52, 36, 44, 32, slimArms ? 47 : 48, 32,
                    true, slimArms);
            drawRotatedSkinBox(texSkin, 3.7f, -8.3f + bob, -2.3f, armW + 0.6f, 12.6f, 4.6f,
                    armOffX, -6 + bob, 0, armSw + breath, 0, (float) -(0.04 + breath * 0.5),
                    52, 52, 48, 52, slimArms ? 55 : 56, 52, slimArms ? 59 : 60, 52, 52, 48, slimArms ? 55 : 56, 48,
                    true, slimArms);
        }

        // 4. Head + Hat with cursor gaze tracking
        drawHeadBox(texSkin, -4, -16 + bob, -4, 8, 8, 8,
                8, 8, 0, 8, 16, 8, 24, 8, 8, 0, 16, 0,
                0, -8 + bob, 0, false);
        drawHeadBox(texSkin, -4.45f, -16.45f + bob, -4.45f, 8.9f, 8.9f, 8.9f,
                40, 8, 32, 8, 48, 8, 56, 8, 40, 0, 48, 0,
                0, -8 + bob, 0, true);

        // 5. Cape (negative X rotation drapes backward behind the torso instead of clipping through legs)
        if (showCape) {
            BufferedImage cp = cape != null ? cape : defaultCapeTex(accentGlowArgb);
            float capeTilt = 0.22f + Math.abs((float) Math.sin(animSeconds * 1.9)) * 0.09f;
            drawCapeBox(cp, -5, -7.8f + bob, -3.2f, 10, 16, 1.0f,
                    0, -7.8f + bob, -2.15f, -capeTilt);
        }

        // 6. Launcher-Matched Textured 3D PRO Accessories (shared geometry + atlas)
        if (accessoryId > 0) {
            BufferedImage atlas = CosmeticTextureAtlas.getAtlas(accessoryArgb);
            boolean headMounted = LowCoreCosmeticGeometry.isHeadMounted(accessoryId);
            LowCoreCosmeticGeometry.build(accessoryId, accessoryArgb, animSeconds,
                    (x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, u0, v0, u1, v1, nx, ny, nz, shadeArgb) -> {
                        Vec3 a = toViewSpace(x0, y0, z0, bob, headMounted);
                        Vec3 b = toViewSpace(x1, y1, z1, bob, headMounted);
                        Vec3 c = toViewSpace(x2, y2, z2, bob, headMounted);
                        Vec3 d = toViewSpace(x3, y3, z3, bob, headMounted);
                        float boost = ((shadeArgb >>> 16) & 0xFF) / 255.0f;
                        int ux = Math.round(u0 * CosmeticTextureAtlas.ATLAS_SIZE);
                        int uy = Math.round(v0 * CosmeticTextureAtlas.ATLAS_SIZE);
                        int uw = Math.max(1, Math.round((u1 - u0) * CosmeticTextureAtlas.ATLAS_SIZE));
                        int uh = Math.max(1, Math.round((v1 - v0) * CosmeticTextureAtlas.ATLAS_SIZE));
                        rasterizeQuad(a, b, c, d, atlas, ux, uy, uw, uh, 0, boost, true);
                    });
        }

        // Downsample 2x supersampled buffer when enabled; main menu uses lightweight single-pass rendering.
        if (supersample) {
            downsample2x2();
        }

        if (reusableOut == null || reusableOut.getWidth() != width || reusableOut.getHeight() != height) {
            reusableOut = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        }
        if (reusableOut.getRaster().getDataBuffer() instanceof DataBufferInt dbi) {
            System.arraycopy(colorBuf, 0, dbi.getData(), 0, colorBuf.length);
        } else {
            reusableOut.setRGB(0, 0, width, height, colorBuf, 0, width);
        }
        return reusableOut;
    }

    private Vec3 toViewSpace(float mcX, float mcY, float mcZ, float bob, boolean headMounted) {
        Vec3 v = new Vec3(mcX * 16.0, mcY * 16.0 - 8.0 + bob, -mcZ * 16.0);
        if (headMounted) {
            v = rotateLocal(v, 0f, -8f + bob, 0f, (float) headLookPitchRad, (float) headLookYawRad, 0f);
        }
        return rotateY(v, yawRad);
    }

    private void drawGroundShadow(int accentGlowArgb, float animSeconds) {
        int baseY = (int) Math.round(cy + (16.4 / camDist) * focal);
        int rx = Math.max(32, (int) Math.round((8.2 / camDist) * focal));
        int ry = Math.max(10, rx / 4);
        int cxI = ssW / 2;
        int accR = (accentGlowArgb >>> 16) & 0xFF;
        int accG = (accentGlowArgb >>> 8) & 0xFF;
        int accB = accentGlowArgb & 0xFF;
        float pulse = 0.85f + 0.15f * (float) Math.sin(animSeconds * 2.4f);

        for (int dy = -ry; dy <= ry; dy++) {
            int py = baseY + dy;
            if (py < 0 || py >= ssH) continue;
            float ny = (float) dy / ry;
            for (int dx = -rx; dx <= rx; dx++) {
                int px = cxI + dx;
                if (px < 0 || px >= ssW) continue;
                float nx = (float) dx / rx;
                float d2 = nx * nx + ny * ny;
                if (d2 >= 1.0f) continue;
                float falloff = 1.0f - d2;
                int sa = Math.round(78 * falloff * falloff * falloff);
                int col = (sa << 24);
                if (d2 > 0.35f && d2 < 0.90f) {
                    int rimA = Math.round(20 * pulse * (1.0f - Math.abs(d2 - 0.62f) / 0.28f));
                    if (rimA > 0) {
                        int totalA = Math.min(140, sa + rimA);
                        int r = (accR * rimA) / Math.max(1, totalA);
                        int g = (accG * rimA) / Math.max(1, totalA);
                        int b = (accB * rimA) / Math.max(1, totalA);
                        col = (totalA << 24) | (r << 16) | (g << 8) | b;
                    }
                }
                ssColorBuf[py * ssW + px] = col;
            }
        }
    }

    private void downsample2x2() {
        for (int py = 0; py < height; py++) {
            int row0 = (py * 2) * ssW;
            int row1 = row0 + ssW;
            int outRow = py * width;
            for (int px = 0; px < width; px++) {
                int sx = px * 2;
                int c0 = ssColorBuf[row0 + sx];
                int c1 = ssColorBuf[row0 + sx + 1];
                int c2 = ssColorBuf[row1 + sx];
                int c3 = ssColorBuf[row1 + sx + 1];

                int a0 = (c0 >>> 24) & 0xFF;
                int a1 = (c1 >>> 24) & 0xFF;
                int a2 = (c2 >>> 24) & 0xFF;
                int a3 = (c3 >>> 24) & 0xFF;
                int sumA = a0 + a1 + a2 + a3;
                if (sumA == 0) {
                    colorBuf[outRow + px] = 0;
                    continue;
                }
                int outA = (sumA + 2) >> 2;
                int sumR = ((c0 >>> 16) & 0xFF) * a0 + ((c1 >>> 16) & 0xFF) * a1
                        + ((c2 >>> 16) & 0xFF) * a2 + ((c3 >>> 16) & 0xFF) * a3;
                int sumG = ((c0 >>> 8) & 0xFF) * a0 + ((c1 >>> 8) & 0xFF) * a1
                        + ((c2 >>> 8) & 0xFF) * a2 + ((c3 >>> 8) & 0xFF) * a3;
                int sumB = (c0 & 0xFF) * a0 + (c1 & 0xFF) * a1
                        + (c2 & 0xFF) * a2 + (c3 & 0xFF) * a3;
                int halfA = sumA >> 1;
                int outR = Math.min(255, (sumR + halfA) / sumA);
                int outG = Math.min(255, (sumG + halfA) / sumA);
                int outB = Math.min(255, (sumB + halfA) / sumA);
                colorBuf[outRow + px] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
            }
        }
    }

    private void drawHeadBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                             int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                             int tu, int tv, int dou, int dov,
                             float px, float py, float pz, boolean overlay) {
        drawTransformedBox(tex, x, y, z, w, h, d,
                px, py, pz, (float) headLookPitchRad, (float) headLookYawRad, 0f,
                1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                8, 8, 8, overlay);
    }

    private void drawSkinBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                             int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                             int tu, int tv, int dou, int dov,
                             float rx, float ry, boolean slimArms, boolean overlay) {
        int uw = Math.round(w > 6 ? 8 : (slimArms ? 3 : 4));
        drawTransformedBox(tex, x, y, z, w, h, d,
                0, 0, 0, rx, ry, 0f,
                1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                12, 4, uw, overlay);
    }

    private void drawRotatedSkinBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                                    float px, float py, float pz, float rx, float ry, float rz,
                                    int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                                    int tu, int tv, int dou, int dov,
                                    boolean overlay, boolean slimArms) {
        int uw = slimArms ? 3 : 4;
        drawTransformedBox(tex, x, y, z, w, h, d,
                px, py, pz, rx, ry, rz,
                1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                12, 4, uw, overlay);
    }

    private void drawCapeBox(BufferedImage cp, float x, float y, float z, float w, float h, float d,
                             float px, float py, float pz, float rx) {
        int cw = cp.getWidth();
        int ch = cp.getHeight();
        int unitW = Math.max(1, cw / 64);
        int unitH = Math.max(1, ch / 32);
        Vec3[] verts = boxVerts(x, y, z, w, h, d);
        for (int i = 0; i < 8; i++) {
            verts[i] = rotateLocal(verts[i], px, py, pz, rx, 0f, 0f);
            verts[i] = rotateY(verts[i], yawRad);
        }
        // Outer face (-Z): top-left/right when viewed from behind (yaw=180) so capes render upright and unmirrored.
        drawTexturedQuad(verts[1], verts[0], verts[3], verts[2], cp, 1 * unitW, 1 * unitH, 10 * unitW, 16 * unitH, 0.96f, false);
        drawTexturedQuad(verts[4], verts[5], verts[6], verts[7], cp, 12 * unitW, 1 * unitH, 10 * unitW, 16 * unitH, 0.80f, false);
        drawTexturedQuad(verts[0], verts[4], verts[7], verts[3], cp, 11 * unitW, 1 * unitH, Math.max(1, unitW), 16 * unitH, 0.86f, false);
        drawTexturedQuad(verts[5], verts[1], verts[2], verts[6], cp, 0, 1 * unitH, Math.max(1, unitW), 16 * unitH, 0.86f, false);
        drawTexturedQuad(verts[0], verts[1], verts[5], verts[4], cp, 1 * unitW, 0, 10 * unitW, Math.max(1, unitH), 0.95f, false);
        drawTexturedQuad(verts[7], verts[6], verts[2], verts[3], cp, 11 * unitW, 0, 10 * unitW, Math.max(1, unitH), 0.74f, false);
    }

    private void drawTransformedBox(BufferedImage tex,
                                    float x, float y, float z, float w, float h, float d,
                                    float px, float py, float pz, float rx, float ry, float rz,
                                    float brightnessBoost,
                                    int fu, int fv, int ru, int rv, int lu, int lv,
                                    int bu, int bv, int tu, int tv, int dou, int dov,
                                    int uh, int ud, int uvFaceW, boolean overlay) {
        Vec3[] v = boxVerts(x, y, z, w, h, d);
        boolean hasLocal = (rx != 0f || ry != 0f || rz != 0f);
        for (int i = 0; i < 8; i++) {
            if (hasLocal) v[i] = rotateLocal(v[i], px, py, pz, rx, ry, rz);
            v[i] = rotateY(v[i], yawRad);
        }

        int sw = tex.getWidth();
        int sh = tex.getHeight();
        int uScaleW = Math.max(1, sw / 64);
        int uScaleH = (sh * 2 == sw) ? Math.max(1, sh / 32) : Math.max(1, sh / 64);

        drawTexturedQuad(v[4], v[5], v[6], v[7], tex, fu * uScaleW, fv * uScaleH, uvFaceW * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        drawTexturedQuad(v[1], v[0], v[3], v[2], tex, bu * uScaleW, bv * uScaleH, uvFaceW * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        drawTexturedQuad(v[0], v[4], v[7], v[3], tex, ru * uScaleW, rv * uScaleH, ud * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        drawTexturedQuad(v[5], v[1], v[2], v[6], tex, lu * uScaleW, lv * uScaleH, ud * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        drawTexturedQuad(v[0], v[1], v[5], v[4], tex, tu * uScaleW, tv * uScaleH, uvFaceW * uScaleW, ud * uScaleH, brightnessBoost, overlay);
        drawTexturedQuad(v[7], v[6], v[2], v[3], tex, dou * uScaleW, dov * uScaleH, uvFaceW * uScaleW, ud * uScaleH, brightnessBoost, overlay);
    }

    private static Vec3[] boxVerts(float x, float y, float z, float w, float h, float d) {
        return new Vec3[]{
                new Vec3(x, y, z),
                new Vec3(x + w, y, z),
                new Vec3(x + w, y + h, z),
                new Vec3(x, y + h, z),
                new Vec3(x, y, z + d),
                new Vec3(x + w, y, z + d),
                new Vec3(x + w, y + h, z + d),
                new Vec3(x, y + h, z + d)
        };
    }

    private void drawTexturedQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, BufferedImage tex,
                                  int ux, int uy, int uw, int uh, float boost, boolean overlay) {
        rasterizeQuad(a, b, c, d, tex, ux, uy, uw, uh, 0, boost, overlay);
    }

    private void rasterizeQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                               BufferedImage tex, int ux, int uy, int uw, int uh,
                               int solidColor, float boost, boolean allowTransparency) {
        double uxv = b.x - a.x, uyv = b.y - a.y, uzv = b.z - a.z;
        double vxv = d.x - a.x, vyv = d.y - a.y, vzv = d.z - a.z;
        double nx = uyv * vzv - uzv * vyv;
        double ny = uzv * vxv - uxv * vzv;
        double nz = uxv * vyv - uyv * vxv;
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6) return;
        nx /= len;
        ny /= len;
        nz /= len;

        if (!allowTransparency && nz < -0.05) return;

        // Panorama-matched atmospheric key light + soft ambient fill + subtle Fresnel accent rim wrap
        double absNz = Math.abs(nz);
        double lightDot = nx * 0.24 - ny * 0.52 + absNz * 0.78;
        float shade = (float) Math.max(0.68, Math.min(1.06, 0.78 + lightDot * 0.25)) * boost;
        float rimMix = (float) Math.max(0.0, Math.min(0.11, (1.0 - absNz) * 0.11));

        double paX = cx + (a.x / (camDist - a.z)) * focal;
        double paY = cy + (a.y / (camDist - a.z)) * focal;
        double pbX = cx + (b.x / (camDist - b.z)) * focal;
        double pbY = cy + (b.y / (camDist - b.z)) * focal;
        double pcX = cx + (c.x / (camDist - c.z)) * focal;
        double pcY = cy + (c.y / (camDist - c.z)) * focal;
        double pdX = cx + (d.x / (camDist - d.z)) * focal;
        double pdY = cy + (d.y / (camDist - d.z)) * focal;

        rasterizeTri(paX, paY, a.z, 0, 0,
                pbX, pbY, b.z, 1, 0,
                pcX, pcY, c.z, 1, 1,
                tex, ux, uy, uw, uh, solidColor, shade, rimMix, allowTransparency);
        rasterizeTri(paX, paY, a.z, 0, 0,
                pcX, pcY, c.z, 1, 1,
                pdX, pdY, d.z, 0, 1,
                tex, ux, uy, uw, uh, solidColor, shade, rimMix, allowTransparency);
    }

    private static int[] getCachedPixels(BufferedImage tex) {
        if (tex == null) return null;
        if (tex.getType() == BufferedImage.TYPE_INT_ARGB && tex.getRaster().getDataBuffer() instanceof DataBufferInt dbi) {
            return dbi.getData();
        }
        synchronized (PIXEL_CACHE) {
            int[] cached = PIXEL_CACHE.get(tex);
            if (cached != null) return cached;
            int w = tex.getWidth();
            int h = tex.getHeight();
            int[] data = tex.getRGB(0, 0, w, h, null, 0, w);
            PIXEL_CACHE.put(tex, data);
            return data;
        }
    }

    private void rasterizeTri(
            double x0, double y0, double z0, double u0, double v0,
            double x1, double y1, double z1, double u1, double v1,
            double x2, double y2, double z2, double u2, double v2,
            BufferedImage tex, int tx, int ty, int tw, int th,
            int solidColor, float shade, float rimMix, boolean allowTransparency
    ) {
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(ssW - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(ssH - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) return;
        double area = edge(x0, y0, x1, y1, x2, y2);
        if (Math.abs(area) < 1e-4) return;
        double invArea = 1.0 / area;

        double iw0 = 1.0 / Math.max(4.0, camDist - z0);
        double iw1 = 1.0 / Math.max(4.0, camDist - z1);
        double iw2 = 1.0 / Math.max(4.0, camDist - z2);
        int texW = tex != null ? tex.getWidth() : 0;
        int texH = tex != null ? tex.getHeight() : 0;
        int[] texPixels = tex != null ? getCachedPixels(tex) : null;
        int rimR = (rimGlowRgb >>> 16) & 0xFF;
        int rimG = (rimGlowRgb >>> 8) & 0xFF;
        int rimB = rimGlowRgb & 0xFF;

        double w0Dx = (y2 - y1) * invArea;
        double w0Dy = -(x2 - x1) * invArea;
        double w1Dx = (y0 - y2) * invArea;
        double w1Dy = -(x0 - x2) * invArea;
        double w2Dx = (y1 - y0) * invArea;
        double w2Dy = -(x1 - x0) * invArea;

        double startSx = minX + 0.5;
        double startSy = minY + 0.5;
        double w0Row = edge(x1, y1, x2, y2, startSx, startSy) * invArea;
        double w1Row = edge(x2, y2, x0, y0, startSx, startSy) * invArea;
        double w2Row = edge(x0, y0, x1, y1, startSx, startSy) * invArea;

        double u0w = u0 * iw0, u1w = u1 * iw1, u2w = u2 * iw2;
        double v0w = v0 * iw0, v1w = v1 * iw1, v2w = v2 * iw2;

        for (int py = minY; py <= maxY; py++) {
            double w0 = w0Row;
            double w1 = w1Row;
            double w2 = w2Row;
            int rowIdx = py * ssW;
            for (int px = minX; px <= maxX; px++) {
                if (w0 >= -1e-4 && w1 >= -1e-4 && w2 >= -1e-4) {
                    double wSum = w0 * iw0 + w1 * iw1 + w2 * iw2;
                    double invW = 1.0 / wSum;
                    float depth = (float) invW;
                    int idx = rowIdx + px;
                    if (depth < ssDepthBuf[idx]) {
                        int raw;
                        if (texPixels != null) {
                            double u = (w0 * u0w + w1 * u1w + w2 * u2w) * invW;
                            double vv = (w0 * v0w + w1 * v1w + w2 * v2w) * invW;
                            int ix = Math.max(0, Math.min(texW - 1, tx + Math.min(Math.max(0, tw - 1), (int) (u * tw))));
                            int iy = Math.max(0, Math.min(texH - 1, ty + Math.min(Math.max(0, th - 1), (int) (vv * th))));
                            raw = texPixels[iy * texW + ix];
                        } else {
                            raw = solidColor;
                        }

                        int alpha = (raw >>> 24) & 0xFF;
                        if (alpha >= 18) {
                            int r = Math.min(255, Math.max(0, Math.round(((raw >>> 16) & 0xFF) * shade)));
                            int g = Math.min(255, Math.max(0, Math.round(((raw >>> 8) & 0xFF) * shade)));
                            int b = Math.min(255, Math.max(0, Math.round((raw & 0xFF) * shade)));
                            if (rimMix > 0.01f) {
                                r = Math.round(r + (rimR - r) * rimMix);
                                g = Math.round(g + (rimG - g) * rimMix);
                                b = Math.round(b + (rimB - b) * rimMix);
                            }
                            int shaded = (alpha << 24) | (r << 16) | (g << 8) | b;

                            if (allowTransparency && alpha < 245) {
                                ssColorBuf[idx] = blendArgb(ssColorBuf[idx], shaded);
                            } else {
                                ssDepthBuf[idx] = depth;
                                ssColorBuf[idx] = shaded | 0xFF000000;
                            }
                        }
                    }
                }
                w0 += w0Dx;
                w1 += w1Dx;
                w2 += w2Dx;
            }
            w0Row += w0Dy;
            w1Row += w1Dy;
            w2Row += w2Dy;
        }
    }

    private static double edge(double ax, double ay, double bx, double by, double px, double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static Vec3 rotateLocal(Vec3 v, float px, float py, float pz, float rx, float ry, float rz) {
        double x = v.x - px, y = v.y - py, z = v.z - pz;
        if (rx != 0f) {
            double c = Math.cos(rx), s = Math.sin(rx);
            double ny = y * c - z * s;
            double nz = y * s + z * c;
            y = ny;
            z = nz;
        }
        if (ry != 0f) {
            double c = Math.cos(ry), s = Math.sin(ry);
            double nx = x * c + z * s;
            double nz = -x * s + z * c;
            x = nx;
            z = nz;
        }
        if (rz != 0f) {
            double c = Math.cos(rz), s = Math.sin(rz);
            double nx = x * c - y * s;
            double ny = x * s + y * c;
            x = nx;
            y = ny;
        }
        return new Vec3(x + px, y + py, z + pz);
    }

    private static Vec3 rotateY(Vec3 v, double rad) {
        double c = Math.cos(rad), s = Math.sin(rad);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    private static int blendArgb(int dst, int src) {
        int sa = (src >>> 24) & 0xFF;
        if (sa >= 250) return src;
        if (sa <= 0) return dst;
        int da = (dst >>> 24) & 0xFF;
        if (da <= 0) return src;
        int inv = 255 - sa;
        int r = (((src >>> 16) & 0xFF) * sa + ((dst >>> 16) & 0xFF) * inv) / 255;
        int g = (((src >>> 8) & 0xFF) * sa + ((dst >>> 8) & 0xFF) * inv) / 255;
        int b = ((src & 0xFF) * sa + (dst & 0xFF) * inv) / 255;
        int a = Math.min(255, sa + (da * inv) / 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lerpArgb(int a, int b, float t) {
        int a1 = (a >>> 24) & 0xFF, r1 = (a >>> 16) & 0xFF, g1 = (a >>> 8) & 0xFF, b1 = a & 0xFF;
        int a2 = (b >>> 24) & 0xFF, r2 = (b >>> 16) & 0xFF, g2 = (b >>> 8) & 0xFF, b2 = b & 0xFF;
        int oa = Math.max(0, Math.min(255, Math.round(a1 + (a2 - a1) * t)));
        int or = Math.max(0, Math.min(255, Math.round(r1 + (r2 - r1) * t)));
        int og = Math.max(0, Math.min(255, Math.round(g1 + (g2 - g1) * t)));
        int ob = Math.max(0, Math.min(255, Math.round(b1 + (b2 - b1) * t)));
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    private static BufferedImage defaultAgentSkin() {
        if (fallbackSkinCache != null) return fallbackSkinCache;
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 0, 8, 32, 8, 0xFFDFB092);
        fillRect(img, 8, 0, 8, 8, 0xFF202637);
        fillRect(img, 16, 0, 8, 8, 0xFFCC9B7D);
        fillRect(img, 8, 8, 8, 2, 0xFF202637);
        fillRect(img, 0, 8, 8, 3, 0xFF202637);
        fillRect(img, 16, 8, 8, 3, 0xFF202637);
        fillRect(img, 24, 8, 8, 8, 0xFF202637);
        img.setRGB(9, 12, 0xFFFFFFFF);
        img.setRGB(10, 12, 0xFF38BDF8);
        img.setRGB(13, 12, 0xFF38BDF8);
        img.setRGB(14, 12, 0xFFFFFFFF);
        fillRect(img, 11, 14, 2, 1, 0xFF9F6C56);

        fillRect(img, 16, 20, 24, 12, 0xFF1A2234);
        fillRect(img, 20, 16, 16, 4, 0xFF151C2B);
        fillRect(img, 22, 22, 4, 4, 0xFFF59E0B);
        fillRect(img, 23, 23, 2, 2, 0xFFFDE68A);

        fillRect(img, 40, 20, 16, 9, 0xFF222C42);
        fillRect(img, 40, 29, 16, 3, 0xFFDFB092);
        fillRect(img, 44, 16, 8, 4, 0xFF222C42);
        fillRect(img, 32, 52, 16, 9, 0xFF222C42);
        fillRect(img, 32, 61, 16, 3, 0xFFDFB092);
        fillRect(img, 36, 48, 8, 4, 0xFF222C42);

        fillRect(img, 0, 20, 16, 10, 0xFF111827);
        fillRect(img, 0, 30, 16, 2, 0xFF090D16);
        fillRect(img, 4, 16, 8, 4, 0xFF111827);
        fillRect(img, 16, 52, 16, 10, 0xFF111827);
        fillRect(img, 16, 62, 16, 2, 0xFF090D16);
        fillRect(img, 20, 48, 8, 4, 0xFF111827);

        fallbackSkinCache = img;
        return img;
    }

    private static BufferedImage defaultCapeTex(int accent) {
        if (lastDefaultCapeImg != null && lastDefaultCapeAccent == accent) {
            return lastDefaultCapeImg;
        }
        BufferedImage cp = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fillRect(cp, 0, 0, 24, 18, 0xFF141B2D);
        fillRect(cp, 1, 1, 10, 16, lerpArgb(0xFF141B2D, accent | 0xFF000000, 0.28f));
        fillRect(cp, 4, 4, 4, 5, accent | 0xFF000000);
        lastDefaultCapeAccent = accent;
        lastDefaultCapeImg = cp;
        return cp;
    }

    private static void fillRect(BufferedImage img, int x, int y, int w, int h, int argb) {
        for (int yy = y; yy < y + h && yy < img.getHeight(); yy++) {
            for (int xx = x; xx < x + w && xx < img.getWidth(); xx++) {
                img.setRGB(xx, yy, argb);
            }
        }
    }

    private record Vec3(double x, double y, double z) {
    }
}
