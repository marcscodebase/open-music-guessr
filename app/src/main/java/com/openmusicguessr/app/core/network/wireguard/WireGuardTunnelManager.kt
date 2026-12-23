package com.openmusicguessr.app.core.network.wireguard

import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.ApplicationScope
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.datastore.WireGuardConfigStore
import com.openmusicguessr.app.core.model.MediaServerProbeTarget
import com.openmusicguessr.app.core.model.WireGuardConfig
import com.openmusicguessr.app.core.model.WireGuardConnectionTestResult
import com.openmusicguessr.app.core.model.WireGuardMode
import com.openmusicguessr.app.core.model.WireGuardRuntimeStatus
import com.openmusicguessr.app.core.model.WireGuardTunnelState
import com.openmusicguessr.app.core.network.NetworkMonitor
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveWireGuardProxy(
    val port: Int,
    val token: String,
)

interface WireGuardDirectProber {
    fun isDirectlyReachable(host: String, port: Int, timeoutMs: Int = 1_100): Boolean
    fun resolveEndpointIp(host: String): String?
    fun isActiveMediaServerDirectlyReachable(
        target: MediaServerProbeTarget,
        timeoutMs: Int = 1_500,
    ): Boolean
}

@Singleton
class DefaultWireGuardDirectProber @Inject constructor() : WireGuardDirectProber {

