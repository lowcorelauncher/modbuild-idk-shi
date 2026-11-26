package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

object AuthService {
    private const val MS_CLIENT_ID = "00000000402b5328"
    private const val DEVICE_CODE_URL = "https://login.live.com/oauth20_connect.srf"
    private const val TOKEN_URL = "https://login.live.com/oauth20_token.srf"
    private const val XBL_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate"
    private const val XSTS_AUTH_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
    private const val MC_AUTH_URL = "https://api.minecraftservices.com/authentication/login_with_xbox"
    private const val MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val XSTS_ERRORS = mapOf(
        2148916227L to "This Xbox account has been banned from Xbox Live.",
        2148916229L to "Restricted by Xbox parental controls. Ask the family organizer to allow online play.",
        2148916233L to "No Xbox profile yet. Sign in once at xbox.com to create one, then try again.",
        2148916234L to "This Xbox account must accept the Xbox Terms of Service first.",
        2148916235L to "Xbox Live is not available in your country/region.",
        2148916236L to "Adult verification required on Xbox before signing in.",
        2148916237L to "Adult verification required on Xbox before signing in.",
        2148916238L to "Child account: an adult must add it to a Microsoft Family before online play."
    )

    fun createOfflineAccount(rawUsername: String): Account {
        val username = rawUsername.trim().take(16).ifBlank { "Player" }
        val md5 = MessageDigest.getInstance("MD5")
            .digest("OfflinePlayer:$username".toByteArray(Charsets.UTF_8))
        md5[6] = ((md5[6].toInt() and 0x0F) or 0x30).toByte()
        md5[8] = ((md5[8].toInt() and 0x3F) or 0x80).toByte()
        val msb = md5.slice(0..7).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val lsb = md5.slice(8..15).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val uuidStr = UUID(msb, lsb).toString()
        return Account(
            id = uuidStr,
            name = username,
            type = "offline",
            accessToken = "0",
            refreshToken = ""
        )
    }

