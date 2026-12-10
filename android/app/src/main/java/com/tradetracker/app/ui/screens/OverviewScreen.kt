@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Today
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tradetracker.app.domain.Analytics
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.ui.Report
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.EquityChart
import com.tradetracker.app.ui.components.LineItem
import com.tradetracker.app.ui.components.Metric
import com.tradetracker.app.ui.components.MetricGrid
import com.tradetracker.app.ui.components.MetricTile
import com.tradetracker.app.ui.components.MonthBarChart
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.ProgressBar
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.components.pnlColor
import com.tradetracker.app.ui.theme.LocalPnl
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun OverviewScreen(ctx: ScreenContext) {
    val year by ctx.vm.year.collectAsState()
    val e = ctx.engine
    val s = ctx.data.settings
    val f = e.fmt
    val basis = s.basis
    val c = e.calcYear(year)
    val context = LocalContext.current
    var goalDialog by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(
        title = "${f.info.flag} Trade Tracker",
        subtitle = f.info.sub,
        actions = {
            IconButton(onClick = { Report.print(context, Report.html(e, year), "Trade Tracker tax report $year") }) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = "Tax report (PDF)")
            }
            YearPicker(ctx)
        },
        fab = {
            ExtendedFloatingActionButton(onClick = { ctx.openAdd() }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add trade") })
        },
    ) {
        // ---------- hero ----------
        item {
            // Hero: tinted with the page accent, with one tucked corner for a less generic shape
            val scheme = MaterialTheme.colorScheme
            val heroShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomEnd = 30.dp, bottomStart = 12.dp)
            Box(
                // Dark: rich indigo card with an accent outline (gold mixed into indigo turns muddy).
                // Light: soft accent tint.
                if (LocalPnl.current.dark) Modifier.fillMaxWidth().clip(heroShape).background(scheme.surfaceContainerHigh)
                    .border(1.5.dp, scheme.primary.copy(alpha = 0.6f), heroShape)
                else Modifier.fillMaxWidth().clip(heroShape).background(scheme.primaryContainer),
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Estimated amount in hand · $year", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    AnimatedMoney(c.net, f::money, com.tradetracker.app.ui.theme.HeroNumberStyle, pnlColor(c.net), arrow = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Before tax  ", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        Box(Modifier.clip(RoundedCornerShape(50)).background(pnlColor(c.grossPL).copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 2.dp)) {
                            AnimatedMoney(c.grossPL, f::money, MaterialTheme.typography.titleSmall, pnlColor(c.grossPL), arrow = true)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    BasisToggle(ctx)
                }
            }
        }
        item {
            val pnl = LocalPnl.current
            MetricGrid(listOf(
                Metric(if (e.isGross) "Gains" else "Gains after tax", f.money(c.netGains), pnlColor(c.netGains), icon = Icons.AutoMirrored.Filled.TrendingUp, iconTint = pnl.profit),
                Metric("Gains before tax", f.money(c.grossGains), pnlColor(c.grossGains), icon = Icons.Filled.Savings, iconTint = MaterialTheme.colorScheme.tertiary),
                Metric("Losses booked", f.money(c.grossLosses), if (c.grossLosses > 0.005) pnl.loss else null, icon = Icons.AutoMirrored.Filled.TrendingDown, iconTint = pnl.loss),
                Metric("Losses offset", f.money(c.lossUsed), if (c.lossUsed > 0.005) pnl.warn else null, icon = Icons.Filled.Shield, iconTint = pnl.warn),
            ))
        }

        // ---------- today ----------
        if (s.pinQuickToday) item {
            val today = LocalDate.now().toString()
            val list = e.trades.filter { it.date == today && e.txnCountry(it) == e.country }
            val trades = list.filter { Catalog.isGain(it.kind) || Catalog.isLoss(it.kind) }
            val pl = list.sumOf { e.entryValue(it, basis) }
            val wins = trades.count { e.value(it, basis) > 0 }
            SectionCard("Today", subtitle = today) {
                MetricGrid(listOf(
                    Metric("P/L today", (if (pl > 0.005) "▲ " else if (pl < -0.005) "▼ " else "") + f.money(pl), pnlColor(pl), icon = Icons.Filled.Today),
                    Metric("Trades", trades.size.toString(), icon = Icons.Filled.SwapVert, iconTint = MaterialTheme.colorScheme.tertiary,
                        sub = if (trades.isEmpty()) "No trades yet today" else "$wins win${if (wins == 1) "" else "s"} · ${trades.size - wins} loss${if (trades.size - wins == 1) "" else "es"}"),
                ))
            }
        }

        // ---------- monthly goal ----------
        item {
            val goal = s.monthlyGoal
            val now = LocalDate.now()
            val month0 = if (now.year == year) now.monthValue - 1 else if (year < now.year) 11 else 0
            val start = LocalDate.of(year, month0 + 1, 1)
            val total = e.sumPeriod(e.periodTxns(start, start.plusMonths(1).minusDays(1)), basis)
            SectionCard("Monthly goal", trailing = { TextButton(onClick = { goalDialog = true }) { Text(if (goal > 0) "Change" else "Set") } }) {
                if (goal <= 0) Muted("No goal set. Track a monthly ${if (basis == "net") "after" else "before"}-tax target.")
                else {
                    val pct = max(0.0, total / goal)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.money(total), color = pnlColor(total), fontWeight = FontWeight.SemiBold)
                        Text(" of ${f.money(goal)} · ${Catalog.MONTHS[month0]}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${(pct * 100).toInt()}%", fontWeight = FontWeight.SemiBold)
                    }
                    ProgressBar(min(1.0, pct).toFloat(), if (total >= goal) LocalPnl.current.profit else MaterialTheme.colorScheme.primary)
                    Muted(if (goal - total > 0) "${f.money(goal - total)} left to hit this month's goal." else "Goal reached · ${f.money(total - goal)} above target.")
                }
            }
        }

        // ---------- allowance ----------
        item {
            val (allowTotal, used) = when {
                e.isIN -> s.ltcgExempt.let { a -> a to min(a, s.ltcgUsed + c.allowanceUsed) }
                e.isGross -> c.allowance to c.allowanceUsed
                else -> s.allowance to min(s.allowance, s.allowUsed + c.allowanceUsed)
            }
            SectionCard(Catalog.ALLOWANCE_TITLE[e.country] ?: "Annual exemption") {
                if (allowTotal > 0) {
                    ProgressBar((used / allowTotal).toFloat(), if (used >= allowTotal) LocalPnl.current.warn else MaterialTheme.colorScheme.primary)
                    Text("${f.money(used)} used of ${f.money(allowTotal)} · ${f.money(max(0.0, allowTotal - used))} left", style = MaterialTheme.typography.bodyMedium)
                } else Muted("This country has no annual exemption — every net gain is taxable.")
            }
        }

        // ---------- tax estimate ----------
        item {
            SectionCard("Tax estimate") {
                c.lines.forEachIndexed { i, (a, b) -> LineItem(a, b, bold = i == c.lines.lastIndex) }
                if (c.note.isNotEmpty()) Muted(c.note)
            }
        }

        // ---------- loss pots ----------
        if (e.country == "DE" || e.country == "IN") item {
            val de = e.country == "DE"
            SectionCard(if (de) "Verlustverrechnungstöpfe" else "Loss carryforward") {
                LineItem(if (de) "Aktienverlusttopf" else "STCL carryforward", f.money(c.stockCarry))
                LineItem(if (de) "Sonstiger Verlusttopf" else "LTCL carryforward", f.money(c.otherCarry))
                Muted(
                    if (de) "Two loss pots, tracked before tax. Stock losses only offset stock gains; other losses offset any capital gain."
                    else "STCL can offset STCG then LTCG. LTCL can only offset LTCG. Carryforwards are estimates for next year."
                )
            }
        }

        item {
            TextButton(onClick = { ctx.openTab("insights") }, modifier = Modifier.fillMaxWidth()) {
                Text("Monthly chart, period performance, equity curve and stats are in Insights →")
            }
        }
        item { Muted(Catalog.MODEL_NOTES[e.country] ?: "", Modifier.padding(horizontal = 4.dp)) }
    }

    if (goalDialog) {
        NumberDialog(
            "Monthly goal",
            listOf("Monthly ${if (basis == "net") "after" else "before"}-tax goal (0 clears)" to if (s.monthlyGoal > 0) s.monthlyGoal.plain() else ""),
            onDismiss = { goalDialog = false },
            onConfirm = { v ->
                val n = v[0] ?: 0.0
                ctx.vm.updateSettings { it.copy(monthlyGoal = if (n > 0) Math.round(n * 100) / 100.0 else 0.0) }
                goalDialog = false
            },
        )
    }
}

