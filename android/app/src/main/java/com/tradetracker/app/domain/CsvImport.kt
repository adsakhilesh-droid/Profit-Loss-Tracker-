package com.tradetracker.app.domain

import com.tradetracker.app.data.Trade
import com.tradetracker.app.data.newId
import kotlin.math.abs
import kotlin.math.min

data class ImportResult(val trades: List<Trade>, val skipped: Int, val message: String)

/** Multi-broker CSV import (generic broker exports, this app's own export, Trade Republic with FIFO). */
class CsvImport(private val e: TaxEngine, private val startSeq: Long) {
    private val country = e.country
    private var seq = startSeq
    private val out = ArrayList<Trade>()
    private val existing = HashSet<String>().apply {
        e.trades.forEach { add(key(it.date, it.kind, it.desc, it.amount)) }
    }

    private fun key(date: String, kind: String, desc: String, amount: Double) = "$date|$kind|$desc|${r2(amount)}"

    private fun push(date: String, desc: String, kind: String, amount: Double, ctry: String, broker: String = ""): Boolean {
        val k = key(date, kind, desc, amount)
        if (!existing.add(k)) return false
        out += Trade(newId() + out.size, ++seq, date, desc, kind, r2(amount), ctry, broker = broker)
        return true
    }

    fun run(raw: String): ImportResult {
        val text = raw.removePrefix("﻿")
        val rawLines = text.split(Regex("\\r?\\n"))
        var startIdx = 0
        val headerRe = listOf(
            Regex("date[,;\\t].*(description|type|amount|symbol|isin|category|pnl|proceeds|quantity)"),
            Regex("(description|type|symbol)[,;\\t].*date"),
            Regex("^\"?trades\"?[,;]"),
            Regex("datadiscriminator"),
            Regex("datetime.*account_type.*category.*type"),
            Regex("^\"?action\"?,.*no\\. of shares"),
        )
        for (i in 0 until min(rawLines.size, 40)) {
            val low = rawLines[i].lowercase()
            if (headerRe.any { it.containsMatchIn(low) }) { startIdx = i; break }
        }
        val lines = rawLines.drop(startIdx).filter { it.isNotBlank() }
        if (lines.size < 2) return ImportResult(emptyList(), 0, "CSV has no data rows.")
        val delim = detectDelim(lines[0])
        val header = parseLine(lines[0], delim).map { it.trim().lowercase().replace(Regex("\\s+"), " ") }

        val broker = detectBroker(header)
        if (broker != null) {
            unmatched = 0
            val skipped = when (broker) {
                TR -> importTradeRepublic(lines, delim, header)
                SCALABLE -> importScalable(lines, delim, header)
                T212 -> importTrading212(lines, delim, header)
                else -> importDegiro(lines, delim, header)
            }
            if (skipped != null) return ImportResult(out, skipped, brokerMessage(broker, skipped))
        }
        return importGeneric(lines, delim, header)
    }

    private fun importGeneric(lines: List<String>, delim: Char, header: List<String>): ImportResult {
        val joined = header.joinToString("|")
        val iDate = findCol(header, "date", "datum", "buchungstag", "valuta", "trade date", "settlement date", "datetime", "date/time", "trade_date", "booking date")
        val iDesc = findCol(header, "description", "desc", "beschreibung", "note", "title", "name", "bezeichnung", "asset", "security", "wertpapier")
        val iSymbol = findCol(header, "symbol", "ticker", "isin", "wkn", "instrument", "security id")
        val iKind = findCol(header, "transaction type", "booking type", "order type", "side", "action", "type", "typ", "kind", "transaktion", "category")
        val iAmt = findCol(header, "amount", "betrag", "value", "wert", "sum", "summe", "proceeds", "netto", "net amount", "cash amount")
        val iBefore = findCol(header, "before tax", "vor steuer", "gross", "brutto")
        val iAfter = findCol(header, "after tax", "nach steuer", "net")
        val iPnl = findCol(header, "realized p/l", "realized pl", "realized pnl", "p/l", "pnl", "profit", "profit/loss", "gewinn", "gewinn/verlust", "realized gain", "capital gain", "ergebnis", "gain/loss", "g/v")
        val iTax = findCol(header, "tax", "taxes", "steuer", "steuern", "withholding", "quellensteuer")
        val iStatus = findCol(header, "status")
        val isAppExport = iKind >= 0 && (iBefore >= 0 || iAfter >= 0 || header.contains("before tax") || header.any { it.contains("after tax") })
        if (iDate < 0) return ImportResult(emptyList(), 0, "Could not find a Date column. Export a CSV with a date field.")

        val hint = when {
            Regex("trade\\s*republic|isin\\|shares\\|fees\\|taxes").containsMatchIn(joined) ||
                (header.contains("isin") && header.contains("type") && header.contains("value")) -> "Trade Republic-style"
            Regex("scalable|assettype|reference").containsMatchIn(joined) -> "Scalable-style"
            Regex("datadiscriminator|asset category|comm/fee|t\\. price").containsMatchIn(joined) -> "IBKR-style"
            isAppExport -> "this app"
            else -> ""
        }
        var skipped = 0
        val skipFirst = Regex("^(total|subtotal|header|notes|trades|dividends|forex|deposits)", RegexOption.IGNORE_CASE)
        val badStatus = Regex("cancel|reject|pending|expired|void")
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i] else ""

