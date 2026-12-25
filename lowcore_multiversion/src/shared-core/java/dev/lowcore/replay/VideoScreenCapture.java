package dev.lowcore.replay;

import net.fabricmc.loader.api.FabricLoader;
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
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.MultiResolutionImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Zero-Lag Hybrid Screen Capture + Unrecorded REC Indicator for LowCore.
 *
 * Architecture:
 * 1. OpenGL Path: Captures FBO 0 via hardware-downscaled glBlitFramebuffer into a small scratch FBO,
 *    then initiates asynchronous DMA into a 3-slot GL_PIXEL_PACK_BUFFER (PBO) ring. Completed PBOs
 *    are mapped 1+ frames later so glMapBuffer finishes with near-zero GPU stall. Live REC indicator
 *    is blitted post-capture so it is hidden inside video.
 * 2. VulkanMod / Non-GL Path: Automatically activates whenever VulkanMod is loaded or no OpenGL
 *    context is current (GLFW_NO_API). Queries GLFW window bounds in microseconds on the main
 *    thread and dispatches scaled window-region capture to a single low-priority background daemon
 *    thread so Vulkan rendering stays silky-smooth even on 4GB RAM PCs.
 */
public final class VideoScreenCapture {
    private static final int PBO_COUNT = 3;
    private static final boolean VULKAN_MOD_LOADED = isModLoadedSafe("vulkanmod");

    // Scratch capture FBO (OpenGL path)
    private static int scratchFbo = 0;
    private static int scratchRbo = 0;
    private static int scratchW = 0;
    private static int scratchH = 0;

    // Async PBO DMA ring (OpenGL path)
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

    // Unrecorded live REC indicator texture + FBO (OpenGL path)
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
    private static final int[] WIN_X_BUF = new int[1];
    private static final int[] WIN_Y_BUF = new int[1];
    private static final int[] WIN_W_BUF = new int[1];
    private static final int[] WIN_H_BUF = new int[1];

    // Hook deduplication + VulkanMod / non-GL async capture state
    private static volatile boolean nonGlRendererActive = VULKAN_MOD_LOADED;
    private static volatile boolean swapHookFiredThisFrame = false;
    private static volatile long lastGlfwHandle = 0L;
    private static volatile boolean activeResourcesAllocated = false;
    private static volatile boolean loggedNonGlCaptureInfo = false;

    private static final AtomicBoolean nonGlCaptureBusy = new AtomicBoolean(false);
    private static final Object NON_GL_LOCK = new Object();
    private static NonGlJob pendingNonGlJob = null;
    private static Thread nonGlThread = null;
    private static volatile Robot cachedRobot = null;
    private static volatile boolean robotInitFailed = false;
    private static BufferedImage nonGlScaledImg = null;
    private static int[] nonGlScaledPixels = null;
    private static byte[] nonGlRgbaScratch = null;

    private static final class NonGlJob {
        final int winX;
        final int winY;
        final int winW;
        final int winH;
        final int dstW;
        final int dstH;
        final long issuedNs;
        final int dtMs;

        NonGlJob(int winX, int winY, int winW, int winH, int dstW, int dstH, long issuedNs, int dtMs) {
            this.winX = winX;
            this.winY = winY;
            this.winW = winW;
            this.winH = winH;
            this.dstW = dstW;
            this.dstH = dstH;
            this.issuedNs = issuedNs;
            this.dtMs = dtMs;
        }
    }

    /**
     * Reflective GLFW bridge so shared-core compiles cleanly on both LWJGL-GLFW (MC 1.21.1-26.2)
     * and LWJGL-SDL (MC 26.3+) without a hard compile-time dependency on org.lwjgl.glfw.GLFW.
     */
    private static final class GlfwCompat {
        static final boolean AVAILABLE;
        private static final java.lang.reflect.Method GET_CURRENT_CONTEXT;
        private static final java.lang.reflect.Method GET_WINDOW_ATTRIB;
        private static final java.lang.reflect.Method GET_WINDOW_POS;
        private static final java.lang.reflect.Method GET_WINDOW_SIZE;
        private static final int ICONIFIED;
        private static final int VISIBLE;
        private static final int FOCUSED;
        private static final int TRUE;
        private static final int FALSE;

