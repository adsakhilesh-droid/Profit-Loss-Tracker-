package com.tradetracker.app.domain

import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.Trade
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Rates(
    val cap: Double, val soli: Double, val church: Double, val total: Double, val nf: Double,
    val k: Double, val stcg: Double, val ltcg: Double, val cess: Double,
)

/** Running state while the German year is replayed in date order. */
class LedgerState(
    var room: Double, var potStock: Double, var potOther: Double,
    var taxedStock: Double = 0.0, var taxedOther: Double = 0.0,
)

data class LedgerRow(val gross: Double = 0.0, val taxfree: Double = 0.0, val refund: Double = 0.0)
data class LedgerResult(val state: LedgerState, val rows: Map<String, LedgerRow>, val rates: Rates)

data class YearCalc(
    val trades: List<Trade>,
    val net: Double,
    val netGains: Double,
    val grossGains: Double,
    val grossLosses: Double,
    val grossPL: Double,
    val lossUsed: Double,
    val stockCarry: Double,
    val otherCarry: Double,
    val allowance: Double,
    val allowanceUsed: Double,
    val taxable: Double,
    val totalTax: Double,
    /** Tax estimate lines (label, formatted value); last line is the total. */
    val lines: List<Pair<String, String>>,
    val note: String,
)

data class MonthValue(var net: Double = 0.0, var gross: Double = 0.0, var n: Int = 0)
data class WorkWeek(val w: Int, val start: LocalDate, val end: LocalDate)
data class WeekTotal(val w: Int, val start: LocalDate?, val end: LocalDate?, val total: Double, val n: Int)
data class EquityPoint(val date: String, val day: Double, val cum: Double)
data class Streaks(val greenDays: Int, val activeDays: Int, val bestGreen: Int, val bestDayStreak: Int)

/**
 * Port of the web app's tax maths. All amounts are in the active country's currency.
 * Germany: gains entered AFTER tax, losses BEFORE tax, replayed through a chronological ledger.
 * Every other country: amounts entered BEFORE tax.
 */
