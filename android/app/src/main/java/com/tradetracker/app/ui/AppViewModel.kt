package com.tradetracker.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tradetracker.app.TradeTrackerApp
import com.tradetracker.app.data.AppData
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.LegacyMigrator
import com.tradetracker.app.data.Position
import com.tradetracker.app.data.Trade
import com.tradetracker.app.data.WatchItem
import com.tradetracker.app.data.newId
import com.tradetracker.app.domain.Backup
import com.tradetracker.app.domain.CsvImport
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.domain.nameKey
import com.tradetracker.app.domain.yearOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class UiMessage(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)

/** Values handed from one screen to the Add screen (e.g. "Use in Add", "Log sale as trade"). */
data class AddPrefill(
    val desc: String = "",
    val kind: String? = null,
    val amountNet: Double? = null,
    val amountGross: Double? = null,
    val notes: String = "",
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as TradeTrackerApp).repository

    val data: StateFlow<AppData?> = repo.data.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Selected tax year, shared by Overview, History and Watchlist. */
    val year = MutableStateFlow(LocalDate.now().year)

    /** One-shot prefill for the Add screen. */
    var addPrefill: AddPrefill? = null
    /** One-shot name for the average-cost calculator. */
    var avgPrefillName: String? = null

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun toast(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _messages.trySend(UiMessage(text, actionLabel, action))
    }

    init {
        viewModelScope.launch { migrateLegacyOnce() }
    }

    private suspend fun migrateLegacyOnce() {
        val s = repo.settingsStore.current()
        if (s.legacyChecked) return
        try {
            if (repo.tradeCount() == 0) {
                val json = LegacyMigrator.readOldData(getApplication())
                if (!json.isNullOrBlank()) {
                    val d = Backup.parse(json, s)
                    if (d.trades.isNotEmpty() || d.positions.isNotEmpty()) {
                        repo.replaceAll(d)
                        toast("Moved ${d.trades.size} trades from the previous version.")
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            repo.updateSettings { it.copy(legacyChecked = true) }
        }
    }

    // ---------- trades ----------
    fun saveTrade(
        editingId: String?, date: String, desc: String, kind: String, amount: Double, emotion: String,
        notes: String, tags: List<String>, broker: String, extraRefund: Double?, onSaved: () -> Unit,
    ) {
        viewModelScope.launch {
            val d = data.value ?: return@launch
            val country = d.settings.country
            if (editingId != null) {
                val old = d.trades.firstOrNull { it.id == editingId } ?: return@launch
                repo.saveTrade(
                    old.copy(
                        date = date, desc = desc, kind = kind, amount = amount, emotion = emotion, notes = notes,
                        tags = tags.joinToString(","), broker = broker, country = old.country ?: country,
                    )
                )
            } else {
                var seq = repo.nextTradeSeq()
                repo.saveTrade(Trade(newId(), seq, date, desc, kind, amount, country, emotion, notes, tags.joinToString(","), broker))
                if (extraRefund != null && extraRefund > 0) {
                    seq++
                    repo.saveTrade(
                        Trade(newId() + "r", seq, date, "Tax refund" + if (desc.isNotEmpty()) " – $desc" else "", "taxRefund",
                            extraRefund, country, broker = broker)
                    )
                }
            }
            year.value = yearOf(date)
            onSaved()
        }
    }

    fun deleteTrade(t: Trade) {
        viewModelScope.launch {
            repo.deleteTrade(t.id)
            toast("Transaction deleted.", "Undo") { viewModelScope.launch { repo.saveTrade(t) } }
        }
    }

    // ---------- positions ----------
    fun savePosition(id: String?, name: String, shares: Double, avgCost: Double) {
        viewModelScope.launch {
            val existing = data.value?.positions?.firstOrNull { it.id == id }
            if (existing != null) repo.savePosition(existing.copy(name = name, shares = shares, avgCost = avgCost))
            else repo.savePosition(Position(newId(), repo.nextPositionSeq(), name, shares, avgCost))
            toast(if (existing != null) "Position updated." else "Position saved.")
        }
    }

    fun deletePosition(p: Position) {
        viewModelScope.launch {
            repo.deletePosition(p.id)
            toast("Position deleted.", "Undo") { viewModelScope.launch { repo.savePosition(p) } }
        }
    }

    // ---------- watchlist ----------
    fun addWatch(name: String, note: String, target: Double?, lastPrice: Double?) {
        viewModelScope.launch {
            val d = data.value ?: return@launch
            val k = nameKey(name)
            val existing = d.watch.firstOrNull { nameKey(it.name) == k }
            repo.saveWatch(
                WatchItem(existing?.id ?: newId(), name, note, target?.takeIf { it > 0 }, lastPrice?.takeIf { it > 0 }, LocalDate.now().toString())
            )
            repo.updateSettings { s -> s.copy(watchHidden = s.watchHidden.filter { it != k }) }
            toast("Added to watchlist.")
        }
    }

    fun updateWatchAlert(id: String, target: Double?, lastPrice: Double?) {
        viewModelScope.launch {
            val w = data.value?.watch?.firstOrNull { it.id == id } ?: return@launch
            repo.saveWatch(w.copy(target = target?.takeIf { it > 0 }, lastPrice = lastPrice?.takeIf { it > 0 }))
            toast("Alert updated.")
        }
    }

    fun removeWatch(id: String) {
        viewModelScope.launch { repo.deleteWatch(id); toast("Removed from watchlist.") }
    }

    fun hideWatch(key: String) {
        viewModelScope.launch {
            repo.updateSettings { s -> if (key in s.watchHidden) s else s.copy(watchHidden = s.watchHidden + key) }
            toast("Hidden from watchlist.")
        }
    }

    // ---------- settings ----------
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repo.updateSettings(transform) }
    }

    // ---------- backup / import ----------
    fun exportJson(): String? = data.value?.let { Backup.export(it) }

    fun exportCsv(): String? = data.value?.let { Backup.exportCsv(TaxEngine(it.trades, it.settings)) }

    fun parseBackup(text: String): AppData? = try {
        Backup.parse(text, data.value?.settings ?: AppSettings())
    } catch (_: Exception) {
        toast("That file is not a valid backup."); null
    }

    fun restoreBackup(d: AppData) {
        viewModelScope.launch { repo.replaceAll(d); toast("Backup restored.") }
    }

    fun importCsv(text: String) {
        viewModelScope.launch {
            val d = data.value ?: return@launch
            try {
                val res = CsvImport(TaxEngine(d.trades, d.settings), repo.nextTradeSeq() - 1).run(text)
                if (res.trades.isNotEmpty()) repo.saveTrades(res.trades)
                toast(res.message)
            } catch (_: Exception) {
                toast("Could not read that CSV file.")
            }
        }
    }

    fun clearAll() {
        viewModelScope.launch { repo.clearAll(); toast("All data deleted.") }
    }
}
