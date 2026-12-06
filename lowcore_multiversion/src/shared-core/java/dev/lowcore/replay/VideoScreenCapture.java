package dev.lowcore.replay;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLCapabilities;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/**
 * Zero-Lag Render-Thread OpenGL Screen Capture + Unrecorded REC Indicator for LowCore.
 *
 * Architecture:
 * 1. Captures FBO 0 via hardware-downscaled glBlitFramebuffer into a small scratch FBO, then
 *    initiates asynchronous DMA into a 3-slot GL_PIXEL_PACK_BUFFER (PBO) ring. Completed PBOs
 *    are mapped 1+ frames later so glMapBuffer finishes immediately with near-zero GPU stall.
 * 2. Renders the live REC indicator onto FBO 0 AFTER the frame has already been queued/blitted,
 *    so the indicator is always visible to the player and NEVER appears inside the recorded video.
 */
public final class VideoScreenCapture {
    private static final int PBO_COUNT = 3;

    // Scratch capture FBO
    private static int scratchFbo = 0;
    private static int scratchRbo = 0;
    private static int scratchW = 0;
    private static int scratchH = 0;

    // Async PBO DMA ring
    private static final int[] pboIds = new int[PBO_COUNT];
    private static final boolean[] pboPending = new boolean[PBO_COUNT];
    private static final int[] pboW = new int[PBO_COUNT];
    private static final int[] pboH = new int[PBO_COUNT];
    private static final long[] pboIssuedNs = new long[PBO_COUNT];
    private static final int[] pboDtMs = new int[PBO_COUNT];
    private static int pboWriteIdx = 0;
    private static int pboReadIdx = 0;
    private static int pboAllocatedBytes = 0;
    private static int pboSupportedState = -1; // -1=unknown, 0=no, 1=yes

    // Unrecorded live REC indicator texture + FBO
    private static int indicatorFbo = 0;
    private static int indicatorTex = 0;
    private static int indicatorW = 0;
    private static int indicatorH = 0;
    private static long lastIndicatorPaintMs = 0L;
    private static BufferedImage indicatorImg = null;
    private static int[] indicatorArgbs = null;
    private static ByteBuffer indicatorRgbaBuf = null;
    private static final Font FONT_BADGE = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Font FONT_SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    private static final int[] VP_BUF = new int[4];

    private VideoScreenCapture() {
    }