    suspend fun startDeviceCodeFlow(): DeviceCodeSession = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", MS_CLIENT_ID)
            .add("scope", "service::user.auth.xboxlive.com::MBI_SSL")
            .add("response_type", "device_code")
            .build()
        val req = Request.Builder().url(DEVICE_CODE_URL).post(body).build()
        http.newCall(req).execute().use { res ->
            val txt = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw IllegalStateException("Microsoft device login error (${res.code}): $txt")
            }
            val obj = gson.fromJson(txt, JsonObject::class.java)
            DeviceCodeSession(
                deviceCode = obj.get("device_code").asString,
                userCode = obj.get("user_code").asString,
                verificationUri = obj.get("verification_uri")?.asString
                    ?: "https://www.microsoft.com/link",
                interval = obj.get("interval")?.asInt ?: 5,
                expiresIn = obj.get("expires_in")?.asInt ?: 900
            )
        }
    }

    suspend fun pollForLogin(
        session: DeviceCodeSession,
        onStatus: (String) -> Unit
    ): Account = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + session.expiresIn * 1000L
        var intervalSec = maxOf(session.interval, 5)

        while (System.currentTimeMillis() < deadline) {
            delay(intervalSec * 1000L)
            val body = FormBody.Builder()
                .add("client_id", MS_CLIENT_ID)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("device_code", session.deviceCode)
                .build()
            val req = Request.Builder().url(TOKEN_URL).post(body).build()
            val txt = http.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (res.code >= 500) return@use null
                raw
            } ?: continue

            val data = gson.fromJson(txt, JsonObject::class.java)
            if (data.has("access_token")) {
                val msToken = data.get("access_token").asString
                val refreshToken = data.get("refresh_token")?.asString ?: ""
                onStatus("Microsoft token acquired. Authenticating with Xbox Live...")
                return@withContext completeMcLogin(msToken, refreshToken, onStatus)
            }

            when (val err = data.get("error")?.asString ?: "") {
                "authorization_pending" -> continue
                "slow_down" -> intervalSec += 5
                "expired_token", "access_denied" ->
                    throw IllegalStateException("Sign-in cancelled or expired ($err).")
                else ->
                    throw IllegalStateException(data.get("error_description")?.asString ?: "OAuth error: $err")
            }
        }
        throw IllegalStateException("Device authentication timed out.")
    }

    suspend fun refreshMicrosoftToken(refreshToken: String): Account = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", MS_CLIENT_ID)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", "service::user.auth.xboxlive.com::MBI_SSL")
            .build()
        val req = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(req).execute().use { res ->
            val txt = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw IllegalStateException("Microsoft token refresh failed (${res.code}).")
            }
            val data = gson.fromJson(txt, JsonObject::class.java)
            val newToken = data.get("access_token").asString
            val newRefresh = data.get("refresh_token")?.asString ?: refreshToken
            completeMcLogin(newToken, newRefresh) {}
        }
    }

    private fun completeMcLogin(
        msToken: String,
        refreshToken: String,
        onStatus: (String) -> Unit
    ): Account {
        // 1. Xbox Live token
        val ticket = if (msToken.startsWith("t=")) msToken else "t=$msToken"
        var xblPayload = gson.toJson(
            mapOf(
                "Properties" to mapOf(
                    "AuthMethod" to "RPS",
                    "SiteName" to "user.auth.xboxlive.com",
                    "RpsTicket" to ticket
                ),
                "RelyingParty" to "http://auth.xboxlive.com",
                "TokenType" to "JWT"
            )
        )
        var xblResText = postJsonAllow401(XBL_AUTH_URL, xblPayload)
        if (xblResText == null) {
            xblPayload = gson.toJson(
                mapOf(
                    "Properties" to mapOf(
                        "AuthMethod" to "RPS",
                        "SiteName" to "user.auth.xboxlive.com",
                        "RpsTicket" to msToken
                    ),
                    "RelyingParty" to "http://auth.xboxlive.com",
                    "TokenType" to "JWT"
                )
            )
            xblResText = postJsonStrict(XBL_AUTH_URL, xblPayload)
        }
        val xblJson = gson.fromJson(xblResText, JsonObject::class.java)
        val xblToken = xblJson.get("Token").asString
        val userHash = xblJson.getAsJsonObject("DisplayClaims")
            .getAsJsonArray("xui")[0].asJsonObject.get("uhs").asString

        // 2. XSTS token
        onStatus("Requesting XSTS authorization...")
        val xstsPayload = gson.toJson(
            mapOf(
                "Properties" to mapOf("SandboxId" to "RETAIL", "UserTokens" to listOf(xblToken)),
                "RelyingParty" to "rp://api.minecraftservices.com/",
                "TokenType" to "JWT"
            )
        )
        val xstsReq = Request.Builder()
            .url(XSTS_AUTH_URL)
            .header("Accept", "application/json")
            .post(xstsPayload.toRequestBody(JSON_MEDIA))
            .build()
        val xstsToken = http.newCall(xstsReq).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (res.code == 401) {
                val xerr = runCatching { gson.fromJson(raw, JsonObject::class.java).get("XErr").asLong }
                    .getOrDefault(0L)
                XSTS_ERRORS[xerr]?.let { throw IllegalStateException(it) }
            }
            if (!res.isSuccessful) throw IllegalStateException("XSTS error (${res.code})")
            gson.fromJson(raw, JsonObject::class.java).get("Token").asString
        }

        // 3. Minecraft Services token
        onStatus("Logging into Minecraft Services...")
        val mcPayload = gson.toJson(mapOf("identityToken" to "XBL3.0 x=$userHash;$xstsToken"))
        val mcReq = Request.Builder()
            .url(MC_AUTH_URL)
            .header("Accept", "application/json")
            .post(mcPayload.toRequestBody(JSON_MEDIA))
            .build()
        val mcToken = http.newCall(mcReq).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (res.code == 403) throw IllegalStateException("Minecraft services rejected this sign-in (403).")
            if (!res.isSuccessful) throw IllegalStateException("Minecraft auth failed (${res.code})")
            gson.fromJson(raw, JsonObject::class.java).get("access_token").asString
        }

        // 4. Minecraft Profile
        onStatus("Fetching Minecraft Java profile...")
        val profReq = Request.Builder()
            .url(MC_PROFILE_URL)
            .header("Authorization", "Bearer $mcToken")
            .get()
            .build()
        return http.newCall(profReq).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (res.code == 404) {
                throw IllegalStateException("This Microsoft account does not own Minecraft: Java Edition.")
            }
            if (!res.isSuccessful) throw IllegalStateException("Failed to read Minecraft profile (${res.code})")
            val prof = gson.fromJson(raw, JsonObject::class.java)
            val rawId = (prof.get("id")?.asString ?: "").replace("-", "").trim()
            val formattedUuid = if (rawId.length == 32) {
                "${rawId.substring(0, 8)}-${rawId.substring(8, 12)}-${rawId.substring(12, 16)}-${rawId.substring(16, 20)}-${rawId.substring(20)}"
            } else rawId
            Account(
                id = formattedUuid,
                name = prof.get("name")?.asString ?: "Player",
                type = "ms",
                accessToken = mcToken,
                refreshToken = refreshToken
            )
        }
    }

    private fun postJsonAllow401(url: String, json: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(json.toRequestBody(JSON_MEDIA))
            .build()
        return http.newCall(req).execute().use { res ->
            if (res.code == 401) return@use null
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code} at $url")
            res.body?.string().orEmpty()
        }
    }

    private fun postJsonStrict(url: String, json: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(json.toRequestBody(JSON_MEDIA))
            .build()
        return http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code} at $url")
            res.body?.string().orEmpty()
        }
    }
}
