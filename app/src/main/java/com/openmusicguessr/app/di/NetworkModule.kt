package com.openmusicguessr.app.di

import android.content.Context
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.openmusicguessr.app.core.network.ConnectivityManagerNetworkMonitor
import com.openmusicguessr.app.core.network.NetworkMonitor
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import com.openmusicguessr.app.core.network.wireguard.WireGuardFailClosedInterceptor
import com.openmusicguessr.app.core.network.wireguard.WireGuardProxyAuthenticator
import com.openmusicguessr.app.core.network.wireguard.WireGuardProxySelector
import com.openmusicguessr.app.core.network.wireguard.WireGuardTunnelManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MediaServerClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PublicMetadataClient

/**
 * The public metadata client only ever talks to public HTTPS endpoints. This interceptor makes
 * the guarantee explicit even if a caller accidentally passes a cleartext URL.
 */
class HttpsOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.isHttps && !ServerUrlNormalizer.isHttps(request.url.toString())) {
            throw IOException("Public metadata requests must use HTTPS: ${request.url.host}")
        }
        return chain.proceed(request)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    @PublicMetadataClient
    fun providePublicMetadataClient(): OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .addInterceptor(HttpsOnlyInterceptor())
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Client used exclusively for media-server traffic (Jellyfin, Navidrome, Media3 streaming).
     * Milestone 5 attaches the embedded WireGuard proxy selector/interceptors here.
     */
    @Provides
    @Singleton
    @MediaServerClient
    fun provideMediaServerClient(tunnelManager: WireGuardTunnelManager): OkHttpClient {
        val client = OkHttpClient.Builder()
            .proxySelector(WireGuardProxySelector(tunnelManager))
            .proxyAuthenticator(WireGuardProxyAuthenticator(tunnelManager))
            .addInterceptor(WireGuardFailClosedInterceptor(tunnelManager))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // No call timeout: Media3 streams long tracks through this client.
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        tunnelManager.registerConnectionEvictor { client.connectionPool.evictAll() }
        return client
    }

    @Provides
    @Singleton
    fun provideImageLoader(
        @ApplicationContext context: Context,
        @MediaServerClient client: OkHttpClient,
    ): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
        }
        .crossfade(true)
        .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkBindingsModule {

    @Binds
    @Singleton
    abstract fun bindNetworkMonitor(impl: ConnectivityManagerNetworkMonitor): NetworkMonitor
}
