package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds the configurable LowCore badge to the local player's nametag when enabled. */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void lowcore$nameTag(Entity entity, CallbackInfoReturnable<Text> info) {
        if ((Object) entity != MinecraftClient.getInstance().player) return;
        info.setReturnValue(GuiUtil.nameTag(info.getReturnValue()));
    }
}
