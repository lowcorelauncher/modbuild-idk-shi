package dev.lowcore.mixin;

import dev.lowcore.cosmetic.LowCorePlayerState;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Tracks whether a PlayerEntityRenderState belongs to the local player in MC 1.21.11. */
@Mixin(PlayerEntityRenderState.class)
public class PlayerRenderStateMixin implements LowCorePlayerState {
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
