package com.openmusicguessr.app.feature.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.WireGuardMode
import com.openmusicguessr.app.core.model.WireGuardTunnelState
import com.openmusicguessr.app.ui.components.KeepScreenOn
import com.openmusicguessr.app.ui.components.MysteryVinyl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onHistory: () -> Unit,
    onEditionCheck: () -> Unit,
    onMusicSources: () -> Unit,
    onWireGuard: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showRules by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshSourceStatus()
    }

    KeepScreenOn(state.preferences.keepScreenOn)

    val pulse = rememberInfiniteTransition(label = "hero")
    val scale by pulse.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(2_400),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(
                    onClick = onMusicSources,
                    label = {
                        Text(
                            text = sourcePillText(state),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
                if (state.wireGuardConfigured) {
                    AssistChip(
                        onClick = onWireGuard,
                        label = {
                            Text(
                                text = vpnPillText(state),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onSettings) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.cd_settings),
                    )
                }
            }

            Text(
                text = stringResource(R.string.home_title),
                style = MaterialTheme.typography.displayMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.home_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Box(modifier = Modifier.scale(scale)) {
                MysteryVinyl(spinning = false, modifier = Modifier.size(200.dp))
            }

            Button(
                onClick = onScan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = stringResource(R.string.home_scan_qr),
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_trigger_mode),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        TriggerMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.preferences.triggerMode == mode,
                                onClick = { viewModel.setTriggerMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = TriggerMode.entries.size,
                                ),
                                label = {
                                    Text(
                                        stringResource(
                                            when (mode) {
                                                TriggerMode.GYROSENSOR -> R.string.trigger_gyro
                                                TriggerMode.COUNTDOWN -> R.string.trigger_countdown
                                                TriggerMode.INSTANT -> R.string.trigger_instant
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            when (state.preferences.triggerMode) {
                                TriggerMode.GYROSENSOR -> R.string.trigger_gyro_desc
                                TriggerMode.COUNTDOWN -> R.string.trigger_countdown_desc
                                TriggerMode.INSTANT -> R.string.trigger_instant_desc
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Text(
                        text = stringResource(R.string.home_duration_mode),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DurationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.preferences.durationMode == mode,
                                onClick = { viewModel.setDurationMode(mode) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (mode) {
                                                DurationMode.FULL -> R.string.duration_full
                                                DurationMode.CLIP_30S -> R.string.duration_30
                                                DurationMode.CLIP_45S -> R.string.duration_45
                                                DurationMode.CLIP_60S -> R.string.duration_60
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { showRules = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(imageVector = Icons.Filled.Info, contentDescription = null)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.home_game_rules))
                }
                OutlinedButton(
                    onClick = onHistory,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = stringResource(R.string.cd_history),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.home_history))
                }
            }

            state.rockCardCount?.let { count ->
                AssistChip(
                    onClick = onEditionCheck,
                    label = { Text(stringResource(R.string.home_edition_check_rock, count)) },
                )
            }
        }
    }

    if (showRules) {
        ModalBottomSheet(onDismissRequest = { showRules = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.rules_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                RuleEntry(R.string.rules_original_title, R.string.rules_original_body)
                RuleEntry(R.string.rules_pro_title, R.string.rules_pro_body)
                RuleEntry(R.string.rules_expert_title, R.string.rules_expert_body)
                RuleEntry(R.string.rules_coop_title, R.string.rules_coop_body)
            }
        }
    }
}

@Composable
private fun RuleEntry(titleRes: Int, bodyRes: Int) {
    Column {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun vpnPillText(state: HomeUiState): String {
    if (state.preferences.wireGuardMode == WireGuardMode.OFF) {
        return stringResource(R.string.home_vpn_off)
    }
    return when (state.wireGuardStatus.state) {
        WireGuardTunnelState.CONNECTED -> stringResource(R.string.home_vpn_active)
        WireGuardTunnelState.DIRECT_LOCAL -> stringResource(R.string.home_vpn_direct)
        WireGuardTunnelState.CONNECTING -> stringResource(R.string.status_loading)
        WireGuardTunnelState.ERROR -> stringResource(R.string.home_vpn_error)
        WireGuardTunnelState.DISCONNECTED -> stringResource(
            R.string.home_vpn_mode,
            stringResource(
                if (state.preferences.wireGuardMode == WireGuardMode.ALWAYS) {
                    R.string.wg_mode_always
                } else {
                    R.string.wg_mode_auto
                },
            ),
        )
    }
}

@Composable
private fun sourcePillText(state: HomeUiState): String {
    val sourceName = if (state.sourceNameRes != 0) {
        stringResource(state.sourceNameRes)
    } else {
        stringResource(R.string.not_configured)
    }
    return when (state.sourceStatus.availability) {
        SourceAvailability.ONLINE -> state.sourceStatus.trackCount?.let {
            stringResource(R.string.home_source_songs, sourceName, it)
        } ?: stringResource(R.string.home_source_connected, sourceName)

        SourceAvailability.OFFLINE -> stringResource(R.string.home_source_offline, sourceName)
        SourceAvailability.CONNECTING -> stringResource(R.string.status_loading)
        SourceAvailability.NOT_CONFIGURED -> stringResource(R.string.not_configured)
    }
}
