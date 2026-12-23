package com.openmusicguessr.app.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.ErrorSanitizer
import com.openmusicguessr.app.core.common.Formatters
import com.openmusicguessr.app.core.model.WireGuardMode
import com.openmusicguessr.app.core.model.WireGuardTunnelState
import com.openmusicguessr.app.core.network.wireguard.WireGuardParseError
import com.openmusicguessr.app.ui.components.errorDotColor
import com.openmusicguessr.app.ui.components.inactiveDotColor
import com.openmusicguessr.app.ui.components.successContentColor
import com.openmusicguessr.app.ui.components.warningContentColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WireGuardScreen(
    qrConfig: String?,
    onQrConsumed: () -> Unit,
    onBack: () -> Unit,
    onScanQr: () -> Unit,
    viewModel: WireGuardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showPasteDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importFromUri(uri) }

    LaunchedEffect(qrConfig) {
        if (qrConfig != null) {
            viewModel.importConfig(qrConfig)
            onQrConsumed()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.wireguard_title)) },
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
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.wireguard_mode),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        WireGuardMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.mode == mode,
                                onClick = { viewModel.setMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index, WireGuardMode.entries.size),
                                label = {
                                    Text(
                                        text = stringResource(
                                            when (mode) {
                                                WireGuardMode.OFF -> R.string.wg_mode_off
                                                WireGuardMode.AUTO -> R.string.wg_mode_auto
                                                WireGuardMode.ALWAYS -> R.string.wg_mode_always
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
                            when (state.mode) {
                                WireGuardMode.OFF -> R.string.wireguard_mode_desc_off
                                WireGuardMode.AUTO -> R.string.wireguard_mode_desc_auto
                                WireGuardMode.ALWAYS -> R.string.wireguard_mode_desc_always
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!state.nativeAvailable) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.wireguard_native_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            // Full-width import buttons avoid cramped German text wrapping.
            OutlinedButton(
                onClick = onScanQr,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(imageVector = Icons.Rounded.QrCodeScanner, contentDescription = null)
                Spacer(modifier = Modifier.size(10.dp))
                Text(stringResource(R.string.wireguard_import_qr))
            }
            OutlinedButton(
                onClick = { fileLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(imageVector = Icons.Rounded.FileOpen, contentDescription = null)
                Spacer(modifier = Modifier.size(10.dp))
                Text(stringResource(R.string.wireguard_import_file))
            }
            OutlinedButton(
                onClick = { showPasteDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(imageVector = Icons.Rounded.ContentPaste, contentDescription = null)
                Spacer(modifier = Modifier.size(10.dp))
                Text(stringResource(R.string.wireguard_paste))
            }

            state.config?.let { config ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = config.profileName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        ProfileRow(
                            label = stringResource(R.string.wireguard_interface),
                            value = config.addressesDisplay,
                        )
                        ProfileRow(
                            label = stringResource(R.string.wireguard_endpoint),
                            value = config.endpoint,
                        )
                        ProfileRow(
                            label = stringResource(R.string.wireguard_allowed_ips),
                            value = config.allowedIpsDisplay,
                        )
                        if (config.dnsServers.isNotEmpty()) {
                            ProfileRow(
                                label = stringResource(R.string.wireguard_dns),
                                value = config.dnsDisplay,
                            )
                        }
                        ProfileRow(
                            label = stringResource(R.string.wireguard_mtu),
                            value = config.mtu.toString(),
                        )
                    }
                }
            }

            val dotColor = when (state.status.state) {
                WireGuardTunnelState.CONNECTED -> successContentColor()
                WireGuardTunnelState.DIRECT_LOCAL -> successContentColor()
                WireGuardTunnelState.CONNECTING -> warningContentColor()
                WireGuardTunnelState.ERROR -> errorDotColor()
                WireGuardTunnelState.DISCONNECTED -> inactiveDotColor()
            }
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.wireguard_status),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(dotColor, CircleShape),
                        )
                        Text(
                            text = statusLabel(state.status.state),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    state.status.activeEndpoint?.let {
                        ProfileRow(
                            label = stringResource(R.string.wireguard_active_endpoint),
                            value = it,
                        )
                    }
                    state.status.errorMessageRes?.let { messageRes ->
                        Text(
                            text = stringResource(
                                messageRes,
                                *state.status.errorMessageArgs.toTypedArray(),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    ProfileRow(
                        label = stringResource(R.string.wireguard_last_handshake),
                        value = handshakeText(state.status.lastHandshakeEpochSec),
                    )
                    ProfileRow(
                        label = stringResource(R.string.wireguard_traffic),
                        value = stringResource(
                            R.string.wireguard_traffic_format,
                            Formatters.formatBytes(state.status.rxBytes),
                            Formatters.formatBytes(state.status.txBytes),
                        ),
                    )
                }
            }

            if (state.config == null) {
                Text(
                    text = stringResource(R.string.wireguard_no_profile),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Button(
                onClick = viewModel::testConnection,
                enabled = state.config != null && !state.busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(10.dp))
                }
                Text(stringResource(R.string.wireguard_test))
            }
            if (state.config != null) {
                TextButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.wireguard_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            state.message?.let { message ->
                val isError = message is WireGuardMessage.ImportFailure ||
                    message is WireGuardMessage.TestFailure ||
                    message == WireGuardMessage.ImportEmpty ||
                    message == WireGuardMessage.ProfileRequired
                val text = when (message) {
                    WireGuardMessage.ImportSuccess -> stringResource(R.string.wireguard_import_success)
                    WireGuardMessage.ImportEmpty -> stringResource(R.string.wireguard_import_empty)
                    WireGuardMessage.ProfileRequired -> stringResource(R.string.wireguard_profile_required)
                    is WireGuardMessage.ImportFailure -> message.reason?.let {
                        stringResource(wireGuardParseErrorRes(it))
                    } ?: stringResource(
                        R.string.wireguard_import_failure,
                        ErrorSanitizer.sanitize(message.detail).orEmpty(),
                    )

                    is WireGuardMessage.TestSuccess -> stringResource(
                        message.messageRes,
                        *message.args.toTypedArray(),
                    )

                    is WireGuardMessage.TestFailure -> stringResource(
                        message.messageRes,
                        *message.args.toTypedArray(),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text(stringResource(R.string.wireguard_paste_title)) },
            text = {
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    placeholder = { Text(stringResource(R.string.wireguard_paste_hint)) },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.importConfig(pasteText)
                        pasteText = ""
                        showPasteDialog = false
                    },
                ) {
                    Text(stringResource(R.string.wireguard_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.wireguard_delete_title)) },
            text = { Text(stringResource(R.string.wireguard_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteProfile()
                        showDeleteDialog = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProfileRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.55f),
        )
    }
}

@Composable
private fun wireGuardParseErrorRes(error: WireGuardParseError): Int = when (error) {
    WireGuardParseError.EMPTY -> R.string.wireguard_error_empty
    WireGuardParseError.MISSING_PRIVATE_KEY -> R.string.wireguard_error_missing_private_key
    WireGuardParseError.INVALID_PRIVATE_KEY -> R.string.wireguard_error_invalid_private_key
    WireGuardParseError.MISSING_ADDRESS -> R.string.wireguard_error_missing_address
    WireGuardParseError.INVALID_ADDRESS -> R.string.wireguard_error_invalid_address
    WireGuardParseError.MISSING_PEER_PUBLIC_KEY -> R.string.wireguard_error_missing_public_key
    WireGuardParseError.INVALID_PEER_PUBLIC_KEY -> R.string.wireguard_error_invalid_public_key
    WireGuardParseError.INVALID_PRESHARED_KEY -> R.string.wireguard_error_invalid_preshared_key
    WireGuardParseError.MISSING_ENDPOINT -> R.string.wireguard_error_missing_endpoint
    WireGuardParseError.INVALID_ENDPOINT -> R.string.wireguard_error_invalid_endpoint
    WireGuardParseError.INVALID_ALLOWED_IPS -> R.string.wireguard_error_invalid_allowed_ips
}

@Composable
private fun statusLabel(status: WireGuardTunnelState): String = stringResource(
    when (status) {
        WireGuardTunnelState.DISCONNECTED -> R.string.wireguard_state_disconnected
        WireGuardTunnelState.DIRECT_LOCAL -> R.string.wireguard_state_direct
        WireGuardTunnelState.CONNECTING -> R.string.wireguard_state_connecting
        WireGuardTunnelState.CONNECTED -> R.string.wireguard_state_connected
        WireGuardTunnelState.ERROR -> R.string.wireguard_state_error
    },
)

@Composable
private fun handshakeText(lastHandshakeEpochSec: Long): String {
    if (lastHandshakeEpochSec <= 0L) return stringResource(R.string.wireguard_handshake_never)
    val nowSec = System.currentTimeMillis() / 1000L
    val age = (nowSec - lastHandshakeEpochSec).coerceAtLeast(0L)
    return stringResource(R.string.wireguard_seconds_ago, age.toInt())
}
