package com.openmusicguessr.app.core.network.wireguard

import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

private fun isLoopbackHost(rawHost: String?): Boolean {
    val host = rawHost?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase().orEmpty()
    return host == "127.0.0.1" || host == "localhost" || host == "::1"
}

/** Fail-closed guard for WireGuard ALWAYS mode. */
class WireGuardFailClosedInterceptor(
    private val tunnelManager: WireGuardTunnelManager,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isLoopbackHost(request.url.host) && tunnelManager.shouldFailClosedForAlwaysMode()) {
            throw IOException("WireGuard tunnel is required in Always mode but is not connected")
        }
        return chain.proceed(request)
    }
}

/**
 * Routes media-server traffic through the in-process loopback WireGuard proxy while connected.
 * Public metadata uses a different OkHttpClient and never sees this selector.
 */
class WireGuardProxySelector(
    private val tunnelManager: WireGuardTunnelManager,
) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> {
        if (isLoopbackHost(uri?.host)) return listOf(Proxy.NO_PROXY)
        val active = tunnelManager.awaitReadyProxyIfStarting() ?: return listOf(Proxy.NO_PROXY)
        return listOf(
            Proxy(
                Proxy.Type.HTTP,
                InetSocketAddress.createUnresolved("127.0.0.1", active.port),
            ),
        )
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
}

/** Supplies the per-session random proxy credential on a 407 challenge. */
class WireGuardProxyAuthenticator(
    private val tunnelManager: WireGuardTunnelManager,
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.code != 407) return null
        if (response.request.header("Proxy-Authorization") != null) return null
        val active = tunnelManager.activeProxyEndpoint() ?: return null
        val proxy = route?.proxy ?: return null
        if (proxy.type() != Proxy.Type.HTTP) return null
        val address = proxy.address() as? InetSocketAddress ?: return null
        if (address.hostString != "127.0.0.1" || address.port != active.port) return null
        return response.request.newBuilder()
            .header("Proxy-Authorization", Credentials.basic("wg", active.token))
            .build()
    }
}
