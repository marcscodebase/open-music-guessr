package com.openmusicguessr.app.feature.settings

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun WireGuardScreen(
    qrConfig: String?,
    onQrConsumed: () -> Unit,
    onBack: () -> Unit,
    onScanQr: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.wireguard_title, onBack = onBack)
}