    override fun isDirectlyReachable(host: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket(Proxy.NO_PROXY).use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    override fun isActiveMediaServerDirectlyReachable(
        target: MediaServerProbeTarget,
        timeoutMs: Int,
    ): Boolean = when (target) {
        MediaServerProbeTarget.None -> false
        is MediaServerProbeTarget.Jellyfin -> probeJellyfin(target, timeoutMs)
        is MediaServerProbeTarget.Navidrome -> probeNavidrome(target, timeoutMs)
    }

    private fun probeJellyfin(
        target: MediaServerProbeTarget.Jellyfin,
        timeoutMs: Int,
    ): Boolean = runCatching {
        val endpoint = ServerUrlNormalizer.join(target.serverUrl, "System/Info/Public")
        val connection = (URL(endpoint).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return@runCatching false
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val remoteId = json.optString("Id", "").trim()
            val remoteName = json.optString("ServerName", "").trim()
            if (remoteId.isEmpty() && remoteName.isEmpty()) return@runCatching false
            val expected = target.expectedServerId?.trim()?.takeIf { it.isNotEmpty() }
            if (expected != null) {
                remoteId.replace("-", "").equals(expected.replace("-", ""), ignoreCase = true)
            } else {
                true
            }
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)

    private fun probeNavidrome(
        target: MediaServerProbeTarget.Navidrome,
        timeoutMs: Int,
    ): Boolean = runCatching {
        val endpoint = ServerUrlNormalizer.join(
            target.serverUrl,
            "rest/ping.view?f=json&v=1.16.1&c=OpenMusicGuessr",
        )
        val connection = (URL(endpoint).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return@runCatching false
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (!body.contains("subsonic-response")) return@runCatching false
            body.contains("\"status\":\"ok\"") ||
                body.contains("\"code\":40") ||
                body.contains("\"code\":10")
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)

    override fun resolveEndpointIp(host: String): String? = runCatching {
        val addresses = InetAddress.getAllByName(host)
        (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress
    }.getOrNull()
}

/**
 * Manages the embedded userspace WireGuard tunnel without Android VpnService. Only the
 * @MediaServerClient is routed through the loopback proxy.
 */
@Singleton
class WireGuardTunnelManager @Inject constructor(
    private val nativeEngine: WireGuardNativeEngine,
    private val configStore: WireGuardConfigStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val sourceConfigStore: SourceConfigStore,
    private val networkMonitor: NetworkMonitor,
    private val directProber: WireGuardDirectProber,
    @param:ApplicationScope private val appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {
    private val lifecycleMutex = Mutex()
    private val connectionEvictors = CopyOnWriteArrayList<() -> Unit>()
    private val lastResolvedIpsByHost = ConcurrentHashMap<String, String>()

    private val _status = MutableStateFlow(WireGuardRuntimeStatus())
    val status: StateFlow<WireGuardRuntimeStatus> = _status.asStateFlow()

    private val _routingReadyGeneration = MutableStateFlow(0L)
    val routingReadyGeneration: StateFlow<Long> = _routingReadyGeneration.asStateFlow()

    @Volatile
    private var activeProxy: ActiveWireGuardProxy? = null

    @Volatile
    private var activeConfigFingerprint: String? = null

    @Volatile
    private var activeTarget: MediaServerProbeTarget = MediaServerProbeTarget.None

    @Volatile
    private var activeNetworkHandle: Long = 0L

    private val syncStateLock = Any()
    private var activeSyncCount = 0

    @Volatile
    private var inFlightSync: CompletableDeferred<Unit>? = null

    @Volatile
    private var alwaysModeRequiresTunnel: Boolean = false

    @Volatile
    private var initialRoutingEvaluated: Boolean = false

    private val retryJobLock = Any()
    private var errorRetryJob: Job? = null

    private val targetFlow = combine(
        userPreferencesStore.preferences
            .map { it.activeSourceId to it.fallbackSourceIds }
            .distinctUntilChanged(),
        sourceConfigStore.jellyfinConfig,
        sourceConfigStore.navidromeConfig,
    ) { activeAndFallback, jellyfin, navidrome ->
        val ordered = (listOf(activeAndFallback.first) + activeAndFallback.second).distinct()
        ordered.firstNotNullOfOrNull { sourceId ->
            when (sourceId) {
                "jellyfin" -> jellyfin.serverUrl
                    .takeIf { it.isNotBlank() }
                    ?.let { MediaServerProbeTarget.Jellyfin(it, jellyfin.serverId) }

                "navidrome" -> navidrome.serverUrl
                    .takeIf { it.isNotBlank() }
                    ?.let { MediaServerProbeTarget.Navidrome(it) }

                else -> null
            }
        } ?: MediaServerProbeTarget.None
    }.distinctUntilChanged()

    init {
        appScope.launch(ioDispatcher) {
            var previousNetworkHandle: Long? = null
            var previousConfig: WireGuardConfig? = null
            combine(
                configStore.config,
                userPreferencesStore.preferences.map { it.wireGuardMode }.distinctUntilChanged(),
                networkMonitor.networkState,
                targetFlow,
            ) { config, mode, netState, target ->
                RoutingTrigger(
                    config = config,
                    mode = mode,
                    isConnected = netState.isConnected,
                    isMetered = netState.isMetered,
                    networkHandle = netState.networkHandle,
                    target = target,
                )
            }
                .distinctUntilChanged()
                .collect { trigger ->
                    val networkChanged = previousNetworkHandle != null &&
                        previousNetworkHandle != trigger.networkHandle
                    val configChanged = previousConfig != null && previousConfig != trigger.config
                    previousNetworkHandle = trigger.networkHandle
                    previousConfig = trigger.config
                    syncRoutingInternal(
                        trigger = trigger,
                        forceRestart = networkChanged || configChanged,
                    )
                }
        }
    }

    private data class RoutingTrigger(
        val config: WireGuardConfig?,
        val mode: WireGuardMode,
        val isConnected: Boolean,
        val isMetered: Boolean,
        val networkHandle: Long,
        val target: MediaServerProbeTarget,
    )

    fun registerConnectionEvictor(evictor: () -> Unit) {
        connectionEvictors += evictor
    }

    fun activeProxyEndpoint(): ActiveWireGuardProxy? = activeProxy

    fun currentTargetServerUrl(): String? = activeTarget.takeIf { it != MediaServerProbeTarget.None }?.serverUrl

    fun shouldFailClosedForAlwaysMode(): Boolean {
        if (!initialRoutingEvaluated) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(STARTUP_AWAIT_TIMEOUT_MS) {
                        val mode = userPreferencesStore.preferences.first().wireGuardMode
                        val config = configStore.getConfig()
                        alwaysModeRequiresTunnel = mode == WireGuardMode.ALWAYS && config != null
                    }
                }
            }
        }
        if (alwaysModeRequiresTunnel && activeProxy == null) awaitReadyProxyIfStarting()
        return alwaysModeRequiresTunnel && activeProxy == null
    }

    fun awaitReadyProxyIfStarting(): ActiveWireGuardProxy? {
        val deferred = inFlightSync
        if (deferred != null && !deferred.isCompleted) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(STARTUP_AWAIT_TIMEOUT_MS) { deferred.await() }
                }
            }
        }
        return activeProxy
    }

    suspend fun syncRoutingNow(forceRestart: Boolean = false) {
        val config = configStore.getConfig()
        val mode = userPreferencesStore.preferences.first().wireGuardMode
        val net = networkMonitor.currentNetworkState()
        val target = targetFlow.first()
        syncRoutingInternal(
            trigger = RoutingTrigger(
                config = config,
                mode = mode,
                isConnected = net.isConnected,
                isMetered = net.isMetered,
                networkHandle = net.networkHandle,
                target = target,
            ),
            forceRestart = forceRestart,
        )
    }

    suspend fun refreshLiveStats() = withContext(ioDispatcher) {
        val proxy = activeProxy ?: return@withContext
        val nativeStatus = nativeEngine.getStatus()
        if (!nativeStatus.running) return@withContext
        _status.update { current ->
            if (current.state != WireGuardTunnelState.CONNECTED) {
                current
            } else {
                current.copy(
                    proxyPort = nativeStatus.proxyPort.takeIf { it > 0 } ?: proxy.port,
                    rxBytes = nativeStatus.rxBytes,
                    txBytes = nativeStatus.txBytes,
                    lastHandshakeEpochSec = nativeStatus.lastHandshakeEpochSec,
                    activeEndpoint = nativeStatus.endpoint?.takeIf { it.isNotBlank() }
                        ?: current.activeEndpoint,
                )
            }
        }
    }

    suspend fun testConnection(targetServerUrl: String? = null): WireGuardConnectionTestResult =
        withContext(ioDispatcher) {
            val config = configStore.getConfig()
                ?: return@withContext WireGuardConnectionTestResult(
                    success = false,
                    viaTunnel = false,
                    messageRes = R.string.wireguard_test_no_config,
                )
            if (!nativeEngine.isAvailable) {
                return@withContext WireGuardConnectionTestResult(
                    success = false,
                    viaTunnel = false,
                    messageRes = R.string.wireguard_test_native_unavailable,
                )
            }
            val net = networkMonitor.currentNetworkState()
            if (!net.isConnected) {
                return@withContext WireGuardConnectionTestResult(
                    success = false,
                    viaTunnel = false,
                    messageRes = R.string.wireguard_test_no_network,
                )
            }

            val mode = userPreferencesStore.preferences.first().wireGuardMode
            var shouldTearDownAfterTest = false
            var newlyStarted = false
            val started = lifecycleMutex.withLock {
                shouldTearDownAfterTest = mode == WireGuardMode.OFF ||
                    (mode == WireGuardMode.AUTO && _status.value.state == WireGuardTunnelState.DIRECT_LOCAL)
                if (activeProxy == null) {
                    newlyStarted = true
                    startTunnelLocked(config, mode, net.networkHandle)
                } else {
                    true
                }
            }
            if (!started) {
                return@withContext WireGuardConnectionTestResult(
                    success = false,
                    viaTunnel = true,
                    messageRes = R.string.wireguard_test_start_failed,
                )
            }
            if (newlyStarted && !shouldTearDownAfterTest) {
                cancelErrorRetry()
                notifyRoutingReady()
            }

            try {
                val targetUrl = targetServerUrl
                    ?: activeTarget.takeIf { it != MediaServerProbeTarget.None }?.serverUrl
                val hostPort = targetUrl?.let(::extractHostPort)
                if (hostPort != null) {
                    val (host, port) = hostPort
                    val dial = nativeEngine.dialTest(
                        WireGuardConfigParser.formatNumericEndpoint(host, port),
                        TEST_DIAL_TIMEOUT_MS,
                    )
                    refreshLiveStats()
                    if (dial.success) {
                        WireGuardConnectionTestResult(
                            success = true,
                            viaTunnel = true,
                            latencyMs = dial.latencyMs,
                            messageRes = R.string.wireguard_test_reached,
                            messageArgs = listOf(host, port.toString(), dial.latencyMs.toString()),
                        )
                    } else {
                        WireGuardConnectionTestResult(
                            success = false,
                            viaTunnel = true,
                            latencyMs = dial.latencyMs,
                            messageRes = R.string.wireguard_test_dial_failed,
                            messageArgs = listOf(host, port.toString(), dial.latencyMs.toString()),
                        )
                    }
                } else {
                    val dnsHost = config.dnsServers.firstOrNull()?.substringBefore('/') ?: "1.1.1.1"
                    val dial = nativeEngine.dialTest(
                        WireGuardConfigParser.formatNumericEndpoint(dnsHost, 53),
                        TEST_DIAL_TIMEOUT_MS,
                    )
                    refreshLiveStats()
                    if (dial.success || _status.value.lastHandshakeEpochSec > 0L) {
                        WireGuardConnectionTestResult(
                            success = true,
                            viaTunnel = true,
                            latencyMs = dial.latencyMs,
                            messageRes = R.string.wireguard_test_active,
                            messageArgs = listOf(dial.latencyMs.toString()),
                        )
                    } else {
                        WireGuardConnectionTestResult(
                            success = false,
                            viaTunnel = true,
                            messageRes = R.string.wireguard_test_no_handshake,
                            messageArgs = listOf(config.endpoint),
                        )
                    }
                }
            } finally {
                if (shouldTearDownAfterTest) {
                    withContext(NonCancellable) { syncRoutingNow(forceRestart = false) }
                }
            }
        }

    private suspend fun syncRoutingInternal(
        trigger: RoutingTrigger,
        forceRestart: Boolean,
    ) = withContext(ioDispatcher) {
        alwaysModeRequiresTunnel = trigger.mode == WireGuardMode.ALWAYS && trigger.config != null
        initialRoutingEvaluated = true
        activeTarget = trigger.target

        val deferred = synchronized(syncStateLock) {
            activeSyncCount += 1
            val existing = inFlightSync
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                CompletableDeferred<Unit>().also { inFlightSync = it }
            }
        }
        var routeBecameReady = false
        var shouldScheduleErrorRetry = false
        try {
            lifecycleMutex.withLock {
                val previousState = _status.value.state
                val previousHandle = activeNetworkHandle

                if (trigger.config == null || trigger.mode == WireGuardMode.OFF) {
                    cancelErrorRetry(skipCurrentJob = true)
                    val wasRouting = activeProxy != null
                    stopTunnelLocked(trigger.mode, WireGuardTunnelState.DISCONNECTED)
                    activeNetworkHandle = trigger.networkHandle
                    if (trigger.isConnected &&
                        (wasRouting || (previousHandle != 0L && previousHandle != trigger.networkHandle))
                    ) {
                        routeBecameReady = true
                    }
                    return@withLock
                }

                if (!trigger.isConnected) {
                    cancelErrorRetry(skipCurrentJob = true)
                    stopTunnelLocked(trigger.mode, WireGuardTunnelState.DISCONNECTED)
                    return@withLock
                }

                if (trigger.mode == WireGuardMode.AUTO) {
                    if (trigger.target == MediaServerProbeTarget.None) {
                        cancelErrorRetry(skipCurrentJob = true)
                        stopTunnelLocked(trigger.mode, WireGuardTunnelState.DISCONNECTED)
                        activeNetworkHandle = trigger.networkHandle
                        return@withLock
                    }
                    val hostPort = extractHostPort(trigger.target.serverUrl)
                    if (hostPort != null && shouldProbeDirectly(hostPort.first, trigger.isMetered)) {
                        if (directProber.isActiveMediaServerDirectlyReachable(trigger.target)) {
                            cancelErrorRetry(skipCurrentJob = true)
                            val changed = previousState != WireGuardTunnelState.DIRECT_LOCAL ||
                                (previousHandle != 0L && previousHandle != trigger.networkHandle)
                            stopTunnelLocked(trigger.mode, WireGuardTunnelState.DIRECT_LOCAL)
                            activeNetworkHandle = trigger.networkHandle
                            if (changed) routeBecameReady = true
                            return@withLock
                        }
                    }
                }

                val fingerprint = computeConfigFingerprint(trigger.config)
                if (activeProxy != null &&
                    activeConfigFingerprint == fingerprint &&
                    activeNetworkHandle == trigger.networkHandle &&
                    !forceRestart
                ) {
                    cancelErrorRetry(skipCurrentJob = true)
                    _status.value = _status.value.copy(
                        mode = trigger.mode,
                        state = WireGuardTunnelState.CONNECTED,
                        isRoutingThroughTunnel = true,
                        errorMessageRes = null,
                        errorMessageArgs = emptyList(),
                    )
                    return@withLock
                }

                val started = startTunnelLocked(trigger.config, trigger.mode, trigger.networkHandle)
                if (started) {
                    cancelErrorRetry(skipCurrentJob = true)
                    routeBecameReady = true
                } else {
                    shouldScheduleErrorRetry = true
                }
            }
        } finally {
            synchronized(syncStateLock) {
                activeSyncCount = (activeSyncCount - 1).coerceAtLeast(0)
                if (activeSyncCount == 0) {
                    deferred.complete(Unit)
                    if (inFlightSync === deferred) inFlightSync = null
                }
            }
        }
        if (routeBecameReady) {
            notifyRoutingReady()
        } else if (shouldScheduleErrorRetry) {
            scheduleErrorRecoveryRetry()
        }
    }

    private suspend fun startTunnelLocked(
        config: WireGuardConfig,
        mode: WireGuardMode,
        networkHandle: Long,
    ): Boolean {
        _status.value = _status.value.copy(
            mode = mode,
            state = WireGuardTunnelState.CONNECTING,
            errorMessageRes = null,
            errorMessageArgs = emptyList(),
        )
        val endpointParts = WireGuardConfigParser.splitEndpoint(config.endpoint)
        if (endpointParts == null) {
            stopTunnelLocked(mode, WireGuardTunnelState.ERROR, R.string.wireguard_error_invalid_endpoint)
            return false
        }
        val (endpointHost, endpointPort) = endpointParts
        val resolvedIp = resolveEndpointIpWithRetry(endpointHost)
        if (resolvedIp == null) {
            stopTunnelLocked(
                mode,
                WireGuardTunnelState.ERROR,
                R.string.wireguard_error_resolve_failed,
                listOf(endpointHost),
            )
            return false
        }
        val numericEndpoint = WireGuardConfigParser.formatNumericEndpoint(resolvedIp, endpointPort)
        val uapi = WireGuardConfigParser.toUapiConfig(config, numericEndpoint)
        val startResult = nativeEngine.startTunnel(
            uapiConfig = uapi,
            localAddressesCsv = config.addresses.joinToString(","),
            dnsServersCsv = config.dnsServers.joinToString(","),
            mtu = config.mtu,
        )
        if (!startResult.success || startResult.port <= 0 || startResult.token.isBlank()) {
            activeProxy = null
            activeConfigFingerprint = null
            _status.value = WireGuardRuntimeStatus(
                state = WireGuardTunnelState.ERROR,
                mode = mode,
                isRoutingThroughTunnel = false,
                errorMessageRes = R.string.wireguard_error_start_failed,
            )
            evictConnections()
            return false
        }
        activeProxy = ActiveWireGuardProxy(startResult.port, startResult.token)
        activeConfigFingerprint = computeConfigFingerprint(config)
        activeNetworkHandle = networkHandle
        _status.value = WireGuardRuntimeStatus(
            state = WireGuardTunnelState.CONNECTED,
            mode = mode,
            isRoutingThroughTunnel = true,
            proxyPort = startResult.port,
            activeEndpoint = config.endpoint,
        )
        evictConnections()
        return true
    }

    private suspend fun resolveEndpointIpWithRetry(endpointHost: String): String? {
        for (attempt in DNS_RETRY_DELAYS_MS.indices) {
            val waitMs = DNS_RETRY_DELAYS_MS[attempt]
            if (waitMs > 0L) {
                delay(waitMs)
                if (!networkMonitor.currentNetworkState().isConnected) return null
            }
            val resolved = directProber.resolveEndpointIp(endpointHost)
            if (!resolved.isNullOrBlank()) {
                lastResolvedIpsByHost[endpointHost.lowercase()] = resolved
                return resolved
            }
        }
        return lastResolvedIpsByHost[endpointHost.lowercase()]
    }

    private fun scheduleErrorRecoveryRetry() {
        synchronized(retryJobLock) {
            if (errorRetryJob?.isActive == true) return
            errorRetryJob = appScope.launch(ioDispatcher) {
                for (delayMs in ERROR_RECOVERY_DELAYS_MS) {
                    delay(delayMs)
                    if (_status.value.state != WireGuardTunnelState.ERROR) return@launch
                    val net = networkMonitor.currentNetworkState()
                    if (!net.isConnected) return@launch
                    val mode = userPreferencesStore.preferences.first().wireGuardMode
                    val config = configStore.getConfig()
                    if (config == null || mode == WireGuardMode.OFF) return@launch
                    syncRoutingNow(forceRestart = true)
                    if (_status.value.state != WireGuardTunnelState.ERROR) return@launch
                }
            }
        }
    }

    private suspend fun cancelErrorRetry(skipCurrentJob: Boolean = false) {
        val callerJob = if (skipCurrentJob) currentCoroutineContext()[Job] else null
        synchronized(retryJobLock) {
            val job = errorRetryJob
            if (job != null && job !== callerJob) {
                job.cancel()
                errorRetryJob = null
            } else if (job === callerJob) {
                errorRetryJob = null
            }
        }
    }

    private fun notifyRoutingReady() {
        _routingReadyGeneration.value = _routingReadyGeneration.value + 1L
    }

    private fun stopTunnelLocked(
        mode: WireGuardMode,
        newState: WireGuardTunnelState,
        errorMessageRes: Int? = null,
        errorMessageArgs: List<String> = emptyList(),
    ) {
        val wasActive = activeProxy != null
        activeProxy = null
        activeConfigFingerprint = null
        if (wasActive) nativeEngine.stopTunnel()
        _status.value = WireGuardRuntimeStatus(
            state = newState,
            mode = mode,
            isRoutingThroughTunnel = false,
            errorMessageRes = errorMessageRes,
            errorMessageArgs = errorMessageArgs,
        )
        if (wasActive) evictConnections()
    }

    private fun evictConnections() {
        connectionEvictors.forEach { runCatching { it() } }
    }

    private fun computeConfigFingerprint(config: WireGuardConfig): String {
        val raw = listOf(
            config.privateKeyBase64,
            config.peerPublicKeyBase64,
            config.presharedKeyBase64.orEmpty(),
            config.endpoint,
            config.addressesDisplay,
            config.dnsDisplay,
            config.allowedIpsDisplay,
            config.mtu.toString(),
            config.persistentKeepaliveSec?.toString().orEmpty(),
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val STARTUP_AWAIT_TIMEOUT_MS = 6_000L
        private const val TEST_DIAL_TIMEOUT_MS = 6_000
        private val DNS_RETRY_DELAYS_MS = longArrayOf(0L, 350L, 750L, 1_400L)
        private val ERROR_RECOVERY_DELAYS_MS = longArrayOf(3_000L, 6_000L, 12_000L, 20_000L)

        internal fun shouldProbeDirectly(host: String, isMetered: Boolean): Boolean {
            if (!isMetered) return true
            return !isPrivateOrLocalHost(host)
        }

        internal fun isPrivateOrLocalHost(host: String): Boolean {
            val lower = host.trim().lowercase().trim('[', ']')
            if (listOf(
                    ".local",
                    ".lan",
                    ".home.arpa",
                    ".fritz.box",
                    ".internal",
                    ".localdomain",
                ).any { lower.endsWith(it) }
            ) {
                return true
            }
            val isIpv6Ula = lower.contains(':') && (lower.startsWith("fc") || lower.startsWith("fd"))
            if (lower.startsWith("10.") || lower.startsWith("192.168.") || isIpv6Ula) return true
            if (lower.startsWith("172.")) {
                val second = lower.removePrefix("172.").substringBefore('.').toIntOrNull()
                if (second != null && second in 16..31) return true
            }
            return false
        }

        internal fun extractHostPort(rawUrl: String): Pair<String, Int>? {
            val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val port = when {
                uri.port in 1..65535 -> uri.port
                uri.scheme.equals("https", ignoreCase = true) -> 443
                else -> 80
            }
            return host to port
        }
    }
}
