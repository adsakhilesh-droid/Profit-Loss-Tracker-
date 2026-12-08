package com.tradetracker.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * One booked result: a realized gain or loss, or a tax refund.
 * [seq] keeps insertion order, which decides the order of same-day trades in the German ledger.
 * [tags] is stored comma-separated (tags never contain commas).
 */
@Entity(tableName = "trades")
data class Trade(
    @PrimaryKey val id: String,
    val seq: Long,
    val date: String,          // yyyy-MM-dd
    val desc: String,
    val kind: String,
    val amount: Double,
    val country: String?,
    val emotion: String = "",
    val notes: String = "",
    val tags: String = "",
    val broker: String = "",
)

fun Trade.tagList(): List<String> = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }

@Entity(tableName = "positions")
data class Position(
    @PrimaryKey val id: String,
    val seq: Long,
    val name: String,
    val shares: Double,
    val avgCost: Double,
)

@Entity(tableName = "watchlist")
data class WatchItem(
    @PrimaryKey val id: String,
    val name: String,
    val note: String = "",
    val target: Double? = null,
    val lastPrice: Double? = null,
    val added: String = "",
)

@Serializable
data class AppSettings(
    val country: String = "DE",
    val theme: String = "dark",              // dark | light | system
    val dynamicColor: Boolean = false,
    val accent: String = "#8B7CFF",
    val chartProfit: String = "#34D399",
    val allowance: Double = 1000.0,
    val allowUsed: Double = 0.0,
    val church: Double = 0.0,
    val startStock: Double = 0.0,
    val startOther: Double = 0.0,
    val ltcgExempt: Double = 125000.0,
    val ltcgUsed: Double = 0.0,
    val inCess: Boolean = true,
    val usMarginal: Double = 22.0,
    val usLtRate: Double = 15.0,
    val usFiling: String = "single",
    val usNiit: Boolean = false,
    val ukBand: Double = 18.0,
    val ukAEA: Double = 3000.0,
    val basis: String = "net",               // net (after tax) | gross (before tax)
    val monthlyGoal: Double = 0.0,
    val pinQuickToday: Boolean = true,
    val fxFrom: String? = null,
    val fxTo: String? = null,
    val fxAmount: Double = 100.0,
    val watchHidden: List<String> = emptyList(),
    val legacyChecked: Boolean = false,
)

/** Everything the UI needs, in one snapshot. */
data class AppData(
    val trades: List<Trade>,
    val positions: List<Position>,
    val watch: List<WatchItem>,
    val settings: AppSettings,
)

fun newId(): String =
    java.lang.Long.toString(System.currentTimeMillis(), 36) +
        java.lang.Long.toString((Math.random() * 1_679_616).toLong(), 36)
