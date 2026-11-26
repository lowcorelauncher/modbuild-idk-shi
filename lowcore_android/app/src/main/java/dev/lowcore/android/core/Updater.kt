package dev.lowcore.android.core

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

object Updater {
    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun parseVersion(ver: String): List<Int> =
        ver.trim().removePrefix("v").removePrefix("V")
            .split(".")
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    fun isNewer(latest: String, current: String): Boolean {
        val a = parseVersion(latest)
        val b = parseVersion(current)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    suspend fun checkForUpdate(currentVersion: String = Version.APP_VERSION): UpdateInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(Version.UPDATE_MANIFEST_URL)
            .header("User-Agent", Version.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()

        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("GitHub API returned HTTP ${res.code}")
            }
            val data = gson.fromJson(res.body?.string().orEmpty(), JsonObject::class.java)
            val tag = data.get("tag_name")?.asString ?: ""
            val htmlUrl = data.get("html_url")?.asString ?: Version.RELEASES_PAGE_URL
            val body = data.get("body")?.asString ?: ""
            val assets = data.getAsJsonArray("assets") ?: JsonArray()

            var apkUrl = ""
            for (el in assets) {
                val a = el.asJsonObject
                val name = a.get("name")?.asString?.lowercase() ?: ""
                val dl = a.get("browser_download_url")?.asString ?: ""
                if (name.endsWith(".apk") && dl.startsWith("https://")) {
                    apkUrl = dl
                    break
                }
            }

            val notes = body.lines()
                .map { it.trim().removePrefix("- ").removePrefix("* ").removePrefix("• ").replace("**", "") }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .take(16)

            val cleanLatest = tag.removePrefix("v").removePrefix("V")
            UpdateInfo(
                available = apkUrl.isNotBlank() && isNewer(cleanLatest, currentVersion),
                latest = cleanLatest.ifBlank { currentVersion },
                current = currentVersion,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                notes = notes
            )
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        if (info.apkDownloadUrl.isBlank()) {
            throw IllegalStateException("No Android APK attached to release v${info.latest}.")
        }
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "LowCoreClient-v${info.latest}.apk")
        val tmpFile = File(updatesDir, "LowCoreClient-v${info.latest}.apk.part")

        val req = Request.Builder()
            .url(info.apkDownloadUrl)
            .header("User-Agent", Version.USER_AGENT)
            .get()
            .build()

        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("APK download failed (HTTP ${res.code})")
            val body = res.body ?: throw IllegalStateException("Empty APK response")
            val total = body.contentLength()
            var read = 0L
            body.byteStream().use { inp ->
                tmpFile.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            onProgress(((read * 100L) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
        }

        // Verify ZIP/APK header magic (PK\x03\x04)
        val header = ByteArray(4)
        tmpFile.inputStream().use { it.read(header) }
        if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
            tmpFile.delete()
            throw IllegalStateException("Downloaded file is not a valid Android APK.")
        }
        if (!tmpFile.renameTo(apkFile)) {
            tmpFile.copyTo(apkFile, overwrite = true)
            tmpFile.delete()
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        apkFile
    }
}
