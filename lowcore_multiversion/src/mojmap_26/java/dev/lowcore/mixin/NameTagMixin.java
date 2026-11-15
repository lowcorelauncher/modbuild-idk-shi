package dev.lowcore.mixin;

import dev.lowcore.gui.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class NameTagMixin {
    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$nameTag(Entity entity, CallbackInfoReturnable<Component> info) {
        if ((Object) entity != Minecraft.getInstance().player) return;
        info.setReturnValue(GuiUtil.nameTag(info.getReturnValue()));
    }
}
