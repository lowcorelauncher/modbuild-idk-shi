package dev.lowcore.replay;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLCapabilities;

/**
 * Render-thread OpenGL screen framebuffer capture for LowCore Replay Recorder.
 * Pure LWJGL OpenGL (version-independent across MC 1.21.1 - 26.3):
 * hardware-downscales FBO 0 via glBlitFramebuffer into a small scratch FBO and reads pixels
 * cleanly into a pooled off-heap ByteBuffer before swapping buffers.
 */
public final class VideoScreenCapture {
    private static int scratchFbo = 0;
    private static int scratchRbo = 0;
    private static int scratchW = 0;
    private static int scratchH = 0;
    private static final int[] VP_BUF = new int[4];

    private VideoScreenCapture() {
    }

    public static void onBeforeSwapBuffers(int windowW, int windowH) {
        if (!ReplayEngine.isRecording()) {
            releaseScratchIfIdle();
            return;
        }
        if (!ReplayEngine.shouldCaptureVideoFrameNow()) {
            return;
        }
        long t0 = System.nanoTime();
        GLCapabilities caps;
        try {
            caps = GL.getCapabilities();
        } catch (Throwable ignored) {
            return;
        }
        if (caps == null) return;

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
            int maxH = Math.max(360, ReplayEngine.targetMaxHeight());
            if (srcH > maxH) {
                double scale = maxH / (double) srcH;
                dstW = Math.max(16, ((int) Math.round(srcW * scale)) & ~1);
                dstH = Math.max(16, maxH & ~1);
            } else {
                dstW = Math.max(16, srcW & ~1);
                dstH = Math.max(16, srcH & ~1);
            }
        }

        if (caps.OpenGL30) {
            captureWithBlitFbo(srcW, srcH, dstW, dstH, t0);
        } else {
            captureDirectBackbuffer(srcW, srcH, t0);
        }
    }

    private static void captureWithBlitFbo(int srcW, int srcH, int dstW, int dstH, long t0) {
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevPackAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int prevReadBuf = GL11.glGetInteger(GL11.GL_READ_BUFFER);

        ReplayEngine.VideoFrameSlot slot = null;
        try {
            ensureScratchFbo(dstW, dstH);
            if (scratchFbo == 0) return;

            slot = ReplayEngine.borrowVideoFrameSlot(dstW, dstH);
            if (slot == null) return;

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
}
