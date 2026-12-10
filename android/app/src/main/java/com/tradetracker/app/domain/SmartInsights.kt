package com.tradetracker.app.domain

import com.tradetracker.app.data.Trade
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Plain-language insights worked out on the phone from the user's own trades.
 * Free and offline: nothing leaves the device.
 */
enum class InsightTone { GOOD, BAD, INFO, TAX }

data class Insight(val key: String, val title: String, val body: String, val tone: InsightTone)

object SmartInsights {

    private const val MIN_TRADES = 4

    private data class Row(val t: Trade, val v: Double, val date: LocalDate)

    private fun rows(e: TaxEngine, year: Int, basis: String): List<Row> =
        e.yearTrades(year)
            .filter { Catalog.isGain(it.kind) || Catalog.isLoss(it.kind) }
            .mapNotNull { t -> runCatching { LocalDate.parse(t.date) }.getOrNull()?.let { Row(t, e.value(t, basis), it) } }
            .sortedWith(compareBy({ it.date }, { it.t.seq }))

    private fun name(t: Trade) = normName(t.desc).ifEmpty { "Unnamed" }

    fun build(e: TaxEngine, year: Int, basis: String, today: LocalDate = e.today): List<Insight> {
        val f = e.fmt
        val out = ArrayList<Insight>()
        val rs = rows(e, year, basis)
        val c = e.calcYear(year)

        // --- Win/loss balance: does the average loss eat the average win? ---
        val wins = rs.filter { it.v > 0 }
        val losses = rs.filter { it.v < 0 }
        if (rs.size >= MIN_TRADES && wins.isNotEmpty() && losses.isNotEmpty()) {
            val aw = wins.sumOf { it.v } / wins.size
            val al = -losses.sumOf { it.v } / losses.size
            val wr = wins.size.toDouble() / rs.size
            val need = al / (aw + al) // win rate needed to break even with these averages
            val ratio = al / aw
            if (ratio >= 1.2) {
                out += Insight(
                    "riskReward", "Losses are bigger than wins",
                    "Your average loss (${f.money(al)}) is ${fx(ratio)}× your average win (${f.money(aw)}). " +
                        "At that size you need a ${pctI(need)} win rate to break even; yours is ${pctI(wr)}. " +
                        "Cutting losers earlier would help most.",
                    if (wr >= need) InsightTone.INFO else InsightTone.BAD,
                )
            } else if (aw / al >= 1.5) {
                out += Insight(
                    "riskReward", "Winners run, losers stay small",
                    "Your average win (${f.money(aw)}) is ${fx(aw / al)}× your average loss (${f.money(al)}). " +
                        "With that edge you'd break even at just ${pctI(need)} wins; you're at ${pctI(wr)}.",
                    InsightTone.GOOD,
                )
            }
        }

        // --- Win rate lately vs earlier in the year ---
        val cut = today.minusDays(30)
        val recent = rs.filter { it.date.isAfter(cut) && !it.date.isAfter(today) }
        val earlier = rs.filter { !it.date.isAfter(cut) }
        if (recent.size >= 3 && earlier.size >= 3) {
            val r1 = recent.count { it.v > 0 }.toDouble() / recent.size
            val r0 = earlier.count { it.v > 0 }.toDouble() / earlier.size
            val d = (r1 - r0) * 100
            if (abs(d) >= 10) {
                out += Insight(
                    "trend",
                    if (d > 0) "Your win rate is rising" else "Your win rate is slipping",
                    "Last 30 days: ${pctI(r1)} wins over ${recent.size} trades, against ${pctI(r0)} before that. " +
                        if (d > 0) "Whatever you changed is working." else "Worth a look at what changed in your setups.",
                    if (d > 0) InsightTone.GOOD else InsightTone.BAD,
                )
            }
        }

        // --- Current streak of winning or losing trades ---
        if (rs.size >= 3) {
            val lastSign = rs.last().v > 0
            val n = rs.reversed().takeWhile { (it.v > 0) == lastSign && abs(it.v) >= 0.005 }.size
            if (n >= 3) {
                val sum = rs.takeLast(n).sumOf { it.v }
                out += Insight(
                    "streak",
                    if (lastSign) "$n winners in a row" else "$n losers in a row",
                    if (lastSign) "Your last $n trades all closed green, ${f.signed(sum)} together. Stick to the plan that got you here."
                    else "Your last $n trades all closed red, ${f.money(sum)} together. A short break or smaller size can stop a tilt.",
                    if (lastSign) InsightTone.GOOD else InsightTone.BAD,
                )
            }
        }

        // --- Best and worst weekday ---
        if (rs.size >= 6) {
            val byDay = rs.groupBy { it.date.dayOfWeek }.filterValues { it.size >= 2 }
            if (byDay.size >= 2) {
                val totals = byDay.mapValues { (_, l) -> l.sumOf { it.v } }
                val best = totals.maxBy { it.value }
                val worst = totals.minBy { it.value }
                if (best.value > 0 && worst.value < 0) {
                    out += Insight(
                        "weekday", "${dayName(best.key, f.locale)}s are your best day",
                        "${dayName(best.key, f.locale)} trades made ${f.signed(best.value)} (${byDay.getValue(best.key).size} trades). " +
                            "${dayName(worst.key, f.locale)}s are the weakest at ${f.money(worst.value)}.",
                        InsightTone.INFO,
                    )
                } else if (best.value > 0) {
                    out += Insight(
                        "weekday", "${dayName(best.key, f.locale)}s are your best day",
                        "${dayName(best.key, f.locale)} trades made ${f.signed(best.value)} over ${byDay.getValue(best.key).size} trades.",
                        InsightTone.INFO,
                    )
                }
            }
        }

        // --- Where the profit comes from ---
        val byName = rs.groupBy { nameKey(name(it.t)) }
        val winTotal = rs.filter { it.v > 0 }.sumOf { it.v }
        if (byName.size >= 3 && winTotal > 0) {
            val top = byName.maxBy { (_, l) -> l.sumOf { it.v } }
            val topSum = top.value.sumOf { it.v }
            val share = topSum / winTotal
            if (topSum > 0 && share >= 0.4) {
                out += Insight(
                    "concentration", "${name(top.value.first().t)} carries your year",
                    "${name(top.value.first().t)} made ${f.signed(topSum)}, ${pctI(share)} of all the profit your winning trades brought in. " +
                        "Great pick, but one name is driving most of your P/L.",
                    InsightTone.INFO,
                )
            }
        }

        // --- A name you keep losing on ---
        val repeatLoser = byName.values
            .filter { l -> l.size >= 2 && l.sumOf { it.v } < 0 && l.count { it.v < 0 } >= 2 }
            .minByOrNull { l -> l.sumOf { it.v } }
        if (repeatLoser != null) {
            val s = repeatLoser.sumOf { it.v }
            out += Insight(
                "repeatLoser", "${name(repeatLoser.first().t)} keeps costing you",
                "${repeatLoser.size} trades, ${repeatLoser.count { it.v < 0 }} of them losses, ${f.money(s)} in total. Maybe take it off the list for a while.",
                InsightTone.BAD,
            )
        }

        // --- One big loss that erased a lot of gains ---
        val grossWin = wins.sumOf { it.v }
        val biggest = losses.minByOrNull { it.v }
        if (biggest != null && grossWin > 0 && -biggest.v / grossWin >= 0.25 && rs.size >= MIN_TRADES) {
            out += Insight(
                "bigLoss", "One trade undid a lot",
                "${name(biggest.t)} on ${biggest.date.dayOfMonth} ${Catalog.MONTHS[biggest.date.monthValue - 1]} lost ${f.money(-biggest.v)}, " +
                    "${pctI(-biggest.v / grossWin)} of everything your winners made. A fixed stop-loss keeps one trade from costing that much.",
                InsightTone.BAD,
            )
        }

        // --- Emotion: which mood costs money ---
        val tagged = rs.filter { it.t.emotion.isNotEmpty() }
        if (tagged.size >= 4) {
            val byEmo = tagged.groupBy { it.t.emotion }.filterValues { it.size >= 2 }
            val worst = byEmo.minByOrNull { (_, l) -> l.sumOf { it.v } }
            val best = byEmo.maxByOrNull { (_, l) -> l.sumOf { it.v } }
            if (worst != null && worst.value.sumOf { it.v } < 0) {
                val label = Catalog.emotionLabel(worst.key).ifEmpty { worst.key }
                out += Insight(
                    "emotion", "Trading on $label costs you",
                    "Trades marked $label: ${worst.value.size}, ${pctI(worst.value.count { it.v > 0 }.toDouble() / worst.value.size)} wins, ${f.money(worst.value.sumOf { it.v })}." +
                        if (best != null && best.key != worst.key && best.value.sumOf { it.v } > 0)
                            " ${Catalog.emotionLabel(best.key).ifEmpty { best.key }} trades made ${f.signed(best.value.sumOf { it.v })}." else "",
                    InsightTone.BAD,
                )
            }
        }

        // --- Monthly goal ---
        val goal = e.s.monthlyGoal
        if (goal > 0 && year == today.year) {
            val ms = today.withDayOfMonth(1)
            val now = e.sumPeriod(e.periodTxns(ms, today), basis)
            val left = goal - now
            val daysLeft = today.lengthOfMonth() - today.dayOfMonth
            out += if (left <= 0) Insight(
                "goal", "Monthly goal reached",
                "${Catalog.MONTHS[today.monthValue - 1]} is at ${f.money(now)}, above your ${f.money(goal)} goal. Protecting it now matters more than adding to it.",
                InsightTone.GOOD,
            ) else Insight(
                "goal", "${f.money(left)} to your monthly goal",
                "${Catalog.MONTHS[today.monthValue - 1]} is at ${f.money(now)} of ${f.money(goal)}, with $daysLeft day${if (daysLeft == 1) "" else "s"} left.",
                InsightTone.INFO,
            )
        }

        out += taxHints(e, year, c, today)
        return out
    }

