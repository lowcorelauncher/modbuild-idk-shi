package dev.lowcore.cosmetic;

/** Duck interface attached to PlayerEntityRenderState / AvatarRenderState to identify the local player cleanly. */
public interface LowCorePlayerState {
    boolean lowcore$isLocal();

    void lowcore$setLocal(boolean local);
}
