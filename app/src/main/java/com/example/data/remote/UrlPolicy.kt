package com.example.data.remote

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy

/** One place for the rules on which URLs the app may fetch or open. */
object UrlPolicy {

    /** Returns the URL only if it is http(s) with a public-looking host and no credentials. */
    fun parse(raw: String): HttpUrl? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        val host = url.host.trimEnd('.')
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return null
        if (!host.contains('.') && !host.contains(':')) return null
        return url
    }

    private fun InetAddress.isInternal(): Boolean =
        isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress ||
            isSiteLocalAddress || isMulticastAddress ||
            (this is Inet6Address && (address[0].toInt() and 0xfe) == 0xfc)

    private val upgradeToHttps = Interceptor { chain ->
        val request = chain.request()
        if (request.url.isHttps) {
            chain.proceed(request)
        } else {
            val secure = request.url.newBuilder().scheme("https").build()
            chain.proceed(request.newBuilder().url(secure).build())
        }
    }

    // Network interceptor: runs for every hop, so redirects and DNS answers are checked too.
    private val publicHttpsOnly = Interceptor { chain ->
        if (!chain.request().url.isHttps) throw IOException("Cleartext request blocked")
        val route = chain.connection()?.route() ?: throw IOException("No route")
        val address = route.socketAddress.address
        if (route.proxy.type() == Proxy.Type.DIRECT && (address == null || address.isInternal())) {
            throw IOException("Internal address blocked")
        }
        chain.proceed(chain.request())
    }

    fun OkHttpClient.Builder.enforceUrlPolicy(): OkHttpClient.Builder =
        addInterceptor(upgradeToHttps)
            .addNetworkInterceptor(publicHttpsOnly)
            .followSslRedirects(false)
}
