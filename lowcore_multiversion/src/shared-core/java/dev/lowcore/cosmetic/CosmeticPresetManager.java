package dev.lowcore.cosmetic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lowcore.core.ConfigManager;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

/**
 * Shared skin/cape preset writer that saves directly into the LowCore Launcher Wardrobe
 * (~/.lowcorelauncher/wardrobe/presets/presets.json) so presets saved in-game appear
 * immediately in the launcher Wardrobe with full naming & renaming support.
 */
public final class CosmeticPresetManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private CosmeticPresetManager() {
    }

    public static Path launcherPresetsDir() {
        String home = System.getProperty("user.home", "");
        if (home != null && !home.isBlank()) {
            return Path.of(home, ".lowcorelauncher", "wardrobe", "presets");
        }
        return FabricLoader.getInstance().getConfigDir().resolve("lowcore").resolve("presets");
    }

    public static String sanitizeName(String raw, String fallback) {
        String cleaned = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (cleaned.length() > 40) {
            cleaned = cleaned.substring(0, 40).trim();
        }
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    public static String savePreset(String rawName, boolean includeSkin, boolean includeCape) {
        try {
            File skinSrc = includeSkin ? SkinManager.activeFile() : null;
            File capeSrc = includeCape ? CapeManager.activeFile() : null;
            if (skinSrc == null && capeSrc == null) {
                return "No active custom skin or cape to save";
            }

            Path dir = launcherPresetsDir();
            Files.createDirectories(dir);
            String defaultName = (skinSrc != null && capeSrc != null)
                    ? "Custom Look"
                    : (skinSrc != null ? "Custom Skin" : "Custom Cape");
            String name = sanitizeName(rawName, defaultName);
            long nowSec = System.currentTimeMillis() / 1000L;
            String id = "preset_" + nowSec + "_" + UUID.randomUUID().toString().substring(0, 6);

            String savedSkinFile = "";
            if (skinSrc != null && skinSrc.isFile()) {
                savedSkinFile = id + "_skin.png";
                Files.copy(skinSrc.toPath(), dir.resolve(savedSkinFile), StandardCopyOption.REPLACE_EXISTING);
            }

            String savedCapeFile = "";
            if (capeSrc != null && capeSrc.isFile()) {
                String low = capeSrc.getName().toLowerCase(Locale.ROOT);
                String ext = low.endsWith(".gif") ? ".gif" : ".png";
                savedCapeFile = id + "_cape" + ext;
                Files.copy(capeSrc.toPath(), dir.resolve(savedCapeFile), StandardCopyOption.REPLACE_EXISTING);
            }

            Path manifest = dir.resolve("presets.json");
            JsonArray arr = new JsonArray();
            if (Files.isRegularFile(manifest)) {
                try {
                    String txt = Files.readString(manifest, StandardCharsets.UTF_8);
                    JsonElement parsed = JsonParser.parseString(txt);
                    if (parsed != null && parsed.isJsonArray()) {
                        arr = parsed.getAsJsonArray();
                    }
                } catch (Throwable ignored) {
                    arr = new JsonArray();
                }
            }

            JsonObject entry = new JsonObject();
            entry.addProperty("id", id);
            entry.addProperty("name", name);
            entry.addProperty("skin_file", savedSkinFile);
            entry.addProperty("variant", SkinManager.isSlim() ? "slim" : "classic");
            entry.addProperty("cape_file", savedCapeFile);
            entry.addProperty("cape_enabled", !savedCapeFile.isEmpty());
            entry.addProperty("cape_fit", CapeManager.fitMode());
            entry.addProperty("cape_mirrored", CapeManager.isMirrored());
            entry.addProperty("elytra_sync", ConfigManager.isProElytraSync());
            entry.addProperty("created_at", nowSec);
            entry.addProperty("source", "in_game");
            arr.add(entry);

            Path tmp = dir.resolve("presets.json.tmp");
            Files.writeString(tmp, GSON.toJson(arr), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, manifest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable ignored) {
                Files.move(tmp, manifest, StandardCopyOption.REPLACE_EXISTING);
            }
            return "Saved preset '" + name + "' to Wardrobe!";
        } catch (Throwable t) {
            return "Preset save failed: " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
    }
}
