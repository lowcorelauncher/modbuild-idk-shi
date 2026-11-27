package dev.lowcore.android.core

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

class InstanceManager(private val context: Context, private val store: ConfigStore) {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun getInstanceDir(instanceId: String): File = File(store.instancesDir, instanceId)

    fun listInstances(): List<InstanceInfo> {
        val dirs = store.instancesDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val metaFile = File(dir, "instance.json")
            if (!metaFile.isFile) return@mapNotNull null
            runCatching { gson.fromJson(metaFile.readText(Charsets.UTF_8), InstanceInfo::class.java) }.getOrNull()
        }.sortedWith(compareByDescending<InstanceInfo> { it.lastPlayedAt }.thenBy { it.name.lowercase() })
    }

    fun ensureDefaultInstance(): InstanceInfo {
        val existing = listInstances()
        if (existing.isNotEmpty()) return existing.first()
        return createInstance(name = "LowCore 1.21.4", mcVersion = "1.21.4", loader = "Fabric")
    }

    fun createInstance(name: String, mcVersion: String, loader: String = "Fabric"): InstanceInfo {
        val id = "lc_${UUID.randomUUID().toString().take(8)}"
        val info = InstanceInfo(
            id = id,
            name = name.trim().ifBlank { "LowCore $mcVersion" },
            mcVersion = mcVersion.trim(),
            loader = loader.trim().ifBlank { "Fabric" },
            createdAt = System.currentTimeMillis()
        )
        val dir = getInstanceDir(id).apply { mkdirs() }
        File(dir, "mods").mkdirs()
        File(dir, "resourcepacks").mkdirs()
        File(dir, "shaderpacks").mkdirs()
        saveInstanceMeta(info)
        OptimizationEngine.applyInstancePerfConfigs(dir)
        injectBundledLowCoreMod(info) {}
        return info
    }

    fun saveInstanceMeta(info: InstanceInfo) {
        val dir = getInstanceDir(info.id).apply { mkdirs() }
        val metaFile = File(dir, "instance.json")
        val tmp = File(dir, "instance.json.tmp")
        tmp.writeText(gson.toJson(info), Charsets.UTF_8)
        if (!tmp.renameTo(metaFile)) {
            metaFile.writeText(gson.toJson(info), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun deleteInstance(instanceId: String) {
        val dir = getInstanceDir(instanceId)
        if (dir.exists()) dir.deleteRecursively()
    }

    fun injectBundledLowCoreMod(info: InstanceInfo, onLog: (String) -> Unit): Boolean {
        if (!info.loader.equals("Fabric", ignoreCase = true)) return false
        val modsDir = File(getInstanceDir(info.id), "mods").apply { mkdirs() }

        val assetFiles = runCatching { context.assets.list("bundled")?.toList().orEmpty() }.getOrDefault(emptyList())
        val mcVer = info.mcVersion
        val tokenA = "mc$mcVer-"
        val tokenB = "+mc$mcVer."
        val tokenC = "-$mcVer."

        val matched = assetFiles.firstOrNull { fn ->
            val low = fn.lowercase()
            low.endsWith(".jar") && low.contains("lowcore") &&
                (low.contains(tokenA) || low.contains(tokenB) || low.contains(tokenC))
        }

        if (matched == null) {
            onLog("[CLIENT] No bundled lowcore.jar found in APK assets for MC $mcVer (Fabric).")
            return false
        }

        // Clean stale LowCore jars from other MC versions
        modsDir.listFiles()?.forEach { f ->
            val low = f.name.lowercase()
            if (low.startsWith("lowcore") && low.endsWith(".jar") && f.name != matched) {
                f.delete()
            }
        }

        val target = File(modsDir, matched)
        return runCatching {
            context.assets.open("bundled/$matched").use { inp ->
                target.outputStream().use { out -> inp.copyTo(out) }
            }
            onLog("[CLIENT] Installed bundled LowCore mod: $matched")
            true
        }.getOrElse { e ->
            onLog("[CLIENT] Could not extract bundled mod: ${e.message}")
            false
        }
    }

    fun listInstalledMods(instanceId: String): List<InstalledMod> {
        val modsDir = File(getInstanceDir(instanceId), "mods")
        if (!modsDir.isDirectory) return emptyList()
        val files = modsDir.listFiles() ?: return emptyList()
        return files.mapNotNull { f ->
            val low = f.name.lowercase()
            if (!f.isFile || (!low.endsWith(".jar") && !low.endsWith(".jar.disabled"))) return@mapNotNull null
            val enabled = low.endsWith(".jar")
            var displayName = f.name.substringBeforeLast(".jar")
            var modId = displayName.lowercase()
            var version = ""
            runCatching {
                ZipFile(f).use { zf ->
                    val entry = zf.getEntry("fabric.mod.json") ?: return@use
                    val meta = gson.fromJson(zf.getInputStream(entry).reader().readText(), JsonObject::class.java)
                    meta.get("name")?.asString?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    meta.get("id")?.asString?.takeIf { it.isNotBlank() }?.let { modId = it }
                    meta.get("version")?.asString?.takeIf { it.isNotBlank() }?.let { version = it }
                }
            }
            InstalledMod(
                fileName = f.name,
                displayName = displayName,
                modId = modId,
                version = version,
                enabled = enabled,
                sizeBytes = f.length(),
                isLowCoreBundled = low.startsWith("lowcore")
            )
        }.sortedWith(compareByDescending<InstalledMod> { it.isLowCoreBundled }.thenBy { it.displayName.lowercase() })
    }

    fun toggleMod(instanceId: String, fileName: String): Boolean {
        val modsDir = File(getInstanceDir(instanceId), "mods")
        val src = File(modsDir, fileName)
        if (!src.isFile) return false
        val dst = if (fileName.endsWith(".disabled")) {
            File(modsDir, fileName.removeSuffix(".disabled"))
        } else {
            File(modsDir, "$fileName.disabled")
        }
        return src.renameTo(dst)
    }

    fun deleteMod(instanceId: String, fileName: String): Boolean {
        val modsDir = File(getInstanceDir(instanceId), "mods")
        return File(modsDir, fileName).delete()
    }

    suspend fun installProKit(
        kitId: String,
        onProgress: (String, Int, Int) -> Unit,
        onLog: (String) -> Unit
    ): Pair<InstanceInfo, Int> {
        val (name, mcVer, slugs) = when (kitId) {
            "crystal" -> Triple(
                "Pro Crystal PvP (1.21.4)",
                "1.21.4",
                listOf("fabric-api", "sodium", "ferrite-core", "entityculling", "memoryleakfix", "modmenu")
            )
            "fps" -> Triple(
                "Pro Max FPS Low-End (1.21.1)",
                "1.21.1",
                listOf("fabric-api", "sodium", "ferrite-core", "entityculling", "memoryleakfix", "particle-core", "dynamic-fps")
            )
            else -> Triple(
                "Pro SMP Vanilla+ (1.21.11)",
                "1.21.11",
                listOf("fabric-api", "sodium", "ferrite-core", "entityculling", "memoryleakfix", "modmenu", "zoomify")
            )
        }
        val inst = createInstance(name = name, mcVersion = mcVer, loader = "Fabric")
        val modsDir = File(getInstanceDir(inst.id), "mods")
        val downloadedSet = mutableSetOf<String>()
        var count = 0
        slugs.forEachIndexed { i, slug ->
            onProgress("Installing $slug (${i + 1}/${slugs.size})...", i, slugs.size)
            runCatching {
                val files = ModrinthService.downloadWithDependencies(
                    projectId = slug,
                    mcVersion = mcVer,
                    loader = "fabric",
                    targetDir = modsDir,
                    downloadedSet = downloadedSet,
                    onProgress = { onLog("[PRO KIT] $it") }
                )
                count += files.size
            }.onFailure { onLog("[PRO KIT] Skipped $slug: ${it.message}") }
        }
        saveInstanceMeta(inst.copy(autoOptimized = true))
        onProgress("Pro Kit installed!", slugs.size, slugs.size)
        return inst to count
    }
}
