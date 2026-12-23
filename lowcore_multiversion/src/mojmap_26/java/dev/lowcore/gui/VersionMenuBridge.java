package dev.lowcore.gui;

import dev.lowcore.client.VersionScreenBridge;
import dev.lowcore.core.ConfigManager;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import java.lang.reflect.Constructor;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new SelectWorldScreen(parent));
    }

    public static void openMultiplayer(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new JoinMultiplayerScreen(parent));
    }

    public static void openRealms(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        String[] candidates = {
                "com.mojang.realmsclient.RealmsMainScreen",
                "com.mojang.realmsclient.gui.screens.RealmsMainScreen",
                "com.mojang.realmsclient.gui.screen.RealmsMainScreen"
        };
        for (String cname : candidates) {
            try {
                Class<?> cls = Class.forName(cname);
                Constructor<?> ctor = cls.getDeclaredConstructor(Screen.class);
                ctor.setAccessible(true);
                Object scr = ctor.newInstance(parent);
                VersionScreenBridge.set(mc, (Screen) scr);
                return;
            } catch (Throwable ignored) {
            }
        }
        VersionScreenBridge.set(mc, new JoinMultiplayerScreen(parent));
    }

    public static void joinRecentServer(Screen parent, String name, String address) {
        joinServerDirect(parent, name, address);
    }

    public static void joinServerDirect(Screen parent, String name, String address) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || address == null || address.isBlank()) {
            openMultiplayer(parent);
            return;
        }
        try {
            String cleanAddr = address.trim();
            String cleanName = (name == null || name.isBlank()) ? cleanAddr : name.trim();
            ConfigManager.recordLastServer(cleanName, cleanAddr);
            invalidateRecentServerCache();
            ServerAddress parsed = ServerAddress.parseString(cleanAddr);
            ServerData data = new ServerData(cleanName, cleanAddr, ServerData.Type.OTHER);
            for (Method m : ConnectScreen.class.getMethods()) {
                if (!Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length >= 5
                        && pt[0] == Screen.class
                        && pt[1] == Minecraft.class
                        && pt[2] == ServerAddress.class
                        && pt[3] == ServerData.class
                        && pt[4] == boolean.class) {
                    Object[] args = new Object[pt.length];
                    args[0] = parent;
                    args[1] = mc;
                    args[2] = parsed;
                    args[3] = data;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return false;
        try {
            ServerList list = new ServerList(mc);
            list.load();
            for (int i = 0; i < list.size(); i++) {
                ServerData entry = list.get(i);
                if (entry != null && entry.ip != null && entry.ip.equalsIgnoreCase(cleanAddr)) {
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
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return false;
        try {
            ServerList list = new ServerList(mc);
            list.load();
            for (int i = 0; i < list.size(); i++) {
                ServerData entry = list.get(i);
                if (entry != null && entry.ip != null && entry.ip.equalsIgnoreCase(cleanAddr)) {
                    return false;
                }
            }
            ServerData data = new ServerData(cleanName, cleanAddr, ServerData.Type.OTHER);
            boolean added = false;
            try {
                Method m = ServerList.class.getMethod("add", ServerData.class, boolean.class);
                m.invoke(list, data, false);
                added = true;
            } catch (Throwable ignored) {
            }
            if (!added) {
                try {
                    Method m = ServerList.class.getMethod("add", ServerData.class);
                    m.invoke(list, data);
                    added = true;
                } catch (Throwable ignored) {
                }
            }
            if (added) {
                list.save();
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

    private static void trySeedIcon(ServerData entry) {
        if (entry == null || entry.ip == null || entry.ip.isBlank()) return;
        for (String name : new String[]{"getIconBytes", "getFavicon"}) {
            try {
                Method m = entry.getClass().getMethod(name);
                Object res = m.invoke(entry);
                if (res instanceof byte[] bytes && bytes.length >= 16) {
                    dev.lowcore.core.ServerDirectory.seedIconBytes(entry.ip, bytes);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static RecentServer resolveRecentServer() {
        String cfgAddr = ConfigManager.lastServerAddress();
        String cfgName = ConfigManager.lastServerName();
        Minecraft mc = Minecraft.getInstance();
        String lastIpFromOpts = readOptionsLastServer();
        try {
            if (mc != null) {
                ServerList list = new ServerList(mc);
                list.load();
                if (cfgAddr != null && !cfgAddr.isBlank()) {
                    for (int i = 0; i < list.size(); i++) {
                        ServerData entry = list.get(i);
                        if (entry != null && entry.ip != null
                                && entry.ip.equalsIgnoreCase(cfgAddr)) {
                            trySeedIcon(entry);
                            break;
                        }
                    }
                    String label = (cfgName != null && !cfgName.isBlank()) ? cfgName : cfgAddr;
                    return new RecentServer(label, cfgAddr);
                }
                if (lastIpFromOpts != null && !lastIpFromOpts.isBlank()) {
                    for (int i = 0; i < list.size(); i++) {
                        ServerData entry = list.get(i);
                        if (entry != null && entry.ip != null
                                && entry.ip.equalsIgnoreCase(lastIpFromOpts)) {
                            trySeedIcon(entry);
                            String n = (entry.name != null && !entry.name.isBlank()) ? entry.name : entry.ip;
                            return new RecentServer(n, entry.ip);
                        }
                    }
                    return new RecentServer(lastIpFromOpts, lastIpFromOpts);
                }
                if (list.size() > 0) {
                    ServerData first = list.get(0);
                    if (first != null && first.ip != null && !first.ip.isBlank()) {
                        trySeedIcon(first);
                        String n = (first.name != null && !first.name.isBlank()) ? first.name : first.ip;
                        return new RecentServer(n, first.ip);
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
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        String[] candidates = {
                "net.minecraft.client.gui.screens.options.OptionsScreen",
                "net.minecraft.client.gui.screens.OptionsScreen"
        };
        for (String cname : candidates) {
            try {
                Class<?> cls = Class.forName(cname);
                Object scr = cls.getConstructor(Screen.class, Options.class).newInstance(parent, mc.options);
                VersionScreenBridge.set(mc, (Screen) scr);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    public static void openVanillaTitleScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, new TitleScreen());
    }

    public static void setScreen(Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) VersionScreenBridge.set(mc, screen);
    }

    public static Screen currentScreen() {
        return VersionScreenBridge.get(Minecraft.getInstance());
    }

    public static void quitGame() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) mc.stop();
    }

    public static int fps() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.getFps() : 0;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getUser() != null) {
            String u = mc.getUser().getName();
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
                    .orElse("26.1");
        } catch (Throwable ignored) {
            cachedMcVersion = "26.1";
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
