package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Software Z-buffered 3D perspective renderer for Minecraft player skins, animated capes,
 * and LowCore PRO 3D accessories (Halo, Crown, Dragon Wings, Angel Wings, Shoulder Companion).
 * Produces crisp ARGB BufferedImages ready for GPU upload in Main Menu & Wardrobe.
 */
public final class Player3DRenderer {
    public static final int DEFAULT_W = 220;
    public static final int DEFAULT_H = 280;

    private static BufferedImage fallbackSkinCache;
    private static BufferedImage lastAvatarSkinRef;
    private static int lastAvatarSize = -1;
    private static BufferedImage lastAvatarImg;

    private final int width;
    private final int height;
    private final int[] colorBuf;
    private final float[] depthBuf;

    // Camera transform & projection constants
    private double yawRad;
    private double headLookYawRad;
    private double headLookPitchRad;
    private double cx, cy, focal;

    public Player3DRenderer() {
        this(DEFAULT_W, DEFAULT_H);
    }

    public Player3DRenderer(int width, int height) {
        this.width = width;
        this.height = height;
        this.colorBuf = new int[width * height];
        this.depthBuf = new float[width * height];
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
        Arrays.fill(colorBuf, 0);
        Arrays.fill(depthBuf, Float.MAX_VALUE);

        BufferedImage texSkin = (skin != null && skin.getWidth() >= 64 && skin.getHeight() >= 32)
                ? skin
                : defaultAgentSkin();

        this.yawRad = Math.toRadians(yawDeg);
        this.headLookYawRad = Math.toRadians(Math.max(-22f, Math.min(22f, lookYawDeg)));
        this.headLookPitchRad = Math.toRadians(Math.max(-16f, Math.min(16f, lookPitchDeg)));
        this.cx = width * 0.5;
        this.cy = height * 0.52;
        this.focal = height * 1.48;

        // Subtle pedestal shadow + accent rim glow on ground plane (model Y = +16.2)
        drawGroundShadow(accentGlowArgb, animSeconds);

        float bob = (float) Math.sin(animSeconds * 2.2) * 0.25f;
        float breath = (float) Math.sin(animSeconds * 2.2) * 0.04f;
        float flap = (float) Math.sin(animSeconds * 3.8);

        // Model coordinates centered at torso center:
        // X: -right / +left (-1 unit = 1 MC skin pixel), Y: -up / +down, Z: +camera-facing / -back
        // Wait: to keep standard Minecraft skin UV orientation simple:
        // Y: -16 (top of head) .. -8 (neck) .. +4 (hips) .. +16 (boots)
        float armW = slimArms ? 3.0f : 4.0f;
        float armOffX = slimArms ? 5.5f : 6.0f;
        float armSw = (float) Math.sin(animSeconds * 1.6) * 0.05f;

        // 1. Torso (-4..4 X, -8..4 Y, -2..2 Z)
        drawSkinBox(texSkin, -4, -8 + bob, -2, 8, 12, 4,
                20, 20, 16, 20, 28, 20, 32, 20, 20, 16, 28, 16,
                0, 0, false, false);
        // Jacket overlay (only if 64x64+)
        if (texSkin.getHeight() >= texSkin.getWidth()) {
            drawSkinBox(texSkin, -4.35f, -8.35f + bob, -2.35f, 8.7f, 12.7f, 4.7f,
                    20, 36, 16, 36, 28, 36, 32, 36, 20, 32, 28, 32,
                    0, 0, false, true);
        }

        // 2. Legs (-4..0 and 0..4 X, +4..+16 Y, -2..2 Z)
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

        // 3. Arms with gentle idle sway
        drawRotatedSkinBox(texSkin, -4 - armW, -8 + bob, -2, armW, 12, 4,
                -armOffX, -6 + bob, 0, -(armSw + breath), 0, (float) (0.04 + breath * 0.5),
                44, 20, 40, 20, slimArms ? 47 : 48, 20, slimArms ? 51 : 52, 20, 44, 16, slimArms ? 47 : 48, 16,
                false, slimArms);
        drawRotatedSkinBox(texSkin, 4, -8 + bob, -2, armW, 12, 4,
                armOffX, -6 + bob, 0, armSw + breath, 0, (float) -(0.04 + breath * 0.5),
                36, 52, 32, 52, slimArms ? 39 : 40, 52, slimArms ? 43 : 44, 52, 36, 48, slimArms ? 39 : 40, 48,
                false, slimArms);
        if (texSkin.getHeight() >= texSkin.getWidth()) {
            drawRotatedSkinBox(texSkin, -4 - armW - 0.3f, -8.3f + bob, -2.3f, armW + 0.6f, 12.6f, 4.6f,
                    -armOffX, -6 + bob, 0, -(armSw + breath), 0, (float) (0.04 + breath * 0.5),
                    44, 36, 40, 36, slimArms ? 47 : 48, 36, slimArms ? 51 : 52, 36, 44, 32, slimArms ? 47 : 48, 32,
                    true, slimArms);
            drawRotatedSkinBox(texSkin, 3.7f, -8.3f + bob, -2.3f, armW + 0.6f, 12.6f, 4.6f,
                    armOffX, -6 + bob, 0, armSw + breath, 0, (float) -(0.04 + breath * 0.5),
                    52, 52, 48, 52, slimArms ? 55 : 56, 52, slimArms ? 59 : 60, 52, 52, 48, slimArms ? 55 : 56, 48,
                    true, slimArms);
        }

        // 4. Head + Hat with subtle gaze tracking
        drawHeadBox(texSkin, -4, -16 + bob, -4, 8, 8, 8,
                8, 8, 0, 8, 16, 8, 24, 8, 8, 0, 16, 0,
                0, -8 + bob, 0, false);
        drawHeadBox(texSkin, -4.45f, -16.45f + bob, -4.45f, 8.9f, 8.9f, 8.9f,
                40, 8, 32, 8, 48, 8, 56, 8, 40, 0, 48, 0,
                0, -8 + bob, 0, true);

        // 5. Cape (attached behind upper back at Z = -2.1)
        if (showCape) {
            BufferedImage cp = cape != null ? cape : defaultCapeTex(accentGlowArgb);
            float capeTilt = 0.22f + Math.abs((float) Math.sin(animSeconds * 1.9)) * 0.09f;
            drawCapeBox(cp, -5, -7.8f + bob, -3.1f, 10, 16, 1.0f,
                    0, -7.8f + bob, -2.1f, capeTilt);
        }

        // 6. 3D PRO Accessories attached to head or torso
        if (accessoryId > 0) {
            drawAccessory(accessoryId, accessoryArgb | 0xFF000000, bob, flap, animSeconds);
        }

        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, width, height, colorBuf, 0, width);
        return out;
    }

    private void drawGroundShadow(int accentGlowArgb, float animSeconds) {
        int baseY = (int) Math.round(cy + (16.5 / 54.0) * focal);
        int rx = Math.max(18, (int) Math.round((8.5 / 54.0) * focal));
        int ry = Math.max(6, rx / 4);
        int cxI = width / 2;
        int accR = (accentGlowArgb >>> 16) & 0xFF;
        int accG = (accentGlowArgb >>> 8) & 0xFF;
        int accB = accentGlowArgb & 0xFF;
        float pulse = 0.85f + 0.15f * (float) Math.sin(animSeconds * 2.4f);

        for (int dy = -ry; dy <= ry; dy++) {
            int py = baseY + dy;
            if (py < 0 || py >= height) continue;
            float ny = (float) dy / ry;
            for (int dx = -rx; dx <= rx; dx++) {
                int px = cxI + dx;
                if (px < 0 || px >= width) continue;
                float nx = (float) dx / rx;
                float d2 = nx * nx + ny * ny;
                if (d2 > 1.0f) continue;
                float falloff = (1.0f - d2);
                int sa = Math.round(135 * falloff * falloff);
                int col = (sa << 24);
                if (d2 > 0.35f && d2 < 0.92f) {
                    int rimA = Math.round(36 * pulse * (1.0f - Math.abs(d2 - 0.65f) / 0.3f));
                    if (rimA > 0) {
                        int totalA = Math.min(220, sa + rimA);
                        int r = (accR * rimA) / Math.max(1, totalA);
                        int g = (accG * rimA) / Math.max(1, totalA);
                        int b = (accB * rimA) / Math.max(1, totalA);
                        col = (totalA << 24) | (r << 16) | (g << 8) | b;
                    }
                }
                int idx = py * width + px;
                colorBuf[idx] = col;
            }
        }
    }

    private void drawAccessory(int style, int argb, float bob, float flap, float anim) {
        int hi = lerpArgb(argb, 0xFFFFFFFF, 0.38f);
        int dark = lerpArgb(argb, 0xFF0A0F1D, 0.48f);
        switch (style) {
            case 1 -> {
                // Halo: segmented 3D glowing ring above head
                double ringY = -20.2 + bob + Math.sin(anim * 3.0) * 0.4;
                int segs = 12;
                double rad = 4.6;
                for (int i = 0; i < segs; i++) {
                    double a0 = (i / (double) segs) * Math.PI * 2.0 + anim * 0.6;
                    double a1 = ((i + 1) / (double) segs) * Math.PI * 2.0 + anim * 0.6;
                    float x0 = (float) (Math.cos(a0) * rad), z0 = (float) (Math.sin(a0) * rad);
                    float x1 = (float) (Math.cos(a1) * rad), z1 = (float) (Math.sin(a1) * rad);
                    float mx = (x0 + x1) * 0.5f, mz = (z0 + z1) * 0.5f;
                    drawSolidHeadAttachedBox(mx - 0.85f, (float) ringY - 0.45f, mz - 0.85f,
                            1.7f, 0.9f, 1.7f, (i % 2 == 0) ? argb : hi, bob, 1.0f);
                }
            }
            case 2 -> {
                // Royal Crown sitting squarely atop head
                float baseY = -17.6f + bob;
                drawSolidHeadAttachedBox(-4.2f, baseY, -4.2f, 8.4f, 1.7f, 8.4f, argb, bob, 0.95f);
                // Corner & mid spires
                float[][] spires = {
                        {-4.2f, -4.2f}, {-0.8f, -4.2f}, {2.6f, -4.2f},
                        {-4.2f, -0.8f}, {2.6f, -0.8f},
                        {-4.2f, 2.6f}, {-0.8f, 2.6f}, {2.6f, 2.6f}
                };
                for (int i = 0; i < spires.length; i++) {
                    float h = (i == 1 || i == 6) ? 2.4f : 1.8f;
                    drawSolidHeadAttachedBox(spires[i][0], baseY - h, spires[i][1], 1.6f, h, 1.6f, hi, bob, 0.95f);
                }
                // Center crimson velvet cap + front gems
                drawSolidHeadAttachedBox(-3.2f, baseY - 0.4f, -3.2f, 6.4f, 0.7f, 6.4f, lerpArgb(0xFF7F1D1D, argb, 0.35f), bob, 0.9f);
                drawSolidHeadAttachedBox(-0.8f, baseY + 0.35f, 3.85f, 1.6f, 1.1f, 0.55f, 0xFF38BDF8, bob, 1.0f);
                drawSolidHeadAttachedBox(-3.3f, baseY + 0.4f, 3.8f, 1.1f, 0.9f, 0.5f, 0xFF10B981, bob, 1.0f);
                drawSolidHeadAttachedBox(2.2f, baseY + 0.4f, 3.8f, 1.1f, 0.9f, 0.5f, 0xFFF43F5E, bob, 1.0f);
            }
            case 3 -> {
                // Dragon Wings (swept skeletal spars + tinted leather membrane)
                for (int side = -1; side <= 1; side += 2) {
                    double yawOff = side * (0.38 + flap * 0.10);
                    float anchorX = side * 2.2f;
                    float anchorY = -5.5f + bob;
                    float anchorZ = -2.2f;
                    for (int seg = 0; seg < 4; seg++) {
                        float span = 2.6f + seg * 2.8f;
                        float lift = -2.5f + seg * 0.6f + (seg == 1 ? -1.4f : 0f);
                        float memH = 7.8f - seg * 1.3f;
                        double wx = anchorX + side * span * Math.cos(yawOff);
                        double wz = anchorZ - span * Math.sin(Math.abs(yawOff)) - 0.8;
                        // Top bone spar
                        drawSolidBox((float) wx - 1.3f, anchorY + lift - 0.6f, (float) wz - 0.45f,
                                2.8f, 1.1f, 0.9f, dark, 0.95f);
                        // Wing membrane
                        drawSolidBox((float) wx - 1.3f, anchorY + lift + 0.4f, (float) wz - 0.3f,
                                2.8f, memH, 0.6f, seg % 2 == 0 ? argb : lerpArgb(argb, dark, 0.35f), 0.9f);
                    }
                }
            }
            case 4 -> {
                // Angel Wings (layered curved white/tinted feathers)
                int ridge = lerpArgb(0xFFFFFFFF, argb, 0.3f);
                int mid = lerpArgb(0xFFF1F5F9, argb, 0.65f);
                for (int side = -1; side <= 1; side += 2) {
                    double yawOff = side * (0.34 + flap * 0.08);
                    float anchorX = side * 2.1f;
                    float anchorY = -5.8f + bob;
                    float anchorZ = -2.2f;
                    for (int seg = 0; seg < 4; seg++) {
                        float span = 2.2f + seg * 2.5f;
                        float lift = -0.8f - seg * 1.15f;
                        float h = 8.4f - seg * 1.2f;
                        double wx = anchorX + side * span * Math.cos(yawOff);
                        double wz = anchorZ - span * Math.sin(Math.abs(yawOff)) - 0.7;
                        drawSolidBox((float) wx - 1.25f, anchorY + lift, (float) wz - 0.4f,
                                2.7f, h * 0.35f, 0.8f, ridge, 1.0f);
                        drawSolidBox((float) wx - 1.2f, anchorY + lift + h * 0.32f, (float) wz - 0.35f,
                                2.5f, h * 0.36f, 0.7f, mid, 0.95f);
                        drawSolidBox((float) wx - 1.1f, anchorY + lift + h * 0.65f, (float) wz - 0.3f,
                                2.3f, h * 0.35f, 0.65f, argb, 0.9f);
                    }
                }
            }
            case 5 -> {
                // Shoulder Companion hovering beside right shoulder
                float cBob = (float) Math.sin(anim * 3.4) * 0.8f;
                float sx = -7.6f;
                float sy = -11.4f + bob + cBob;
                float sz = 0.4f;
                drawSolidBox(sx - 2.0f, sy - 2.0f, sz - 2.0f, 4.0f, 4.0f, 4.0f, argb, 0.95f);
                // Little ears/horns
                drawSolidBox(sx - 2.1f, sy - 3.2f, sz - 0.8f, 1.2f, 1.3f, 1.2f, hi, 0.95f);
                drawSolidBox(sx + 0.9f, sy - 3.2f, sz - 0.8f, 1.2f, 1.3f, 1.2f, hi, 0.95f);
                // Glowing cyan eyes facing forward
                drawSolidBox(sx - 1.4f, sy - 0.4f, sz + 1.8f, 0.9f, 0.9f, 0.4f, 0xFFE0F2FE, 1.0f);
                drawSolidBox(sx + 0.5f, sy - 0.4f, sz + 1.8f, 0.9f, 0.9f, 0.4f, 0xFFE0F2FE, 1.0f);
                // Tiny scarf/body
                drawSolidBox(sx - 1.4f, sy + 2.0f, sz - 1.4f, 2.8f, 2.2f, 2.8f, dark, 0.9f);
            }
        }
    }

    private void drawSolidHeadAttachedBox(float x, float y, float z, float w, float h, float d,
                                          int col, float bob, float brightnessBoost) {
        drawTransformedBox(null, x, y, z, w, h, d,
                0, -8 + bob, 0,
                (float) headLookPitchRad, (float) headLookYawRad, 0f,
                col, brightnessBoost,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                1, 1, 1, 1, false);
    }

    private void drawSolidBox(float x, float y, float z, float w, float h, float d,
                              int col, float brightnessBoost) {
        drawTransformedBox(null, x, y, z, w, h, d,
                0, 0, 0, 0f, 0f, 0f,
                col, brightnessBoost,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                1, 1, 1, 1, false);
    }

    private void drawHeadBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                             int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                             int tu, int tv, int dou, int dov,
                             float px, float py, float pz, boolean overlay) {
        drawTransformedBox(tex, x, y, z, w, h, d,
                px, py, pz, (float) headLookPitchRad, (float) headLookYawRad, 0f,
                0, 1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                8, 8, 8, 8, overlay);
    }

    private void drawSkinBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                             int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                             int tu, int tv, int dou, int dov,
                             float rx, float ry, boolean slimArms, boolean overlay) {
        int uw = Math.round(w > 6 ? 8 : (slimArms ? 3 : 4));
        int uh = Math.round(h > 10 ? 12 : 12);
        int ud = 4;
        drawTransformedBox(tex, x, y, z, w, h, d,
                0, 0, 0, rx, ry, 0f,
                0, 1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                uw, uh, ud, uw, overlay);
    }

    private void drawRotatedSkinBox(BufferedImage tex, float x, float y, float z, float w, float h, float d,
                                    float px, float py, float pz, float rx, float ry, float rz,
                                    int fu, int fv, int ru, int rv, int lu, int lv, int bu, int bv,
                                    int tu, int tv, int dou, int dov,
                                    boolean overlay, boolean slimArms) {
        int uw = slimArms ? 3 : 4;
        drawTransformedBox(tex, x, y, z, w, h, d,
                px, py, pz, rx, ry, rz,
                0, 1.0f,
                fu, fv, ru, rv, lu, lv, bu, bv, tu, tv, dou, dov,
                uw, 12, 4, uw, overlay);
    }

    private void drawCapeBox(BufferedImage cp, float x, float y, float z, float w, float h, float d,
                             float px, float py, float pz, float rx) {
        int cw = cp.getWidth();
        int ch = cp.getHeight();
        int unitW = Math.max(1, cw / 64);
        int unitH = Math.max(1, ch / 32);
        // Minecraft cape sheet layout (64x32 scaled):
        // Front face (facing away from back, visible from rear): u=1..11, v=1..17
        // Inner face: u=12..22, v=1..17
        // Edges: u=0..1, v=1..17 (left), u=11..12, v=1..17 (right)
        Vec3[] verts = boxVerts(x, y, z, w, h, d);
        for (int i = 0; i < 8; i++) {
            verts[i] = rotateLocal(verts[i], px, py, pz, rx, 0f, 0f);
            verts[i] = rotateY(verts[i], yawRad);
        }
        // In our model space, player faces +Z, cape back faces -Z!
        // Back quad (-Z): vertices 0,1,2,3; Front quad (+Z): 4,5,6,7
        // Front of cape (player back): UV (1,1,10,16) on -Z quad
        drawTexturedQuad(verts[3], verts[2], verts[1], verts[0], cp, 1 * unitW, 1 * unitH, 10 * unitW, 16 * unitH, 0.96f, false);
        // Inner cape facing player back (+Z): UV (12,1,10,16)
        drawTexturedQuad(verts[4], verts[5], verts[6], verts[7], cp, 12 * unitW, 1 * unitH, 10 * unitW, 16 * unitH, 0.78f, false);
        // Right/Left edges
        drawTexturedQuad(verts[0], verts[4], verts[7], verts[3], cp, 0, 1 * unitH, Math.max(1, unitW), 16 * unitH, 0.85f, false);
        drawTexturedQuad(verts[5], verts[1], verts[2], verts[6], cp, 11 * unitW, 1 * unitH, Math.max(1, unitW), 16 * unitH, 0.85f, false);
        // Top/Bottom edges
        drawTexturedQuad(verts[0], verts[1], verts[5], verts[4], cp, 1 * unitW, 0, 10 * unitW, Math.max(1, unitH), 0.95f, false);
        drawTexturedQuad(verts[7], verts[6], verts[2], verts[3], cp, 11 * unitW, 0, 10 * unitW, Math.max(1, unitH), 0.72f, false);
    }

    private void drawTransformedBox(BufferedImage tex,
                                    float x, float y, float z, float w, float h, float d,
                                    float px, float py, float pz, float rx, float ry, float rz,
                                    int solidColor, float brightnessBoost,
                                    int fu, int fv, int ru, int rv, int lu, int lv,
                                    int bu, int bv, int tu, int tv, int dou, int dov,
                                    int uw, int uh, int ud, int uvFaceW, boolean overlay) {
        Vec3[] v = boxVerts(x, y, z, w, h, d);
        boolean hasLocal = (rx != 0f || ry != 0f || rz != 0f);
        for (int i = 0; i < 8; i++) {
            if (hasLocal) v[i] = rotateLocal(v[i], px, py, pz, rx, ry, rz);
            v[i] = rotateY(v[i], yawRad);
        }

        if (tex == null) {
            // 6 solid shaded quads
            drawSolidQuad(v[4], v[5], v[6], v[7], solidColor, brightnessBoost); // +Z front
            drawSolidQuad(v[1], v[0], v[3], v[2], solidColor, brightnessBoost); // -Z back
            drawSolidQuad(v[0], v[4], v[7], v[3], solidColor, brightnessBoost); // -X right
            drawSolidQuad(v[5], v[1], v[2], v[6], solidColor, brightnessBoost); // +X left
            drawSolidQuad(v[0], v[1], v[5], v[4], solidColor, brightnessBoost); // -Y top
            drawSolidQuad(v[7], v[6], v[2], v[3], solidColor, brightnessBoost); // +Y bottom
            return;
        }

        int sw = tex.getWidth();
        int sh = tex.getHeight();
        int uScaleW = Math.max(1, sw / 64);
        int uScaleH = Math.max(1, sh / 64);
        if (sh * 2 == sw) uScaleH = Math.max(1, sh / 32);

        // Front (+Z)
        drawTexturedQuad(v[4], v[5], v[6], v[7], tex, fu * uScaleW, fv * uScaleH, uvFaceW * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        // Back (-Z)
        drawTexturedQuad(v[1], v[0], v[3], v[2], tex, bu * uScaleW, bv * uScaleH, uvFaceW * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        // Right (-X)
        drawTexturedQuad(v[0], v[4], v[7], v[3], tex, ru * uScaleW, rv * uScaleH, ud * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        // Left (+X)
        drawTexturedQuad(v[5], v[1], v[2], v[6], tex, lu * uScaleW, lv * uScaleH, ud * uScaleW, uh * uScaleH, brightnessBoost, overlay);
        // Top (-Y)
        drawTexturedQuad(v[0], v[1], v[5], v[4], tex, tu * uScaleW, tv * uScaleH, uvFaceW * uScaleW, ud * uScaleH, brightnessBoost, overlay);
        // Bottom (+Y)
        drawTexturedQuad(v[7], v[6], v[2], v[3], tex, dou * uScaleW, dov * uScaleH, uvFaceW * uScaleW, ud * uScaleH, brightnessBoost, overlay);
    }

    private static Vec3[] boxVerts(float x, float y, float z, float w, float h, float d) {
        return new Vec3[]{
                new Vec3(x, y, z),             // 0: -X -Y -Z (top-right-back)
                new Vec3(x + w, y, z),         // 1: +X -Y -Z (top-left-back)
                new Vec3(x + w, y + h, z),     // 2: +X +Y -Z (bot-left-back)
                new Vec3(x, y + h, z),         // 3: -X +Y -Z (bot-right-back)
                new Vec3(x, y, z + d),         // 4: -X -Y +Z (top-right-front)
                new Vec3(x + w, y, z + d),     // 5: +X -Y +Z (top-left-front)
                new Vec3(x + w, y + h, z + d), // 6: +X +Y +Z (bot-left-front)
                new Vec3(x, y + h, z + d)      // 7: -X +Y +Z (bot-right-front)
        };
    }

    private void drawSolidQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb, float boost) {
        rasterizeQuad(a, b, c, d, null, 0, 0, 1, 1, argb, boost, false);
    }

    private void drawTexturedQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, BufferedImage tex,
                                  int ux, int uy, int uw, int uh, float boost, boolean overlay) {
        rasterizeQuad(a, b, c, d, tex, ux, uy, uw, uh, 0, boost, overlay);
    }

    private void rasterizeQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                               BufferedImage tex, int ux, int uy, int uw, int uh,
                               int solidColor, float boost, boolean allowTransparency) {
        // Compute face normal in view space (after rotation, camera sits at Z = +54 looking toward -Z)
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

        // Back-face cull for solid body parts (overlays/capes render two-sided if facing away)
        if (!allowTransparency && nz < -0.05) return;

        // Soft top-front-right Minecraft directional key light + ambient fill
        double lightDot = nx * 0.25 - ny * 0.55 + nz * 0.78;
        float shade = (float) Math.max(0.58, Math.min(1.06, 0.72 + lightDot * 0.30)) * boost;

        double camDist = 54.0;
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
                tex, ux, uy, uw, uh, solidColor, shade, allowTransparency);
        rasterizeTri(paX, paY, a.z, 0, 0,
                pcX, pcY, c.z, 1, 1,
                pdX, pdY, d.z, 0, 1,
                tex, ux, uy, uw, uh, solidColor, shade, allowTransparency);
    }

    private void rasterizeTri(
            double x0, double y0, double z0, double u0, double v0,
            double x1, double y1, double z1, double u1, double v1,
            double x2, double y2, double z2, double u2, double v2,
            BufferedImage tex, int tx, int ty, int tw, int th,
            int solidColor, float shade, boolean allowTransparency
    ) {
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        double area = edge(x0, y0, x1, y1, x2, y2);
        if (Math.abs(area) < 1e-4) return;
        double invArea = 1.0 / area;
        double camDist = 54.0;

        // Perspective-correct Z interpolation weights (1 / (camDist - z))
        double iw0 = 1.0 / Math.max(4.0, camDist - z0);
        double iw1 = 1.0 / Math.max(4.0, camDist - z1);
        double iw2 = 1.0 / Math.max(4.0, camDist - z2);
        int texW = tex != null ? tex.getWidth() : 0;
        int texH = tex != null ? tex.getHeight() : 0;

        for (int py = minY; py <= maxY; py++) {
            double sy = py + 0.5;
            for (int px = minX; px <= maxX; px++) {
                double sx = px + 0.5;
                double w0 = edge(x1, y1, x2, y2, sx, sy) * invArea;
                double w1 = edge(x2, y2, x0, y0, sx, sy) * invArea;
                double w2 = edge(x0, y0, x1, y1, sx, sy) * invArea;
                if (w0 < -1e-4 || w1 < -1e-4 || w2 < -1e-4) continue;

                double wSum = w0 * iw0 + w1 * iw1 + w2 * iw2;
                float depth = (float) (1.0 / wSum); // Smaller depth = closer to camera!
                int idx = py * width + px;
                if (depth >= depthBuf[idx]) continue;

                int raw;
                if (tex != null) {
                    double u = ((w0 * u0 * iw0 + w1 * u1 * iw1 + w2 * u2 * iw2) / wSum);
                    double vv = ((w0 * v0 * iw0 + w1 * v1 * iw1 + w2 * v2 * iw2) / wSum);
                    int ix = Math.max(0, Math.min(texW - 1, tx + Math.min(Math.max(0, tw - 1), (int) Math.floor(u * tw))));
                    int iy = Math.max(0, Math.min(texH - 1, ty + Math.min(Math.max(0, th - 1), (int) Math.floor(vv * th))));
                    raw = tex.getRGB(ix, iy);
                } else {
                    raw = solidColor;
                }

                int alpha = (raw >>> 24) & 0xFF;
                if (alpha < 18) continue;
                int shaded = shadeArgb(raw, shade);
                if (allowTransparency && alpha < 245) {
                    colorBuf[idx] = blendArgb(colorBuf[idx], shaded);
                } else {
                    depthBuf[idx] = depth;
                    colorBuf[idx] = shaded | 0xFF000000;
                }
            }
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

    private static int shadeArgb(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.max(0, Math.round(((argb >>> 16) & 0xFF) * factor)));
        int g = Math.min(255, Math.max(0, Math.round(((argb >>> 8) & 0xFF) * factor)));
        int b = Math.min(255, Math.max(0, Math.round((argb & 0xFF) * factor)));
        return (a << 24) | (r << 16) | (g << 8) | b;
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

    /** Generates a clean LowCore gold/slate default Steve-style 64x64 skin if network skins haven't arrived yet. */
    private static BufferedImage defaultAgentSkin() {
        if (fallbackSkinCache != null) return fallbackSkinCache;
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        // Fill head UV box (0..31, 0..15)
        fillRect(img, 0, 8, 32, 8, 0xFFDFB092);
        fillRect(img, 8, 0, 8, 8, 0xFF202637);
        fillRect(img, 16, 0, 8, 8, 0xFFCC9B7D);
        // Hair & bangs
        fillRect(img, 8, 8, 8, 2, 0xFF202637);
        fillRect(img, 0, 8, 8, 3, 0xFF202637);
        fillRect(img, 16, 8, 8, 3, 0xFF202637);
        fillRect(img, 24, 8, 8, 8, 0xFF202637);
        // Crisp eyes
        img.setRGB(9, 12, 0xFFFFFFFF);
        img.setRGB(10, 12, 0xFF38BDF8);
        img.setRGB(13, 12, 0xFF38BDF8);
        img.setRGB(14, 12, 0xFFFFFFFF);
        // Mouth / beard tint
        fillRect(img, 11, 14, 2, 1, 0xFF9F6C56);

        // Torso (16..39, 16..31) — sleek dark navy hoodie with gold emblem
        fillRect(img, 16, 20, 24, 12, 0xFF1A2234);
        fillRect(img, 20, 16, 16, 4, 0xFF151C2B);
        fillRect(img, 22, 22, 4, 4, 0xFFF59E0B);
        fillRect(img, 23, 23, 2, 2, 0xFFFDE68A);

        // Arms (right 40..55, 16..31; left 32..47, 48..63)
        fillRect(img, 40, 20, 16, 9, 0xFF222C42);
        fillRect(img, 40, 29, 16, 3, 0xFFDFB092);
        fillRect(img, 44, 16, 8, 4, 0xFF222C42);
        fillRect(img, 32, 52, 16, 9, 0xFF222C42);
        fillRect(img, 32, 61, 16, 3, 0xFFDFB092);
        fillRect(img, 36, 48, 8, 4, 0xFF222C42);

        // Legs (right 0..15, 16..31; left 16..31, 48..63)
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
        BufferedImage cp = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fillRect(cp, 0, 0, 24, 18, 0xFF141B2D);
        fillRect(cp, 1, 1, 10, 16, lerpArgb(0xFF141B2D, accent | 0xFF000000, 0.28f));
        fillRect(cp, 4, 4, 4, 5, accent | 0xFF000000);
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
