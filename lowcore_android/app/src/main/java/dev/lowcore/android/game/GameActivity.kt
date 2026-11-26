package dev.lowcore.android.game

import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.lowcore.android.core.AndroidRuntimeEngine
import dev.lowcore.android.core.NativeLogListener
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class GameActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LIB_JVM = "lib_jvm"
        const val EXTRA_RUNTIME_DIR = "runtime_dir"
        const val EXTRA_MAIN_CLASS = "main_class"
        const val EXTRA_INSTANCE_DIR = "instance_dir"
        const val EXTRA_JVM_ARGS = "jvm_args"
        const val EXTRA_GAME_ARGS = "game_args"
        const val EXTRA_ENV_KEYS = "env_keys"
        const val EXTRA_ENV_VALS = "env_vals"
        const val EXTRA_RENDERER = "renderer"
        const val EXTRA_TOUCH_OPACITY = "touch_opacity"
        const val EXTRA_SHOW_TOUCH = "show_touch"
    }

    private val jvmStarted = AtomicBoolean(false)
    private val liveLogs = mutableStateListOf<String>()
    private var statusMessage by mutableStateOf("Initializing LowCore Android Runtime...")
    private var showLogs by mutableStateOf(false)
    private var selectedHotbar by mutableIntStateOf(1)
    private var touchVisible by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val libJvm = intent.getStringExtra(EXTRA_LIB_JVM).orEmpty()
        val runtimeDir = intent.getStringExtra(EXTRA_RUNTIME_DIR).orEmpty()
        val mainClass = intent.getStringExtra(EXTRA_MAIN_CLASS).orEmpty()
        val instanceDir = intent.getStringExtra(EXTRA_INSTANCE_DIR).orEmpty()
        val jvmArgs = intent.getStringArrayExtra(EXTRA_JVM_ARGS) ?: emptyArray()
        val gameArgs = intent.getStringArrayExtra(EXTRA_GAME_ARGS) ?: emptyArray()
        val envKeys = intent.getStringArrayExtra(EXTRA_ENV_KEYS) ?: emptyArray()
        val envVals = intent.getStringArrayExtra(EXTRA_ENV_VALS) ?: emptyArray()
        val renderer = intent.getStringExtra(EXTRA_RENDERER) ?: "mobileglues"
        val touchOpacity = (intent.getIntExtra(EXTRA_TOUCH_OPACITY, 75) / 100f).coerceIn(0.2f, 1f)
        touchVisible = intent.getBooleanExtra(EXTRA_SHOW_TOUCH, true)

        AndroidRuntimeEngine.nativeStartLogCapture(object : NativeLogListener {
            override fun onLogLine(line: String) {
                runOnUiThread {
                    if (liveLogs.size > 250) liveLogs.removeAt(0)
                    liveLogs.add(line)
                }
            }
        })

        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            // Camera look delta forwarded to native input queue
                            AndroidRuntimeEngine.nativeSetEnv(
                                "LOWCORE_LAST_LOOK",
                                "${dragAmount.x.toInt()},${dragAmount.y.toInt()}"
                            )
                        }
                    }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        SurfaceView(ctx).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) {
                                    AndroidRuntimeEngine.nativeBindSurface(holder.surface, width, height)
                                    if (jvmStarted.compareAndSet(false, true)) {
                                        startJvmThread(
                                            libJvm = libJvm,
                                            runtimeDir = runtimeDir,
                                            mainClass = mainClass,
                                            instanceDir = instanceDir,
                                            jvmArgs = jvmArgs,
                                            gameArgs = gameArgs,
                                            envKeys = envKeys,
                                            envVals = envVals,
                                            renderer = renderer
                                        )
                                    }
                                }

                                override fun surfaceChanged(holder: SurfaceHolder, fmt: Int, w: Int, h: Int) {
                                    AndroidRuntimeEngine.nativeBindSurface(holder.surface, w, h)
                                }

                                override fun surfaceDestroyed(holder: SurfaceHolder) {
                                    AndroidRuntimeEngine.nativeBindSurface(null, 0, 0)
                                }
                            })
                        }
                    }
                )

                // Top Utility Bar (LowCore RShift, RCtrl HUD, F5, Chat, Console, Exit)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .alpha(touchOpacity),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GameKeyPill("ESC") { dispatchKey(KeyEvent.KEYCODE_ESCAPE) }
                    GameKeyPill("RSHIFT", accent = true) { dispatchKey(KeyEvent.KEYCODE_SHIFT_RIGHT) }
                    GameKeyPill("RCTRL") { dispatchKey(KeyEvent.KEYCODE_CTRL_RIGHT) }
                    GameKeyPill("F5") { dispatchKey(KeyEvent.KEYCODE_F5) }
                    GameKeyPill("CHAT") { dispatchKey(KeyEvent.KEYCODE_T) }
                    GameKeyPill(if (touchVisible) "HIDE UI" else "SHOW UI") { touchVisible = !touchVisible }
                    GameKeyPill(if (showLogs) "HIDE LOG" else "LOG") { showLogs = !showLogs }
                    GameKeyPill("QUIT", danger = true) { finish() }
                }

                if (touchVisible) {
                    // Left D-Pad (W / A / S / D + Sprint / Sneak)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 18.dp, bottom = 18.dp)
                            .alpha(touchOpacity),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GamePadButton("SPR") { dispatchKey(KeyEvent.KEYCODE_CTRL_LEFT) }
                            GamePadButton("W") { dispatchKey(KeyEvent.KEYCODE_W) }
                            GamePadButton("INV") { dispatchKey(KeyEvent.KEYCODE_E) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GamePadButton("A") { dispatchKey(KeyEvent.KEYCODE_A) }
                            GamePadButton("S") { dispatchKey(KeyEvent.KEYCODE_S) }
                            GamePadButton("D") { dispatchKey(KeyEvent.KEYCODE_D) }
                        }
                    }

                    // Right Action Cluster (Attack, Use, Jump, Sneak)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 18.dp)
                            .alpha(touchOpacity),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GamePadButton("ATK", accent = true) { dispatchKey(KeyEvent.KEYCODE_BUTTON_L1) }
                            GamePadButton("USE") { dispatchKey(KeyEvent.KEYCODE_BUTTON_R1) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GamePadButton("SNK") { dispatchKey(KeyEvent.KEYCODE_SHIFT_LEFT) }
                            GamePadButton("JMP") { dispatchKey(KeyEvent.KEYCODE_SPACE) }
                        }
                    }

                    // Bottom Center Hotbar 1-9
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .alpha(touchOpacity),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        for (slot in 1..9) {
                            val active = slot == selectedHotbar
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(
                                        if (active) Color(0xCC_E85A52) else Color(0x88_121316),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .border(
                                        1.dp,
                                        if (active) Color.White else Color(0x66_FFFFFF),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable {
                                        selectedHotbar = slot
                                        dispatchKey(KeyEvent.KEYCODE_0 + slot)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$slot", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Live Runtime Status & Log Overlay
                if (showLogs || statusMessage.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 48.dp, start = 12.dp)
                            .widthIn(max = 460.dp)
                            .background(Color(0xCC_121316), RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFF_282A30), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        if (statusMessage.isNotBlank()) {
                            Text(
                                text = statusMessage,
                                color = Color(0xFFE85A52),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (showLogs) {
                            Spacer(Modifier.height(6.dp))
                            LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                                items(liveLogs) { line ->
                                    Text(
                                        text = line,
                                        color = Color(0xFFD5DAE3),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun dispatchKey(keyCode: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun startJvmThread(
        libJvm: String,
        runtimeDir: String,
        mainClass: String,
        instanceDir: String,
        jvmArgs: Array<String>,
        gameArgs: Array<String>,
        envKeys: Array<String>,
        envVals: Array<String>,
        renderer: String
    ) {
        Thread({
            try {
                if (libJvm.isBlank() || !File(libJvm).isFile) {
                    runOnUiThread {
                        statusMessage = "No Android JRE 21 runtime installed. Go to Settings -> Java Runtime Manager to import jre21-arm64.tar.xz."
                        showLogs = true
                    }
                    return@Thread
                }

                AndroidRuntimeEngine.nativeSetEnv("JAVA_HOME", runtimeDir)
                AndroidRuntimeEngine.nativeSetEnv("LOWCORE_RENDERER", renderer)
                AndroidRuntimeEngine.nativeSetEnv("LIBGL_ES", "3")
                AndroidRuntimeEngine.nativeSetEnv("MESA_GL_VERSION_OVERRIDE", "4.6")
                for (i in envKeys.indices) {
                    if (i < envVals.size) {
                        AndroidRuntimeEngine.nativeSetEnv(envKeys[i], envVals[i])
                    }
                }
                AndroidRuntimeEngine.nativeChdir(instanceDir)

                runOnUiThread { statusMessage = "Booting Minecraft Java ($renderer)..." }
                val rc = AndroidRuntimeEngine.nativeLaunchJvm(libJvm, mainClass, jvmArgs, gameArgs)
                runOnUiThread {
                    statusMessage = if (rc == 0) "Minecraft exited cleanly (0)." else "Minecraft exited with code $rc (tap LOG for details)."
                    showLogs = true
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    statusMessage = "Runtime error: ${e.message}"
                    showLogs = true
                }
            }
        }, "LowCore-JVM-Main").start()
    }

    private fun hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                )
        }
    }
}

@Composable
private fun GameKeyPill(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        danger -> Color(0xCC_B91C1C)
        accent -> Color(0xCC_E85A52)
        else -> Color(0x99_1A1B20)
    }
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(6.dp))
            .border(1.dp, Color(0x55_FFFFFF), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GamePadButton(
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .background(
                if (accent) Color(0xBB_E85A52) else Color(0x88_1A1B20),
                RoundedCornerShape(12.dp)
            )
            .border(1.dp, Color(0x66_FFFFFF), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
