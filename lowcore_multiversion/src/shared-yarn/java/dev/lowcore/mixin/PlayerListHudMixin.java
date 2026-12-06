package dev.lowcore.mixin;

import dev.lowcore.core.LowCorePresence;
import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/** Renders the LowCore / Golden PRO emblem next to LowCore players in the Tab player list. */
@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
    @Inject(method = "getPlayerName(Lnet/minecraft/client/network/PlayerListEntry;)Lnet/minecraft/text/Text;",
            at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$tabBadge(PlayerListEntry entry, CallbackInfoReturnable<Text> cir) {
        if (entry == null) return;
        Text original = cir.getReturnValue();
        if (original == null) return;
        try {
            Object profile = entry.getProfile();
            if (profile == null) return;
            UUID uuid = LowCorePresence.profileUuid(profile);
            String name = LowCorePresence.profileName(profile);
            Text tagged = GuiUtil.nameTagForPlayer(uuid, name, original, true);
            if (tagged != null && tagged != original) {
                cir.setReturnValue(tagged);
            }
        } catch (Throwable ignored) {
        }
    }
}
