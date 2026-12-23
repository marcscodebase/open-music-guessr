package com.openmusicguessr.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicSourcesScreen(
    onBack: () -> Unit,
    onConfigureLocal: () -> Unit,
    onConfigureJellyfin: () -> Unit,
    onConfigureNavidrome: () -> Unit,
    viewModel: MusicSourcesViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshStatuses()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sources_title)) },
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.sources_active),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.sources_active_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items(uiState.rows, key = { it.id }) { row ->
                val configure = when (row.id) {
                    "local" -> onConfigureLocal
                    "jellyfin" -> onConfigureJellyfin
                    "navidrome" -> onConfigureNavidrome
                    else -> null
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = row.isActive,
                                onClick = { viewModel.setActiveSource(row.id) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(row.labelRes),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = statusText(row),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { configure?.invoke() }, enabled = configure != null) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.action_configure),
                                )
                            }
                        }
                        if (!row.isActive) {
                            FilterChip(
                                selected = row.isFallback,
                                onClick = { viewModel.setFallback(row.id, !row.isFallback) },
                                label = { Text(stringResource(R.string.sources_fallback)) },
                                modifier = Modifier.padding(start = 48.dp, top = 4.dp),
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.sources_extension_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun statusText(row: SourceRow): String = when (row.status.availability) {
    com.openmusicguessr.app.core.model.SourceAvailability.NOT_CONFIGURED ->
        stringResource(R.string.not_configured)

    com.openmusicguessr.app.core.model.SourceAvailability.CONNECTING ->
        stringResource(R.string.status_loading)

    com.openmusicguessr.app.core.model.SourceAvailability.OFFLINE ->
        stringResource(R.string.sources_offline)

    com.openmusicguessr.app.core.model.SourceAvailability.ONLINE ->
        row.status.trackCount?.let {
            stringResource(R.string.sources_songs_count, it)
        } ?: stringResource(R.string.sources_connected)
}
