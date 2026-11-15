package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;

@FunctionalInterface
public interface TextureBackend {
    Object upload(BufferedImage image, String namespace, String path) throws Exception;
}
