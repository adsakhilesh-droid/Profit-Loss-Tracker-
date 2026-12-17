package com.tradetracker.app.domain

import com.tradetracker.app.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Broker exports, written in each broker's real column layout with made-up trades. */
class BrokerImportTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val eps = 0.006

    private fun run(csv: String, country: String) =
        CsvImport(TaxEngine(emptyList(), AppSettings(country = country), today), 0).run(csv.trimIndent())

    private val trCsv = """
        datetime;date;account_type;category;type;asset_class;name;symbol;shares;price;amount;fee;tax;currency;original_amount;original_currency;fx_rate;description;transaction_id;value_date;counterparty_name;counterparty_iban;payment_reference
        2026-01-02T00:00:00.000000Z;2026-01-02;DEFAULT;TRADING;BUY;STOCK;Acme;US0000000001;5.0000000000;10.000000;-50.00;-1.00;;EUR;;;;BUY US0000000001;a1;2026-01-06;;;
        2026-01-02T00:00:00.000000Z;2026-01-02;DEFAULT;TRADING;BUY;STOCK;Acme;US0000000001;5.0000000000;10.000000;-50.00;;;EUR;;;;BUY US0000000001;a2;2026-01-06;;;
        2026-01-05T00:00:00.000000Z;2026-01-05;DEFAULT;TRADING;BUY;FUND;Core MSCI World USD (Acc);IE00B4L5Y983;1.0000000000;100.000000;-100.00;;;EUR;;;;BUY IE00B4L5Y983;a3;2026-01-07;;;
        2026-02-05T00:00:00.000000Z;2026-02-05;DEFAULT;TRADING;SELL;FUND;Core MSCI World USD (Acc);IE00B4L5Y983;-1.0000000000;90.000000;90.00;;;EUR;;;;SELL IE00B4L5Y983;a4;2026-02-07;;;
        2026-03-01T00:00:00.000000Z;2026-03-01;DEFAULT;CORPORATE_ACTION;SPLIT;STOCK;Acme;US0000000001;10.0000000000;;;;;;;;;SPLIT US0000000001;a5;2026-03-02;;;
        2026-04-01T00:00:00.000000Z;2026-04-01;DEFAULT;TRADING;SELL;STOCK;Acme;US0000000001;-20.0000000000;6.000000;120.00;-1.00;;EUR;;;;SELL US0000000001;a6;2026-04-03;;;
        2026-04-02T00:00:00.000000Z;2026-04-02;DEFAULT;CASH;DIVIDEND;STOCK;Acme;US0000000001;20.0000000000;;3.20;;0.80;EUR;;;;Cash Dividend;a7;2026-04-02;;;
        2026-04-03T00:00:00.000000Z;2026-04-03;DEFAULT;CASH;CARD_TRANSACTION;;;;;;-12.00;;;EUR;;;;Shop;a8;2026-04-03;;;
    """

    @Test fun tradeRepublicSplitPartialFillsAndFunds() {
        val res = run(trCsv, "US")
        val acme = res.trades.single { it.desc == "Acme · realized" }
        assertEquals("shortGain", acme.kind)
        assertEquals(18.0, acme.amount, eps)          // 119 net proceeds − 101 cost (both fills + fee), split kept cost
        val fund = res.trades.single { it.desc.startsWith("Core MSCI World") }
        assertEquals("shortLoss", fund.kind)
        assertEquals(10.0, fund.amount, eps)
        assertEquals(3.2, res.trades.single { it.desc == "Dividend · Acme" }.amount, eps)
        assertEquals(3, res.trades.size)
        assertTrue(res.trades.all { it.broker == "Trade Republic" })
    }

    @Test fun tradeRepublicGermanPots() {
        val e = TaxEngine(emptyList(), AppSettings(country = "DE"), today)
        val res = CsvImport(e, 0).run(trCsv.trimIndent())
        val acme = res.trades.single { it.desc == "Acme · realized" }
        assertEquals("stockGain", acme.kind)
        // Trade Republic withheld no tax on this sale (empty tax column), so the full gain is in hand
        assertEquals(18.0, acme.amount, eps)
        // ETF losses go to the general pot in Germany, not the share-loss pot
        assertEquals("otherLoss", res.trades.single { it.desc.startsWith("Core MSCI World") }.kind)
    }

    @Test fun tradeRepublicGermanUsesRealTax() {
        val csv = """
            "datetime","date","account_type","category","type","asset_class","name","symbol","shares","price","amount","fee","tax","currency","original_amount","original_currency","fx_rate","description","transaction_id","counterparty_name","counterparty_iban","payment_reference","mcc_code"
            "2026-01-02T10:00:00.000Z","2026-01-02","DEFAULT","TRADING","BUY","STOCK","Acme","FR0000000001","10.0000000000","10.0000000000","-100.00","-1.00","-0.30","EUR","","","","Buy trade","b1","","","",""
            "2026-01-03T10:00:00.000Z","2026-01-03","DEFAULT","TRADING","BUY","STOCK","Beta","US0000000002","10.0000000000","10.0000000000","-100.00","-1.00","","EUR","","","","Buy trade","b2","","","",""
            "2026-02-02T10:00:00.000Z","2026-02-02","DEFAULT","TRADING","SELL","STOCK","Acme","FR0000000001","-10.0000000000","20.0000000000","200.00","-1.00","-25.00","EUR","","","","Sell trade","s1","","","",""
            "2026-02-03T10:00:00.000Z","2026-02-03","DEFAULT","TRADING","SELL","STOCK","Beta","US0000000002","-10.0000000000","5.0000000000","50.00","-1.00","","EUR","","","","Sell trade","s2","","","",""
            "2026-02-10T00:00:00.000Z","2026-02-10","DEFAULT","CASH","TAX_OPTIMIZATION","","","","","","0.000000","","13.50","EUR","","","","Tax Optimisation","t1","","","",""
            "2026-03-01T00:00:00.000Z","2026-03-01","DEFAULT","CASH","DIVIDEND","STOCK","Acme","FR0000000001","10.0000000000","","10.000000","","-2.64","EUR","","","","Cash Dividend","d1","","","",""
            "2026-03-02T00:00:00.000Z","2026-03-02","DEFAULT","CASH","INTEREST_PAYMENT","","","","","","4.000000","","-1.06","EUR","","","","Interest payment","i1","","","",""
        """
        val e = TaxEngine(emptyList(), AppSettings(country = "DE"), today)
        val res = CsvImport(e, 0).run(csv.trimIndent())
        // 199 proceeds − 101.30 cost (fee and French transaction tax) − 25 tax withheld
        assertEquals(72.7, res.trades.single { it.desc == "Acme · realized" }.amount, eps)
        assertEquals(52.0, res.trades.single { it.desc == "Beta · realized" && it.kind == "stockLoss" }.amount, eps)
        assertEquals(13.5, res.trades.single { it.kind == "taxRefund" }.amount, eps)
        assertEquals(7.36, res.trades.single { it.desc == "Dividend · Acme" }.amount, eps)
        assertEquals(2.94, res.trades.single { it.desc == "Interest" }.amount, eps)
        // In hand = every cash movement except deposits, plus the cost of what is still held (nothing here)
        val net = TaxEngine(res.trades, AppSettings(country = "DE"), today).calcYear(2026).net
        assertEquals(72.7 - 52.0 + 13.5 + 7.36 + 2.94, net, eps)
    }

    @Test fun scalableCapital() {
        val res = run("""
            date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency
            2026-01-10;09:00:00;Executed;R1;Apple Inc.;Security;Buy;US0378331005;2;100,00;-200,00;-0,99;0,00;EUR
            2026-02-10;09:00:00;Executed;R2;Apple Inc.;Security;Sell;US0378331005;-2;150,00;300,00;-0,99;0,00;EUR
            2026-02-11;09:00:00;Cancelled;R3;Apple Inc.;Security;Sell;US0378331005;-2;150,00;300,00;-0,99;0,00;EUR
            2026-03-01;10:00:00;Executed;R4;iShares Core MSCI World;Security;Distribution;IE00B4L5Y983;;;12,34;0,00;0,00;EUR
            2026-03-02;10:00:00;Executed;R5;Deposit;Cash;Deposit;;;;1.000,00;0,00;0,00;EUR
        """, "US")
        assertEquals(98.02, res.trades.single { it.desc == "Apple Inc. · realized" }.amount, eps)
        assertEquals(12.34, res.trades.single { it.desc.startsWith("Dividend") }.amount, eps)
        assertEquals(2, res.trades.size)
    }

    @Test fun trading212TotalAndSplit() {
        val res = run("""
            Action,Time,ISIN,Ticker,Name,No. of shares,Price / share,Currency (Price / share),Exchange rate,Result (EUR),Total (EUR),Withholding tax,Currency (Withholding tax),ID
            Market buy,2026-01-05 10:00:00,US0000000002,ABC,ABC Corp,10,20.00,USD,1.10,,182.10,,,EOF1
            Stock split close,2026-02-01 06:00:00,US0000000002,ABC,ABC Corp,10,20.00,USD,1.10,,,,,
            Stock split open,2026-02-01 06:00:00,US0000000002,ABC,ABC Corp,40,5.00,USD,1.10,,,,,
            Limit sell,2026-03-05 10:00:00,US0000000002,ABC,ABC Corp,20,6.00,USD,1.10,99.00,108.90,,,EOF2
            Dividend (Ordinary),2026-03-10 12:00:00,US0000000002,ABC,ABC Corp,20,0.18,USD,1.10,,3.10,0.55,USD,
            Interest on cash,2026-03-31 00:00:00,,,,,,,,,0.50,,,
            Deposit,2026-01-01 00:00:00,,,,,,,,,1000.00,,,
        """, "US")
        // FIFO on Total (incl. FX fee): 108.90 − half of 182.10, not Trading 212's average-cost "Result"
        assertEquals(17.85, res.trades.single { it.desc == "ABC Corp · realized" }.amount, eps)
        assertEquals(3.10, res.trades.single { it.desc.startsWith("Dividend") }.amount, eps)
        assertEquals(0.50, res.trades.single { it.desc == "Interest" }.amount, eps)
        assertEquals(3, res.trades.size)
    }

    @Test fun degiroNewestFirstDayFirst() {
        val res = run("""
            Date,Time,Product,ISIN,Reference exchange,Venue,Quantity,Price,,Local value,,Value,,Exchange rate,Transaction and/or third party fees,,Total,,Order ID
            03-02-2026,15:00,VANGUARD FTSE ALL-WORLD UCITS ETF,IE00BK5BQT80,EAM,XAMS,-5,"95,0000",EUR,"475,00",EUR,"475,00",EUR,,"-1,00",EUR,"474,00",EUR,o2
            02-01-2026,10:00,VANGUARD FTSE ALL-WORLD UCITS ETF,IE00BK5BQT80,EAM,XAMS,5,"105,0000",EUR,"-525,00",EUR,"-525,00",EUR,,"-1,00",EUR,"-526,00",EUR,o1
            02-01-2026,11:00,SAP SE,DE0007164600,XET,XETR,3,"200,0000",EUR,"-600,00",EUR,"-600,00",EUR,,"-2,00",EUR,"-602,00",EUR,o3
            05-02-2026,09:00,SAP SE,DE0007164600,XET,XETR,-1,"220,0000",EUR,"220,00",EUR,"220,00",EUR,,"-2,00",EUR,"218,00",EUR,o4
        """, "DE")
        val etf = res.trades.single { it.desc.startsWith("VANGUARD") }
        assertEquals("2026-02-03", etf.date)
        assertEquals("otherLoss", etf.kind)
        assertEquals(52.0, etf.amount, eps)
        val sap = res.trades.single { it.desc.startsWith("SAP") }
        assertEquals("stockGain", sap.kind)     // 218 − 602/3 = 17.33 before tax
        assertEquals("2026-02-05", sap.date)
    }

    @Test fun sellWithoutBuyIsReported() {
        val res = run("""
            date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency
            2026-02-10;09:00:00;Executed;R2;Apple Inc.;Security;Sell;US0378331005;-2;150,00;300,00;0,00;0,00;EUR
        """, "US")
        assertEquals(0, res.trades.size)
        assertTrue(res.message.contains("no matching buy"))
    }

    @Test fun feeAlreadyInAmount() {
        // Amount 51 = 5 × 10 + 1 fee: don't add the fee twice
        assertEquals(51.0, Fifo.cashWithFee(-51.0, 5.0, 10.0, -1.0, true), 1e-9)
        assertEquals(51.0, Fifo.cashWithFee(-50.0, 5.0, 10.0, -1.0, true), 1e-9)
        assertEquals(49.0, Fifo.cashWithFee(50.0, 5.0, 10.0, 1.0, false), 1e-9)
    }
}
