package com.openmusicguessr.app.core.model

import kotlinx.serialization.Serializable

/**
 * How the Jellyfin login is performed. API keys are intentionally not supported any more:
 * Quick Connect (or username + password) keeps tokens bound to a user session.
 */
@Serializable
enum class JellyfinAuthMode {
    PASSWORD,
    QUICK_CONNECT,
}

@Serializable
enum class StreamingQuality(val maxBitrateBps: Int?, val labelKey: String) {
    DIRECT(null, "quality_direct"),
    MP3_320(320_000, "quality_320"),
    MP3_192(192_000, "quality_192"),
    MP3_128(128_000, "quality_128"),
}

/**
 * Quality used when saving Jellyfin tracks to the device. `ORIGINAL` keeps the untouched file,
 * the MP3 entries ask Jellyfin to transcode before the bytes are written to `/Music`.
 */
@Serializable
enum class OfflineDownloadQuality(val maxBitrateBps: Int?, val labelKey: String) {
    ORIGINAL(null, "quality_direct"),
    MP3_320(320_000, "quality_320"),
    MP3_192(192_000, "quality_192"),
    MP3_128(128_000, "quality_128"),
    ;

    val isOriginal: Boolean
        get() = maxBitrateBps == null

    companion object {
        fun fromNameOrDefault(name: String?): OfflineDownloadQuality =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

@Serializable
enum class NavidromeFormat(val formatParam: String?, val maxBitrateKbps: Int?, val labelKey: String) {
    RAW(null, null, "format_raw"),
    MP3_320("mp3", 320, "quality_320"),
    MP3_192("mp3", 192, "quality_192"),
    MP3_128("mp3", 128, "quality_128"),
    OPUS_128("opus", 128, "format_opus"),
}

@Serializable
data class JellyfinConfig(
    val serverUrl: String = "",
    val username: String = "",
    val userId: String? = null,
    val serverId: String? = null,
    val serverName: String? = null,
    val scopeId: String? = null,
    val scopeName: String? = null,
    val authMode: JellyfinAuthMode = JellyfinAuthMode.PASSWORD,
    val quality: StreamingQuality = StreamingQuality.DIRECT,
    val deviceId: String = "",
    val searchWholeServerFallback: Boolean = false,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && userId != null
}

@Serializable
data class NavidromeConfig(
    val serverUrl: String = "",
    val username: String = "",
    val playlistId: String? = null,
    val playlistName: String? = null,
    val format: NavidromeFormat = NavidromeFormat.RAW,
    val searchWholeServerFallback: Boolean = false,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank()
}

@Serializable
data class LocalMusicConfig(
    val useMusicFolderOnly: Boolean = true,
    val customFolderPrefix: String? = null,
    val minDurationMs: Long = 30_000L,
) {
    val folderPrefix: String?
        get() = if (useMusicFolderOnly) customFolderPrefix ?: "Music/" else null
}
