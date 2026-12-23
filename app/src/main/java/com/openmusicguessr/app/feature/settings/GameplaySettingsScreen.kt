package com.openmusicguessr.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.model.AppLanguage
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.ui.components.SectionHeader

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GameplaySettingsScreen(
    onBack: () -> Unit,
    viewModel: GameplaySettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.gameplay_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(stringResource(R.string.gameplay_section_playback))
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
                        text = stringResource(R.string.gameplay_trigger),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        TriggerMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = prefs.triggerMode == mode,
                                onClick = { viewModel.setTriggerMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index, TriggerMode.entries.size),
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
                        text = stringResource(R.string.gameplay_countdown),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(3, 5).forEach { seconds ->
                            FilterChip(
                                selected = prefs.countdownSeconds == seconds,
                                onClick = { viewModel.setCountdownSeconds(seconds) },
                                label = {
                                    Text(stringResource(R.string.seconds_format, seconds), maxLines = 1)
                                },
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.gameplay_duration),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DurationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.durationMode == mode,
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
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.gameplay_intro_skip),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(0, 15, 30).forEach { seconds ->
                            FilterChip(
                                selected = prefs.introSkipSeconds == seconds,
                                onClick = { viewModel.setIntroSkipSeconds(seconds) },
                                label = {
                                    Text(
                                        stringResource(R.string.gameplay_intro_skip_value, seconds),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.gameplay_section_behavior))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    ToggleRow(
                        title = stringResource(R.string.gameplay_launch_scanner),
                        checked = prefs.launchDirectlyToScanner,
                        onCheckedChange = viewModel::setLaunchDirectly,
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(R.string.gameplay_pause_flip),
                        checked = prefs.pauseOnFlipUp,
                        onCheckedChange = viewModel::setPauseOnFlipUp,
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(R.string.gameplay_keep_screen),
                        checked = prefs.keepScreenOn,
                        onCheckedChange = viewModel::setKeepScreenOn,
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(R.string.gameplay_haptics),
                        checked = prefs.hapticsEnabled,
                        onCheckedChange = viewModel::setHaptics,
                    )
                }
            }

            SectionHeader(stringResource(R.string.gameplay_section_region_language))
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
                        text = stringResource(R.string.gameplay_default_region),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            "de" to R.string.gameplay_region_de,
                            "nl" to R.string.gameplay_region_nl,
                            "us" to R.string.gameplay_region_us,
                            "uk" to R.string.gameplay_region_uk,
                        ).forEach { (code, label) ->
                            FilterChip(
                                selected = prefs.defaultRegionLang == code,
                                onClick = { viewModel.setDefaultRegion(code) },
                                label = { Text(stringResource(label), maxLines = 1) },
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.gameplay_language),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppLanguage.entries.forEach { language ->
                            FilterChip(
                                selected = prefs.appLanguage == language,
                                onClick = { viewModel.setLanguage(language) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (language) {
                                                AppLanguage.SYSTEM -> R.string.language_system
                                                AppLanguage.GERMAN -> R.string.language_de
                                                AppLanguage.ENGLISH -> R.string.language_en
                                            },
                                        ),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
