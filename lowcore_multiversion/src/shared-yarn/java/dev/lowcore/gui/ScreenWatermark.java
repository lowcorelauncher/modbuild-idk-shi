package dev.lowcore.gui;

import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.core.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

/**
 * Clean bottom-right LowCore studio watermark rendered inside Inventory (E / containers)
 * and Pause (ESC) menus, plus a one-time first-launch welcome toast reminding new users
 * to press Right Shift for the Mod Menu.
 */
public final class ScreenWatermark {
    private static long firstLaunchWorldMs = 0L;
    private static long firstLaunchMenuMs = 0L;
    private static boolean welcomeChatSent = false;

    private ScreenWatermark() {}

    public static void tickWelcome(MinecraftClient mc) {
        if (mc == null || ConfigManager.hasSeenWelcomeHint()) return;
        if (mc.player != null && !welcomeChatSent) {
            welcomeChatSent = true;
            if (firstLaunchWorldMs == 0L) {
                firstLaunchWorldMs = System.currentTimeMillis();
            }
            mc.player.sendMessage(
                    Text.literal("\u00A76[LowCore]\u00A7r Welcome! Press \u00A7eRight Shift (RSHIFT)\u00A7r to open the Mod Menu, or \u00A7eRight Ctrl (RCTRL)\u00A7r for the HUD Editor."),
                    false
            );
        }
    }

    public static void renderFirstLaunchHint(DrawContext ctx, int screenW, int screenH, boolean inWorldHud) {
        if (ctx == null || screenW < 220 || screenH < 120 || ConfigManager.hasSeenWelcomeHint()) return;
        long now = System.currentTimeMillis();
        if (inWorldHud) {
            if (firstLaunchWorldMs == 0L) firstLaunchWorldMs = now;
            long elapsed = now - firstLaunchWorldMs;
            if (elapsed >= 14000L) {
                ConfigManager.markWelcomeHintShown();
                return;
            }
        } else if (firstLaunchMenuMs == 0L) {
            firstLaunchMenuMs = now;
        }

        long refStart = inWorldHud ? firstLaunchWorldMs : firstLaunchMenuMs;
        long age = Math.max(0L, now - refStart);
        float alphaMul = 1.0f;
        if (age < 400L) {
            alphaMul = age / 400.0f;
        } else if (inWorldHud && age > 12800L) {
            alphaMul = Math.max(0.0f, (14000L - age) / 1200.0f);
        }
        int alphaBg = Math.max(20, Math.min(230, Math.round(224 * alphaMul)));
        int alphaTxt = Math.max(25, Math.min(255, Math.round(255 * alphaMul)));
        int alphaSub = Math.max(20, Math.min(220, Math.round(210 * alphaMul)));

        String title = "LOWCORE CLIENT READY";
        String sub = "Press Right Shift (RSHIFT) to open Mod Menu  \u00B7  Right Ctrl (RCTRL) for HUD";
        int titleW = GuiUtil.headingWidth(title);
        int subW = GuiUtil.smallWidth(sub);
        int logoSize = 20;
        int boxW = Math.min(screenW - 24, Math.max(titleW, subW) + logoSize + 36);
        int boxH = 38;
        int x = (screenW - boxW) / 2;
        int y = 12;

        Theme t = ModuleManager.theme();
        int accent = Theme.effectiveAccent(t, 0L);
        int bgCol = GuiUtil.alpha(0x0D1018, alphaBg);
        int rimCol = GuiUtil.alpha(accent, Math.round(180 * alphaMul));
        GuiUtil.fillRounded(ctx, x, y, boxW, boxH, 9, bgCol);
        GuiUtil.drawRoundedBorder(ctx, x, y, boxW, boxH, 9, rimCol);
        GuiUtil.fillRounded(ctx, x + 5, y + 7, 3, boxH - 14, 1, GuiUtil.alpha(accent, alphaTxt));

        MinecraftClient mc = MinecraftClient.getInstance();
        String pName = (mc != null && mc.player != null) ? mc.player.getName().getString() : "";
        boolean isPro = LauncherGuard.isPremiumForPlayer(pName);
        if (Theme.shouldUseChristmasLogo(ConfigManager.themeId())) {
            GuiUtil.drawLogo(ctx, x + 13, y + (boxH - logoSize) / 2, logoSize, 1.0f, accent);
        } else if (isPro) {
            GuiUtil.drawProLogo(ctx, x + 13, y + (boxH - logoSize) / 2, logoSize);
        } else {
            GuiUtil.drawWhiteLogo(ctx, x + 13, y + (boxH - logoSize) / 2, logoSize);
        }

        int tx = x + 13 + logoSize + 9;
        GuiUtil.heading(ctx, title, tx, y + 7, GuiUtil.alpha(isPro ? 0xFFE58F : 0xF8FAFC, alphaTxt));
        GuiUtil.small(ctx, sub, tx, y + 21, GuiUtil.alpha(0xCBD5E1, alphaSub));
    }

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

        int bgCol = 0xBA0B0D14;
        int rim = isPro ? 0x56FFD447 : 0x36FFFFFF;
        GuiUtil.fillRounded(ctx, x, y, boxW, boxH, 8, bgCol);
        GuiUtil.drawRoundedBorder(ctx, x, y, boxW, boxH, 8, rim);

        int cx = x + padX;
        int logoY = y + (boxH - logoSize) / 2;
        if (Theme.shouldUseChristmasLogo(ConfigManager.themeId())) {
            GuiUtil.drawLogo(ctx, cx, logoY, logoSize, 1.0f, Theme.effectiveAccent(ModuleManager.theme(), 0L));
        } else if (isPro) {
            GuiUtil.drawProLogo(ctx, cx, logoY, logoSize);
        } else {
            GuiUtil.drawWhiteLogo(ctx, cx, logoY, logoSize);
        }
        cx += logoSize + gap;

        int textY = y + (boxH - 8) / 2;
        GuiUtil.heading(ctx, brand, cx, textY, 0xFFF2F5FA);
        cx += brandW + 6;

        int pillH = 14;
        int pillY = y + (boxH - pillH) / 2;
        if (isPro) {
            GuiUtil.fillRounded(ctx, cx, pillY, badgePillW, pillH, 5, 0x26F2C238);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFFFDE68A);
        } else {
            GuiUtil.fillRounded(ctx, cx, pillY, badgePillW, pillH, 5, 0x22FFFFFF);
            GuiUtil.small(ctx, badge, cx + 5, pillY + 3, 0xFFD0D7E5);
        }
        cx += badgePillW;

        if (hintW > 0) {
            ctx.fill(cx + 4, y + 8, cx + 5, y + boxH - 8, 0x30FFFFFF);
            GuiUtil.small(ctx, hint, cx + 10, y + (boxH - 8) / 2, 0xAAB8C2D6);
        }
    }
}

