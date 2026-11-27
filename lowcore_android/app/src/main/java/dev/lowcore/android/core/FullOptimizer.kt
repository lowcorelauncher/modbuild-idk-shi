package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

data class ServerRiskMod(
    val slug: String,
    val name: String,
    val reason: String
)

data class DetectedRiskyMod(
    val instanceId: String,
    val instanceName: String,
    val modName: String,
    val fileName: String,
    val reason: String
)

object FullOptimizer {
    private data class OptModSpec(
        val slug: String,
        val name: String,
        val loaders: Set<String>,
        val modIds: List<String>,
        val conflictsWith: List<String> = emptyList(),
        val desktopOnly: Boolean = false,
        val serverRisk: Boolean = false,
        val riskReason: String = ""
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
        OptModSpec(
            slug = "lithium",
            name = "Lithium",
            loaders = setOf("fabric", "quilt", "neoforge"),
            modIds = listOf("lithium"),
            conflictsWith = listOf("radium"),
            serverRisk = true,
            riskReason = "Modifies physics & collision math (primarily helps singleplayer; some strict PvP anticheats flag physics-altering mods)."
        ),
        OptModSpec("c2me-fabric", "C2ME (Concurrent Chunks)", setOf("fabric", "quilt"), listOf("c2me", "c2me-fabric"), desktopOnly = true),
        OptModSpec("noisium", "Noisium", setOf("fabric", "quilt", "neoforge"), listOf("noisium")),
        OptModSpec("scalablelux", "ScalableLux", setOf("fabric", "quilt", "neoforge"), listOf("scalablelux"), listOf("starlight")),
        OptModSpec("threadtweak", "ThreadTweak", setOf("fabric", "quilt", "neoforge"), listOf("threadtweak", "smoothboot")),
        OptModSpec("vmp-fabric", "Very Many Players (VMP)", setOf("fabric", "quilt"), listOf("vmp", "vmp-fabric")),
        OptModSpec("ferrite-core", "FerriteCore", setOf("fabric", "quilt", "neoforge"), listOf("ferritecore", "ferrite-core")),
        OptModSpec(
            slug = "modernfix",
            name = "ModernFix",
            loaders = setOf("fabric", "quilt", "neoforge"),
            modIds = listOf("modernfix"),
            serverRisk = true,
            riskReason = "Injects deep core game & entity mixins; occasionally flagged by strict server modlists or anticheats."
        ),
        OptModSpec("memoryleakfix", "Memory Leak Fix", setOf("fabric", "quilt"), listOf("memoryleakfix")),
        OptModSpec(
            slug = "fastload",
            name = "Fastload",
            loaders = setOf("fabric", "quilt"),
            modIds = listOf("fastload"),
            serverRisk = true,
            riskReason = "Alters chunk & world join timing; can cause early-join position/packet desync flags on strict servers."
        ),
        OptModSpec("fastquit", "FastQuit", setOf("fabric", "quilt"), listOf("fastquit")),
        OptModSpec(
            slug = "badoptimizations",
            name = "BadOptimizations",
            loaders = setOf("fabric", "quilt", "neoforge"),
            modIds = listOf("badoptimizations", "bad_optimizations"),
            serverRisk = true,
            riskReason = "Modifies client tick & update loops; some competitive servers disallow or flag tick-altering mods."
        ),
        OptModSpec(
            slug = "krypton",
            name = "Krypton",
            loaders = setOf("fabric", "quilt"),
            modIds = listOf("krypton"),
            serverRisk = true,
            riskReason = "Replaces Netty networking & packet flushing; can trigger strict packet-timing anticheats (Grim, Polar, Watchdog)."
        ),
        OptModSpec("clumps", "Clumps", setOf("fabric", "quilt", "neoforge"), listOf("clumps")),
        OptModSpec("particle-core", "Particle Core", setOf("fabric", "quilt", "neoforge"), listOf("particle_core", "particle-core")),
        OptModSpec("let-me-despawn", "Let Me Despawn", setOf("fabric", "quilt", "neoforge"), listOf("letmedespawn", "let-me-despawn")),
        OptModSpec(
            slug = "debugify",
            name = "Debugify",
            loaders = setOf("fabric", "quilt"),
            modIds = listOf("debugify"),
            serverRisk = true,
            riskReason = "Patches vanilla movement, input, and hit-delay bugs — frequently flagged by anticheats or disallowed on multiplayer servers."
        ),
        OptModSpec("language-reload", "Language Reload", setOf("fabric", "quilt"), listOf("languagereload", "language-reload")),
        OptModSpec(
            slug = "rrls",
            name = "Remove Reloading Screen",
            loaders = setOf("fabric", "quilt", "neoforge"),
            modIds = listOf("rrls"),
            desktopOnly = true,
            serverRisk = true,
            riskReason = "Lets you move/interact while server resource packs reload; restricted on some multiplayer servers."
        ),
        OptModSpec("modmenu", "Mod Menu", setOf("fabric", "quilt"), listOf("modmenu"))
    )

