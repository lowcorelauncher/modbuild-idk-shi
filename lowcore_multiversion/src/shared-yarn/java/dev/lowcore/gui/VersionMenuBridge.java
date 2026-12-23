package dev.lowcore.gui;

import dev.lowcore.core.ConfigManager;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;
import net.minecraft.client.realms.gui.screen.RealmsMainScreen;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class VersionMenuBridge {
    public record RecentServer(String name, String address) {
    }

    private static String cachedMcVersion;
    private static String cachedModVersion;
    private static int cachedModCount = -1;
    private static RecentServer cachedRecentServer;
    private static long lastRecentCheckMs = 0L;

    private VersionMenuBridge() {
    }

    public static void openSingleplayer(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new SelectWorldScreen(parent));
    }

    public static void openMultiplayer(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new MultiplayerScreen(parent));
    }

    public static void openRealms(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return;
        try {
            mc.setScreen(new RealmsMainScreen(parent));
            return;
        } catch (Throwable ignored) {
        }
        mc.setScreen(new MultiplayerScreen(parent));
    }

    public static void joinRecentServer(Screen parent, String name, String address) {
        joinServerDirect(parent, name, address);
    }

    public static void joinServerDirect(Screen parent, String name, String address) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || address == null || address.isBlank()) {
            openMultiplayer(parent);
            return;
        }
        try {
            String cleanAddr = address.trim();
            String cleanName = (name == null || name.isBlank()) ? cleanAddr : name.trim();
            ConfigManager.recordLastServer(cleanName, cleanAddr);
            invalidateRecentServerCache();
            ServerAddress parsed = ServerAddress.parse(cleanAddr);
            ServerInfo info = new ServerInfo(cleanName, cleanAddr, ServerInfo.ServerType.OTHER);
            for (Method m : ConnectScreen.class.getMethods()) {
                if (!Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length >= 5
                        && pt[0] == Screen.class
                        && pt[1] == MinecraftClient.class
                        && pt[2] == ServerAddress.class
                        && pt[3] == ServerInfo.class
                        && pt[4] == boolean.class) {
                    Object[] args = new Object[pt.length];
                    args[0] = parent;
                    args[1] = mc;
                    args[2] = parsed;
                    args[3] = info;
                    args[4] = false;
                    m.invoke(null, args);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
        openMultiplayer(parent);
    }

    public static boolean isServerInList(String address) {
        if (address == null || address.isBlank()) return false;
        String cleanAddr = address.trim();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return false;
        try {
            ServerList list = new ServerList(mc);
            list.loadFile();
            for (int i = 0; i < list.size(); i++) {
                ServerInfo entry = list.get(i);
                if (entry != null && entry.address != null && entry.address.equalsIgnoreCase(cleanAddr)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean addServerToList(String name, String address) {
        if (address == null || address.isBlank()) return false;
        String cleanAddr = address.trim();
        String cleanName = (name == null || name.isBlank()) ? cleanAddr : name.trim();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return false;
        try {
            ServerList list = new ServerList(mc);
            list.loadFile();
            for (int i = 0; i < list.size(); i++) {
                ServerInfo entry = list.get(i);
                if (entry != null && entry.address != null && entry.address.equalsIgnoreCase(cleanAddr)) {
                    return false;
                }
            }
            ServerInfo info = new ServerInfo(cleanName, cleanAddr, ServerInfo.ServerType.OTHER);
            boolean added = false;
            try {
                Method m = ServerList.class.getMethod("add", ServerInfo.class, boolean.class);
                m.invoke(list, info, false);
                added = true;
            } catch (Throwable ignored) {
            }
            if (!added) {
                try {
                    Method m = ServerList.class.getMethod("add", ServerInfo.class);
                    m.invoke(list, info);
                    added = true;
                } catch (Throwable ignored) {
                }
            }
            if (added) {
                list.saveFile();
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void invalidateRecentServerCache() {
        lastRecentCheckMs = 0L;
    }

    public static RecentServer recentServer() {
        long now = System.currentTimeMillis();
        if (now - lastRecentCheckMs < 1000L) {
            return cachedRecentServer;
        }
        lastRecentCheckMs = now;
        cachedRecentServer = resolveRecentServer();
        return cachedRecentServer;
    }

    private static void trySeedFavicon(ServerInfo entry) {
        if (entry == null || entry.address == null || entry.address.isBlank()) return;
        try {
            Method m = entry.getClass().getMethod("getFavicon");
            Object res = m.invoke(entry);
            if (res instanceof byte[] bytes && bytes.length >= 16) {
                dev.lowcore.core.ServerDirectory.seedIconBytes(entry.address, bytes);
            }
        } catch (Throwable ignored) {
        }
    }

    private static RecentServer resolveRecentServer() {
        String cfgAddr = ConfigManager.lastServerAddress();
        String cfgName = ConfigManager.lastServerName();
        MinecraftClient mc = MinecraftClient.getInstance();
        String lastIpFromOpts = readOptionsLastServer();
        try {
            if (mc != null) {
                ServerList list = new ServerList(mc);
                list.loadFile();
                if (cfgAddr != null && !cfgAddr.isBlank()) {
                    for (int i = 0; i < list.size(); i++) {
                        ServerInfo entry = list.get(i);
                        if (entry != null && entry.address != null
                                && entry.address.equalsIgnoreCase(cfgAddr)) {
                            trySeedFavicon(entry);
                            break;
                        }
                    }
                    String label = (cfgName != null && !cfgName.isBlank()) ? cfgName : cfgAddr;
                    return new RecentServer(label, cfgAddr);
                }
                if (lastIpFromOpts != null && !lastIpFromOpts.isBlank()) {
                    for (int i = 0; i < list.size(); i++) {
                        ServerInfo entry = list.get(i);
                        if (entry != null && entry.address != null
                                && entry.address.equalsIgnoreCase(lastIpFromOpts)) {
                            trySeedFavicon(entry);
                            String n = (entry.name != null && !entry.name.isBlank()) ? entry.name : entry.address;
                            return new RecentServer(n, entry.address);
                        }
                    }
                    return new RecentServer(lastIpFromOpts, lastIpFromOpts);
                }
                if (list.size() > 0) {
                    ServerInfo first = list.get(0);
                    if (first != null && first.address != null && !first.address.isBlank()) {
                        trySeedFavicon(first);
                        String n = (first.name != null && !first.name.isBlank()) ? first.name : first.address;
                        return new RecentServer(n, first.address);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (cfgAddr != null && !cfgAddr.isBlank()) {
            String label = (cfgName != null && !cfgName.isBlank()) ? cfgName : cfgAddr;
            return new RecentServer(label, cfgAddr);
        }
        if (lastIpFromOpts != null && !lastIpFromOpts.isBlank()) {
            return new RecentServer(lastIpFromOpts, lastIpFromOpts);
        }
        return null;
    }

    private static String readOptionsLastServer() {
        try {
            Path opts = FabricLoader.getInstance().getGameDir().resolve("options.txt");
            if (!Files.isRegularFile(opts)) return "";
            List<String> lines = Files.readAllLines(opts, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.startsWith("lastServer:")) {
                    String val = line.substring("lastServer:".length()).trim();
                    if (!val.isBlank()) return val;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static void openOptions(Screen parent) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new OptionsScreen(parent, mc.options));
    }

    public static void openVanillaTitleScreen() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(new TitleScreen());
    }

    public static void setScreen(Screen screen) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.setScreen(screen);
    }

    public static Screen currentScreen() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null ? mc.currentScreen : null;
    }

    public static void quitGame() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) mc.scheduleStop();
    }

    public static int fps() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null ? mc.getCurrentFps() : 0;
    }

    public static int installedModCount() {
        if (cachedModCount >= 0) return cachedModCount;
        int count = 0;
        try {
            for (ModContainer mc : FabricLoader.getInstance().getAllMods()) {
                if (mc.getContainingMod().isPresent()) continue;
                String id = mc.getMetadata().getId();
                if ("minecraft".equals(id) || "java".equals(id) || "fabricloader".equals(id)) continue;
                count++;
            }
        } catch (Throwable ignored) {
            count = 1;
        }
        cachedModCount = Math.max(1, count);
        return cachedModCount;
    }

    public static String playerName() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.getSession() != null) {
            String u = mc.getSession().getUsername();
            if (u != null && !u.isBlank()) return u;
        }
        return "Player";
    }

    public static String mcVersion() {
        if (cachedMcVersion != null) return cachedMcVersion;
        try {
            cachedMcVersion = FabricLoader.getInstance()
                    .getModContainer("minecraft")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("1.21");
        } catch (Throwable ignored) {
            cachedMcVersion = "1.21";
        }
        return cachedMcVersion;
    }

    public static String modVersion() {
        if (cachedModVersion != null) return cachedModVersion;
        try {
            String raw = FabricLoader.getInstance()
                    .getModContainer("lowcore")
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("2.0.0");
            int plus = raw.indexOf('+');
            cachedModVersion = plus > 0 ? raw.substring(0, plus) : raw;
        } catch (Throwable ignored) {
            cachedModVersion = "2.0.0";
        }
        return cachedModVersion;
    }
}