        static {
            boolean ok = false;
            java.lang.reflect.Method mCtx = null;
            java.lang.reflect.Method mAttrib = null;
            java.lang.reflect.Method mPos = null;
            java.lang.reflect.Method mSize = null;
            int cIconified = 0x20002;
            int cVisible = 0x20004;
            int cFocused = 0x20001;
            int cTrue = 1;
            int cFalse = 0;
            try {
                Class<?> cls = Class.forName("org.lwjgl.glfw.GLFW");
                mCtx = cls.getMethod("glfwGetCurrentContext");
                mAttrib = cls.getMethod("glfwGetWindowAttrib", long.class, int.class);
                mPos = cls.getMethod("glfwGetWindowPos", long.class, int[].class, int[].class);
                mSize = cls.getMethod("glfwGetWindowSize", long.class, int[].class, int[].class);
                cIconified = cls.getField("GLFW_ICONIFIED").getInt(null);
                cVisible = cls.getField("GLFW_VISIBLE").getInt(null);
                cFocused = cls.getField("GLFW_FOCUSED").getInt(null);
                cTrue = cls.getField("GLFW_TRUE").getInt(null);
                cFalse = cls.getField("GLFW_FALSE").getInt(null);
                ok = true;
            } catch (Throwable ignored) {
                ok = false;
            }
            AVAILABLE = ok;
            GET_CURRENT_CONTEXT = mCtx;
            GET_WINDOW_ATTRIB = mAttrib;
            GET_WINDOW_POS = mPos;
            GET_WINDOW_SIZE = mSize;
            ICONIFIED = cIconified;
            VISIBLE = cVisible;
            FOCUSED = cFocused;
            TRUE = cTrue;
            FALSE = cFalse;
        }

        static long getCurrentContext() {
            if (!AVAILABLE || GET_CURRENT_CONTEXT == null) return 0L;
            try {
                return (Long) GET_CURRENT_CONTEXT.invoke(null);
            } catch (Throwable ignored) {
                return 0L;
            }
        }

        static boolean isWindowHidden(long handle) {
            if (!AVAILABLE || GET_WINDOW_ATTRIB == null || handle == 0L) return false;
            try {
                int iconified = (Integer) GET_WINDOW_ATTRIB.invoke(null, handle, ICONIFIED);
                int visible = (Integer) GET_WINDOW_ATTRIB.invoke(null, handle, VISIBLE);
                return iconified == TRUE || visible == FALSE;
            } catch (Throwable ignored) {
                return false;
            }
        }

        static boolean isWindowUnfocused(long handle) {
            if (!AVAILABLE || GET_WINDOW_ATTRIB == null || handle == 0L) return false;
            try {
                int focused = (Integer) GET_WINDOW_ATTRIB.invoke(null, handle, FOCUSED);
                return focused == FALSE;
            } catch (Throwable ignored) {
                return false;
            }
        }

