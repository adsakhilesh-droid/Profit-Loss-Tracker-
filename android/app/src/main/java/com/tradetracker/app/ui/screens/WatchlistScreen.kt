@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tradetracker.app.domain.Analytics
import com.tradetracker.app.domain.WatchRow
import com.tradetracker.app.domain.normName
import com.tradetracker.app.ui.AddPrefill
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.NumberField
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.components.pnlColor
import com.tradetracker.app.ui.components.toAmount
import kotlin.math.abs

@Composable
fun WatchlistScreen(ctx: ScreenContext) {
    val year by ctx.vm.year.collectAsState()
    val e = ctx.engine
    val basis = ctx.data.settings.basis
    var q by rememberSaveable { mutableStateOf("") }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var alertFor by rememberSaveable { mutableStateOf<String?>(null) }
    val all = Analytics.watchRows(e, ctx.data.watch, ctx.data.settings, year, basis)
    val rows = q.trim().lowercase().let { ql -> if (ql.isEmpty()) all else all.filter { it.name.lowercase().contains(ql) || it.note.lowercase().contains(ql) } }

    ScreenScaffold(
        title = "Watchlist",
        subtitle = "${rows.size} symbol${if (rows.size == 1) "" else "s"} · from your trades + added by you",
        actions = { YearPicker(ctx) },
        fab = { FloatingActionButton(onClick = { showAdd = !showAdd }) { Icon(Icons.Filled.Add, "Add symbol") } },
    ) {
        if (showAdd) item { AddWatchCard(ctx) { showAdd = false } }
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search symbols") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                shape = RoundedCornerShape(16.dp),
            )
        }
        if (rows.isEmpty()) item { Muted("No symbols yet. Add a trade or add one manually with +.") }
        items(rows, key = { it.key }) { r -> WatchCard(ctx, r, year, basis) { alertFor = it } }
    }

    alertFor?.let { id ->
        val w = ctx.data.watch.firstOrNull { it.id == id }
        if (w == null) alertFor = null
        else NumberDialog(
            "Price alert · ${w.name}",
            listOf("Alert / target price" to (w.target?.plain() ?: ""), "Last seen price" to (w.lastPrice?.plain() ?: "")),
            onDismiss = { alertFor = null },
            onConfirm = { v -> ctx.vm.updateWatchAlert(id, v[0], v[1]); alertFor = null },
            note = "Leave a field empty to clear it.",
        )
    }
}

@Composable
private fun AddWatchCard(ctx: ScreenContext, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var last by rememberSaveable { mutableStateOf("") }
    SectionCard("Add manually") {
        OutlinedTextField(name, { name = it }, label = { Text("Name / ticker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Alert price", target, { target = it }, Modifier.weight(1f))
            NumberField("Last price", last, { last = it }, Modifier.weight(1f))
        }
        Button(
            onClick = {
                val n = normName(name)
                if (n.isEmpty()) { ctx.vm.toast("Enter a name / ticker."); return@Button }
                ctx.vm.addWatch(n, note.trim(), target.toAmount(), last.toAmount())
                name = ""; note = ""; target = ""; last = ""
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add to watchlist") }
    }
}

@Composable
private fun WatchCard(ctx: ScreenContext, r: WatchRow, year: Int, basis: String, onAlert: (String) -> Unit) {
    val f = ctx.engine.fmt
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium)
                    Muted(if (r.auto) "${r.count} trade${if (r.count == 1) "" else "s"} · last ${r.last}" else "Added manually")
                    if (r.note.isNotEmpty()) Muted(r.note)
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 8.dp)) {
                    if (r.yearCount > 0) {
                        Text(f.signed(r.yearPL), style = MaterialTheme.typography.titleMedium, color = pnlColor(r.yearPL))
                        Muted("$year · ${if (basis == "net") "after" else "before"} tax · ${r.yearCount}×")
                    } else Muted("No trades in $year")
                }
            }
            if (r.target != null) {
                val lp = r.lastPrice
                if (lp != null) {
                    val pct = (lp - r.target) / r.target * 100
                    Text(
                        "Alert ${f.money(r.target)} · last ${f.money(lp)} · ${if (pct >= 0) "+" else ""}${String.format(f.locale, "%.1f", pct)}%" + if (abs(pct) < 1) " · near target" else "",
                        style = MaterialTheme.typography.bodySmall, color = pnlColor(lp - r.target),
                    )
                } else Muted("Alert at ${f.money(r.target)} · set last-seen price to track")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { ctx.vm.addPrefill = AddPrefill(desc = r.name); ctx.openAdd() }) { Text("Use in Add") }
                TextButton(onClick = { ctx.vm.avgPrefillName = r.name; ctx.openTab("tools") }) { Text("Avg calculator") }
                if (r.manualId != null) TextButton(onClick = { onAlert(r.manualId) }) { Text("Alert") }
                if (!r.auto && r.manualId != null) TextButton(onClick = { ctx.vm.removeWatch(r.manualId) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                else if (r.auto) TextButton(onClick = { ctx.vm.hideWatch(r.key) }) { Text("Hide", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
