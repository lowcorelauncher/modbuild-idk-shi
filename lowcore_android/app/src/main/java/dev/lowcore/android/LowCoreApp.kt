package dev.lowcore.android

import android.app.Application
import dev.lowcore.android.core.ConfigStore
import dev.lowcore.android.core.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackgroundTaskState(
    val active: Boolean = false,
    val title: String = "",
    val message: String = "",
    val progress: Int = 0
)

class LowCoreApp : Application() {
    lateinit var configStore: ConfigStore
        private set

    val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _taskState = MutableStateFlow(BackgroundTaskState())
    val taskState: StateFlow<BackgroundTaskState> = _taskState.asStateFlow()

    private val _logs = MutableStateFlow(listOf("[LowCore Android v${dev.lowcore.android.core.Version.APP_VERSION}] Ready."))
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        configStore = ConfigStore(this)
        DownloadForegroundService.ensureChannel(this)
        installCrashHandler()
    }

    fun appendLog(line: String) {
        _logs.update { cur -> (cur + line).takeLast(400) }
    }

    fun runBackgroundTask(
        title: String,
        initialMessage: String,
        onCompleteBanner: ((String) -> Unit)? = null,
        block: suspend (updateProgress: (String, Int) -> Unit) -> String?
    ): Boolean {
        if (_taskState.value.active) return false
        _taskState.value = BackgroundTaskState(
            active = true,
            title = title,
            message = initialMessage,
            progress = 0
        )
        DownloadForegroundService.startOrUpdate(
            context = this,
            title = title,
            message = initialMessage,
            progress = 0,
            indeterminate = true,
            force = true
        )

        activeJob = backgroundScope.launch {
            var finishMsg: String? = null
            var failed = false
            try {
                finishMsg = block { msg, pct ->
                    val clamped = pct.coerceIn(0, 100)
                    _taskState.value = BackgroundTaskState(
                        active = true,
                        title = title,
                        message = msg,
                        progress = clamped
                    )
                    DownloadForegroundService.startOrUpdate(
                        context = this@LowCoreApp,
                        title = title,
                        message = msg,
                        progress = clamped,
                        indeterminate = false
                    )
                }
            } catch (_: CancellationException) {
                finishMsg = "Download cancelled."
                appendLog("[BG] Task cancelled by user.")
            } catch (e: Exception) {
                failed = true
                finishMsg = "Failed: ${e.message}"
                appendLog("[BG ERROR] ${e.message}")
            } finally {
                _taskState.value = BackgroundTaskState(active = false)
                activeJob = null
                DownloadForegroundService.stop(
                    context = this@LowCoreApp,
                    completionTitle = if (failed) "$title Failed" else "$title Complete",
                    completionMessage = finishMsg
                )
                if (!finishMsg.isNullOrBlank()) {
                    onCompleteBanner?.invoke(finishMsg)
                }
            }
        }
        return true
    }

    fun cancelBackgroundTask() {
        activeJob?.cancel()
        activeJob = null
        _taskState.value = BackgroundTaskState(active = false)
        DownloadForegroundService.stop(this)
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
