package com.tradetracker.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Single source of truth for the app's data (Room database + DataStore settings). */
class Repository(private val db: AppDatabase, val settingsStore: SettingsStore) {

    val data: Flow<AppData> = combine(
        db.trades().observeAll(),
        db.positions().observeAll(),
        db.watch().observeAll(),
        settingsStore.settings,
    ) { t, p, w, s -> AppData(t, p, w, s) }

    suspend fun nextTradeSeq(): Long = db.trades().maxSeq() + 1
    suspend fun saveTrade(t: Trade) = db.trades().upsert(t)
    suspend fun saveTrades(list: List<Trade>) = db.trades().upsertAll(list)
    suspend fun deleteTrade(id: String) = db.trades().delete(id)
    suspend fun tradeCount(): Int = db.trades().count()

    suspend fun nextPositionSeq(): Long = db.positions().maxSeq() + 1
    suspend fun savePosition(p: Position) = db.positions().upsert(p)
    suspend fun deletePosition(id: String) = db.positions().delete(id)

    suspend fun saveWatch(w: WatchItem) = db.watch().upsert(w)
    suspend fun deleteWatch(id: String) = db.watch().delete(id)

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsStore.update(transform)

    /** Replaces everything (restore from backup). */
    suspend fun replaceAll(d: AppData) {
        db.withTransaction {
            db.trades().clear(); db.positions().clear(); db.watch().clear()
            db.trades().upsertAll(d.trades)
            db.positions().upsertAll(d.positions)
            db.watch().upsertAll(d.watch)
        }
        settingsStore.update { d.settings.copy(legacyChecked = true) }
    }

    suspend fun clearAll() {
        db.withTransaction { db.trades().clear(); db.positions().clear(); db.watch().clear() }
        settingsStore.update { AppSettings(legacyChecked = true) }
    }
}
