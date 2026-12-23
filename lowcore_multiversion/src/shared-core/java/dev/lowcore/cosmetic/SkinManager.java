package dev.lowcore.cosmetic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class SkinManager {
    private static final int MAX_SKIN_DIM = 1024;
    private static final LocalTexture TEXTURE = createTexture();
    private static final ConcurrentHashMap<String, BufferedImage> DEFAULT_PREVIEW_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> DEFAULT_PREVIEW_INFLIGHT = ConcurrentHashMap.newKeySet();

    private SkinManager() {
    }

    private static LocalTexture createTexture() {
        LocalTexture tex = new LocalTexture(
                "skins",
                "Skin",
                "Default / Auth skin",
                "Select a valid skin PNG (64x64 or 64x32)",
                "skin",
                (w, h) -> w >= 64 && h >= 32 && (w == h || w == h * 2)
        );
        tex.setTextureTransform(SkinManager::toSkinTexture);
        return tex;
    }

    public static void setBackend(TextureBackend backend) {
        TEXTURE.setBackend(backend);
    }

    public static void init() {
        ConfigManager.syncLauncherCosmeticsOnce();
        loadConfigured();
    }

    public static void syncFromLauncher() {
        ConfigManager.syncLauncherCosmetics(true);
        CapeManager.loadConfigured();
        loadConfigured();
        if (hasSkin()) {
            TEXTURE.setStatus("Synced skin from LowCore Launcher");
        } else {
            TEXTURE.setStatus("No custom launcher skin active");
        }
    }

    public static boolean enabled() {
        return ConfigManager.isSkinEnabled();
    }

    public static void setEnabled(boolean enabled) {
        ConfigManager.setSkinConfig(
                ConfigManager.skinPath(),
                enabled,
                ConfigManager.isSkinSlim(),
                ConfigManager.isSkinElyFallback()
        );
        if (enabled && !hasSkin() && !ConfigManager.skinPath().isBlank()) {
            loadConfigured();
        }
    }

    public static boolean isSlim() {
        return ConfigManager.isSkinSlim();
    }

    public static void setSlim(boolean slim) {
        ConfigManager.setSkinSlim(slim);
    }

    public static boolean hasSkin() {
        return TEXTURE.hasTexture();
    }

    public static String status() {
        return TEXTURE.status();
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

    public static BufferedImage previewFrame() {
        return TEXTURE.transformedPreviewFrame();
    }

    /**
     * Returns the equipped custom skin frame if enabled, or asynchronously fetches & caches
     * the player's Mojang/Minotar/Ely.by skin strictly for UI 3D preview & Profile Card avatar.
     */
    public static BufferedImage previewFrameOrDefault(String username) {
        if (enabled() && hasSkin()) {
            BufferedImage custom = previewFrame();
            if (custom != null) return custom;
        }
        if (username == null || username.isBlank()) return null;
        String key = username.trim().toLowerCase(Locale.ROOT);
        BufferedImage cached = DEFAULT_PREVIEW_CACHE.get(key);
        if (cached != null) return cached;
        if (isValidUsername(username.trim()) && DEFAULT_PREVIEW_INFLIGHT.size() < 8 && DEFAULT_PREVIEW_INFLIGHT.add(key)) {
            final String uname = username.trim();
            Thread t = new Thread(() -> {
                try {
                    BufferedImage fetched = fetchDefaultPreviewSkin(uname);
                    if (fetched != null) {
                        DEFAULT_PREVIEW_CACHE.put(key, fetched);
                    }
                } catch (Throwable ignored) {
                }
            }, "lowcore-skin-preview-" + key);
            t.setDaemon(true);
            t.start();
        }
        return null;
    }

    private static BufferedImage fetchDefaultPreviewSkin(String uname) {
        try {
            String enc = URLEncoder.encode(uname, StandardCharsets.UTF_8);
            String[] urls = {
                    "https://minotar.net/skin/" + enc,
                    "https://skinsystem.ely.by/skins/" + enc + ".png"
            };
            for (String url : urls) {
                try {
                    byte[] png = downloadAnyBytes(url, 2 * 1024 * 1024);
                    if (png == null || png.length < 64) continue;
                    BufferedImage raw;
                    try (ByteArrayInputStream in = new ByteArrayInputStream(png)) {
                        raw = ImageIO.read(in);
                    }
                    if (raw != null && raw.getWidth() >= 64 && raw.getHeight() >= 32
                            && (raw.getWidth() == raw.getHeight() || raw.getWidth() == raw.getHeight() * 2)) {
                        return toSkinTexture(raw);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static byte[] downloadAnyBytes(String rawUrl, int maxBytes) throws Exception {
        String cur = rawUrl;
        for (int hops = 0; hops < 4; hops++) {
            HttpURLConnection conn = (HttpURLConnection) URI.create(cur).toURL().openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "LowCoreClient/2.0");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isBlank()) return null;
                URI resolved = URI.create(cur).resolve(loc.trim());
                String host = resolved.getHost();
                if (host == null) return null;
                String hl = host.toLowerCase(Locale.ROOT);
                if (!hl.endsWith("minotar.net") && !hl.endsWith("ely.by") && !hl.endsWith("minecraft.net") && !hl.endsWith("mojang.com")) {
                    return null;
                }
                cur = resolved.toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) return null;
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            } finally {
                conn.disconnect();
            }
        }
        return null;
    }

    public static Object activeIdentifier() {
        if (!enabled() || !hasSkin()) return null;
        return TEXTURE.activeIdentifier();
    }

    public static void loadConfigured() {
        TEXTURE.loadConfigured(ConfigManager.skinPath());
    }

    public static void browseAndImport() {
        File chosen = TEXTURE.browse();
        if (chosen != null) importFile(chosen);
    }

    public static void importFile(File file) {
        if (file == null || !file.isFile()) return;
        try {
            BufferedImage probe = ImageIO.read(file);
            if (probe == null || probe.getWidth() < 64 || probe.getHeight() < 32
                    || (probe.getWidth() != probe.getHeight() && probe.getWidth() != probe.getHeight() * 2)) {
                TEXTURE.setStatus("Select a valid skin PNG (64x64 or 64x32)");
                return;
            }
            File copied = TEXTURE.copyIntoFolder(file, file.getName());
            ConfigManager.setSkinConfig(
                    copied.getName(),
                    true,
                    ConfigManager.isSkinSlim(),
                    ConfigManager.isSkinElyFallback()
            );
            TEXTURE.load(copied);
        } catch (Throwable t) {
            TEXTURE.setStatus("Skin import failed: " + t.getMessage());
        }
    }

    public static void importElyByUsername(String rawUsername) {
        String uname = rawUsername == null ? "" : rawUsername.trim();
        if (!isValidUsername(uname)) {
            TEXTURE.setStatus("Copy an Ely.by username (3-16 chars) or sync IGN");
            return;
        }
        fetchElyByUsername(uname, false);
    }

    private static boolean isValidUsername(String uname) {
        if (uname == null || uname.length() < 3 || uname.length() > 16) return false;
        for (int i = 0; i < uname.length(); i++) {
            char c = uname.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }

    private static void fetchElyByUsername(String uname, boolean silentIfMissing) {
        if (!silentIfMissing) {
            TEXTURE.setStatus("Checking Ely.by for " + uname + "...");
        }
        Thread worker = new Thread(() -> {
            try {
                String enc = URLEncoder.encode(uname, StandardCharsets.UTF_8);
                String texUrl = null;
                boolean slimModel = ConfigManager.isSkinSlim();

                try {
                    byte[] jsonBytes = downloadBytes("https://skinsystem.ely.by/textures/" + enc, 256 * 1024);
                    if (jsonBytes != null) {
                        JsonObject root = JsonParser.parseString(new String(jsonBytes, StandardCharsets.UTF_8)).getAsJsonObject();
                        if (root.has("SKIN") && root.get("SKIN").isJsonObject()) {
                            JsonObject skinObj = root.getAsJsonObject("SKIN");
                            if (skinObj.has("url") && skinObj.get("url").isJsonPrimitive()) {
                                String cand = skinObj.get("url").getAsString().trim();
                                if (cand.startsWith("http://skinsystem.ely.by/") || cand.startsWith("https://skinsystem.ely.by/")) {
                                    texUrl = cand.startsWith("http://") ? ("https://" + cand.substring(7)) : cand;
                                }
                            }
                            if (skinObj.has("metadata") && skinObj.get("metadata").isJsonObject()) {
                                JsonObject meta = skinObj.getAsJsonObject("metadata");
                                if (meta.has("model") && meta.get("model").isJsonPrimitive()) {
                                    slimModel = "slim".equalsIgnoreCase(meta.get("model").getAsString().trim());
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }

                if (texUrl == null || texUrl.isBlank()) {
                    texUrl = "https://skinsystem.ely.by/skins/" + enc + ".png";
                }

                byte[] pngBytes = downloadBytes(texUrl, 4 * 1024 * 1024);
                if (pngBytes == null || pngBytes.length < 64) {
                    if (!silentIfMissing) TEXTURE.setStatus("No Ely.by skin found for " + uname);
                    return;
                }
                BufferedImage img;
                try (ByteArrayInputStream in = new ByteArrayInputStream(pngBytes)) {
                    img = ImageIO.read(in);
                }
                if (img == null || img.getWidth() < 64 || img.getHeight() < 32
                        || (img.getWidth() != img.getHeight() && img.getWidth() != img.getHeight() * 2)) {
                    if (!silentIfMissing) TEXTURE.setStatus("Invalid Ely.by skin image for " + uname);
                    return;
                }

                String fname = "ely_" + uname.toLowerCase(Locale.ROOT) + ".png";
                File out = new File(TEXTURE.folder(), fname);
                Files.write(out.toPath(), pngBytes);
                ConfigManager.setSkinConfig(out.getName(), true, slimModel, ConfigManager.isSkinElyFallback());
                TEXTURE.load(out);
            } catch (Throwable t) {
                if (!silentIfMissing) {
                    TEXTURE.setStatus("Ely.by lookup failed: " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName()));
                }
            }
        }, "lowcore-ely-skin-dl");
        worker.setDaemon(true);
        worker.start();
    }

    private static byte[] downloadBytes(String rawUrl, int maxBytes) throws Exception {
        String cur = rawUrl;
        for (int hops = 0; hops < 4; hops++) {
            HttpURLConnection conn = (HttpURLConnection) URI.create(cur).toURL().openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(7000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "LowCoreClient/2.0");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isBlank()) return null;
                URI resolved = URI.create(cur).resolve(loc.trim());
                String host = resolved.getHost();
                if (host == null || !host.toLowerCase(Locale.ROOT).endsWith("ely.by")) {
                    return null;
                }
                cur = resolved.toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) {
                        conn.disconnect();
                        return null;
                    }
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            } finally {
                conn.disconnect();
            }
        }
        return null;
    }

    public static void clear() {
        TEXTURE.clear();
        ConfigManager.setSkinConfig("", false, ConfigManager.isSkinSlim(), ConfigManager.isSkinElyFallback());
    }

    public static void openFolder() {
        TEXTURE.openFolder();
    }

    private static BufferedImage toSkinTexture(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage square;
        if (w == h * 2 && w >= 64) {
            square = convertLegacyToModern(src, w);
        } else {
            square = LocalTexture.toArgb(src);
        }
        if (square.getWidth() > MAX_SKIN_DIM || square.getHeight() > MAX_SKIN_DIM) {
            return LocalTexture.resize(square, MAX_SKIN_DIM, MAX_SKIN_DIM);
        }
        return square;
    }

    private static BufferedImage convertLegacyToModern(BufferedImage src, int sheetW) {
        BufferedImage out = new BufferedImage(sheetW, sheetW, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, null);

        // Right Leg (0,16,16,16) -> Left Leg (16,48,16,16)
        copyFlipX(src, g, sheetW, 4, 16, 4, 4, 20, 48);
        copyFlipX(src, g, sheetW, 8, 16, 4, 4, 24, 48);
        copyFlipX(src, g, sheetW, 0, 20, 4, 12, 24, 52);
        copyFlipX(src, g, sheetW, 4, 20, 4, 12, 20, 52);
        copyFlipX(src, g, sheetW, 8, 20, 4, 12, 16, 52);
        copyFlipX(src, g, sheetW, 12, 20, 4, 12, 28, 52);

        // Right Arm (40,16,16,16) -> Left Arm (32,48,16,16)
        copyFlipX(src, g, sheetW, 44, 16, 4, 4, 36, 48);
        copyFlipX(src, g, sheetW, 48, 16, 4, 4, 40, 48);
        copyFlipX(src, g, sheetW, 40, 20, 4, 12, 40, 52);
        copyFlipX(src, g, sheetW, 44, 20, 4, 12, 36, 52);
        copyFlipX(src, g, sheetW, 48, 20, 4, 12, 32, 52);
        copyFlipX(src, g, sheetW, 52, 20, 4, 12, 44, 52);

        g.dispose();
        return out;
    }

    private static void copyFlipX(BufferedImage src, Graphics2D g, int sheetW,
                                  int sx, int sy, int w, int h, int dx, int dy) {
        int sx1 = (sx * sheetW) / 64;
        int sy1 = (sy * sheetW) / 64;
        int sx2 = ((sx + w) * sheetW) / 64;
        int sy2 = ((sy + h) * sheetW) / 64;
        int dx1 = (dx * sheetW) / 64;
        int dy1 = (dy * sheetW) / 64;
        int dx2 = ((dx + w) * sheetW) / 64;
        int dy2 = ((dy + h) * sheetW) / 64;
        g.drawImage(src, dx2, dy1, dx1, dy2, sx1, sy1, sx2, sy2, null);
    }
}
