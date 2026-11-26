package dev.lowcore.android.core

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File

class ConfigStore(private val context: Context) {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()

    val rootDir: File
        get() = File(context.filesDir, "lowcore").apply { mkdirs() }

    val instancesDir: File
        get() = File(rootDir, "instances").apply { mkdirs() }

    val sharedMcDir: File
        get() = File(rootDir, "minecraft").apply { mkdirs() }

    val runtimesDir: File
        get() = File(rootDir, "runtimes").apply { mkdirs() }

    val cachedModsDir: File
        get() = File(rootDir, "cached_mods").apply { mkdirs() }

    val crashLogFile: File
        get() {
            val ext = context.getExternalFilesDir(null) ?: rootDir
            ext.mkdirs()
            return File(ext, "launcher_crash.log")
        }

    private val configFile: File
        get() = File(rootDir, "config.json")

    fun load(): AppConfig = synchronized(lock) {
        if (!configFile.isFile) return AppConfig()
        return try {
            gson.fromJson(configFile.readText(Charsets.UTF_8), AppConfig::class.java) ?: AppConfig()
        } catch (_: Exception) {
            AppConfig()
        }
    }

    fun save(config: AppConfig) = synchronized(lock) {
        val tmp = File(rootDir, "config.json.tmp")
        tmp.writeText(gson.toJson(config), Charsets.UTF_8)
        if (!tmp.renameTo(configFile)) {
            configFile.writeText(gson.toJson(config), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun update(transform: (AppConfig) -> AppConfig): AppConfig = synchronized(lock) {
        val next = transform(load())
        save(next)
        next
    }
}