    private val EXTRA_SERVER_RISK_MODS = mapOf(
        "freecam" to "Lets you detach your camera and look through walls — banned on almost all multiplayer/PvP servers.",
        "tweakeroo" to "Includes automated placement, freecam, and client movement tweaks — banned on many competitive servers.",
        "litematica" to "Easy-place / printer features can trigger anticheats or break server rules on many servers.",
        "xaerosminimap" to "Entity/cave radar on minimaps is disallowed on many PvP & competitive servers (use Fair-Play edition if allowed).",
        "xaerosworldmap" to "World map / radar features are restricted on some competitive servers.",
        "journeymap" to "Entity & cave radar features are disallowed on many multiplayer servers.",
        "inventoryprofilesnext" to "Automated inventory sorting/refilling sends fast click packets that can trigger anticheat bans.",
        "itemscroller" to "Fast crafting/scrolling packet macros can trigger anticheat bans on strict servers.",
        "chesttracker" to "Stores container contents across worlds; disallowed on some competitive servers.",
        "baritone" to "Automated pathfinding/bot mod — strictly banned on virtually all multiplayer servers."
    )

    private val gson = Gson()

    private fun norm(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    fun getCatalogRiskMods(loader: String = "Fabric", mobileSafe: Boolean = true): List<ServerRiskMod> {
        val loaderKey = if (loader.equals("vanilla", ignoreCase = true)) "fabric" else loader.lowercase()
        return CATALOG.filter { spec ->
            spec.serverRisk && loaderKey in spec.loaders && (!mobileSafe || !spec.desktopOnly)
        }.map { spec ->
            ServerRiskMod(
                slug = spec.slug,
                name = spec.name,
                reason = spec.riskReason.ifBlank { "May trigger anticheats or be disallowed on some multiplayer servers." }
            )
        }
    }

    fun getServerRiskWarning(slug: String = "", title: String = ""): String? {
        val tokens = setOf(norm(slug), norm(title)).filter { it.isNotBlank() }.toSet()
        if (tokens.isEmpty()) return null
        for (spec in CATALOG) {
            if (!spec.serverRisk) continue
            val specTokens = (listOf(spec.slug, spec.name) + spec.modIds).map { norm(it) }.toSet()
            if (tokens.any { it in specTokens }) {
                return spec.riskReason.ifBlank { "May trigger anticheats or be disallowed on some multiplayer servers." }
            }
        }
        for ((key, reason) in EXTRA_SERVER_RISK_MODS) {
            if (tokens.any { it.contains(key) }) return reason
        }
        return null
    }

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

    fun scanInstancesForRiskyMods(
        instanceMgr: InstanceManager,
        instances: List<InstanceInfo>
    ): List<DetectedRiskyMod> {
        val riskSpecs = CATALOG.filter { it.serverRisk }
        val results = mutableListOf<DetectedRiskyMod>()
        for (inst in instances) {
            val modsDir = File(instanceMgr.getInstanceDir(inst.id), "mods")
            if (!modsDir.isDirectory) continue
            val files = modsDir.listFiles() ?: continue
            for (f in files) {
                if (!f.isFile || !f.name.lowercase().endsWith(".jar")) continue
                val fileTokens = mutableSetOf<String>()
                val stem = f.name.substringBeforeLast(".jar")
                    .replace(Regex("[-_+]+(?:mc)?[vr]?\\d+.*$", RegexOption.IGNORE_CASE), "")
                if (stem.isNotBlank()) fileTokens.add(norm(stem))
                runCatching {
                    ZipFile(f).use { zf ->
                        val fabricEntry = zf.getEntry("fabric.mod.json")
                        if (fabricEntry != null) {
                            val meta = gson.fromJson(zf.getInputStream(fabricEntry).reader().readText(), JsonObject::class.java)
                            meta.get("id")?.asString?.let { fileTokens.add(norm(it)) }
                            meta.get("name")?.asString?.let { fileTokens.add(norm(it)) }
                            meta.getAsJsonArray("provides")?.forEach { el ->
                                if (el.isJsonPrimitive) fileTokens.add(norm(el.asString))
                            }
                        }
                        val quiltEntry = zf.getEntry("quilt.mod.json")
                        if (quiltEntry != null) {
                            val qm = gson.fromJson(zf.getInputStream(quiltEntry).reader().readText(), JsonObject::class.java)
                            val loaderObj = qm.getAsJsonObject("quilt_loader")
                            loaderObj?.get("id")?.asString?.let { fileTokens.add(norm(it)) }
                            loaderObj?.getAsJsonObject("metadata")?.get("name")?.asString?.let { fileTokens.add(norm(it)) }
                        }
                        val tomlEntry = zf.getEntry("META-INF/mods.toml") ?: zf.getEntry("META-INF/neoforge.mods.toml")
                        if (tomlEntry != null) {
                            val raw = zf.getInputStream(tomlEntry).reader().readText()
                            Regex("""modId\s*=\s*["']([^"']+)["']""").findAll(raw).forEach { m ->
                                fileTokens.add(norm(m.groupValues[1]))
                            }
                        }
                    }
                }
                if (fileTokens.isEmpty()) continue
                val matched = riskSpecs.firstOrNull { spec ->
                    val specTokens = (listOf(spec.slug, spec.name) + spec.modIds + spec.conflictsWith)
                        .map { norm(it) }
                        .filter { it.isNotBlank() }
                        .toSet()
                    fileTokens.any { it in specTokens }
                }
                if (matched != null) {
                    results.add(
                        DetectedRiskyMod(
                            instanceId = inst.id,
                            instanceName = inst.name,
                            modName = matched.name,
                            fileName = f.name,
                            reason = matched.riskReason.ifBlank {
                                "May trigger anticheats or be disallowed on some multiplayer servers."
                            }
                        )
                    )
                }
            }
        }
        return results
    }

    fun removeDetectedRiskyMods(
        instanceMgr: InstanceManager,
        hits: List<DetectedRiskyMod>
    ): Int {
        var removed = 0
        for (hit in hits) {
            val f = File(File(instanceMgr.getInstanceDir(hit.instanceId), "mods"), hit.fileName)
            if (f.isFile && runCatching { f.delete() }.getOrDefault(false)) {
                removed++
            }
        }
        return removed
    }

    suspend fun applyFullOptimization(
        store: ConfigStore,
        instanceDir: File,
        mcVersion: String,
        loader: String,
        mobileSafe: Boolean = true,
        includeRiskyMods: Boolean = false,
        onProgress: (String, Int, Int) -> Unit = { _, _, _ -> },
        onLog: (String) -> Unit = {}
    ): FullOptSummary = withContext(Dispatchers.IO) {
        val loaderKey = if (loader.equals("vanilla", ignoreCase = true)) "fabric" else loader.lowercase()
        val modsDir = File(instanceDir, "mods").apply { mkdirs() }
        val cacheDir = File(store.cachedModsDir, "${mcVersion}_$loaderKey").apply { mkdirs() }

        val installedTokens = scanInstalledModTokens(modsDir).toMutableSet()
        val baseSpecs = CATALOG.filter { spec ->
            loaderKey in spec.loaders && (!mobileSafe || !spec.desktopOnly)
        }
        val specs = if (includeRiskyMods) {
            baseSpecs
        } else {
            val skippedRisk = baseSpecs.filter { it.serverRisk }.map { it.name }
            if (skippedRisk.isNotEmpty()) {
                onLog("[OPT] Safe Multiplayer Mode active — skipped anticheat/server-sensitive mods: ${skippedRisk.joinToString(", ")}")
            }
            baseSpecs.filterNot { it.serverRisk }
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
