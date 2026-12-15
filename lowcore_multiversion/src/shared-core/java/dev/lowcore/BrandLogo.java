package dev.lowcore;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.Theme;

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
    private static volatile BufferedImage christmasSource;
    private static final AtomicBoolean LOADING = new AtomicBoolean(false);
    private static final Map<Integer, BufferedImage> SCALED_CACHE = new ConcurrentHashMap<>();
    private static final Map<Integer, BufferedImage> SCALED_CACHE_XMAS = new ConcurrentHashMap<>();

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

    private static BufferedImage loadResource(String path) {
        try (InputStream in = BrandLogo.class.getResourceAsStream(path)) {
            if (in != null) {
                return trimSquareRgba(ImageIO.read(in));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static BufferedImage trimSquareRgba(BufferedImage raw) {
        if (raw == null || raw.getWidth() <= 0 || raw.getHeight() <= 0) return raw;
        int w = raw.getWidth();
        int h = raw.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = (raw.getRGB(x, y) >>> 24) & 0xFF;
                if (a > 6) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return raw;
        int bw = maxX - minX + 1;
        int bh = maxY - minY + 1;
        int side = Math.max(bw, bh);
        int pad = Math.max(1, (int) Math.round(side * 0.02));
        int outSide = side + pad * 2;
        BufferedImage square = new BufferedImage(outSide, outSide, BufferedImage.TYPE_INT_ARGB);
        int ox = (outSide - bw) / 2;
        int oy = (outSide - bh) / 2;
        Graphics2D g = square.createGraphics();
        g.drawImage(raw, ox, oy, ox + bw, oy + bh, minX, minY, maxX + 1, maxY + 1, null);
        g.dispose();
        return square;
    }

    private static void ensureLoaded() {
        if (source == null) {
            BufferedImage img = loadResource("/assets/lowcore/logo.png");
            if (img != null) {
                width = img.getWidth();
                height = img.getHeight();
                source = img;
            }
        }
        if (christmasSource == null) {
            BufferedImage xmas = loadResource("/assets/lowcore/christmaslowcore.png");
            if (xmas != null) {
                christmasSource = xmas;
            }
        }
    }

    public static boolean ready() {
        return source != null && width > 0 && height > 0;
    }

    /** Multi-step high-quality bicubic downsample so small GUI logos have smooth anti-aliased edges. */
    public static BufferedImage scaledImage(int targetPx) {
        boolean xmas = Theme.shouldUseChristmasLogo(ConfigManager.themeId());
        BufferedImage activeSrc = (xmas && christmasSource != null) ? christmasSource : source;
        if (activeSrc == null || targetPx <= 0) return null;
        Map<Integer, BufferedImage> cache = (xmas && christmasSource != null) ? SCALED_CACHE_XMAS : SCALED_CACHE;
        int clamped = Math.max(16, Math.min(256, targetPx));
        // Quantize to multiples of 8px so window resizes reuse pre-warmed images cleanly
        int bucket = Math.max(16, ((clamped + 7) / 8) * 8);
        return cache.computeIfAbsent(bucket, size -> {
            BufferedImage cur = activeSrc;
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
