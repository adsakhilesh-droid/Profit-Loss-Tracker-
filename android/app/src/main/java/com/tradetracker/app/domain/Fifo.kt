package com.tradetracker.app.domain

import kotlin.math.abs
import kotlin.math.min

/**
 * One normalised broker row, ready for FIFO matching.
 * [cash] is in the account currency and always positive: for a BUY the full cost including fees,
 * for a SELL the net proceeds after fees. For a SPLIT, [ratio] (new/old shares) wins when set,
 * otherwise [shares] is the change in share count (Trade Republic books the added shares).
 * [share] is true only for single company shares: in Germany ETFs, funds, bonds and derivatives
 * go to the "other" loss pot, not the share-loss pot (§20 Abs. 6 EStG).
 */
data class Fill(
    val date: String,
    val stamp: String,
    val side: Side,
    val key: String,
    val name: String,
    val shares: Double,
    val cash: Double,
    val share: Boolean,
    val order: Int,
    val ratio: Double = 0.0,
    /** Tax the broker withheld on this sell (positive = paid), or null when the export doesn't say. */
    val tax: Double? = null,
)

enum class Side { BUY, SELL, SPLIT }

/** Realised result of all sells of one security on one day. */
data class Realised(val date: String, val name: String, val pnl: Double, val share: Boolean, val tax: Double? = null)

data class FifoResult(val realised: List<Realised>, val unmatchedSells: Int)

object Fifo {
    private class Lot(var shares: Double, var cost: Double)

    /**
     * FIFO matching as German tax law requires (§20 Abs. 4 S. 7 EStG). Rows are ordered by date,
     * then time stamp, then file order. Sells of the same security on the same day are merged,
     * so partial fills show up as one result.
     */
    fun realise(fills: List<Fill>): FifoResult {
        val sorted = fills.sortedWith(compareBy({ it.date }, { it.stamp }, { it.order }))
        val lots = HashMap<String, ArrayDeque<Lot>>()
        val merged = LinkedHashMap<String, Realised>()
        var unmatched = 0
        for (f in sorted) {
            val q = lots.getOrPut(f.key) { ArrayDeque() }
            when (f.side) {
                Side.BUY -> if (f.shares > 0) q.addLast(Lot(f.shares, f.cash))
                Side.SPLIT -> {
                    val held = q.sumOf { it.shares }
                    if (held <= 1e-12) continue
                    val ratio = if (f.ratio > 0) f.ratio else (held + f.shares) / held
                    if (ratio > 0 && ratio.isFinite()) q.forEach { it.shares *= ratio }
                }
                Side.SELL -> {
                    if (f.shares <= 0) continue
                    var remain = f.shares
                    var cost = 0.0
                    var matched = 0.0
                    while (remain > 1e-10 && q.isNotEmpty()) {
                        val lot = q.first()
                        val take = min(remain, lot.shares)
                        val part = lot.cost * (take / lot.shares)
                        cost += part
                        lot.shares -= take; lot.cost -= part
                        matched += take; remain -= take
                        if (lot.shares <= 1e-9) q.removeFirst()
                    }
                    if (matched <= 1e-10) { unmatched++; continue }
                    if (remain > 1e-6) unmatched++
                    val pnl = f.cash * (matched / f.shares) - cost
                    val k = "${f.date}|${f.key}"
                    val prev = merged[k]
                    merged[k] = if (prev == null) Realised(f.date, f.name, pnl, f.share, f.tax)
                    else prev.copy(pnl = prev.pnl + pnl, tax = if (prev.tax == null && f.tax == null) null else (prev.tax ?: 0.0) + (f.tax ?: 0.0))
                }
            }
        }
        return FifoResult(merged.values.filter { abs(it.pnl) >= 0.005 || abs(it.tax ?: 0.0) >= 0.005 }, unmatched)
    }

    private val FUND_NAME = Regex(
        "\\b(etf|etc|etn|ucits|fund|fonds|index|msci|ftse|s&p|stoxx|ishares|vanguard|xtrackers|amundi|spdr|lyxor|invesco|wisdomtree|vaneck|hanetf|dimensional)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val ACC_DIST = Regex("\\((acc|dist|thes|aussch)\\)", RegexOption.IGNORE_CASE)

    /** Best guess for brokers that don't say whether a security is a share or a fund. */
    fun looksLikeShare(name: String): Boolean {
        if (FUND_NAME.containsMatchIn(name) || ACC_DIST.containsMatchIn(name)) return false
        return true
    }

    /**
     * Works out a trade's cash value with fees, whether the broker's amount already includes the fee
     * or not. Returns the BUY cost (incl. fee) or SELL net proceeds (after fee).
     */
    fun cashWithFee(amount: Double, shares: Double, price: Double, fee: Double, buy: Boolean): Double {
        val a = abs(amount)
        val f = abs(fee)
        if (a == 0.0) {
            val notional = shares * price
            return if (buy) notional + f else maxOf(0.0, notional - f)
        }
        if (f > 0.02 && price > 0 && shares > 0) {
            val notional = shares * price
            val tol = maxOf(0.011, notional * 1e-5)
            val includesFee = if (buy) abs(a - (notional + f)) <= tol else abs(a - (notional - f)) <= tol
            if (includesFee) return a
        }
        return if (buy) a + f else maxOf(0.0, a - f)
    }
}