        for (li in 1 until lines.size) {
            val cols = parseLine(lines[li], delim)
            if (cols.all { it.isBlank() }) continue
            if (cols.isNotEmpty() && skipFirst.containsMatchIn(cols[0].trim())) { skipped++; continue }
            if (iStatus >= 0) {
                val st = col(cols, iStatus).lowercase()
                if (st.isNotEmpty() && badStatus.containsMatchIn(st)) { skipped++; continue }
            }
            val date = parseDate(col(cols, iDate))
            if (!DATE_RE.matches(date)) { skipped++; continue }
            var desc = if (iDesc >= 0) col(cols, iDesc).trim() else ""
            if (desc.isEmpty() && iSymbol >= 0) desc = col(cols, iSymbol).trim()
            if (desc.contains('|')) desc = desc.substringBefore('|').trim()
            var kind: String? = null
            var amount = Double.NaN
            val typeRaw = col(cols, iKind)
            if (isAppExport || (iKind >= 0 && normalizeKind(typeRaw) != null)) {
                kind = normalizeKind(typeRaw)
                if (kind != null) {
                    val deGain = kind == "stockGain" || kind == "otherGain"
                    val deLoss = kind == "stockLoss" || kind == "otherLoss"
                    val inAny = kind in setOf("stcg", "ltcg", "stcl", "ltcl")
                    fun first(vararg idx: Int): String { for (i in idx) if (i >= 0) return col(cols, i); return "" }
                    val raw = when {
                        kind == "taxRefund" -> first(iAfter, iAmt, iBefore)
                        deLoss -> first(iBefore, iAmt, iAfter)
                        deGain -> first(iAfter, iAmt, iBefore)
                        inAny -> first(iBefore, iAmt, iAfter)
                        else -> first(iAmt, iPnl, iAfter, iBefore)
                    }
                    amount = parseNum(raw)
                }
            }
            if (kind == null) {
                val mapped = mapBrokerType(typeRaw, desc)
                if (mapped.skip) { skipped++; continue }
                if (mapped.kind == "taxRefund") {
                    kind = "taxRefund"
                    amount = abs(parseNum(if (iTax >= 0) col(cols, iTax) else col(cols, iAmt)))
                } else if (iPnl >= 0) {
                    val pnl = parseNum(col(cols, iPnl))
                    if (pnl.isFinite() && pnl != 0.0) {
                        val isLoss = pnl < 0
                        val isStock = mapped.sell || mapped.stock != false
                        kind = if (mapped.forceOther) kindFromSign(isLoss, false) else kindFromSign(isLoss, isStock)
                        amount = abs(pnl)
                    }
                } else if (mapped.kind != null) {
                    kind = mapped.kind
                    amount = abs(parseNum(if (iAmt >= 0) col(cols, iAmt) else col(cols, iBefore)))
                } else if (mapped.sell && iAmt >= 0) {
                    skipped++; continue
                }
            }
            if (kind == null && iAmt >= 0) {
                val mapped = mapBrokerType("", desc)
                if (mapped.kind != null) { kind = mapped.kind; amount = abs(parseNum(col(cols, iAmt))) }
            }
            if (kind == null) {
                val blob = "$typeRaw $desc".lowercase()
                if (Regex("dividend|dividende|ausschüttung|interest|zinsen|distribution").containsMatchIn(blob)) {
                    kind = kindFromSign(false, false)
                    amount = abs(parseNum(if (iAmt >= 0) col(cols, iAmt) else col(cols, iPnl)))
                } else if (Regex("tax\\s*refund|steuer.*(rück|erstatt)").containsMatchIn(blob)) {
                    kind = "taxRefund"
                    amount = abs(parseNum(if (iTax >= 0) col(cols, iTax) else col(cols, iAmt)))
                }
            }
            if (kind == null || !amount.isFinite() || amount == 0.0) { skipped++; continue }
            amount = abs(amount)
            val ctry = when (kind) {
                "stcg", "ltcg", "stcl", "ltcl" -> "IN"
                "shortGain", "longGain", "shortLoss", "longLoss" -> "US"
                "stockGain", "stockLoss", "otherGain", "otherLoss" -> "DE"
                else -> country
            }
            if (!push(date, desc, kind, amount, ctry)) skipped++
        }
        val msg = if (out.isEmpty()) {
            if (skipped > 0) "No new taxable rows imported ($skipped skipped). Broker buy/sell rows need a Realized P/L column, or use this app's category format." else "No rows imported."
        } else "${out.size} transaction${if (out.size == 1) "" else "s"} imported${if (hint.isNotEmpty()) " ($hint)" else ""}${if (skipped > 0) " · $skipped skipped" else ""}."
        return ImportResult(out, skipped, msg)
    }

    private fun isTradeRepublic(h: List<String>) =
        "transaction_id" in h && "asset_class" in h && "datetime" in h && ("type" in h || "category" in h) && "amount" in h

    private fun detectBroker(h: List<String>): String? = when {
        isTradeRepublic(h) -> TR
        "reference" in h && "assettype" in h && "isin" in h && "shares" in h && "amount" in h -> SCALABLE
        "action" in h && h.any { it.startsWith("no. of shares") } -> T212
        "isin" in h && h.any { it == "order id" || it == "order-id" || it == "orderid" } &&
            h.any { it in setOf("quantity", "anzahl", "aantal", "quantità", "cantidad", "quantité", "número") } -> DEGIRO
        else -> null
    }

    private var unmatched = 0

    private fun brokerMessage(broker: String, skipped: Int): String {
        val n = out.size
        val base = if (n == 0) "No new results found in this $broker file." else "$n result${if (n == 1) "" else "s"} imported from $broker."
        val notes = ArrayList<String>()
        if (unmatched > 0) notes += "$unmatched sell${if (unmatched == 1) "" else "s"} had no matching buy. Import your full history so the profit is right"
        if (skipped > 0) notes += "$skipped row${if (skipped == 1) "" else "s"} skipped"
        return if (notes.isEmpty()) base else "$base ${notes.joinToString(". ")}."
    }

    private val incomeKind get() = when (country) { "DE" -> "otherGain"; "IN" -> "stcg"; "US" -> "shortGain"; else -> "gain" }

    private fun resultKind(isLoss: Boolean, share: Boolean): String = when (country) {
        "DE" -> if (share) (if (isLoss) "stockLoss" else "stockGain") else (if (isLoss) "otherLoss" else "otherGain")
        "IN" -> if (isLoss) "stcl" else "stcg"
        "US" -> if (isLoss) "shortLoss" else "shortGain"
        else -> if (isLoss) "loss" else "gain"
    }

    /** Books FIFO results. German gains are stored after tax, losses before tax (the app's ledger model). */
    private fun emitRealised(fills: List<Fill>, broker: String): Int {
        val res = Fifo.realise(fills)
        unmatched += res.unmatchedSells
        val r = e.taxRates()
        var skipped = 0
        for (x in res.realised) {
            // When the broker states the tax it withheld (Trade Republic), German results use that
            // real tax, so the app's total matches the cash actually received. Refunds of that tax
            // arrive as their own "Tax refund" rows. Otherwise gains are estimated at the full rate.
            val known = country == "DE" && x.tax != null
            val v = if (known) x.pnl - x.tax!! else x.pnl
            if (abs(v) < 0.005) continue
            val isLoss = v < 0
            val amount = if (country == "DE" && !known && !isLoss) r2(abs(v) * (1 - r.total)) else r2(abs(v))
            if (!push(x.date, "${x.name} · realized", resultKind(isLoss, x.share), amount, country, broker)) skipped++
        }
        return skipped
    }

    /** [tax] is the tax withheld (negative, as brokers write it). German entries are stored after tax. */
    private fun income(date: String, desc: String, amount: Double, broker: String, tax: Double = Double.NaN): Boolean {
        if (!amount.isFinite() || abs(amount) < 0.005) return false
        val v = if (country == "DE" && tax.isFinite()) abs(amount) - abs(tax) else abs(amount)
        if (v < 0.005) return false
        return push(date, desc, incomeKind, r2(v), country, broker)
    }

    /** File order index that runs forwards in time, even when the broker lists newest rows first. */
    private fun orderOf(dates: List<String>): (Int) -> Int {
        val valid = dates.filter { DATE_RE.matches(it) }
        val desc = valid.size > 1 && valid.first() > valid.last()
        return { li -> if (desc) -li else li }
    }

    /**
     * Trade Republic transaction export (app/web, "Transaktionsexport"). Decimal point, comma or
     * semicolon separated. BUY/SELL rows carry gross amount plus a separate fee; partial fills are
     * separate rows; splits and bond maturities are booked as CORPORATE_ACTION / CASH rows.
     * Returns skipped count, or null when required columns are missing.
     */
    private fun importTradeRepublic(lines: List<String>, delim: Char, header: List<String>): Int? {
        val iDate = findCol(header, "date"); val iType = findCol(header, "type"); val iName = findCol(header, "name")
        val iSym = findCol(header, "symbol"); val iShares = findCol(header, "shares"); val iPrice = findCol(header, "price")
        val iAmt = findCol(header, "amount"); val iFee = findCol(header, "fee"); val iTax = findCol(header, "tax")
        val iDesc = findCol(header, "description"); val iAsset = findCol(header, "asset_class")
        val iStamp = header.indexOf("datetime")
        if (iDate < 0 || iType < 0 || iAmt < 0) return null
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i] else ""
        fun num(cols: List<String>, i: Int) = parseDec(col(cols, i), false)
        val rows = (1 until lines.size).map { parseLine(lines[it], delim) }
        val dates = rows.map { parseDate(col(it, iDate)) }
        val order = orderOf(dates)
        var skipped = 0
        val fills = ArrayList<Fill>()
        for ((ri, cols) in rows.withIndex()) {
            if (cols.all { it.isBlank() }) continue
            val date = dates[ri]
            if (!DATE_RE.matches(date)) { skipped++; continue }
            val typ = col(cols, iType).trim().uppercase()
            val name = col(cols, iName).trim()
            val sym = col(cols, iSym).trim().ifEmpty { name }
            val desc = col(cols, iDesc).trim().ifEmpty { name }
            val asset = col(cols, iAsset).trim().uppercase()
            val share = asset == "STOCK"
            val amount = num(cols, iAmt)
            val tax = num(cols, iTax)
            val stamp = col(cols, iStamp)
            when (typ) {
                "BUY", "SELL" -> {
                    if (sym.isEmpty()) { skipped++; continue }
                    val shares = abs(num(cols, iShares).orZero())
                    if (shares <= 0) { skipped++; continue }
                    val buy = typ == "BUY"
                    // Tax column: negative = withheld, positive = credited back on the trade
                    val paid = if (tax.isFinite()) -tax else 0.0
                    var cash = Fifo.cashWithFee(amount.orZero(), shares, num(cols, iPrice).orZero(), num(cols, iFee).orZero(), buy)
                    // Tax on a buy (e.g. French or Italian transaction tax) is part of the cost
                    if (buy) cash += paid
                    fills += Fill(date, stamp, if (buy) Side.BUY else Side.SELL, sym, name.ifEmpty { sym }, shares, cash, share, order(ri),
                        tax = if (buy) null else paid)
                }
                // Bond or certificate paid back at maturity: a sale at the paid amount
                "FINAL_MATURITY", "TILG", "EARLY_REDEMPTION", "LIQUIDATION_PROCEEDS" -> {
                    val shares = abs(num(cols, iShares).orZero())
                    if (sym.isEmpty() || shares <= 0 || !(amount.isFinite())) { skipped++; continue }
                    fills += Fill(date, stamp, Side.SELL, sym, name.ifEmpty { sym }, shares, abs(amount), share, order(ri))
                }
                "SPLIT" -> {
                    val delta = num(cols, iShares)
                    if (sym.isEmpty() || !delta.isFinite()) { skipped++; continue }
                    fills += Fill(date, stamp, Side.SPLIT, sym, name, delta, 0.0, share, order(ri))
                }
                "DIVIDEND", "DISTRIBUTION", "DIVIDEND_EQUIVALENT_PAYMENT" ->
                    if (!income(date, if (name.isNotEmpty()) "Dividend · $name" else desc, amount, TR, tax.orZero())) skipped++
                "INTEREST_PAYMENT" ->
                    if (!income(date, if (asset == "BOND" && name.isNotEmpty()) "Interest · $name" else "Interest", amount, TR, tax.orZero())) skipped++
                "TAX_OPTIMIZATION" -> {
                    val refund = if (tax.isFinite() && tax > 0) tax else if (amount.isFinite() && amount > 0) amount else 0.0
                    if (refund <= 0 || !push(date, "Tax optimisation / refund", "taxRefund", r2(refund), country, TR)) skipped++
                }
                "STOCKPERK" -> if (!(amount.isFinite() && amount > 0) || !income(date, name.ifEmpty { "Stock perk" }, amount, TR)) skipped++
                else -> continue
            }
        }
        return skipped + emitRealised(fills, TR)
    }

    /**
     * Scalable Capital CSV (Transactions > Export): semicolon separated, decimal comma, yyyy-MM-dd.
     * Columns date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency.
     */
    private fun importScalable(lines: List<String>, delim: Char, header: List<String>): Int? {
        val iDate = findCol(header, "date"); val iTime = header.indexOf("time"); val iStatus = header.indexOf("status")
        val iDesc = findCol(header, "description"); val iAsset = header.indexOf("assettype"); val iType = header.indexOf("type")
        val iIsin = header.indexOf("isin"); val iShares = header.indexOf("shares"); val iPrice = header.indexOf("price")
        val iAmt = header.indexOf("amount"); val iFee = header.indexOf("fee"); val iTax = header.indexOf("tax")
        if (iDate < 0 || iType < 0 || iAmt < 0) return null
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i].trim() else ""
        // Scalable writes German-style numbers (1.234,56) in its semicolon export
        fun num(cols: List<String>, i: Int) = parseDec(col(cols, i), delim == ';')
        val rows = (1 until lines.size).map { parseLine(lines[it], delim) }
        val dates = rows.map { parseDate(col(it, iDate)) }
        val order = orderOf(dates)
        var skipped = 0
        val fills = ArrayList<Fill>()
        for ((ri, cols) in rows.withIndex()) {
            if (cols.all { it.isBlank() }) continue
            val date = dates[ri]
            if (!DATE_RE.matches(date)) { skipped++; continue }
            val status = col(cols, iStatus).lowercase()
            if (Regex("cancel|reject|pending|storn|abgelehnt").containsMatchIn(status)) { skipped++; continue }
            val typ = col(cols, iType).lowercase()
            val name = col(cols, iDesc)
            val isin = col(cols, iIsin).ifEmpty { name }
            val crypto = col(cols, iAsset).lowercase().contains("crypto")
            val amount = num(cols, iAmt)
            val stamp = col(cols, iTime)
            when {
                typ == "buy" || typ == "savings plan" || typ == "sparplan" || typ == "kauf" || typ == "sell" || typ == "verkauf" -> {
                    val buy = !(typ == "sell" || typ == "verkauf")
                    val shares = abs(num(cols, iShares).orZero())
                    if (shares <= 0 || isin.isEmpty()) { skipped++; continue }
                    val cash = Fifo.cashWithFee(amount.orZero(), shares, num(cols, iPrice).orZero(), num(cols, iFee).orZero(), buy)
                    fills += Fill(date, stamp, if (buy) Side.BUY else Side.SELL, isin, name.ifEmpty { isin }, shares, cash,
                        !crypto && Fifo.looksLikeShare(name), order(ri))
                }
                typ.startsWith("distribution") || typ.startsWith("dividend") || typ == "ausschüttung" ->
                    if (!income(date, "Dividend · ${name.ifEmpty { isin }}", amount, SCALABLE)) skipped++
                typ.startsWith("interest") || typ == "zinsen" -> if (!income(date, "Interest", amount, SCALABLE)) skipped++
                typ == "taxes" || typ == "steuern" -> {
                    // Positive tax rows are refunds (e.g. loss offset); paid taxes are already in the after-tax results
                    if (amount.isFinite() && amount > 0) { if (!push(date, "Tax refund", "taxRefund", r2(amount), country, SCALABLE)) skipped++ }
                }
                else -> continue
            }
        }
        return skipped + emitRealised(fills, SCALABLE)
    }

    /**
     * Trading 212 history CSV (Menu > History > Export). Columns change with the date range and some
     * carry the account currency in brackets, e.g. "Total (EUR)". "Total" is in account currency and
     * already includes FX and stamp-duty fees, so it is used for FIFO (Trading 212's own "Result" uses
     * average cost, which German tax law doesn't allow). Splits come as "Stock split close/open" pairs.
     */
    private fun importTrading212(lines: List<String>, delim: Char, header: List<String>): Int? {
        val iAction = header.indexOf("action"); val iTime = header.indexOf("time")
        val iIsin = header.indexOf("isin"); val iTicker = header.indexOf("ticker"); val iName = header.indexOf("name")
        val iShares = header.indexOfFirst { it.startsWith("no. of shares") }
        val iTotal = header.indexOfFirst { it == "total" || it.startsWith("total (") }
        val iResult = header.indexOfFirst { it == "result" || it.startsWith("result (") }
        if (iAction < 0 || iTime < 0) return null
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i].trim() else ""
        fun num(cols: List<String>, i: Int) = parseDec(col(cols, i), false)
        val rows = (1 until lines.size).map { parseLine(lines[it], delim) }
        val dates = rows.map { parseDate(col(it, iTime)) }
        val order = orderOf(dates)
        var skipped = 0
        val fills = ArrayList<Fill>()
        val splitHalf = HashMap<String, Pair<String, Double>>()   // key -> (open|close, shares)
        for ((ri, cols) in rows.withIndex()) {
            if (cols.all { it.isBlank() }) continue
            val date = dates[ri]
            if (!DATE_RE.matches(date)) { skipped++; continue }
            val act = col(cols, iAction).lowercase()
            val name = col(cols, iName)
            val key = col(cols, iIsin).ifEmpty { col(cols, iTicker) }.ifEmpty { name }
            val total = num(cols, iTotal)
            val stamp = col(cols, iTime)
            when {
                act.contains("split") -> {
                    val sh = abs(num(cols, iShares).orZero())
                    val side = if (act.contains("open")) "open" else "close"
                    val other = splitHalf.remove(key)
                    if (other == null || other.first == side) { splitHalf[key] = side to sh; continue }
                    val (oldSh, newSh) = if (side == "open") other.second to sh else sh to other.second
                    if (oldSh > 0 && newSh > 0) fills += Fill(date, stamp, Side.SPLIT, key, name, 0.0, 0.0, true, order(ri), ratio = newSh / oldSh)
                }
                act.endsWith("buy") || act.endsWith("sell") -> {
                    val buy = act.endsWith("buy")
                    val shares = abs(num(cols, iShares).orZero())
                    if (shares <= 0 || key.isEmpty()) { skipped++; continue }
                    if (iTotal < 0) {
                        // Old exports without Total: fall back to the broker's own result on sells
                        if (!buy) {
                            val res = num(cols, iResult)
                            if (res.isFinite() && abs(res) >= 0.005) {
                                val isLoss = res < 0
                                val amt = if (country == "DE" && !isLoss) r2(abs(res) * (1 - e.taxRates().total)) else r2(abs(res))
                                if (!push(date, "${name.ifEmpty { key }} · realized", resultKind(isLoss, Fifo.looksLikeShare(name)), amt, country, T212)) skipped++
                            } else skipped++
                        }
                        continue
                    }
                    if (!total.isFinite()) { skipped++; continue }
                    fills += Fill(date, stamp, if (buy) Side.BUY else Side.SELL, key, name.ifEmpty { key }, shares, abs(total),
                        Fifo.looksLikeShare(name), order(ri))
                }
                act.startsWith("dividend") -> if (!income(date, "Dividend · ${name.ifEmpty { key }}", total, T212)) skipped++
                act.contains("interest") -> if (!income(date, "Interest", total, T212)) skipped++
                else -> continue
            }
        }
        return skipped + emitRealised(fills, T212)
    }

    /**
     * DEGIRO Transactions.csv (Inbox > Transactions > Export). Comma separated, day-first dates
     * (dd-MM-yyyy), decimal comma in quotes, currency columns without a header, newest rows first.
     * Quantity is negative for sells; "Total" is in the account currency and already includes fees.
     * Dividends are not in this file (they're in Account.csv).
     */
    private fun importDegiro(lines: List<String>, delim: Char, header: List<String>): Int? {
        val iDate = header.indexOfFirst { it in setOf("date", "datum", "data", "fecha") }
        val iTime = header.indexOfFirst { it in setOf("time", "uhrzeit", "tijd", "ora", "hora", "heure") }
        val iProduct = header.indexOfFirst { it in setOf("product", "produkt", "prodotto", "producto", "produit") }
        val iIsin = header.indexOf("isin")
        val iQty = header.indexOfFirst { it in setOf("quantity", "anzahl", "aantal", "quantità", "cantidad", "quantité", "número") }
        val iPrice = header.indexOfFirst { it in setOf("price", "kurs", "koers", "prezzo", "precio", "cours") }
        val iValue = header.indexOfFirst { it in setOf("value", "wert", "waarde", "valore", "valor", "valeur") }
        val iFee = header.indexOfFirst { it.contains("fee") || it.contains("kosten") || it.contains("commissioni") || it.contains("costes") || it.contains("frais") }
        val iTotal = header.indexOfFirst { it in setOf("total", "gesamt", "totaal", "totale") }
        if (iDate < 0 || iQty < 0 || (iTotal < 0 && iValue < 0)) return null
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i].trim() else ""
        fun num(cols: List<String>, i: Int) = parseNum(col(cols, i))
        val rows = (1 until lines.size).map { parseLine(lines[it], delim) }
        val dates = rows.map { parseDayFirst(col(it, iDate)) }
        val order = orderOf(dates)
        var skipped = 0
        val fills = ArrayList<Fill>()
        for ((ri, cols) in rows.withIndex()) {
            if (cols.all { it.isBlank() }) continue
            val date = dates[ri]
            if (!DATE_RE.matches(date)) { skipped++; continue }
            val qty = num(cols, iQty)
            if (!qty.isFinite() || qty == 0.0) { skipped++; continue }
            val name = col(cols, iProduct)
            val key = col(cols, iIsin).ifEmpty { name }
            val buy = qty > 0
            val total = num(cols, iTotal)
            val cash = if (total.isFinite() && total != 0.0) abs(total) else {
                val v = abs(num(cols, iValue).orZero()); val f = abs(num(cols, iFee).orZero())
                if (v == 0.0) abs(qty) * num(cols, iPrice).orZero() + (if (buy) f else -f) else if (buy) v + f else maxOf(0.0, v - f)
            }
            fills += Fill(date, col(cols, iTime), if (buy) Side.BUY else Side.SELL, key, name.ifEmpty { key }, abs(qty), cash,
                Fifo.looksLikeShare(name), order(ri))
        }
        return skipped + emitRealised(fills, DEGIRO)
    }

    private data class Mapped(val kind: String? = null, val stock: Boolean? = null, val skip: Boolean = false,
                              val sell: Boolean = false, val forceOther: Boolean = false)

    private fun kindFromSign(isLoss: Boolean, isStock: Boolean): String = when (country) {
        "DE" -> if (isLoss) (if (isStock) "stockLoss" else "otherLoss") else (if (isStock) "stockGain" else "otherGain")
        "IN" -> if (isLoss) (if (isStock) "stcl" else "ltcl") else (if (isStock) "stcg" else "ltcg")
        "US" -> if (isLoss) (if (isStock) "shortLoss" else "longLoss") else (if (isStock) "shortGain" else "longGain")
        else -> if (isLoss) "loss" else "gain"
    }

    private fun mapBrokerType(typeRaw: String, descRaw: String): Mapped {
        val t = typeRaw.trim().lowercase()
        val d = descRaw.trim().lowercase()
        val blob = "$t $d"
        fun has(re: String) = Regex(re).containsMatchIn(blob)
        val stock = has("aktie|stock|equity|share")
        if (has("tax\\s*refund|steuer.*(rück|erstatt)|erstattung|withholding.*refund|quellensteuer.*erstatt")) return Mapped("taxRefund", false)
        if (has("dividend|dividende|ausschüttung|distribution|zinsen|interest|coupon|ertrag") && !has("verkauf|sell|sale"))
            return Mapped(kindFromSign(false, false), false, forceOther = true)
        if (has("verlust|loss|verlusttopf") && !has("gewinn|gain|profit")) return Mapped(kindFromSign(true, stock), stock)
        if (has("gewinn|gain|profit|realized")) return Mapped(kindFromSign(false, stock), stock)
        if (Regex("^(sell|sale|verkauf|veräuß|dispose|redemption)$").matches(t) || has("\\bsell\\b|\\bsale\\b|verkauf"))
            return Mapped(null, true, sell = true)
        if (Regex("^(buy|kauf|purchase|deposit|withdrawal|überweisung|sparplan|savings\\s*plan|fee|gebühr|transfer|corporate)").containsMatchIn(t))
            return Mapped(skip = true)
        return Mapped()
    }

    private fun parseDayFirst(raw: String): String {
        val s = raw.trim()
        Regex("^(\\d{1,2})[./\\-](\\d{1,2})[./\\-](\\d{4})").find(s)?.let {
            val (d, m, y) = it.destructured
            return "$y-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
        }
        return parseDate(s)
    }

    private fun parseDate(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(s)?.let { return "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" }
        fun yy(y: String) = if (y.length == 2) (if (y.toInt() > 50) "19" else "20") + y else y.padStart(4, '0')
        Regex("^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})").find(s)?.let {
            val (d, m, y) = it.destructured
            return "${yy(y)}-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
        }
        Regex("^(\\d{1,2})[/\\-](\\d{1,2})[/\\-](\\d{2,4})").find(s)?.let {
            val (a0, b0, y0) = it.destructured
            val a = a0.toInt(); val b = b0.toInt(); val y = yy(y0)
            fun iso(m: Int, d: Int) = "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
            if (a > 12) return iso(b, a)
            if (b > 12) return iso(a, b)
            return if (country != "US") iso(b, a) else iso(a, b)
        }
        Regex("^(\\d{4})(\\d{2})(\\d{2})$").find(s)?.let { return "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" }
        return ""
    }

    companion object {
        const val TR = "Trade Republic"
        const val SCALABLE = "Scalable Capital"
        const val T212 = "Trading 212"
        const val DEGIRO = "DEGIRO"

        private fun Double.orZero() = if (isFinite()) this else 0.0

        /** Parses a number whose decimal separator is known: comma (German style) or point. */
        fun parseDec(v: String, commaDecimal: Boolean): Double {
            var s = v.trim().replace(Regex("[\\s\"'€\$£]"), "")
            if (s.isEmpty()) return Double.NaN
            s = if (commaDecimal) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            return s.toDoubleOrNull() ?: parseNum(v)
        }

        private val DATE_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        fun parseLine(line: String, delim: Char): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var q = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (q) {
                    if (c == '"' && i + 1 < line.length && line[i + 1] == '"') { cur.append('"'); i++ }
                    else if (c == '"') q = false
                    else cur.append(c)
                } else {
                    if (c == '"') q = true
                    else if (c == delim) { out += cur.toString(); cur.setLength(0) }
                    else cur.append(c)
                }
                i++
            }
            out += cur.toString()
            return out
        }

        fun detectDelim(h: String): Char {
            val sc = h.count { it == ';' }; val cc = h.count { it == ',' }; val tc = h.count { it == '\t' }
            return if (tc > sc && tc > cc) '\t' else if (sc > cc) ';' else ','
        }

        fun findCol(header: List<String>, vararg names: String): Int {
            for (n in names) { val i = header.indexOf(n); if (i >= 0) return i }
            for (n in names) { val i = header.indexOfFirst { it.contains(n) }; if (i >= 0) return i }
            return -1
        }

        fun parseNum(v: String): Double {
            var s = v.trim()
            if (s.isEmpty()) return Double.NaN
            s = s.replace(Regex("\\s"), "").replace(Regex("€|eur|usd|\\$|£|₹|cny|jpy|gbp", RegexOption.IGNORE_CASE), "")
            s = when {
                Regex("^-?\\d{1,3}(\\.\\d{3})+(,\\d+)?$").matches(s) || Regex("^-?\\d+,\\d+$").matches(s) ->
                    s.replace(".", "").replace(',', '.')
                Regex("^-?\\d{1,3}(,\\d{3})+(\\.\\d+)?$").matches(s) -> s.replace(",", "")
                else -> s.replace(Regex("[^0-9.\\-]"), "")
            }
            return leadingDouble(s)
        }

        /** Like JavaScript parseFloat: reads the longest valid number at the start. */
        private fun leadingDouble(s: String): Double {
            val m = Regex("^-?(\\d+\\.?\\d*|\\.\\d+)").find(s) ?: return Double.NaN
            return m.value.toDoubleOrNull() ?: Double.NaN
        }

        private val KIND_MAP: Map<String, String> = buildMap {
            fun alias(k: String, vararg names: String) = names.forEach { n -> this[n] = k }
            alias("stockGain", "stock gain", "stockgain", "stock sale gain", "aktiengewinn", "aktienverkauf gewinn")
            alias("stockLoss", "stock loss", "stockloss", "stock sale loss", "aktienverlust", "aktienverkauf verlust")
            alias("otherGain", "other gain", "othergain", "other capital gain", "sonstiger gewinn", "dividend", "dividende", "interest", "zinsen", "distribution", "ausschüttung")
            alias("otherLoss", "other loss", "otherloss", "other capital loss", "sonstiger verlust")
            alias("taxRefund", "tax refund", "taxrefund", "refund", "steuerrückerstattung", "steuererstattung")
            alias("stcg", "stcg", "stcg (≤12 mo)", "stcg (<=12 mo)", "short-term capital gain", "short term capital gain")
            alias("ltcg", "ltcg", "ltcg (>12 mo)", "long-term capital gain", "long term capital gain")
            alias("stcl", "stcl", "stcl (short-term loss)", "short-term capital loss", "short term capital loss")
            alias("ltcl", "ltcl", "ltcl (long-term loss)", "long-term capital loss", "long term capital loss")
            alias("shortGain", "short gain", "st gain", "short-term gain", "short term gain", "st gain (≤1 yr)")
            alias("longGain", "long gain", "lt gain", "long-term gain", "long term gain", "lt gain (>1 yr)")
            alias("shortLoss", "short loss", "st loss", "short-term loss", "short term loss")
            alias("longLoss", "long loss", "lt loss", "long-term loss", "long term loss")
            alias("gain", "capital gain", "gain")
            alias("loss", "capital loss", "loss")
        }

        fun normalizeKind(raw: String): String? = KIND_MAP[raw.trim().lowercase()]
    }
}
