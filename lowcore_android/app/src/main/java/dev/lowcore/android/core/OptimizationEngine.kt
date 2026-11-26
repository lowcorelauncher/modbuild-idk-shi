package dev.lowcore.android.core

import android.app.ActivityManager
import android.content.Context
import com.google.gson.GsonBuilder
import java.io.File

object OptimizationEngine {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun detectHardware(context: Context): HardwareRecommendation {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalMb = maxOf(1024, (mi.totalMem / (1024L * 1024L)).toInt())
        val availMb = maxOf(512, (mi.availMem / (1024L * 1024L)).toInt())
        val cores = maxOf(1, Runtime.getRuntime().availableProcessors())

        // Android LMK kills background/heavy apps aggressively if JVM exceeds ~45-50% of device RAM.
        val recRam = when {
            totalMb >= 14000 -> 4096
            totalMb >= 10000 -> 3072
            totalMb >= 7000 -> 2560
            totalMb >= 5000 -> 2048
            totalMb >= 3500 -> 1536
            else -> 1024
        }
        val multicore = cores >= 4
        val recCores = if (multicore) maxOf(2, if (cores > 4) cores - 2 else cores) else 1

        return HardwareRecommendation(
            totalRamMb = totalMb,
            availRamMb = availMb,
            cpuCores = cores,
            recommendedRamMb = recRam,
            recommendedCores = recCores,
            multicoreEnabled = multicore
        )
    }

    fun buildJvmArgs(
        context: Context,
        ramMb: Int,
        multicoreEnabled: Boolean,
        cpuCores: Int,
        gcMode: String,
        javaMajor: Int
    ): List<String> {
        val hw = detectHardware(context)
        val maxSafeRam = maxOf(768, (hw.totalRamMb * 0.55f).toInt())
        val finalRam = ramMb.coerceIn(768, maxSafeRam)
        val initRam = minOf(finalRam, if (finalRam >= 2048) 512 else 256)

        val activeCores = when {
            !multicoreEnabled -> 1
            cpuCores > 0 -> cpuCores.coerceIn(1, hw.cpuCores)
            else -> hw.recommendedCores
        }
        val threads = if (multicoreEnabled) maxOf(2, activeCores) else 1
        val concThreads = maxOf(1, threads / 2)
        val jitThreads = if (multicoreEnabled) activeCores.coerceIn(2, 6) else 2
        val fjParallel = if (multicoreEnabled) maxOf(1, activeCores - 1) else 1

        val normGc = gcMode.trim().lowercase()
        val useZgc = normGc == "zgc" || (normGc == "auto" && multicoreEnabled && finalRam >= 3072 && javaMajor >= 21)

        val args = mutableListOf(
            "-Xms${initRam}M",
            "-Xmx${finalRam}M",
            "-XX:+UnlockExperimentalVMOptions",
            "-XX:ActiveProcessorCount=$activeCores",
            "-XX:CICompilerCount=$jitThreads",
            "-XX:+PerfDisableSharedMem"
        )

        if (useZgc) {
            args.add("-XX:+UseZGC")
            if (javaMajor in 21..22) {
                args.add("-XX:+ZGenerational")
            }
            args.add("-XX:ConcGCThreads=$concThreads")
            args.add("-Dlowcore.gc=zgc")
        } else {
            val g1Region = when {
                finalRam <= 2048 -> "4M"
                finalRam <= 4096 -> "8M"
                else -> "16M"
            }
            args.addAll(
                listOf(
                    "-XX:+UseG1GC",
                    "-XX:ParallelGCThreads=$threads",
                    "-XX:ConcGCThreads=$concThreads",
                    "-XX:G1NewSizePercent=25",
                    "-XX:G1MaxNewSizePercent=40",
                    "-XX:G1ReservePercent=15",
                    "-XX:G1HeapRegionSize=$g1Region",
                    "-XX:InitiatingHeapOccupancyPercent=15",
                    "-XX:G1MixedGCLiveThresholdPercent=90",
                    "-XX:MaxTenuringThreshold=1",
                    "-XX:SurvivorRatio=32",
                    "-XX:+UseStringDeduplication",
                    "-XX:MaxGCPauseMillis=20",
                    "-Dlowcore.gc=g1gc"
                )
            )
        }

        if (multicoreEnabled && activeCores >= 2) {
            args.add("-XX:+ParallelRefProcEnabled")
            args.add("-Djava.util.concurrent.ForkJoinPool.common.parallelism=$fjParallel")
        }

        args.addAll(
            listOf(
                "-Dlowcore.multicore=$multicoreEnabled",
                "-Dlowcore.multicore.cores=$activeCores",
                "-Dlowcore.worker.threads=$threads",
                "-Dlowcore.cpu.cores=${hw.cpuCores}",
                "-XX:+DisableExplicitGC",
                "-Dsun.rmi.dgc.server.gcInterval=2147483646",
                "-Dsun.rmi.dgc.client.gcInterval=2147483646",
                "-Djdk.tls.client.protocols=TLSv1.2,TLSv1.3",
                "-Dlog4j2.formatMsgNoLookups=true"
            )
        )
        return args
    }

