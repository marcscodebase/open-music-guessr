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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.ErrorSanitizer
import com.openmusicguessr.app.core.model.JellyfinAuthMode
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.source.api.SourceScopeFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JellyfinConfigScreen(
    onBack: () -> Unit,
    viewModel: JellyfinConfigViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var qualityOpen by remember { mutableStateOf(false) }
    var scopeOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.jellyfin_title)) },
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
                placeholder = { Text(stringResource(R.string.jellyfin_server_url_hint)) },
                supportingText = { Text(stringResource(R.string.jellyfin_server_url_scheme_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            TabRow(selectedTabIndex = if (state.authMode == JellyfinAuthMode.PASSWORD) 0 else 1) {
                Tab(
                    selected = state.authMode == JellyfinAuthMode.PASSWORD,
                    onClick = { viewModel.onAuthModeChange(JellyfinAuthMode.PASSWORD) },
                    text = { Text(stringResource(R.string.jellyfin_use_password)) },
                )
                Tab(
                    selected = state.authMode == JellyfinAuthMode.QUICK_CONNECT,
                    onClick = { viewModel.onAuthModeChange(JellyfinAuthMode.QUICK_CONNECT) },
                    text = { Text(stringResource(R.string.jellyfin_use_quick_connect)) },
                )
            }

            if (state.authMode == JellyfinAuthMode.PASSWORD) {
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
            } else {
                Text(
                    text = stringResource(R.string.jellyfin_quick_connect_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val code = state.quickConnectCode
                if (code != null) {
                    Text(
                        text = stringResource(R.string.jellyfin_quick_connect_code_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = code,
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.jellyfin_quick_connect_waiting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = viewModel::cancelQuickConnect,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.jellyfin_quick_connect_cancel))
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = { qualityOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.jellyfin_quality) + ": " + qualityLabel(state.quality),
                        modifier = Modifier.weight(1f),
                    )
                }
                DropdownMenu(expanded = qualityOpen, onDismissRequest = { qualityOpen = false }) {
                    StreamingQuality.entries.forEach { quality ->
                        DropdownMenuItem(
                            text = { Text(qualityLabel(quality)) },
                            onClick = {
                                viewModel.onQualityChange(quality)
                                qualityOpen = false
                            },
                        )
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = {
                        viewModel.loadScopes()
                        scopeOpen = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.jellyfin_scope) + ": " +
                            (state.scopeName ?: stringResource(R.string.jellyfin_scope_all)),
                        modifier = Modifier.weight(1f),
                    )
                }
                DropdownMenu(expanded = scopeOpen, onDismissRequest = { scopeOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.jellyfin_scope_all)) },
                        onClick = {
                            viewModel.onScopeSelected(null)
                            scopeOpen = false
                        },
                    )
                    state.scopes.forEach { scope: SourceScopeFilter ->
                        DropdownMenuItem(
                            text = { Text(scope.name) },
                            onClick = {
                                viewModel.onScopeSelected(scope)
                                scopeOpen = false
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

            if (state.scopeLoadFailed) {
                Text(
                    text = stringResource(R.string.jellyfin_scope_load_failed),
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
                    JellyfinConfigError.INVALID_URL -> stringResource(R.string.jellyfin_invalid_url)
                    JellyfinConfigError.CREDENTIALS_REQUIRED ->
                        stringResource(R.string.jellyfin_credentials_required)

                    JellyfinConfigError.LOGIN_FAILED ->
                        stringResource(R.string.jellyfin_login_failed, ErrorSanitizer.sanitize(state.errorDetail).orEmpty())

                    JellyfinConfigError.CONNECTION_FAILED ->
                        stringResource(R.string.jellyfin_test_failure, ErrorSanitizer.sanitize(state.errorDetail).orEmpty())

                    JellyfinConfigError.QUICK_CONNECT_DISABLED ->
                        stringResource(R.string.jellyfin_quick_connect_disabled)

                    JellyfinConfigError.QUICK_CONNECT_FAILED ->
                        stringResource(
                            R.string.jellyfin_quick_connect_failed,
                            ErrorSanitizer.sanitize(state.errorDetail).orEmpty(),
                        )

                    JellyfinConfigError.QUICK_CONNECT_EXPIRED ->
                        stringResource(R.string.jellyfin_quick_connect_expired)
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.saved) {
                Text(
                    text = stringResource(R.string.jellyfin_saved),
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
                    Text(stringResource(R.string.jellyfin_test))
                }
                Button(
                    onClick = viewModel::saveOrAuthenticate,
                    enabled = !state.busy && !state.quickConnectWaiting,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                ) {
                    Text(
                        stringResource(
                            when {
                                state.signedIn -> R.string.action_save
                                state.authMode == JellyfinAuthMode.PASSWORD ->
                                    R.string.jellyfin_login_action

                                else -> R.string.jellyfin_quick_connect_start
                            },
                        ),
                    )
                }
            }

            if (state.signedIn) {
                TextButton(onClick = viewModel::signOut) {
                    Text(stringResource(R.string.jellyfin_sign_out))
                }
            }

            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.status_loading),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun qualityLabel(quality: StreamingQuality): String = stringResource(
    when (quality) {
        StreamingQuality.DIRECT -> R.string.quality_direct
        StreamingQuality.MP3_320 -> R.string.quality_320
        StreamingQuality.MP3_192 -> R.string.quality_192
        StreamingQuality.MP3_128 -> R.string.quality_128
    },
)
