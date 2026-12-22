package com.openmusicguessr.app.feature.history

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    PlaceholderScreen(titleRes = R.string.history_title, onBack = onBack)
}
