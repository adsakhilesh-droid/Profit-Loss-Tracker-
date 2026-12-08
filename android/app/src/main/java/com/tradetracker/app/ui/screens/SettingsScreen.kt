@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.screens

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tradetracker.app.BuildConfig
import com.tradetracker.app.data.AppData
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.ScreenScaffold
import com.tradetracker.app.ui.components.DropdownField
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.NumberField
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.components.toAmount
import com.tradetracker.app.ui.theme.parseHex
import java.time.LocalDate

private fun writeText(context: Context, uri: Uri, text: String): Boolean = try {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
} catch (_: Exception) { false }

private fun readText(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
} catch (_: Exception) { null }

/** A settings number field that keeps what you type and saves when it parses. */
@Composable
private fun SettingNumber(label: String, value: Double, key: Any, modifier: Modifier = Modifier, supporting: String? = null, onSave: (Double) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(value.plain()) }
    NumberField(label, text, { t -> text = t; t.toAmount()?.let(onSave) }, modifier, supporting = supporting)
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Muted(sub)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Swatch(hex: String, selected: Boolean, onClick: () -> Unit) {
    val c = parseHex(hex, Color.Gray)
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(c)
            .border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Icons.Filled.Check, null, tint = if (c.red + c.green + c.blue > 1.6f) Color.Black else Color.White) }
}

