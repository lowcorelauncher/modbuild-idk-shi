package dev.lowcore.mixin;

import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Tracks whether an AvatarRenderState belongs to the local player in MC 26.x. */
@Mixin(AvatarRenderState.class)
public class AvatarRenderStateMixin implements LowCorePlayerState {
    @Unique
    private boolean lowcore$local;

    @Override
    public boolean lowcore$isLocal() {
        return lowcore$local;
    }

    @Override
    public void lowcore$setLocal(boolean local) {
        this.lowcore$local = local;
    }
}
