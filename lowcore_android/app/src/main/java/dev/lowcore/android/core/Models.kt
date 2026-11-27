package dev.lowcore.android.core

data class Account(
    val id: String,
    val name: String,
    val type: String = "offline", // "offline" | "ms"
    val accessToken: String = "0",
    val refreshToken: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

data class InstanceInfo(
    val id: String,
    val name: String,
    val mcVersion: String = "1.21.4",
    val loader: String = "Fabric",
    val loaderVersion: String = "",
    val autoOptimized: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val playTimeSeconds: Long = 0L
)

data class AppConfig(
    val accounts: List<Account> = emptyList(),
    val activeAccountId: String = "",
    val activeInstanceId: String = "",
    val ramMb: Int = 2048,
    val autoRam: Boolean = true,
    val multicoreEnabled: Boolean = true,
    val cpuCores: Int = 0,
    val gcMode: String = "auto", // "auto" | "g1gc" | "zgc"
    val renderer: String = "mobileglues", // "mobileglues" | "gl4es" | "zink"
    val resolutionScale: Int = 80, // 50..100 %
    val touchOpacity: Int = 75, // 20..100 %
    val touchScale: Int = 100, // 70..140 %
    val showTouchControls: Boolean = true,
    val mobileSafeAutoOpt: Boolean = true,
    val themeName: String = "Dark Mode",
    val language: String = "English",
    val quickPlayEnabled: Boolean = false,
    val quickPlayServer: String = "",
    val activeRuntimeId: String = "",
    val dismissedUpdateVersion: String = "",
    val changelogShownVersion: String = "",
    val riskyModCleanupShownVersion: String? = "",
    val licenseHash: String = "",
    val licenseRedeemedAt: Long = 0L,
    val consumedLicenseHashes: List<String> = emptyList(),
    val revokedLicenseHashes: List<String> = emptyList()
)

data class DeviceCodeSession(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val interval: Int,
    val expiresIn: Int
)

data class InstalledMod(
    val fileName: String,
    val displayName: String,
    val modId: String,
    val version: String,
    val enabled: Boolean,
    val sizeBytes: Long,
    val isLowCoreBundled: Boolean = false
)

data class ModrinthHit(
    val projectId: String,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String,
    val downloads: Long,
    val projectType: String
)

data class ModrinthProjectDetail(
    val projectId: String,
    val slug: String,
    val title: String,
    val description: String,
    val body: String,
    val iconUrl: String,
    val downloads: Long,
    val webUrl: String
)

data class UpdateInfo(
    val available: Boolean,
    val latest: String,
    val current: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val notes: List<String>
)

data class ServerPingResult(
    val online: Boolean,
    val host: String = "",
    val playersOnline: Int = 0,
    val playersMax: Int = 0,
    val latencyMs: Int = 0,
    val error: String = ""
)

data class RuntimeInfo(
    val id: String,
    val name: String,
    val majorVersion: Int,
    val rootDir: String,
    val libJvmPath: String,
    val valid: Boolean
)

data class HardwareRecommendation(
    val totalRamMb: Int,
    val availRamMb: Int,
    val cpuCores: Int,
    val recommendedRamMb: Int,
    val recommendedCores: Int,
    val multicoreEnabled: Boolean
)

data class FullOptSummary(
    val newlyAdded: List<String>,
    val dependenciesAdded: List<String>,
    val alreadyPresent: List<String>,
    val skippedUnavailable: List<String>,
    val skippedConflicts: List<String>,
    val tunedConfigs: List<String>
)

data class McVersionEntry(
    val id: String,
    val type: String, // "release" | "snapshot" | "old_beta" | "old_alpha"
    val releaseTime: String = "",
    val hasBundledLowCore: Boolean = false
)

