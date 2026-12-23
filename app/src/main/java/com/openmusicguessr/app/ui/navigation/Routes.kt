package com.openmusicguessr.app.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object OnboardingRoute

@Serializable
object HomeRoute

@Serializable
data class ScannerRoute(
    val mode: String = "HITSTER_CARD",
    val sku: String? = null,
    val cardNumber: String? = null,
)

@Serializable
data class PlayerRoute(
    val rawQr: String,
    val sku: String? = null,
    val cardNumber: String? = null,
    val openCandidates: Boolean = false,
)

@Serializable
object SettingsRoute

@Serializable
object MusicSourcesRoute

@Serializable
object JellyfinConfigRoute

@Serializable
object NavidromeConfigRoute

@Serializable
object LocalMusicConfigRoute

@Serializable
object OfflineDownloadsRoute

@Serializable
object EditionCheckRoute

@Serializable
object WireGuardRoute

@Serializable
object DatabaseSettingsRoute

@Serializable
object GameplaySettingsRoute

@Serializable
object AboutRoute

@Serializable
object HistoryRoute
