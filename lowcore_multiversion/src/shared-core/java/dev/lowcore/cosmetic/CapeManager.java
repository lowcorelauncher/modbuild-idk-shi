package dev.lowcore.cosmetic;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.util.Locale;

public final class CapeManager {
    private static final int CAPE_W = 64;
    private static final int CAPE_H = 32;
    private static final LocalTexture TEXTURE = createTexture();

    private CapeManager() {
    }

    private static LocalTexture createTexture() {
        LocalTexture tex = new LocalTexture(
                "capes",
                "Cape",
                "No image",
                "Select a valid PNG/JPG/GIF image",
                "cape",
                (w, h) -> w > 0 && h > 0
        );
        tex.setTextureTransform(CapeManager::toCapeTexture);
        return tex;
    }

    public static void setBackend(TextureBackend backend) {
        TEXTURE.setBackend(backend);
    }

    public static void init() {
        ConfigManager.syncLauncherCosmeticsOnce();
        loadConfigured();
    }

    public static boolean enabled() {
        return ConfigManager.isCapeEnabled();
    }

    public static void setEnabled(boolean enabled) {
        ConfigManager.setCapeConfig(ConfigManager.capePath(), enabled, ConfigManager.capeFit());
        if (enabled && !hasCape() && !ConfigManager.capePath().isBlank()) {
            loadConfigured();
        }
    }

    public static boolean hasCape() {
        return TEXTURE.hasTexture();
    }

    public static String status() {
        String s = TEXTURE.status();
        if (enabled() && !hasCape() && "No image".equals(s)) {
            return "LowCore Default Cape";
        }
        return s;
    }

    public static String loadedName() {
        return TEXTURE.loadedName();
    }

    public static File activeFile() {
        String name = loadedName();
        if (name == null || name.isBlank()) return null;
        File f = new File(TEXTURE.folder(), name);
        return f.isFile() ? f : null;
    }

    public static boolean animated() {
        return TEXTURE.animated();
    }

    public static int frameCount() {
        return TEXTURE.frameCount();
    }

    public static int imageWidth() {
        return TEXTURE.imageWidth();
    }

    public static int imageHeight() {
        return TEXTURE.imageHeight();
    }

    public static int fitMode() {
        return ConfigManager.capeFit();
    }

    public static String fitLabel() {
        return switch (fitMode()) {
            case 1 -> "Fill";
            case 2 -> "Stretch";
            default -> "Fit";
        };
    }

    public static boolean isMirrored() {
        return ConfigManager.isCapeMirrored();
    }

    public static void setMirrored(boolean mirrored) {
        ConfigManager.setCapeMirrored(mirrored);
        if (!ConfigManager.capePath().isBlank()) {
            TEXTURE.reload(ConfigManager.capePath());
        }
    }

    public static void setFitMode(int mode) {
        ConfigManager.setCapeConfig(ConfigManager.capePath(), ConfigManager.isCapeEnabled(), mode);
        if (!ConfigManager.capePath().isBlank()) {
            TEXTURE.reload(ConfigManager.capePath());
        }
    }

    public static BufferedImage previewFrame() {
        return TEXTURE.transformedPreviewFrame();
    }

    public static Object activeIdentifier() {
        if (!enabled() || !hasCape()) return null;
        return TEXTURE.activeIdentifier();
    }

    public static void loadConfigured() {
        String p = ConfigManager.capePath();
        TEXTURE.loadConfigured(p);
    }

    public static void browseAndImport() {
        File chosen = TEXTURE.browse();
        if (chosen != null) importFile(chosen);
    }

    public static void importFile(File file) {
        if (file == null || !file.isFile()) return;
        try {
            File copied = TEXTURE.copyIntoFolder(file, file.getName());
            ConfigManager.setCapeConfig(copied.getName(), true, ConfigManager.capeFit());
            TEXTURE.load(copied);
        } catch (Throwable t) {
            TEXTURE.setStatus("Import failed: " + t.getMessage());
        }
    }

