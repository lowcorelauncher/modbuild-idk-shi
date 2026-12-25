package dev.lowcore;

import dev.lowcore.client.VersionCosmeticBridge;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ClientState;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.LowCorePresence;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.cosmetic.SkinManager;
import dev.lowcore.gui.ClickGuiScreen;
import dev.lowcore.gui.GuiUtil;
import dev.lowcore.gui.RoundedCornerLut;
import dev.lowcore.gui.ScreenWatermark;
import dev.lowcore.gui.VersionMenuBridge;
import dev.lowcore.replay.ReplayEngine;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class LowCoreClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("LowCore");

    private static KeyBinding menuKey;
    private static KeyBinding hudEditorKey;
    private static String lastChatMessage = "";
    private static long lastChatTime;
    private static int warmupTicks = 0;
    private static int presenceTickCounter = 0;

    @Override
    public void onInitializeClient() {
        LauncherGuard.verifyOrThrow();
        VersionTextureBackend texBackend = new VersionTextureBackend();
        CapeManager.setBackend(texBackend);
        SkinManager.setBackend(texBackend);
        ConfigManager.setCosmeticReloadHook(VersionCosmeticBridge::invalidateCaches);
        ModuleManager.init();
        CapeManager.init();
        SkinManager.init();
        LowCorePresence.start();

        menuKey = KeybindHook.menu();
        hudEditorKey = KeybindHook.hudEditor();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (warmupTicks <= 30) {
                warmupTicks++;
                if (warmupTicks == 10) {
                    @SuppressWarnings("unused")
                    int ignored = RoundedCornerLut.MAX_RADIUS;
                } else if (warmupTicks == 15) {
                    GuiUtil.warmFontsStep(0);
                } else if (warmupTicks == 20) {
                    GuiUtil.warmFontsStep(1);
                } else if (warmupTicks == 25) {
                    GuiUtil.warmFontsStep(2);
                }
            }
            if (++presenceTickCounter >= 100) {
                presenceTickCounter = 0;
                syncPresence(client);
            }
            while (menuKey.wasPressed()) {
                ConfigManager.markWelcomeHintShown();
                client.setScreen(new ClickGuiScreen(false));
            }
            while (hudEditorKey.wasPressed()) {
                ConfigManager.markWelcomeHintShown();
                client.setScreen(new ClickGuiScreen(true));
            }
            ScreenWatermark.tickWelcome(client);
            ModuleManager.tick(client);
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (client != null && !client.isInSingleplayer()) {
                ServerInfo srv = client.getCurrentServerEntry();
                if (srv != null && srv.address != null && !srv.address.isBlank()) {
                    ConfigManager.recordLastServer(srv.name, srv.address);
                    VersionMenuBridge.invalidateRecentServerCache();
                }
            }
            if (client != null) {
                syncPresence(client);
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> LowCorePresence.onDisconnect());

        HudHook.register();

        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, sender, params, timestamp) -> allowChat(message));
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> allowChat(message));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ReplayEngine.stopRecording();
            LowCorePresence.shutdown();
            ConfigManager.flushImmediate();
        });

        LOGGER.info("LowCore 2.0 loaded: {} modules, theme {}", ModuleManager.modules().size(), ConfigManager.themeId());
    }

    private static void syncPresence(MinecraftClient client) {
        if (client == null || client.player == null) return;
        try {
            Module tagMod = ModuleManager.get("nametag_prefix");
            int style = tagMod != null ? LowCorePresence.styleFromLabel(tagMod.mode("iconStyle")) : LowCorePresence.STYLE_AUTO;
            int color = tagMod != null ? tagMod.color("color") : 0xFFFFD447;
            String customTag = tagMod != null ? tagMod.text("tag") : "LOWCORE";
            ServerInfo srv = client.getCurrentServerEntry();
            if (!client.isInSingleplayer() && srv != null && srv.address != null && !srv.address.isBlank()) {
                ConfigManager.recordLastServer(srv.name, srv.address);
                VersionMenuBridge.invalidateRecentServerCache();
            }
            String serverKey = (!client.isInSingleplayer() && srv != null && srv.address != null && !srv.address.isBlank()) ? srv.address : "singleplayer";
            int onlineCount = client.getNetworkHandler() != null
                    ? client.getNetworkHandler().getPlayerList().size()
                    : 1;
            LowCorePresence.updateClientStateFast(
                    client.player.getUuid(),
                    client.player.getName().getString(),
                    serverKey,
                    style,
                    color,
                    customTag,
                    onlineCount
            );
        } catch (Throwable ignored) {
        }
    }

    private static boolean allowChat(Text message) {
        if (message == null) return true;
        String raw = message.getString();
        ClientState.onChatMessage(MinecraftClient.getInstance(), raw);

        Module filter = ModuleManager.get("chat_filter");
        if (filter == null || !filter.enabled) return true;

        String lower = raw.toLowerCase(Locale.ROOT);
        String kw = filter.text("keywords");
        if (kw != null && !kw.isBlank()) {
            for (String part : kw.split(",")) {
                String k = part.trim().toLowerCase(Locale.ROOT);
                if (!k.isEmpty() && lower.contains(k)) return false;
            }
        }

        if (filter.bool("duplicates")) {
            long now = System.currentTimeMillis();
            if (raw.equals(lastChatMessage) && now - lastChatTime < 3000L) {
                return false;
            }
            lastChatMessage = raw;
            lastChatTime = now;
        }
        return true;
    }
}
