package com.maglev.engine.browser

import android.net.ProxyInfo
import android.os.Build
import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Optional public HTTP proxy for Android WebView traffic only. Never starts during app startup. */
object BrowserProxy {
    private const val TAG = "MaglevBrowserProxy"
    private const val FEED = "https://api.proxyscrape.com/v2/?request=getproxies&protocol=http&timeout=10000&country=all&ssl=yes&anonymity=all"
    private const val PROBE = "https://api.ipify.org"
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "maglev-webview-proxy").apply { isDaemon = true } }
    @Volatile private var active: String? = null

    /** Finds and probes a public proxy, then applies it to WebView. Called only after an explicit user tap. */
    fun connect(): Map<String, Any?> {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            return mapOf("ok" to false, "code" to "UNSUPPORTED", "message" to "This Android WebView does not support browser proxy settings.")
        }
        val direct = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
        val feed = try {
            direct.newCall(Request.Builder().url(FEED).header("Accept", "text/plain").build()).execute().use { response ->
                if (!response.isSuccessful) return mapOf("ok" to false, "code" to "SOURCE_UNAVAILABLE", "message" to "The free proxy list is unavailable.")
                response.body?.string()?.take(256_000).orEmpty()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "proxy list request failed: ${t.javaClass.simpleName}")
            return mapOf("ok" to false, "code" to "SOURCE_UNAVAILABLE", "message" to "Could not load the free proxy list. Try again later.")
        }
        val candidates = feed.lineSequence().map { it.trim() }.filter { it.matches(Regex("[A-Za-z0-9.-]{1,253}:[0-9]{1,5}")) }
            .mapNotNull { line ->
                val parts = line.split(':')
                val port = parts[1].toIntOrNull() ?: return@mapNotNull null
                if (port !in 1..65535 || parts[0].startsWith(".") || parts[0].endsWith(".")) null else parts[0] to port
            }.distinct().take(24).toList()
        for ((host, port) in candidates) {
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))
            val client = OkHttpClient.Builder().proxy(proxy).connectTimeout(3, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS).build()
            val works = try {
                client.newCall(Request.Builder().url(PROBE).build()).execute().use { it.isSuccessful && !it.body?.string().isNullOrBlank() }
            } catch (_: Throwable) { false }
            if (!works) continue
            return try {
                apply(host, port)
                active = "$host:$port"
                mapOf("ok" to true, "connected" to true, "proxy" to active)
            } catch (t: Throwable) {
                Log.w(TAG, "proxy override failed: ${t.javaClass.simpleName}")
                mapOf("ok" to false, "code" to "APPLY_FAILED", "message" to "Android could not apply this proxy to the browser.")
            }
        }
        mapOf("ok" to false, "code" to "NO_WORKING_PROXY", "message" to "No working free proxy was found. Browsing is still direct.")
    }

    fun disconnect(): Map<String, Any?> {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return mapOf("ok" to true, "connected" to false)
        return try {
            val done = java.util.concurrent.CountDownLatch(1)
            ProxyController.getInstance().clearProxyOverride(executor) { active = null; done.countDown() }
            if (!done.await(10, TimeUnit.SECONDS)) throw IllegalStateException("Timed out clearing WebView proxy")
            mapOf("ok" to true, "connected" to false)
        } catch (t: Throwable) {
            Log.w(TAG, "proxy clear failed: ${t.javaClass.simpleName}")
            mapOf("ok" to false, "code" to "CLEAR_FAILED", "message" to "Android could not clear the browser proxy.")
        }
    }

    private fun apply(host: String, port: Int) {
        val config = ProxyConfig.Builder().addProxyRule("$host:$port", ProxyConfig.MATCH_HTTP).build()
        val done = java.util.concurrent.CountDownLatch(1)
        var failure: Throwable? = null
        ProxyController.getInstance().setProxyOverride(config, executor) { done.countDown() }
        if (!done.await(10, TimeUnit.SECONDS)) throw IllegalStateException("Timed out applying WebView proxy")
        failure?.let { throw it }
    }
}