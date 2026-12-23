package com.openmusicguessr.app.feature.player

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.player_title)) },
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
            state.editionName?.takeIf { it.isNotBlank() }?.let { edition ->
                state.cardNumber?.let { number ->
                    Text(
                        text = stringResource(R.string.player_edition_card, edition, number),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            MysteryVinyl(
                spinning = state.phase == PlayerPhase.PLAYING,
                modifier = Modifier.size(168.dp),
            )

            Text(
                text = statusText(state),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )

            if (state.phase == PlayerPhase.WAITING_FOR_FLIP) {
                Text(
                    text = stringResource(R.string.player_flip_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = viewModel::startPlayback,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(stringResource(R.string.player_play_now))
                }
            }

            if (state.phase == PlayerPhase.COUNTDOWN && state.sensorFallback) {
                Text(
                    text = stringResource(R.string.player_no_sensor_fallback),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            val progress = when {
                state.durationMode.clipDurationMs != null && state.clipRemainingMs != null -> {
                    val clip = state.durationMode.clipDurationMs!!.toFloat()
                    ((clip - state.clipRemainingMs!!) / clip).coerceIn(0f, 1f)
                }

                state.durationMs > 0L -> (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                else -> 0f
            }
            if (state.durationMode == DurationMode.FULL && state.durationMs > 0L) {
                Slider(
                    value = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = viewModel::seekToFraction,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = Formatters.formatDurationMs(state.positionMs),
                    style = MaterialTheme.typography.labelMedium,
                )
                state.clipRemainingMs?.let { remaining ->
                    Text(
                        text = stringResource(
                            R.string.player_clip_remaining,
                            Formatters.formatClipRemaining(remaining),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                } ?: Text(
                    text = Formatters.formatDurationMs(state.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            if (state.phase != PlayerPhase.ERROR) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = viewModel::rewind10Seconds,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Replay10,
                            contentDescription = stringResource(R.string.player_rewind),
                        )
                    }
                    FilledIconButton(
                        onClick = viewModel::togglePlayPause,
                        modifier = Modifier.size(76.dp),
                    ) {
                        Icon(
                            imageVector = if (state.phase == PlayerPhase.PLAYING) {
                                Icons.Filled.Pause
                            } else {
                                Icons.Filled.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (state.phase == PlayerPhase.PLAYING) {
                                    R.string.cd_pause
                                } else {
                                    R.string.cd_play
                                },
                            ),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    IconButton(
                        onClick = viewModel::restart,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = stringResource(R.string.player_restart),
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
                OutlinedButton(
                    onClick = { showRevealConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Icon(imageVector = Icons.Filled.Visibility, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.player_reveal))
                }

                Button(
                    onClick = {
                        viewModel.nextCard()
                        onNextCard()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                ) {
                    Icon(imageVector = Icons.Filled.SkipNext, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.player_next_card))
                }
            }

            state.revealedInfo?.let { info ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.player_revealed_year),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = info.year?.toString() ?: stringResource(R.string.value_unknown),
                            style = MaterialTheme.typography.displayMedium,
                        )
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = info.artist,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.player_revealed_source) + ": " +
                                    if (info.sourceNameRes != 0) stringResource(info.sourceNameRes) else "—",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = matchLabel(info.matchQuality),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showCandidates = true
                                viewModel.loadCandidates()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.player_change_match))
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.player_anonymized_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }

    if (showRevealConfirm) {
        AlertDialog(
            onDismissRequest = { showRevealConfirm = false },
            title = { Text(stringResource(R.string.player_reveal_confirm_title)) },
            text = { Text(stringResource(R.string.player_reveal_confirm_body)) },
            confirmButton = {
                TextButton(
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.player_error_title),
                style = MaterialTheme.typography.titleLarge,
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
            )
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
