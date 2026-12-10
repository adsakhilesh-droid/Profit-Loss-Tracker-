package com.tradetracker.app.domain

import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.Trade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SmartInsightsTest {
    private val today = LocalDate.of(2026, 12, 10)
    private var seq = 0L
    private fun t(date: String, kind: String, amount: Double, desc: String, emotion: String = "", notes: String = "") =
        Trade("id${++seq}", seq, date, desc, kind, amount, "DE", emotion = emotion, notes = notes, broker = "SecretBroker")

    private val trades = listOf(
        t("2026-03-02", "stockGain", 300.0, "SAP", "calm"),        // Mon
        t("2026-03-09", "stockGain", 250.0, "SAP", "calm"),        // Mon
        t("2026-03-13", "stockLoss", 400.0, "TSLA", "fomo"),       // Fri
        t("2026-04-17", "stockLoss", 500.0, "TSLA", "fomo", "my private note"), // Fri
        t("2026-05-04", "stockGain", 200.0, "NVDA", "calm"),       // Mon
        t("2026-11-20", "stockLoss", 300.0, "AMD"),
        t("2026-11-27", "stockLoss", 350.0, "AMD"),
        t("2026-12-04", "stockLoss", 320.0, "Gold CFD"),
    )
    private fun engine(s: AppSettings = AppSettings(country = "DE", allowance = 1000.0, monthlyGoal = 500.0)) =
        TaxEngine(trades, s, today)

    private fun keys(e: TaxEngine = engine()) = SmartInsights.build(e, 2026, "net", today).associateBy { it.key }

    @Test fun findsLossesBiggerThanWins() {
        val i = keys()["riskReward"]
        assertNotNull(i)
        assertEquals(InsightTone.BAD, i!!.tone)
    }

    @Test fun findsLosingStreak() {
        val i = keys()["streak"]
        assertNotNull(i)
        assertTrue(i!!.title.startsWith("3 losers"))
    }

    @Test fun findsWeekdayAndRepeatLoserAndEmotion() {
        val k = keys()
        assertTrue(k["weekday"]!!.title.startsWith("Monday"))
        assertTrue(k["repeatLoser"]!!.title.startsWith("TSLA"))
        assertTrue(k["emotion"]!!.title.contains("FOMO"))
    }

    @Test fun germanAllowanceAndCarry() {
        val k = keys()
        // Losses exceed gains: the whole allowance is left and losses carry forward
        assertTrue(k.containsKey("taxAllowance"))
        assertTrue(k.containsKey("taxCarry"))
        assertFalse(k.containsKey("taxDue"))
        assertTrue(k.containsKey("goal"))
    }

    @Test fun emptyYearGivesNoInsights() {
        assertTrue(SmartInsights.build(engine(), 2024, "net", today).isEmpty())
    }

    @Test fun claudeSummaryKeepsPrivateFieldsOut() {
        val s = ClaudeSummary.build(engine(), 2026, "net", includeTrades = true, question = "Why Fridays?", today = today)
        assertTrue(s.contains("TSLA"))
        assertTrue(s.contains("Why Fridays?"))
        assertFalse(s.contains("my private note"))
        assertFalse(s.contains("SecretBroker"))
        val anon = ClaudeSummary.build(engine(), 2026, "net", includeTrades = false, today = today)
        assertFalse(anon.contains("## Latest"))
        assertFalse(anon.contains("Best names"))
        assertFalse(anon.contains("TSLA"))
    }
}
