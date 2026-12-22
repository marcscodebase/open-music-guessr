package com.openmusicguessr.app.feature.home

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun HomeScreen(
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onHistory: () -> Unit,
    onEditionCheck: () -> Unit,
    onMusicSources: () -> Unit,
    onWireGuard: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.home_title, onBack = {})
}
