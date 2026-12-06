package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds the LowCore icon & PRO badge to the local player and all other LowCore players on MC 26.x. */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin {
    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$nameTag(Entity entity, CallbackInfoReturnable<Component> info) {
        if (!(entity instanceof Player player)) return;
        Component original = info.getReturnValue();
        if (original == null) return;
        try {
            String pname = player.getName() != null ? player.getName().getString() : "";
            Component tagged = GuiUtil.nameTagForPlayer(player.getUUID(), pname, original, false);
            if (tagged != null && tagged != original) {
                info.setReturnValue(tagged);
            }
        } catch (Throwable ignored) {
        }
    }
}
