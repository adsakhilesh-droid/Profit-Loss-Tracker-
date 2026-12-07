package com.tradetracker.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface TradeDao {
    @Query("SELECT * FROM trades ORDER BY seq")
    fun observeAll(): Flow<List<Trade>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(t: Trade)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<Trade>)

    @Query("DELETE FROM trades WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM trades")
    suspend fun clear()

    @Query("SELECT COALESCE(MAX(seq), 0) FROM trades")
    suspend fun maxSeq(): Long

    @Query("SELECT COUNT(*) FROM trades")
    suspend fun count(): Int
}

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions ORDER BY seq")
    fun observeAll(): Flow<List<Position>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(p: Position)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<Position>)

    @Query("DELETE FROM positions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM positions")
    suspend fun clear()

    @Query("SELECT COALESCE(MAX(seq), 0) FROM positions")
    suspend fun maxSeq(): Long
}

@Dao
interface WatchDao {
    @Query("SELECT * FROM watchlist ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<WatchItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(w: WatchItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(list: List<WatchItem>)

    @Query("DELETE FROM watchlist WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM watchlist")
    suspend fun clear()
}

@Database(entities = [Trade::class, Position::class, WatchItem::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trades(): TradeDao
    abstract fun positions(): PositionDao
    abstract fun watch(): WatchDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "trade-tracker.db").build()
    }
}
