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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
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
import com.openmusicguessr.app.ui.theme.SuccessGreen
import kotlinx.coroutines.delay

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
    val view = LocalView.current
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
    var hasFlash by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var handledWireGuard by remember { mutableStateOf(false) }
    var showSuccessPulse by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(mainHandler) {
        onDispose { mainHandler.removeCallbacksAndMessages(null) }
    }

    // Keep system bar icons light over the dark camera preview, restoring afterwards.
    DisposableEffect(view, hasPermission) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatusLight = controller?.isAppearanceLightStatusBars
        val prevNavLight = controller?.isAppearanceLightNavigationBars
        if (hasPermission && controller != null) {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
        onDispose {
            if (controller != null && prevStatusLight != null) {
                controller.isAppearanceLightStatusBars = prevStatusLight
            }
            if (controller != null && prevNavLight != null) {
                controller.isAppearanceLightNavigationBars = prevNavLight
            }
        }
    }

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

    LaunchedEffect(showSuccessPulse) {
        if (showSuccessPulse) {
            delay(500L)
            showSuccessPulse = false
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

                ScannerEvent.ScanSucceeded -> {
                    showSuccessPulse = true
                    if (hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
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

    val analyzerPaused = showManualSheet || uiState !is ScannerUiState.Idle || handledWireGuard
    val currentAnalyzerPaused by rememberUpdatedState(analyzerPaused)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        QrCameraPreview(
            hasPermission = hasPermission,
            torchEnabled = torchEnabled && hasFlash,
            paused = analyzerPaused,
            modifier = Modifier.fillMaxSize(),
            onDecoded = { payload ->
                mainHandler.post {
                    if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
                        currentAnalyzerPaused
                    ) {
                        return@post
                    }
                    if (mode == ScannerMode.WIREGUARD_QR) {
                        if (!handledWireGuard) {
                            handledWireGuard = true
                            onWireGuardImported(payload)
                        }
                    } else {
                        viewModel.onQrDecoded(payload)
                    }
                }
            },
            onCameraError = { cameraError = it },
            onHasFlashChanged = { available ->
                hasFlash = available
                if (!available) torchEnabled = false
            },
        )

        // True scrim with rounded transparent cutout + neon corner brackets + animated scanline.
        ScanOverlay(
            showSuccess = showSuccessPulse,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White,
                        )
                    }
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            if (mode == ScannerMode.WIREGUARD_QR) {
                                R.string.scanner_wireguard_qr_hint
                            } else {
                                R.string.scanner_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasFlash) {
                    Surface(
                        shape = CircleShape,
                        color = if (torchEnabled) {
                            ElectricCyan
                        } else {
                            Color.Black.copy(alpha = 0.55f)
                        },
                    ) {
                        IconButton(onClick = { torchEnabled = !torchEnabled }) {
                            Icon(
                                imageVector = if (torchEnabled) {
                                    Icons.Rounded.FlashlightOn
                                } else {
                                    Icons.Rounded.FlashlightOff
                                },
                                contentDescription = stringResource(
                                    if (torchEnabled) {
                                        R.string.scanner_torch_on
                                    } else {
                                        R.string.scanner_torch_off
                                    },
                                ),
                                tint = if (torchEnabled) Color(0xFF0B0A16) else Color.White,
                            )
                        }
                    }
                }
            }

            if (mode == ScannerMode.HITSTER_CARD) {
                Spacer(modifier = Modifier.height(14.dp))
                TriggerModePill(
                    mode = triggerMode,
                    onClick = viewModel::cycleTriggerMode,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            AnimatedVisibility(
                visible = showSuccessPulse,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = CircleShape,
                    color = SuccessGreen.copy(alpha = 0.92f),
                    modifier = Modifier.size(84.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = stringResource(R.string.scanner_scan_success),
                            tint = Color(0xFF062619),
                            modifier = Modifier.size(52.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            cameraError?.let {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                ) {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }

            if (mode == ScannerMode.HITSTER_CARD) {
                Button(
                    onClick = { showManualSheet = true },
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.Keyboard, contentDescription = null)
                    Spacer(modifier = Modifier.size(10.dp))
                    Text(
                        text = stringResource(R.string.scanner_manual_entry),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        when (val state = uiState) {
            is ScannerUiState.Resolving -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = state.cardNumber?.let { number ->
                                    stringResource(R.string.scanner_resolving_card, number)
                                } ?: stringResource(R.string.scanner_resolving),
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                            )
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
private fun TriggerModePill(
    mode: TriggerMode,
    onClick: () -> Unit,
) {
    val icon = when (mode) {
        TriggerMode.GYROSENSOR -> Icons.Rounded.ScreenRotation
        TriggerMode.COUNTDOWN -> Icons.Rounded.Timer
        TriggerMode.INSTANT -> Icons.Rounded.Bolt
    }
    val labelRes = when (mode) {
        TriggerMode.GYROSENSOR -> R.string.trigger_gyro
        TriggerMode.COUNTDOWN -> R.string.trigger_countdown
        TriggerMode.INSTANT -> R.string.trigger_instant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.55f),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ScanOverlay(
    showSuccess: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "scan")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scanline",
    )

    val bracketColor = if (showSuccess) SuccessGreen else NeonMagenta

    Canvas(
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        },
    ) {
        val boxSide = minOf(size.width * 0.68f, size.height * 0.44f, 272.dp.toPx())
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f
        val corner = 26.dp.toPx()

        // Dim surrounding viewport while punching a transparent rounded cutout for the QR frame.
        drawRect(color = Color.Black.copy(alpha = 0.58f))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = Size(boxSide, boxSide),
            cornerRadius = CornerRadius(corner, corner),
            blendMode = BlendMode.Clear,
        )

        // Subtle outer border around cutout.
        drawRoundRect(
            color = Color.White.copy(alpha = 0.25f),
            topLeft = Offset(left, top),
            size = Size(boxSide, boxSide),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // Crisp seamless rounded-corner neon brackets.
        val stroke = 4.dp.toPx()
        val straight = 22.dp.toPx()
        val arcDiameter = corner * 2f
        val brackets = Path().apply {
            // Top-left
            moveTo(left, top + corner + straight)
            lineTo(left, top + corner)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(left, top, left + arcDiameter, top + arcDiameter),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(left + corner + straight, top)

            // Top-right
            moveTo(left + boxSide - corner - straight, top)
            lineTo(left + boxSide - corner, top)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(left + boxSide - arcDiameter, top, left + boxSide, top + arcDiameter),
                startAngleDegrees = 270f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(left + boxSide, top + corner + straight)

            // Bottom-right
            moveTo(left + boxSide, top + boxSide - corner - straight)
            lineTo(left + boxSide, top + boxSide - corner)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(
                    left + boxSide - arcDiameter,
                    top + boxSide - arcDiameter,
                    left + boxSide,
                    top + boxSide,
                ),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(left + boxSide - corner - straight, top + boxSide)

            // Bottom-left
            moveTo(left + corner + straight, top + boxSide)
            lineTo(left + corner, top + boxSide)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(left, top + boxSide - arcDiameter, left + arcDiameter, top + boxSide),
                startAngleDegrees = 90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(left, top + boxSide - corner - straight)
        }
        drawPath(
            path = brackets,
            color = bracketColor,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )

        // Animated scanline sweeping smoothly inside the frame.
        if (!showSuccess) {
            val lineY = top + 20.dp.toPx() + progress * (boxSide - 40.dp.toPx())
            val lineMargin = 18.dp.toPx()
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, ElectricCyan, Color.White, ElectricCyan, Color.Transparent),
                    startX = left + lineMargin,
                    endX = left + boxSide - lineMargin,
                ),
                start = Offset(left + lineMargin, lineY),
                end = Offset(left + boxSide - lineMargin, lineY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun CameraPermissionCard(
    permanentlyDenied: Boolean,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(88.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.scanner_permission_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(
                    if (permanentlyDenied) {
                        R.string.scanner_permission_settings_body
                    } else {
                        R.string.scanner_permission_body
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = if (permanentlyDenied) onOpenSettings else onGrant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    stringResource(
                        if (permanentlyDenied) R.string.open_app_settings else R.string.grant_permission,
                    ),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_back))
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.scanner_error_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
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
                    text = stringResource(R.string.history_card_title, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.card != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = stringResource(R.string.scanner_reveal_name_toggle),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = revealName,
                                onCheckedChange = { revealName = it },
                            )
                        }
                        if (revealName) {
                            HorizontalDivider()
                            Text(
                                text = "${state.card.title} · ${state.card.artist}" +
                                    (state.card.year?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (state.reason != ScannerFailure.INVALID_CODE && state.rawQr.isNotBlank()) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(stringResource(R.string.scanner_retry))
                }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.reason == ScannerFailure.OFFLINE) {
                    TextButton(
                        onClick = onOpenWireGuard,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.scanner_source_wireguard_settings))
                    }
                }
                TextButton(
                    onClick = onOpenSources,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.scanner_source_settings))
                }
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
    var selectedEdition by remember {
        mutableStateOf(editions.firstOrNull { it.sku == "aaaa0039" } ?: editions.firstOrNull())
    }
    var cardNumber by remember { mutableStateOf("") }
    var rawCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var dropdownOpen by remember { mutableStateOf(false) }
    val maxCards = selectedEdition?.cardCount ?: 308
    val invalidNumberMessage = stringResource(R.string.manual_entry_invalid_number, maxCards)

    LaunchedEffect(editions) {
        if (selectedEdition == null) {
            selectedEdition = editions.firstOrNull { it.sku == "aaaa0039" } ?: editions.firstOrNull()
        }
    }

    val submitCardAction = {
        val edition = selectedEdition
        val number = cardNumber.toIntOrNull()
        if (edition == null || number == null || number < 1 || number > maxCards) {
            error = invalidNumberMessage
        } else {
            onSubmitCard(edition, number.toString())
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.manual_entry_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            ExposedDropdownMenuBox(
                expanded = dropdownOpen,
                onExpandedChange = { dropdownOpen = it },
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = selectedEdition?.let {
                        stringResource(R.string.edition_with_count, it.name, it.cardCount)
                    } ?: stringResource(R.string.status_loading),
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(stringResource(R.string.manual_entry_edition)) },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownOpen)
                    },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = dropdownOpen,
                    onDismissRequest = { dropdownOpen = false },
                    modifier = Modifier.heightIn(max = 320.dp),
                ) {
                    editions.forEach { edition ->
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.edition_with_count, edition.name, edition.cardCount))
                            },
                            onClick = {
                                selectedEdition = edition
                                dropdownOpen = false
                                error = null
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
                supportingText = {
                    Text(stringResource(R.string.manual_entry_number_hint, maxCards))
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submitCardAction() }),
                singleLine = true,
                isError = error != null,
                modifier = Modifier.fillMaxWidth(),
            )

            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Button(
                onClick = submitCardAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            ) {
                Text(stringResource(R.string.manual_entry_submit))
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            OutlinedTextField(
                value = rawCode,
                onValueChange = { rawCode = it },
                label = { Text(stringResource(R.string.manual_entry_raw_url)) },
                placeholder = {
                    Text(
                        text = "hitstergame.com/de/aaaa0039/00001",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (rawCode.isNotBlank()) onSubmitRaw(rawCode) },
                ),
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
