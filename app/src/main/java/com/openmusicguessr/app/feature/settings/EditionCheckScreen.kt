package com.openmusicguessr.app.feature.settings

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun EditionCheckScreen(onBack: () -> Unit) {
    PlaceholderScreen(titleRes = R.string.edition_check_title, onBack = onBack)
}
