package com.tradetracker.app.domain

import com.tradetracker.app.data.AppData
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.Position
import com.tradetracker.app.data.Trade
import com.tradetracker.app.data.WatchItem
import com.tradetracker.app.data.newId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * Backup files use the same JSON layout as the web version (app "deTaxTracker", version 2),
 * so backups move freely between the web app and this Android app.
 */
object Backup {
    private val json = Json { prettyPrint = true }
    private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun export(d: AppData): String {
        val s = d.settings
        val root = buildJsonObject {
            put("app", "deTaxTracker")
            put("version", 2)
            put("exportedAt", Instant.now().toString())
            put("txns", buildJsonArray {
                d.trades.sortedBy { it.seq }.forEach { t ->
                    add(buildJsonObject {
                        put("id", t.id); put("date", t.date); put("desc", t.desc); put("kind", t.kind)
                        put("amount", t.amount); put("country", t.country ?: s.country); put("emotion", t.emotion)
                        put("notes", t.notes); put("broker", t.broker)
                        put("tags", JsonArray(t.tags.split(',').filter { it.isNotBlank() }.map { JsonPrimitive(it) }))
                    })
                }
            })
            put("positions", buildJsonArray {
                d.positions.sortedBy { it.seq }.forEach { p ->
                    add(buildJsonObject { put("id", p.id); put("name", p.name); put("shares", p.shares); put("avgCost", p.avgCost) })
                }
            })
            put("watchlist", buildJsonObject {
                put("manual", buildJsonArray {
                    d.watch.forEach { w ->
                        add(buildJsonObject {
                            put("id", w.id); put("name", w.name); put("note", w.note)
                            put("target", w.target?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("lastPrice", w.lastPrice?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("added", w.added)
                        })
                    }
                })
                put("hidden", JsonArray(s.watchHidden.map { JsonPrimitive(it) }))
            })
            put("settings", buildJsonObject {
                put("country", s.country); put("theme", if (s.theme == "system") "auto" else s.theme)
                put("accent", s.accent); put("chartProfit", s.chartProfit)
                put("allowance", s.allowance); put("allowUsed", s.allowUsed); put("church", s.church)
                put("startStock", s.startStock); put("startOther", s.startOther)
                put("ltcgExempt", s.ltcgExempt); put("ltcgUsed", s.ltcgUsed); put("inCess", s.inCess)
                put("usMarginal", s.usMarginal); put("usLtRate", s.usLtRate); put("usFiling", s.usFiling); put("usNiit", s.usNiit)
                put("ukBand", s.ukBand); put("ukAEA", s.ukAEA); put("basis", s.basis)
                put("monthlyGoal", s.monthlyGoal); put("pinQuickToday", s.pinQuickToday)
                put("fxAmount", s.fxAmount)
                s.fxFrom?.let { put("fxFrom", it) }; s.fxTo?.let { put("fxTo", it) }
            })
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Parses a backup (or the old web app's saved state). Throws IllegalArgumentException when invalid. */
    fun parse(text: String, current: AppSettings): AppData {
        val root = try { Json.parseToJsonElement(text.removePrefix("﻿")).jsonObject } catch (e: Exception) {
            throw IllegalArgumentException("not json")
        }
        val txns = (root["txns"] as? JsonArray) ?: throw IllegalArgumentException("no txns")
        var seq = 0L
        val trades = txns.map { el ->
            val o = el.jsonObject
            val date = o.str("date")
            val amount = o.num("amount")
            if (o["id"] == null || !DATE.matches(date) || amount == null || !amount.isFinite()) throw IllegalArgumentException("bad txn")
            val tags = when (val t = o["tags"]) {
                is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() }.filter { it.isNotEmpty() && !it.contains(',') }
                is JsonPrimitive -> Analytics.parseTags(t.contentOrNull ?: "")
                else -> emptyList()
            }
            Trade(
                id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: newId(),
                seq = ++seq,
                date = date,
                desc = o.str("desc"),
                kind = o.str("kind"),
                amount = amount,
                country = o.str("country").ifEmpty { null },
                emotion = o.str("emotion"),
                notes = o.str("notes"),
                tags = tags.joinToString(","),
                broker = o.str("broker"),
            )
        }
        var pseq = 0L
        val positions = (root["positions"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o.str("name"); val shares = o.num("shares") ?: 0.0
            if (name.isEmpty() || shares <= 0) null
            else Position(o.str("id").ifEmpty { newId() }, ++pseq, name, shares, o.num("avgCost") ?: 0.0)
        }
        val wl = root["watchlist"] as? JsonObject
        val watch = (wl?.get("manual") as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o.str("name").trim()
            if (name.isEmpty()) null else WatchItem(
                id = o.str("id").ifEmpty { newId() }, name = name, note = o.str("note"),
                target = o.num("target")?.takeIf { it > 0 }, lastPrice = o.num("lastPrice")?.takeIf { it > 0 },
                added = o.str("added"),
            )
        }
        val hidden = (wl?.get("hidden") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
        val so = root["settings"] as? JsonObject
        val settings = if (so == null) current.copy(watchHidden = hidden) else settingsFrom(so, current).copy(watchHidden = hidden)
        return AppData(trades, positions, watch, settings)
    }

    private fun settingsFrom(o: JsonObject, cur: AppSettings): AppSettings {
        val d = AppSettings()
        fun n(k: String, def: Double) = o.num(k) ?: def
        fun b(k: String, def: Boolean) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: def
        val theme = when (o.str("theme")) { "light" -> "light"; "auto", "auto-time", "system" -> "system"; "dark" -> "dark"; else -> cur.theme }
        val country = o.str("country").takeIf { Catalog.COUNTRIES.containsKey(it) } ?: d.country
        return cur.copy(
            country = country, theme = theme,
            // Old default colours (from before the 2026 redesign) move to the new look; custom picks are kept.
            accent = o.str("accent").takeIf { HEX.matches(it) && !it.equals("#8AB4F8", true) } ?: cur.accent,
            chartProfit = o.str("chartProfit").takeIf { HEX.matches(it) && !it.equals("#81C784", true) } ?: cur.chartProfit,
            allowance = n("allowance", d.allowance), allowUsed = n("allowUsed", 0.0), church = n("church", 0.0),
            startStock = n("startStock", 0.0), startOther = n("startOther", 0.0),
            ltcgExempt = n("ltcgExempt", d.ltcgExempt), ltcgUsed = n("ltcgUsed", 0.0), inCess = b("inCess", true),
            usMarginal = n("usMarginal", d.usMarginal), usLtRate = n("usLtRate", d.usLtRate),
            usFiling = if (o.str("usFiling") == "mfj") "mfj" else "single", usNiit = b("usNiit", false),
            ukBand = n("ukBand", d.ukBand), ukAEA = n("ukAEA", d.ukAEA),
            basis = if (o.str("basis") == "gross") "gross" else "net",
            monthlyGoal = n("monthlyGoal", 0.0), pinQuickToday = b("pinQuickToday", true),
            fxFrom = o.str("fxFrom").ifEmpty { null }, fxTo = o.str("fxTo").ifEmpty { null },
            fxAmount = n("fxAmount", 100.0),
        )
    }

    private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

    private fun JsonObject.str(k: String): String = when (val v = this[k]) {
        is JsonPrimitive -> if (v is JsonNull) "" else v.contentOrNull ?: ""
        else -> ""
    }

    private fun JsonObject.num(k: String): Double? = when (val v = this[k]) {
        is JsonPrimitive -> if (v is JsonNull) null else v.doubleOrNull ?: v.contentOrNull?.replace(',', '.')?.toDoubleOrNull()
        else -> null
    }

    /** CSV of every entry, same columns as the web app's export. */
    fun exportCsv(e: TaxEngine): String {
        val rows = ArrayList<List<String>>()
        rows += listOf("Date", "Description", "Category", "Country", "Emotion", "Broker", "Tags", "Notes", "Before tax", "After tax")
        e.trades.sortedBy { it.date }.forEach { x ->
            val base = listOf(x.date, x.desc, Catalog.label(x.kind, e.country), e.txnCountry(x), Catalog.emotionLabel(x.emotion), x.broker, x.tags.replace(",", ", "), x.notes)
            rows += if (x.kind == "taxRefund") base + listOf("", r2(x.amount).toString())
            else base + listOf(r2(e.value(x, "gross")).toString(), r2(e.value(x, "net")).toString())
        }
        return "﻿" + rows.joinToString("\n") { r -> r.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" } }
    }
}
