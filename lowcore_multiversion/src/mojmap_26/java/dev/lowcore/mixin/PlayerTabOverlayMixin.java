package dev.lowcore.mixin;

import dev.lowcore.core.LowCorePresence;
import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/** Renders the LowCore / Golden PRO emblem next to LowCore players in the Tab player list on MC 26.x. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Inject(method = "getNameForDisplay(Lnet/minecraft/client/multiplayer/PlayerInfo;)Lnet/minecraft/network/chat/Component;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$tabBadge(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        if (info == null) return;
        Component original = cir.getReturnValue();
        if (original == null) return;
        try {
            Object profile = info.getProfile();
            if (profile == null) return;
            UUID uuid = LowCorePresence.profileUuid(profile);
            String name = LowCorePresence.profileName(profile);
            Component tagged = GuiUtil.nameTagForPlayer(uuid, name, original, true);
            if (tagged != null && tagged != original) {
                cir.setReturnValue(tagged);
            }
        } catch (Throwable ignored) {
        }
    }
}
