package dev.lowcore.cosmetic;

import net.fabricmc.loader.api.FabricLoader;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LocalTexture {
    public static final int MAX_FRAMES = 64;
    public static final long MAX_BYTES = 16L * 1024L * 1024L;

    @FunctionalInterface
    public interface SizeCheck {
        boolean valid(int w, int h);
    }

    @FunctionalInterface
    public interface FrameTransform {
        BufferedImage transform(BufferedImage raw);
    }

    @FunctionalInterface
    public interface TextureTransform {
        BufferedImage transform(BufferedImage frame);
    }

    private final String folderName;
    private final String label;
    private final String emptyHint;
    private final String invalidHint;
    private final String texturePrefix;
    private final SizeCheck sizeCheck;

    private FrameTransform frameTransform;
    private TextureTransform textureTransform;
    private TextureBackend backend;

    private final List<BufferedImage> frames = new ArrayList<>();
    private final List<Integer> delays = new ArrayList<>();
    private final Map<Integer, Object> textures = new HashMap<>();
    private final Set<Integer> failedFrames = new HashSet<>();
    private final AtomicBoolean uploadQueued = new AtomicBoolean(false);
    private Object lastUploadedId;
    private BufferedImage cachedPreviewRaw;
    private BufferedImage cachedPreviewOut;

    private String status;
    private String loadedName = "";
    private int width;
    private int height;
    private long animationStart = System.currentTimeMillis();
    private volatile boolean loadingGif = false;

    private final Object lock = new Object();

    public LocalTexture(String folderName, String label, String emptyHint, String invalidHint,
                        String texturePrefix, SizeCheck sizeCheck) {
        this.folderName = folderName;
        this.label = label;
        this.emptyHint = emptyHint;
        this.invalidHint = invalidHint;
        this.texturePrefix = texturePrefix;
        this.sizeCheck = sizeCheck;
        this.status = emptyHint;
    }

    public boolean hasTexture() {
        synchronized (lock) {
            return !frames.isEmpty();
        }
    }

    public void setFrameTransform(FrameTransform ft) {
        synchronized (lock) {
            this.frameTransform = ft;
        }
    }

    public void setTextureTransform(TextureTransform tt) {
        synchronized (lock) {
            this.textureTransform = tt;
        }
    }

    public void setBackend(TextureBackend backend) {
        synchronized (lock) {
            this.backend = backend;
        }
    }

    public String status() {
        synchronized (lock) {
            return status;
        }
    }

    public void setStatus(String status) {
        synchronized (lock) {
            this.status = status;
        }
    }

    public String loadedName() {
        synchronized (lock) {
            return loadedName;
        }
    }

    public boolean animated() {
        synchronized (lock) {
            return frames.size() > 1;
        }
    }

    public boolean isLoadingGif() {
        return loadingGif;
    }

    public int frameCount() {
        synchronized (lock) {
            return frames.size();
        }
    }

    public int imageWidth() {
        synchronized (lock) {
            return width;
        }
    }

    public int imageHeight() {
        synchronized (lock) {
            return height;
        }
    }

    public int currentFrame() {
        synchronized (lock) {
            if (frames.size() <= 1) return 0;
            long total = 0;
            for (int d : delays) total += Math.max(20, d);
            if (total <= 0) return 0;
            long elapsed = (System.currentTimeMillis() - animationStart) % total;
            long acc = 0;
            for (int i = 0; i < frames.size(); i++) {
                acc += Math.max(20, delays.get(i));
                if (elapsed < acc) return i;
            }
            return 0;
        }
    }

    public BufferedImage previewFrame() {
        synchronized (lock) {
            if (frames.isEmpty()) return null;
            return frames.get(Math.min(frames.size() - 1, currentFrame()));
        }
    }

    public BufferedImage transformedPreviewFrame() {
        BufferedImage raw;
        TextureTransform tt;
        synchronized (lock) {
            if (frames.isEmpty()) return null;
            raw = frames.get(Math.min(frames.size() - 1, currentFrame()));
            if (cachedPreviewRaw == raw && cachedPreviewOut != null) {
                return cachedPreviewOut;
            }
            tt = textureTransform;
        }
        if (tt == null) {
            synchronized (lock) {
                cachedPreviewRaw = raw;
                cachedPreviewOut = raw;
            }
            return raw;
        }
        try {
            BufferedImage transformed = tt.transform(raw);
            synchronized (lock) {
                if (!frames.isEmpty()) {
                    cachedPreviewRaw = raw;
                    cachedPreviewOut = transformed;
                }
            }
            return transformed;
        } catch (Throwable ignored) {
            return raw;
        }
    }

    public Object activeIdentifier() {
        BufferedImage raw;
        TextureTransform tt;
        TextureBackend tb;
        Object fallbackId;
        int idx;
        synchronized (lock) {
            if (frames.isEmpty() || backend == null) return null;
            idx = currentFrame();
            if (textures.containsKey(idx)) return textures.get(idx);
            if (failedFrames.contains(idx)) return lastUploadedId;
            raw = frames.get(idx);
            tt = textureTransform;
            tb = backend;
            fallbackId = lastUploadedId;
        }
        if (!tb.canUploadNow()) {
            scheduleRenderThreadUpload(tb);
            return fallbackId;
        }
        try {
            BufferedImage ready = tt != null ? tt.transform(raw) : raw;
            String safeName = texturePrefix + "_" + System.nanoTime() + "_" + idx;
            Object id = tb.upload(ready, "lowcore", safeName);
            synchronized (lock) {
                if (idx < frames.size() && frames.get(idx) == raw) {
                    textures.put(idx, id);
                    lastUploadedId = id;
                    return id;
                }
            }
            return id;
        } catch (Throwable t) {
            if (isWrongThreadError(t)) {
                scheduleRenderThreadUpload(tb);
                return fallbackId;
            }
            synchronized (lock) {
                failedFrames.add(idx);
                status = "Upload failed: " + describe(t);
            }
            return fallbackId;
        }
    }

    private void scheduleRenderThreadUpload(TextureBackend tb) {
        if (tb == null || !uploadQueued.compareAndSet(false, true)) return;
        tb.enqueueOnRenderThread(() -> {
            uploadQueued.set(false);
            try {
                activeIdentifier();
            } catch (Throwable ignored) {
            }
        });
    }

    private static boolean isWrongThreadError(Throwable t) {
        Throwable cur = t;
        for (int depth = 0; cur != null && depth < 5; depth++) {
            String msg = cur.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("rendersystem")
                        || lower.contains("wrong thread")
                        || lower.contains("render thread")
                        || lower.contains("not on the main thread")
                        || lower.contains("opengl context")) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        return false;
    }

    public File folder() {
        Path p = FabricLoader.getInstance().getConfigDir().resolve("lowcore").resolve(folderName);
        try {
            Files.createDirectories(p);
        } catch (Throwable ignored) {
        }
        return p.toFile();
    }

    public void loadConfigured(String path) {
        if (path == null || path.isBlank()) {
            clear();
            return;
        }
        File f = new File(path);
        if (!f.isFile()) {
            f = new File(folder(), path);
        }
        if (f.isFile()) load(f);
        else clear();
    }

    public void reload(String path) {
        synchronized (lock) {
            textures.clear();
            failedFrames.clear();
            lastUploadedId = null;
            cachedPreviewRaw = null;
            cachedPreviewOut = null;
        }
        loadConfigured(path);
    }

    public void load(File file) {
        if (file == null || !file.isFile()) {
            fail("File not found");
            return;
        }
        if (file.length() > MAX_BYTES) {
            fail("Image exceeds 16 MB limit");
            return;
        }
        synchronized (lock) {
            clearFrames();
            try {
                String ext = extension(file.getName());
                if ("gif".equals(ext)) {
                    loadingGif = true;
                    try {
                        readGif(file);
                    } finally {
                        loadingGif = false;
                    }
                } else {
                    BufferedImage img = ImageIO.read(file);
                    if (img == null) {
                        fail(invalidHint);
                        return;
                    }
                    addFrame(img, 100);
                }
                if (frames.isEmpty()) {
                    fail(invalidHint);
                    return;
                }
                BufferedImage first = frames.get(0);
                if (sizeCheck != null && !sizeCheck.valid(first.getWidth(), first.getHeight())) {
                    clearFrames();
                    fail(invalidHint);
                    return;
                }
                this.width = first.getWidth();
                this.height = first.getHeight();
                this.loadedName = file.getName();
                this.animationStart = System.currentTimeMillis();
                this.status = label + ": " + loadedName + (animated() ? " (" + frames.size() + " frames)" : "");
            } catch (Throwable t) {
                clearFrames();
                fail(describe(t));
            }
        }
    }

    public File copyIntoFolder(File source, String name) throws Exception {
        File dir = folder();
        File target = new File(dir, name == null || name.isBlank() ? source.getName() : name);
        if (!source.getCanonicalFile().equals(target.getCanonicalFile())) {
            Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    public File browse() {
        return SystemFilePicker.pickImage("Choose " + label, folder());
    }

    public void clear() {
        synchronized (lock) {
            clearFrames();
            loadedName = "";
            width = 0;
            height = 0;
            status = emptyHint;
        }
    }

    public void openFolder() {
        File dir = folder();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                new ProcessBuilder("explorer.exe", dir.getAbsolutePath()).start();
            } else if (os.contains("mac") || os.contains("darwin")) {
                new ProcessBuilder("open", dir.getAbsolutePath()).start();
            } else {
                new ProcessBuilder("xdg-open", dir.getAbsolutePath()).start();
            }
        } catch (Throwable ignored) {
        }
    }

    private void clearFrames() {
        frames.clear();
        delays.clear();
        textures.clear();
        failedFrames.clear();
        lastUploadedId = null;
        cachedPreviewRaw = null;
        cachedPreviewOut = null;
    }

    private void addFrame(BufferedImage raw, int delayMs) {
        if (frames.size() >= MAX_FRAMES) return;
        BufferedImage processed = frameTransform != null ? frameTransform.transform(raw) : raw;
        frames.add(processed);
        delays.add(Math.max(20, delayMs));
    }

    private void readGif(File file) throws Exception {
        try (ImageInputStream stream = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) {
                BufferedImage fallback = ImageIO.read(file);
                if (fallback != null) addFrame(fallback, 100);
                return;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                int count = Math.min(MAX_FRAMES, reader.getNumImages(true));
                int canvasW = 0;
                int canvasH = 0;
                try {
                    canvasW = reader.getWidth(0);
                    canvasH = reader.getHeight(0);
                } catch (Throwable ignored) {
                }
                BufferedImage canvas = null;
                BufferedImage prevCanvas = null;
                for (int i = 0; i < count; i++) {
                    BufferedImage frame = reader.read(i);
                    int delay = 100;
                    int x = 0;
                    int y = 0;
                    String disposal = "none";
                    try {
                        IIOMetadata meta = reader.getImageMetadata(i);
                        IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree("javax_imageio_gif_image_1.0");
                        var gceList = root.getElementsByTagName("GraphicControlExtension");
                        if (gceList.getLength() > 0) {
                            IIOMetadataNode gce = (IIOMetadataNode) gceList.item(0);
                            delay = Math.max(20, Integer.parseInt(gce.getAttribute("delayTime")) * 10);
                            disposal = gce.getAttribute("disposalMethod");
                        }
                        var descList = root.getElementsByTagName("ImageDescriptor");
                        if (descList.getLength() > 0) {
                            IIOMetadataNode desc = (IIOMetadataNode) descList.item(0);
                            x = Integer.parseInt(desc.getAttribute("imageLeftPosition"));
                            y = Integer.parseInt(desc.getAttribute("imageTopPosition"));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (canvas == null) {
                        int cw = Math.max(canvasW, x + frame.getWidth());
                        int ch = Math.max(canvasH, y + frame.getHeight());
                        canvas = new BufferedImage(Math.max(1, cw), Math.max(1, ch), BufferedImage.TYPE_INT_ARGB);
                    }
                    if ("restoreToPrevious".equals(disposal)) {
                        prevCanvas = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
                        Graphics2D pg = prevCanvas.createGraphics();
                        pg.drawImage(canvas, 0, 0, null);
                        pg.dispose();
                    }
                    BufferedImage snapshot = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = snapshot.createGraphics();
                    g.drawImage(canvas, 0, 0, null);
                    g.drawImage(frame, x, y, null);
                    g.dispose();
                    addFrame(snapshot, delay);

                    if ("restoreToBackgroundColor".equals(disposal)) {
                        BufferedImage cleared = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
                        Graphics2D cg = cleared.createGraphics();
                        cg.drawImage(canvas, 0, 0, null);
                        cg.setComposite(java.awt.AlphaComposite.Clear);
                        cg.fillRect(x, y, frame.getWidth(), frame.getHeight());
                        cg.dispose();
                        canvas = cleared;
                    } else if ("restoreToPrevious".equals(disposal)) {
                        if (prevCanvas != null) {
                            canvas = prevCanvas;
                            prevCanvas = null;
                        }
                    } else {
                        canvas = snapshot;
                    }
                }
            } finally {
                reader.dispose();
            }
        }
    }

    private void fail(String msg) {
        status = msg == null || msg.isBlank() ? invalidHint : msg;
    }

    private static String extension(String name) {
        int idx = name.lastIndexOf('.');
        return idx < 0 ? "" : name.substring(idx + 1).toLowerCase(Locale.ROOT);
    }

    private static String describe(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    public static BufferedImage toArgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) return src;
        BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return copy;
    }

    public static BufferedImage cover(BufferedImage src, int targetW, int targetH) {
        double scale = Math.max((double) targetW / src.getWidth(), (double) targetH / src.getHeight());
        int dw = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int dh = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage scaled = resize(src, dw, dh);
        BufferedImage out = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        prepare(g, true);
        g.drawImage(scaled, (targetW - dw) / 2, (targetH - dh) / 2, null);
        g.dispose();
        return out;
    }

    public static BufferedImage contain(BufferedImage src, int targetW, int targetH) {
        double scale = Math.min((double) targetW / src.getWidth(), (double) targetH / src.getHeight());
        int dw = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int dh = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage scaled = resize(src, dw, dh);
        BufferedImage out = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        prepare(g, true);
        g.drawImage(scaled, (targetW - dw) / 2, (targetH - dh) / 2, null);
        g.dispose();
        return out;
    }

    public static BufferedImage resize(BufferedImage src, int targetW, int targetH) {
        int w = Math.max(1, targetW);
        int h = Math.max(1, targetH);
        if (src.getWidth() == w && src.getHeight() == h) {
            return toArgb(src);
        }

        BufferedImage current = src;
        int curW = src.getWidth();
        int curH = src.getHeight();

        // Progressive 2x halving prevents jagged aliasing when shrinking high-res photos/art
        while (curW / 2 > w || curH / 2 > h) {
            int nextW = Math.max(w, curW / 2);
            int nextH = Math.max(h, curH / 2);
            if (nextW == curW && nextH == curH) break;
            BufferedImage step = new BufferedImage(nextW, nextH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = step.createGraphics();
            prepare(g, false);
            g.drawImage(current, 0, 0, nextW, nextH, null);
            g.dispose();
            current = step;
            curW = nextW;
            curH = nextH;
        }

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        prepare(g, true);
        g.drawImage(current, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static void prepare(Graphics2D g, boolean bicubic) {
        g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                bicubic ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR
        );
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
    }
}
