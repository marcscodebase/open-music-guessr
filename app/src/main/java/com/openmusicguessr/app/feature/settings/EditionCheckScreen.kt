package com.openmusicguessr.app.feature.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.Formatters
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.ui.components.TrackCandidateSheet
import com.openmusicguessr.app.ui.theme.Amber
import com.openmusicguessr.app.ui.theme.ElectricCyan
import com.openmusicguessr.app.ui.theme.ErrorRed
import com.openmusicguessr.app.ui.theme.SuccessGreen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditionCheckScreen(
    onBack: () -> Unit,
    viewModel: EditionCheckViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val editions by viewModel.editions.collectAsStateWithLifecycle()
    var editionMenuOpen by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf<MatchQuality?>(null) }

    val selectedEdition = editions.firstOrNull { it.sku == state.selectedSku }
    val visibleRows = remember(state.rows, activeFilter) {
        if (activeFilter == null) state.rows else state.rows.filter { it.checked && it.quality == activeFilter }
    }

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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ExposedDropdownMenuBox(
                    expanded = editionMenuOpen,
                    onExpandedChange = { if (!state.isChecking) editionMenuOpen = it },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = selectedEdition?.let {
                            stringResource(R.string.edition_with_count, it.name, it.cardCount)
                        } ?: stringResource(R.string.status_loading),
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        enabled = !state.isChecking,
                        label = { Text(stringResource(R.string.edition_check_edition)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = editionMenuOpen)
                        },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = editionMenuOpen,
                        onDismissRequest = { editionMenuOpen = false },
                        modifier = Modifier.heightIn(max = 320.dp),
                    ) {
                        editions.forEach { edition ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.edition_with_count,
                                            edition.name,
                                            edition.cardCount,
                                        ),
                                    )
                                },
                                onClick = {
                                    activeFilter = null
                                    viewModel.selectEdition(edition.sku)
                                    editionMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }

            item {
                if (state.isChecking) {
                    OutlinedButton(
                        onClick = viewModel::cancelCheck,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    ) {
                        Text(stringResource(R.string.edition_check_cancel))
                    }
                } else {
                    Button(
                        onClick = {
                            activeFilter = null
                            viewModel.startCheck()
                        },
                        enabled = state.rows.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    ) {
                        Text(stringResource(R.string.edition_check_start))
                    }
                }
            }

            if (state.isChecking || state.progress > 0) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = {
                                if (state.total == 0) 0f
                                else state.progress.toFloat() / state.total.toFloat()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(50)),
                        )
                        Text(
                            text = stringResource(
                                R.string.edition_check_progress,
                                state.progress,
                                state.total,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.rows.isNotEmpty() && (state.progress > 0 || state.isChecking)) {
                item {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = activeFilter == null,
                            onClick = { activeFilter = null },
                            label = {
                                Text(
                                    "${stringResource(R.string.edition_check_filter_all)} ${state.rows.size}",
                                    maxLines = 1,
                                )
                            },
                        )
                        FilterChip(
                            selected = activeFilter == MatchQuality.EXACT,
                            onClick = {
                                activeFilter = if (activeFilter == MatchQuality.EXACT) null else MatchQuality.EXACT
                            },
                            label = {
                                Text("${stringResource(R.string.edition_check_exact)} ${state.exactCount}", maxLines = 1)
                            },
                        )
                        FilterChip(
                            selected = activeFilter == MatchQuality.FUZZY,
                            onClick = {
                                activeFilter = if (activeFilter == MatchQuality.FUZZY) null else MatchQuality.FUZZY
                            },
                            label = {
                                Text("${stringResource(R.string.edition_check_fuzzy)} ${state.fuzzyCount}", maxLines = 1)
                            },
                        )
                        FilterChip(
                            selected = activeFilter == MatchQuality.MISSING,
                            onClick = {
                                activeFilter = if (activeFilter == MatchQuality.MISSING) null else MatchQuality.MISSING
                            },
                            label = {
                                Text("${stringResource(R.string.edition_check_missing)} ${state.missingCount}", maxLines = 1)
                            },
                        )
                        FilterChip(
                            selected = activeFilter == MatchQuality.MANUAL_OVERRIDE,
                            onClick = {
                                activeFilter = if (activeFilter == MatchQuality.MANUAL_OVERRIDE) {
                                    null
                                } else {
                                    MatchQuality.MANUAL_OVERRIDE
                                }
                            },
                            label = {
                                Text("${stringResource(R.string.edition_check_manual)} ${state.manualCount}", maxLines = 1)
                            },
                        )
                    }
                }
                if (state.progress > 0 && state.missingCount > 0) {
                    item {
                        OutlinedButton(
                            onClick = {
                                val csv = viewModel.exportMissingCsv(
                                    context.getString(R.string.edition_check_export_header),
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(
                                        Intent.EXTRA_SUBJECT,
                                        context.getString(R.string.edition_check_export_subject),
                                    )
                                    putExtra(Intent.EXTRA_TEXT, csv)
                                }
                                context.startActivity(Intent.createChooser(intent, null))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(imageVector = Icons.Rounded.Share, contentDescription = null)
                            Text(
                                text = stringResource(R.string.edition_check_export),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }

            state.error?.let { error ->
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = when (error) {
                                    EditionCheckError.NO_SOURCE ->
                                        stringResource(R.string.scanner_no_source_configured)

                                    EditionCheckError.SOURCE_NOT_CONFIGURED ->
                                        stringResource(R.string.not_configured)

                                    EditionCheckError.CARD_LOAD_FAILED ->
                                        stringResource(R.string.edition_check_no_data)
                                },
                                color = MaterialTheme.colorScheme.onErrorContainer,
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

            items(visibleRows, key = { it.card.cardNumber }) { row ->
                val isPreviewing = row.matchedTrackId != null && state.previewTrackId == row.matchedTrackId
                val badgeColor = when (row.quality) {
                    MatchQuality.EXACT -> SuccessGreen
                    MatchQuality.FUZZY -> Amber
                    MatchQuality.MISSING -> ErrorRed
                    MatchQuality.MANUAL_OVERRIDE -> ElectricCyan
                    MatchQuality.OFFLINE -> ElectricCyan
                }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.edition_check_card,
                                        row.card.cardNumber,
                                    ) + " · " + row.card.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = listOfNotNull(
                                        row.card.artist,
                                        row.card.year?.toString()
                                            ?: stringResource(R.string.edition_check_year_unknown),
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                row.matchedLabel?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            if (row.matchedTrackId != null) {
                                FilledTonalIconButton(onClick = { viewModel.preview(row.card) }) {
                                    Icon(
                                        imageVector = if (isPreviewing) {
                                            Icons.Rounded.Stop
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = stringResource(
                                            if (isPreviewing) {
                                                R.string.candidates_stop_preview
                                            } else {
                                                R.string.edition_check_preview
                                            },
                                        ),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (row.checked) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = badgeColor.copy(alpha = 0.2f),
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Text(
                                        text = qualityLabel(row.quality) + " · " +
                                            stringResource(
                                                R.string.edition_check_score,
                                                Formatters.formatPercentage(row.score),
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeTextColor(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            TextButton(onClick = { viewModel.openCandidates(row.card) }) {
                                Text(
                                    text = stringResource(R.string.edition_check_change),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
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
private fun badgeTextColor(): Color = MaterialTheme.colorScheme.onSurface

@Composable
private fun qualityLabel(quality: MatchQuality): String = stringResource(
    when (quality) {
        MatchQuality.EXACT -> R.string.edition_check_exact
        MatchQuality.FUZZY -> R.string.edition_check_fuzzy
        MatchQuality.MISSING -> R.string.edition_check_missing
        MatchQuality.MANUAL_OVERRIDE -> R.string.edition_check_manual
        MatchQuality.OFFLINE -> R.string.player_match_offline
    },
)
