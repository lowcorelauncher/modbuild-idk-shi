package dev.lowcore.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lowcore.replay.ReplayEngine;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

public final class ConfigManager {
    public static final class Macro {
        public int key = -1;
        public String text = "";
        public long delayMs = 250;
        public transient long lastSent;

        public Macro() {
        }

        public Macro(int key, String text, long delayMs) {
            this.key = key;
            this.text = text;
            this.delayMs = delayMs;
        }
    }

    public static final class DeathRecord {
        public double x;
        public double y;
        public double z;
        public String dimension = "minecraft:overworld";
        public long timestamp;

        public DeathRecord() {
        }

        public DeathRecord(double x, double y, double z, String dimension, long timestamp) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.timestamp = timestamp;
        }
    }

    public static final class Waypoint {
        public String name = "Waypoint";
        public double x;
        public double y;
        public double z;
        public String dimension = "minecraft:overworld";
        public int color = 0xFFFF6B35;
        public boolean enabled = true;

        public Waypoint() {
        }

        public Waypoint(String name, double x, double y, double z, String dimension, int color) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dimension = dimension;
            this.color = color;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("lowcore");
    private static final Path CONFIG_FILE = CONFIG_DIR.resolve("config.json");

    public static final List<Macro> macros = new ArrayList<>();
    public static final List<DeathRecord> deaths = new ArrayList<>();
    public static final List<Waypoint> waypoints = new ArrayList<>();

    private static String themeId = "frosted_glass";
    private static boolean chroma = false;
    private static boolean customFont = true;
    private static float menuScale = 0.0f;
    private static String capePath = "";
    private static boolean capeEnabled = false;
    private static int capeFit = 0;
    private static boolean capeMirror = false;
    private static final java.util.Set<String> favoriteServers = new java.util.LinkedHashSet<>();
    private static final java.util.concurrent.atomic.AtomicInteger favoriteServersVersion = new java.util.concurrent.atomic.AtomicInteger(0);
    private static String skinPath = "";
    private static boolean skinEnabled = false;
    private static boolean skinSlim = false;
    private static boolean skinElyFallback = false;
    private static String cosmeticsSyncId = "";
    private static boolean launcherCosmeticsSynced = false;
    private static boolean welcomeHintShown = false;

    private static boolean proElytraSync = false;
    private static int proCosmetic3d = 0; // 0=None, 1=Halo, 2=Royal Crown, 3=Dragon Wings, 4=Angel Wings, 5=Shoulder Companion, 6=Santa Hat
    private static volatile boolean christmasHatUnlocked = false;
    private static int proCosmeticColor = 0xFFFFD447;
    private static boolean proCosmeticFirstPerson = false;
    private static int proPopEffect = 0; // 0=None, 1=Lightning Strike, 2=Firework Burst, 3=Ember Vortex, 4=Chroma Confetti
    private static boolean proHitColorEnabled = false;
    private static int proHitColor = 0x9EFF3B5C;
    private static boolean proGlintEnabled = false;
    private static int proGlintColor = 0xFFA855F7;
    private static boolean proGlintChroma = false;

    private static boolean mainMenuVanillaLook = false;
    private static int mainMenuStyle = 0; // 0=Frosted, 1=Glass, 2=Minimal
    private static boolean mainMenuDark = true;
    private static boolean mainMenuShowPlayer = true;
    private static boolean mainMenuShowWidget = true;
    private static boolean mainMenuShowPrompt = true;
    private static String lastServerName = "";
    private static String lastServerAddress = "";

    private static boolean loading;
    private static boolean dirty;
    private static long lastDirtyAt;
    private static long lastRecorderSyncMtime = -1L;
    private static long lastCosmeticsSyncMtime = -1L;
    private static volatile Runnable cosmeticReloadHook;

    public static void setCosmeticReloadHook(Runnable hook) {
        cosmeticReloadHook = hook;
    }

    private ConfigManager() {
    }

    public static boolean isLoading() {
        return loading;
    }

    public static boolean hasSeenWelcomeHint() {
        return welcomeHintShown;
    }

    public static void markWelcomeHintShown() {
        if (!welcomeHintShown) {
            welcomeHintShown = true;
            save();
        }
    }

    public static String themeId() {
        return themeId;
    }

    public static void setThemeId(String id) {
        Theme resolved = Theme.byId(id);
        if (resolved.isLockedForCurrentUser()) return;
        themeId = resolved.id;
        mainMenuDark = !resolved.light;
        syncMainMenuModule();
        save();
    }

    public static boolean isChroma() {
        return chroma && LauncherGuard.isPremium();
    }

    public static void setChroma(boolean enabled) {
        if (enabled && !LauncherGuard.isPremium()) return;
        chroma = enabled;
        save();
    }

    public static boolean useCustomFont() {
        return customFont;
    }

    public static void setCustomFont(boolean enabled) {
        customFont = enabled;
        save();
    }

    public static float menuScale() {
        return menuScale;
    }

    public static void setMenuScale(float scale) {
        menuScale = scale <= 0.05f ? 0.0f : Math.max(0.75f, Math.min(1.85f, scale));
        save();
    }

    public static String capePath() {
        return capePath;
    }

    public static boolean isCapeEnabled() {
        return capeEnabled;
    }

    public static int capeFit() {
        return capeFit;
    }

    public static boolean isCapeMirrored() {
        return capeMirror;
    }

    public static void setCapeMirrored(boolean mirrored) {
        capeMirror = mirrored;
        save();
    }

    public static void setCapeConfig(String path, boolean enabled, int fit) {
        capePath = path == null ? "" : path;
        capeEnabled = enabled;
        capeFit = Math.max(0, Math.min(2, fit));
        save();
    }

    public static boolean isFavoriteServer(String address) {
        if (address == null || address.isBlank()) return false;
        synchronized (favoriteServers) {
            return favoriteServers.contains(address.trim().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public static boolean toggleFavoriteServer(String address) {
        if (address == null || address.isBlank()) return false;
        String key = address.trim().toLowerCase(java.util.Locale.ROOT);
        boolean added;
        synchronized (favoriteServers) {
            if (favoriteServers.contains(key)) {
                favoriteServers.remove(key);
                added = false;
            } else {
                favoriteServers.add(key);
                added = true;
            }
        }
        favoriteServersVersion.incrementAndGet();
        save();
        return added;
    }

    public static java.util.Set<String> favoriteServers() {
        synchronized (favoriteServers) {
            return new java.util.LinkedHashSet<>(favoriteServers);
        }
    }

    public static int favoriteServersVersion() {
        return favoriteServersVersion.get();
    }

    public static String skinPath() {
        return skinPath;
    }

    public static boolean isSkinEnabled() {
        return skinEnabled;
    }

    public static boolean isSkinSlim() {
        return skinSlim;
    }

    public static boolean isSkinElyFallback() {
        return skinElyFallback;
    }

    public static void setSkinConfig(String path, boolean enabled, boolean slim, boolean elyFallback) {
        skinPath = path == null ? "" : path;
        skinEnabled = enabled;
        skinSlim = slim;
        skinElyFallback = elyFallback;
        save();
    }

    public static void setSkinSlim(boolean slim) {
        skinSlim = slim;
        save();
    }

    public static void setSkinElyFallback(boolean elyFallback) {
        skinElyFallback = elyFallback;
        save();
    }

    public static boolean isProElytraSync() {
        return proElytraSync && LauncherGuard.isPremium();
    }

    public static boolean isChristmasHatUnlocked() {
        return christmasHatUnlocked;
    }

    public static boolean isCosmetic3dAllowed(int style) {
        if (style <= 0 || style > 6) return false;
        if (style == 6) {
            return LauncherGuard.isPremium() || christmasHatUnlocked;
        }
        return LauncherGuard.isPremium();
    }

    public static int proCosmetic3d() {
        return isCosmetic3dAllowed(proCosmetic3d) ? proCosmetic3d : 0;
    }

    public static int proCosmeticColor() {
        return proCosmeticColor;
    }

    public static int proPopEffect() {
        return LauncherGuard.isPremium() ? proPopEffect : 0;
    }

    public static boolean isProHitColorEnabled() {
        return proHitColorEnabled && LauncherGuard.isPremium();
    }

    public static int proHitColor() {
        return proHitColor;
    }

    public static boolean isProGlintEnabled() {
        return proGlintEnabled && LauncherGuard.isPremium();
    }

    public static int proGlintColor() {
        return proGlintColor;
    }

    public static boolean isProGlintChroma() {
        return proGlintChroma && LauncherGuard.isPremium();
    }

    public static boolean isProCosmeticFirstPerson() {
        return proCosmeticFirstPerson;
    }

    public static void setProCosmeticFirstPerson(boolean enabled) {
        proCosmeticFirstPerson = enabled;
        Module m = ModuleManager.get("pro_cosmetics");
        if (m != null) {
            Setting sFp = m.setting("firstPerson");
            if (sFp != null && sFp.getBool() != enabled) {
                boolean prev = loading;
                loading = true;
                try {
                    sFp.setValue(enabled);
                } finally {
                    loading = prev;
                }
            }
        }
        if (!loading) save();
    }

    public static boolean isMainMenuVanillaLook() {
        return mainMenuVanillaLook;
    }

    public static void setMainMenuVanillaLook(boolean vanilla) {
        mainMenuVanillaLook = vanilla;
        syncMainMenuModule();
        if (!loading) save();
    }

    public static int mainMenuStyle() {
        return mainMenuStyle;
    }

    public static void setMainMenuStyle(int style) {
        mainMenuStyle = Math.max(0, Math.min(2, style));
        syncMainMenuModule();
        if (!loading) save();
    }

    public static boolean isMainMenuDark() {
        return mainMenuDark;
    }

    public static void setMainMenuDark(boolean dark) {
        mainMenuDark = dark;
        Theme cur = Theme.byId(themeId);
        if (cur.light == dark) {
            themeId = dark ? "frosted_glass" : "arctic_frost";
        }
        syncMainMenuModule();
        if (!loading) save();
    }

    public static String lastServerName() {
        return lastServerName;
    }

    public static String lastServerAddress() {
        return lastServerAddress;
    }

    public static void recordLastServer(String name, String address) {
        if (address == null || address.isBlank()) return;
        String cleanAddr = address.trim();
        String cleanName = (name == null || name.isBlank()) ? cleanAddr : name.trim();
        if (cleanAddr.equals(lastServerAddress) && cleanName.equals(lastServerName)) return;
        lastServerAddress = cleanAddr;
        lastServerName = cleanName;
        if (!loading) {
            save();
            dirty = false;
            String json = buildConfigJson();
            if (json != null) {
                IO_EXECUTOR.execute(() -> writeJsonToDisk(json));
            }
        }
    }

    public static boolean isMainMenuShowPlayer() {
        return mainMenuShowPlayer;
    }

    public static void setMainMenuShowPlayer(boolean show) {
        mainMenuShowPlayer = show;
        syncMainMenuModule();
        if (!loading) save();
    }

    public static boolean isMainMenuShowWidget() {
        return mainMenuShowWidget;
    }

    public static void setMainMenuShowWidget(boolean show) {
        mainMenuShowWidget = show;
        syncMainMenuModule();
        if (!loading) save();
    }

    public static boolean isMainMenuShowPrompt() {
        return mainMenuShowPrompt;
    }

    public static void setMainMenuShowPrompt(boolean show) {
        mainMenuShowPrompt = show;
        syncMainMenuModule();
        if (!loading) save();
    }

    public static void resetMainMenuDefaults() {
        mainMenuVanillaLook = false;
        mainMenuStyle = 0;
        mainMenuDark = true;
        mainMenuShowPlayer = true;
        mainMenuShowWidget = true;
        mainMenuShowPrompt = true;
        syncMainMenuModule();
        if (!loading) save();
    }

    public static void applyCustomMainMenuFromModule(Module m) {
        if (m == null) return;
        mainMenuVanillaLook = !m.enabled;
        Setting st = m.setting("menuStyle");
        if (st != null) mainMenuStyle = Math.max(0, Math.min(2, st.getInt()));
        Setting dk = m.setting("darkMode");
        if (dk != null) {
            boolean newDark = dk.getBool();
            if (newDark != mainMenuDark) {
                mainMenuDark = newDark;
                Theme cur = Theme.byId(themeId);
                if (cur.light == mainMenuDark) {
                    themeId = mainMenuDark ? "frosted_glass" : "arctic_frost";
                }
            }
        }
        Setting pl = m.setting("showPlayer");
        if (pl != null) mainMenuShowPlayer = pl.getBool();
        Setting wg = m.setting("showWidget");
        if (wg != null) mainMenuShowWidget = wg.getBool();
        Setting pr = m.setting("showVanillaPrompt");
        if (pr != null) mainMenuShowPrompt = pr.getBool();
        if (!loading) save();
    }

    private static void syncMainMenuModule() {
        Module m = ModuleManager.get("custom_main_menu");
        if (m == null) return;
        boolean prev = loading;
        loading = true;
        try {
            m.setEnabled(!mainMenuVanillaLook);
            Setting st = m.setting("menuStyle");
            if (st != null) st.setValue(mainMenuStyle);
            Setting dk = m.setting("darkMode");
            if (dk != null) dk.setValue(mainMenuDark);
            Setting pl = m.setting("showPlayer");
            if (pl != null) pl.setValue(mainMenuShowPlayer);
            Setting wg = m.setting("showWidget");
            if (wg != null) wg.setValue(mainMenuShowWidget);
            Setting pr = m.setting("showVanillaPrompt");
            if (pr != null) pr.setValue(mainMenuShowPrompt);
        } finally {
            loading = prev;
        }
    }

    public static void setProCosmetics(boolean elytraSync, int cosmetic3d, int cosmeticColor,
                                       int popEffect, boolean hitColorEnabled, int hitColor,
                                       boolean glintEnabled, int glintColor, boolean glintChroma) {
        int clamped3d = Math.max(0, Math.min(6, cosmetic3d));
        if (!LauncherGuard.isPremium()) {
            resetProCosmetics();
            proCosmetic3d = isCosmetic3dAllowed(clamped3d) ? clamped3d : 0;
            save();
            return;
        }
        proElytraSync = elytraSync;
        proCosmetic3d = clamped3d;
        proCosmeticColor = cosmeticColor;
        proPopEffect = Math.max(0, Math.min(4, popEffect));
        proHitColorEnabled = hitColorEnabled;
        proHitColor = hitColor;
        proGlintEnabled = glintEnabled;
        proGlintColor = glintColor;
        proGlintChroma = glintChroma;
        save();
    }

    public static void applyProCosmeticsFromModule(Module m) {
        if (m == null) return;
        Setting s3dPre = m.setting("cosmetic3d");
        int raw3d = s3dPre != null ? Math.max(0, Math.min(6, s3dPre.getInt())) : 0;
        if (!m.enabled) {
            resetProCosmetics();
            if (!loading) save();
            return;
        }
        if (!LauncherGuard.isPremium()) {
            resetProCosmetics();
            proCosmetic3d = isCosmetic3dAllowed(raw3d) ? raw3d : 0;
            Setting sFp = m.setting("firstPerson");
            if (sFp != null) proCosmeticFirstPerson = sFp.getBool();
            if (!loading) save();
            return;
        }
        Setting sEly = m.setting("elytraSync");
        Setting s3d = m.setting("cosmetic3d");
        Setting sCol = m.setting("cosmeticColor");
        Setting sFp = m.setting("firstPerson");
        Setting sPop = m.setting("popEffect");
        Setting sHit = m.setting("hitColorEnabled");
        Setting sHitCol = m.setting("hitColor");
        Setting sGlint = m.setting("glintEnabled");
        Setting sGlintCol = m.setting("glintColor");
        Setting sChroma = m.setting("glintChroma");
        proElytraSync = sEly != null && sEly.getBool();
        proCosmetic3d = s3d != null ? Math.max(0, Math.min(6, s3d.getInt())) : 0;
        if (sCol != null) proCosmeticColor = sCol.getInt();
        if (sFp != null) proCosmeticFirstPerson = sFp.getBool();
        proPopEffect = sPop != null ? Math.max(0, Math.min(4, sPop.getInt())) : 0;
        proHitColorEnabled = sHit != null && sHit.getBool();
        if (sHitCol != null) proHitColor = sHitCol.getInt();
        proGlintEnabled = sGlint != null && sGlint.getBool();
        if (sGlintCol != null) proGlintColor = sGlintCol.getInt();
        proGlintChroma = sChroma != null && sChroma.getBool();
        if (!loading) save();
    }

    private static void resetProCosmetics() {
        proElytraSync = false;
        proCosmetic3d = 0;
        proPopEffect = 0;
        proHitColorEnabled = false;
        proGlintEnabled = false;
        proGlintChroma = false;
    }

    public static void syncLauncherCosmeticsOnce() {
        syncLauncherCosmetics(false);
    }

    public static void syncLauncherCosmeticsIfUpdated() {
        try {
            Path cosmeticsFile = FabricLoader.getInstance().getConfigDir().resolve("lowcore_cosmetics.json");
            if (!Files.isRegularFile(cosmeticsFile)) return;
            long mtime = Files.getLastModifiedTime(cosmeticsFile).toMillis();
            if (mtime != lastCosmeticsSyncMtime) {
                syncLauncherCosmetics(true);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void syncLauncherCosmetics(boolean force) {
        if (!force && launcherCosmeticsSynced) return;
        launcherCosmeticsSynced = true;
        try {
            Path rootConfigDir = FabricLoader.getInstance().getConfigDir();
            Path cosmeticsFile = rootConfigDir.resolve("lowcore_cosmetics.json");
            if (!Files.isRegularFile(cosmeticsFile)) {
                christmasHatUnlocked = false;
                if (!LauncherGuard.isPremium() && proCosmetic3d == 6) {
                    resetProCosmetics();
                    Module pcMod = ModuleManager.get("pro_cosmetics");
                    if (pcMod != null) {
                        boolean prevLoading = loading;
                        loading = true;
                        try {
                            pcMod.setEnabled(false);
                            Setting s3d = pcMod.setting("cosmetic3d");
                            if (s3d != null) s3d.setValue(0);
                        } finally {
                            loading = prevLoading;
                        }
                    }
                    save();
                }
                return;
            }
            lastCosmeticsSyncMtime = Files.getLastModifiedTime(cosmeticsFile).toMillis();
            String raw = Files.readString(cosmeticsFile, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

            boolean prevXmasUnlocked = christmasHatUnlocked;
            boolean nextXmasUnlocked = readJsonBool(root, "christmas_hat_unlocked", "christmasHatUnlocked", false);
            if (!nextXmasUnlocked && root.has("pro_cosmetics") && root.get("pro_cosmetics").isJsonObject()) {
                nextXmasUnlocked = readJsonBool(root.getAsJsonObject("pro_cosmetics"), "christmasHatUnlocked", "christmas_hat_unlocked", false);
            }
            christmasHatUnlocked = nextXmasUnlocked;
            if (!LauncherGuard.isPremium() && !christmasHatUnlocked && proCosmetic3d == 6) {
                proCosmetic3d = 0;
                Module pcMod = ModuleManager.get("pro_cosmetics");
                if (pcMod != null) {
                    boolean prevLoading = loading;
                    loading = true;
                    try {
                        pcMod.setEnabled(false);
                        Setting s3d = pcMod.setting("cosmetic3d");
                        if (s3d != null) s3d.setValue(0);
                    } finally {
                        loading = prevLoading;
                    }
                }
                save();
            }

            String syncId = root.has("sync_id") && root.get("sync_id").isJsonPrimitive()
                    ? root.get("sync_id").getAsString().trim()
                    : "";
            if (syncId.isEmpty()) {
                long capMtime = 0L;
                long skinMtime = 0L;
                Path capFallback = Files.isRegularFile(rootConfigDir.resolve("lowcore_cape.gif"))
                        ? rootConfigDir.resolve("lowcore_cape.gif")
                        : rootConfigDir.resolve("lowcore_cape.png");
                Path skinFallback = rootConfigDir.resolve("lowcore_skin.png");
                if (Files.isRegularFile(capFallback)) capMtime = Files.getLastModifiedTime(capFallback).toMillis();
                if (Files.isRegularFile(skinFallback)) skinMtime = Files.getLastModifiedTime(skinFallback).toMillis();
                String ntHash = root.has("nametag") && root.get("nametag").isJsonObject()
                        ? root.get("nametag").toString()
                        : "";
                String proHash = root.has("pro_cosmetics") && root.get("pro_cosmetics").isJsonObject()
                        ? root.get("pro_cosmetics").toString()
                        : "";
                syncId = "auto:"
                        + (root.has("custom_cape_enabled") && root.get("custom_cape_enabled").getAsBoolean()) + ":" + capMtime + ":"
                        + (root.has("custom_skin_enabled") && root.get("custom_skin_enabled").getAsBoolean()) + ":" + skinMtime + ":"
                        + (root.has("custom_skin_variant") ? root.get("custom_skin_variant").getAsString() : "classic") + ":"
                        + nextXmasUnlocked + ":"
                        + ntHash + ":" + proHash;
            }
            String versionedSyncId = "v3:" + syncId;
            boolean expectedCapeExists = !capeEnabled
                    || (capePath != null && !capePath.isBlank() && Files.isRegularFile(CONFIG_DIR.resolve("capes").resolve(capePath)));
            boolean expectedSkinExists = !skinEnabled
                    || (skinPath != null && !skinPath.isBlank() && Files.isRegularFile(CONFIG_DIR.resolve("skins").resolve(skinPath)));
            if (!force && prevXmasUnlocked == nextXmasUnlocked && versionedSyncId.equals(cosmeticsSyncId) && expectedCapeExists && expectedSkinExists) {
                return;
            }
            String prevCapePath = capePath;
            boolean prevCapeEnabled = capeEnabled;
            String prevSkinPath = skinPath;
            boolean prevSkinEnabled = skinEnabled;
            boolean prevSkinSlim = skinSlim;

            if (root.has("custom_cape_enabled") && root.get("custom_cape_enabled").isJsonPrimitive()) {
                boolean wantCape = root.get("custom_cape_enabled").getAsBoolean();
                if (wantCape) {
                    String capeRel = root.has("custom_cape_file") && root.get("custom_cape_file").isJsonPrimitive()
                            ? root.get("custom_cape_file").getAsString()
                            : "lowcore_cape.png";
                    String safeCapeName = Path.of(capeRel).getFileName().toString();
                    boolean isGif = safeCapeName.toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
                    Path srcCape = rootConfigDir.resolve(safeCapeName);
                    if (Files.isRegularFile(srcCape)) {
                        Path capeDir = CONFIG_DIR.resolve("capes");
                        Files.createDirectories(capeDir);
                        String dstName = isGif ? "launcher_cape.gif" : "launcher_cape.png";
                        String otherName = isGif ? "launcher_cape.png" : "launcher_cape.gif";
                        Files.deleteIfExists(capeDir.resolve(otherName));
                        Path dstCape = capeDir.resolve(dstName);
                        Files.copy(srcCape, dstCape, StandardCopyOption.REPLACE_EXISTING);
                        capePath = dstName;
                        capeEnabled = true;
                    } else {
                        capePath = "";
                        capeEnabled = false;
                    }
                } else {
                    capePath = "";
                    capeEnabled = false;
                }
            }

            if (root.has("custom_skin_enabled") || root.has("account_type")) {
                String acctType = root.has("account_type") && root.get("account_type").isJsonPrimitive()
                        ? root.get("account_type").getAsString().trim()
                        : "";
                boolean wantSkin = root.has("custom_skin_enabled") && root.get("custom_skin_enabled").isJsonPrimitive()
                        && root.get("custom_skin_enabled").getAsBoolean();
                boolean wantSlim = root.has("custom_skin_variant") && root.get("custom_skin_variant").isJsonPrimitive()
                        && "slim".equalsIgnoreCase(root.get("custom_skin_variant").getAsString().trim());
                boolean wantEly = root.has("ely_fallback_enabled") && root.get("ely_fallback_enabled").isJsonPrimitive()
                        ? root.get("ely_fallback_enabled").getAsBoolean()
                        : false;

                if (wantSkin) {
                    String skinRel = root.has("custom_skin_file") && root.get("custom_skin_file").isJsonPrimitive()
                            ? root.get("custom_skin_file").getAsString()
                            : "lowcore_skin.png";
                    String safeSkinName = Path.of(skinRel).getFileName().toString();
                    Path srcSkin = rootConfigDir.resolve(safeSkinName);
                    if (Files.isRegularFile(srcSkin)) {
                        Path skinDir = CONFIG_DIR.resolve("skins");
                        Files.createDirectories(skinDir);
                        Path dstSkin = skinDir.resolve("launcher_skin.png");
                        Files.copy(srcSkin, dstSkin, StandardCopyOption.REPLACE_EXISTING);
                        skinPath = "launcher_skin.png";
                        skinEnabled = true;
                        skinSlim = wantSlim;
                        skinElyFallback = wantEly;
                    } else {
                        skinPath = "";
                        skinEnabled = false;
                        skinSlim = wantSlim;
                        skinElyFallback = wantEly;
                    }
                } else if ("microsoft".equalsIgnoreCase(acctType)) {
                    skinPath = "";
                    skinEnabled = false;
                    skinSlim = wantSlim;
                    skinElyFallback = false;
                } else {
                    skinPath = "";
                    skinEnabled = false;
                    skinSlim = wantSlim;
                    skinElyFallback = wantEly;
                }
            }

            if (LauncherGuard.isPremium() && root.has("nametag") && root.get("nametag").isJsonObject()) {
                JsonObject nt = root.getAsJsonObject("nametag");
                boolean customized = nt.has("customized") && nt.get("customized").isJsonPrimitive()
                        && nt.get("customized").getAsBoolean();
                if (customized) {
                    Module ntMod = ModuleManager.get("nametag_prefix");
                    if (ntMod != null) {
                        ntMod.setEnabled(true);
                        if (nt.has("iconStyle") && nt.get("iconStyle").isJsonPrimitive()) {
                            Setting s = ntMod.setting("iconStyle");
                            if (s != null) s.setValue(nt.get("iconStyle").getAsString());
                        }
                        if (nt.has("tag") && nt.get("tag").isJsonPrimitive()) {
                            String rawTag = nt.get("tag").getAsString().trim();
                            if (rawTag.length() > 10) rawTag = rawTag.substring(0, 10);
                            if (!rawTag.isEmpty()) {
                                Setting s = ntMod.setting("tag");
                                if (s != null) s.setValue(rawTag);
                            }
                        }
                        if (nt.has("showTextTag") && nt.get("showTextTag").isJsonPrimitive()) {
                            Setting s = ntMod.setting("showTextTag");
                            if (s != null) s.setValue(nt.get("showTextTag").getAsBoolean());
                        }
                        if (nt.has("crown") && nt.get("crown").isJsonPrimitive()) {
                            Setting s = ntMod.setting("crown");
                            if (s != null) s.setValue(nt.get("crown").getAsBoolean());
                        }
                        if (nt.has("goldName") && nt.get("goldName").isJsonPrimitive()) {
                            Setting s = ntMod.setting("goldName");
                            if (s != null) s.setValue(nt.get("goldName").getAsBoolean());
                        }
                        if (nt.has("chroma") && nt.get("chroma").isJsonPrimitive()) {
                            Setting s = ntMod.setting("chroma");
                            if (s != null) s.setValue(nt.get("chroma").getAsBoolean());
                        }
                    }
                }
            }

            if (root.has("pro_cosmetics") && root.get("pro_cosmetics").isJsonObject()) {
                JsonObject pc = root.getAsJsonObject("pro_cosmetics");
                boolean isPro = LauncherGuard.isPremium();
                final boolean pEly = isPro && readJsonBool(pc, "elytraSync", "elytra_sync", false);
                final int raw3d = parseCosmetic3d(pc, 0);
                final int p3d = isCosmetic3dAllowed(raw3d) ? raw3d : 0;
                final int pCol = readJsonColor(pc, "cosmeticColor", "cosmetic_color", proCosmeticColor, true);
                final int pPop = isPro ? parsePopEffect(pc, 0) : 0;
                final boolean pHit = isPro && readJsonBool(pc, "hitColorEnabled", "hit_color_enabled", false);
                final int pHitCol = readJsonColor(pc, "hitColor", "hit_color", proHitColor, false);
                final boolean pGlint = isPro && readJsonBool(pc, "glintEnabled", "glint_enabled", false);
                final int pGlintCol = readJsonColor(pc, "glintColor", "glint_color", proGlintColor, true);
                final boolean pChroma = isPro && readJsonBool(pc, "glintChroma", "glint_chroma", false);
                final boolean anyActive = pEly || p3d > 0 || pPop > 0 || pHit || pGlint;

                Module pcMod = ModuleManager.get("pro_cosmetics");
                if (pcMod != null) {
                    boolean prevLoading = loading;
                    loading = true;
                    try {
                        pcMod.setEnabled(isPro ? anyActive : (p3d == 6));
                        Setting sEly = pcMod.setting("elytraSync");
                        if (sEly != null) sEly.setValue(pEly);
                        Setting s3d = pcMod.setting("cosmetic3d");
                        if (s3d != null) s3d.setValue(p3d);
                        Setting sCol = pcMod.setting("cosmeticColor");
                        if (sCol != null) sCol.setValue(pCol);
                        Setting sPop = pcMod.setting("popEffect");
                        if (sPop != null) sPop.setValue(pPop);
                        Setting sHit = pcMod.setting("hitColorEnabled");
                        if (sHit != null) sHit.setValue(pHit);
                        Setting sHitCol = pcMod.setting("hitColor");
                        if (sHitCol != null) sHitCol.setValue(pHitCol);
                        Setting sGlint = pcMod.setting("glintEnabled");
                        if (sGlint != null) sGlint.setValue(pGlint);
                        Setting sGlintCol = pcMod.setting("glintColor");
                        if (sGlintCol != null) sGlintCol.setValue(pGlintCol);
                        Setting sChroma = pcMod.setting("glintChroma");
                        if (sChroma != null) sChroma.setValue(pChroma);
                    } finally {
                        loading = prevLoading;
                    }
                }
                proElytraSync = pEly;
                proCosmetic3d = p3d;
                proCosmeticColor = pCol;
                proPopEffect = pPop;
                proHitColorEnabled = pHit;
                proHitColor = pHitCol;
                proGlintEnabled = pGlint;
                proGlintColor = pGlintCol;
                proGlintChroma = pChroma;
            } else if (!LauncherGuard.isPremium()) {
                resetProCosmetics();
                Module pcMod = ModuleManager.get("pro_cosmetics");
                if (pcMod != null) pcMod.setEnabled(false);
            }

            cosmeticsSyncId = versionedSyncId;
            save();

            boolean capeChanged = prevCapeEnabled != capeEnabled || !java.util.Objects.equals(prevCapePath, capePath);
            boolean skinChanged = prevSkinEnabled != skinEnabled || prevSkinSlim != skinSlim || !java.util.Objects.equals(prevSkinPath, skinPath);
            if (force || capeChanged) {
                dev.lowcore.cosmetic.CapeManager.loadConfigured();
            }
            if (force || skinChanged) {
                dev.lowcore.cosmetic.SkinManager.loadConfigured();
            }
            Runnable hook = cosmeticReloadHook;
            if (hook != null) {
                hook.run();
            }
        } catch (Throwable t) {
            System.err.println("[LowCore/ConfigManager] Cosmetic sync error: " + t.getMessage());
        }
    }

    public static void syncLauncherRecorderIfUpdated() {
        try {
            Path recFile = FabricLoader.getInstance().getConfigDir().resolve("lowcore_recorder.json");
            if (!Files.isRegularFile(recFile)) return;
            long mtime = Files.getLastModifiedTime(recFile).toMillis();
            if (mtime != lastRecorderSyncMtime) {
                syncLauncherRecorder(true);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void syncLauncherRecorder(boolean force) {
        try {
            Path recFile = FabricLoader.getInstance().getConfigDir().resolve("lowcore_recorder.json");
            if (!Files.isRegularFile(recFile)) {
                pushRecorderModuleToEngine();
                return;
            }
            long mtime = Files.getLastModifiedTime(recFile).toMillis();
            if (!force && mtime == lastRecorderSyncMtime) {
                return;
            }
            String raw = Files.readString(recFile, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

            Module rep = ModuleManager.get("replay_recorder");
            if (rep != null) {
                boolean prevLoading = loading;
                loading = true;
                try {
                    if (root.has("autoRecord") && root.get("autoRecord").isJsonPrimitive()) {
                        Setting s = rep.setting("autoRecord");
                        if (s != null) s.setValue(root.get("autoRecord").getAsBoolean());
                    }
                    if (root.has("fps") && root.get("fps").isJsonPrimitive()) {
                        int fps = root.get("fps").getAsInt();
                        Setting s = rep.setting("hz");
                        if (s != null) {
                            String mode = fps >= 55 ? "60 FPS (Ultra)"
                                    : (fps >= 28 ? "30 FPS (HD)"
                                    : (fps >= 18 ? "20 FPS (Smooth)" : "15 FPS (Light)"));
                            s.setValue(mode);
                        }
                    }
                    if (root.has("maxHeight") && root.get("maxHeight").isJsonPrimitive()) {
                        int mh = root.get("maxHeight").getAsInt();
                        Setting s = rep.setting("res");
                        if (s != null) {
                            String mode = (mh <= 0) ? "Native"
                                    : (mh <= 540 ? "480p Fast"
                                    : (mh <= 860 ? "720p HD" : "1080p FHD"));
                            s.setValue(mode);
                        }
                    }
                    if (root.has("quality") && root.get("quality").isJsonPrimitive()) {
                        int q = root.get("quality").getAsInt();
                        Setting s = rep.setting("quality");
                        if (s != null) {
                            String mode = q >= 92 ? "Ultra (95%)"
                                    : (q >= 84 ? "High (88%)"
                                    : (q >= 72 ? "Balanced (78%)" : "Light (65%)"));
                            s.setValue(mode);
                        }
                    }
                    if (root.has("showIndicator") && root.get("showIndicator").isJsonPrimitive()) {
                        Setting s = rep.setting("showIndicator");
                        if (s != null) s.setValue(root.get("showIndicator").getAsBoolean());
                    }
                    if (root.has("indicatorPos") && root.get("indicatorPos").isJsonPrimitive()) {
                        String pos = root.get("indicatorPos").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                        Setting s = rep.setting("indicatorPos");
                        if (s != null) {
                            String mode = switch (pos) {
                                case "top_left" -> "Top Left";
                                case "bottom_right" -> "Bottom Right";
                                case "bottom_left" -> "Bottom Left";
                                default -> "Top Right";
                            };
                            s.setValue(mode);
                        }
                    }
                    if (root.has("indicatorStyle") && root.get("indicatorStyle").isJsonPrimitive()) {
                        String st = root.get("indicatorStyle").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                        Setting s = rep.setting("indicatorStyle");
                        if (s != null) {
                            String mode = switch (st) {
                                case "compact" -> "Compact";
                                case "detailed" -> "Detailed";
                                default -> "Pill";
                            };
                            s.setValue(mode);
                        }
                    }
                    if (root.has("showTimer") && root.get("showTimer").isJsonPrimitive()) {
                        Setting s = rep.setting("showTimer");
                        if (s != null) s.setValue(root.get("showTimer").getAsBoolean());
                    }
                    if (root.has("showFps") && root.get("showFps").isJsonPrimitive()) {
                        Setting s = rep.setting("showFps");
                        if (s != null) s.setValue(root.get("showFps").getAsBoolean());
                    }
                    if (root.has("showSize") && root.get("showSize").isJsonPrimitive()) {
                        Setting s = rep.setting("showSize");
                        if (s != null) s.setValue(root.get("showSize").getAsBoolean());
                    }
                    if (root.has("showStats") && root.get("showStats").isJsonPrimitive()) {
                        Setting s = rep.setting("showStats");
                        if (s != null) s.setValue(root.get("showStats").getAsBoolean());
                    }
                    if (root.has("videoFormat") && root.get("videoFormat").isJsonPrimitive()) {
                        String fmt = root.get("videoFormat").getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                        Setting s = rep.setting("videoFormat");
                        if (s != null) {
                            String mode = fmt.equals("avi") ? "AVI" : (fmt.equals("mkv") ? "MKV" : "MP4");
                            s.setValue(mode);
                        }
                    } else if (root.has("exportMp4") && root.get("exportMp4").isJsonPrimitive()) {
                        Setting s = rep.setting("videoFormat");
                        if (s != null) s.setValue(root.get("exportMp4").getAsBoolean() ? "MP4" : "AVI");
                    }
                    if (root.has("recordAudio") && root.get("recordAudio").isJsonPrimitive()) {
                        Setting s = rep.setting("recordAudio");
                        if (s != null) s.setValue(root.get("recordAudio").getAsBoolean());
                    }
                    if (root.has("audioSource") && root.get("audioSource").isJsonPrimitive()) {
                        String norm = ReplayEngine.normalizeAudioSource(root.get("audioSource").getAsString());
                        Setting s = rep.setting("audioSource");
                        if (s != null) {
                            String mode = switch (norm) {
                                case "system" -> "Game Only";
                                case "mic" -> "Mic Only";
                                case "muted" -> "Muted";
                                default -> "Game + Mic";
                            };
                            s.setValue(mode);
                        }
                    }
                    if (root.has("muteGameplay") && root.get("muteGameplay").isJsonPrimitive()) {
                        Setting s = rep.setting("muteGameplay");
                        if (s != null) s.setValue(root.get("muteGameplay").getAsBoolean());
                    }
                    if (root.has("muteMic") && root.get("muteMic").isJsonPrimitive()) {
                        Setting s = rep.setting("muteMic");
                        if (s != null) s.setValue(root.get("muteMic").getAsBoolean());
                    }
                    if ((root.has("recordLowCoreHud") && root.get("recordLowCoreHud").isJsonPrimitive())
                            || (root.has("showHudInRecording") && root.get("showHudInRecording").isJsonPrimitive())) {
                        Setting s = rep.setting("recordLowCoreHud");
                        if (s != null) s.setValue(readJsonBool(root, "recordLowCoreHud", "showHudInRecording", true));
                    }
                    if (root.has("autoStopOnDisconnect") && root.get("autoStopOnDisconnect").isJsonPrimitive()) {
                        Setting s = rep.setting("autoStopOnDisconnect");
                        if (s != null) s.setValue(root.get("autoStopOnDisconnect").getAsBoolean());
                    }
                    if (root.has("pauseWhenUnfocused") && root.get("pauseWhenUnfocused").isJsonPrimitive()) {
                        Setting s = rep.setting("pauseWhenUnfocused");
                        if (s != null) s.setValue(root.get("pauseWhenUnfocused").getAsBoolean());
                    }
                    if (root.has("audioBitrate") && root.get("audioBitrate").isJsonPrimitive()) {
                        int kbps = 192;
                        try {
                            var prim = root.get("audioBitrate").getAsJsonPrimitive();
                            if (prim.isNumber()) {
                                kbps = prim.getAsInt();
                            } else {
                                String rawBr = prim.getAsString().replaceAll("[^0-9]", "");
                                if (!rawBr.isEmpty()) kbps = Integer.parseInt(rawBr);
                            }
                        } catch (Throwable ignored) {
                        }
                        Setting s = rep.setting("audioBitrate");
                        if (s != null) {
                            String mode = kbps >= 300 ? "320k"
                                    : (kbps >= 240 ? "256k"
                                    : (kbps <= 140 ? "128k" : "192k"));
                            s.setValue(mode);
                        }
                    }
                } finally {
                    loading = prevLoading;
                }
            }
            lastRecorderSyncMtime = mtime;
            pushRecorderModuleToEngine();
        } catch (Throwable ignored) {
        }
    }

    public static void pushRecorderModuleToEngine() {
        try {
            Module rep = ModuleManager.get("replay_recorder");
            if (rep == null) return;
            boolean showInd = rep.setting("showIndicator") == null || rep.bool("showIndicator");
            String posMode = rep.setting("indicatorPos") != null ? rep.setting("indicatorPos").getMode() : "Top Right";
            String styleMode = rep.setting("indicatorStyle") != null ? rep.setting("indicatorStyle").getMode() : "Pill";
            boolean showTimer = rep.setting("showTimer") == null || rep.bool("showTimer");
            boolean showFps = rep.setting("showFps") == null || rep.bool("showFps");
            boolean showSize = rep.setting("showSize") == null || rep.bool("showSize");
            boolean showStats = rep.setting("showStats") != null && rep.bool("showStats");
            ReplayEngine.updateIndicatorPrefs(showInd, posMode, styleMode, showTimer, showFps, showSize, showStats);
            boolean muteGame = rep.setting("muteGameplay") != null && rep.bool("muteGameplay");
            boolean muteMic = rep.setting("muteMic") != null && rep.bool("muteMic");
            boolean showHudInRec = rep.setting("recordLowCoreHud") == null || rep.bool("recordLowCoreHud");
            boolean autoStopDisc = rep.setting("autoStopOnDisconnect") == null || rep.bool("autoStopOnDisconnect");
            boolean pauseUnfocused = rep.setting("pauseWhenUnfocused") == null || rep.bool("pauseWhenUnfocused");
            ReplayEngine.updateRecorderQolPrefs(muteGame, muteMic, showHudInRec, autoStopDisc, pauseUnfocused);
        } catch (Throwable ignored) {
        }
    }

    private static boolean readJsonBool(JsonObject o, String k1, String k2, boolean def) {
        JsonElement el = o.has(k1) ? o.get(k1) : (k2 != null && o.has(k2) ? o.get(k2) : null);
        if (el == null || !el.isJsonPrimitive()) return def;
        try {
            return el.getAsBoolean();
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static int readJsonColor(JsonObject o, String k1, String k2, int def, boolean forceOpaque) {
        JsonElement el = o.has(k1) ? o.get(k1) : (k2 != null && o.has(k2) ? o.get(k2) : null);
        if (el == null || !el.isJsonPrimitive()) return def;
        try {
            int val;
            var prim = el.getAsJsonPrimitive();
            if (prim.isNumber()) {
                val = (int) prim.getAsLong();
            } else if (prim.isString()) {
                String s = prim.getAsString().trim();
                if (s.startsWith("#")) s = s.substring(1);
                else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
                if (s.isEmpty() || s.length() > 8) return def;
                val = (int) Long.parseLong(s, 16);
                if (s.length() <= 6) val |= 0xFF000000;
            } else {
                return def;
            }
            if (forceOpaque && (val >>> 24) == 0) {
                val |= 0xFF000000;
            }
            return val;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static int parseCosmetic3d(JsonObject o, int def) {
        JsonElement el = o.has("cosmetic3d") ? o.get("cosmetic3d") : (o.has("cosmetic_3d") ? o.get("cosmetic_3d") : null);
        if (el == null || !el.isJsonPrimitive()) return def;
        try {
            var prim = el.getAsJsonPrimitive();
            if (prim.isNumber()) return Math.max(0, Math.min(6, prim.getAsInt()));
            if (prim.isString()) {
                String s = prim.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                return switch (s) {
                    case "1", "halo" -> 1;
                    case "2", "crown", "royal crown", "royal_crown" -> 2;
                    case "3", "dragon", "dragon wings", "dragon_wings" -> 3;
                    case "4", "angel", "angel wings", "angel_wings" -> 4;
                    case "5", "companion", "shoulder", "shoulder companion", "shoulder_companion" -> 5;
                    case "6", "santa", "santa hat", "santa_hat", "christmas hat", "christmas_hat" -> 6;
                    default -> 0;
                };
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static int parsePopEffect(JsonObject o, int def) {
        JsonElement el = o.has("popEffect") ? o.get("popEffect") : (o.has("pop_effect") ? o.get("pop_effect") : null);
        if (el == null || !el.isJsonPrimitive()) return def;
        try {
            var prim = el.getAsJsonPrimitive();
            if (prim.isNumber()) return Math.max(0, Math.min(4, prim.getAsInt()));
            if (prim.isString()) {
                String s = prim.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                return switch (s) {
                    case "1", "lightning", "lightning strike", "lightning_strike" -> 1;
                    case "2", "firework", "firework burst", "firework_burst" -> 2;
                    case "3", "ember", "ember vortex", "ember_vortex" -> 3;
                    case "4", "confetti", "chroma confetti", "chroma_confetti" -> 4;
                    default -> 0;
                };
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    public static void load() {
        if (!Files.exists(CONFIG_FILE)) {
            if (Theme.isChristmasFreeWindow()) {
                themeId = "christmas_holiday";
                mainMenuDark = true;
                syncMainMenuModule();
                flushImmediate();
            }
            return;
        }
        loading = true;
        try {
            String raw = Files.readString(CONFIG_FILE, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

            if (root.has("theme") && root.get("theme").isJsonPrimitive()) {
                Theme t = Theme.byId(root.get("theme").getAsString());
                themeId = t.isLockedForCurrentUser() ? "frosted_glass" : t.id;
            }
            if (root.has("chroma") && root.get("chroma").isJsonPrimitive()) {
                chroma = LauncherGuard.isPremium() && root.get("chroma").getAsBoolean();
            }
            if (root.has("customFont") && root.get("customFont").isJsonPrimitive()) {
                customFont = root.get("customFont").getAsBoolean();
            }
            if (root.has("menuScale") && root.get("menuScale").isJsonPrimitive()) {
                menuScale = root.get("menuScale").getAsFloat();
            }
            if (root.has("cape") && root.get("cape").isJsonObject()) {
                JsonObject c = root.getAsJsonObject("cape");
                if (c.has("path")) capePath = c.get("path").getAsString();
                if (c.has("enabled")) capeEnabled = c.get("enabled").getAsBoolean();
                if (c.has("fit")) capeFit = Math.max(0, Math.min(2, c.get("fit").getAsInt()));
                if (c.has("mirror")) capeMirror = c.get("mirror").getAsBoolean();
            }
            if (root.has("favoriteServers") && root.get("favoriteServers").isJsonArray()) {
                synchronized (favoriteServers) {
                    favoriteServers.clear();
                    for (JsonElement el : root.getAsJsonArray("favoriteServers")) {
                        if (el.isJsonPrimitive()) {
                            String addr = el.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                            if (!addr.isEmpty()) favoriteServers.add(addr);
                        }
                    }
                }
                favoriteServersVersion.incrementAndGet();
            }
            if (root.has("skin") && root.get("skin").isJsonObject()) {
                JsonObject sk = root.getAsJsonObject("skin");
                if (sk.has("path")) skinPath = sk.get("path").getAsString();
                if (sk.has("enabled")) skinEnabled = sk.get("enabled").getAsBoolean();
                if (sk.has("slim")) skinSlim = sk.get("slim").getAsBoolean();
                if (sk.has("elyFallback")) skinElyFallback = sk.get("elyFallback").getAsBoolean();
            }
            if (root.has("proCosmetics") && root.get("proCosmetics").isJsonObject()) {
                JsonObject pc = root.getAsJsonObject("proCosmetics");
                int raw3d = pc.has("cosmetic3d") ? Math.max(0, Math.min(6, pc.get("cosmetic3d").getAsInt())) : 0;
                if (pc.has("firstPerson")) proCosmeticFirstPerson = pc.get("firstPerson").getAsBoolean();
                if (pc.has("cosmeticColor")) proCosmeticColor = pc.get("cosmeticColor").getAsInt();
                if (LauncherGuard.isPremium()) {
                    if (pc.has("elytraSync")) proElytraSync = pc.get("elytraSync").getAsBoolean();
                    proCosmetic3d = raw3d;
                    if (pc.has("popEffect")) proPopEffect = Math.max(0, Math.min(4, pc.get("popEffect").getAsInt()));
                    if (pc.has("hitColorEnabled")) proHitColorEnabled = pc.get("hitColorEnabled").getAsBoolean();
                    if (pc.has("hitColor")) proHitColor = pc.get("hitColor").getAsInt();
                    if (pc.has("glintEnabled")) proGlintEnabled = pc.get("glintEnabled").getAsBoolean();
                    if (pc.has("glintColor")) proGlintColor = pc.get("glintColor").getAsInt();
                    if (pc.has("glintChroma")) proGlintChroma = pc.get("glintChroma").getAsBoolean();
                } else {
                    resetProCosmetics();
                    proCosmetic3d = isCosmetic3dAllowed(raw3d) ? raw3d : 0;
                }
            }
            if (root.has("mainMenu") && root.get("mainMenu").isJsonObject()) {
                JsonObject mm = root.getAsJsonObject("mainMenu");
                if (mm.has("vanillaLook")) mainMenuVanillaLook = mm.get("vanillaLook").getAsBoolean();
                if (mm.has("style")) mainMenuStyle = Math.max(0, Math.min(2, mm.get("style").getAsInt()));
                if (mm.has("dark")) mainMenuDark = mm.get("dark").getAsBoolean();
                if (mm.has("showPlayer")) mainMenuShowPlayer = mm.get("showPlayer").getAsBoolean();
                if (mm.has("showWidget")) mainMenuShowWidget = mm.get("showWidget").getAsBoolean();
                if (mm.has("showPrompt")) mainMenuShowPrompt = mm.get("showPrompt").getAsBoolean();
            }
            if (root.has("lastServer") && root.get("lastServer").isJsonObject()) {
                JsonObject ls = root.getAsJsonObject("lastServer");
                if (ls.has("name") && ls.get("name").isJsonPrimitive()) lastServerName = ls.get("name").getAsString();
                if (ls.has("address") && ls.get("address").isJsonPrimitive()) lastServerAddress = ls.get("address").getAsString();
            }
            if (root.has("cosmeticsSyncId") && root.get("cosmeticsSyncId").isJsonPrimitive()) {
                cosmeticsSyncId = root.get("cosmeticsSyncId").getAsString();
            }
            if (root.has("welcomeHintShown") && root.get("welcomeHintShown").isJsonPrimitive()) {
                welcomeHintShown = root.get("welcomeHintShown").getAsBoolean();
            }
            if (root.has("modules") && root.get("modules").isJsonObject()) {
                JsonObject mods = root.getAsJsonObject("modules");
                for (Module m : ModuleManager.modules()) {
                    if (!mods.has(m.id) || !mods.get(m.id).isJsonObject()) continue;
                    JsonObject mo = mods.getAsJsonObject(m.id);
                    if (mo.has("enabled")) {
                        boolean want = mo.get("enabled").getAsBoolean();
                        m.setEnabled(want && (!m.premium || LauncherGuard.isPremium()));
                    }
                    if (mo.has("favorite")) m.favorite = mo.get("favorite").getAsBoolean();
                    if (mo.has("key")) m.key = mo.get("key").getAsInt();
                    if (mo.has("hudPanel")) m.hudPanel = mo.get("hudPanel").getAsBoolean();
                    if (mo.has("offsetX")) m.offsetX = mo.get("offsetX").getAsInt();
                    if (mo.has("offsetY")) m.offsetY = mo.get("offsetY").getAsInt();
                    if (mo.has("scale")) m.scale = Math.max(0.5f, Math.min(2.5f, mo.get("scale").getAsFloat()));
                    if (mo.has("anchor")) {
                        try {
                            m.anchor = Module.Anchor.valueOf(mo.get("anchor").getAsString());
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                    if (mo.has("settings") && mo.get("settings").isJsonObject()) {
                        JsonObject so = mo.getAsJsonObject("settings");
                        for (Map.Entry<String, JsonElement> e : so.entrySet()) {
                            Setting s = m.setting(e.getKey());
                            if (s != null) s.fromJson(e.getValue());
                        }
                    }
                }
                Module pcMod = ModuleManager.get("pro_cosmetics");
                if (pcMod != null) {
                    if (mods.has("pro_cosmetics")) {
                        if (!LauncherGuard.isPremium() && isCosmetic3dAllowed(proCosmetic3d)) {
                            pcMod.setEnabled(true);
                            Setting s3 = pcMod.setting("cosmetic3d");
                            if (s3 != null) s3.setValue(proCosmetic3d);
                        } else {
                            applyProCosmeticsFromModule(pcMod);
                            if (!LauncherGuard.isPremium() && !isCosmetic3dAllowed(proCosmetic3d)) {
                                Setting s3 = pcMod.setting("cosmetic3d");
                                if (s3 != null) s3.setValue(0);
                                pcMod.setEnabled(false);
                            }
                        }
                    } else if ((LauncherGuard.isPremium() && (proElytraSync || proCosmetic3d > 0 || proPopEffect > 0 || proHitColorEnabled || proGlintEnabled))
                            || (!LauncherGuard.isPremium() && isCosmetic3dAllowed(proCosmetic3d))) {
                        pcMod.setEnabled(true);
                        Setting s3 = pcMod.setting("cosmetic3d");
                        if (s3 != null) s3.setValue(proCosmetic3d);
                    } else {
                        resetProCosmetics();
                        Setting s3 = pcMod.setting("cosmetic3d");
                        if (s3 != null) s3.setValue(0);
                        pcMod.setEnabled(false);
                    }
                }
                Module mmMod = ModuleManager.get("custom_main_menu");
                if (mmMod != null) {
                    if (mods.has("custom_main_menu")) {
                        applyCustomMainMenuFromModule(mmMod);
                    } else {
                        syncMainMenuModule();
                    }
                }
            }
            macros.clear();
            if (root.has("macros") && root.get("macros").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("macros")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    macros.add(new Macro(
                            o.has("key") ? o.get("key").getAsInt() : -1,
                            o.has("text") ? o.get("text").getAsString() : "",
                            o.has("delayMs") ? o.get("delayMs").getAsLong() : 250
                    ));
                }
            }
            deaths.clear();
            if (root.has("deaths") && root.get("deaths").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("deaths")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    deaths.add(new DeathRecord(
                            o.has("x") ? o.get("x").getAsDouble() : 0,
                            o.has("y") ? o.get("y").getAsDouble() : 64,
                            o.has("z") ? o.get("z").getAsDouble() : 0,
                            o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld",
                            o.has("timestamp") ? o.get("timestamp").getAsLong() : 0
                    ));
                }
            }
            waypoints.clear();
            if (root.has("waypoints") && root.get("waypoints").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("waypoints")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    Waypoint w = new Waypoint(
                            o.has("name") ? o.get("name").getAsString() : "Waypoint",
                            o.has("x") ? o.get("x").getAsDouble() : 0,
                            o.has("y") ? o.get("y").getAsDouble() : 64,
                            o.has("z") ? o.get("z").getAsDouble() : 0,
                            o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld",
                            o.has("color") ? o.get("color").getAsInt() : 0xFFFF6B35
                    );
                    if (o.has("enabled")) w.enabled = o.get("enabled").getAsBoolean();
                    waypoints.add(w);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            loading = false;
        }
        syncLauncherRecorder(true);
        syncLauncherCosmetics(false);
    }

    private static final java.util.concurrent.ExecutorService IO_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "LowCore-ConfigIO");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY + 1);
                return t;
            });

    public static void save() {
        if (loading) return;
        dirty = true;
        lastDirtyAt = System.currentTimeMillis();
    }

    public static void flush() {
        if (!dirty) return;
        if (System.currentTimeMillis() - lastDirtyAt < 400) return;
        dirty = false;
        String json = buildConfigJson();
        if (json != null) {
            IO_EXECUTOR.execute(() -> writeJsonToDisk(json));
        }
    }

    public static void flushImmediate() {
        dirty = false;
        String json = buildConfigJson();
        if (json != null) {
            writeJsonToDisk(json);
        }
    }

    private static String buildConfigJson() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("theme", themeId);
            root.addProperty("chroma", chroma);
            root.addProperty("customFont", customFont);
            root.addProperty("menuScale", menuScale);

            JsonObject cape = new JsonObject();
            cape.addProperty("path", capePath);
            cape.addProperty("enabled", capeEnabled);
            cape.addProperty("fit", capeFit);
            cape.addProperty("mirror", capeMirror);
            root.add("cape", cape);

            JsonArray favArr = new JsonArray();
            synchronized (favoriteServers) {
                for (String addr : favoriteServers) {
                    favArr.add(addr);
                }
            }
            root.add("favoriteServers", favArr);

            JsonObject skin = new JsonObject();
            skin.addProperty("path", skinPath);
            skin.addProperty("enabled", skinEnabled);
            skin.addProperty("slim", skinSlim);
            skin.addProperty("elyFallback", skinElyFallback);
            root.add("skin", skin);

            JsonObject pc = new JsonObject();
            pc.addProperty("elytraSync", LauncherGuard.isPremium() && proElytraSync);
            pc.addProperty("cosmetic3d", isCosmetic3dAllowed(proCosmetic3d) ? proCosmetic3d : 0);
            pc.addProperty("cosmeticColor", proCosmeticColor);
            pc.addProperty("firstPerson", proCosmeticFirstPerson);
            pc.addProperty("popEffect", LauncherGuard.isPremium() ? proPopEffect : 0);
            pc.addProperty("hitColorEnabled", LauncherGuard.isPremium() && proHitColorEnabled);
            pc.addProperty("hitColor", proHitColor);
            pc.addProperty("glintEnabled", LauncherGuard.isPremium() && proGlintEnabled);
            pc.addProperty("glintColor", proGlintColor);
            pc.addProperty("glintChroma", LauncherGuard.isPremium() && proGlintChroma);
            root.add("proCosmetics", pc);

            JsonObject mm = new JsonObject();
            mm.addProperty("vanillaLook", mainMenuVanillaLook);
            mm.addProperty("style", mainMenuStyle);
            mm.addProperty("dark", mainMenuDark);
            mm.addProperty("showPlayer", mainMenuShowPlayer);
            mm.addProperty("showWidget", mainMenuShowWidget);
            mm.addProperty("showPrompt", mainMenuShowPrompt);
            root.add("mainMenu", mm);

            if (lastServerAddress != null && !lastServerAddress.isBlank()) {
                JsonObject ls = new JsonObject();
                ls.addProperty("name", lastServerName != null ? lastServerName : lastServerAddress);
                ls.addProperty("address", lastServerAddress);
                root.add("lastServer", ls);
            }

            root.addProperty("cosmeticsSyncId", cosmeticsSyncId);
            root.addProperty("welcomeHintShown", welcomeHintShown);

            JsonObject mods = new JsonObject();
            for (Module m : ModuleManager.modules()) {
                JsonObject mo = new JsonObject();
                mo.addProperty("enabled", m.enabled);
                mo.addProperty("favorite", m.favorite);
                mo.addProperty("key", m.key);
                mo.addProperty("hudPanel", m.hudPanel);
                mo.addProperty("anchor", m.anchor.name());
                mo.addProperty("offsetX", m.offsetX);
                mo.addProperty("offsetY", m.offsetY);
                mo.addProperty("scale", m.scale);
                JsonObject so = new JsonObject();
                for (Setting s : m.settings) {
                    if (s.type != Setting.Type.ACTION) so.add(s.id, s.toJson());
                }
                mo.add("settings", so);
                mods.add(m.id, mo);
            }
            root.add("modules", mods);

            JsonArray macArr = new JsonArray();
            for (Macro m : macros) {
                JsonObject o = new JsonObject();
                o.addProperty("key", m.key);
                o.addProperty("text", m.text);
                o.addProperty("delayMs", m.delayMs);
                macArr.add(o);
            }
            root.add("macros", macArr);

            JsonArray deathArr = new JsonArray();
            for (DeathRecord d : deaths) {
                JsonObject o = new JsonObject();
                o.addProperty("x", d.x);
                o.addProperty("y", d.y);
                o.addProperty("z", d.z);
                o.addProperty("dimension", d.dimension);
                o.addProperty("timestamp", d.timestamp);
                deathArr.add(o);
            }
            root.add("deaths", deathArr);

            JsonArray wpArr = new JsonArray();
            for (Waypoint w : waypoints) {
                JsonObject o = new JsonObject();
                o.addProperty("name", w.name);
                o.addProperty("x", w.x);
                o.addProperty("y", w.y);
                o.addProperty("z", w.z);
                o.addProperty("dimension", w.dimension);
                o.addProperty("color", w.color);
                o.addProperty("enabled", w.enabled);
                wpArr.add(o);
            }
            root.add("waypoints", wpArr);

            return GSON.toJson(root);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static synchronized void writeJsonToDisk(String json) {
        try {
            Files.createDirectories(CONFIG_DIR);
            Path tmp = CONFIG_DIR.resolve("config.json.tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, CONFIG_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
            try {
                Path tmp = CONFIG_DIR.resolve("config.json.tmp");
                if (Files.exists(tmp)) Files.move(tmp, CONFIG_FILE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored2) {
            }
        }
    }

    public static String exportProfileCode() {
        if (!LauncherGuard.isPremium()) return "";
        try {
            JsonObject root = new JsonObject();
            root.addProperty("theme", themeId);
            root.addProperty("chroma", chroma);
            root.addProperty("customFont", customFont);
            root.addProperty("menuScale", menuScale);
            JsonObject mm = new JsonObject();
            mm.addProperty("vanillaLook", mainMenuVanillaLook);
            mm.addProperty("style", mainMenuStyle);
            mm.addProperty("dark", mainMenuDark);
            mm.addProperty("showPlayer", mainMenuShowPlayer);
            mm.addProperty("showWidget", mainMenuShowWidget);
            mm.addProperty("showPrompt", mainMenuShowPrompt);
            root.add("mainMenu", mm);
            JsonObject mods = new JsonObject();
            for (Module m : ModuleManager.modules()) {
                JsonObject mo = new JsonObject();
                mo.addProperty("enabled", m.enabled);
                mo.addProperty("favorite", m.favorite);
                mo.addProperty("hudPanel", m.hudPanel);
                mo.addProperty("anchor", m.anchor.name());
                mo.addProperty("offsetX", m.offsetX);
                mo.addProperty("offsetY", m.offsetY);
                mo.addProperty("scale", m.scale);
                JsonObject so = new JsonObject();
                for (Setting s : m.settings) {
                    if (s.type != Setting.Type.ACTION) so.add(s.id, s.toJson());
                }
                mo.add("settings", so);
                mods.add(m.id, mo);
            }
            root.add("modules", mods);
            byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
            return "LC1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static boolean importProfileCode(String raw) {
        if (!LauncherGuard.isPremium() || raw == null) return false;
        String trimmed = raw.trim();
        if (!trimmed.startsWith("LC1:")) return false;
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(trimmed.substring(4));
            String jsonStr = new String(decoded, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
            loading = true;
            try {
                if (root.has("theme") && root.get("theme").isJsonPrimitive()) {
                    themeId = Theme.byId(root.get("theme").getAsString()).id;
                }
                if (root.has("chroma") && root.get("chroma").isJsonPrimitive()) {
                    chroma = LauncherGuard.isPremium() && root.get("chroma").getAsBoolean();
                }
                if (root.has("customFont") && root.get("customFont").isJsonPrimitive()) {
                    customFont = root.get("customFont").getAsBoolean();
                }
                if (root.has("menuScale") && root.get("menuScale").isJsonPrimitive()) {
                    setMenuScale(root.get("menuScale").getAsFloat());
                }
                if (root.has("mainMenu") && root.get("mainMenu").isJsonObject()) {
                    JsonObject mm = root.getAsJsonObject("mainMenu");
                    if (mm.has("vanillaLook")) mainMenuVanillaLook = mm.get("vanillaLook").getAsBoolean();
                    if (mm.has("style")) mainMenuStyle = Math.max(0, Math.min(2, mm.get("style").getAsInt()));
                    if (mm.has("dark")) mainMenuDark = mm.get("dark").getAsBoolean();
                    if (mm.has("showPlayer")) mainMenuShowPlayer = mm.get("showPlayer").getAsBoolean();
                    if (mm.has("showWidget")) mainMenuShowWidget = mm.get("showWidget").getAsBoolean();
                    if (mm.has("showPrompt")) mainMenuShowPrompt = mm.get("showPrompt").getAsBoolean();
                    syncMainMenuModule();
                }
                if (root.has("modules") && root.get("modules").isJsonObject()) {
                    JsonObject mods = root.getAsJsonObject("modules");
                    for (Module m : ModuleManager.modules()) {
                        if (!mods.has(m.id) || !mods.get(m.id).isJsonObject()) continue;
                        JsonObject mo = mods.getAsJsonObject(m.id);
                        if (mo.has("enabled")) m.setEnabled(mo.get("enabled").getAsBoolean());
                        if (mo.has("favorite")) m.favorite = mo.get("favorite").getAsBoolean();
                        if (mo.has("hudPanel")) m.hudPanel = mo.get("hudPanel").getAsBoolean();
                        if (mo.has("offsetX")) m.offsetX = mo.get("offsetX").getAsInt();
                        if (mo.has("offsetY")) m.offsetY = mo.get("offsetY").getAsInt();
                        if (mo.has("scale")) m.scale = Math.max(0.5f, Math.min(2.5f, mo.get("scale").getAsFloat()));
                        if (mo.has("anchor")) {
                            try {
                                m.anchor = Module.Anchor.valueOf(mo.get("anchor").getAsString());
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                        if (mo.has("settings") && mo.get("settings").isJsonObject()) {
                            JsonObject so = mo.getAsJsonObject("settings");
                            for (Map.Entry<String, JsonElement> e : so.entrySet()) {
                                Setting s = m.setting(e.getKey());
                                if (s != null) s.fromJson(e.getValue());
                            }
                        }
                    }
                }
            } finally {
                loading = false;
            }
            save();
            flushImmediate();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
