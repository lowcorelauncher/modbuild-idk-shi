package dev.lowcore.client;

import dev.lowcore.cosmetic.TextureBackend;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Uploads cosmetic and UI frames with direct 1.21.11 texture calls. */
public final class VersionTextureBackend implements TextureBackend {
    @Override
    public Object upload(BufferedImage image, String namespace, String path) throws Exception {
        return uploadBuffered(image, namespace, path);
    }

    public static Identifier uploadBuffered(BufferedImage image, String namespace, String path) throws Exception {
        Identifier id = Identifier.of(namespace, path);
        NativeImage pixels;
        try (ByteArrayInputStream input = new ByteArrayInputStream(png(image))) {
            pixels = NativeImage.read(input);
        }
        NativeImageBackedTexture texture =
                new NativeImageBackedTexture(() -> "lowcore-" + path, pixels);
        try {
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
        } catch (RuntimeException error) {
            texture.close();
            throw error;
        }
        return id;
    }

    private static byte[] png(BufferedImage image) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("No PNG image writer is available.");
            }
            return out.toByteArray();
        }
    }
}
