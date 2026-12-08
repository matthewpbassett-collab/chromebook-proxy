package com.axiom.browser

import android.webkit.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress

class DoHWebViewClient : WebViewClient() {

    private val bootstrap = OkHttpClient()

    private val doh: Dns by lazy {
        DnsOverHttps.Builder()
            .client(bootstrap)
            .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                listOf(
                    InetAddress.getByName("1.1.1.1"),
                    InetAddress.getByName("1.0.0.1")
                )
            )
            .build()
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(doh)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val skipRequestHeaders = setOf("host", "connection", "transfer-encoding")
    private val stripResponseHeaders = setOf(
        "content-security-policy",
        "content-security-policy-report-only",
        "x-frame-options",
        "strict-transport-security",
        "cross-origin-opener-policy",
        "cross-origin-embedder-policy",
        "cross-origin-resource-policy"
    )

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (!url.startsWith("http")) return null

        return try {
            val builder = Request.Builder().url(url)

            val cookies = CookieManager.getInstance().getCookie(url)
            if (!cookies.isNullOrEmpty()) builder.addHeader("Cookie", cookies)

            request.requestHeaders.forEach { (k, v) ->
                if (k.lowercase() !in skipRequestHeaders) {
                    runCatching { builder.addHeader(k, v) }
                }
            }

            val response = client.newCall(builder.build()).execute()

            response.headers.values("Set-Cookie").forEach { cookie ->
                CookieManager.getInstance().setCookie(url, cookie)
            }

            val body = response.body ?: return null
            val ct = response.header("Content-Type", "application/octet-stream") ?: "application/octet-stream"
            val mime = ct.split(";")[0].trim()
            val encoding = if (ct.contains("charset="))
                ct.substringAfter("charset=").trim().substringBefore(";").trim()
            else "utf-8"

            val headers = mutableMapOf<String, String>()
            for (i in 0 until response.headers.size) {
                val name = response.headers.name(i)
                if (name.lowercase() !in stripResponseHeaders) {
                    headers[name] = response.headers.value(i)
                }
            }

            WebResourceResponse(mime, encoding, response.code, "OK", headers, body.byteStream())
        } catch (e: Exception) {
            null
        }
    }
}
