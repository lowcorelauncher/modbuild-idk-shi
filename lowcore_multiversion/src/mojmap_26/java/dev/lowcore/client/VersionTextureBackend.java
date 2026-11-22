package dev.lowcore.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.lowcore.cosmetic.FastPngEncoder;
import dev.lowcore.cosmetic.TextureBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

public final class VersionTextureBackend implements TextureBackend {
    @Override
    public Object upload(BufferedImage image, String namespace, String path) throws Exception {
        return uploadBuffered(image, namespace, path);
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
}
