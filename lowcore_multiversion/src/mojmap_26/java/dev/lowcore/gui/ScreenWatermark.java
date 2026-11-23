package dev.lowcore.gui;

import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Clean bottom-right LowCore studio watermark rendered inside Inventory (E / containers)
 * and Pause (ESC) menus on MC 26.x, featuring an automatic gleaming Gold PRO tier variant.
 */
public final class ScreenWatermark {
    private ScreenWatermark() {}

    public static void render(GuiGraphicsExtractor ctx, int screenW, int screenH, boolean isPauseScreen) {
        if (ctx == null || screenW < 160 || screenH < 100) return;
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod != null && !mod.bool("watermark")) return;

        Minecraft mc = Minecraft.getInstance();
        String playerName = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
        boolean isPro = LauncherGuard.isPremiumForPlayer(playerName);

        String brand = "LOWCORE";
        String badge = isPro ? "PRO" : "CLIENT";
        String hint = isPauseScreen ? "RSHIFT \u00B7 MODS" : "";

        int logoSize = 18;
        int brandW = GuiUtil.headingWidth(brand);
        int badgeTextW = GuiUtil.smallWidth(badge);
        int badgePillW = badgeTextW + 10;
        int hintW = hint.isEmpty() ? 0 : GuiUtil.smallWidth(hint);

        int padX = 10;
        int gap = 7;
        int contentW = logoSize + gap + brandW + 6 + badgePillW + (hintW > 0 ? (10 + hintW) : 0);
        int boxW = contentW + padX * 2;
        int boxH = 28;
        int x = screenW - boxW - 12;
        int y = screenH - boxH - 12;

        int bgCol = isPro ? 0xC814110A : 0xBA0B0D14;
        int rim = isPro ? 0x88FFD447 : 0x36FFFFFF;
        GuiUtil.fillRounded(ctx, x, y, boxW, boxH, 8, bgCol);
        GuiUtil.drawRoundedBorder(ctx, x, y, boxW, boxH, 8, rim);

        int cx = x + padX;
        int logoY = y + (boxH - logoSize) / 2;
        if (isPro) {
            GuiUtil.drawProLogo(ctx, cx, logoY, logoSize);
        } else {
            GuiUtil.drawWhiteLogo(ctx, cx, logoY, logoSize);
        }
        cx += logoSize + gap;

        int textY = y + (boxH - 8) / 2;
        GuiUtil.heading(ctx, brand, cx, textY, isPro ? 0xFFFFF6D6 : 0xFFF2F5FA);
        cx += brandW + 6;

        int pillH = 14;
        int pillY = y + (boxH - pillH) / 2;
        if (isPro) {
            GuiUtil.fillRounded(ctx, cx, pillY, badgePillW, pillH, 5, 0xFFF2C238);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFF171206);
        } else {
            GuiUtil.fillRounded(ctx, cx, pillY, badgePillW, pillH, 5, 0x22FFFFFF);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFFD0D7E5);
        }
        cx += badgePillW;

        if (hintW > 0) {
            ctx.fill(cx + 4, y + 8, cx + 5, y + boxH - 8, isPro ? 0x44FFD447 : 0x30FFFFFF);
            GuiUtil.small(ctx, hint, cx + 10, y + (boxH - 8) / 2, isPro ? 0xCCFFE596 : 0xAAB8C2D6);
        }
    }
}
