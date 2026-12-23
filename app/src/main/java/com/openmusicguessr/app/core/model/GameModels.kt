package com.openmusicguessr.app.core.model

/** How playback of a scanned card is started. */
enum class TriggerMode {
    GYROSENSOR,
    COUNTDOWN,
    INSTANT,
    ;

    companion object {
        fun fromNameOrDefault(name: String?): TriggerMode =
            entries.firstOrNull { it.name == name } ?: GYROSENSOR
    }
}

/** How much of the track is played before the clip finishes. */
enum class DurationMode(val clipSeconds: Int?) {
    FULL(null),
    CLIP_30S(30),
    CLIP_45S(45),
    CLIP_60S(60),
    ;

    val clipDurationMs: Long?
        get() = clipSeconds?.let { it * 1000L }

    companion object {
        fun fromNameOrDefault(name: String?, fallback: DurationMode = CLIP_45S): DurationMode =
            entries.firstOrNull { it.name == name } ?: fallback
    }
}

enum class MatchQuality {
    EXACT,
    FUZZY,
    MANUAL_OVERRIDE,
    OFFLINE,
    MISSING,
}

enum class SourceAvailability {
    NOT_CONFIGURED,
    CONNECTING,
    ONLINE,
    OFFLINE,
}

data class SourceStatus(
    val availability: SourceAvailability = SourceAvailability.NOT_CONFIGURED,
    val detail: String? = null,
    val trackCount: Int? = null,
) {
    val isOnline: Boolean
        get() = availability == SourceAvailability.ONLINE
}

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val activeSourceId: String = "local",
    val fallbackSourceIds: List<String> = emptyList(),
    val triggerMode: TriggerMode = TriggerMode.GYROSENSOR,
    val countdownSeconds: Int = 3,
    val durationMode: DurationMode = DurationMode.CLIP_45S,
    val introSkipSeconds: Int = 0,
    val launchDirectlyToScanner: Boolean = false,
    val pauseOnFlipUp: Boolean = false,
    val keepScreenOn: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val defaultRegionLang: String = "de",
    val lastGamesetSyncEpochMs: Long = 0L,
    val gamesetEtag: String? = null,
    val bundledDatasetVersion: Int = 0,
    val wireGuardMode: WireGuardMode = WireGuardMode.OFF,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val offlineDownloadQuality: OfflineDownloadQuality = OfflineDownloadQuality.ORIGINAL,
)

enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    GERMAN("de"),
    ENGLISH("en"),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

data class PlaybackRequest(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val isLocal: Boolean = false,
    val clipDurationMs: Long? = null,
    val introSkipMs: Long = 0L,
) {
    /** Header values may contain access tokens; never print them. */
    override fun toString(): String =
        "PlaybackRequest(uri=${uri.substringBefore('?')}, headers=[redacted], isLocal=$isLocal, " +
            "clipDurationMs=$clipDurationMs, introSkipMs=$introSkipMs)"
}