/** Charts and statistics, moved off the Overview so it stays short. */
@Composable
fun InsightsScreen(ctx: ScreenContext) {
    val year by ctx.vm.year.collectAsState()
    val e = ctx.engine
    val f = e.fmt
    val basis = ctx.data.settings.basis
    val c = e.calcYear(year)
    var askClaude by rememberSaveable { mutableStateOf(false) }
    if (askClaude) AskClaudeDialog(e, year, basis) { askClaude = false }
    ScreenScaffold(
        title = "Insights",
        subtitle = "${f.info.name} · $year",
        actions = { YearPicker(ctx) },
    ) {
        item { BasisToggle(ctx) }
        item { SmartInsightsCard(e, year, basis) { askClaude = true } }
        item { MonthlyCard(e, year, basis) }
        item { PeriodCard(e, year, basis) }
        item {
            val series = e.equitySeries(year, basis)
            val st = e.streaks(year, basis)
            SectionCard("Equity curve", subtitle = "Cumulative ${if (basis == "net") "after" else "before"} tax · ${series.size} active day${if (series.size == 1) "" else "s"}") {
                if (series.isEmpty()) Muted("No trades this year for a curve.") else EquityChart(series)
                MetricGrid(listOf(
                    Metric("Active days", st.activeDays.toString()),
                    Metric("Green days", st.greenDays.toString(), if (st.greenDays > 0) LocalPnl.current.profit else null),
                    Metric("Best green streak", if (st.bestGreen > 0) "${st.bestGreen} d" else "—"),
                    Metric("Best day streak", if (st.bestDayStreak > 0) "${st.bestDayStreak} d" else "—", sub = "weekends don't break it"),
                ))
            }
        }
        item { StatsCard(e, c.trades, basis) }
    }
}

