@file:OptIn(ExperimentalMaterial3Api::class)

package com.tradetracker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tradetracker.app.data.FxRates
import com.tradetracker.app.data.FxService
import com.tradetracker.app.data.Position
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.domain.r2
import com.tradetracker.app.ui.AddPrefill
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.DropdownField
import com.tradetracker.app.ui.components.LineItem
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.NumberField
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.components.pnlColor
import com.tradetracker.app.ui.components.toAmount
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import kotlin.math.abs
import kotlin.math.max

@Composable
fun ToolsScreen(ctx: ScreenContext) {
    val de = ctx.engine.country == "DE"
    val tabs = buildList { add("avg" to "Avg cost"); add("fx" to "Currency"); if (de) add("de" to "DE tax") }
    var tab by rememberSaveable { mutableStateOf("avg") }
    if (tabs.none { it.first == tab }) tab = "avg"
    ScreenScaffold(title = "Tools", subtitle = "Average cost · currency converter" + if (de) " · German tax sketches" else "") {
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, (k, l) ->
                    SegmentedButton(selected = tab == k, onClick = { tab = k }, shape = SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(l) }
                }
            }
        }
        when (tab) {
            "avg" -> {
                // Saved positions first, so they're visible without scrolling.
                item { Text("Saved positions", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp)) }
                if (ctx.data.positions.isEmpty()) item { Muted("No saved positions yet. Save one with the calculator below to track your average cost.", Modifier.padding(horizontal = 4.dp)) }
                ctx.data.positions.forEach { p -> item(key = p.id) { PositionCard(ctx, p) } }
                item { AvgCalculator(ctx) }
                item { Muted(posNote(ctx.engine.country), Modifier.padding(horizontal = 4.dp)) }
            }
            "fx" -> item { FxConverter(ctx) }
            "de" -> {
                item { Guenstiger(ctx.engine) }
                item { Vorab(ctx.engine) }
            }
        }
    }
}

private fun posNote(c: String) = when (c) {
    "IN" -> "Average cost is for your own tracking. Indian tax uses FIFO / specific identification for STCG vs LTCG."
    "DE" -> "Average cost is for your own tracking. German brokers usually apply FIFO for tax purposes. \"Log sale as trade\" prefills realized P/L."
    else -> "Average cost is for your own tracking. Tax lots (holding period) decide ST vs LT where applicable — the US wash-sale rule is not modeled."
}

/** Holds the calculator's inputs so a saved position can be loaded into it. */
private class AvgState {
    var editingId by mutableStateOf<String?>(null)
    var name by mutableStateOf("")
    var shares by mutableStateOf("")
    var avg by mutableStateOf("")
    var buyShares by mutableStateOf("")
    var buyPrice by mutableStateOf("")
    var buyTotal by mutableStateOf("")
    var market by mutableStateOf("")
    var mode by mutableStateOf("qty") // qty: quantity from total ÷ price · total: total from quantity × price
    fun reset() { editingId = null; name = ""; shares = ""; avg = ""; buyShares = ""; buyPrice = ""; buyTotal = ""; market = "" }
}

private val avgStateHolder = AvgState()

