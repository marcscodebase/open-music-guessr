package com.openmusicguessr.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.ErrorSanitizer
import com.openmusicguessr.app.core.model.NavidromeFormat
import com.openmusicguessr.app.core.source.api.SourceScopeFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavidromeConfigScreen(
    onBack: () -> Unit,
    viewModel: NavidromeConfigViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var formatOpen by remember { mutableStateOf(false) }
    var playlistOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.navidrome_title)) },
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
            OutlinedTextField(
                value = state.serverUrl,
                onValueChange = viewModel::onServerUrlChange,
                label = { Text(stringResource(R.string.server_url)) },
                placeholder = { Text(stringResource(R.string.server_url_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.username,
                onValueChange = viewModel::onUsernameChange,
                label = { Text(stringResource(R.string.username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.password,
                onValueChange = viewModel::onPasswordChange,
                label = { Text(stringResource(R.string.password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )

            Box {
                OutlinedButton(
                    onClick = { formatOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.navidrome_format) + ": " + formatLabel(state.format),
                        modifier = Modifier.weight(1f),
                    )
                }
                DropdownMenu(expanded = formatOpen, onDismissRequest = { formatOpen = false }) {
                    NavidromeFormat.entries.forEach { format ->
                        DropdownMenuItem(
                            text = { Text(formatLabel(format)) },
                            onClick = {
                                viewModel.onFormatChange(format)
                                formatOpen = false
                            },
                        )
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = {
                        viewModel.loadPlaylists()
                        playlistOpen = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.navidrome_scope) + ": " +
                            (state.playlistName ?: stringResource(R.string.jellyfin_scope_all)),
                        modifier = Modifier.weight(1f),
                    )
                }
                DropdownMenu(expanded = playlistOpen, onDismissRequest = { playlistOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.jellyfin_scope_all)) },
                        onClick = {
                            viewModel.onPlaylistSelected(null)
                            playlistOpen = false
                        },
                    )
                    state.playlists.forEach { scope: SourceScopeFilter ->
                        DropdownMenuItem(
                            text = { Text(scope.name) },
                            onClick = {
                                viewModel.onPlaylistSelected(scope)
                                playlistOpen = false
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.search_whole_server_fallback),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.search_whole_server_fallback_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(
                    checked = state.searchWholeServerFallback,
                    onCheckedChange = viewModel::setSearchWholeServerFallback,
                )
            }

            if (state.playlistLoadFailed) {
                Text(
                    text = stringResource(R.string.navidrome_no_playlists),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.statusMessage?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            state.error?.let { error ->
                val message = when (error) {
                    NavidromeConfigError.INVALID_URL -> stringResource(R.string.navidrome_invalid_url)
                    NavidromeConfigError.CREDENTIALS_REQUIRED ->
                        stringResource(R.string.navidrome_credentials_required)

                    NavidromeConfigError.LOGIN_FAILED ->
                        stringResource(R.string.navidrome_login_failed, ErrorSanitizer.sanitize(state.errorDetail).orEmpty())

                    NavidromeConfigError.CONNECTION_FAILED ->
                        stringResource(R.string.navidrome_test_failure, ErrorSanitizer.sanitize(state.errorDetail).orEmpty())
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.saved) {
                Text(
                    text = stringResource(R.string.navidrome_saved),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::testConnection,
                    enabled = !state.busy && state.signedIn,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Text(stringResource(R.string.navidrome_test))
                }
                Button(
                    onClick = viewModel::saveOrAuthenticate,
                    enabled = !state.busy,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Text(
                        stringResource(
                            if (state.signedIn) R.string.action_save else R.string.jellyfin_use_password,
                        ),
                    )
                }
            }

            if (state.signedIn) {
                TextButton(onClick = viewModel::signOut) {
                    Text(stringResource(R.string.navidrome_sign_out))
                }
            }
        }
    }
}

@Composable
private fun formatLabel(format: NavidromeFormat): String = stringResource(
    when (format) {
        NavidromeFormat.RAW -> R.string.format_raw
        NavidromeFormat.MP3_320 -> R.string.quality_320
        NavidromeFormat.MP3_192 -> R.string.quality_192
        NavidromeFormat.MP3_128 -> R.string.quality_128
        NavidromeFormat.OPUS_128 -> R.string.format_opus
    },
)
