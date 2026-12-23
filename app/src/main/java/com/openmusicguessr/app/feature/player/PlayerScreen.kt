package com.openmusicguessr.app.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.Formatters
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.sensor.FlipToPlayDetector
import com.openmusicguessr.app.ui.components.KeepScreenOn
import com.openmusicguessr.app.ui.components.MysteryVinyl
import com.openmusicguessr.app.ui.components.TrackCandidateSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    rawQr: String,
    initialSku: String?,
    initialCardNumber: String?,
    openCandidates: Boolean = false,
    onBack: () -> Unit,
    onNextCard: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val flipDetector = remember {
        FlipToPlayDetector(
            context = context,
            onFaceDown = viewModel::onFaceDown,
            onFaceUp = viewModel::onFaceUp,
        )
    }

    LaunchedEffect(rawQr) {
        viewModel.start(
            rawQr = rawQr,
            initialSku = initialSku,
            initialCardNumber = initialCardNumber,
            hasMotionSensor = flipDetector.hasSensor,
        )
    }

    DisposableEffect(lifecycleOwner, state.phase, state.pauseOnFlipUp) {
        val shouldListen = state.phase == PlayerPhase.WAITING_FOR_FLIP ||
            (state.phase == PlayerPhase.PLAYING && state.pauseOnFlipUp)
        if (!shouldListen) {
            flipDetector.stop()
            return@DisposableEffect onDispose { flipDetector.stop() }
        }
        var started = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    flipDetector.start()
                    started = true
                }

                Lifecycle.Event.ON_STOP -> {
                    flipDetector.stop()
                    started = false
                }

                else -> Unit
            }
        }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            flipDetector.start()
            started = true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            if (started) flipDetector.stop()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.countdownValue) {
        if (state.countdownValue != null && state.hapticsEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    LaunchedEffect(state.phase) {
        if (state.hapticsEnabled &&
            (state.phase == PlayerPhase.PLAYING || state.phase == PlayerPhase.FINISHED)
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    KeepScreenOn(state.keepScreenOn)

    var showRevealConfirm by remember { mutableStateOf(false) }
    var showCandidates by remember { mutableStateOf(false) }

    LaunchedEffect(openCandidates, state.errorKind, state.isRevealed) {
        if (openCandidates && state.errorKind == PlayerErrorKind.NOT_FOUND && !state.isRevealed) {
            viewModel.reveal()
            viewModel.loadCandidates()
            showCandidates = true
        }
    }

    val topBarTitle = when {
        state.isRevealed -> stringResource(R.string.player_revealed_badge)
        state.phase == PlayerPhase.WAITING_FOR_FLIP ||
            state.phase == PlayerPhase.COUNTDOWN ||
            state.phase == PlayerPhase.PREPARING_MEDIA -> stringResource(R.string.player_status_ready)
        state.phase == PlayerPhase.ERROR -> stringResource(R.string.player_status_error)
        else -> stringResource(R.string.player_title)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(topBarTitle) },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.stop()
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Edition + card number pill (safe: never contains title/artist/year).
            state.editionName?.takeIf { it.isNotBlank() }?.let { edition ->
                state.cardNumber?.let { number ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(R.string.player_edition_card, edition, number),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            if (state.phase == PlayerPhase.ERROR) {
                ErrorCard(
                    state = state,
                    onRetry = viewModel::retryPlayback,
                    onOpenSources = onOpenSources,
                    onPickMatch = {
                        showCandidates = true
                        viewModel.loadCandidates()
                    },
                    onNextCard = {
                        viewModel.nextCard()
                        onNextCard()
                    },
                    onBack = {
                        viewModel.stop()
                        onBack()
                    },
                )
            } else {
                // Hero area transforms in-place on explicit reveal so the answer is always above the fold.
                AnimatedContent(
                    targetState = state.revealedInfo,
                    transitionSpec = {
                        (fadeIn(tween(260)) + scaleIn(initialScale = 0.92f, animationSpec = tween(260))) togetherWith
                            fadeOut(tween(180))
                    },
                    label = "heroReveal",
                    modifier = Modifier.fillMaxWidth(),
                ) { info ->
                    if (info != null) {
                        RevealedHeroCard(
                            info = info,
                            onChangeMatch = {
                                showCandidates = true
                                viewModel.loadCandidates()
                            },
                        )
                    } else {
                        MysteryHeroArea(
                            state = state,
                            onPlayNow = viewModel::startPlayback,
                        )
                    }
                }

                // Hide redundant playback chrome while waiting for flip or during countdown.
                val showTransport = state.phase != PlayerPhase.WAITING_FOR_FLIP &&
                    state.phase != PlayerPhase.COUNTDOWN

                if (showTransport) {
                    val progress = when {
                        state.durationMode.clipDurationMs != null && state.clipRemainingMs != null -> {
                            val clip = state.durationMode.clipDurationMs!!.toFloat()
                            ((clip - state.clipRemainingMs!!) / clip).coerceIn(0f, 1f)
                        }

                        state.durationMs > 0L -> (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                        else -> 0f
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.durationMode == DurationMode.FULL && state.durationMs > 0L) {
                            Slider(
                                value = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f),
                                onValueChange = viewModel::seekToFraction,
                                enabled = state.phase != PlayerPhase.PREPARING_MEDIA,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50)),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = Formatters.formatDurationMs(state.positionMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.clipRemainingMs?.let { remaining ->
                                Text(
                                    text = stringResource(
                                        R.string.player_clip_remaining,
                                        Formatters.formatClipRemaining(remaining),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            } ?: Text(
                                text = Formatters.formatDurationMs(state.durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val controlsEnabled = state.phase != PlayerPhase.PREPARING_MEDIA
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = viewModel::rewind10Seconds,
                            enabled = controlsEnabled,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay10,
                                contentDescription = stringResource(R.string.player_rewind),
                            )
                        }
                        FilledIconButton(
                            onClick = viewModel::togglePlayPause,
                            enabled = controlsEnabled,
                            modifier = Modifier.size(76.dp),
                        ) {
                            if (state.phase == PlayerPhase.PREPARING_MEDIA) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(28.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (state.phase == PlayerPhase.PLAYING) {
                                        Icons.Rounded.Pause
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = stringResource(
                                        if (state.phase == PlayerPhase.PLAYING) {
                                            R.string.cd_pause
                                        } else {
                                            R.string.cd_play
                                        },
                                    ),
                                    modifier = Modifier.size(38.dp),
                                )
                            }
                        }
                        FilledTonalIconButton(
                            onClick = viewModel::restart,
                            enabled = controlsEnabled,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = stringResource(R.string.player_restart),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Hide the reveal button once revealed.
                if (!state.isRevealed) {
                    OutlinedButton(
                        onClick = { showRevealConfirm = true },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                    ) {
                        Icon(imageVector = Icons.Rounded.Visibility, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.player_reveal),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                if (state.phase == PlayerPhase.WAITING_FOR_FLIP) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.nextCard()
                            onNextCard()
                        },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                    ) {
                        Icon(imageVector = Icons.Rounded.SkipNext, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.player_next_card),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            viewModel.nextCard()
                            onNextCard()
                        },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp),
                    ) {
                        Icon(imageVector = Icons.Rounded.SkipNext, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.player_next_card),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                if (!state.isRevealed) {
                    Text(
                        text = stringResource(R.string.player_anonymized_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }

    if (showRevealConfirm) {
        AlertDialog(
            onDismissRequest = { showRevealConfirm = false },
            title = { Text(stringResource(R.string.player_reveal_confirm_title)) },
            text = { Text(stringResource(R.string.player_reveal_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showRevealConfirm = false
                        viewModel.reveal()
                        if (state.hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                ) {
                    Text(stringResource(R.string.player_reveal_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevealConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCandidates && state.isRevealed) {
        TrackCandidateSheet(
            candidates = state.candidates,
            loading = state.candidatesLoading,
            error = null,
            previewTrackId = state.previewTrackId,
            onPreview = viewModel::previewCandidate,
            onStopPreview = viewModel::stopPreview,
            onSave = { track ->
                viewModel.saveOverride(track)
                showCandidates = false
            },
            onDismiss = {
                showCandidates = false
                viewModel.stopPreview()
            },
        )
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopPreview() }
    }
}

@Composable
private fun MysteryHeroArea(
    state: PlayerUiState,
    onPlayNow: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (state.phase) {
            PlayerPhase.COUNTDOWN -> {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(180.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = (state.countdownValue ?: 0).toString(),
                            fontSize = 84.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.player_countdown, state.countdownValue ?: 0),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (state.sensorFallback) {
                    Text(
                        text = stringResource(R.string.player_no_sensor_fallback),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = onPlayNow,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.player_play_now))
                }
            }

            PlayerPhase.WAITING_FOR_FLIP -> {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(164.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(72.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.player_waiting_flip),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.player_flip_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onPlayNow,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                ) {
                    Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.player_play_now),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            else -> {
                MysteryVinyl(
                    spinning = state.phase == PlayerPhase.PLAYING,
                    modifier = Modifier.size(192.dp),
                )
                Text(
                    text = statusText(state),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RevealedHeroCard(
    info: RevealedCardInfo,
    onChangeMatch: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.player_revealed_year).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Text(
                text = info.year?.toString() ?: stringResource(R.string.value_unknown),
                fontSize = 64.sp,
                lineHeight = 70.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = info.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = info.artist,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.player_revealed_source) + ": " +
                        if (info.sourceNameRes != 0) stringResource(info.sourceNameRes) else "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = matchLabel(info.matchQuality),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onChangeMatch,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.player_change_match))
            }
        }
    }
}

@Composable
private fun statusText(state: PlayerUiState): String = when (state.phase) {
    PlayerPhase.PREPARING_MEDIA -> stringResource(R.string.player_preparing)
    PlayerPhase.WAITING_FOR_FLIP -> stringResource(R.string.player_waiting_flip)
    PlayerPhase.COUNTDOWN -> stringResource(
        R.string.player_countdown,
        state.countdownValue ?: 0,
    )

    PlayerPhase.PLAYING -> stringResource(R.string.player_playing)
    PlayerPhase.PAUSED -> stringResource(R.string.player_paused)
    PlayerPhase.FINISHED -> stringResource(R.string.player_finished)
    PlayerPhase.ERROR -> stringResource(R.string.player_error_title)
}

@Composable
private fun matchLabel(quality: MatchQuality): String = stringResource(
    when (quality) {
        MatchQuality.EXACT -> R.string.player_match_exact
        MatchQuality.FUZZY -> R.string.player_match_fuzzy
        MatchQuality.MANUAL_OVERRIDE -> R.string.player_match_manual
        MatchQuality.OFFLINE -> R.string.player_match_offline
        MatchQuality.MISSING -> R.string.player_match_missing
    },
)

@Composable
private fun ErrorCard(
    state: PlayerUiState,
    onRetry: () -> Unit,
    onOpenSources: () -> Unit,
    onPickMatch: () -> Unit,
    onNextCard: () -> Unit,
    onBack: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.player_error_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = when (state.errorKind) {
                    PlayerErrorKind.NOT_FOUND -> stringResource(R.string.scanner_error_not_found)
                    PlayerErrorKind.SOURCE -> stringResource(R.string.scanner_no_source_configured)
                    PlayerErrorKind.PLAYBACK -> stringResource(
                        R.string.player_error_playback,
                        state.errorDetail.orEmpty(),
                    )

                    else -> stringResource(
                        R.string.scanner_error_generic,
                        state.errorDetail.orEmpty(),
                    )
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (state.errorKind == PlayerErrorKind.PLAYBACK) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(stringResource(R.string.scanner_retry))
                }
            }
            Button(
                onClick = onNextCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(stringResource(R.string.scanner_scan_next))
            }
            if (state.isRevealed) {
                OutlinedButton(
                    onClick = onPickMatch,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.scanner_pick_manually))
                }
            }
            OutlinedButton(onClick = onOpenSources, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scanner_source_settings))
            }
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_back))
            }
        }
    }
}
