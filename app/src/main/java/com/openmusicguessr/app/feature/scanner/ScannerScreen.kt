package com.openmusicguessr.app.feature.scanner

import androidx.compose.runtime.Composable
import com.openmusicguessr.app.R
import com.openmusicguessr.app.ui.components.PlaceholderScreen

@Composable
fun ScannerScreen(
    mode: ScannerMode,
    onBack: () -> Unit,
    onCardScanned: (rawQr: String, sku: String?, cardNumber: String?) -> Unit,
    onWireGuardImported: (String) -> Unit,
    onOpenSources: () -> Unit,
    onOpenWireGuard: () -> Unit,
) {
    PlaceholderScreen(titleRes = R.string.scanner_title, onBack = onBack)
}
