package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ResolvedLaunchPlan(
    val versionId: String,
    val mainClass: String,
    val classpath: List<File>,
    val assetIndexId: String,
    val assetsDir: File,
    val clientJar: File,
    val extraGameArgs: List<String>,
    val extraJvmArgs: List<String>
)

object MinecraftDownloader {
    private const val MOJANG_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private const val FABRIC_META = "https://meta.fabricmc.net/v2"
    private const val RESOURCES_BASE = "https://resources.download.minecraft.net"

    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private fun getJson(url: String): JsonObject {
        val req = Request.Builder().url(url).header("User-Agent", Version.USER_AGENT).get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code} fetching $url")
            return gson.fromJson(res.body?.string().orEmpty(), JsonObject::class.java)
        }
    }

    private fun getJsonArray(url: String): JsonArray {
        val req = Request.Builder().url(url).header("User-Agent", Version.USER_AGENT).get().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code} fetching $url")
            return gson.fromJson(res.body?.string().orEmpty(), JsonArray::class.java)
        }
    }

    private fun sha1Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { inp ->
            val buf = ByteArray(32768)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun downloadIfNeeded(url: String, dst: File, expectedSha1: String = "") {
        if (dst.isFile && dst.length() > 0) {
            if (expectedSha1.isBlank() || sha1Hex(dst).equals(expectedSha1, ignoreCase = true)) {
                return
            }
        }
        ModrinthService.downloadFileVerified(url, dst, expectedSha1)
    }

    private fun mavenCoordToPath(coord: String): String {
        val parts = coord.split(":")
        if (parts.size < 3) return ""
        val groupPath = parts[0].replace('.', '/')
        val artifact = parts[1]
        val ver = parts[2]
        val classifier = if (parts.size >= 4) "-${parts[3]}" else ""
        return "$groupPath/$artifact/$ver/$artifact-$ver$classifier.jar"
    }

    private fun isLibraryAllowedOnLinuxArm(lib: JsonObject): Boolean {
        val rules = lib.getAsJsonArray("rules") ?: return true
        var allowed = false
        for (el in rules) {
            val r = el.asJsonObject
            val action = r.get("action")?.asString ?: "allow"
            val os = r.getAsJsonObject("os")
            val matches = if (os == null) {
                true
            } else {
                val name = os.get("name")?.asString ?: ""
                name == "linux"
            }
            if (matches) allowed = (action == "allow")
        }
        return allowed
    }

    suspend fun prepareAndDownload(
        sharedMcDir: File,
        mcVersion: String,
        loader: String,
        onProgress: (String, Int, Int) -> Unit,
        onLog: (String) -> Unit
    ): ResolvedLaunchPlan = withContext(Dispatchers.IO) {
        val versionsDir = File(sharedMcDir, "versions").apply { mkdirs() }
        val libsDir = File(sharedMcDir, "libraries").apply { mkdirs() }
        val assetsDir = File(sharedMcDir, "assets").apply { mkdirs() }

        onProgress("Fetching Mojang version manifest...", 2, 100)
        val verDir = File(versionsDir, mcVersion).apply { mkdirs() }
        val verJsonFile = File(verDir, "$mcVersion.json")
        val vanillaJson: JsonObject = if (verJsonFile.isFile) {
            gson.fromJson(verJsonFile.readText(Charsets.UTF_8), JsonObject::class.java)
        } else {
            val manifest = getJson(MOJANG_MANIFEST)
            val entry = manifest.getAsJsonArray("versions")
                .firstOrNull { it.asJsonObject.get("id")?.asString == mcVersion }?.asJsonObject
                ?: throw IllegalStateException("Minecraft version $mcVersion not found in Mojang manifest.")
            val vj = getJson(entry.get("url").asString)
            verJsonFile.writeText(gson.toJson(vj), Charsets.UTF_8)
            vj
        }

        // Download client JAR
        onProgress("Verifying Minecraft $mcVersion client.jar...", 10, 100)
        val clientDl = vanillaJson.getAsJsonObject("downloads").getAsJsonObject("client")
        val clientJar = File(verDir, "$mcVersion.jar")
        downloadIfNeeded(
            url = clientDl.get("url").asString,
            dst = clientJar,
            expectedSha1 = clientDl.get("sha1")?.asString ?: ""
        )
        onLog("[DL] Minecraft $mcVersion client.jar ready.")

        // Resolve Fabric loader profile if requested
        var versionId = mcVersion
        var mainClass = vanillaJson.get("mainClass")?.asString ?: "net.minecraft.client.main.Main"
        val extraJvmArgs = mutableListOf<String>()
        val extraGameArgs = mutableListOf<String>()
        val classpath = linkedMapOf<String, File>()

        if (loader.equals("Fabric", ignoreCase = true)) {
            onProgress("Resolving Fabric Loader for MC $mcVersion...", 15, 100)
            val loaders = getJsonArray("$FABRIC_META/versions/loader/$mcVersion")
            if (loaders.size() == 0) {
                throw IllegalStateException("No Fabric loader available for Minecraft $mcVersion.")
            }
            val latestLoader = loaders[0].asJsonObject.getAsJsonObject("loader").get("version").asString
            versionId = "fabric-loader-$latestLoader-$mcVersion"
            val fabricDir = File(versionsDir, versionId).apply { mkdirs() }
            val fabricJsonFile = File(fabricDir, "$versionId.json")
            val fabricJson = if (fabricJsonFile.isFile) {
                gson.fromJson(fabricJsonFile.readText(Charsets.UTF_8), JsonObject::class.java)
            } else {
                val fj = getJson("$FABRIC_META/versions/loader/$mcVersion/$latestLoader/profile/json")
                fabricJsonFile.writeText(gson.toJson(fj), Charsets.UTF_8)
                fj
            }
            fabricJson.get("mainClass")?.asString?.let { mainClass = it }
            fabricJson.getAsJsonObject("arguments")?.getAsJsonArray("jvm")?.forEach { el ->
                if (el.isJsonPrimitive) extraJvmArgs.add(el.asString)
            }
            val fabricLibs = fabricJson.getAsJsonArray("libraries") ?: JsonArray()
            fabricLibs.forEachIndexed { idx, el ->
                val lib = el.asJsonObject
                val name = lib.get("name")?.asString ?: return@forEachIndexed
                val baseUrl = (lib.get("url")?.asString ?: "https://maven.fabricmc.net/").trimEnd('/')
                val rel = mavenCoordToPath(name)
                if (rel.isNotBlank()) {
                    val dst = File(libsDir, rel)
                    onProgress("Fabric lib (${idx + 1}/${fabricLibs.size()})...", 18 + (idx * 12 / maxOf(1, fabricLibs.size())), 100)
                    downloadIfNeeded("$baseUrl/$rel", dst)
                    val key = name.split(":").take(2).joinToString(":")
                    classpath[key] = dst
                }
            }
            onLog("[DL] Fabric Loader $latestLoader ready (${fabricLibs.size()} libs).")
        }

        // Download Vanilla Maven libraries
        val vanillaLibs = vanillaJson.getAsJsonArray("libraries") ?: JsonArray()
        vanillaLibs.forEachIndexed { idx, el ->
            val lib = el.asJsonObject
            if (!isLibraryAllowedOnLinuxArm(lib)) return@forEachIndexed
            val artifact = lib.getAsJsonObject("downloads")?.getAsJsonObject("artifact") ?: return@forEachIndexed
            val path = artifact.get("path")?.asString ?: return@forEachIndexed
            val url = artifact.get("url")?.asString ?: return@forEachIndexed
            val sha1 = artifact.get("sha1")?.asString ?: ""
            // Skip desktop x86 LWJGL natives on Android (Android uses ARM64 LWJGL/GLES bridge)
            if (path.contains("natives-windows") || path.contains("natives-macos") || path.contains("natives-linux")) {
                return@forEachIndexed
            }
            val dst = File(libsDir, path)
            val pct = 30 + (idx * 30 / maxOf(1, vanillaLibs.size()))
            if (idx % 6 == 0) onProgress("Downloading libraries (${idx + 1}/${vanillaLibs.size()})...", pct, 100)
            downloadIfNeeded(url, dst, sha1)
            val key = (lib.get("name")?.asString ?: path).split(":").take(2).joinToString(":")
            classpath.putIfAbsent(key, dst)
        }
        classpath["minecraft:client"] = clientJar

        // Download Asset Index + Objects
        val assetIndexObj = vanillaJson.getAsJsonObject("assetIndex")
        val assetId = assetIndexObj.get("id").asString
        val indexesDir = File(assetsDir, "indexes").apply { mkdirs() }
        val objectsDir = File(assetsDir, "objects").apply { mkdirs() }
        val indexFile = File(indexesDir, "$assetId.json")
        downloadIfNeeded(
            url = assetIndexObj.get("url").asString,
            dst = indexFile,
            expectedSha1 = assetIndexObj.get("sha1")?.asString ?: ""
        )
        val indexJson = gson.fromJson(indexFile.readText(Charsets.UTF_8), JsonObject::class.java)
        val objects = indexJson.getAsJsonObject("objects")?.entrySet()?.toList().orEmpty()
        var downloadedAssets = 0
        objects.forEachIndexed { idx, (_, value) ->
            val hash = value.asJsonObject.get("hash").asString
            val prefix = hash.substring(0, 2)
            val dst = File(objectsDir, "$prefix/$hash")
            if (!dst.isFile || dst.length() == 0L) {
                downloadIfNeeded("$RESOURCES_BASE/$prefix/$hash", dst, hash)
                downloadedAssets++
            }
            if (idx % 40 == 0 || idx == objects.lastIndex) {
                val pct = 62 + (idx * 36 / maxOf(1, objects.size))
                onProgress("Verifying game assets (${idx + 1}/${objects.size})...", pct, 100)
            }
        }
        onLog("[DL] Assets verified (${objects.size} total, $downloadedAssets newly downloaded).")
        onProgress("Minecraft $versionId ready!", 100, 100)

        ResolvedLaunchPlan(
            versionId = versionId,
            mainClass = mainClass,
            classpath = classpath.values.toList(),
            assetIndexId = assetId,
            assetsDir = assetsDir,
            clientJar = clientJar,
            extraGameArgs = extraGameArgs,
            extraJvmArgs = extraJvmArgs
        )
    }
}
