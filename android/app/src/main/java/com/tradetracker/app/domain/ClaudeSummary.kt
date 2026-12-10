package com.tradetracker.app.domain

import java.time.LocalDate
import kotlin.math.abs

/**
 * Builds the text the "Ask Claude" button copies, so the user can paste it into the Claude app
 * under their own plan. No API key and no server: the text only leaves the phone when the user pastes it.
 * Notes, tags and broker names are never included; trade names only when [includeTrades] is on.
 */
object ClaudeSummary {

    fun build(
        e: TaxEngine,
        year: Int,
        basis: String,
        includeTrades: Boolean,
        question: String = "",
        today: LocalDate = e.today,
    ): String {
        val f = e.fmt
        val c = e.calcYear(year)
        val b = StringBuilder()
        val basisLabel = if (basis == "net") "after tax" else "before tax"
        b.appendLine("I track my realized trading results in an app. Here is a summary of $year. Please act as a trading coach: point out patterns, risks and what I could improve. This is for my own learning, not financial advice.")
        b.appendLine()
        b.appendLine("## Setup")
        b.appendLine("- Tax country: ${f.info.name} (${f.info.currency})")
        b.appendLine("- Figures are $basisLabel unless marked otherwise")
        b.appendLine("- Data as of ${today}")
        b.appendLine()

        b.appendLine("## Year totals")
        b.appendLine("- Net result after tax: ${f.money(c.net)}")
        b.appendLine("- Gains before tax: ${f.money(c.grossGains)}; losses: ${f.money(c.grossLosses)}")
        b.appendLine("- Estimated tax: ${f.money(c.totalTax)}")
        if (e.country == "DE") {
            b.appendLine("- Allowance (Sparer-Pauschbetrag) used: ${f.money(c.allowanceUsed + e.s.allowUsed)} of ${f.money(e.s.allowance)}")
            if (c.stockCarry + c.otherCarry >= 0.005)
                b.appendLine("- Unused loss pots: shares ${f.money(c.stockCarry)}, other ${f.money(c.otherCarry)}")
        }
        if (e.s.monthlyGoal > 0) b.appendLine("- Monthly profit goal: ${f.money(e.s.monthlyGoal)}")
        b.appendLine()

        val st = Analytics.tradeStats(e, c.trades, basis)
        if (st != null) {
            b.appendLine("## Trade stats")
            b.appendLine("- Trades: ${st.count} (${st.wins} wins, ${st.losses} losses), win rate ${String.format(java.util.Locale.US, "%.1f", st.winRate)}%")
            st.avgWin?.let { b.appendLine("- Average win: ${f.money(it)}") }
            st.avgLoss?.let { b.appendLine("- Average loss: ${f.money(it)}") }
            st.profitFactor?.let { b.appendLine("- Profit factor: ${String.format(java.util.Locale.US, "%.2f", it)}") }
            b.appendLine("- Average per trade: ${f.money(st.avgPerTrade)}")
            val s = e.streaks(year, basis)
            b.appendLine("- Active days: ${s.activeDays}, green days: ${s.greenDays}, best green streak: ${s.bestGreen} days")
            if (includeTrades) {
                b.appendLine("- Best names: " + st.topNames.joinToString("; ") { "${it.name} ${f.money(it.total)} (${it.n}×)" })
                if (st.weakestNames.isNotEmpty())
                    b.appendLine("- Weakest names: " + st.weakestNames.joinToString("; ") { "${it.name} ${f.money(it.total)} (${it.n}×)" })
            }
            val emo = st.byEmotion.filter { it.label != "Not set" }
            if (emo.isNotEmpty())
                b.appendLine("- By mood when entering: " + emo.joinToString("; ") { "${it.label.dropWhile { ch -> !ch.isLetter() }} ${f.money(it.pl)} (${it.n}×, ${it.winRate.toInt()}% wins)" })
            b.appendLine()
        }

        val mo = e.monthlyData(year)
        if (mo.any { abs(it.net) >= 0.005 || abs(it.gross) >= 0.005 }) {
            b.appendLine("## Monthly result ($basisLabel)")
            mo.forEachIndexed { i, m ->
                val v = if (basis == "gross") m.gross else m.net
                if (abs(v) >= 0.005) b.appendLine("- ${Catalog.MONTHS[i]}: ${f.money(v)}")
            }
            b.appendLine()
        }

        val insights = SmartInsights.build(e, year, basis, today)
            .filter { it.tone != InsightTone.TAX }
            // these name a stock, so they stay out when trade names are off
            .filter { includeTrades || it.key !in setOf("concentration", "repeatLoser", "bigLoss") }
        if (insights.isNotEmpty()) {
            b.appendLine("## Patterns the app noticed")
            insights.forEach { b.appendLine("- ${it.title}: ${it.body}") }
            b.appendLine()
        }

        if (includeTrades) {
            val list = c.trades.filter { Catalog.isGain(it.kind) || Catalog.isLoss(it.kind) }.sortedBy { it.date }.takeLast(40)
            if (list.isNotEmpty()) {
                b.appendLine("## Latest ${list.size} trades (date, name, type, $basisLabel)")
                list.forEach { t ->
                    b.appendLine("- ${t.date}, ${normName(t.desc).ifEmpty { "Unnamed" }}, ${Catalog.label(t.kind, e.country)}, ${f.money(e.value(t, basis))}")
                }
                b.appendLine()
            }
        }

        b.appendLine("## My question")
        b.append(question.trim().ifEmpty { "What are the three most important things you see in these numbers, and what should I change first?" })
        return b.toString()
    }
}
