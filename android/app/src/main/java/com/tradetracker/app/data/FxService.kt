package com.tradetracker.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class FxRates(val base: String, val rates: Map<String, Double>, val date: String, val fetchedAt: Long) {
    fun between(from: String, to: String): Double? {
        if (from == to) return 1.0
        val f = if (from == base) 1.0 else rates[from] ?: return null
        val t = if (to == base) 1.0 else rates[to] ?: return null
        if (f == 0.0) return null
        return t / f
    }
}

/** Live exchange rates (ECB via Frankfurter, with a public fallback). */
object FxService {
    private var cache: FxRates? = null

    suspend fun rates(base: String, force: Boolean): FxRates = withContext(Dispatchers.IO) {
        cache?.let { if (!force && it.base == base && System.currentTimeMillis() - it.fetchedAt < 30 * 60 * 1000) return@withContext it }
        val b = URLEncoder.encode(base, "UTF-8")
        val urls = listOf(
            "https://api.frankfurter.dev/v1/latest?base=$b",
            "https://api.frankfurter.dev/v1/latest?from=$b",
            "https://open.er-api.com/v6/latest/$b",
        )
        var last: Exception? = null
        for (u in urls) {
            try {
                val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000; useCaches = false
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    if (conn.responseCode !in 200..299) { last = Exception("HTTP ${conn.responseCode}"); continue }
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val o = Json.parseToJsonElement(text) as? JsonObject ?: continue
                    val r = o["rates"] as? JsonObject ?: continue
                    val map = r.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.doubleOrNull?.let { k to it } }.toMap()
                    val baseOut = (o["base"] as? JsonPrimitive)?.contentOrNull ?: (o["base_code"] as? JsonPrimitive)?.contentOrNull ?: base
                    val date = (o["date"] as? JsonPrimitive)?.contentOrNull
                        ?: ((o["time_last_update_utc"] as? JsonPrimitive)?.contentOrNull ?: "").take(16)
                    val res = FxRates(baseOut, map, date, System.currentTimeMillis())
                    cache = res
                    return@withContext res
                } finally { conn.disconnect() }
            } catch (e: Exception) { last = e }
        }
        throw last ?: Exception("All FX endpoints failed")
    }
}
