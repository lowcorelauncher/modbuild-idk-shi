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
                "Select a valid PNG/JPG image (GIF = PRO)",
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

    public static void setFitMode(int mode) {
        ConfigManager.setCapeConfig(ConfigManager.capePath(), ConfigManager.isCapeEnabled(), mode);
        if (!ConfigManager.capePath().isBlank()) {
            TEXTURE.reload(ConfigManager.capePath());
        }
    }

    public static BufferedImage previewFrame() {
        return TEXTURE.previewFrame();
    }

    public static Object activeIdentifier() {
        if (!enabled() || !hasCape()) return null;
        return TEXTURE.activeIdentifier();
    }

    public static void loadConfigured() {
        String p = ConfigManager.capePath();
        if (p != null && p.toLowerCase(Locale.ROOT).endsWith(".gif") && !LauncherGuard.isPremium()) {
            TEXTURE.clear();
            TEXTURE.setStatus("Animated GIF capes require LowCore PRO");
            return;
        }
        TEXTURE.loadConfigured(p);
    }

    public static void browseAndImport() {
        File chosen = TEXTURE.browse();
        if (chosen != null) importFile(chosen);
    }

    private static boolean isGifFile(File file) {
        if (file == null) return false;
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".gif")) return true;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] hdr = in.readNBytes(6);
            return hdr.length >= 6 && hdr[0] == 'G' && hdr[1] == 'I' && hdr[2] == 'F';
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void importFile(File file) {
        if (file == null || !file.isFile()) return;
        try {
            if (isGifFile(file) && !LauncherGuard.isPremium()) {
                TEXTURE.setStatus("Animated GIF capes require LowCore PRO");
                return;
            }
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

    private static BufferedImage toCapeTexture(BufferedImage src) {
        int scaleUnit = animated() ? (frameCount() > 12 ? 12 : 16) : 16;
        int maxSheetW = CAPE_W * scaleUnit;

        // Preserve native resolution on standard 2:1 cape sheets (64x32, 512x256, 1024x512, 2048x1024, etc.)
        if (src.getWidth() == src.getHeight() * 2 && src.getWidth() >= 64) {
            if (src.getWidth() <= maxSheetW) {
                return LocalTexture.toArgb(src);
            }
            return LocalTexture.resize(src, maxSheetW, maxSheetW / 2);
        }

        // Fit arbitrary images at crisp HD resolution onto the 10:16 cape UVs (e.g. 320x512 inside 2048x1024)
        int sheetW = CAPE_W * scaleUnit;
        int sheetH = CAPE_H * scaleUnit;
        int panelW = 10 * scaleUnit;
        int panelH = 16 * scaleUnit;

        BufferedImage sheet = new BufferedImage(sheetW, sheetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x16, 0x18, 0x20, 0xFF));
        g.fillRect(0, 0, sheetW, sheetH);

        BufferedImage fitted = switch (fitMode()) {
            case 1 -> LocalTexture.cover(src, panelW, panelH);
            case 2 -> LocalTexture.resize(src, panelW, panelH);
            default -> LocalTexture.contain(src, panelW, panelH);
        };

        // Front panel (s, s) and inner back panel (12s, s)
        g.drawImage(fitted, scaleUnit, scaleUnit, null);
        g.drawImage(fitted, 12 * scaleUnit, scaleUnit, null);

        // Extend 1px outer border strips onto left/right/top/bottom 3D cape edges
        g.drawImage(fitted, 0, scaleUnit, scaleUnit, scaleUnit + panelH, 0, 0, 1, panelH, null);
        g.drawImage(fitted, 11 * scaleUnit, scaleUnit, 12 * scaleUnit, scaleUnit + panelH, panelW - 1, 0, panelW, panelH, null);
        g.drawImage(fitted, scaleUnit, 0, scaleUnit + panelW, scaleUnit, 0, 0, panelW, 1, null);
        g.drawImage(fitted, 11 * scaleUnit, 0, 11 * scaleUnit + panelW, scaleUnit, 0, panelH - 1, panelW, panelH, null);

        g.dispose();
        return sheet;
    }
}