class TaxEngine(
    trades: List<Trade>,
    val s: AppSettings,
    val today: LocalDate = LocalDate.now(),
) {
    /** Insertion order: index in this list = the web app's array index. */
    val trades: List<Trade> = trades.sortedBy { it.seq }
    private val indexOf: Map<String, Int> = this.trades.withIndex().associate { it.value.id to it.index }
    val country: String = if (Catalog.COUNTRIES.containsKey(s.country)) s.country else "DE"
    val fmt = Fmt(country)
    val isGross: Boolean get() = country != "DE"
    val isIN: Boolean get() = country == "IN"
    private val ledgerCache = HashMap<Int, LedgerResult>()

    fun txnCountry(x: Trade): String {
        x.country?.let { if (Catalog.COUNTRIES.containsKey(it)) return it }
        return when (x.kind) {
            "stcg", "ltcg", "stcl", "ltcl" -> "IN"
            "stockGain", "stockLoss", "otherGain", "otherLoss" -> "DE"
            else -> country
        }
    }

    fun taxRates(churchPct: Double? = null): Rates {
        if (isGross && country != "IN") return Rates(0.2, 0.0, 0.0, 0.2, 0.8, 0.0, 0.2, 0.2, 1.0)
        if (isIN) {
            val cess = if (s.inCess) 1.04 else 1.0
            return Rates(0.20, 0.0, 0.0, 0.20 * cess, 1 - 0.20 * cess, 0.0, 0.20 * cess, 0.125 * cess, cess)
        }
        val k = (churchPct ?: s.church) / 100.0
        val cap = 0.25 / (1 + 0.25 * k)
        val soli = cap * 0.055
        val church = cap * k
        val total = cap + soli + church
        return Rates(cap, soli, church, total, 1 - total, k, total, total, 1.0)
    }

    // ---------- German chronological ledger ----------
    private fun ledgerInit(year: Int): LedgerState {
        val cur = year == today.year
        return LedgerState(
            room = max(0.0, s.allowance - s.allowUsed),
            potStock = if (cur) s.startStock else 0.0,
            potOther = if (cur) s.startOther else 0.0,
        )
    }

    fun shieldFor(l: LedgerState, kind: String) = l.room + l.potOther + (if (kind == "stockGain") l.potStock else 0.0)
    fun poolFor(l: LedgerState, kind: String) = if (kind == "stockLoss") l.taxedStock else l.taxedStock + l.taxedOther

    private fun stepGain(l: LedgerState, x: Trade, net: Double, r: Rates): LedgerRow {
        val sh = shieldFor(l, x.kind)
        val g = gainGross(net, sh, r.total)
        val absorbed = min(g, sh)
        var need = absorbed
        if (x.kind == "stockGain") { val u = min(need, l.potStock); l.potStock -= u; need -= u }
        var u = min(need, l.potOther); l.potOther -= u; need -= u
        u = min(need, l.room); l.room -= u; need -= u
        if (x.kind == "stockGain") l.taxedStock += g - absorbed else l.taxedOther += g - absorbed
        return LedgerRow(gross = g, taxfree = absorbed)
    }

    private fun stepLoss(l: LedgerState, x: Trade, gross: Double, r: Rates): LedgerRow {
        var rest = gross
        var off = 0.0
        if (x.kind == "stockLoss") {
            off = min(rest, l.taxedStock); l.taxedStock -= off; rest -= off; l.potStock += rest
        } else {
            var o = min(rest, l.taxedOther); l.taxedOther -= o; rest -= o; off += o
            o = min(rest, l.taxedStock); l.taxedStock -= o; rest -= o; off += o
            l.potOther += rest
        }
        return LedgerRow(refund = off * r.total)
    }

    /** limitDate/limitIdx: only entries before that position. excludeId: skip the entry being edited. */
    fun runLedger(year: Int, limitDate: String? = null, limitIdx: Int = Int.MAX_VALUE, excludeId: String? = null): LedgerResult {
        val r = taxRates()
        val l = ledgerInit(year)
        val rows = HashMap<String, LedgerRow>()
        trades.withIndex()
            .filter { (_, x) -> yearOf(x.date) == year && x.id != excludeId && txnCountry(x) == country }
            .sortedWith(compareBy({ it.value.date }, { it.index }))
            .forEach { (i, x) ->
                if (limitDate != null && !(x.date < limitDate || (x.date == limitDate && i < limitIdx))) return@forEach
                if (Catalog.isGain(x.kind)) rows[x.id] = stepGain(l, x, x.amount, r)
                else if (Catalog.isLoss(x.kind)) rows[x.id] = stepLoss(l, x, x.amount, r)
            }
        return LedgerResult(l, rows, r)
    }

    fun ledger(year: Int): LedgerResult = ledgerCache.getOrPut(year) { runLedger(year) }

    fun indexOfTrade(id: String): Int = indexOf[id] ?: Int.MAX_VALUE

    /** Value of one entry: gains positive, losses negative. basis = "net" (after tax) or "gross" (before tax). */
    fun value(x: Trade, basis: String): Double {
        val a = x.amount
        if (!Catalog.isGain(x.kind) && !Catalog.isLoss(x.kind)) return 0.0
        val c = txnCountry(x)
        if (c != "DE") {
            if (Catalog.isLoss(x.kind)) return -a
            if (basis == "gross") return a
            return a * (1 - rateForKind(x.kind, c, yearOf(x.date)))
        }
        val row = ledger(yearOf(x.date)).rows[x.id]
        if (Catalog.isGain(x.kind)) return if (basis == "net") a else (row?.gross ?: a)
        // A loss counts in full on both bases. The tax it gets back is counted once, through its own
        // "Tax refund" entry (as in the yearly total), so it is never added twice.
        return -a
    }

    fun rateForKind(kind: String, code: String = country, year: Int = today.year): Double = when (code) {
        "US" -> if (kind == "shortGain") s.usMarginal / 100 else s.usLtRate / 100
        "JP" -> 0.20315
        "GB" -> s.ukBand / 100
        "FR" -> frRate(year)
        "CN" -> 0.0
        "IN" -> if (kind == "ltcg") taxRates().ltcg else taxRates().stcg
        else -> taxRates().total
    }

    /** Top of the US 0% long-term bracket (taxable income) for the tax year. */
    fun usThreshold(year: Int = today.year): Double {
        val y = year.coerceIn(US_LT0.keys.min(), US_LT0.keys.max())
        val (single, mfj) = US_LT0.getValue(y)
        return if (s.usFiling == "mfj") mfj else single
    }

    fun yearTrades(year: Int) = trades.filter { yearOf(it.date) == year && txnCountry(it) == country }

    private fun genericCalc(year: Int): YearCalc {
        val m = fmt::money
        val t = yearTrades(year)
        var shortGain = 0.0; var longGain = 0.0; var gain = 0.0
        var shortLoss = 0.0; var longLoss = 0.0; var loss = 0.0; var refund = 0.0
        t.forEach { x ->
            val a = x.amount
            when {
                x.kind == "taxRefund" -> refund += a
                Catalog.isLoss(x.kind) -> {
                    loss += a
                    if (x.kind == "shortLoss") shortLoss += a
                    if (x.kind == "longLoss") longLoss += a
                }
                else -> {
                    gain += a
                    if (x.kind == "shortGain") shortGain += a
                    if (x.kind == "longGain") longGain += a
                }
            }
        }
        val grossPL = gain - loss
        var allowance = 0.0; var allowanceUsed = 0.0; var taxable = 0.0; var totalTax = 0.0
        val lines = ArrayList<Pair<String, String>>()
        var note = ""
        when (country) {
            "US" -> {
                val marg = s.usMarginal / 100; val lt = s.usLtRate / 100; val thr = usThreshold(year)
                var nst = shortGain - shortLoss
                var nlt = longGain - longLoss
                if (nst < 0) { nlt += nst; nst = 0.0 }
                if (nlt < 0) { nst += nlt; nlt = 0.0 }
                nst = max(0.0, nst); nlt = max(0.0, nlt)
                allowance = thr; allowanceUsed = min(nlt, thr)
                taxable = nst + max(0.0, nlt - thr)
                val stTax = nst * marg
                val ltTax = max(0.0, nlt - thr) * lt
                val niit = if (s.usNiit) taxable * 0.038 else 0.0
                totalTax = stTax + ltTax + niit
                lines += "Net ST gain (≤1 yr)" to m(nst)
                lines += "Net LT gain (>1 yr)" to m(nlt)
                lines += "LT taxed at 0% (bracket)" to m(-allowanceUsed)
                lines += "ST tax @ ${pct2(marg)}" to m(stTax)
                lines += "LT tax @ ${pct2(lt)}" to m(ltTax)
                if (s.usNiit) lines += "NIIT @ 3.8%" to m(niit)
                note = "US estimate ($year): ST at your marginal ${pct2(marg)}, LT 0% up to ${m(thr)} then ${pct2(lt)}. The 0% band counts your other taxable income too, so this assumes the gains are your only income. NIIT ${if (s.usNiit) "included" else "not included"}; wash sales not modeled."
            }
            "GB" -> {
                val band = s.ukBand / 100; val a = s.ukAEA
                val netGain = max(0.0, gain - loss)
                allowance = a; allowanceUsed = min(netGain, a)
                taxable = max(0.0, netGain - a)
                totalTax = taxable * band
                lines += "Net gains" to m(netGain)
                lines += "Annual exempt amount" to m(-allowanceUsed)
                lines += "CGT @ ${pct2(band)}" to m(totalTax)
                note = "UK estimate (2024/25+): gains above the ${m(a)} AEA taxed at ${pct2(band)} on shares. Losses offset gains and carry forward; the AEA cannot be carried over."
            }
            "JP" -> {
                taxable = max(0.0, gain - loss); totalTax = taxable * 0.20315
                lines += "Net gains" to m(taxable)
                lines += "Tax @ 20.315% (15+5+0.315)" to m(totalTax)
                note = "Japan estimate: listed shares taxed separately at 20.315%. Losses carry forward up to 3 years if you file."
            }
            "FR" -> {
                val fr = frRate(year)
                taxable = max(0.0, gain - loss); totalTax = taxable * fr
                lines += "Net gains" to m(taxable)
                lines += "PFU flat tax @ ${pct2(fr)} (12.8+${if (fr > 0.3) "18.6" else "17.2"})" to m(totalTax)
                note = "France estimate: PFU ${pct2(fr)} on securities gains (31.4% from 2026). Progressive-scale opt-in, holding allowances and PEA not modeled."
            }
            "CN" -> {
                lines += "Net gains (exempt)" to m(max(0.0, gain - loss))
                lines += "Tax @ 0%" to m(0.0)
                note = "China: gains on listed A-shares are currently exempt from individual income tax — estimate is 0%."
            }
        }
        lines += "Total tax (est.)" to m(totalTax)
        return YearCalc(
            trades = t, net = grossPL - totalTax + refund, netGains = gain, grossGains = gain, grossLosses = loss,
            grossPL = grossPL, lossUsed = min(gain, loss), stockCarry = 0.0, otherCarry = 0.0,
            allowance = allowance, allowanceUsed = allowanceUsed, taxable = taxable, totalTax = totalTax,
            lines = lines, note = note,
        )
    }

    fun calcYear(year: Int): YearCalc {
        if (country != "DE" && country != "IN") return genericCalc(year)
        val r = taxRates()
        val t = yearTrades(year)
        val m = fmt::money
        if (isIN) {
            var stcg = 0.0; var ltcg = 0.0; var stcl = 0.0; var ltcl = 0.0; var refund = 0.0
            t.forEach { x ->
                when (x.kind) {
                    "stcg" -> stcg += x.amount
                    "ltcg" -> ltcg += x.amount
                    "stcl" -> stcl += x.amount
                    "ltcl" -> ltcl += x.amount
                    "taxRefund" -> refund += x.amount
                }
            }
            var stNet = stcg - stcl
            var ltNet = ltcg - ltcl
            var stCarry = 0.0; var ltCarry = 0.0
            // LTCL can only offset LTCG; leftover LTCL carries forward as long-term loss
            if (ltNet < 0) { ltCarry = -ltNet; ltNet = 0.0 }
            // leftover STCL may offset the remaining LTCG; the rest carries forward as short-term loss
            if (stNet < 0) { val use = min(-stNet, ltNet); ltNet -= use; stCarry = -stNet - use; stNet = 0.0 }
            val exemptTotal = if (s.ltcgExempt > 0) s.ltcgExempt else 125000.0
            val exempt = max(0.0, exemptTotal - s.ltcgUsed)
            val ltTaxable = max(0.0, ltNet - exempt)
            val exemptionUsed = min(exempt, ltNet)
            val stTax = stNet * r.stcg
            val ltTax = ltTaxable * r.ltcg
            val totalTax = stTax + ltTax
            val grossPL = stcg + ltcg - stcl - ltcl
            val lines = listOf(
                "STCG (net)" to m(stNet),
                "LTCG (net, before exemption)" to m(ltNet),
                "LTCG taxable after exemption" to m(ltTaxable),
                "STCG tax" to m(stTax),
                "LTCG tax" to m(ltTax),
                "Total tax (est.)" to m(totalTax),
            )
            return YearCalc(
                trades = t, net = grossPL - totalTax + refund, netGains = stcg + ltcg, grossGains = stcg + ltcg,
                grossLosses = stcl + ltcl, grossPL = grossPL,
                lossUsed = min(stcl, stcg) + min(ltcl + max(0.0, stcl - stcg), ltcg),
                stockCarry = stCarry, otherCarry = ltCarry, allowance = exemptTotal, allowanceUsed = exemptionUsed,
                taxable = stNet + ltTaxable, totalTax = totalTax, lines = lines,
                note = "STCG ${fmt.pct(r.stcg)} · LTCG ${fmt.pct(r.ltcg)}${if (r.cess > 1) " (incl. 4% cess)" else ""}.",
            )
        }
        // --- Germany ---
        val lg = ledger(year)
        var sg = 0.0; var sl = 0.0; var og = 0.0; var ol = 0.0
        var net = 0.0; var netGains = 0.0; var grossGains = 0.0; var grossLosses = 0.0
        t.forEach { x ->
            val a = x.amount
            val g = if (Catalog.isGain(x.kind)) (lg.rows[x.id]?.gross ?: (a / r.nf)) else 0.0
            when (x.kind) {
                "stockGain" -> { sg += g; netGains += a; grossGains += g; net += a }
                "otherGain" -> { og += g; netGains += a; grossGains += g; net += a }
                "stockLoss" -> { sl += a; grossLosses += a; net -= a }
                "otherLoss" -> { ol += a; grossLosses += a; net -= a }
                "taxRefund" -> net += a
            }
        }
        val cur = year == today.year
        var stockPool = (if (cur) s.startStock else 0.0) + sl
        var otherPool = (if (cur) s.startOther else 0.0) + ol
        val stockUsed = min(stockPool, sg); stockPool -= stockUsed; sg -= stockUsed
        var otherUsed = min(otherPool, og); otherPool -= otherUsed; og -= otherUsed
        val onStock = min(otherPool, sg); otherPool -= onStock; sg -= onStock; otherUsed += onStock
        val taxBase = sg + og
        val remAllow = max(0.0, s.allowance - s.allowUsed)
        val allowanceUsed = min(remAllow, taxBase)
        val taxable = taxBase - allowanceUsed
        val capTax = taxable * r.cap
        val soli = taxable * r.soli
        val church = taxable * r.church
        val lines = ArrayList<Pair<String, String>>()
        lines += "Taxable after losses & allowance" to m(taxable)
        lines += "Capital gains tax" to m(capTax)
        lines += "Solidarity surcharge" to m(soli)
        if (r.k > 0) lines += "Church tax" to m(church)
        lines += "Total tax (est.)" to m(capTax + soli + church)
        return YearCalc(
            trades = t, net = net, netGains = netGains, grossGains = grossGains, grossLosses = grossLosses,
            grossPL = grossGains - grossLosses, lossUsed = stockUsed + otherUsed, stockCarry = stockPool,
            otherCarry = otherPool, allowance = s.allowance, allowanceUsed = allowanceUsed, taxable = taxable,
            totalTax = capTax + soli + church, lines = lines, note = "Combined rate ${fmt.pct(r.total)} on the taxable amount.",
        )
    }

    fun monthlyData(year: Int): List<MonthValue> {
        val r = taxRates()
        val m = List(12) { MonthValue() }
        val lg = if (isGross) null else ledger(year)
        trades.forEach { x ->
            if (yearOf(x.date) != year || txnCountry(x) != country) return@forEach
            val o = m[monthOf(x.date)]
            val a = x.amount
            o.n++
            when {
                Catalog.isGain(x.kind) -> if (isGross) {
                    o.gross += a; o.net += a * (1 - rateForKind(x.kind, country, year))
                } else {
                    o.net += a; o.gross += lg?.rows?.get(x.id)?.gross ?: (a / r.nf)
                }
                Catalog.isLoss(x.kind) -> { o.net -= a; o.gross -= a }
                x.kind == "taxRefund" -> o.net += a
            }
        }
        return m
    }

    fun periodTxns(start: LocalDate, end: LocalDate): List<Trade> {
        val a = start.toString(); val b = end.toString()
        return trades.filter { txnCountry(it) == country && it.date >= a && it.date <= b }
            .sortedWith(compareBy({ it.date }, { it.id }))
    }

    fun sumPeriod(list: List<Trade>, basis: String): Double = list.sumOf { x ->
        when {
            x.kind == "taxRefund" -> if (basis == "net") x.amount else 0.0
            Catalog.isGain(x.kind) || Catalog.isLoss(x.kind) -> value(x, basis)
            else -> 0.0
        }
    }

    fun entryValue(x: Trade, basis: String): Double =
        if (x.kind == "taxRefund") (if (basis == "net") x.amount else 0.0) else value(x, basis)

    /** Work weeks = Monday–Friday blocks inside the month (week 1 starts on the 1st or the first Monday). */
    fun workWeeks(year: Int, month0: Int): List<WorkWeek> {
        val ym = YearMonth.of(year, month0 + 1)
        val last = ym.lengthOfMonth()
        val weeks = ArrayList<WorkWeek>()
        fun dow(d: Int) = ym.atDay(d).dayOfWeek
        var day = 1
        when (dow(1)) { DayOfWeek.SUNDAY -> day = 2; DayOfWeek.SATURDAY -> day = 3; else -> {} }
        while (day <= last) {
            val dw = dow(day)
            if (dw == DayOfWeek.SATURDAY || dw == DayOfWeek.SUNDAY) { day++; continue }
            val monOffset = dw.value - 1 // Mon=0 … Fri=4
            var fri = min(day + (4 - monOffset), last)
            while (fri > day) {
                val fd = dow(fri)
                if (fd != DayOfWeek.SATURDAY && fd != DayOfWeek.SUNDAY) break
                fri--
            }
            if (day <= fri) weeks += WorkWeek(weeks.size + 1, ym.atDay(day), ym.atDay(fri))
            var next = fri + 1
            while (next <= last && dow(next) != DayOfWeek.MONDAY) next++
            day = next
        }
        return weeks
    }

    fun monthWeekBreakdown(year: Int, month0: Int, basis: String): List<WeekTotal> {
        val weeks = workWeeks(year, month0)
        return (1..5).map { w ->
            val hit = weeks.firstOrNull { it.w == w } ?: return@map WeekTotal(w, null, null, 0.0, 0)
            var total = 0.0; var n = 0
            periodTxns(hit.start, hit.end).forEach { x ->
                if (x.kind == "taxRefund") { if (basis == "net") total += x.amount }
                else if (Catalog.isGain(x.kind) || Catalog.isLoss(x.kind)) { total += value(x, basis); n++ }
            }
            WeekTotal(w, hit.start, hit.end, total, n)
        }
    }

    fun equitySeries(year: Int, basis: String): List<EquityPoint> {
        val days = java.util.TreeMap<String, Double>()
        trades.forEach { x ->
            if (yearOf(x.date) != year || txnCountry(x) != country) return@forEach
            if (!(Catalog.isGain(x.kind) || Catalog.isLoss(x.kind) || x.kind == "taxRefund")) return@forEach
            val v = if (x.kind == "taxRefund") (if (basis == "net") x.amount else 0.0) else value(x, basis)
            days[x.date] = (days[x.date] ?: 0.0) + v
        }
        var cum = 0.0
        return days.map { (d, v) -> cum += v; EquityPoint(d, v, cum) }
    }

    fun streaks(year: Int, basis: String): Streaks {
        val series = equitySeries(year, basis)
        var green = 0; var bestGreen = 0; var greenDays = 0
        var dayStreak = 0; var bestDay = 0; var lastDate: LocalDate? = null
        series.forEach { p ->
            if (abs(p.day) < 0.005) return@forEach
            if (p.day > 0) { greenDays++; green++; bestGreen = max(bestGreen, green) } else green = 0
            val d = LocalDate.parse(p.date)
            dayStreak = if (lastDate != null && nextTradingDay(lastDate!!) == d) dayStreak + 1 else 1
            bestDay = max(bestDay, dayStreak)
            lastDate = d
        }
        return Streaks(greenDays, series.size, bestGreen, bestDay)
    }

    // ---------- Add-form helpers (Germany: after tax <-> before tax) ----------
    data class FormContext(val rates: Rates, val shield: Double, val pool: Double)

    fun formContext(kind: String, date: String, editingId: String?): FormContext {
        if (isGross) return FormContext(taxRates(), 0.0, 0.0)
        var idx = Int.MAX_VALUE
        if (editingId != null) {
            val i = indexOfTrade(editingId)
            if (i != Int.MAX_VALUE && trades[i].date == date) idx = i
        }
        val r = runLedger(yearOf(date), date, idx, editingId)
        return FormContext(
            r.rates,
            if (Catalog.isGain(kind)) shieldFor(r.state, kind) else 0.0,
            if (Catalog.isLoss(kind)) poolFor(r.state, kind) else 0.0,
        )
    }

    companion object {
        fun gainGross(net: Double, s: Double, r: Double) = if (net <= s) net else (net - r * s) / (1 - r)
        fun gainNet(gross: Double, s: Double, r: Double) = if (gross <= s) gross else gross - r * (gross - s)
        fun lossAfter(gross: Double, p: Double, r: Double) = gross - r * min(gross, p)
        fun lossGrossFromAfter(after: Double, p: Double, r: Double) = if (after <= p * (1 - r)) after / (1 - r) else after + r * p

        /** § 32a EStG 2026 Grundtabelle (single). zvE and the tax are rounded down to whole euros. */
        fun deIncomeTax2026(zvEIn: Double): Double {
            val zvE = kotlin.math.floor(max(0.0, zvEIn))
            val t = when {
                zvE <= 12348 -> 0.0
                zvE <= 17799 -> { val y = (zvE - 12348) / 10000; (914.51 * y + 1400) * y }
                zvE <= 69878 -> { val z = (zvE - 17799) / 10000; (173.10 * z + 2397) * z + 1034.87 }
                zvE <= 277825 -> 0.42 * zvE - 11135.63
                else -> 0.45 * zvE - 19470.38
            }
            return kotlin.math.floor(t)
        }

        /** Top of the 0% long-term bracket by tax year: single to married filing jointly. */
        val US_LT0: Map<Int, Pair<Double, Double>> = mapOf(
            2024 to (47025.0 to 94050.0),
            2025 to (48350.0 to 96700.0),
            2026 to (49450.0 to 98900.0),
        )

        /** France PFU: 12.8% income tax + social charges (17.2%, 18.6% from 2026 income). */
        fun frRate(year: Int) = if (year >= 2026) 0.314 else 0.30

        /** The next weekday after [d] (Friday → Monday), so weekends don't break a day streak. */
        fun nextTradingDay(d: LocalDate): LocalDate {
            var n = d.plusDays(1)
            while (n.dayOfWeek == DayOfWeek.SATURDAY || n.dayOfWeek == DayOfWeek.SUNDAY) n = n.plusDays(1)
            return n
        }
    }
}
