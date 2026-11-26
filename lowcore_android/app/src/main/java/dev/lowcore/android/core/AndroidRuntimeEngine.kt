package dev.lowcore.android.core

import android.content.Context
import android.net.Uri
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import java.util.zip.ZipInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

interface NativeLogListener {
    fun onLogLine(line: String)
}

object AndroidRuntimeEngine {
    init {
        runCatching { System.loadLibrary("lowcore_runtime") }
    }

    @JvmStatic
    external fun nativeSetEnv(key: String, value: String)

    @JvmStatic
    external fun nativeChdir(path: String): Boolean

    @JvmStatic
    external fun nativeBindSurface(surface: Surface?, width: Int, height: Int)

    @JvmStatic
    external fun nativeGetWindowPtr(): Long

    @JvmStatic
    external fun nativeStartLogCapture(listener: NativeLogListener)

    @JvmStatic
    external fun nativeLaunchJvm(
        libJvmPath: String,
        mainClass: String,
        jvmArgs: Array<String>,
        gameArgs: Array<String>
    ): Int

    // Exact byte-for-byte LauncherGuard HMAC key shared with LowCore desktop launcher & lowcore.jar
    private val GUARD_A = byteArrayOf(
        0xd0.toByte(), 0x09, 0xc3.toByte(), 0x1a, 0x81.toByte(), 0x57, 0x80.toByte(), 0xbf.toByte(),
        0xf5.toByte(), 0xea.toByte(), 0x69, 0xc3.toByte(), 0x22, 0x15, 0x5c, 0xa1.toByte(),
        0x8b.toByte(), 0xc7.toByte(), 0x27, 0x84.toByte(), 0xfc.toByte(), 0xc2.toByte(), 0xd1.toByte(), 0x19,
        0x69, 0xe7.toByte(), 0x0d, 0x6a, 0xc0.toByte(), 0x8d.toByte(), 0x05, 0x11
    )
    private val GUARD_B = byteArrayOf(
        0xd5.toByte(), 0x2d, 0x6e, 0x71, 0x0e, 0x3e, 0x89.toByte(), 0x16,
        0x2f, 0xa8.toByte(), 0x76, 0x2c, 0xfd.toByte(), 0xec.toByte(), 0x5f, 0xe1.toByte(),
        0x59, 0x4b, 0x20, 0x87.toByte(), 0xdd.toByte(), 0xba.toByte(), 0xd5.toByte(), 0xa3.toByte(),
        0x92.toByte(), 0x00, 0x38, 0xba.toByte(), 0xbb.toByte(), 0x86.toByte(), 0x4a, 0x5a
    )

    data class LaunchHandshake(
        val env: Map<String, String>,
        val jvmProps: List<String>
    )

    fun buildLaunchHandshake(isPremium: Boolean, username: String): LaunchHandshake {
        val key = ByteArray(GUARD_A.size) { i -> (GUARD_A[i].toInt() xor GUARD_B[i].toInt()).toByte() }
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val tier = if (isPremium) "1" else "0"
        val uname = username.trim().take(64).ifBlank { "Player" }
        val payload = "$ts:$nonce:$tier:$uname"

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val sig = mac.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        val env = linkedMapOf(
            "LOWCORE_LAUNCH_TS" to ts,
            "LOWCORE_LAUNCH_NONCE" to nonce,
            "LOWCORE_LAUNCH_SIG" to sig,
            "LOWCORE_LAUNCH_TIER" to tier,
            "LOWCORE_LAUNCH_USER" to uname
        )
        val props = mutableListOf(
            "-Dlowcore.launch.ts=$ts",
            "-Dlowcore.launch.nonce=$nonce",
            "-Dlowcore.launch.sig=$sig",
            "-Dlowcore.launch.tier=$tier",
            "-Dlowcore.launch.user=$uname"
        )
        if (LicenseManager.FIREBASE_PROJECT_ID.isNotBlank()) {
            env["LOWCORE_PRESENCE_FIREBASE"] = LicenseManager.FIREBASE_PROJECT_ID
            props.add("-Dlowcore.presence.firebase=${LicenseManager.FIREBASE_PROJECT_ID}")
        }
        if (LicenseManager.PRESENCE_API_URL.isNotBlank()) {
            env["LOWCORE_PRESENCE_URL"] = LicenseManager.PRESENCE_API_URL
            props.add("-Dlowcore.presence.url=${LicenseManager.PRESENCE_API_URL}")
        }
        return LaunchHandshake(env, props)
    }

