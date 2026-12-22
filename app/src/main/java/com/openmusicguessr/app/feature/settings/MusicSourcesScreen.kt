package com.openmusicguessr.app.feature.settings

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun MusicSourcesScreen(
    onBack: () -> Unit,
    onConfigureLocal: () -> Unit,
    onConfigureJellyfin: () -> Unit,
    onConfigureNavidrome: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.sources_title, onBack = onBack)
}
