package dev.lowcore.gui;

import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

/**
 * Clean bottom-right LowCore studio watermark rendered inside Inventory (E / containers)
 * and Pause (ESC) menus, featuring an automatic gleaming Gold PRO tier variant.
 */
public final class ScreenWatermark {
    private ScreenWatermark() {}

    public static void render(DrawContext ctx, int screenW, int screenH, boolean isPauseScreen) {
        if (ctx == null || screenW < 160 || screenH < 100) return;
        Module mod = ModuleManager.get("nametag_prefix");
        if (mod != null && !mod.bool("watermark")) return;

        MinecraftClient mc = MinecraftClient.getInstance();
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

        // Subtle shadow + frosted dark glass pill
        GuiUtil.fillRounded(ctx, x, y + 2, boxW, boxH, 9, 0x36000000);
        int bgTop = isPro ? 0xD215120B : 0xC60C0E14;
        int bgBot = isPro ? 0xD80D0B07 : 0xCE080A0F;
        int rim = isPro ? 0x99FFD447 : 0x42FFFFFF;
        GuiUtil.fillRoundedGradient(ctx, x, y, boxW, boxH, 9, bgTop, bgBot);
        ctx.fill(x + 10, y + 1, x + boxW - 10, y + 2, isPro ? 0x66FFE999 : 0x26FFFFFF);
        GuiUtil.drawRoundedBorder(ctx, x, y, boxW, boxH, 9, rim);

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
            GuiUtil.fillRoundedGradient(ctx, cx, pillY, badgePillW, pillH, 5, 0xFFFFE066, 0xFFD99B16);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFF171206);
        } else {
            GuiUtil.fillRounded(ctx, cx, pillY, badgePillW, pillH, 5, 0x24FFFFFF);
            GuiUtil.drawRoundedBorder(ctx, cx, pillY, badgePillW, pillH, 5, 0x38FFFFFF);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFFD0D7E5);
        }
        cx += badgePillW;

        if (hintW > 0) {
            ctx.fill(cx + 4, y + 8, cx + 5, y + boxH - 8, isPro ? 0x44FFD447 : 0x30FFFFFF);
            GuiUtil.small(ctx, hint, cx + 10, y + (boxH - 8) / 2, isPro ? 0xCCFFE596 : 0xAAB8C2D6);
        }
    }
}
