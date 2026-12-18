package com.wristmind.app.network

import com.wristmind.app.data.config.ProxyConfig
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

object OkHttpFactory {
    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val STREAM_READ_TIMEOUT_SECONDS = 90L
    private const val WRITE_TIMEOUT_SECONDS = 30L
    private const val DEFAULT_PING_TIMEOUT_SECONDS = 15L
    private const val MAX_CACHED_PROXY_CLIENTS = 4

    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(STREAM_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(0L, TimeUnit.SECONDS)
            .build()
    }

    private val cacheLock = Any()
    private val proxiedClients = object : LinkedHashMap<ProxyConfig, OkHttpClient>(
        MAX_CACHED_PROXY_CLIENTS + 1,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<ProxyConfig, OkHttpClient>?
        ): Boolean = size > MAX_CACHED_PROXY_CLIENTS
    }

    /**
     * Returns a cached [OkHttpClient] suitable for streaming LLM responses and tool HTTP calls,
     * configured with the optional HTTP proxy from [proxyConfig].
     */
    fun clientFor(proxyConfig: ProxyConfig = ProxyConfig()): OkHttpClient {
        if (!proxyConfig.enabled) {
            return baseClient
        }
        val host = proxyConfig.host.trim()
        require(host.isNotEmpty() && proxyConfig.port in 1..65535) {
            "HTTP 代理配置无效：请填写有效主机与端口 (1-65535)"
        }

        val normalizedKey = proxyConfig.copy(
            host = host,
            username = proxyConfig.username.trim()
        )
        synchronized(cacheLock) {
            proxiedClients[normalizedKey]?.let { return it }
            val created = buildProxiedClient(normalizedKey)
            proxiedClients[normalizedKey] = created
            return created
        }
    }

    /**
     * Returns a short-timeout [OkHttpClient] derived from [clientFor] for non-streaming health checks.
     */
    fun pingClientFor(
        proxyConfig: ProxyConfig = ProxyConfig(),
        timeoutSeconds: Long = DEFAULT_PING_TIMEOUT_SECONDS
    ): OkHttpClient {
        val safeTimeout = timeoutSeconds.coerceAtLeast(1L)
        return clientFor(proxyConfig).newBuilder()
            .connectTimeout(safeTimeout, TimeUnit.SECONDS)
            .readTimeout(safeTimeout, TimeUnit.SECONDS)
            .writeTimeout(safeTimeout, TimeUnit.SECONDS)
            .callTimeout(safeTimeout, TimeUnit.SECONDS)
            .build()
    }

    private fun buildProxiedClient(proxyConfig: ProxyConfig): OkHttpClient {
        // Use createUnresolved so DNS lookup happens asynchronously on OkHttp's IO call thread.
        val proxy = Proxy(
            Proxy.Type.HTTP,
            InetSocketAddress.createUnresolved(proxyConfig.host, proxyConfig.port)
        )
        val builder = baseClient.newBuilder().proxy(proxy)
        if (proxyConfig.username.isNotEmpty()) {
            val credential = Credentials.basic(
                proxyConfig.username,
                proxyConfig.password,
                Charsets.UTF_8
            )
            builder.proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) {
                    null
                } else {
                    response.request.newBuilder()
                        .header("Proxy-Authorization", credential)
                        .build()
                }
            }
        }
        return builder.build()
    }
}
