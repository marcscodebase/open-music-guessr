package com.openmusicguessr.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.model.AppLanguage
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.TriggerMode

@OptIn(ExperimentalMaterial3Api::class)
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.gameplay_trigger),
                style = MaterialTheme.typography.titleMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TriggerMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = prefs.triggerMode == mode,
                        onClick = { viewModel.setTriggerMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, TriggerMode.entries.size),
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
                text = stringResource(R.string.gameplay_countdown),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5).forEach { seconds ->
                    FilterChip(
                        selected = prefs.countdownSeconds == seconds,
                        onClick = { viewModel.setCountdownSeconds(seconds) },
                        label = { Text(stringResource(R.string.seconds_format, seconds)) },
                    )
                }
            }

            Text(
                text = stringResource(R.string.gameplay_duration),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            )
                        },
                    )
                }
            }

            Text(
                text = stringResource(R.string.gameplay_intro_skip),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30).forEach { seconds ->
                    FilterChip(
                        selected = prefs.introSkipSeconds == seconds,
                        onClick = { viewModel.setIntroSkipSeconds(seconds) },
                        label = { Text(stringResource(R.string.gameplay_intro_skip_value, seconds)) },
                    )
                }
            }

            ToggleRow(
                title = stringResource(R.string.gameplay_launch_scanner),
                checked = prefs.launchDirectlyToScanner,
                onCheckedChange = viewModel::setLaunchDirectly,
            )
            ToggleRow(
                title = stringResource(R.string.gameplay_pause_flip),
                checked = prefs.pauseOnFlipUp,
                onCheckedChange = viewModel::setPauseOnFlipUp,
            )
            ToggleRow(
                title = stringResource(R.string.gameplay_keep_screen),
                checked = prefs.keepScreenOn,
                onCheckedChange = viewModel::setKeepScreenOn,
            )
            ToggleRow(
                title = stringResource(R.string.gameplay_haptics),
                checked = prefs.hapticsEnabled,
                onCheckedChange = viewModel::setHaptics,
            )

            Text(
                text = stringResource(R.string.gameplay_default_region),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "de" to R.string.gameplay_region_de,
                    "nl" to R.string.gameplay_region_nl,
                    "us" to R.string.gameplay_region_us,
                    "uk" to R.string.gameplay_region_uk,
                ).forEach { (code, label) ->
                    FilterChip(
                        selected = prefs.defaultRegionLang == code,
                        onClick = { viewModel.setDefaultRegion(code) },
                        label = { Text(stringResource(label)) },
                    )
                }
            }

            Text(
                text = stringResource(R.string.gameplay_language),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            )
                        },
                    )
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
