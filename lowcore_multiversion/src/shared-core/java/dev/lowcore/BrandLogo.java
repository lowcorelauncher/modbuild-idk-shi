package dev.lowcore;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Loads and cleanly filters the embedded high-res LowCore emblem PNG asynchronously to avoid RShift stutters. */
public final class BrandLogo {
    private static volatile BufferedImage source;
    private static volatile int width;
    private static volatile int height;
    private static final AtomicBoolean LOADING = new AtomicBoolean(false);
    private static final Map<Integer, BufferedImage> SCALED_CACHE = new ConcurrentHashMap<>();

    private BrandLogo() {
    }

    /** Call once during client startup on a background thread to pre-decode & pre-scale the emblem off-thread. */
    public static void warmupAsync() {
        if (!LOADING.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            ensureLoaded();
            if (ready()) {
                scaledImage(40);
                scaledImage(60);
                scaledImage(80);
            }
        }, "LowCore-LogoWarmup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.start();
    }

    private static void ensureLoaded() {
        if (source != null) return;
        try (InputStream in = BrandLogo.class.getResourceAsStream("/assets/lowcore/logo.png")) {
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                if (img != null) {
                    width = img.getWidth();
                    height = img.getHeight();
                    source = img;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean ready() {
        return source != null && width > 0 && height > 0;
    }

    /** Multi-step high-quality bicubic downsample so small GUI logos have smooth anti-aliased edges. */
    public static BufferedImage scaledImage(int targetPx) {
        if (!ready() || targetPx <= 0) return null;
        int clamped = Math.max(16, Math.min(256, targetPx));
        // Quantize to multiples of 8px so window resizes reuse pre-warmed images cleanly
        int bucket = Math.max(16, ((clamped + 7) / 8) * 8);
        return SCALED_CACHE.computeIfAbsent(bucket, size -> {
            BufferedImage cur = source;
            if (cur == null) return null;
            int cw = cur.getWidth();
            int ch = cur.getHeight();
            while (cw / 2 >= size && ch / 2 >= size) {
                cw = Math.max(size, cw / 2);
                ch = Math.max(size, ch / 2);
                BufferedImage step = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = step.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.drawImage(cur, 0, 0, cw, ch, null);
                g.dispose();
                cur = step;
            }
            if (cw == size && ch == size) return cur;
            BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(cur, 0, 0, size, size, null);
            g.dispose();
            return out;
        });
    }
}
