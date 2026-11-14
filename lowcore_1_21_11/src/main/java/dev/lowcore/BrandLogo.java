package dev.lowcore;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Loads and samples the embedded LowCore emblem PNG for crisp pixel/card rendering. */
public final class BrandLogo {
    public static final int WIDTH;
    public static final int HEIGHT;
    private static final int[][] PIXELS;
    private static final Map<Integer, int[][]> SAMPLES = new HashMap<>();

    static {
        int[][] loaded = null;
        int w = 0;
        int h = 0;
        try (InputStream in = BrandLogo.class.getResourceAsStream("/assets/lowcore/logo.png")) {
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                if (img != null) {
                    w = img.getWidth();
                    h = img.getHeight();
                    loaded = new int[h][w];
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            loaded[y][x] = img.getRGB(x, y);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        PIXELS = loaded;
        WIDTH = w;
        HEIGHT = h;
    }

    private BrandLogo() {
    }

    public static boolean ready() {
        return PIXELS != null && WIDTH > 0 && HEIGHT > 0;
    }

    public static int[][] sample(int size) {
        if (!ready() || size <= 0) return null;
        return SAMPLES.computeIfAbsent(size, s -> {
            int[][] out = new int[s][s];
            for (int y = 0; y < s; y++) {
                int sy = Math.min(HEIGHT - 1, (y * HEIGHT) / s);
                for (int x = 0; x < s; x++) {
                    int sx = Math.min(WIDTH - 1, (x * WIDTH) / s);
                    out[y][x] = PIXELS[sy][sx];
                }
            }
            return out;
        });
    }
}
