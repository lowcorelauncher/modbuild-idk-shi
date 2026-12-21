package dev.lowcore.client;

import dev.lowcore.cosmetic.FastPngEncoder;
import dev.lowcore.cosmetic.TextureBackend;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.util.concurrent.ConcurrentHashMap;

public final class VersionTextureBackend implements TextureBackend {
    private static final ConcurrentHashMap<String, NativeImageBackedTexture> DYNAMIC_CACHE = new ConcurrentHashMap<>();
    private static Identifier whiteTexId;

    @Override
    public Object upload(BufferedImage image, String namespace, String path) throws Exception {
        return uploadBuffered(image, namespace, path);
    }

    @Override
    public boolean canUploadNow() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null && mc.isOnThread();
    }

    @Override
    public void enqueueOnRenderThread(Runnable task) {
        if (task == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) {
            mc.execute(task);
        }
    }

    public static Identifier uploadBuffered(BufferedImage image, String namespace, String path) throws Exception {
        Identifier id = Identifier.of(namespace, path);
        NativeImage pixels;
        try (ByteArrayInputStream input = new ByteArrayInputStream(FastPngEncoder.encode(image))) {
            pixels = NativeImage.read(input);
        }
        NativeImageBackedTexture texture = new NativeImageBackedTexture(pixels);
        try {
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
        } catch (RuntimeException error) {
            texture.close();
            throw error;
        }
        return id;
    }

    /** Reuses an existing GPU texture when dimensions match, preventing leaks on live 3D UI updates. */
    public static Identifier uploadDynamic(BufferedImage image, String namespace, String path) throws Exception {
        String key = namespace + ":" + path;
        Identifier id = Identifier.of(namespace, path);
        NativeImageBackedTexture existing = DYNAMIC_CACHE.get(key);
        if (existing != null && existing.getImage() != null
                && existing.getImage().getWidth() == image.getWidth()
                && existing.getImage().getHeight() == image.getHeight()) {
            NativeImage img = existing.getImage();
            int w = image.getWidth();
            int h = image.getHeight();
            int[] src = (image.getType() == BufferedImage.TYPE_INT_ARGB && image.getRaster().getDataBuffer() instanceof DataBufferInt dbi)
                    ? dbi.getData()
                    : image.getRGB(0, 0, w, h, null, 0, w);
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int argb = src[row + x];
                    int abgr = (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF);
                    img.setColor(x, y, abgr);
                }
            }
            existing.upload();
            return id;
        }
        NativeImage pixels;
        try (ByteArrayInputStream input = new ByteArrayInputStream(FastPngEncoder.encode(image))) {
            pixels = NativeImage.read(input);
        }
        NativeImageBackedTexture texture = new NativeImageBackedTexture(pixels);
        try {
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
            DYNAMIC_CACHE.put(key, texture);
        } catch (RuntimeException error) {
            texture.close();
            throw error;
        }
        return id;
    }

    public static Identifier ensureWhiteTexture() {
        if (whiteTexId != null) return whiteTexId;
        try {
            BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    img.setRGB(x, y, 0xFFFFFFFF);
                }
            }
            whiteTexId = uploadBuffered(img, "lowcore", "textures/cosmetic_white.png");
            return whiteTexId;
        } catch (Throwable ignored) {
            return Identifier.of("lowcore", "textures/cosmetic_white.png");
        }
    }
}