    public static void importFromUrl(String rawUrl) {
        if (!LauncherGuard.isPremium()) {
            TEXTURE.setStatus("URL cape import requires LowCore PRO");
            return;
        }
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!url.startsWith("https://")) {
            TEXTURE.setStatus("Copy an https:// PNG or GIF URL to clipboard first");
            return;
        }
        TEXTURE.setStatus("Downloading remote cape...");
        Thread worker = new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(10000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "LowCoreClient/1.2");
                int status = conn.getResponseCode();
                if (status < 200 || status >= 300) {
                    TEXTURE.setStatus("URL download HTTP " + status);
                    return;
                }
                String contentType = String.valueOf(conn.getContentType()).toLowerCase(Locale.ROOT);
                String lowerUrl = url.toLowerCase(Locale.ROOT);
                String ext = (contentType.contains("gif") || lowerUrl.contains(".gif")) ? ".gif"
                        : ((contentType.contains("jpeg") || contentType.contains("jpg") || lowerUrl.contains(".jpg") || lowerUrl.contains(".jpeg")) ? ".jpg" : ".png");
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int read;
                    long total = 0;
                    long limit = 8L * 1024L * 1024L;
                    while ((read = in.read(chunk)) != -1) {
                        total += read;
                        if (total > limit) {
                            TEXTURE.setStatus("Remote cape exceeds 8 MB limit");
                            return;
                        }
                        buf.write(chunk, 0, read);
                    }
                    String fname = "url_cape_" + Integer.toHexString(url.hashCode()) + ext;
                    File dir = TEXTURE.folder();
                    File out = new File(dir, fname);
                    Files.write(out.toPath(), buf.toByteArray());
                    ConfigManager.setCapeConfig(out.getName(), true, ConfigManager.capeFit());
                    TEXTURE.load(out);
                }
            } catch (Throwable t) {
                TEXTURE.setStatus("URL import failed: " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName()));
            }
        }, "lowcore-cape-url-dl");
        worker.setDaemon(true);
        worker.start();
    }

    public static void clear() {
        TEXTURE.clear();
        ConfigManager.setCapeConfig("", false, ConfigManager.capeFit());
    }

    public static void openFolder() {
        TEXTURE.openFolder();
    }

    private static BufferedImage flipPanelHorizontal(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, w, h, w, 0, 0, h, null);
        g.dispose();
        return out;
    }

    private static void flipSheetRegionHorizontal(Graphics2D g, BufferedImage src, int x, int y, int w, int h) {
        g.drawImage(src, x, y, x + w, y + h, x + w, y, x, y + h, null);
    }

    private static boolean hasDistinctElytraArtwork(BufferedImage sheet, int u, int uh) {
        int x0 = 24 * u;
        int y0 = 2 * uh;
        int w = 10 * u;
        int h = 20 * uh;
        if (x0 + w > sheet.getWidth() || y0 + h > sheet.getHeight() || w <= 0 || h <= 0) {
            return false;
        }
        int stepX = Math.max(1, w / 16);
        int stepY = Math.max(1, h / 24);
        int total = 0;
        int opaque = 0;
        int minR = 255, minG = 255, minB = 255;
        int maxR = 0, maxG = 0, maxB = 0;
        for (int y = y0; y < y0 + h; y += stepY) {
            for (int x = x0; x < x0 + w; x += stepX) {
                int argb = sheet.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                total++;
                if (a >= 32) {
                    opaque++;
                    int r = (argb >>> 16) & 0xFF;
                    int gr = (argb >>> 8) & 0xFF;
                    int b = argb & 0xFF;
                    if (r < minR) minR = r;
                    if (gr < minG) minG = gr;
                    if (b < minB) minB = b;
                    if (r > maxR) maxR = r;
                    if (gr > maxG) maxG = gr;
                    if (b > maxB) maxB = b;
                }
            }
        }
        if (total == 0 || opaque * 100 < total * 8) {
            return false;
        }
        int spread = Math.max(maxR - minR, Math.max(maxG - minG, maxB - minB));
        return spread >= 18;
    }

    private static void drawElytraFromPanel(Graphics2D g, BufferedImage panel, int u, int uh) {
        if (panel == null || panel.getWidth() <= 0 || panel.getHeight() <= 0) return;
        int pw = panel.getWidth();
        int ph = panel.getHeight();
        int wingW = Math.max(1, 10 * u);
        int wingH = Math.max(1, 20 * uh);
        BufferedImage wingFace = LocalTexture.cover(panel, wingW, wingH);

        // Outer wing face (visible from behind): u=24..34, v=2..22
        g.drawImage(wingFace, 24 * u, 2 * uh, 34 * u, 22 * uh, 0, 0, wingW, wingH, null);
        // Inner wing face (facing player's back): u=36..46, v=2..22
        g.drawImage(wingFace, 36 * u, 2 * uh, 46 * u, 22 * uh, 0, 0, wingW, wingH, null);
        // Outer / inner edge thickness strips (2u wide)
        g.drawImage(wingFace, 22 * u, 2 * uh, 24 * u, 22 * uh, 0, 0, Math.min(2, wingW), wingH, null);
        g.drawImage(wingFace, 34 * u, 2 * uh, 36 * u, 22 * uh, Math.max(0, wingW - 2), 0, wingW, wingH, null);
        // Top & bottom edge thickness strips (2uh tall)
        g.drawImage(wingFace, 24 * u, 0, 34 * u, 2 * uh, 0, 0, wingW, Math.min(2, wingH), null);
        g.drawImage(wingFace, 34 * u, 0, 44 * u, 2 * uh, 0, Math.max(0, wingH - 2), wingW, wingH, null);
        // Also mirror a clean cape front fallback pixel edge for top-left corner seam safety
        if (pw > 0 && ph > 0) {
            g.drawImage(wingFace, 22 * u, 0, 24 * u, 2 * uh, 0, 0, 1, 1, null);
        }
    }

    private static BufferedImage toCapeTexture(BufferedImage src) {
        int scaleUnit = (TEXTURE.isLoadingGif() || animated()) ? 12 : 16;
        int maxSheetW = CAPE_W * scaleUnit;
        boolean mirror = isMirrored();

        // Preserve native resolution on standard 2:1 cape sheets (64x32, 512x256, 1024x512, 2048x1024, etc.)
        if (src.getWidth() == src.getHeight() * 2 && src.getWidth() >= 64) {
            BufferedImage base = (src.getWidth() <= maxSheetW)
                    ? LocalTexture.toArgb(src)
                    : LocalTexture.resize(src, maxSheetW, maxSheetW / 2);
            int u = Math.max(1, base.getWidth() / CAPE_W);
            int uh = Math.max(1, base.getHeight() / CAPE_H);
            boolean needElytraFill = !hasDistinctElytraArtwork(base, u, uh);
            if (!mirror && !needElytraFill) return base;

            BufferedImage out = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(base, 0, 0, null);
            if (mirror) {
                // Flip outer front panel (1,1,10,16) and inner back panel (12,1,10,16) cleanly without altering winding/normals
                flipSheetRegionHorizontal(g, base, u, uh, 10 * u, 16 * uh);
                flipSheetRegionHorizontal(g, base, 12 * u, uh, 10 * u, 16 * uh);
                // Swap left (0,1,1,16) and right (11,1,1,16) edge strips with horizontal flip
                g.drawImage(base, 0, uh, u, 17 * uh, 12 * u, uh, 11 * u, 17 * uh, null);
                g.drawImage(base, 11 * u, uh, 12 * u, 17 * uh, u, uh, 0, 17 * uh, null);
                // Flip top (1,0,10,1) and bottom (11,0,10,1) edge strips
                flipSheetRegionHorizontal(g, base, u, 0, 10 * u, uh);
                flipSheetRegionHorizontal(g, base, 11 * u, 0, 10 * u, uh);
                if (!needElytraFill) {
                    flipSheetRegionHorizontal(g, base, 24 * u, 2 * uh, 10 * u, 20 * uh);
                    flipSheetRegionHorizontal(g, base, 36 * u, 2 * uh, 10 * u, 20 * uh);
                }
            }
            if (needElytraFill) {
                BufferedImage frontPanel = out.getSubimage(u, uh, Math.min(10 * u, out.getWidth() - u), Math.min(16 * uh, out.getHeight() - uh));
                drawElytraFromPanel(g, frontPanel, u, uh);
            }
            g.dispose();
            return out;
        }

        // Fit arbitrary images/GIFs at crisp HD resolution onto both cape UVs (10:16) AND Elytra wing UVs (22..46, 0..22)
        int sheetW = CAPE_W * scaleUnit;
        int sheetH = CAPE_H * scaleUnit;
        int panelW = 10 * scaleUnit;
        int panelH = 16 * scaleUnit;

        BufferedImage sheet = new BufferedImage(sheetW, sheetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();

        // Fill only the cape panel backing with dark slate so transparent regions outside cape/elytra never bleed black
        g.setColor(new Color(0x16, 0x18, 0x20, 0xFF));
        g.fillRect(0, 0, 22 * scaleUnit, 17 * scaleUnit);

        BufferedImage fitted = switch (fitMode()) {
            case 1 -> LocalTexture.cover(src, panelW, panelH);
            case 2 -> LocalTexture.resize(src, panelW, panelH);
            default -> LocalTexture.contain(src, panelW, panelH);
        };
        if (mirror) {
            fitted = flipPanelHorizontal(fitted);
        }

        // Front panel (s, s) and inner back panel (12s, s)
        g.drawImage(fitted, scaleUnit, scaleUnit, null);
        g.drawImage(fitted, 12 * scaleUnit, scaleUnit, null);

        // Extend 1px outer border strips onto left/right/top/bottom 3D cape edges
        g.drawImage(fitted, 0, scaleUnit, scaleUnit, scaleUnit + panelH, 0, 0, 1, panelH, null);
        g.drawImage(fitted, 11 * scaleUnit, scaleUnit, 12 * scaleUnit, scaleUnit + panelH, panelW - 1, 0, panelW, panelH, null);
        g.drawImage(fitted, scaleUnit, 0, scaleUnit + panelW, scaleUnit, 0, 0, panelW, 1, null);
        g.drawImage(fitted, 11 * scaleUnit, 0, 11 * scaleUnit + panelW, scaleUnit, 0, panelH - 1, panelW, panelH, null);

        // Mirror the exact fitted static/GIF cape frame onto Minecraft's Elytra wing UV box (22..46, 0..22)
        drawElytraFromPanel(g, fitted, scaleUnit, scaleUnit);

        g.dispose();
        return sheet;
    }
}