@Composable
fun SettingsScreen(ctx: ScreenContext) {
    val s = ctx.data.settings
    val vm = ctx.vm
    val context = LocalContext.current
    fun upd(t: (AppSettings) -> AppSettings) = vm.updateSettings(t)
    var pendingRestore by remember { mutableStateOf<AppData?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportJson()?.let { vm.toast(if (writeText(context, uri, it)) "Backup saved." else "Could not save the file.") }
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv()?.let { vm.toast(if (writeText(context, uri, it)) "CSV exported." else "Could not save the file.") }
    }
    val openJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readText(context, uri)?.let { t -> vm.parseBackup(t)?.let { pendingRestore = it } } ?: vm.toast("Could not read that file.")
    }
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readText(context, uri)?.let { vm.importCsv(it) } ?: vm.toast("Could not read that file.")
    }

    ScreenScaffold(title = "Settings", subtitle = "Country, tax inputs, look and backups") {
        item {
            SectionCard("Country & tax rules") {
                DropdownField(
                    "Country", Catalog.COUNTRIES.values.map { it.code to "${it.flag} ${it.name}" }, s.country,
                    { c -> upd { it.copy(country = c) }; vm.toast("Switched to ${Catalog.country(c).name} tax rules.") },
                )
                when (s.country) {
                    "DE" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingNumber("Sparer-Pauschbetrag", s.allowance, "allow", Modifier.weight(1f)) { v -> upd { it.copy(allowance = v) } }
                            SettingNumber("Already used", s.allowUsed, "allowUsed", Modifier.weight(1f), "e.g. other banks") { v -> upd { it.copy(allowUsed = v) } }
                        }
                        DropdownField("Church tax", listOf(0.0 to "None", 8.0 to "8% (Bavaria, Baden-Württemberg)", 9.0 to "9% (other states)"), s.church, { v -> upd { it.copy(church = v) } })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingNumber("Stock loss pot (start)", s.startStock, "ss", Modifier.weight(1f)) { v -> upd { it.copy(startStock = v) } }
                            SettingNumber("Other loss pot (start)", s.startOther, "so", Modifier.weight(1f)) { v -> upd { it.copy(startOther = v) } }
                        }
                        Muted("Loss pots carried in from last year apply to the current year only.")
                    }
                    "IN" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingNumber("LTCG exemption", s.ltcgExempt, "lx", Modifier.weight(1f)) { v -> upd { it.copy(ltcgExempt = v) } }
                            SettingNumber("Already used", s.ltcgUsed, "lu", Modifier.weight(1f)) { v -> upd { it.copy(ltcgUsed = v) } }
                        }
                        SwitchRow("Add 4% health & education cess", null, s.inCess) { v -> upd { it.copy(inCess = v) } }
                    }
                    "US" -> {
                        SettingNumber("Marginal ordinary rate %", s.usMarginal, "um", supporting = "Short-term gains are taxed at this rate") { v -> upd { it.copy(usMarginal = v) } }
                        DropdownField("Long-term rate", listOf(15.0 to "15%", 20.0 to "20%"), s.usLtRate, { v -> upd { it.copy(usLtRate = v) } })
                        DropdownField("Filing status", listOf("single" to "Single", "mfj" to "Married filing jointly"), s.usFiling, { v -> upd { it.copy(usFiling = v) } })
                        SwitchRow("Include NIIT (3.8%)", "Net investment income tax for higher incomes", s.usNiit) { v -> upd { it.copy(usNiit = v) } }
                    }
                    "GB" -> {
                        DropdownField("CGT band", listOf(18.0 to "18% (basic rate)", 24.0 to "24% (higher rate)"), s.ukBand, { v -> upd { it.copy(ukBand = v) } })
                        SettingNumber("Annual exempt amount", s.ukAEA, "aea") { v -> upd { it.copy(ukAEA = v) } }
                    }
                    else -> Muted("No extra inputs needed for ${Catalog.country(s.country).name}.")
                }
                Muted(Catalog.MODEL_NOTES[s.country] ?: "")
            }
        }
        item {
            SectionCard("Session & goals") {
                SettingNumber("Monthly goal (0 = off)", s.monthlyGoal, "goal") { v -> upd { it.copy(monthlyGoal = if (v > 0) v else 0.0) } }
                SwitchRow("Show Today card", "Pins today's P/L on the Overview", s.pinQuickToday) { v -> upd { it.copy(pinQuickToday = v) } }
            }
        }
        item {
            SectionCard("Look") {
                DropdownField("Theme", listOf("dark" to "Dark", "light" to "Light", "system" to "Follow system"), s.theme, { v -> upd { it.copy(theme = v) } })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchRow("Material You colours", "Use your wallpaper colours instead of the accent below", s.dynamicColor) { v -> upd { it.copy(dynamicColor = v) } }
                }
                Text("Accent", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Catalog.ACCENTS.forEach { hex -> Swatch(hex, s.accent.equals(hex, true)) { upd { it.copy(accent = hex) } } }
                }
                Text("Profit colour", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Catalog.PROFIT_SWATCHES.forEach { sw -> Swatch(sw.key, s.chartProfit.equals(sw.key, true)) { upd { it.copy(chartProfit = sw.key) } } }
                }
                Muted("Losses always stay red.")
            }
        }
        item {
            SectionCard("Backup", subtitle = "Backups also work with the web version of Trade Tracker") {
                FilledTonalButton(onClick = { saveJson.launch("trade-tracker-backup-${LocalDate.now()}.json") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.FileDownload, null); Text("  Save backup (JSON)")
                }
                OutlinedButton(onClick = { openJson.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.FileUpload, null); Text("  Restore from backup…")
                }
                OutlinedButton(onClick = { saveCsv.launch("trade-tracker-transactions.csv") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.FileDownload, null); Text("  Export all transactions (CSV)")
                }
            }
        }
        item {
            SectionCard("Import trades from a broker CSV") {
                OutlinedButton(onClick = { openCsv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.FileUpload, null); Text("  Upload CSV…")
                }
                Muted(
                    "Works with realized P/L or tax exports from most brokers, and with this app's own CSV. " +
                        "Trade Republic transaction exports are matched buy→sell with FIFO.\n" +
                        "• Germany: Trade Republic, Scalable, comdirect, Consorsbank, flatex, ING\n" +
                        "• US: Interactive Brokers, Robinhood, Schwab, Fidelity\n" +
                        "• India: Zerodha Console, Groww, Upstox, Angel One\n" +
                        "• UK: Hargreaves Lansdown, AJ Bell, Trading 212\n" +
                        "Duplicates (same date, category, name and amount) are skipped."
                )
            }
        }
        item {
            SectionCard("Danger zone") {
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete all data", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item { Muted("Trade Tracker ${BuildConfig.VERSION_NAME} · data stays on this phone · estimates only, not tax advice.", Modifier.padding(horizontal = 4.dp)) }
    }

    pendingRestore?.let { d ->
        ConfirmDialog(
            "Restore backup?",
            "Replace everything in the app with this backup (${d.trades.size} transactions, ${d.positions.size} positions)?",
            "Replace",
            onDismiss = { pendingRestore = null },
            onConfirm = { vm.restoreBackup(d) },
        )
    }
    if (confirmClear) {
        ConfirmDialog("Delete all data?", "Deletes all transactions, positions, watchlist and settings. Save a backup first if unsure.", "Delete",
            onDismiss = { confirmClear = false }, onConfirm = { vm.clearAll() })
    }
}
