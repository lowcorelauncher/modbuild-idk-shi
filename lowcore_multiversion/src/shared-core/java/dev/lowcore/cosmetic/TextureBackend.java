package dev.lowcore.cosmetic;

import java.awt.image.BufferedImage;

@FunctionalInterface
public interface TextureBackend {
    Object upload(BufferedImage image, String namespace, String path) throws Exception;

    default boolean canUploadNow() {
        return true;
    }

    default void enqueueOnRenderThread(Runnable task) {
        if (task != null) task.run();
    }
}
