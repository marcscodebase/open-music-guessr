package com.openmusicguessr.app.feature.scanner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.ErrorSanitizer
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.ui.components.KeepScreenOn
import com.openmusicguessr.app.ui.theme.ElectricCyan
import com.openmusicguessr.app.ui.theme.NeonMagenta

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    mode: ScannerMode,
    onBack: () -> Unit,
    onCardScanned: (rawQr: String, sku: String?, cardNumber: String?, openCandidates: Boolean) -> Unit,
    onWireGuardImported: (String) -> Unit,
    onOpenSources: () -> Unit,
    onOpenWireGuard: () -> Unit,
    viewModel: ScannerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val editions by viewModel.editions.collectAsStateWithLifecycle()
    val triggerMode by viewModel.triggerMode.collectAsStateWithLifecycle()
    val hapticsEnabled by viewModel.hapticsEnabled.collectAsStateWithLifecycle()
    val keepScreenOn by viewModel.keepScreenOn.collectAsStateWithLifecycle()

    KeepScreenOn(keepScreenOn)

    var hasPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = context.checkSelfPermission(Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                hasPermission = granted
                if (granted) permanentlyDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            val activity = context as? Activity
            permanentlyDenied = activity != null &&
                !activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ScannerEvent.NavigateToPlayer -> onCardScanned(
                    event.rawQr,
                    event.sku,
                    event.cardNumber,
                    event.openCandidates,
                )

                ScannerEvent.ScanSucceeded -> if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }

                ScannerEvent.ScanFailed -> if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
        }
    }

    if (!hasPermission) {
        CameraPermissionCard(
            permanentlyDenied = permanentlyDenied,
            onGrant = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            },
            onBack = onBack,
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        QrCameraPreview(
            hasPermission = hasPermission,
            torchEnabled = torchEnabled,
            modifier = Modifier.fillMaxSize(),
            onDecoded = { payload ->
                Handler(Looper.getMainLooper()).post {
                    if (mode == ScannerMode.WIREGUARD_QR) {
                        onWireGuardImported(payload)
                    } else {
                        viewModel.onQrDecoded(payload)
                    }
                }
            },
            onCameraError = { cameraError = it },
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.72f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.78f),
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = Color.White,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (mode == ScannerMode.WIREGUARD_QR) {
                                R.string.scanner_wireguard_qr_title
                            } else {
                                R.string.scanner_title
                            },
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(
                            if (mode == ScannerMode.WIREGUARD_QR) {
                                R.string.scanner_wireguard_qr_hint
                            } else {
                                R.string.scanner_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
                IconButton(onClick = { torchEnabled = !torchEnabled }) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                        contentDescription = stringResource(
                            if (torchEnabled) R.string.scanner_torch_on else R.string.scanner_torch_off,
                        ),
                        tint = if (torchEnabled) ElectricCyan else Color.White,
                    )
                }
            }

            if (mode == ScannerMode.HITSTER_CARD) {
                OutlinedButton(
                    onClick = viewModel::cycleTriggerMode,
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = stringResource(
                            when (triggerMode) {
                                TriggerMode.GYROSENSOR -> R.string.trigger_gyro
                                TriggerMode.COUNTDOWN -> R.string.trigger_countdown
                                TriggerMode.INSTANT -> R.string.trigger_instant
                            },
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            ScanReticle()

            Spacer(modifier = Modifier.weight(1f))

            cameraError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            if (mode == ScannerMode.HITSTER_CARD) {
                Button(
                    onClick = { showManualSheet = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Icon(imageVector = Icons.Filled.Keyboard, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.scanner_manual_entry))
                }
            }
        }

        when (val state = uiState) {
            is ScannerUiState.Resolving -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(shape = RoundedCornerShape(24.dp)) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (state.cardNumber != null) {
                                        R.string.scanner_resolving_card
                                    } else {
                                        R.string.scanner_resolving
                                    },
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            is ScannerUiState.Failure -> {
                ResolveErrorSheet(
                    state = state,
                    onDismiss = viewModel::dismissError,
                    onRetry = viewModel::retry,
                    onPlayAnyway = viewModel::openFailureCardInPlayer,
                    onOpenSources = {
                        viewModel.dismissError()
                        onOpenSources()
                    },
                    onOpenWireGuard = {
                        viewModel.dismissError()
                        onOpenWireGuard()
                    },
                )
            }

            ScannerUiState.Idle -> Unit
        }
    }

    if (showManualSheet) {
        ManualEntrySheet(
            editions = editions,
            onDismiss = { showManualSheet = false },
            onSubmitCard = { edition, number ->
                showManualSheet = false
                viewModel.submitManualCard(edition, number)
            },
            onSubmitRaw = { raw ->
                showManualSheet = false
                viewModel.submitRawCode(raw)
            },
        )
    }
}

@Composable
private fun ScanReticle() {
    val transition = rememberInfiniteTransition(label = "scan")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scanline",
    )
    Box(
        modifier = Modifier
            .size(260.dp)
            .border(2.dp, NeonMagenta, RoundedCornerShape(28.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 10.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, ElectricCyan, Color.Transparent),
                    ),
                )
                .offsetY(progress),
        )
    }
}

