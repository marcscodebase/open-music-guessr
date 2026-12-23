package com.openmusicguessr.app.feature.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.openmusicguessr.app.ui.components.StatusPill
import com.openmusicguessr.app.ui.components.errorDotColor
import com.openmusicguessr.app.ui.components.inactiveDotColor
import com.openmusicguessr.app.ui.components.successContentColor
import com.openmusicguessr.app.ui.components.warningContentColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    LaunchedEffect(Unit) {
        viewModel.refreshSourceStatus()
    }

    KeepScreenOn(state.preferences.keepScreenOn)

    val pulse = rememberInfiniteTransition(label = "hero")
    val scale by pulse.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Top status bar: scrollable status pills + pinned settings icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = sourcePillText(state),
                        dotColor = sourceDotColor(state),
                        onClick = onMusicSources,
                    )
                    if (state.wireGuardConfigured) {
                        StatusPill(
                            text = vpnPillText(state),
                            dotColor = vpnDotColor(state),
                            onClick = onWireGuard,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    IconButton(onClick = onSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.home_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            Box(
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .scale(scale),
            ) {
                MysteryVinyl(spinning = false, modifier = Modifier.size(168.dp))
            }

            Button(
                onClick = onScan,
                shape = RoundedCornerShape(28.dp),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = stringResource(R.string.home_scan_qr),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_trigger_mode),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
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
                                        text = stringResource(
                                            when (mode) {
                                                TriggerMode.GYROSENSOR -> R.string.trigger_gyro
                                                TriggerMode.COUNTDOWN -> R.string.trigger_countdown
                                                TriggerMode.INSTANT -> R.string.trigger_instant
                                            },
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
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
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DurationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.preferences.durationMode == mode,
                                onClick = { viewModel.setDurationMode(mode) },
                                label = {
                                    Text(
                                        text = stringResource(
                                            when (mode) {
                                                DurationMode.FULL -> R.string.duration_full
                                                DurationMode.CLIP_30S -> R.string.duration_30
                                                DurationMode.CLIP_45S -> R.string.duration_45
                                                DurationMode.CLIP_60S -> R.string.duration_60
                                            },
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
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
                FilledTonalButton(
                    onClick = { showRules = true },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.home_game_rules),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = onHistory,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.home_history),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            state.rockCardCount?.let { count ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onEditionCheck),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.FactCheck,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_edition_check_rock, count),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(R.string.home_edition_check_subtitle, count),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }

    if (showRules) {
        ModalBottomSheet(onDismissRequest = { showRules = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.rules_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp),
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
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun sourceDotColor(state: HomeUiState): Color = when (state.sourceStatus.availability) {
    SourceAvailability.ONLINE -> successContentColor()
    SourceAvailability.OFFLINE -> errorDotColor()
    SourceAvailability.CONNECTING -> warningContentColor()
    SourceAvailability.NOT_CONFIGURED -> warningContentColor()
}

@Composable
private fun vpnDotColor(state: HomeUiState): Color {
    if (state.preferences.wireGuardMode == WireGuardMode.OFF) return inactiveDotColor()
    return when (state.wireGuardStatus.state) {
        WireGuardTunnelState.CONNECTED -> successContentColor()
        WireGuardTunnelState.DIRECT_LOCAL -> successContentColor()
        WireGuardTunnelState.CONNECTING -> warningContentColor()
        WireGuardTunnelState.ERROR -> errorDotColor()
        WireGuardTunnelState.DISCONNECTED -> inactiveDotColor()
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
