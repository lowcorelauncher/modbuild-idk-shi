package dev.lowcore.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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

    private static boolean loading;
    private static boolean dirty;
    private static long lastDirtyAt;

    private ConfigManager() {
    }

    public static boolean isLoading() {
        return loading;
    }

    public static String themeId() {
        return themeId;
    }

    public static void setThemeId(String id) {
        Theme resolved = Theme.byId(id);
        if (resolved.premium && !LauncherGuard.isPremium()) return;
        themeId = resolved.id;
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
        menuScale = scale <= 0.05f ? 0.0f : Math.max(0.75f, Math.min(1.30f, scale));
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

    public static void setCapeConfig(String path, boolean enabled, int fit) {
        capePath = path == null ? "" : path;
        capeEnabled = enabled;
        capeFit = Math.max(0, Math.min(2, fit));
        save();
    }

    public static void load() {
        if (!Files.exists(CONFIG_FILE)) return;
        loading = true;
        try {
            String raw = Files.readString(CONFIG_FILE, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

            if (root.has("theme") && root.get("theme").isJsonPrimitive()) {
                Theme t = Theme.byId(root.get("theme").getAsString());
                themeId = (t.premium && !LauncherGuard.isPremium()) ? "frosted_glass" : t.id;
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
            root.add("cape", cape);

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
                    chroma = root.get("chroma").getAsBoolean();
                }
                if (root.has("customFont") && root.get("customFont").isJsonPrimitive()) {
                    customFont = root.get("customFont").getAsBoolean();
                }
                if (root.has("menuScale") && root.get("menuScale").isJsonPrimitive()) {
                    setMenuScale(root.get("menuScale").getAsFloat());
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
