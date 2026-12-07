package com.tradetracker.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Version 1.0 of the app was the web page in a WebView and saved everything in WebView localStorage.
 * On first start this reads that data once (via a tiny local page) so nothing is lost on update.
 */
object LegacyMigrator {
    class Bridge(private val onDone: (String) -> Unit) {
        @JavascriptInterface
        fun done(json: String?) = onDone(json ?: "")
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun readOldData(context: Context): String? = withTimeoutOrNull(6000) {
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            main.post {
                val web = WebView(context.applicationContext)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.allowFileAccess = true
                var finished = false
                web.addJavascriptInterface(Bridge { json ->
                    main.post {
                        if (finished) return@post
                        finished = true
                        web.destroy()
                        if (cont.isActive) cont.resume(json.ifBlank { null })
                    }
                }, "Bridge")
                web.loadUrl("file:///android_asset/migrate.html")
                cont.invokeOnCancellation { main.post { if (!finished) { finished = true; web.destroy() } } }
            }
        }
    }
}
