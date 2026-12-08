package com.tradetracker.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Earlier versions of the app were the web page inside a WebView and saved everything in WebView
 * localStorage (key "deTaxTrackerV2"). On first start this reads that data once so nothing is lost
 * on update. localStorage is kept per origin, so both earlier origins are tried:
 *  - https://localhost  (the Capacitor build, v1.0.x published from GitHub Releases)
 *  - file:///android_asset (the first WebView build)
 */
object LegacyMigrator {
    private val ORIGINS = listOf("https://localhost/__migrate.html", "file:///android_asset/migrate.html")

    class Bridge(private val onDone: (String) -> Unit) {
        @JavascriptInterface
        fun done(json: String?) = onDone(json ?: "")
    }

    suspend fun readOldData(context: Context): String? {
        for (url in ORIGINS) {
            val json = readFrom(context, url)
            if (!json.isNullOrBlank()) return json
        }
        return null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun readFrom(context: Context, url: String): String? = withTimeoutOrNull(6000) {
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            main.post {
                val app = context.applicationContext
                val web = WebView(app)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.allowFileAccess = true
                // Serve the tiny reader page for the https://localhost origin from the app's assets.
                web.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val u = request.url
                        if (u.scheme == "https" && u.host == "localhost") {
                            return WebResourceResponse("text/html", "utf-8", app.assets.open("migrate.html"))
                        }
                        return null
                    }
                }
                var finished = false
                web.addJavascriptInterface(Bridge { json ->
                    main.post {
                        if (finished) return@post
                        finished = true
                        web.destroy()
                        if (cont.isActive) cont.resume(json.ifBlank { null })
                    }
                }, "Bridge")
                web.loadUrl(url)
                cont.invokeOnCancellation { main.post { if (!finished) { finished = true; web.destroy() } } }
            }
        }
    }
}