@Composable
private fun MonthlyCard(e: TaxEngine, year: Int, basis: String) {
    val f = e.fmt
    val mo = e.monthlyData(year)
    val vals = mo.map { if (basis == "gross") it.gross else it.net }
    val other = mo.map { if (basis == "gross") it.net else it.gross }
    fun avgActive(v: List<Double>): Pair<Int, Double> {
        val act = v.filter { abs(it) >= 0.005 }
        return act.size to if (act.isEmpty()) 0.0 else act.average()
    }
    val (nN, aN) = avgActive(mo.map { it.net })
    val (nG, aG) = avgActive(mo.map { it.gross })
    val active = vals.indices.filter { abs(vals[it]) >= 0.005 }
    val best = if (active.size > 1) active.maxBy { vals[it] } else -1
    val worst = if (active.size > 1) active.minBy { vals[it] } else -1
    val avg = if (basis == "net") aN else aG
    val n = if (basis == "net") nN else nG
    SectionCard("Monthly profit", subtitle = "${if (basis == "net") "After" else "Before"} tax · dashed line = average") {
        MetricGrid(listOf(
            Metric("Avg · after tax", if (nN > 0) f.money(aN) else "—", if (nN > 0) pnlColor(aN) else null, if (nN > 0) "$nN active month${if (nN == 1) "" else "s"}" else null),
            Metric("Avg · before tax", if (nG > 0) f.money(aG) else "—", if (nG > 0) pnlColor(aG) else null),
            Metric("Best month", if (best >= 0) f.money(vals[best]) else "—", if (best >= 0) pnlColor(vals[best]) else null, if (best >= 0) Catalog.MONTHS[best] else null),
            Metric("Weakest month", if (worst >= 0) f.money(vals[worst]) else "—", if (worst >= 0) pnlColor(vals[worst]) else null, if (worst >= 0) Catalog.MONTHS[worst] else null),
        ))
        MonthBarChart(vals, if (n > 0) avg else null)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        vals.forEachIndexed { i, v ->
            val z = abs(v) < 0.005
            LineItem(
                Catalog.MONTHS[i] + when (i) { best -> "  · best"; worst -> "  · weakest"; else -> "" },
                if (z) "—" else f.money(v),
                if (z) MaterialTheme.colorScheme.onSurfaceVariant else pnlColor(v),
                sub = if (z) null else "${f.money(other[i])} ${if (basis == "net") "before" else "after"} tax",
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LineItem("Year total", f.money(vals.sum()), pnlColor(vals.sum()), bold = true)
        Muted(if (n > 0) "Averages skip months at zero." else "No months with activity in this year yet.")
    }
}

private val MODES = listOf("wm" to "Weeks", "1d" to "Today", "1w" to "7 days", "1m" to "30 days", "3m" to "3 mo", "6m" to "6 mo", "1y" to "1 yr")

private data class Window(val start: LocalDate, val end: LocalDate, val empty: Boolean = false)

private fun window(e: TaxEngine, mode: String, year: Int, month0: Int, week: Int, off: Int): Window {
    if (mode == "wm") {
        var y = year
        var m = month0
        var w = week - off
        while (w < 1) {
            m -= 1; if (m < 0) { m = 11; y -= 1 }  // stepping back from January goes to last year's December
            w += max(e.workWeeks(y, m).size, 1)
        }
        val hit = e.workWeeks(y, m).firstOrNull { it.w == w }
        if (hit == null) {
            val last = LocalDate.of(y, m + 1, 1).plusMonths(1).minusDays(1)
            return Window(last, last, true)
        }
        return Window(hit.start, hit.end)
    }
    val span = when (mode) { "1d" -> 1L; "1w" -> 7L; "3m" -> 90L; "6m" -> 180L; "1y" -> 365L; else -> 30L }
    val end = LocalDate.now().minusDays(span * off)
    return Window(end.minusDays(span - 1), end)
}

@Composable
private fun PeriodCard(e: TaxEngine, year: Int, basis: String) {
    val f = e.fmt
    val now = LocalDate.now()
    var mode by rememberSaveable { mutableStateOf("wm") }
    var month0 by rememberSaveable(year) { mutableIntStateOf(if (now.year == year) now.monthValue - 1 else 0) }
    var week by rememberSaveable { mutableIntStateOf(1) }
    val cur = window(e, mode, year, month0, week, 0)
    val prev = window(e, mode, year, month0, week, 1)
    val ps = if (cur.empty) null else Analytics.periodStats(e, cur.start, cur.end, basis)
    val prevTotal = if (prev.empty) 0.0 else e.sumPeriod(e.periodTxns(prev.start, prev.end), basis)
    val total = ps?.total ?: 0.0
    val df = DateTimeFormatter.ofPattern("d MMM yyyy", f.locale)
    val pnl = LocalPnl.current

    SectionCard("Period performance", subtitle = if (cur.empty) "No work days in this week" else cur.start.format(df) + if (cur.start != cur.end) " – " + cur.end.format(df) else "") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MODES.forEach { (k, l) -> FilterChip(selected = mode == k, onClick = { mode = k }, label = { Text(l) }) }
        }
        if (mode == "wm") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Catalog.MONTHS.forEachIndexed { i, m -> FilterChip(selected = month0 == i, onClick = { month0 = i }, label = { Text(m) }) }
            }
            val weeks = e.monthWeekBreakdown(year, month0, basis)
            val activeW = weeks.filter { it.start != null && (abs(it.total) >= 0.005 || it.n > 0) }
            val wAvg = if (activeW.isEmpty()) 0.0 else activeW.sumOf { it.total } / activeW.size
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                weeks.forEach { w ->
                    val on = week == w.w
                    val fill = when {
                        w.start == null || abs(w.total) < 0.005 -> 0f
                        abs(wAvg) >= 0.005 -> min(1.0, abs(w.total) / abs(wAvg)).toFloat()
                        else -> 0.6f
                    }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(enabled = w.start != null) { week = w.w }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("W${w.w}", style = MaterialTheme.typography.labelMedium)
                        Text(
                            if (w.start == null) "—" else if (abs(w.total) < 0.005 && w.n == 0) "—" else f.compact(w.total),
                            style = MaterialTheme.typography.labelLarge, color = pnlColor(w.total), maxLines = 1, overflow = TextOverflow.Clip,
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                            Box(Modifier.fillMaxWidth(fill).height(4.dp).background(if (w.total < 0) pnl.loss else pnl.profit))
                        }
                    }
                }
            }
            val ms = LocalDate.of(year, month0 + 1, 1)
            val monthTotal = e.sumPeriod(e.periodTxns(ms, ms.plusMonths(1).minusDays(1)), basis)
            LineItem("${Catalog.MONTHS[month0]} total", f.money(monthTotal), pnlColor(monthTotal), bold = true,
                sub = if (activeW.isNotEmpty()) "Weekly average ${f.money(wAvg)}" else null)
        }
        val vs = when {
            abs(prevTotal) < 0.005 -> "n/a"
            else -> { val p = (total - prevTotal) / abs(prevTotal) * 100; (if (p > 0) "+" else "") + String.format(f.locale, "%.1f", p) + "%" }
        }
        MetricGrid(listOf(
            Metric("P/L", f.money(total), pnlColor(total), if (basis == "net") "after tax" else "before tax"),
            Metric("vs previous", vs, if (vs == "n/a") null else pnlColor(total - prevTotal), if (abs(prevTotal) < 0.005) "prior period was 0" else "prior ${f.money(prevTotal)}"),
            Metric("Trades", (ps?.trades ?: 0).toString(), sub = "${ps?.wins ?: 0} wins · ${ps?.losses ?: 0} losses"),
            Metric("Win rate", ps?.winRate?.let { String.format(f.locale, "%.1f %%", it) } ?: "—", ps?.winRate?.let { if (it >= 50) pnl.profit else if (it > 0) pnl.warn else pnl.loss }),
            Metric("Avg win", ps?.avgWin?.let(f::money) ?: "—", ps?.avgWin?.let { pnl.profit }),
            Metric("Avg loss", ps?.avgLoss?.let(f::money) ?: "—", ps?.avgLoss?.let { pnl.loss }),
            Metric("Best day", ps?.bestDay?.let(f::money) ?: "—", ps?.bestDay?.let { pnlColor(it) }),
            Metric("Weakest day", ps?.worstDay?.let(f::money) ?: "—", ps?.worstDay?.let { pnlColor(it) }),
            Metric("Best trade", ps?.bestTrade?.let { f.money(it.second) } ?: "—", ps?.bestTrade?.let { pnlColor(it.second) }, ps?.bestTrade?.first),
            Metric("Worst trade", ps?.worstTrade?.let { f.money(it.second) } ?: "—", ps?.worstTrade?.let { pnlColor(it.second) }, ps?.worstTrade?.first),
        ))
    }
}

