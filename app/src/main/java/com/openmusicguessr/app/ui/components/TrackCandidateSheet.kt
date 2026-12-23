package com.openmusicguessr.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.Formatters
import com.openmusicguessr.app.core.matching.ScoredTrack
import com.openmusicguessr.app.core.source.api.SourceTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackCandidateSheet(
    candidates: List<ScoredTrack>,
    loading: Boolean,
    error: String?,
    previewTrackId: String?,
    onPreview: (SourceTrack) -> Unit,
    onStopPreview: () -> Unit,
    onSave: (SourceTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.candidates_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            if (loading) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    Text(text = stringResource(R.string.candidates_searching))
                }
            }
            error?.let {
                Text(
                    text = stringResource(R.string.candidates_error, it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!loading && candidates.isEmpty()) {
                Text(
                    text = stringResource(R.string.candidates_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(candidates, key = { it.track.trackId }) { scored ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = scored.track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = listOfNotNull(
                                        scored.track.artist.takeIf { it.isNotBlank() },
                                        scored.track.year?.toString(),
                                        scored.track.album,
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.candidates_score,
                                        Formatters.formatPercentage(scored.score),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (previewTrackId == scored.track.trackId) {
                                        onStopPreview()
                                    } else {
                                        onPreview(scored.track)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (previewTrackId == scored.track.trackId) {
                                        Icons.Filled.Stop
                                    } else {
                                        Icons.Filled.PlayArrow
                                    },
                                    contentDescription = stringResource(
                                        if (previewTrackId == scored.track.trackId) {
                                            R.string.candidates_stop_preview
                                        } else {
                                            R.string.candidates_preview
                                        },
                                    ),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onSave(scored.track) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.candidates_save))
                        }
                    }
                }
            }
        }
    }
}
