package dev.lowcore.android.core

object Version {
    const val APP_VERSION = "1.3.3"
    const val APP_NAME = "LowCore Client"
    const val UPDATE_MANIFEST_URL =
        "https://api.github.com/repos/lowcorelauncher/LowCore-Launcher-WEBSITE-/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/lowcorelauncher/LowCore-Launcher-WEBSITE-/releases"
    const val DISCORD_INVITE_URL = "https://discord.gg/VK8eZZY8T7"
    const val PATREON_URL = "https://www.patreon.com/cw/LowCoreClient"
    const val USER_AGENT = "LowCoreClient/$APP_VERSION (Android; support@lowcore.client)"

    val BUNDLED_MC_VERSIONS = listOf(
        "1.21.1", "1.21.4", "1.21.5", "1.21.8", "1.21.11", "26.1.2", "26.2", "26.3"
    )

    val SUPPORTED_LOADERS = listOf("Fabric", "Vanilla", "Quilt", "NeoForge")
}
