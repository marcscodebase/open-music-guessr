package com.openmusicguessr.app.feature.player

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun PlayerScreen(
    rawQr: String,
    initialSku: String?,
    initialCardNumber: String?,
    onBack: () -> Unit,
    onNextCard: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.player_title, onBack = onBack)
}