@Composable
private fun AvgCalculator(ctx: ScreenContext) {
    val st = remember { avgStateHolder }
    val f = ctx.engine.fmt
    LaunchedEffect(Unit) {
        ctx.vm.avgPrefillName?.let { st.reset(); st.name = it; ctx.vm.avgPrefillName = null }
    }
    val shares = max(0.0, st.shares.toAmount() ?: 0.0)
    val avg = max(0.0, st.avg.toAmount() ?: 0.0)
    val price = max(0.0, st.buyPrice.toAmount() ?: 0.0)
    val buyShares = if (st.mode == "qty") {
        val tot = st.buyTotal.toAmount()
        if (price > 0 && tot != null && tot > 0) Math.round(tot / price * 1e8) / 1e8 else 0.0
    } else max(0.0, st.buyShares.toAmount() ?: 0.0)
    val buyCost = buyShares * price
    val newShares = shares + buyShares
    val newTotal = shares * avg + buyCost
    val newAvg = if (newShares > 0) newTotal / newShares else 0.0
    val market = st.market.toAmount()
    val loaded = st.editingId?.let { id -> ctx.data.positions.firstOrNull { it.id == id } }
    fun pct(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "") + String.format(f.locale, "%.2f %%", abs(v))
    fun mny(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "") + f.money(abs(v))

    SectionCard(if (loaded != null) "Edit / average up" else "Average cost calculator", subtitle = loaded?.let { "Loaded: ${it.name} · ${f.number(it.shares, 6)} @ ${f.money(it.avgCost)}" }) {
        OutlinedTextField(st.name, { st.name = it }, label = { Text("Name / ticker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Shares held", st.shares, { st.shares = it }, Modifier.weight(1f))
            NumberField("Avg cost", st.avg, { st.avg = it }, Modifier.weight(1f))
        }
        Text("Buy more", style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("qty" to "Enter total", "total" to "Enter quantity").forEachIndexed { i, (k, l) ->
                SegmentedButton(selected = st.mode == k, onClick = { st.mode = k }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Buy price", st.buyPrice, { st.buyPrice = it }, Modifier.weight(1f))
            if (st.mode == "qty") NumberField("Total to invest", st.buyTotal, { st.buyTotal = it }, Modifier.weight(1f))
            else NumberField("Quantity", st.buyShares, { st.buyShares = it }, Modifier.weight(1f))
        }
        Muted(if (st.mode == "qty") "Quantity = total ÷ price${if (buyShares > 0) " = ${f.number(buyShares, 8)}" else ""}." else "Total = quantity × price${if (buyCost > 0) " = ${f.money(buyCost)}" else ""}.")
        NumberField("Current market price (optional)", st.market, { st.market = it })

        LineItem("New shares", if (newShares > 0) f.number(newShares, 6) else "—")
        LineItem("New average cost", if (newShares > 0) f.money(newAvg) else "—", bold = true)
        LineItem("Cost of this buy", if (buyShares > 0) f.money(buyCost) else "—")
        LineItem("Total invested", if (newShares > 0) f.money(newTotal) else "—")
        if (shares > 0 && avg > 0 && buyShares > 0 && newAvg > 0) {
            val ch = (newAvg / avg - 1) * 100
            LineItem("Avg change", "${mny(newAvg - avg)} (${pct(ch)})", pnlColor(-ch))
        }
        if (market != null && market >= 0 && newShares > 0 && newAvg > 0) {
            val plAfter = (market - newAvg) * newShares
            val pctAfter = (market / newAvg - 1) * 100
            LineItem("P/L at market", "${mny(plAfter)} (${pct(pctAfter)})", pnlColor(plAfter))
            if (shares > 0 && avg > 0) {
                val plBefore = (market - avg) * shares
                val pctBefore = (market / avg - 1) * 100
                LineItem("P/L before this buy", "${mny(plBefore)} (${pct(pctBefore)})", pnlColor(plBefore))
                if (buyShares > 0) LineItem("Difference", "${mny(plAfter - plBefore)} (${String.format(f.locale, "%+.2f", pctAfter - pctBefore)} pts)", pnlColor(plAfter - plBefore))
            }
            if (market > 0) {
                val be = (newAvg / market - 1) * 100
                val pnl = com.tradetracker.app.ui.theme.LocalPnl.current
                when {
                    abs(be) < 0.005 -> LineItem("Break even", "At break even")
                    be > 0 -> LineItem("Break even", "${pct(be)} needed", pnl.loss)
                    else -> LineItem("Break even", "${pct(be)} cushion", pnl.profit)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val n = st.name.trim()
                    if (n.isEmpty()) { ctx.vm.toast("Enter a name / ticker."); return@Button }
                    if (newShares <= 0) { ctx.vm.toast("Shares must be greater than 0."); return@Button }
                    ctx.vm.savePosition(st.editingId, n, Math.round(newShares * 1e6) / 1e6, r2(newAvg))
                    st.reset()
                },
                modifier = Modifier.weight(1f),
            ) { Text(if (loaded != null) "Update position" else "Save position") }
            OutlinedButton(onClick = { st.reset() }) { Text("Clear") }
        }
        FilledTonalButton(onClick = { logSale(ctx, st.name, shares, avg, buyShares, price, newShares, newAvg, market) }, modifier = Modifier.fillMaxWidth()) {
            Text("Log sale as trade")
        }
    }
}

private fun logSale(ctx: ScreenContext, name: String, shares: Double, avg: Double, buyShares: Double, buyPrice: Double, newShares: Double, newAvg: Double, market: Double?) {
    val e = ctx.engine
    val sellShares = if (buyShares > 0) newShares else shares
    val cost = if (buyShares > 0) newAvg else avg
    if (sellShares <= 0) { ctx.vm.toast("Enter shares first."); return }
    val px = if (market != null && market > 0) market else if (buyPrice > 0) buyPrice else 0.0
    if (px <= 0) { ctx.vm.toast("Enter the current market price (or a buy price) to compute P/L."); return }
    val pnl = r2((px - cost) * sellShares)
    if (abs(pnl) < 0.005) { ctx.vm.toast("P/L is ~0 — nothing to log."); return }
    val loss = pnl < 0
    val kind = when (e.country) {
        "DE" -> if (loss) "stockLoss" else "stockGain"
        "IN" -> if (loss) "stcl" else "stcg"
        "US" -> if (loss) "shortLoss" else "shortGain"
        else -> if (loss) "loss" else "gain"
    }
    val a = abs(pnl)
    val pre = when {
        e.isGross -> AddPrefill(amountNet = a)
        // Germany: prefill the before-tax P/L; the form's ledger works out the after-tax amount
        // using the open allowance and loss pots instead of assuming the full tax rate.
        else -> AddPrefill(amountGross = a)
    }
    ctx.vm.addPrefill = pre.copy(
        desc = "${name.trim().ifEmpty { "Position" }} · realized", kind = kind,
        notes = "From position · ${sellShares} sh @ avg ${String.format(java.util.Locale.US, "%.4f", cost)} · exit $px",
    )
    ctx.openAdd()
    ctx.vm.toast("Review amount & category, then save.")
}

@Composable
private fun PositionCard(ctx: ScreenContext, p: Position) {
    val f = ctx.engine.fmt
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                Muted("${f.number(p.shares, 6)} shares · avg ${f.money(p.avgCost)} · ${f.money(p.shares * p.avgCost)}")
            }
            androidx.compose.material3.TextButton(onClick = {
                val st = avgStateHolder
                st.reset(); st.editingId = p.id; st.name = p.name; st.shares = p.shares.plain(); st.avg = String.format(java.util.Locale.US, "%.2f", p.avgCost)
            }) { Text("Load") }
            IconButton(onClick = { ctx.vm.deletePosition(p) }) { Icon(Icons.Filled.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun FxConverter(ctx: ScreenContext) {
    val s = ctx.data.settings
    val home = ctx.engine.fmt.info.currency
    var from by rememberSaveable { mutableStateOf(s.fxFrom ?: home) }
    var to by rememberSaveable { mutableStateOf(s.fxTo ?: if ((s.fxFrom ?: home) == "EUR") "USD" else "EUR") }
    var amount by rememberSaveable { mutableStateOf(s.fxAmount.plain()) }
    var rates by remember { mutableStateOf<FxRates?>(null) }
    var status by remember { mutableStateOf("Fetching live rates…") }
    val scope = rememberCoroutineScope()
    fun load(force: Boolean) {
        status = "Fetching live rates…"
        scope.launch {
            status = try { rates = FxService.rates(from, force); "Live rates ready" } catch (e: Exception) { "Could not reach the rate server. Check your connection and tap refresh." }
        }
    }
    LaunchedEffect(from) { load(false) }
    fun persist() = ctx.vm.updateSettings { it.copy(fxFrom = from, fxTo = to, fxAmount = amount.toAmount() ?: 0.0) }

    val amt = amount.toAmount()
    val rate = rates?.takeIf { it.base == from }?.between(from, to)
    val result = if (amt != null && rate != null) amt * rate else null
    val opts = Catalog.FX_CURRENCIES.map { it to it }
    SectionCard("Currency converter", subtitle = status, trailing = { IconButton(onClick = { load(true) }) { Icon(Icons.Filled.Refresh, "Refresh rates") } }) {
        NumberField("Amount", amount, { amount = it; persist() })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DropdownField("From", opts, from, { from = it; persist() }, Modifier.weight(1f))
            IconButton(onClick = { val t = from; from = to; to = t; persist() }) { Icon(Icons.Filled.SwapVert, "Swap") }
            DropdownField("To", opts, to, { to = it; persist() }, Modifier.weight(1f))
        }
        val out = result?.let {
            NumberFormat.getCurrencyInstance(ctx.engine.fmt.locale).apply {
                currency = Currency.getInstance(to); maximumFractionDigits = if (to == "JPY") 0 else 4
            }.format(it)
        } ?: "—"
        Text(out, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        if (rate != null) {
            val fetched = rates?.fetchedAt?.let { DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: ""
            Muted("1 $from = ${String.format(java.util.Locale.US, "%.6f", rate).trimEnd('0').trimEnd('.')} $to · rate date ${rates?.date ?: ""} · fetched $fetched. Source: ECB via Frankfurter (fallback open.er-api.com).")
        }
    }
}

@Composable
private fun Guenstiger(e: TaxEngine) {
    var income by rememberSaveable { mutableStateOf("") }
    var gains by rememberSaveable { mutableStateOf("") }
    val f = e.fmt
    val r = e.taxRates()
    val inc = max(0.0, income.toAmount() ?: 0.0)
    val g = max(0.0, gains.toAmount() ?: 0.0)
    val allow = max(0.0, e.s.allowance - e.s.allowUsed)
    val flat = max(0.0, g - allow) * r.total
    // The Sparer-Pauschbetrag also applies under the progressive scale, so only gains above it are added.
    val prog = max(0.0, TaxEngine.deIncomeTax2026(inc + max(0.0, g - allow)) - TaxEngine.deIncomeTax2026(inc))
    val pnl = com.tradetracker.app.ui.theme.LocalPnl.current
    SectionCard("Günstigerprüfung (rough)", subtitle = "Flat Abgeltungsteuer vs. your personal income-tax rate") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Taxable income (zvE)", income, { income = it }, Modifier.weight(1f))
            NumberField("Capital gains", gains, { gains = it }, Modifier.weight(1f))
        }
        LineItem("Flat tax", f.money(flat))
        LineItem("Progressive (extra)", f.money(prog))
        when {
            g <= 0 -> LineItem("Better option", "—")
            prog + 1 < flat -> LineItem("Better option", "Progressive scale (−${f.money(flat - prog)})", pnl.profit, bold = true)
            flat + 1 < prog -> LineItem("Better option", "Abgeltungsteuer (−${f.money(prog - flat)})", pnl.profit, bold = true)
            else -> LineItem("Better option", "Similar")
        }
        Muted("Flat uses your settings rate (${f.pct(r.total)}) after remaining allowance ${f.money(allow)}. Progressive sketch uses the 2026 Grundtabelle on income + gains.")
    }
}

@Composable
private fun Vorab(e: TaxEngine) {
    var value by rememberSaveable { mutableStateOf("") }
    var basisPct by rememberSaveable { mutableStateOf("3.2") }
    var tf by rememberSaveable { mutableStateOf("0.3") }
    val f = e.fmt
    val base = max(0.0, value.toAmount() ?: 0.0) * max(0.0, basisPct.toAmount() ?: 0.0) / 100 * 0.7
    val afterTf = base * (1 - (tf.toAmount() ?: 0.0))
    SectionCard("Vorabpauschale (ETF sketch)") {
        NumberField("Fund value on 1 Jan", value, { value = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Basiszins %", basisPct, { basisPct = it }, Modifier.weight(1f))
            NumberField("Teilfreistellung", tf, { tf = it }, Modifier.weight(1f), supporting = "0.3 = equity ETF")
        }
        LineItem("Basisertrag", f.money(base))
        LineItem("After Teilfreistellung", f.money(afterTf))
        LineItem("Taxable (est.)", f.money(afterTf), bold = true)
        Muted("Sketch only. Real Vorab is min(Basisertrag, the year's unrealized gain) minus distributions; the Sparer-Pauschbetrag still applies at the bank.")
    }
}