    /** Tax tips from the same numbers the Overview's tax estimate uses. */
    private fun taxHints(e: TaxEngine, year: Int, c: YearCalc, today: LocalDate): List<Insight> {
        val f = e.fmt
        val out = ArrayList<Insight>()
        val cur = year == today.year
        val daysToYearEnd = if (cur) (LocalDate.of(year, 12, 31).toEpochDay() - today.toEpochDay()).toInt() else -1
        when (e.country) {
            "DE" -> {
                val left = max(0.0, e.s.allowance - e.s.allowUsed - c.allowanceUsed)
                if (cur && left >= 1 && c.trades.isNotEmpty()) {
                    out += Insight(
                        "taxAllowance", "${f.money(left)} of tax-free allowance left",
                        "Your Sparer-Pauschbetrag still covers ${f.money(left)} of gains this year. " +
                            "Taking profits up to that amount before 31 Dec costs no tax" +
                            (if (daysToYearEnd in 0..45) " (${daysToYearEnd} days to go)." else "."),
                        InsightTone.TAX,
                    )
                }
                val carry = c.stockCarry + c.otherCarry
                if (carry >= 1) {
                    out += Insight(
                        "taxCarry", "${f.money(carry)} of losses still unused",
                        (if (c.stockCarry >= 1) "Share losses of ${f.money(c.stockCarry)} can only offset share gains. " else "") +
                            (if (c.otherCarry >= 1) "Other losses of ${f.money(c.otherCarry)} offset any gains. " else "") +
                            "Unused losses carry into next year, so a later profit is shielded from tax.",
                        InsightTone.TAX,
                    )
                }
                if (c.totalTax >= 1) {
                    out += Insight(
                        "taxDue", "About ${f.money(c.totalTax)} tax on this year",
                        "That's ${pctI(e.taxRates().total)} on ${f.money(c.taxable)} of taxable gains, after losses and allowance. " +
                            "Your bank usually withholds it already; check the yearly tax statement.",
                        InsightTone.TAX,
                    )
                }
            }
            else -> {
                if (c.totalTax >= 1) {
                    out += Insight(
                        "taxDue", "About ${f.money(c.totalTax)} tax on this year",
                        "Estimated from your ${f.info.name} settings. Set money aside for it so the bill isn't a surprise.",
                        InsightTone.TAX,
                    )
                }
                val net = c.grossPL
                if (cur && net > 0 && c.grossLosses == 0.0 && daysToYearEnd in 0..45 && c.trades.size >= 2) {
                    out += Insight(
                        "taxHarvest", "No losses booked this year",
                        "If you hold losing positions, selling them before 31 Dec would offset part of your ${f.money(net)} gains. Check local wash-sale rules first.",
                        InsightTone.TAX,
                    )
                }
            }
        }
        return out
    }

    private fun dayName(d: DayOfWeek, l: Locale) = d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    private fun pctI(f: Double) = "${Math.round(f * 100)}%"
    private fun fx(v: Double) = String.format(Locale.US, "%.1f", v)
}