@Composable
private fun StatsCard(e: TaxEngine, list: List<com.tradetracker.app.data.Trade>, basis: String) {
    val f = e.fmt
    val st = Analytics.tradeStats(e, list, basis)
    val pnl = LocalPnl.current
    SectionCard("Trade stats", subtitle = if (basis == "net") "After tax" else "Before tax") {
        if (st == null) { Muted("No trades in this year yet."); return@SectionCard }
        MetricGrid(listOf(
            Metric("Trades", st.count.toString(), sub = "${st.wins} wins · ${st.losses} losses"),
            Metric("Win rate", String.format(f.locale, "%.1f %%", st.winRate)),
            Metric("Avg win", st.avgWin?.let(f::money) ?: "—", pnl.profit),
            Metric("Avg loss", st.avgLoss?.let(f::money) ?: "—", if (st.avgLoss != null) pnl.loss else null),
            Metric("Profit factor", st.profitFactor?.let { String.format(f.locale, "%.2f", it) } ?: "—", sub = "wins ÷ losses"),
            Metric("Avg per trade", f.money(st.avgPerTrade), pnlColor(st.avgPerTrade)),
            Metric("Best trade", f.money(st.best!!.second), pnlColor(st.best.second), st.best.first),
            Metric("Worst trade", f.money(st.worst!!.second), pnlColor(st.worst.second), st.worst.first),
        ))
        Text("Top by name", style = MaterialTheme.typography.titleSmall)
        st.topNames.forEach { LineItem("${it.name} · ${it.n}×", f.money(it.total), pnlColor(it.total)) }
        if (st.weakestNames.isNotEmpty()) {
            Text("Weakest", style = MaterialTheme.typography.titleSmall)
            st.weakestNames.forEach { LineItem("${it.name} · ${it.n}×", f.money(it.total), pnlColor(it.total)) }
        }
        Text("By emotion", style = MaterialTheme.typography.titleSmall)
        st.byEmotion.forEach { LineItem(it.label, f.money(it.pl), pnlColor(it.pl), sub = "${it.n}× · ${it.winRate.toInt()}% win") }
    }
}

