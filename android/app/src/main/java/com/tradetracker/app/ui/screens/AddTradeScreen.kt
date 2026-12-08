@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.tradetracker.app.domain.Analytics
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.domain.r2
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.DropdownField
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.NumberField
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.components.toAmount
import java.time.LocalDate
import java.util.Locale
import kotlin.math.min

private fun fmt2(v: Double) = String.format(Locale.US, "%.2f", r2(v))

@Composable
fun AddTradeScreen(ctx: ScreenContext, editId: String?) {
    val e = ctx.engine
    val f = e.fmt
    val editing = editId?.let { id -> ctx.data.trades.firstOrNull { it.id == id } }
    val kinds = Catalog.kindsFor(e.country)
    val prefill = remember0 { ctx.vm.addPrefill.also { ctx.vm.addPrefill = null } }

    var date by rememberSaveable { mutableStateOf(editing?.date ?: LocalDate.now().toString()) }
    var desc by rememberSaveable { mutableStateOf(editing?.desc ?: prefill?.desc ?: "") }
    var kind by rememberSaveable { mutableStateOf(editing?.kind ?: prefill?.kind?.takeIf { kinds.containsKey(it) } ?: kinds.keys.first()) }
    var emotion by rememberSaveable { mutableStateOf(editing?.emotion ?: "") }
    var notes by rememberSaveable { mutableStateOf(editing?.notes ?: prefill?.notes ?: "") }
    var tags by rememberSaveable { mutableStateOf(editing?.tags?.replace(",", ", ") ?: "") }
    var broker by rememberSaveable { mutableStateOf(editing?.broker ?: "") }
    // Germany: two linked fields (after tax <-> before tax); src = the one the user typed in.
    val editLossDe = editing != null && Catalog.isLoss(editing.kind) && !e.isGross
    var src by rememberSaveable { mutableStateOf(if (editLossDe || prefill?.amountGross != null) "gross" else "net") }
    var srcText by rememberSaveable {
        mutableStateOf(
            editing?.amount?.let(::fmt2)
                ?: prefill?.amountGross?.let(::fmt2)
                ?: prefill?.amountNet?.let(::fmt2)
                ?: ""
        )
    }
    // On by default: the refund is counted through its own entry, so logging it keeps totals right.
    var addRefund by rememberSaveable { mutableStateOf(true) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val refundKind = kind == "taxRefund"
    val ctxF = e.formContext(kind, date, editing?.id)
    val r = ctxF.rates.total
    val typed = srcText.toAmount()
    val derived: Double? = typed?.let { v ->
        if (e.isGross || refundKind) null
        else if (src == "net") (if (Catalog.isGain(kind)) TaxEngine.gainGross(v, ctxF.shield, r) else TaxEngine.lossGrossFromAfter(v, ctxF.pool, r))
        else (if (Catalog.isGain(kind)) TaxEngine.gainNet(v, ctxF.shield, r) else TaxEngine.lossAfter(v, ctxF.pool, r))
    }
    val netText = if (src == "net" || e.isGross || refundKind) srcText else derived?.let(::fmt2) ?: ""
    val grossText = if (src == "gross") srcText else derived?.let(::fmt2) ?: ""
    val grossVal = grossText.toAmount() ?: 0.0
    val refund = r * min(grossVal, ctxF.pool)

    val rateNote = when {
        refundKind -> null
        e.isGross -> if (Catalog.isGain(kind)) gainNote(e, kind) else lossNote(e.country)
        Catalog.isGain(kind) -> if (ctxF.shield > 0.005)
            "${f.money(ctxF.shield)} of tax-free room is still open on this date (allowance and loss pots), so that part carries no tax. The rest is taxed at ${f.pct(r)}."
        else "No tax-free room is left on this date, so the full ${f.pct(r)} applies. Before tax = after tax ÷ (1 − ${f.pct(r)})."
        else -> if (ctxF.pool > 0.005)
            "A loss gets back ${f.pct(r)} of the tax you already paid this year. ${f.money(ctxF.pool)} of taxed gains are available to offset here. Your broker shows the before-tax loss."
        else "No tax has been paid on gains yet this year, so this loss earns no refund. It goes into the loss pot and shields later gains."
    }

    fun save() {
        val amount = when {
            e.isGross || refundKind -> srcText.toAmount()?.let(::r2)
            src == "gross" -> grossText.toAmount()?.let { if (Catalog.isGain(kind)) r2(TaxEngine.gainNet(it, ctxF.shield, r)) else r2(it) }
            else -> netText.toAmount()?.let { if (Catalog.isGain(kind)) r2(it) else r2(TaxEngine.lossGrossFromAfter(it, ctxF.pool, r)) }
        }
        if (amount == null || !amount.isFinite() || amount <= 0) { error = "Enter an amount above 0."; return }
        val extra = if (editing == null && !e.isGross && Catalog.isLoss(kind) && addRefund) r2(r * min(amount, ctxF.pool)) else null
        val wasEdit = editing != null
        ctx.vm.saveTrade(editing?.id, date, desc.trim(), kind, amount, emotion, notes.trim(), Analytics.parseTags(tags), broker.trim(), extra) {
            ctx.vm.toast(
                when {
                    Catalog.isGain(kind) -> (if (wasEdit) "Profit trade updated · " else "Profit added · ") + f.money(amount)
                    Catalog.isLoss(kind) -> (if (wasEdit) "Loss trade updated · " else "Loss added · ") + f.money(amount) + ". Review the setup, avoid revenge trading."
                    else -> if (wasEdit) "Transaction updated." else "Transaction saved."
                }
            )
            ctx.nav.popBackStack()
        }
    }

    ScreenScaffold(
        title = if (editing != null) "Edit trade" else "Add trade",
        subtitle = "${f.info.flag} ${f.info.name} rules",
        onBack = { ctx.nav.popBackStack() },
    ) {
        item {
            SectionCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DatePickerButton("Date", date, { date = it }, Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = desc, onValueChange = { desc = it }, label = { Text("Name / ticker") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                val sugg = Analytics.suggestNames(e, ctx.data.watch, desc)
                if (sugg.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sugg.forEach { n -> AssistChip(onClick = { desc = n }, label = { Text(n) }) }
                }
                DropdownField("Category", kinds.toList(), kind, { kind = it })
                if (e.isGross || refundKind) {
                    NumberField(
                        if (refundKind) "Refund amount (${f.info.currency})" else if (Catalog.isLoss(kind)) "Loss amount (${f.info.currency})" else "Gain amount (${f.info.currency})",
                        srcText, { srcText = it; src = "net"; error = null },
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("After tax (€)", netText, { srcText = it; src = "net"; error = null }, Modifier.weight(1f))
                        NumberField("Before tax (€)", grossText, { srcText = it; src = "gross"; error = null }, Modifier.weight(1f))
                    }
                }
                if (rateNote != null) Muted(rateNote)
                if (!e.isGross && Catalog.isLoss(kind) && editing == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = addRefund, onCheckedChange = { addRefund = it })
                        Text("Also book the tax refund (${f.money(refund)})", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            }
        }
        item {
            SectionCard("Journal", subtitle = "Optional") {
                DropdownField("Emotion", listOf("" to "Not set") + Catalog.EMOTIONS.toList(), emotion, { emotion = it })
                OutlinedTextField(tags, { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val tagSugg = Analytics.allTags(ctx.data.trades).filter { it !in Analytics.parseTags(tags) }.take(8)
                if (tagSugg.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tagSugg.forEach { t -> AssistChip(onClick = { tags = (Analytics.parseTags(tags) + t).joinToString(", ") }, label = { Text(t) }) }
                }
                OutlinedTextField(broker, { broker = it }, label = { Text("Broker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val brokers = Analytics.allBrokers(ctx.data.trades).filter { it != broker }.take(6)
                if (brokers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    brokers.forEach { b -> AssistChip(onClick = { broker = b }, label = { Text(b) }) }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { ctx.nav.popBackStack() }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cancel") }
                Button(onClick = { save() }, modifier = Modifier.weight(2f).height(52.dp)) {
                    Icon(Icons.Filled.Check, null); Text(if (editing != null) "  Update trade" else "  Save trade")
                }
            }
        }
    }
}

/** remember without keys, but readable at the call site. */
@Composable
private fun <T> remember0(calc: () -> T): T = androidx.compose.runtime.remember { calc() }

private fun gainNote(e: TaxEngine, k: String): String {
    val f = e.fmt
    return when (e.country) {
        "IN" -> { val r = e.taxRates(); if (k == "ltcg") "LTCG taxed at ${f.pct(r.ltcg)} after the annual exemption. Enter the full gain before tax." else "STCG taxed at ${f.pct(r.stcg)}. Enter the full gain before tax." }
        "US" -> if (k == "shortGain") "Short-term gains are taxed at your marginal rate (${e.s.usMarginal.plain()}%). Enter the full gain before tax."
        else "Long-term gains: 0% up to ${f.money(e.usThreshold())}, then ${e.s.usLtRate.plain()}%. Enter the full gain before tax."
        "CN" -> "Gains on listed A-shares are currently exempt from individual income tax — the estimate is 0%. Enter the full gain."
        "JP" -> "Gains on listed shares are taxed at a flat 20.315%. Enter the full gain before tax."
        "GB" -> "Gains above the annual exempt amount (${f.money(e.s.ukAEA)}) are taxed at ${e.s.ukBand.plain()}%. Enter the full gain before tax."
        "FR" -> "Securities gains are taxed at the flat PFU of 31.4% from 2026 (12.8% income tax + 18.6% social contributions; 30% before). Enter the full gain before tax."
        else -> ""
    }
}

private fun lossNote(code: String): String = when (code) {
    "IN" -> "Enter the full loss amount. STCL offsets STCG then LTCG; LTCL offsets LTCG only."
    "US" -> "Enter the full loss. Losses offset gains of the same holding period first, then the other type; excess carries forward."
    "JP" -> "Enter the full loss. Losses offset gains in the same year; with a tax filing they carry forward up to 3 years."
    "GB" -> "Enter the full loss. Losses reduce taxable gains and unused losses carry forward."
    "FR" -> "Enter the full loss. Losses offset gains of the same year."
    "CN" -> "Enter the full loss. (A-share gains are exempt, so losses mainly matter against dividends.)"
    else -> ""
}
