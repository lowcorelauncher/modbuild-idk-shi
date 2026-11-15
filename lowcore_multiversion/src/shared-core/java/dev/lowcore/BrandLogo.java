package dev.lowcore;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Loads and cleanly filters the embedded high-res LowCore emblem PNG. */
public final class BrandLogo {
    public static final int WIDTH;
    public static final int HEIGHT;
    private static final BufferedImage SOURCE;
    private static final Map<Integer, BufferedImage> SCALED_CACHE = new HashMap<>();

    static {
        BufferedImage loaded = null;
        int w = 0;
        int h = 0;
        try (InputStream in = BrandLogo.class.getResourceAsStream("/assets/lowcore/logo.png")) {
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                if (img != null) {
                    w = img.getWidth();
                    h = img.getHeight();
                    loaded = img;
                }
            }
        } catch (Throwable ignored) {
        }
        SOURCE = loaded;
        WIDTH = w;
        HEIGHT = h;
    }

    private BrandLogo() {
    }

    public static boolean ready() {
        return SOURCE != null && WIDTH > 0 && HEIGHT > 0;
    }

    /** Multi-step high-quality bicubic downsample so small GUI logos have smooth anti-aliased edges. */
    public static BufferedImage scaledImage(int targetPx) {
        if (!ready() || targetPx <= 0) return null;
        int clamped = Math.max(16, Math.min(256, targetPx));
        return SCALED_CACHE.computeIfAbsent(clamped, size -> {
            BufferedImage cur = SOURCE;
            int cw = SOURCE.getWidth();
            int ch = SOURCE.getHeight();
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
