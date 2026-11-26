package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object ModrinthService {
    private const val API_BASE = "https://api.modrinth.com/v2"
    private val PACK_LOADERS = setOf("minecraft", "iris", "oculus", "optifine", "canvas", "vanilla", "datapack")
    private val TYPE_RANK = mapOf("release" to 0, "beta" to 1, "alpha" to 2)

    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun newReq(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", Version.USER_AGENT)
        .get()
        .build()

    suspend fun searchContent(
        query: String,
        mcVersion: String? = null,
        loader: String? = null,
        projectType: String = "mod"
    ): List<ModrinthHit> = withContext(Dispatchers.IO) {
        val facets = mutableListOf<List<String>>()
        if (projectType.isNotBlank()) facets.add(listOf("project_type:$projectType"))
        if (!mcVersion.isNullOrBlank()) facets.add(listOf("versions:$mcVersion"))
        if (!loader.isNullOrBlank() && projectType == "mod" && loader.lowercase() != "vanilla") {
            facets.add(listOf("categories:${loader.lowercase()}"))
        }

        val url = "$API_BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("limit", "25")
            .addQueryParameter("index", "relevance")
            .apply {
                if (facets.isNotEmpty()) addQueryParameter("facets", gson.toJson(facets))
            }
            .build()

        runCatching {
            http.newCall(newReq(url.toString())).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val obj = gson.fromJson(res.body?.string().orEmpty(), JsonObject::class.java)
                val hits = obj.getAsJsonArray("hits") ?: JsonArray()
                hits.mapNotNull { el ->
                    val h = el.asJsonObject
                    ModrinthHit(
                        projectId = h.get("project_id")?.asString ?: return@mapNotNull null,
                        slug = h.get("slug")?.asString ?: "",
                        title = h.get("title")?.asString ?: "Unknown",
                        description = h.get("description")?.asString ?: "",
                        author = h.get("author")?.asString ?: "",
                        iconUrl = h.get("icon_url")?.asString ?: "",
                        downloads = h.get("downloads")?.asLong ?: 0L,
                        projectType = h.get("project_type")?.asString ?: projectType
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun getProjectDetail(projectIdOrSlug: String): ModrinthProjectDetail? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(newReq("$API_BASE/project/$projectIdOrSlug")).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val obj = gson.fromJson(res.body?.string().orEmpty(), JsonObject::class.java)
                val slug = obj.get("slug")?.asString ?: projectIdOrSlug
                val ptype = obj.get("project_type")?.asString ?: "mod"
                val section = when (ptype) {
                    "resourcepack" -> "resourcepack"
                    "shader" -> "shader"
                    "modpack" -> "modpack"
                    else -> "mod"
                }
                ModrinthProjectDetail(
                    projectId = obj.get("id")?.asString ?: projectIdOrSlug,
                    slug = slug,
                    title = obj.get("title")?.asString ?: slug,
                    description = obj.get("description")?.asString ?: "",
                    body = obj.get("body")?.asString ?: "",
                    iconUrl = obj.get("icon_url")?.asString ?: "",
                    downloads = obj.get("downloads")?.asLong ?: 0L,
                    webUrl = "https://modrinth.com/$section/$slug"
                )
            }
        }.getOrNull()
    }

    fun fetchVersionsSync(projectIdOrSlug: String, mcVersion: String?, loader: String?): List<JsonObject> {
        val url = "$API_BASE/project/$projectIdOrSlug/version".toHttpUrl().newBuilder()
            .apply {
                if (!mcVersion.isNullOrBlank()) addQueryParameter("game_versions", gson.toJson(listOf(mcVersion)))
                if (!loader.isNullOrBlank()) addQueryParameter("loaders", gson.toJson(listOf(loader.lowercase())))
            }
            .build()
        http.newCall(newReq(url.toString())).execute().use { res ->
            if (!res.isSuccessful) return emptyList()
            val arr = gson.fromJson(res.body?.string().orEmpty(), JsonArray::class.java) ?: JsonArray()
            return arr.map { it.asJsonObject }
        }
    }

    fun getBestVersionSync(projectIdOrSlug: String, mcVersion: String, loader: String): JsonObject {
        val primary = fetchVersionsSync(projectIdOrSlug, mcVersion, loader)
        if (primary.isNotEmpty()) {
            return primary.sortedBy { TYPE_RANK[it.get("version_type")?.asString] ?: 3 }.first()
        }
        val byVer = fetchVersionsSync(projectIdOrSlug, mcVersion, null)
        val packs = byVer.filter { v ->
            val loaders = v.getAsJsonArray("loaders")?.map { it.asString.lowercase() }?.toSet().orEmpty()
            loaders.isNotEmpty() && loaders.all { it in PACK_LOADERS }
        }
        if (packs.isNotEmpty()) {
            return packs.sortedBy { TYPE_RANK[it.get("version_type")?.asString] ?: 3 }.first()
        }
        throw IllegalStateException("No compatible release for $loader $mcVersion on '$projectIdOrSlug'.")
    }

    fun downloadFileVerified(url: String, outFile: File, expectedSha1: String = "") {
        outFile.parentFile?.mkdirs()
        val tmp = File(outFile.parentFile, "${outFile.name}.part")
        val md = MessageDigest.getInstance("SHA-1")
        try {
            http.newCall(newReq(url)).execute().use { res ->
                if (!res.isSuccessful) throw IllegalStateException("Download failed (HTTP ${res.code})")
                val body = res.body ?: throw IllegalStateException("Empty download body")
                body.byteStream().use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(32768)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            md.update(buf, 0, n)
                        }
                    }
                }
            }
            if (expectedSha1.isNotBlank()) {
                val actual = md.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha1, ignoreCase = true)) {
                    throw IllegalStateException("SHA-1 mismatch for ${outFile.name}")
                }
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    suspend fun downloadWithDependencies(
        projectId: String,
        mcVersion: String,
        loader: String,
        targetDir: File,
        downloadedSet: MutableSet<String> = mutableSetOf(),
        onProgress: (String) -> Unit = {}
    ): List<String> = withContext(Dispatchers.IO) {
        if (!downloadedSet.add(projectId)) return@withContext emptyList()
        targetDir.mkdirs()

        val ver = getBestVersionSync(projectId, mcVersion, loader)
        val files = ver.getAsJsonArray("files") ?: JsonArray()
        if (files.size() == 0) {
            throw IllegalStateException("No downloadable files for project '$projectId'.")
        }
        val primary = files.firstOrNull { it.asJsonObject.get("primary")?.asBoolean == true }?.asJsonObject
            ?: files[0].asJsonObject
        val fileUrl = primary.get("url").asString
        val fileName = File(primary.get("filename").asString).name
        val sha1 = primary.getAsJsonObject("hashes")?.get("sha1")?.asString ?: ""
        val outFile = File(targetDir, fileName)

        val installed = mutableListOf(fileName)
        if (!outFile.isFile || outFile.length() == 0L) {
            onProgress("Downloading $fileName...")
            downloadFileVerified(fileUrl, outFile, sha1)
        }

        val deps = ver.getAsJsonArray("dependencies") ?: JsonArray()
        for (el in deps) {
            val dep = el.asJsonObject
            if (dep.get("dependency_type")?.asString != "required") continue
            var depPid = dep.get("project_id")?.asString ?: ""
            val depVid = dep.get("version_id")?.asString ?: ""
            runCatching {
                if (depPid.isBlank() && depVid.isNotBlank()) {
                    http.newCall(newReq("$API_BASE/version/$depVid")).execute().use { r ->
                        if (r.isSuccessful) {
                            depPid = gson.fromJson(r.body?.string().orEmpty(), JsonObject::class.java)
                                .get("project_id")?.asString ?: ""
                        }
                    }
                }
                if (depPid.isNotBlank() && depPid !in downloadedSet) {
                    installed.addAll(
                        downloadWithDependencies(depPid, mcVersion, loader, targetDir, downloadedSet, onProgress)
                    )
                }
            }.onFailure { err ->
                onProgress("Skipped optional/missing dep: ${err.message}")
            }
        }
        installed.distinct()
    }
}
