package com.tradetracker.app.domain

import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.Trade
import com.tradetracker.app.data.WatchItem
import java.time.LocalDate
import kotlin.math.abs

data class TradeStats(
    val count: Int,
    val wins: Int,
    val losses: Int,
    val winRate: Double,
    val avgWin: Double?,
    val avgLoss: Double?,
    val profitFactor: Double?,
    val avgPerTrade: Double,
    val best: Pair<String, Double>?,
    val worst: Pair<String, Double>?,
    val topNames: List<NameTotal>,
    val weakestNames: List<NameTotal>,
    val byEmotion: List<EmotionTotal>,
)

data class NameTotal(val name: String, val total: Double, val n: Int)
data class EmotionTotal(val label: String, val n: Int, val pl: Double, val winRate: Double)

data class PeriodStats(
    val total: Double,
    val trades: Int,
    val wins: Int,
    val losses: Int,
    val winRate: Double?,
    val avgWin: Double?,
    val avgLoss: Double?,
    val bestDay: Double?,
    val worstDay: Double?,
    val bestTrade: Pair<String, Double>?,
    val worstTrade: Pair<String, Double>?,
)

data class WatchRow(
    val key: String,
    val name: String,
    val auto: Boolean,
    val note: String,
    val count: Int,
    val last: String,
    val yearCount: Int,
    val yearPL: Double,
    val manualId: String?,
    val target: Double?,
    val lastPrice: Double?,
)

fun normName(s: String) = s.trim().replace(Regex("\\s+"), " ")
fun nameKey(s: String) = normName(s).lowercase()

object Analytics {

    fun tradeStats(e: TaxEngine, list: List<Trade>, basis: String): TradeStats? {
        val tr = list.filter { Catalog.isGain(it.kind) || Catalog.isLoss(it.kind) }
            .map { Triple(it.desc.trim().ifEmpty { "Unnamed" }, e.value(it, basis), it.emotion) }
        if (tr.isEmpty()) return null
        val w = tr.filter { it.second > 0 }
        val l = tr.filter { it.second < 0 }
        val sw = w.sumOf { it.second }
        val sl = -l.sumOf { it.second }
        val best = tr.maxBy { it.second }
        val worst = tr.minBy { it.second }
        val groups = LinkedHashMap<String, NameTotal>()
        tr.forEach { (d, v, _) ->
            val k = d.lowercase()
            val g = groups[k]
            groups[k] = if (g == null) NameTotal(d, v, 1) else g.copy(total = g.total + v, n = g.n + 1)
        }
        val arr = groups.values.sortedByDescending { it.total }
        val top = arr.take(5)
        val bottom = arr.takeLast(3).filter { it.total < 0 && it !in top }.reversed()
        val emo = LinkedHashMap<String, Triple<Int, Double, Int>>()
        tr.forEach { (_, v, em) ->
            val k = em.ifEmpty { "unset" }
            val c = emo[k] ?: Triple(0, 0.0, 0)
            emo[k] = Triple(c.first + 1, c.second + v, c.third + if (v > 0) 1 else 0)
        }
        val emoRows = emo.map { (k, c) ->
            EmotionTotal(
                if (k == "unset") "Not set" else Catalog.emotionLabel(k).ifEmpty { k },
                c.first, c.second, if (c.first > 0) c.third * 100.0 / c.first else 0.0,
            )
        }.sortedByDescending { it.pl }
        return TradeStats(
            count = tr.size, wins = w.size, losses = l.size, winRate = w.size * 100.0 / tr.size,
            avgWin = if (w.isNotEmpty()) sw / w.size else null,
            avgLoss = if (l.isNotEmpty()) -sl / l.size else null,
            profitFactor = if (sl > 0) sw / sl else null,
            avgPerTrade = (sw - sl) / tr.size,
            best = best.first to best.second, worst = worst.first to worst.second,
            topNames = top, weakestNames = bottom, byEmotion = emoRows,
        )
    }

