package dev.lowcore.android

import android.app.Application
import dev.lowcore.android.core.ConfigStore
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LowCoreApp : Application() {
    lateinit var configStore: ConfigStore
        private set

    override fun onCreate() {
        super.onCreate()
        configStore = ConfigStore(this)
        installCrashHandler()
    }

    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val entry = "=== LowCore Android Crash ($ts) on thread ${thread.name} ===\n$sw\n"
                configStore.crashLogFile.appendText(entry, Charsets.UTF_8)
            }
            prev?.uncaughtException(thread, throwable)
        }
    }
}
