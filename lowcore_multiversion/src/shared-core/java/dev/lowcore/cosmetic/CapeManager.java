package dev.lowcore.cosmetic;

import dev.lowcore.core.ConfigManager;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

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
                "Select a valid PNG or GIF image",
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
        loadConfigured();
    }

    public static boolean enabled() {
        return ConfigManager.isCapeEnabled();
    }

    public static void setEnabled(boolean enabled) {
        ConfigManager.setCapeConfig(ConfigManager.capePath(), enabled, ConfigManager.capeFit());
    }

    public static boolean hasCape() {
        return TEXTURE.hasTexture();
    }

    public static String status() {
        return TEXTURE.status();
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
        TEXTURE.loadConfigured(ConfigManager.capePath());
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

    public static void clear() {
        TEXTURE.clear();
        ConfigManager.setCapeConfig("", false, ConfigManager.capeFit());
    }

    public static void openFolder() {
        TEXTURE.openFolder();
    }

    private static BufferedImage toCapeTexture(BufferedImage src) {
        // If already standard 2:1 cape sheet aspect ratio (64x32, 128x64, etc.)
        if (src.getWidth() == src.getHeight() * 2 && src.getWidth() >= 64) {
            int w = 128;
            int h = 64;
            return LocalTexture.resize(src, w, h);
        }
        // Fit arbitrary art cleanly onto the 10x16 cape front + back UVs of a 128x64 cape sheet
        int sheetW = 128;
        int sheetH = 64;
        BufferedImage sheet = new BufferedImage(sheetW, sheetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x16, 0x18, 0x20, 0xFF));
        g.fillRect(0, 0, sheetW, sheetH);

        // Front panel on 2x sheet is x=2..22, y=2..34 (20x32); back is x=24..44, y=2..34
        BufferedImage fitted = switch (fitMode()) {
            case 1 -> LocalTexture.cover(src, 20, 32);
            case 2 -> LocalTexture.resize(src, 20, 32);
            default -> LocalTexture.contain(src, 20, 32);
        };
        g.drawImage(fitted, 2, 2, null);
        g.drawImage(fitted, 24, 2, null);
        g.dispose();
        return sheet;
    }
}