    /**
     * Called right before swapBuffers: drains finished async PBO transfers and triggers a new
     * non-blocking PBO capture when the target FPS interval has elapsed.
     */
    public static void onBeforeSwapBuffers(int windowW, int windowH) {
        if (!ReplayEngine.isRecording()) {
            releaseAllIfIdle();
            return;
        }
        GLCapabilities caps;
        try {
            caps = GL.getCapabilities();
        } catch (Throwable ignored) {
            return;
        }
        if (caps == null) return;

        boolean canAsyncPbo = canUseAsyncPbo(caps);
        if (canAsyncPbo) {
            drainMaturedPbo();
        }

        if (!ReplayEngine.shouldCaptureVideoFrameNow()) {
            return;
        }

        long t0 = System.nanoTime();
        int srcW = windowW;
        int srcH = windowH;
        if (srcW <= 0 || srcH <= 0) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, VP_BUF);
            srcW = VP_BUF[2];
            srcH = VP_BUF[3];
        }
        if (srcW < 16 || srcH < 16) return;

        int dstW = ReplayEngine.lockedWidth();
        int dstH = ReplayEngine.lockedHeight();
        if (dstW <= 0 || dstH <= 0) {
            int maxH = ReplayEngine.targetMaxHeight();
            if (maxH > 0 && srcH > maxH) {
                double scale = maxH / (double) srcH;
                dstW = Math.max(16, ((int) Math.round(srcW * scale)) & ~1);
                dstH = Math.max(16, maxH & ~1);
            } else {
                dstW = Math.max(16, srcW & ~1);
                dstH = Math.max(16, srcH & ~1);
            }
        }

        if (caps.OpenGL30 && canAsyncPbo) {
            captureWithBlitPboAsync(srcW, srcH, dstW, dstH, t0);
        } else if (caps.OpenGL30) {
            captureWithBlitFboSync(srcW, srcH, dstW, dstH, t0);
        } else {
            captureDirectBackbuffer(srcW, srcH, t0);
        }
    }

    /**
     * Called IMMEDIATELY AFTER onBeforeSwapBuffers (right before OS buffer swap).
     * Blits the live REC indicator onto FBO 0 after video capture is already queued,
     * guaranteeing the indicator NEVER appears in the recorded video output.
     */
    public static void renderUnrecordedIndicator(int windowW, int windowH) {
        if (!ReplayEngine.isRecording() || !ReplayEngine.isIndicatorVisible()) {
            releaseIndicatorIfIdle();
            return;
        }
        GLCapabilities caps;
        try {
            caps = GL.getCapabilities();
        } catch (Throwable ignored) {
            return;
        }
        if (caps == null || !caps.OpenGL30) return;

        int srcW = windowW;
        int srcH = windowH;
        if (srcW <= 0 || srcH <= 0) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, VP_BUF);
            srcW = VP_BUF[2];
            srcH = VP_BUF[3];
        }
        if (srcW < 64 || srcH < 64) return;

        long now = System.currentTimeMillis();
        if (indicatorTex == 0 || (now - lastIndicatorPaintMs) >= 250L) {
            refreshIndicatorTexture(now);
        }
        if (indicatorFbo == 0 || indicatorW <= 0 || indicatorH <= 0) return;
        if (indicatorW + 16 > srcW || indicatorH + 16 > srcH) return;

        int margin = Math.max(10, Math.min(22, srcH / 48));
        String pos = ReplayEngine.indicatorPos();
        int dx;
        int dy;
        switch (pos) {
            case "top_left" -> {
                dx = margin;
                dy = srcH - indicatorH - margin;
            }
            case "bottom_right" -> {
                dx = srcW - indicatorW - margin;
                dy = margin;
            }
            case "bottom_left" -> {
                dx = margin;
                dy = margin;
            }
            default -> { // top_right
                dx = srcW - indicatorW - margin;
                dy = srcH - indicatorH - margin;
            }
        }

        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean prevSrgb = GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB);

        try {
            if (prevScissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
            if (prevSrgb) GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, indicatorFbo);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, 0);
            try {
                GL11.glDrawBuffer(GL11.GL_BACK);
            } catch (Throwable ignored) {
            }
            GL30.glBlitFramebuffer(
                    0, 0, indicatorW, indicatorH,
                    dx, dy, dx + indicatorW, dy + indicatorH,
                    GL11.GL_COLOR_BUFFER_BIT,
                    GL11.GL_NEAREST
            );
        } catch (Throwable ignored) {
        } finally {
            try {
                if (prevSrgb) GL11.glEnable(GL30.GL_FRAMEBUFFER_SRGB);
                if (prevScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean canUseAsyncPbo(GLCapabilities caps) {
        if (pboSupportedState == 1) return true;
        if (pboSupportedState == 0) return false;
        boolean ok = caps.OpenGL30 && caps.OpenGL21 && caps.OpenGL15;
        pboSupportedState = ok ? 1 : 0;
        return ok;
    }

    private static void drainMaturedPbo() {
        long nowNs = System.nanoTime();
        // Wait until at least ~1ms/one render pass elapsed so GPU DMA has finished
        for (int tries = 0; tries < PBO_COUNT; tries++) {
            int idx = pboReadIdx;
            if (!pboPending[idx]) break;
            if ((nowNs - pboIssuedNs[idx]) < 800_000L && pboPending[(idx + 1) % PBO_COUNT]) {
                break;
            }
            if ((nowNs - pboIssuedNs[idx]) < 500_000L && !pboPending[pboWriteIdx]) {
                break;
            }

            long mapStartNs = System.nanoTime();
            int prevPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
            int w = pboW[idx];
            int h = pboH[idx];
            int dtMs = pboDtMs[idx];
            pboPending[idx] = false;
            pboReadIdx = (idx + 1) % PBO_COUNT;

            ReplayEngine.VideoFrameSlot slot = ReplayEngine.borrowVideoFrameSlot(w, h, dtMs);
            if (slot == null) continue;

            boolean bound = false;
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[idx]);
                bound = true;
                ByteBuffer mapped = GL15.glMapBuffer(GL21.GL_PIXEL_PACK_BUFFER, GL15.GL_READ_ONLY);
                if (mapped != null) {
                    int needed = w * h * 4;
                    if (mapped.remaining() >= needed) {
                        mapped.position(0);
                        mapped.limit(needed);
                        slot.rgba.clear();
                        slot.rgba.put(mapped);
                        GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                        ReplayEngine.submitVideoFrameSlot(slot, mapStartNs);
                        slot = null;
                    } else {
                        GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (slot != null) {
                    ReplayEngine.recycleVideoFrameSlot(slot);
                }
                if (bound) {
                    try {
                        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuf);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static void captureWithBlitPboAsync(int srcW, int srcH, int dstW, int dstH, long t0) {
        if (pboPending[pboWriteIdx]) {
            ReplayEngine.noteDroppedFrame();
            return;
        }
        int neededBytes = dstW * dstH * 4;
        if (!ensurePboRing(neededBytes)) {
            captureWithBlitFboSync(srcW, srcH, dstW, dstH, t0);
            return;
        }

        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevPackAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int prevReadBuf = GL11.glGetInteger(GL11.GL_READ_BUFFER);
        int prevPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);

        try {
            ensureScratchFbo(dstW, dstH);
            if (scratchFbo == 0) return;

            if (prevScissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
            try {
                GL11.glReadBuffer(GL11.GL_BACK);
            } catch (Throwable ignored) {
            }
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratchFbo);
            GL30.glBlitFramebuffer(
                    0, 0, srcW, srcH,
                    0, 0, dstW, dstH,
                    GL11.GL_COLOR_BUFFER_BIT,
                    GL11.GL_LINEAR
            );

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, scratchFbo);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);

            int slotIdx = pboWriteIdx;
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[slotIdx]);
            GL11.glReadPixels(0, 0, dstW, dstH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);

            ReplayEngine.lockOutputDimensions(dstW, dstH);
            pboW[slotIdx] = dstW;
            pboH[slotIdx] = dstH;
            pboIssuedNs[slotIdx] = t0;
            pboDtMs[slotIdx] = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, ReplayEngine.elapsedMs()));
            pboPending[slotIdx] = true;
            pboWriteIdx = (slotIdx + 1) % PBO_COUNT;
            ReplayEngine.recordTriggerOverheadNs(System.nanoTime() - t0);
        } catch (Throwable ignored) {
        } finally {
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuf);
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevPackAlign);
                if (prevReadFbo == 0) {
                    GL11.glReadBuffer(prevReadBuf != 0 ? prevReadBuf : GL11.GL_BACK);
                }
                if (prevScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void captureWithBlitFboSync(int srcW, int srcH, int dstW, int dstH, long t0) {
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevPackAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int prevReadBuf = GL11.glGetInteger(GL11.GL_READ_BUFFER);
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);

        ReplayEngine.VideoFrameSlot slot = null;
        try {
            ensureScratchFbo(dstW, dstH);
            if (scratchFbo == 0) return;

            slot = ReplayEngine.borrowVideoFrameSlot(dstW, dstH);
            if (slot == null) return;

            if (prevScissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
            try {
                GL11.glReadBuffer(GL11.GL_BACK);
            } catch (Throwable ignored) {
            }
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratchFbo);
            GL30.glBlitFramebuffer(
                    0, 0, srcW, srcH,
                    0, 0, dstW, dstH,
                    GL11.GL_COLOR_BUFFER_BIT,
                    GL11.GL_LINEAR
            );

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, scratchFbo);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glReadPixels(0, 0, dstW, dstH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, slot.rgba);

            ReplayEngine.submitVideoFrameSlot(slot, t0);
            slot = null;
        } catch (Throwable ignored) {
            if (slot != null) {
                ReplayEngine.recycleVideoFrameSlot(slot);
            }
        } finally {
            try {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevPackAlign);
                if (prevReadFbo == 0) {
                    GL11.glReadBuffer(prevReadBuf != 0 ? prevReadBuf : GL11.GL_BACK);
                }
                if (prevScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void captureDirectBackbuffer(int srcW, int srcH, long t0) {
        int prevPackAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        ReplayEngine.VideoFrameSlot slot = null;
        try {
            int w = srcW & ~1;
            int h = srcH & ~1;
            slot = ReplayEngine.borrowVideoFrameSlot(w, h);
            if (slot == null) return;
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, slot.rgba);
            ReplayEngine.submitVideoFrameSlot(slot, t0);
            slot = null;
        } catch (Throwable ignored) {
            if (slot != null) {
                ReplayEngine.recycleVideoFrameSlot(slot);
            }
        } finally {
            try {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevPackAlign);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void refreshIndicatorTexture(long now) {
        lastIndicatorPaintMs = now;
        try {
            String style = ReplayEngine.indicatorStyle();
            long sec = ReplayEngine.elapsedMs() / 1000L;
            String timerStr = String.format(Locale.ROOT, "%02d:%02d", sec / 60L, sec % 60L);
            int fpsVal = Math.max(0, ReplayEngine.actualFps() > 0 ? ReplayEngine.actualFps() : ReplayEngine.targetFps());
            double mbVal = ReplayEngine.liveBytesWritten() / (1024.0 * 1024.0);
            int ovUs = ReplayEngine.avgOverheadUs();
            long drops = ReplayEngine.droppedFrames();

            StringBuilder mainText = new StringBuilder("REC");
            if (ReplayEngine.indicatorShowTimer()) {
                mainText.append(' ').append(timerStr);
            }
            StringBuilder metaText = new StringBuilder();
            if (!"compact".equals(style)) {
                if (ReplayEngine.indicatorShowFps()) {
                    metaText.append(fpsVal).append(" FPS");
                }
                if (ReplayEngine.indicatorShowSize()) {
                    if (!metaText.isEmpty()) metaText.append(" · ");
                    metaText.append(String.format(Locale.ROOT, "%.1f MB", mbVal));
                }
            }
            String subText = "";
            if ("detailed".equals(style) || ReplayEngine.indicatorShowStats()) {
                subText = ovUs + " us/f · " + drops + " drop · " + ReplayEngine.recordedFrames() + "f · HIDDEN IN VIDEO";
            }

            BufferedImage probe = indicatorImg != null ? indicatorImg : new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            Graphics2D gProbe = probe.createGraphics();
            gProbe.setFont(FONT_BADGE);
            FontMetrics fmMain = gProbe.getFontMetrics();
            int mainW = fmMain.stringWidth(mainText.toString());
            gProbe.setFont(FONT_SMALL);
            FontMetrics fmSub = gProbe.getFontMetrics();
            int metaW = metaText.isEmpty() ? 0 : fmSub.stringWidth(metaText.toString()) + 10;
            int subW = subText.isEmpty() ? 0 : fmSub.stringWidth(subText);
            gProbe.dispose();

            int contentTopW = 24 + mainW + metaW + 12;
            int targetW = Math.max(82, Math.max(contentTopW, subW + 24));
            int targetH = subText.isEmpty() ? 28 : 44;
            targetW = (targetW + 3) & ~3;
            targetH = (targetH + 3) & ~3;

            if (indicatorImg == null || indicatorImg.getWidth() != targetW || indicatorImg.getHeight() != targetH) {
                indicatorImg = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
                indicatorArgbs = new int[targetW * targetH];
            }

            Graphics2D g = indicatorImg.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g.setColor(new Color(12, 15, 22));
            g.fillRect(0, 0, targetW, targetH);
            g.setColor(new Color(239, 68, 68, 175));
            g.drawRect(0, 0, targetW - 1, targetH - 1);
            g.setColor(new Color(239, 68, 68));
            g.fillRect(0, 0, 3, targetH);

            boolean blinkOn = ((now / 500L) % 2L) == 0L;
            g.setColor(blinkOn ? new Color(248, 70, 70) : new Color(138, 34, 42));
            g.fillOval(10, 9, 9, 9);

            g.setFont(FONT_BADGE);
            g.setColor(new Color(248, 250, 252));
            g.drawString(mainText.toString(), 24, 18);

            if (!metaText.isEmpty()) {
                g.setFont(FONT_SMALL);
                g.setColor(new Color(252, 165, 165));
                g.drawString(metaText.toString(), targetW - 10 - fmSub.stringWidth(metaText.toString()), 17);
            }

            if (!subText.isEmpty()) {
                g.setFont(FONT_SMALL);
                g.setColor(new Color(148, 163, 184));
                g.drawString(subText, 10, 35);
            }
            g.dispose();

            indicatorImg.getRGB(0, 0, targetW, targetH, indicatorArgbs, 0, targetW);
            int needed = targetW * targetH * 4;
            if (indicatorRgbaBuf == null || indicatorRgbaBuf.capacity() < needed) {
                indicatorRgbaBuf = ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder());
            }
            indicatorRgbaBuf.clear();
            for (int y = targetH - 1; y >= 0; y--) {
                int rowOff = y * targetW;
                for (int x = 0; x < targetW; x++) {
                    int argb = indicatorArgbs[rowOff + x];
                    indicatorRgbaBuf.put((byte) ((argb >> 16) & 0xFF));
                    indicatorRgbaBuf.put((byte) ((argb >> 8) & 0xFF));
                    indicatorRgbaBuf.put((byte) (argb & 0xFF));
                    indicatorRgbaBuf.put((byte) 0xFF);
                }
            }
            indicatorRgbaBuf.flip();

            uploadIndicatorTexture(targetW, targetH, indicatorRgbaBuf);
        } catch (Throwable ignored) {
        }
    }

    private static void uploadIndicatorTexture(int w, int h, ByteBuffer rgba) {
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevUnpackAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int prevUnpackBuf = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            boolean recreate = (indicatorTex == 0 || indicatorFbo == 0 || indicatorW != w || indicatorH != h);
            if (prevUnpackBuf != 0) {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            }
            if (recreate) {
                releaseIndicatorGlOnly();
                indicatorTex = GL11.glGenTextures();
                indicatorFbo = GL30.glGenFramebuffers();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, indicatorTex);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);

                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, indicatorFbo);
                GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, indicatorTex, 0);
                if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE) {
                    indicatorW = w;
                    indicatorH = h;
                } else {
                    releaseIndicatorGlOnly();
                }
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, indicatorTex);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (prevUnpackBuf != 0) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, prevUnpackBuf);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevUnpackAlign);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean ensurePboRing(int bytesPerFrame) {
        if (bytesPerFrame <= 0) return false;
        if (pboIds[0] != 0 && pboAllocatedBytes >= bytesPerFrame) return true;
        releasePboRingNow();
        int prevPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            for (int i = 0; i < PBO_COUNT; i++) {
                pboIds[i] = GL15.glGenBuffers();
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[i]);
                GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, bytesPerFrame, GL15.GL_STREAM_READ);
                pboPending[i] = false;
            }
            pboAllocatedBytes = bytesPerFrame;
            pboWriteIdx = 0;
            pboReadIdx = 0;
            return true;
        } catch (Throwable ignored) {
            releasePboRingNow();
            return false;
        } finally {
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuf);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void ensureScratchFbo(int w, int h) {
        if (scratchFbo != 0 && scratchW == w && scratchH == h) return;
        releaseScratchNow();
        int prevRbo = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        int fbo = GL30.glGenFramebuffers();
        int rbo = GL30.glGenRenderbuffers();
        try {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rbo);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
            GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, rbo);
            if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE) {
                scratchFbo = fbo;
                scratchRbo = rbo;
                scratchW = w;
                scratchH = h;
            } else {
                GL30.glDeleteFramebuffers(fbo);
                GL30.glDeleteRenderbuffers(rbo);
            }
        } finally {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, prevRbo);
        }
    }

    private static void releaseAllIfIdle() {
        releaseScratchIfIdle();
        releasePboRingIfIdle();
        releaseIndicatorIfIdle();
    }

    private static void releaseScratchIfIdle() {
        if (scratchFbo == 0 && scratchRbo == 0) return;
        releaseScratchNow();
    }

    private static void releaseScratchNow() {
        try {
            GLCapabilities caps = GL.getCapabilities();
            if (caps != null && caps.OpenGL30) {
                if (scratchFbo != 0) GL30.glDeleteFramebuffers(scratchFbo);
                if (scratchRbo != 0) GL30.glDeleteRenderbuffers(scratchRbo);
            }
        } catch (Throwable ignored) {
        }
        scratchFbo = 0;
        scratchRbo = 0;
        scratchW = 0;
        scratchH = 0;
    }

    private static void releasePboRingIfIdle() {
        if (pboIds[0] == 0 && pboAllocatedBytes == 0) return;
        releasePboRingNow();
    }

    private static void releasePboRingNow() {
        try {
            GLCapabilities caps = GL.getCapabilities();
            if (caps != null && caps.OpenGL15) {
                for (int i = 0; i < PBO_COUNT; i++) {
                    if (pboIds[i] != 0) {
                        GL15.glDeleteBuffers(pboIds[i]);
                    }
                    pboIds[i] = 0;
                    pboPending[i] = false;
                }
            }
        } catch (Throwable ignored) {
            for (int i = 0; i < PBO_COUNT; i++) {
                pboIds[i] = 0;
                pboPending[i] = false;
            }
        }
        pboAllocatedBytes = 0;
        pboWriteIdx = 0;
        pboReadIdx = 0;
    }

    private static void releaseIndicatorIfIdle() {
        if (indicatorTex == 0 && indicatorFbo == 0) return;
        releaseIndicatorGlOnly();
        indicatorImg = null;
        indicatorArgbs = null;
        indicatorRgbaBuf = null;
    }

    private static void releaseIndicatorGlOnly() {
        try {
            GLCapabilities caps = GL.getCapabilities();
            if (caps != null) {
                if (caps.OpenGL30 && indicatorFbo != 0) GL30.glDeleteFramebuffers(indicatorFbo);
                if (indicatorTex != 0) GL11.glDeleteTextures(indicatorTex);
            }
        } catch (Throwable ignored) {
        }
        indicatorFbo = 0;
        indicatorTex = 0;
        indicatorW = 0;
        indicatorH = 0;
    }
}