    fun listInstalledRuntimes(store: ConfigStore): List<RuntimeInfo> {
        val dirs = store.runtimesDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val libJvm = findLibJvm(dir)
            val releaseText = runCatching { File(dir, "release").readText() }.getOrDefault("")
            val major = Regex("""JAVA_VERSION="(\d+)""").find(releaseText)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""(?:jre|jdk)[-_]?(\d+)""", RegexOption.IGNORE_CASE).find(dir.name)?.groupValues?.get(1)?.toIntOrNull()
                ?: 21
            RuntimeInfo(
                id = dir.name,
                name = "Android OpenJDK $major (${dir.name})",
                majorVersion = major,
                rootDir = dir.absolutePath,
                libJvmPath = libJvm?.absolutePath ?: "",
                valid = libJvm != null && libJvm.isFile
            )
        }.sortedByDescending { it.majorVersion }
    }

    private fun findLibJvm(root: File): File? {
        val candidates = listOf(
            "lib/server/libjvm.so",
            "lib/aarch64/server/libjvm.so",
            "lib/arm/server/libjvm.so",
            "lib/amd64/server/libjvm.so",
            "jre/lib/aarch64/server/libjvm.so",
            "jre/lib/server/libjvm.so"
        )
        for (rel in candidates) {
            val f = File(root, rel)
            if (f.isFile) return f
        }
        return root.walkTopDown().maxDepth(5).firstOrNull { it.isFile && it.name == "libjvm.so" }
    }

    suspend fun importRuntimeArchive(
        context: Context,
        store: ConfigStore,
        uri: Uri,
        displayName: String,
        onProgress: (String) -> Unit
    ): RuntimeInfo = withContext(Dispatchers.IO) {
        val cleanName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .removeSuffix(".tar.xz").removeSuffix(".zip").ifBlank { "jre21-android" }
        val targetDir = File(store.runtimesDir, cleanName).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val input: InputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open selected runtime archive.")

        onProgress("Extracting $displayName...")
        input.use { raw ->
            val buffered = BufferedInputStream(raw, 65536)
            if (displayName.lowercase().endsWith(".zip")) {
                extractZip(buffered, targetDir)
            } else {
                extractTarXz(buffered, targetDir)
            }
        }

        // Set executable permissions on bin/* and *.so
        targetDir.walkTopDown().forEach { f ->
            if (f.isFile && (f.parentFile?.name == "bin" || f.name.endsWith(".so"))) {
                f.setExecutable(true, false)
            }
        }

        val libJvm = findLibJvm(targetDir)
            ?: throw IllegalStateException("Archive extracted, but libjvm.so was not found inside it.")

        val major = Regex("""(\d{2})""").find(cleanName)?.groupValues?.get(1)?.toIntOrNull() ?: 21
        RuntimeInfo(
            id = targetDir.name,
            name = "Android OpenJDK $major (${targetDir.name})",
            majorVersion = major,
            rootDir = targetDir.absolutePath,
            libJvmPath = libJvm.absolutePath,
            valid = true
        )
    }

    private fun extractTarXz(stream: InputStream, dstDir: File) {
        XZCompressorInputStream(stream).use { xz ->
            TarArchiveInputStream(xz).use { tar ->
                val canonicalRoot = dstDir.canonicalPath + File.separator
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val out = File(dstDir, entry.name)
                    if (!out.canonicalPath.startsWith(canonicalRoot)) continue
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else if (!entry.isSymbolicLink) {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { fos -> tar.copyTo(fos) }
                    }
                }
            }
        }
    }

    private fun extractZip(stream: InputStream, dstDir: File) {
        ZipInputStream(stream).use { zis ->
            val canonicalRoot = dstDir.canonicalPath + File.separator
            while (true) {
                val entry = zis.nextEntry ?: break
                val out = File(dstDir, entry.name)
                if (!out.canonicalPath.startsWith(canonicalRoot)) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { fos -> zis.copyTo(fos) }
                }
                zis.closeEntry()
            }
        }
    }

    fun buildGameArgs(
        plan: ResolvedLaunchPlan,
        account: Account,
        instanceDir: File,
        width: Int,
        height: Int,
        isPremium: Boolean,
        quickPlayServer: String
    ): List<String> {
        val args = mutableListOf(
            "--username", account.name,
            "--version", plan.versionId,
            "--gameDir", instanceDir.absolutePath,
            "--assetsDir", plan.assetsDir.absolutePath,
            "--assetIndex", plan.assetIndexId,
            "--uuid", account.id,
            "--accessToken", if (account.type == "offline") "0" else account.accessToken,
            "--userType", if (account.type == "offline") "legacy" else "msa",
            "--versionType", "LowCore",
            "--width", width.toString(),
            "--height", height.toString()
        )
        if (isPremium && quickPlayServer.isNotBlank()) {
            args.add("--quickPlayMultiplayer")
            args.add(quickPlayServer.trim())
        }
        args.addAll(plan.extraGameArgs)
        return args
    }
}
