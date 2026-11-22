package dev.lowcore;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.client.VersionTextureBackend;
import dev.lowcore.core.ClientState;
import dev.lowcore.core.ConfigManager;
import dev.lowcore.core.LauncherGuard;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import dev.lowcore.cosmetic.CapeManager;
import dev.lowcore.gui.ClickGuiScreen;
import dev.lowcore.gui.ModuleIcons;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

public final class LowCoreClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("LowCore");

    private static KeyMapping menuKey;
    private static KeyMapping hudEditorKey;
    private static String lastChatMessage = "";
    private static long lastChatTime;

    @Override
    public void onInitializeClient() {
        LauncherGuard.verifyOrThrow();
        BrandLogo.warmupAsync();
        ModuleIcons.warmupAsync();
        CapeManager.setBackend(new VersionTextureBackend());
        ModuleManager.init();
        CapeManager.init();

        menuKey = KeybindHook.menu();
        hudEditorKey = KeybindHook.hudEditor();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menuKey.consumeClick()) {
                VersionScreenBridge.set(client, new ClickGuiScreen(false));
            }
            while (hudEditorKey.consumeClick()) {
                VersionScreenBridge.set(client, new ClickGuiScreen(true));
            }
            ModuleManager.tick(client);
        });

        HudHook.register();

        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, gameProfile, params, timestamp) -> allowChat(message));
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> allowChat(message));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ConfigManager.flushImmediate());

        LOGGER.info("LowCore 2.0 loaded: {} modules, theme {}", ModuleManager.modules().size(), ConfigManager.themeId());
    }

    private static boolean allowChat(Component message) {
        if (message == null) return true;
        String raw = message.getString();
        ClientState.onChatMessage(Minecraft.getInstance(), raw);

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
