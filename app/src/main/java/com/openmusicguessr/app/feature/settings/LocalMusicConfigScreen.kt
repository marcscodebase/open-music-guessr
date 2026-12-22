package com.openmusicguessr.app.feature.settings

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun LocalMusicConfigScreen(onBack: () -> Unit) {
    PlaceholderScreen(titleRes = R.string.local_title, onBack = onBack)
}