    fun applyInstancePerfConfigs(instanceDir: File): List<String> {
        val applied = mutableListOf<String>()
        if (!instanceDir.isDirectory) return applied
        val cfgDir = File(instanceDir, "config").apply { mkdirs() }

        fun writeJsonIfMissing(filename: String, payload: Any, label: String) {
            val f = File(cfgDir, filename)
            if (f.exists()) return
            runCatching {
                f.writeText(gson.toJson(payload), Charsets.UTF_8)
                applied.add(label)
            }
        }

        // Sodium mobile-safe high-FPS defaults
        writeJsonIfMissing(
            "sodium-options.json",
            mapOf(
                "quality" to mapOf(
                    "weather_quality" to "FAST",
                    "leaves_quality" to "FAST",
                    "enable_vignette" to false
                ),
                "advanced" to mapOf(
                    "enable_memory_tracing" to false,
                    "use_advanced_staging_buffers" to false,
                    "cpu_render_ahead_limit" to 2
                ),
                "performance" to mapOf(
                    "chunk_builder_threads" to 0,
                    "always_defer_chunk_updates_v2" to true,
                    "animate_only_visible_textures" to true,
                    "use_entity_culling" to true,
                    "use_fog_occlusion" to true,
                    "use_block_face_culling" to true,
                    "use_no_error_g_l_context" to false
                )
            ),
            "Sodium"
        )

        writeJsonIfMissing(
            "entityculling.json",
            mapOf(
                "configVersion" to 7,
                "renderNametagsThroughWalls" to true,
                "tracingDistance" to 96,
                "sleepDelay" to 10,
                "hitboxLimit" to 40,
                "tickCulling" to true,
                "skipMarkerArmorStands" to true,
                "disableF3" to false
            ),
            "EntityCulling"
        )

        val boFile = File(cfgDir, "badoptimizations.txt")
        if (!boFile.exists()) {
            runCatching {
                boFile.writeText(
                    """
                    # LowCore Android auto-tuned BadOptimizations defaults
                    config_version=4
                    enable_lightmap_caching=true
                    enable_sky_color_caching=true
                    enable_toast_optimizations=true
                    enable_debug_renderer_disable_if_not_needed=true
                    enable_entity_renderer_caching=true
                    enable_block_entity_renderer_caching=true
                    enable_remove_redundant_fov_calculations=true
                    """.trimIndent() + "\n",
                    Charsets.UTF_8
                )
                applied.add("BadOptimizations")
            }
        }

        // Starter LowCore mod config (zero HUD bloat on first join, FPS modules enabled)
        val lcDir = File(cfgDir, "lowcore").apply { mkdirs() }
        val lcFile = File(lcDir, "config.json")
        if (!lcFile.exists()) {
            runCatching {
                lcFile.writeText(
                    gson.toJson(
                        mapOf(
                            "customFont" to true,
                            "modules" to mapOf(
                                "fps_booster" to mapOf(
                                    "enabled" to true,
                                    "settings" to mapOf(
                                        "fastMath" to true,
                                        "entityCulling" to true,
                                        "itemCulling" to true,
                                        "blockEntityCulling" to true,
                                        "particleLimit" to true,
                                        "ambientParticleCull" to true
                                    )
                                ),
                                "render_optimizer" to mapOf(
                                    "enabled" to true,
                                    "settings" to mapOf("disableShadows" to true, "signCulling" to true)
                                ),
                                "chunk_optimizer" to mapOf(
                                    "enabled" to true,
                                    "settings" to mapOf(
                                        "behindCamCull" to true,
                                        "wallOcclusion" to false,
                                        "lightmapCache" to true,
                                        "halfRateTextures" to true,
                                        "noShadows" to true,
                                        "lowBiomeBlend" to true
                                    )
                                ),
                                "memory_optimizer" to mapOf("enabled" to true),
                                "multi_core" to mapOf("enabled" to true)
                            )
                        )
                    ),
                    Charsets.UTF_8
                )
                applied.add("LowCore Mod Config")
            }
        }

        val optsFile = File(instanceDir, "options.txt")
        if (!optsFile.exists()) {
            runCatching {
                optsFile.writeText(
                    """
                    biomeBlendRadius:1
                    entityShadows:false
                    enableVsync:false
                    maxFps:120
                    renderDistance:8
                    simulationDistance:6
                    prioritizeChunkUpdates:1
                    mipmapLevels:2
                    particles:1
                    """.trimIndent() + "\n",
                    Charsets.UTF_8
                )
                applied.add("options.txt")
            }
        }

        return applied
    }
}
