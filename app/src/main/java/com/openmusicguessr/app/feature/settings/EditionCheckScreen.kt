package com.openmusicguessr.app.feature.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.Formatters
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.ui.components.TrackCandidateSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditionCheckScreen(
    onBack: () -> Unit,
    viewModel: EditionCheckViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val editions by viewModel.editions.collectAsStateWithLifecycle()
    var editionMenuOpen by remember { mutableStateOf(false) }

    val selectedEdition = editions.firstOrNull { it.sku == state.selectedSku }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.edition_check_title)) },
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Box {
                    OutlinedButton(
                        onClick = { editionMenuOpen = true },
                        enabled = !state.isChecking,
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
                        expanded = editionMenuOpen,
                        onDismissRequest = { editionMenuOpen = false },
                    ) {
                        editions.forEach { edition ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edition_with_count, edition.name, edition.cardCount)) },
                                onClick = {
                                    viewModel.selectEdition(edition.sku)
                                    editionMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = viewModel::startCheck,
                    enabled = !state.isChecking && state.rows.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(stringResource(R.string.edition_check_start))
                }
            }

            if (state.isChecking || state.total > 0) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = {
                                if (state.total == 0) 0f
                                else state.progress.toFloat() / state.total.toFloat()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(
                                R.string.edition_check_progress,
                                state.progress,
                                state.total,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.rows.isNotEmpty() && (state.progress > 0 || state.isChecking)) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    stringResource(R.string.edition_check_exact) +
                                        " ${state.exactCount}",
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    stringResource(R.string.edition_check_fuzzy) +
                                        " ${state.fuzzyCount}",
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    stringResource(R.string.edition_check_missing) +
                                        " ${state.missingCount}",
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    stringResource(R.string.edition_check_manual) +
                                        " ${state.manualCount}",
                                )
                            },
                        )
                    }
                }
                if (state.progress > 0) item {
                    OutlinedButton(
                        onClick = {
                            val csv = viewModel.exportMissingCsv(context.getString(R.string.edition_check_export_header))
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.edition_check_export_subject))
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(intent, null))
                        },
                        enabled = state.missingCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.edition_check_export))
                    }
                }
            }

            state.error?.let { error ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = when (error) {
                                EditionCheckError.NO_SOURCE ->
                                    stringResource(R.string.scanner_no_source_configured)

                                EditionCheckError.SOURCE_NOT_CONFIGURED ->
                                    stringResource(R.string.not_configured)

                                EditionCheckError.CARD_LOAD_FAILED ->
                                    stringResource(R.string.edition_check_no_data)
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (error == EditionCheckError.CARD_LOAD_FAILED) {
                            TextButton(onClick = viewModel::refreshCardLoad) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }
            }

            if (!state.isChecking && state.progress == 0) {
                item {
                    Text(
                        text = stringResource(R.string.edition_check_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(state.rows, key = { it.card.cardNumber }) { row ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        R.string.edition_check_card,
                                        row.card.cardNumber,
                                    ) + " · " + row.card.title,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = listOfNotNull(
                                        row.card.artist,
                                        row.card.year?.toString()
                                            ?: stringResource(R.string.edition_check_year_unknown),
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = row.matchedLabel ?: "—",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    text = qualityLabel(row.quality) + " · " +
                                        stringResource(
                                            R.string.edition_check_score,
                                            Formatters.formatPercentage(row.score),
                                        ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            IconButton(onClick = { viewModel.preview(row.card) }) {
                                Icon(
                                    imageVector = if (
                                        row.matchedTrackId != null &&
                                        state.previewTrackId == row.matchedTrackId
                                    ) {
                                        Icons.Filled.Stop
                                    } else {
                                        Icons.Filled.PlayArrow
                                    },
                                    contentDescription = stringResource(R.string.edition_check_preview),
                                )
                            }
                        }
                        TextButton(onClick = { viewModel.openCandidates(row.card) }) {
                            Text(stringResource(R.string.edition_check_change))
                        }
                    }
                }
            }
        }
    }

    state.candidateCard?.let {
        TrackCandidateSheet(
            candidates = state.candidates,
            loading = state.candidatesLoading,
            error = null,
            previewTrackId = state.previewTrackId,
            onPreview = viewModel::previewCandidate,
            onStopPreview = viewModel::stopPreview,
            onSave = viewModel::saveOverride,
            onDismiss = viewModel::dismissCandidates,
        )
    }
}

@Composable
private fun qualityLabel(quality: MatchQuality): String = stringResource(
    when (quality) {
        MatchQuality.EXACT -> R.string.edition_check_exact
        MatchQuality.FUZZY -> R.string.edition_check_fuzzy
        MatchQuality.MISSING -> R.string.edition_check_missing
        MatchQuality.MANUAL_OVERRIDE -> R.string.edition_check_manual
    },
)
