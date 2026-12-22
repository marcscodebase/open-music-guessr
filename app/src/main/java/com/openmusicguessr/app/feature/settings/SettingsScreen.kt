package com.openmusicguessr.app.feature.settings

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onMusicSources: () -> Unit,
    onEditionCheck: () -> Unit,
    onWireGuard: () -> Unit,
    onDatabase: () -> Unit,
    onGameplay: () -> Unit,
    onAbout: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.settings_title, onBack = onBack)
}