    fun periodStats(e: TaxEngine, start: LocalDate, end: LocalDate, basis: String): PeriodStats {
        val list = e.periodTxns(start, end)
        val byDay = LinkedHashMap<String, Double>()
        var d = start
        while (!d.isAfter(end)) { byDay[d.toString()] = 0.0; d = d.plusDays(1) }
        list.forEach { x ->
            if (!byDay.containsKey(x.date)) return@forEach
            byDay[x.date] = byDay.getValue(x.date) + e.entryValue(x, basis)
        }
        val daily = byDay.values.toList()
        val trades = list.filter { Catalog.isGain(it.kind) || Catalog.isLoss(it.kind) }
        val vals = trades.map { it to e.value(it, basis) }
        val wins = vals.filter { it.second > 0 }
        val losses = vals.filter { it.second < 0 }
        val active = daily.count { abs(it) >= 0.005 }
        val label = { x: Trade -> x.desc.ifEmpty { Catalog.label(x.kind, e.country) } }
        return PeriodStats(
            total = daily.sum(),
            trades = trades.size, wins = wins.size, losses = losses.size,
            winRate = if (trades.isNotEmpty()) wins.size * 100.0 / trades.size else null,
            avgWin = if (wins.isNotEmpty()) wins.sumOf { it.second } / wins.size else null,
            avgLoss = if (losses.isNotEmpty()) losses.sumOf { it.second } / losses.size else null,
            bestDay = if (active > 0) daily.max() else null,
            worstDay = if (active > 0) daily.min() else null,
            bestTrade = vals.maxByOrNull { it.second }?.let { label(it.first) to it.second },
            worstTrade = vals.minByOrNull { it.second }?.let { label(it.first) to it.second },
        )
    }

    fun watchRows(e: TaxEngine, watch: List<WatchItem>, settings: AppSettings, year: Int, basis: String): List<WatchRow> {
        data class Info(var name: String, var count: Int, var last: String)
        val auto = LinkedHashMap<String, Info>()
        e.trades.forEach { x ->
            if (e.txnCountry(x) != e.country) return@forEach
            if (!(Catalog.isGain(x.kind) || Catalog.isLoss(x.kind))) return@forEach
            val name = normName(x.desc)
            if (name.isEmpty()) return@forEach
            val k = nameKey(name)
            val cur = auto.getOrPut(k) { Info(name, 0, "") }
            cur.count++
            if (cur.last.isEmpty() || x.date > cur.last) cur.last = x.date
            cur.name = name
        }
        val hidden = settings.watchHidden.map { nameKey(it) }.toSet()
        val rows = ArrayList<WatchRow>()
        auto.forEach { (k, info) ->
            if (k in hidden) return@forEach
            var yPL = 0.0; var yCount = 0
            e.trades.forEach { x ->
                if (yearOf(x.date) != year || e.txnCountry(x) != e.country || nameKey(x.desc) != k) return@forEach
                if (!(Catalog.isGain(x.kind) || Catalog.isLoss(x.kind))) return@forEach
                yCount++; yPL += e.value(x, basis)
            }
            rows += WatchRow(k, info.name, true, "", info.count, info.last, yCount, yPL, null, null, null)
        }
        watch.forEach { m ->
            val k = nameKey(m.name)
            if (k.isEmpty()) return@forEach
            val i = rows.indexOfFirst { it.key == k }
            if (i >= 0) {
                rows[i] = rows[i].copy(note = m.note, manualId = m.id, target = m.target, lastPrice = m.lastPrice)
                return@forEach
            }
            if (k in hidden) return@forEach
            rows += WatchRow(k, m.name, false, m.note, 0, "", 0, 0.0, m.id, m.target, m.lastPrice)
        }
        return rows.sortedBy { it.name.lowercase() }
    }

    fun suggestNames(e: TaxEngine, watch: List<WatchItem>, q: String): List<String> {
        val qk = nameKey(q)
        if (qk.isEmpty()) return emptyList()
        val names = LinkedHashMap<String, String>()
        e.trades.forEach { x -> val n = normName(x.desc); if (n.isNotEmpty()) names.putIfAbsent(nameKey(n), n) }
        watch.forEach { w -> val n = normName(w.name); if (n.isNotEmpty()) names.putIfAbsent(nameKey(n), n) }
        return names.filter { it.key.contains(qk) && it.key != qk }
            .values.sortedWith(compareBy({ if (nameKey(it).startsWith(qk)) 0 else 1 }, { it.lowercase() }))
            .take(6)
    }

    fun allTags(trades: List<Trade>): List<String> =
        trades.flatMap { t -> t.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() } }.distinct().sorted()

    fun allBrokers(trades: List<Trade>): List<String> =
        trades.map { it.broker.trim() }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }

    fun parseTags(s: String): List<String> =
        s.split(Regex("[,;#]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(12)
}
