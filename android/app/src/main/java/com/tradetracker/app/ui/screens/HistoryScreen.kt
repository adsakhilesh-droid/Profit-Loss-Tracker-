@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.tradetracker.app.data.Trade
import com.tradetracker.app.data.tagList
import com.tradetracker.app.domain.Analytics
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.monthOf
import com.tradetracker.app.domain.yearOf
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.pnlColor

@Composable
fun FilterMenuChip(label: String, options: List<Pair<String, String>>, selected: String, inactive: String = "all", onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = selected != inactive
    Box {
        FilterChip(
            selected = active,
            onClick = { open = true },
            label = { Text(if (active) options.firstOrNull { it.first == selected }?.second ?: label else label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { onSelect(k); open = false }) }
        }
    }
}

@Composable
fun HistoryScreen(ctx: ScreenContext) {
    val year by ctx.vm.year.collectAsState()
    val e = ctx.engine
    val f = e.fmt
    val basis = ctx.data.settings.basis
    val other = if (basis == "net") "gross" else "net"
    var q by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("all") }
    var month by rememberSaveable { mutableStateOf("all") }
    var emotion by rememberSaveable { mutableStateOf("all") }
    var tag by rememberSaveable { mutableStateOf("all") }
    var broker by rememberSaveable { mutableStateOf("all") }
    var country by rememberSaveable { mutableStateOf("auto") }
    var allYears by rememberSaveable { mutableStateOf(false) }

    val want = if (country == "auto") e.country else country
    val ql = q.trim().lowercase()
    val list = e.trades.filter { x ->
        (allYears || yearOf(x.date) == year) &&
            (ql.isEmpty() || x.desc.lowercase().contains(ql) || x.notes.lowercase().contains(ql) ||
                x.broker.lowercase().contains(ql) || x.tags.contains(ql)) &&
            (kind == "all" || x.kind == kind) &&
            (month == "all" || monthOf(x.date) == month.toInt()) &&
            (want == "all" || e.txnCountry(x) == want) &&
            (emotion == "all" || (if (emotion == "unset") x.emotion.isEmpty() else x.emotion == emotion)) &&
            (tag == "all" || tag in x.tagList()) &&
            (broker == "all" || x.broker == broker)
    }.sortedWith(compareByDescending<Trade> { it.date }.thenByDescending { it.seq })
    val total = list.sumOf { e.entryValue(it, basis) }

    ScreenScaffold(
        title = "History",
        subtitle = if (list.isEmpty()) null else "${list.size} entr${if (list.size == 1) "y" else "ies"} · ${f.money(total)} ${if (basis == "net") "after" else "before"} tax",
        actions = { YearPicker(ctx) },
        fab = { FloatingActionButton(onClick = { ctx.openAdd() }) { Icon(Icons.Filled.Add, "Add trade") } },
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search name, notes, broker, tag") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Clear, "Clear") } },
                    shape = RoundedCornerShape(16.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = allYears, onClick = { allYears = !allYears }, label = { Text("All years") })
                    FilterMenuChip("Category", listOf("all" to "All categories") + Catalog.ALL_KINDS.toList(), kind) { kind = it }
                    FilterMenuChip("Month", listOf("all" to "All months") + Catalog.MONTHS.mapIndexed { i, m -> i.toString() to m }, month) { month = it }
                    FilterMenuChip("Emotion", listOf("all" to "All emotions", "unset" to "Not set") + Catalog.EMOTIONS.toList(), emotion) { emotion = it }
                    val tags = Analytics.allTags(ctx.data.trades)
                    if (tags.isNotEmpty()) FilterMenuChip("Tag", listOf("all" to "All tags") + tags.map { it to it }, tag) { tag = it }
                    val brokers = Analytics.allBrokers(ctx.data.trades)
                    if (brokers.isNotEmpty()) FilterMenuChip("Broker", listOf("all" to "All brokers") + brokers.map { it to it }, broker) { broker = it }
                    FilterMenuChip(
                        "Country",
                        listOf("auto" to "Active country", "all" to "All countries") + Catalog.COUNTRIES.values.map { it.code to "${it.flag} ${it.name}" },
                        country,
                        inactive = "auto",
                    ) { country = it }
                }
            }
        }
        if (ctx.data.trades.isEmpty()) item { Muted("No transactions yet. Add one, or import your trade log in Settings.") }
        else if (list.isEmpty()) item { Muted("No transactions match these filters.") }
        items(list, key = { it.id }) { x -> TradeRow(ctx, x, basis, other) }
    }
}

@Composable
private fun TradeRow(ctx: ScreenContext, x: Trade, basis: String, other: String) {
    val e = ctx.engine
    val f = e.fmt
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(x.desc.ifEmpty { "Transaction" }, style = MaterialTheme.typography.titleMedium)
                    val meta = buildList {
                        add(x.date); add(Catalog.label(x.kind, e.country))
                        add(Catalog.country(e.txnCountry(x)).flag)
                        Catalog.emotionLabel(x.emotion).takeIf { it.isNotEmpty() }?.let { add(it) }
                        if (x.broker.isNotEmpty()) add(x.broker)
                    }
                    Muted(meta.joinToString(" • "))
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 12.dp)) {
                    if (x.kind == "taxRefund") {
                        Text("+" + f.money(x.amount), style = MaterialTheme.typography.titleMedium, color = pnlColor(1.0))
                    } else {
                        val v = e.value(x, basis)
                        Text(f.signed(v), style = MaterialTheme.typography.titleMedium, color = pnlColor(v))
                        Muted("${f.money(e.value(x, other))} ${if (other == "net") "after" else "before"} tax")
                    }
                }
            }
            if (x.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                x.tagList().forEach { AssistChip(onClick = {}, label = { Text(it) }) }
            }
            if (x.notes.isNotEmpty()) Text(x.notes, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, modifier = Modifier.padding(top = 4.dp, end = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = { ctx.openAdd(x.id) }) { Icon(Icons.Filled.Edit, "Edit") }
                IconButton(onClick = { ctx.vm.deleteTrade(x) }) { Icon(Icons.Filled.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