        static boolean getWindowBounds(long handle, int[] x, int[] y, int[] w, int[] h) {
            if (!AVAILABLE || GET_WINDOW_POS == null || GET_WINDOW_SIZE == null || handle == 0L) return false;
            try {
                GET_WINDOW_POS.invoke(null, handle, x, y);
                GET_WINDOW_SIZE.invoke(null, handle, w, h);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    /**
     * Reflective SDL window bounds bridge for MC 26.3+ non-GL fallback.
     */
    private static final class SdlCompat {
        static final boolean AVAILABLE;
        private static final java.lang.reflect.Method GET_WINDOW_POS;
        private static final java.lang.reflect.Method GET_WINDOW_SIZE;

        static {
            boolean ok = false;
            java.lang.reflect.Method mPos = null;
            java.lang.reflect.Method mSize = null;
            try {
                Class<?> cls = Class.forName("org.lwjgl.sdl.SDLVideo");
                mPos = cls.getMethod("SDL_GetWindowPosition", long.class, int[].class, int[].class);
                mSize = cls.getMethod("SDL_GetWindowSize", long.class, int[].class, int[].class);
                ok = true;
            } catch (Throwable ignored) {
                ok = false;
            }
            AVAILABLE = ok;
            GET_WINDOW_POS = mPos;
            GET_WINDOW_SIZE = mSize;
        }

        static boolean getWindowBounds(long handle, int[] x, int[] y, int[] w, int[] h) {
            if (!AVAILABLE || GET_WINDOW_POS == null || GET_WINDOW_SIZE == null || handle == 0L) return false;
            try {
                boolean pOk = (Boolean) GET_WINDOW_POS.invoke(null, handle, x, y);
                boolean sOk = (Boolean) GET_WINDOW_SIZE.invoke(null, handle, w, h);
                return pOk && sOk;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private static boolean hasCurrentOpenGlContext() {
        if (GlfwCompat.AVAILABLE) {
            return GlfwCompat.getCurrentContext() != 0L;
        }
        try {
            return GL.getCapabilities() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private VideoScreenCapture() {
    }

    private static boolean isModLoadedSafe(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isNonGlRendererActive() {
        return nonGlRendererActive;
    }

    public static boolean shouldRunHooks() {
        return ReplayEngine.isRecording() || activeResourcesAllocated;
    }

    public static void onBeforeSwapBuffers(int windowW, int windowH) {
        onBeforeSwapBuffers(0L, windowW, windowH);
    }

    /**
     * Primary frame hook called right before swapBuffers / updateDisplay.
     */
    public static void onBeforeSwapBuffers(long glfwWindow, int windowW, int windowH) {
        swapHookFiredThisFrame = true;
        if (glfwWindow != 0L) {
            lastGlfwHandle = glfwWindow;
        }
        captureFrameInternal(glfwWindow, windowW, windowH);
    }

    /**
     * Fallback tail hook called at the end of client frame rendering when a renderer mod
     * (such as VulkanMod) replaces Window.swapBuffers() cleanly.
     */
    public static void onRenderLoopFallback(long glfwWindow, int windowW, int windowH) {
        if (glfwWindow != 0L) {
            lastGlfwHandle = glfwWindow;
        }
        if (swapHookFiredThisFrame) {
            swapHookFiredThisFrame = false;
            return;
        }
        captureFrameInternal(glfwWindow, windowW, windowH);
    }

    private static void captureFrameInternal(long glfwWindow, int windowW, int windowH) {
        if (!ReplayEngine.isRecording()) {
            releaseAllIfIdle();
            return;
        }
        activeResourcesAllocated = true;

        GLCapabilities caps = null;
        boolean hasGlCtx = false;
        if (!VULKAN_MOD_LOADED) {
            try {
                hasGlCtx = hasCurrentOpenGlContext();
                if (hasGlCtx) {
                    caps = GL.getCapabilities();
                }
            } catch (Throwable ignored) {
                caps = null;
            }
        }

        long handleCheck = glfwWindow != 0L ? glfwWindow : lastGlfwHandle;
        if (ReplayEngine.pauseWhenUnfocused() && GlfwCompat.AVAILABLE && handleCheck != 0L
                && GlfwCompat.isWindowUnfocused(handleCheck)) {
            return;
        }

        if (VULKAN_MOD_LOADED || !hasGlCtx || caps == null) {
            nonGlRendererActive = true;
            if (!loggedNonGlCaptureInfo) {
                loggedNonGlCaptureInfo = true;
                System.out.println("[LowCore Recorder] Non-GL/VulkanMod capture active (windowed or borderless recommended).");
            }
            captureVulkanOrNonGlFrame(glfwWindow, windowW, windowH);
            return;
        }

        nonGlRendererActive = false;

        boolean canAsyncPbo = canUseAsyncPbo(caps);
        if (canAsyncPbo) {
            drainMaturedPbo();
        }

        if (!ReplayEngine.canCaptureVideoFrameNow()) {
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

        if (caps.OpenGL30 && canAsyncPbo && pboPending[pboWriteIdx]) {
            ReplayEngine.noteDroppedFrame();
            return;
        }
        ReplayEngine.markVideoFrameCaptured();

        int[] dst = computeTargetDimensions(srcW, srcH);
        int dstW = dst[0];
        int dstH = dst[1];

        if (caps.OpenGL30 && canAsyncPbo) {
            captureWithBlitPboAsync(srcW, srcH, dstW, dstH, t0);
        } else if (caps.OpenGL30) {
            captureWithBlitFboSync(srcW, srcH, dstW, dstH, t0);
        } else {
            captureDirectBackbuffer(srcW, srcH, t0);
        }
    }

    private static int[] computeTargetDimensions(int srcW, int srcH) {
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
        return new int[]{dstW, dstH};
    }

    private static void captureVulkanOrNonGlFrame(long glfwWindow, int windowW, int windowH) {
        long handle = glfwWindow != 0L ? glfwWindow : lastGlfwHandle;
        if (handle == 0L && GlfwCompat.AVAILABLE) {
            handle = GlfwCompat.getCurrentContext();
        }
        if (handle == 0L) return;

        if (GlfwCompat.AVAILABLE && (GlfwCompat.isWindowHidden(handle)
                || (ReplayEngine.pauseWhenUnfocused() && GlfwCompat.isWindowUnfocused(handle)))) {
            return;
        }

        if (!ReplayEngine.canCaptureVideoFrameNow()) {
            return;
        }

        if (!nonGlCaptureBusy.compareAndSet(false, true)) {
            return;
        }

        long t0 = System.nanoTime();
        boolean boundsOk = GlfwCompat.AVAILABLE
                ? GlfwCompat.getWindowBounds(handle, WIN_X_BUF, WIN_Y_BUF, WIN_W_BUF, WIN_H_BUF)
                : SdlCompat.getWindowBounds(handle, WIN_X_BUF, WIN_Y_BUF, WIN_W_BUF, WIN_H_BUF);
        if (!boundsOk) {
            nonGlCaptureBusy.set(false);
            return;
        }
        int winX = WIN_X_BUF[0];
        int winY = WIN_Y_BUF[0];
        int winW = WIN_W_BUF[0];
        int winH = WIN_H_BUF[0];
        if (winW < 16 || winH < 16) {
            nonGlCaptureBusy.set(false);
            return;
        }

        int srcW = windowW > 16 ? windowW : winW;
        int srcH = windowH > 16 ? windowH : winH;
        int[] dst = computeTargetDimensions(srcW, srcH);
        int dstW = dst[0];
        int dstH = dst[1];

        ReplayEngine.markVideoFrameCaptured();
        ReplayEngine.lockOutputDimensions(dstW, dstH);
        int dtMs = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, ReplayEngine.elapsedMs()));
        NonGlJob job = new NonGlJob(winX, winY, winW, winH, dstW, dstH, t0, dtMs);
        enqueueNonGlJob(job);
        ReplayEngine.recordTriggerOverheadNs(System.nanoTime() - t0);
    }

    private static void enqueueNonGlJob(NonGlJob job) {
        synchronized (NON_GL_LOCK) {
            pendingNonGlJob = job;
            if (nonGlThread == null || !nonGlThread.isAlive()) {
                Thread t = new Thread(VideoScreenCapture::runNonGlCaptureLoop, "LowCore-NonGlCapture");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY);
                nonGlThread = t;
                t.start();
            }
            NON_GL_LOCK.notifyAll();
        }
    }

    private static void runNonGlCaptureLoop() {
        while (true) {
            NonGlJob job;
            synchronized (NON_GL_LOCK) {
                while (pendingNonGlJob == null) {
                    if (!ReplayEngine.isRecording()) {
                        nonGlThread = null;
                        return;
                    }
                    try {
                        NON_GL_LOCK.wait(250L);
                    } catch (InterruptedException ignored) {
                        nonGlThread = null;
                        return;
                    }
                }
                job = pendingNonGlJob;
                pendingNonGlJob = null;
            }
            try {
                executeNonGlCaptureJob(job);
            } catch (Throwable ignored) {
            } finally {
                nonGlCaptureBusy.set(false);
            }
        }
    }

    private static Robot ensureRobot() {
        if (cachedRobot != null) return cachedRobot;
        if (robotInitFailed) return null;
        try {
            if (GraphicsEnvironment.isHeadless()) {
                robotInitFailed = true;
                return null;
            }
            cachedRobot = new Robot();
            return cachedRobot;
        } catch (Throwable ignored) {
            robotInitFailed = true;
            return null;
        }
    }

    private static Image tryCaptureMultiResolution(Robot robot, Rectangle captureRect) {
        try {
            MultiResolutionImage mri = robot.createMultiResolutionScreenCapture(captureRect);
            if (mri != null) {
                List<Image> variants = mri.getResolutionVariants();
                if (variants != null && !variants.isEmpty()) {
                    Image best = variants.get(0);
                    int bestArea = best.getWidth(null) * best.getHeight(null);
                    for (int i = 1; i < variants.size(); i++) {
                        Image cand = variants.get(i);
                        int area = cand.getWidth(null) * cand.getHeight(null);
                        if (area > bestArea) {
                            best = cand;
                            bestArea = area;
                        }
                    }
                    return best;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void executeNonGlCaptureJob(NonGlJob job) {
        if (!ReplayEngine.isRecording()) return;
        Robot robot = ensureRobot();
        if (robot == null) return;

        Rectangle captureRect = resolveCaptureRectangle(job.winX, job.winY, job.winW, job.winH);
        if (captureRect == null || captureRect.width < 16 || captureRect.height < 16) return;

        boolean useMultiRes = (captureRect.width * 1.05 < job.winW) || (captureRect.height * 1.05 < job.winH);
        Image mriImg = null;
        BufferedImage directBuf = null;
        if (useMultiRes) {
            mriImg = tryCaptureMultiResolution(robot, captureRect);
        }
        if (mriImg == null) {
            directBuf = robot.createScreenCapture(captureRect);
            if (directBuf == null) return;
        }

        int dstW = job.dstW;
        int dstH = job.dstH;
        int[] srcPixels;
        if (directBuf != null && directBuf.getWidth() == dstW && directBuf.getHeight() == dstH
                && directBuf.getType() == BufferedImage.TYPE_INT_RGB
                && directBuf.getRaster().getDataBuffer() instanceof DataBufferInt dbi) {
            srcPixels = dbi.getData();
        } else {
            if (nonGlScaledImg == null || nonGlScaledImg.getWidth() != dstW || nonGlScaledImg.getHeight() != dstH) {
                nonGlScaledImg = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_RGB);
                nonGlScaledPixels = ((DataBufferInt) nonGlScaledImg.getRaster().getDataBuffer()).getData();
            }
            Graphics2D g2 = nonGlScaledImg.createGraphics();
            try {
                boolean nearOneToOne = Math.abs(captureRect.width - dstW) <= 8 && Math.abs(captureRect.height - dstH) <= 8;
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        nearOneToOne ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                if (mriImg != null) {
                    g2.drawImage(mriImg, 0, 0, dstW, dstH, null);
                } else {
                    g2.drawImage(directBuf, 0, 0, dstW, dstH, null);
                }
            } finally {
                g2.dispose();
            }
            srcPixels = nonGlScaledPixels;
        }

        ReplayEngine.VideoFrameSlot slot = ReplayEngine.borrowVideoFrameSlot(dstW, dstH, job.dtMs);
        if (slot == null) return;
        slot.flipVertical = false; // AWT screen captures are top-down

        try {
            int len = dstW * dstH;
            int needed = len * 4;
            if (nonGlRgbaScratch == null || nonGlRgbaScratch.length < needed) {
                nonGlRgbaScratch = new byte[needed];
            }
            byte[] out = nonGlRgbaScratch;
            int bi = 0;
            for (int i = 0; i < len; i++) {
                int rgb = srcPixels[i];
                out[bi] = (byte) ((rgb >>> 16) & 0xFF);
                out[bi + 1] = (byte) ((rgb >>> 8) & 0xFF);
                out[bi + 2] = (byte) (rgb & 0xFF);
                out[bi + 3] = (byte) 0xFF;
                bi += 4;
            }
            ByteBuffer dst = slot.rgba;
            dst.clear();
            dst.put(out, 0, needed);
            dst.flip();
            ReplayEngine.submitVideoFrameSlot(slot, job.issuedNs);
            slot = null;
        } finally {
            if (slot != null) {
                ReplayEngine.recycleVideoFrameSlot(slot);
            }
        }
    }

    private static Rectangle resolveCaptureRectangle(int winX, int winY, int winW, int winH) {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice[] devs = ge.getScreenDevices();
            if (devs != null && devs.length > 0) {
                int centerX = winX + winW / 2;
                int centerY = winY + winH / 2;
                GraphicsConfiguration bestGc = null;
                Rectangle bestBounds = null;
                double bestScaleX = 1.0;
                double bestScaleY = 1.0;

                for (GraphicsDevice dev : devs) {
                    GraphicsConfiguration gc = dev.getDefaultConfiguration();
                    if (gc == null) continue;
                    Rectangle b = gc.getBounds();
                    AffineTransform tx = gc.getDefaultTransform();
                    double sx = tx != null && tx.getScaleX() > 0.2 ? tx.getScaleX() : 1.0;
                    double sy = tx != null && tx.getScaleY() > 0.2 ? tx.getScaleY() : 1.0;
                    int physX = (int) Math.round(b.x * sx);
                    int physY = (int) Math.round(b.y * sy);
                    int physW = (int) Math.round(b.width * sx);
                    int physH = (int) Math.round(b.height * sy);
                    if (centerX >= physX && centerX < physX + physW && centerY >= physY && centerY < physY + physH) {
                        bestGc = gc;
                        bestBounds = b;
                        bestScaleX = sx;
                        bestScaleY = sy;
                        break;
                    }
                    if (bestGc == null) {
                        bestGc = gc;
                        bestBounds = b;
                        bestScaleX = sx;
                        bestScaleY = sy;
                    }
                }

                if (bestBounds != null) {
                    int rx = (int) Math.round(winX / bestScaleX);
                    int ry = (int) Math.round(winY / bestScaleY);
                    int rw = Math.max(16, (int) Math.round(winW / bestScaleX));
                    int rh = Math.max(16, (int) Math.round(winH / bestScaleY));
                    Rectangle target = new Rectangle(rx, ry, rw, rh).intersection(bestBounds);
                    if (target.width >= 16 && target.height >= 16) {
                        return target;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new Rectangle(winX, winY, winW, winH);
    }

    /**
     * Called IMMEDIATELY AFTER onBeforeSwapBuffers (right before OS buffer swap).
     * Blits the live REC indicator onto FBO 0 after video capture is already queued,
     * guaranteeing the indicator NEVER appears in the recorded OpenGL video output.
     */
    public static void renderUnrecordedIndicator(int windowW, int windowH) {
        if (!ReplayEngine.isRecording() || !ReplayEngine.isIndicatorVisible()) {
            releaseIndicatorIfIdle();
            return;
        }
        if (VULKAN_MOD_LOADED || nonGlRendererActive) {
            return;
        }
        GLCapabilities caps;
        try {
            if (!hasCurrentOpenGlContext()) return;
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
            slot.flipVertical = true;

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
            slot.flipVertical = true;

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
            slot.flipVertical = true;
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
            String audioTag = ReplayEngine.shortAudioLabel();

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
                if (!metaText.isEmpty()) metaText.append(" · ");
                metaText.append(audioTag);
            }
            String subText = "";
            if ("detailed".equals(style) || ReplayEngine.indicatorShowStats()) {
                subText = ovUs + " us/f · " + drops + " drop · " + ReplayEngine.recordedFrames() + " frames";
            }

            BufferedImage probe = indicatorImg != null ? indicatorImg : new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            Graphics2D gProbe = probe.createGraphics();
            gProbe.setFont(FONT_BADGE);
            FontMetrics fmMain = gProbe.getFontMetrics();
            int mainW = fmMain.stringWidth(mainText.toString());
            int mainAsc = fmMain.getAscent();
            int mainDesc = fmMain.getDescent();
            gProbe.setFont(FONT_SMALL);
            FontMetrics fmSub = gProbe.getFontMetrics();
            int metaW = metaText.isEmpty() ? 0 : fmSub.stringWidth(metaText.toString()) + 12;
            int subW = subText.isEmpty() ? 0 : fmSub.stringWidth(subText);
            gProbe.dispose();

            int topH = 26;
            int targetW = Math.max(88, Math.max(24 + mainW + metaW + 14, subW + 22));
            int targetH = subText.isEmpty() ? topH : 42;
            targetW = (targetW + 3) & ~3;
            targetH = (targetH + 3) & ~3;

            if (indicatorImg == null || indicatorImg.getWidth() != targetW || indicatorImg.getHeight() != targetH) {
                indicatorImg = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
                indicatorArgbs = new int[targetW * targetH];
            }

            Graphics2D g = indicatorImg.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Clean sleek dark slate bar matching LowCore UI (opaque for crisp zero-cost glBlitFramebuffer)
            g.setColor(new Color(14, 19, 29));
            g.fillRect(0, 0, targetW, targetH);
            g.setColor(new Color(48, 59, 78));
            g.drawRect(0, 0, targetW - 1, targetH - 1);

            // Subtle blinking red indicator dot vertically centered in top row
            int dotSize = 7;
            int dotY = (topH - dotSize) / 2;
            boolean blinkOn = ((now / 500L) % 2L) == 0L;
            g.setColor(blinkOn ? new Color(248, 81, 81) : new Color(138, 42, 48));
            g.fillOval(10, dotY, dotSize, dotSize);

            int mainY = (topH + mainAsc - mainDesc) / 2;
            g.setFont(FONT_BADGE);
            g.setColor(new Color(241, 245, 249));
            g.drawString(mainText.toString(), 22, mainY);

            if (!metaText.isEmpty()) {
                int metaY = (topH + fmSub.getAscent() - fmSub.getDescent()) / 2;
                g.setFont(FONT_SMALL);
                g.setColor("MUTE".equals(audioTag) ? new Color(248, 113, 113) : new Color(148, 163, 184));
                g.drawString(metaText.toString(), targetW - 10 - fmSub.stringWidth(metaText.toString()), metaY);
            }

            if (!subText.isEmpty()) {
                g.setColor(new Color(32, 40, 54));
                g.drawLine(8, topH, targetW - 9, topH);
                g.setFont(FONT_SMALL);
                g.setColor(new Color(148, 163, 184));
                g.drawString(subText, 10, topH + 11);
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
        releaseNonGlIfIdle();
        activeResourcesAllocated = false;
    }

    private static void releaseNonGlIfIdle() {
        synchronized (NON_GL_LOCK) {
            pendingNonGlJob = null;
            NON_GL_LOCK.notifyAll();
        }
        nonGlCaptureBusy.set(false);
        nonGlScaledImg = null;
        nonGlScaledPixels = null;
        nonGlRgbaScratch = null;
    }

    private static void releaseScratchIfIdle() {
        if (scratchFbo == 0 && scratchRbo == 0) return;
        releaseScratchNow();
    }

    private static void releaseScratchNow() {
        try {
            if (!VULKAN_MOD_LOADED && hasCurrentOpenGlContext()) {
                GLCapabilities caps = GL.getCapabilities();
                if (caps != null && caps.OpenGL30) {
                    if (scratchFbo != 0) GL30.glDeleteFramebuffers(scratchFbo);
                    if (scratchRbo != 0) GL30.glDeleteRenderbuffers(scratchRbo);
                }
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
            if (!VULKAN_MOD_LOADED && hasCurrentOpenGlContext()) {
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
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < PBO_COUNT; i++) {
            pboIds[i] = 0;
            pboPending[i] = false;
        }
        pboAllocatedBytes = 0;
        pboWriteIdx = 0;
        pboReadIdx = 0;
    }

    private static void releaseIndicatorIfIdle() {
        if (indicatorTex == 0 && indicatorFbo == 0 && indicatorImg == null) return;
        releaseIndicatorGlOnly();
        indicatorImg = null;
        indicatorArgbs = null;
        indicatorRgbaBuf = null;
    }

    private static void releaseIndicatorGlOnly() {
        try {
            if (!VULKAN_MOD_LOADED && hasCurrentOpenGlContext()) {
                GLCapabilities caps = GL.getCapabilities();
                if (caps != null) {
                    if (caps.OpenGL30 && indicatorFbo != 0) GL30.glDeleteFramebuffers(indicatorFbo);
                    if (indicatorTex != 0) GL11.glDeleteTextures(indicatorTex);
                }
            }
        } catch (Throwable ignored) {
        }
        indicatorFbo = 0;
        indicatorTex = 0;
        indicatorW = 0;
        indicatorH = 0;
    }
}
