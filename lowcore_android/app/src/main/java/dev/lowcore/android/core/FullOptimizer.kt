package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

object FullOptimizer {
    private data class OptModSpec(
        val slug: String,
        val name: String,
        val loaders: Set<String>,
        val modIds: List<String>,
        val conflictsWith: List<String> = emptyList(),
        val desktopOnly: Boolean = false
    )

    private val CATALOG = listOf(
        OptModSpec("fabric-api", "Fabric API", setOf("fabric"), listOf("fabric-api", "fabric")),
        OptModSpec("qsl", "Quilted Fabric API", setOf("quilt"), listOf("quilted_fabric_api", "qsl")),
        OptModSpec("sodium", "Sodium", setOf("fabric", "quilt", "neoforge"), listOf("sodium"), listOf("embeddium", "optifine")),
        OptModSpec("sodium-extra", "Sodium Extra", setOf("fabric", "quilt", "neoforge"), listOf("sodium-extra", "sodium_extra")),
        OptModSpec("reeses-sodium-options", "Reese's Sodium Options", setOf("fabric", "quilt", "neoforge"), listOf("reeses-sodium-options")),
        OptModSpec("indium", "Indium", setOf("fabric", "quilt"), listOf("indium")),
        OptModSpec("immediatelyfast", "ImmediatelyFast", setOf("fabric", "quilt", "neoforge"), listOf("immediatelyfast"), desktopOnly = true),
        OptModSpec("entityculling", "Entity Culling", setOf("fabric", "quilt", "neoforge"), listOf("entityculling", "entity-culling")),
        OptModSpec("moreculling", "More Culling", setOf("fabric", "quilt", "neoforge"), listOf("moreculling", "more-culling")),
        OptModSpec("enhanced-block-entities", "Enhanced Block Entities", setOf("fabric", "quilt"), listOf("enhancedblockentities"), desktopOnly = true),
        OptModSpec("dynamic-fps", "Dynamic FPS", setOf("fabric", "quilt", "neoforge"), listOf("dynamicfps", "dynamic-fps")),
        OptModSpec("lithium", "Lithium", setOf("fabric", "quilt", "neoforge"), listOf("lithium"), listOf("radium")),
        OptModSpec("c2me-fabric", "C2ME (Concurrent Chunks)", setOf("fabric", "quilt"), listOf("c2me", "c2me-fabric"), desktopOnly = true),
        OptModSpec("noisium", "Noisium", setOf("fabric", "quilt", "neoforge"), listOf("noisium")),
        OptModSpec("scalablelux", "ScalableLux", setOf("fabric", "quilt", "neoforge"), listOf("scalablelux"), listOf("starlight")),
        OptModSpec("threadtweak", "ThreadTweak", setOf("fabric", "quilt", "neoforge"), listOf("threadtweak", "smoothboot")),
        OptModSpec("vmp-fabric", "Very Many Players (VMP)", setOf("fabric", "quilt"), listOf("vmp", "vmp-fabric")),
        OptModSpec("ferrite-core", "FerriteCore", setOf("fabric", "quilt", "neoforge"), listOf("ferritecore", "ferrite-core")),
        OptModSpec("modernfix", "ModernFix", setOf("fabric", "quilt", "neoforge"), listOf("modernfix")),
        OptModSpec("memoryleakfix", "Memory Leak Fix", setOf("fabric", "quilt"), listOf("memoryleakfix")),
        OptModSpec("fastload", "Fastload", setOf("fabric", "quilt"), listOf("fastload")),
        OptModSpec("fastquit", "FastQuit", setOf("fabric", "quilt"), listOf("fastquit")),
        OptModSpec("badoptimizations", "BadOptimizations", setOf("fabric", "quilt", "neoforge"), listOf("badoptimizations")),
        OptModSpec("krypton", "Krypton", setOf("fabric", "quilt"), listOf("krypton")),
        OptModSpec("clumps", "Clumps", setOf("fabric", "quilt", "neoforge"), listOf("clumps")),
        OptModSpec("particle-core", "Particle Core", setOf("fabric", "quilt", "neoforge"), listOf("particle_core", "particle-core")),
        OptModSpec("let-me-despawn", "Let Me Despawn", setOf("fabric", "quilt", "neoforge"), listOf("letmedespawn", "let-me-despawn")),
        OptModSpec("debugify", "Debugify", setOf("fabric", "quilt"), listOf("debugify")),
        OptModSpec("language-reload", "Language Reload", setOf("fabric", "quilt"), listOf("languagereload", "language-reload")),
        OptModSpec("rrls", "Remove Reloading Screen", setOf("fabric", "quilt", "neoforge"), listOf("rrls"), desktopOnly = true),
        OptModSpec("modmenu", "Mod Menu", setOf("fabric", "quilt"), listOf("modmenu"))
    )

    private val gson = Gson()

