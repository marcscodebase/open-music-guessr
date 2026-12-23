package com.openmusicguessr.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.ui.components.errorDotColor
import com.openmusicguessr.app.ui.components.inactiveDotColor
import com.openmusicguessr.app.ui.components.successContentColor
import com.openmusicguessr.app.ui.components.warningContentColor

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

    LaunchedEffect(Unit) {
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.sources_active),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.sources_active_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(uiState.rows, key = { it.id }) { row ->
                val configure = when (row.id) {
                    "local" -> onConfigureLocal
                    "jellyfin" -> onConfigureJellyfin
                    "navidrome" -> onConfigureNavidrome
                    else -> null
                }
                val icon = when (row.id) {
                    "jellyfin" -> Icons.Rounded.Dns
                    "navidrome" -> Icons.Rounded.LibraryMusic
                    else -> Icons.Rounded.MusicNote
                }
                val dotColor = when (row.status.availability) {
                    SourceAvailability.ONLINE -> successContentColor()
                    SourceAvailability.OFFLINE -> errorDotColor()
                    SourceAvailability.CONNECTING -> warningContentColor()
                    SourceAvailability.NOT_CONFIGURED -> inactiveDotColor()
                }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (row.isActive) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = configure != null) { configure?.invoke() },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RadioButton(
                                selected = row.isActive,
                                onClick = { viewModel.setActiveSource(row.id) },
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (row.isActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (row.isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(row.labelRes),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(dotColor, CircleShape),
                                    )
                                    Text(
                                        text = statusText(row),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (configure != null) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.action_configure),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!row.isActive) {
                            FilterChip(
                                selected = row.isFallback,
                                onClick = { viewModel.setFallback(row.id, !row.isFallback) },
                                label = { Text(stringResource(R.string.sources_fallback)) },
                                modifier = Modifier.padding(start = 52.dp, top = 6.dp),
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
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun statusText(row: SourceRow): String = when (row.status.availability) {
    SourceAvailability.NOT_CONFIGURED -> stringResource(R.string.not_configured)
    SourceAvailability.CONNECTING -> stringResource(R.string.status_loading)
    SourceAvailability.OFFLINE -> stringResource(R.string.sources_offline)
    SourceAvailability.ONLINE ->
        row.status.trackCount?.let {
            stringResource(R.string.sources_songs_count, it)
        } ?: stringResource(R.string.sources_connected)
}
