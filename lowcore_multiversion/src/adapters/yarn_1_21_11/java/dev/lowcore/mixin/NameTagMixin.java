package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds the LowCore icon & PRO badge to the local player and all other LowCore players on MC 1.21.11. */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$nameTag(Entity entity, CallbackInfoReturnable<Text> info) {
        if (!(entity instanceof PlayerEntity player)) return;
        Text original = info.getReturnValue();
        if (original == null) return;
        try {
            String pname = player.getName() != null ? player.getName().getString() : "";
            Text tagged = GuiUtil.nameTagForPlayer(player.getUuid(), pname, original, false);
            if (tagged != null && tagged != original) {
                info.setReturnValue(tagged);
            }
        } catch (Throwable ignored) {
        }
    }
}