    private fun norm(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    fun scanInstalledModTokens(modsDir: File): Set<String> {
        val tokens = mutableSetOf<String>()
        if (!modsDir.isDirectory) return tokens
        val files = modsDir.listFiles() ?: return tokens
        for (f in files) {
            val low = f.name.lowercase()
            if (!low.endsWith(".jar") && !low.endsWith(".jar.disabled")) continue
            val stem = f.name.substringBeforeLast(".jar")
                .replace(Regex("[-_+]+(?:mc)?[vr]?\\d+.*$", RegexOption.IGNORE_CASE), "")
            if (stem.isNotBlank()) tokens.add(norm(stem))
            runCatching {
                ZipFile(f).use { zf ->
                    val entry = zf.getEntry("fabric.mod.json") ?: return@use
                    val meta = gson.fromJson(zf.getInputStream(entry).reader().readText(), JsonObject::class.java)
                    meta.get("id")?.asString?.let { tokens.add(norm(it)) }
                    meta.get("name")?.asString?.let { tokens.add(norm(it)) }
                    meta.getAsJsonArray("provides")?.forEach { el ->
                        if (el.isJsonPrimitive) tokens.add(norm(el.asString))
                    }
                }
            }
        }
        return tokens
    }

    suspend fun applyFullOptimization(
        store: ConfigStore,
        instanceDir: File,
        mcVersion: String,
        loader: String,
        mobileSafe: Boolean = true,
        onProgress: (String, Int, Int) -> Unit = { _, _, _ -> },
        onLog: (String) -> Unit = {}
    ): FullOptSummary = withContext(Dispatchers.IO) {
        val loaderKey = if (loader.equals("vanilla", ignoreCase = true)) "fabric" else loader.lowercase()
        val modsDir = File(instanceDir, "mods").apply { mkdirs() }
        val cacheDir = File(store.cachedModsDir, "${mcVersion}_$loaderKey").apply { mkdirs() }

        val installedTokens = scanInstalledModTokens(modsDir).toMutableSet()
        val specs = CATALOG.filter { spec ->
            loaderKey in spec.loaders && (!mobileSafe || !spec.desktopOnly)
        }
        if (mobileSafe) {
            onLog("[OPT] Mobile-GPU safe mode active: skipping desktop-GL-heavy mods (ImmediatelyFast, EBE, C2ME, RRLS).")
        }

        val newlyAdded = mutableListOf<String>()
        val depsAdded = mutableListOf<String>()
        val alreadyPresent = mutableListOf<String>()
        val skippedUnavailable = mutableListOf<String>()
        val skippedConflicts = mutableListOf<String>()
        val downloadedSet = mutableSetOf<String>()

        specs.forEachIndexed { idx, spec ->
            onProgress("Optimizing ${spec.name} (${idx + 1}/${specs.size})...", idx, specs.size)
            val conflict = spec.conflictsWith.firstOrNull { norm(it) in installedTokens }
            if (conflict != null) {
                skippedConflicts.add("${spec.name} (covered by $conflict)")
                return@forEachIndexed
            }

            val keys = (listOf(spec.slug, spec.name) + spec.modIds).map { norm(it) }
            if (keys.any { it in installedTokens }) {
                alreadyPresent.add(spec.name)
                onLog("[OPT] Kept existing: ${spec.name}")
                return@forEachIndexed
            }

            runCatching {
                val files = ModrinthService.downloadWithDependencies(
                    projectId = spec.slug,
                    mcVersion = mcVersion,
                    loader = loaderKey,
                    targetDir = cacheDir,
                    downloadedSet = downloadedSet,
                    onProgress = { msg -> onLog("[OPT] $msg") }
                )
                for (fn in files) {
                    val src = File(cacheDir, fn)
                    val dst = File(modsDir, fn)
                    if (src.isFile && !dst.exists()) {
                        src.copyTo(dst, overwrite = false)
                    }
                }
                if (files.isNotEmpty()) {
                    newlyAdded.add(spec.name)
                    if (files.size > 1) depsAdded.addAll(files.drop(1))
                    installedTokens.addAll(keys)
                    onLog("[OPT] + Installed ${spec.name} (${files.first()})")
                } else {
                    skippedUnavailable.add(spec.name)
                }
            }.onFailure {
                skippedUnavailable.add(spec.name)
            }
        }

        val tuned = OptimizationEngine.applyInstancePerfConfigs(instanceDir)
        if (tuned.isNotEmpty()) {
            onLog("[OPT] Auto-tuned FPS configs: ${tuned.joinToString(", ")}")
        }
        onProgress("Full Optimization complete for MC $mcVersion!", specs.size, specs.size)

        FullOptSummary(
            newlyAdded = newlyAdded,
            dependenciesAdded = depsAdded,
            alreadyPresent = alreadyPresent,
            skippedUnavailable = skippedUnavailable,
            skippedConflicts = skippedConflicts,
            tunedConfigs = tuned
        )
    }
}
