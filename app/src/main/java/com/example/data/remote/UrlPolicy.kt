package com.example.data.remote

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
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
        if (isPrivateIpLiteral(host)) return null
        return url
    }

    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    // Literal addresses only, so no DNS lookup happens here.
    private fun isPrivateIpLiteral(host: String): Boolean =
        (ipv4.matches(host) || host.contains(':')) &&
            runCatching { InetAddress.getByName(host).isInternal() }.getOrDefault(true)

    private fun InetAddress.isCarrierNat(): Boolean =
        address.size == 4 && address[0].toInt() == 100 && (address[1].toInt() and 0xc0) == 64

    private fun InetAddress.isInternal(): Boolean =
        isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress ||
            isSiteLocalAddress || isMulticastAddress || isCarrierNat() ||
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

    /** Largest response the app will read, after decompression. */
    const val MAX_RESPONSE_BYTES = 12L * 1024 * 1024

    // A hostile or broken server must not be able to exhaust the phone's memory.
    private val sizeLimit = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val body = response.body ?: return@Interceptor response
        if (body.contentLength() > MAX_RESPONSE_BYTES) {
            response.close()
            throw IOException("Response too large")
        }
        val limited = object : ForwardingSource(body.source()) {
            private var total = 0L
            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0) total += read
                if (total > MAX_RESPONSE_BYTES) throw IOException("Response too large")
                return read
            }
        }
        response.newBuilder()
            .body(limited.buffer().asResponseBody(body.contentType(), body.contentLength()))
            .build()
    }

    fun OkHttpClient.Builder.enforceUrlPolicy(): OkHttpClient.Builder =
        addInterceptor(upgradeToHttps)
            .addInterceptor(sizeLimit)
            .addNetworkInterceptor(publicHttpsOnly)
            .followSslRedirects(false)
}
