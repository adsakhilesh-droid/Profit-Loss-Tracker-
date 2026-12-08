package com.tradetracker.app.domain

import com.tradetracker.app.data.AppData
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.data.Trade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Expected numbers come from running the original web app's JavaScript tax code on the same data,
 * so the native app must give exactly the same results.
 */
class TaxEngineTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val eps = 1e-6
    private var seq = 0L
    private fun t(id: String, date: String, kind: String, amount: Double, country: String, desc: String = "") =
        Trade(id, ++seq, date, desc, kind, amount, country)

    private val deTrades = listOf(
        t("t1", "2026-01-10", "stockGain", 500.0, "DE", "SAP"),
        t("t2", "2026-01-10", "otherGain", 200.0, "DE", "Div"),
        t("t3", "2026-02-05", "stockLoss", 400.0, "DE", "TSLA"),
        t("t4", "2026-03-01", "stockGain", 1500.0, "DE", "NVDA"),
        t("t5", "2026-03-15", "otherLoss", 250.0, "DE", "Bond"),
        t("t6", "2026-04-20", "taxRefund", 50.0, "DE", "Refund"),
        t("t7", "2026-02-05", "stockGain", 100.0, "DE", "SAP"),
        t("t8", "2025-06-01", "stockGain", 800.0, "DE", "X"),
        t("t9", "2025-07-01", "otherLoss", 900.0, "DE", "Y"),
    )
    private val deSettings = AppSettings(country = "DE", allowance = 1000.0, allowUsed = 200.0, church = 9.0, startStock = 300.0, startOther = 100.0)
    private fun de() = TaxEngine(deTrades, deSettings, today)

    @Test fun germanRatesWithChurchTax() {
        val r = de().taxRates()
        assertEquals(0.24449877750611249, r.cap, eps)
        assertEquals(0.27995110024449876, r.total, eps)
    }

    @Test fun germanPerTradeValues() {
        val e = de()
        val v = { id: String, b: String -> e.value(e.trades.first { it.id == id }, b) }
        assertEquals(1500.0, v("t4", "net"), eps)
        assertEquals(1772.1561969439729, v("t4", "gross"), eps)
        // Losses count in full; the refund is counted once, through its own Tax refund entry
        assertEquals(-250.0, v("t5", "net"), eps)
        assertEquals(-250.0, v("t5", "gross"), eps)
        assertEquals(500.0, v("t1", "gross"), eps)
        assertEquals(-400.0, v("t3", "net"), eps)
    }

    @Test fun germanYearCurrent() {
        val c = de().calcYear(2026)
        assertEquals(1700.0, c.net, eps)
        assertEquals(2300.0, c.netGains, eps)
        assertEquals(2572.1561969439726, c.grossGains, eps)
        assertEquals(650.0, c.grossLosses, eps)
        assertEquals(1050.0, c.lossUsed, eps)
        assertEquals(800.0, c.allowanceUsed, eps)
        assertEquals(722.1561969439726, c.taxable, eps)
        assertEquals(202.16842188284812, c.totalTax, eps)
    }

    @Test fun germanYearPrevious() {
        val c = de().calcYear(2025)
        assertEquals(-100.0, c.net, eps)
        assertEquals(800.0, c.lossUsed, eps)
        assertEquals(100.0, c.otherCarry, eps)
        assertEquals(0.0, c.totalTax, eps)
    }

    @Test fun germanMonthly() {
        val m = de().monthlyData(2026)
        assertEquals(700.0, m[0].net, eps)
        assertEquals(-300.0, m[1].gross, eps)
        assertEquals(1250.0, m[2].net, eps)
        assertEquals(1522.1561969439729, m[2].gross, eps)
        assertEquals(50.0, m[3].net, eps)
        assertEquals(0.0, m[3].gross, eps)
    }

    @Test fun germanFormContext() {
        val e = de()
        val c = e.formContext("stockGain", "2026-03-01", null)
        // Before 2026-03-01 (index 3 in JS = new entry at end of that day), shield = 800
        val r = e.runLedger(2026, "2026-03-01", 3, null)
        assertEquals(800.0, e.shieldFor(r.state, "stockGain"), eps)
        assertEquals(0.0, e.poolFor(r.state, "stockLoss"), eps)
        assertTrue(c.shield >= 0)
    }

    @Test fun workWeeks() {
        val e = de()
        fun days(y: Int, m: Int) = e.workWeeks(y, m).map { it.start.dayOfMonth to it.end.dayOfMonth }
        assertEquals(listOf(2 to 6, 9 to 13, 16 to 20, 23 to 27), days(2026, 1))
        assertEquals(listOf(3 to 7, 10 to 14, 17 to 21, 24 to 28, 31 to 31), days(2026, 7))
        assertEquals(listOf(1 to 4, 7 to 11, 14 to 18, 21 to 25, 28 to 31), days(2026, 11))
        assertEquals(listOf(2 to 6, 9 to 13, 16 to 20, 23 to 27, 30 to 30), days(2025, 5))
    }

    @Test fun india() {
        val tr = listOf(
            t("a", "2026-02-01", "stcg", 200000.0, "IN"), t("b", "2026-03-01", "ltcg", 150000.0, "IN"),
            t("c", "2026-04-01", "stcl", 30000.0, "IN"), t("d", "2026-05-01", "ltcl", 10000.0, "IN"),
        )
        val e = TaxEngine(tr, AppSettings(country = "IN", inCess = true, ltcgExempt = 125000.0), today)
        val c = e.calcYear(2026)
        assertEquals(272690.0, c.net, 1e-4)
        assertEquals(37310.0, c.totalTax, 1e-4)
        assertEquals(40000.0, c.lossUsed, 1e-4)
        assertEquals(185000.0, c.taxable, 1e-4)
        assertEquals(158400.0, e.value(tr[0], "net"), 1e-4)
        assertEquals(130500.0, e.value(tr[1], "net"), 1e-4)
    }

    @Test fun unitedStates() {
        val tr = listOf(
            t("a", "2026-02-01", "shortGain", 10000.0, "US"), t("b", "2026-03-01", "longGain", 60000.0, "US"),
            t("c", "2026-04-01", "shortLoss", 2000.0, "US"), t("d", "2026-05-01", "longLoss", 1000.0, "US"),
        )
        val e = TaxEngine(tr, AppSettings(country = "US", usMarginal = 24.0, usLtRate = 15.0, usNiit = true), today)
        val c = e.calcYear(2026)
        // 2026 0% bracket: $49,450 single
        assertEquals(62980.6, c.net, 1e-4)
        assertEquals(4019.4, c.totalTax, 1e-4)
        assertEquals(17550.0, c.taxable, 1e-4)
        assertEquals(49450.0, c.allowanceUsed, 1e-4)
        assertEquals(48350.0, e.usThreshold(2025), 1e-9)
        assertEquals(51000.0, e.value(tr[1], "net"), 1e-4)
    }

    @Test fun germanTotalsAgree() {
        // The yearly "amount in hand" equals the sum of every entry's after-tax value (refund counted once)
        val e = de()
        val c = e.calcYear(2026)
        val sum = e.yearTrades(2026).sumOf { e.entryValue(it, "net") }
        assertEquals(c.net, sum, eps)
        assertEquals(c.net, e.monthlyData(2026).sumOf { it.net }, eps)
    }

    @Test fun indiaCarryForwardNotDoubleCounted() {
        val e = TaxEngine(listOf(t("s", "2026-05-01", "stcl", 100.0, "IN"), t("l", "2026-05-02", "ltcl", 50.0, "IN")), AppSettings(country = "IN"), today)
        val c = e.calcYear(2026)
        assertEquals(100.0, c.stockCarry, eps)
        assertEquals(50.0, c.otherCarry, eps)
        val e2 = TaxEngine(e.trades + t("g", "2026-05-03", "ltcg", 80.0, "IN"), AppSettings(country = "IN"), today)
        val c2 = e2.calcYear(2026)
        assertEquals(70.0, c2.stockCarry, eps) // LTCL 50 offsets LTCG first, STCL takes the other 30
        assertEquals(0.0, c2.otherCarry, eps)
    }

    @Test fun francePfuByYear() {
        val tr = listOf(t("a", "2026-02-01", "gain", 1000.0, "FR"), t("b", "2025-02-01", "gain", 1000.0, "FR"))
        val e = TaxEngine(tr, AppSettings(country = "FR"), today)
        assertEquals(314.0, e.calcYear(2026).totalTax, 1e-9)
        assertEquals(300.0, e.calcYear(2025).totalTax, 1e-9)
        assertEquals(686.0, e.value(tr[0], "net"), 1e-9)
    }

    @Test fun germanIncomeTax2026() {
        assertEquals(0.0, TaxEngine.deIncomeTax2026(12348.0), 0.0)
        assertEquals(4217.0, TaxEngine.deIncomeTax2026(30000.0), 0.0)
        assertEquals(30864.0, TaxEngine.deIncomeTax2026(100000.0), 0.0)
        assertEquals(115529.0, TaxEngine.deIncomeTax2026(300000.0), 0.0)
    }

    @Test fun streakSkipsWeekends() {
        assertEquals(LocalDate.of(2026, 12, 7), TaxEngine.nextTradingDay(LocalDate.of(2026, 12, 4)))
        val tr = listOf(t("a", "2026-12-04", "gain", 10.0, "GB"), t("b", "2026-12-07", "gain", 10.0, "GB"))
        assertEquals(2, TaxEngine(tr, AppSettings(country = "GB"), today).streaks(2026, "gross").bestDayStreak)
    }

    @Test fun unitedKingdom() {
        val tr = listOf(t("a", "2026-02-01", "gain", 10000.0, "GB"), t("b", "2026-03-01", "loss", 2000.0, "GB"))
        val c = TaxEngine(tr, AppSettings(country = "GB", ukBand = 24.0, ukAEA = 3000.0), today).calcYear(2026)
        assertEquals(6800.0, c.net, 1e-4)
        assertEquals(1200.0, c.totalTax, 1e-4)
        assertEquals(5000.0, c.taxable, 1e-4)
    }

    @Test fun csvNumbers() {
        assertEquals(1234.56, CsvImport.parseNum("1.234,56 €"), eps)
        assertEquals(1234.56, CsvImport.parseNum("$1,234.56"), eps)
        assertEquals(-12.5, CsvImport.parseNum("-12,5"), eps)
        assertEquals(99.0, CsvImport.parseNum("99"), eps)
    }

    @Test fun csvImportAppFormat() {
        val csv = """
            "Date","Description","Category","Country","Emotion","Broker","Tags","Notes","Before tax","After tax (losses incl. refund)"
            "2026-05-02","Apple","Stock gain","DE","","","","","130.5","100"
            "2026-05-03","Meta","Stock loss","DE","","","","","50","40"
            "2026-05-04","Refund","Tax refund","DE","","","","","","12"
        """.trimIndent()
        val res = CsvImport(TaxEngine(emptyList(), AppSettings(country = "DE"), today), 0).run(csv)
        assertEquals(3, res.trades.size)
        assertEquals(100.0, res.trades[0].amount, eps)   // DE gain: after tax
        assertEquals(50.0, res.trades[1].amount, eps)    // DE loss: before tax
        assertEquals("taxRefund", res.trades[2].kind)
        assertEquals(12.0, res.trades[2].amount, eps)
    }

    @Test fun csvTradeRepublicFifo() {
        val csv = """
            datetime,date,account_type,category,type,asset_class,name,symbol,shares,price,amount,fee,tax,currency,description,transaction_id
            2026-01-02T10:00:00Z,2026-01-02,DEFAULT,TRADING,BUY,STOCK,Acme,ACM,10,10,-100,-1,,EUR,,1
            2026-02-02T10:00:00Z,2026-02-02,DEFAULT,TRADING,SELL,STOCK,Acme,ACM,10,15,150,-1,,EUR,,2
        """.trimIndent()
        val e = TaxEngine(emptyList(), AppSettings(country = "US"), today)
        val res = CsvImport(e, 0).run(csv)
        assertEquals(1, res.trades.size)
        assertEquals("shortGain", res.trades[0].kind)
        assertEquals(48.0, res.trades[0].amount, eps) // 150-1 proceeds − 101 cost
    }

    @Test fun backupRoundTrip() {
        val data = AppData(deTrades, emptyList(), emptyList(), deSettings)
        val json = Backup.export(data)
        val back = Backup.parse(json, AppSettings())
        assertEquals(deTrades.size, back.trades.size)
        assertEquals(deTrades.map { it.id }, back.trades.map { it.id })
        assertEquals(9.0, back.settings.church, eps)
        assertEquals(300.0, back.settings.startStock, eps)
        val e1 = TaxEngine(deTrades, deSettings, today).calcYear(2026)
        val e2 = TaxEngine(back.trades, back.settings, today).calcYear(2026)
        assertEquals(e1.net, e2.net, eps)
        assertEquals(e1.totalTax, e2.totalTax, eps)
    }

    @Test fun legacyWebStateImports() {
        // The old web app's localStorage format (settings may hold extra keys and odd values).
        val json = """{"txns":[{"id":"x1","date":"2026-01-05","desc":"A","kind":"stockGain","amount":"100.5","emotion":"calm","tags":["swing"]}],
            "positions":[{"id":"p","name":"SAP","shares":3,"avgCost":120}],
            "settings":{"country":"DE","theme":"auto-time","church":"8","scrollY":120,"formDraft":null}}"""
        val d = Backup.parse(json, AppSettings())
        assertEquals(1, d.trades.size)
        assertEquals(100.5, d.trades[0].amount, eps)
        assertEquals("swing", d.trades[0].tags)
        assertEquals("system", d.settings.theme)
        assertEquals(8.0, d.settings.church, eps)
        assertNotNull(d.positions.firstOrNull())
    }
}