private fun Modifier.offsetY(fraction: Float): Modifier =
    this.then(
        Modifier.padding(top = (fraction * 240f).dp),
    )

@Composable
private fun CameraPermissionCard(
    permanentlyDenied: Boolean,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.scanner_permission_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = stringResource(
                        if (permanentlyDenied) {
                            R.string.scanner_permission_settings_body
                        } else {
                            R.string.scanner_permission_body
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = if (permanentlyDenied) onOpenSettings else onGrant) {
                    Text(
                        stringResource(
                            if (permanentlyDenied) R.string.open_app_settings else R.string.grant_permission,
                        ),
                    )
                }
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_back))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResolveErrorSheet(
    state: ScannerUiState.Failure,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPlayAnyway: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenWireGuard: () -> Unit,
) {
    var revealName by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.scanner_error_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = when {
                    state.reason == ScannerFailure.INVALID_CODE && state.detail?.startsWith("out_of_range:") == true ->
                        stringResource(
                            R.string.manual_entry_invalid_number,
                            state.detail.substringAfter(':').toIntOrNull() ?: 0,
                        )

                    state.reason == ScannerFailure.INVALID_CODE -> stringResource(R.string.scanner_unknown_qr)
                    state.reason == ScannerFailure.NOT_FOUND -> stringResource(R.string.scanner_error_not_found)
                    state.reason == ScannerFailure.OFFLINE -> stringResource(R.string.scanner_error_network)
                    state.reason == ScannerFailure.NO_SOURCE -> stringResource(R.string.scanner_no_source_configured)
                    else -> stringResource(
                        R.string.scanner_error_generic,
                        ErrorSanitizer.sanitize(state.detail).orEmpty(),
                    )
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            state.cardNumber?.takeIf { it != "00000" }?.let {
                Text(
                    text = stringResource(R.string.scanner_resolving_card, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.card != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.scanner_reveal_name_toggle),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.Switch(
                        checked = revealName,
                        onCheckedChange = { revealName = it },
                    )
                }
                if (revealName) {
                    Text(
                        text = "${state.card.title} · ${state.card.artist}" +
                            (state.card.year?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.scanner_retry))
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.scanner_scan_next))
            }
            if (state.card != null && revealName) {
                OutlinedButton(
                    onClick = onPlayAnyway,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(stringResource(R.string.scanner_pick_manually))
                }
            }
            if (state.reason == ScannerFailure.OFFLINE) {
                TextButton(onClick = onOpenWireGuard) {
                    Text(stringResource(R.string.scanner_source_wireguard_settings))
                }
            }
            TextButton(onClick = onOpenSources) {
                Text(stringResource(R.string.scanner_source_settings))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualEntrySheet(
    editions: List<EditionInfo>,
    onDismiss: () -> Unit,
    onSubmitCard: (EditionInfo, String) -> Unit,
    onSubmitRaw: (String) -> Unit,
) {
    var selectedEdition by remember(editions) {
        mutableStateOf(editions.firstOrNull { it.sku == "aaaa0039" } ?: editions.firstOrNull())
    }
    var cardNumber by remember { mutableStateOf("") }
    var rawCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var dropdownOpen by remember { mutableStateOf(false) }
    val maxCards = selectedEdition?.cardCount ?: 308

    LaunchedEffect(editions) {
        if (selectedEdition == null) {
            selectedEdition = editions.firstOrNull { it.sku == "aaaa0039" } ?: editions.firstOrNull()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.manual_entry_title),
                style = MaterialTheme.typography.headlineMedium,
            )

            Box {
                OutlinedButton(
                    onClick = { dropdownOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = selectedEdition?.let {
                            stringResource(R.string.edition_with_count, it.name, it.cardCount)
                        } ?: stringResource(R.string.status_loading),
                        modifier = Modifier.weight(1f),
                    )
                }
                DropdownMenu(
                    expanded = dropdownOpen,
                    onDismissRequest = { dropdownOpen = false },
                ) {
                    editions.forEach { edition ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.edition_with_count, edition.name, edition.cardCount)) },
                            onClick = {
                                selectedEdition = edition
                                dropdownOpen = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = cardNumber,
                onValueChange = {
                    cardNumber = it.filter(Char::isDigit).take(5)
                    error = null
                },
                label = { Text(stringResource(R.string.manual_entry_card_number)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            val invalidNumberMessage = stringResource(R.string.manual_entry_invalid_number, maxCards)
            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Button(
                onClick = {
                    val edition = selectedEdition
                    val number = cardNumber.toIntOrNull()
                    if (edition == null || number == null || number < 1 || number > maxCards) {
                        error = invalidNumberMessage
                    } else {
                        onSubmitCard(edition, number.toString())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.manual_entry_submit))
            }

            Text(
                text = stringResource(R.string.manual_entry_raw_url),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = rawCode,
                onValueChange = {
                    rawCode = it
                    error = null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { onSubmitRaw(rawCode) },
                enabled = rawCode.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.manual_entry_submit))
            }

        }
    }
}
