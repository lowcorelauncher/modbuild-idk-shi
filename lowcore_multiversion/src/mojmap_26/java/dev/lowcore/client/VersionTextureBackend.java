package dev.lowcore.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.lowcore.cosmetic.FastPngEncoder;
import dev.lowcore.cosmetic.TextureBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.concurrent.ConcurrentHashMap;

public final class VersionTextureBackend implements TextureBackend {
    private static final ConcurrentHashMap<String, DynamicTexture> DYNAMIC_CACHE = new ConcurrentHashMap<>();
    private static Identifier whiteTexId;

    @Override
    public Object upload(BufferedImage image, String namespace, String path) throws Exception {
        return uploadBuffered(image, namespace, path);
    }

    @Override
    public boolean canUploadNow() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.isSameThread();
    }

    @Override
    public void enqueueOnRenderThread(Runnable task) {
        if (task == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(task);
        }
    }

    public static Identifier uploadBuffered(BufferedImage image, String namespace, String path) throws Exception {
        Identifier id = Identifier.fromNamespaceAndPath(namespace, path);
        NativeImage pixels;
        try (ByteArrayInputStream input = new ByteArrayInputStream(FastPngEncoder.encode(image))) {
            pixels = NativeImage.read(input);
        }
        DynamicTexture texture = new DynamicTexture(() -> "lowcore-" + path, pixels);
        try {
            Minecraft.getInstance().getTextureManager().register(id, texture);
        } catch (RuntimeException error) {
            texture.close();
            throw error;
        }
        return id;
    }

    public static Identifier uploadDynamic(BufferedImage image, String namespace, String path) throws Exception {
        String key = namespace + ":" + path;
        Identifier id = Identifier.fromNamespaceAndPath(namespace, path);
        NativeImage pixels;
        try (ByteArrayInputStream input = new ByteArrayInputStream(FastPngEncoder.encode(image))) {
            pixels = NativeImage.read(input);
        }
        DynamicTexture existing = DYNAMIC_CACHE.get(key);
        if (existing != null) {
            try {
                existing.setPixels(pixels);
                existing.upload();
                return id;
            } catch (Throwable ignored) {
                DYNAMIC_CACHE.remove(key);
            }
        }
        DynamicTexture texture = new DynamicTexture(() -> "lowcore-" + path, pixels);
        try {
            Minecraft.getInstance().getTextureManager().register(id, texture);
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
            return Identifier.fromNamespaceAndPath("lowcore", "textures/cosmetic_white.png");
        }
    }
}
