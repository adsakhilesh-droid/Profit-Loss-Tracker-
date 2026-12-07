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

    private fun push(date: String, desc: String, kind: String, amount: Double, ctry: String): Boolean {
        val k = key(date, kind, desc, amount)
        if (!existing.add(k)) return false
        out += Trade(newId() + out.size, ++seq, date, desc, kind, r2(amount), ctry)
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
        )
        for (i in 0 until min(rawLines.size, 40)) {
            val low = rawLines[i].lowercase()
            if (headerRe.any { it.containsMatchIn(low) }) { startIdx = i; break }
        }
        val lines = rawLines.drop(startIdx).filter { it.isNotBlank() }
        if (lines.size < 2) return ImportResult(emptyList(), 0, "CSV has no data rows.")
        val delim = detectDelim(lines[0])
        val header = parseLine(lines[0], delim).map { it.trim().lowercase().replace(Regex("\\s+"), " ") }

        if (isTradeRepublic(header)) {
            val skipped = importTradeRepublic(lines, delim, header)
            if (skipped != null) {
                val msg = if (out.isEmpty()) {
                    if (skipped > 0) "No new taxable rows imported ($skipped skipped). Buys need matching sells to compute realized P/L." else "No rows imported."
                } else "${out.size} transaction${if (out.size == 1) "" else "s"} imported (Trade Republic FIFO)${if (skipped > 0) " · $skipped skipped" else ""}."
                return ImportResult(out, skipped, msg)
            }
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

    /** Returns skipped count, or null when required columns are missing. */
    private fun importTradeRepublic(lines: List<String>, delim: Char, header: List<String>): Int? {
        val iDate = findCol(header, "date"); val iType = findCol(header, "type"); val iName = findCol(header, "name")
        val iSym = findCol(header, "symbol"); val iShares = findCol(header, "shares"); val iPrice = findCol(header, "price")
        val iAmt = findCol(header, "amount"); val iFee = findCol(header, "fee"); val iTax = findCol(header, "tax")
        val iDesc = findCol(header, "description"); val iAsset = findCol(header, "asset_class")
        if (iDate < 0 || iType < 0 || iAmt < 0) return null
        fun col(cols: List<String>, i: Int) = if (i >= 0 && i < cols.size) cols[i] else ""
        var skipped = 0
        val incomeKind = when (country) { "DE" -> "otherGain"; "IN" -> "stcg"; else -> "gain" }
        // Pass 1: dividends, interest, tax optimisations
        for (li in 1 until lines.size) {
            val cols = parseLine(lines[li], delim)
            if (cols.all { it.isBlank() }) continue
            val date = parseDate(col(cols, iDate))
            if (!DATE_RE.matches(date)) { skipped++; continue }
            val typ = col(cols, iType).trim().uppercase()
            val name = col(cols, iName).trim()
            val desc = col(cols, iDesc).trim().ifEmpty { name }
            val amount = parseNum(col(cols, iAmt))
            val tax = parseNum(col(cols, iTax))
            var kind: String
            var amt: Double
            var d = desc
            when (typ) {
                "DIVIDEND" -> { kind = incomeKind; amt = abs(amount); d = if (name.isNotEmpty()) "Dividend · $name" else desc }
                "INTEREST_PAYMENT" -> { kind = incomeKind; amt = abs(amount); d = "Interest" }
                "TAX_OPTIMIZATION" -> {
                    val refund = if (tax.isFinite() && tax > 0) tax else if (amount.isFinite() && amount > 0) amount else 0.0
                    if (refund <= 0) { skipped++; continue }
                    kind = "taxRefund"; amt = r2(refund); d = "Tax optimisation / refund"
                }
                "STOCKPERK" -> {
                    if (!(amount.isFinite() && amount > 0)) { skipped++; continue }
                    kind = if (country == "DE") "otherGain" else "gain"; amt = abs(amount); d = name.ifEmpty { "Stock perk" }
                }
                else -> continue
            }
            if (!amt.isFinite() || amt == 0.0) { skipped++; continue }
            if (!push(date, d, kind, amt, country)) skipped++
        }
        // Pass 2: BUY/SELL, merge split fills, FIFO realized P/L
        data class Fill(val date: String, val typ: String, var name: String, val sym: String, var shares: Double,
                        val price: Double, var amount: Double, var fee: Double, val isStock: Boolean, var li: Int)
        val agg = LinkedHashMap<String, Fill>()
        for (li in 1 until lines.size) {
            val cols = parseLine(lines[li], delim)
            if (cols.all { it.isBlank() }) continue
            val date = parseDate(col(cols, iDate))
            if (!DATE_RE.matches(date)) continue
            val typ = col(cols, iType).trim().uppercase()
            if (typ != "BUY" && typ != "SELL") continue
            val name = col(cols, iName).trim()
            val sym = col(cols, iSym).trim().ifEmpty { name }
            if (sym.isEmpty()) { skipped++; continue }
            val shares = abs(parseNum(col(cols, iShares)).let { if (it.isFinite()) it else 0.0 })
            val price = parseNum(col(cols, iPrice))
            val amount = parseNum(col(cols, iAmt)).let { if (it.isFinite()) it else 0.0 }
            val fee = abs(parseNum(col(cols, iFee)).let { if (it.isFinite()) it else 0.0 })
            val asset = col(cols, iAsset).trim().uppercase()
            val isStock = asset in setOf("STOCK", "", "ETF", "FUND", "SECURITY")
            val px = if (price.isFinite()) Math.round(price * 10000) / 10000.0 else 0.0
            val k = "$date|$sym|$typ|$px"
            val cur = agg[k]
            if (cur == null) agg[k] = Fill(date, typ, name, sym, shares, px, amount, fee, isStock, li)
            else {
                cur.shares += shares; cur.amount += amount; cur.fee += fee
                if (li < cur.li) cur.li = li
                if (cur.name.isEmpty() && name.isNotEmpty()) cur.name = name
            }
        }
        val fills = agg.values.sortedWith(compareBy({ it.date }, { it.li }))
        class Lot(var shares: Double, var cost: Double)
        val lots = HashMap<String, ArrayDeque<Lot>>()
        val r = e.taxRates()
        for (tr in fills) {
            val q = lots.getOrPut(tr.sym) { ArrayDeque() }
            if (tr.typ == "BUY") {
                if (tr.shares <= 0) { skipped++; continue }
                val cash = abs(tr.amount).let { if (it == 0.0) tr.shares * tr.price else it }
                q.addLast(Lot(tr.shares, cash + tr.fee))
                continue
            }
            var remain = tr.shares
            if (remain <= 0) { skipped++; continue }
            val proceedsCash = abs(tr.amount).let { if (it == 0.0) tr.shares * tr.price else it }
            val netProceeds = maxOf(0.0, proceedsCash - tr.fee)
            var costBasis = 0.0; var matched = 0.0
            while (remain > 1e-10 && q.isNotEmpty()) {
                val lot = q.first()
                val take = min(remain, lot.shares)
                val frac = take / lot.shares
                costBasis += lot.cost * frac
                lot.shares -= take; lot.cost -= lot.cost * frac
                matched += take; remain -= take
                if (lot.shares <= 1e-10) q.removeFirst()
            }
            if (matched <= 1e-10) { skipped++; continue }
            val pnl = netProceeds * (matched / tr.shares) - costBasis
            if (abs(pnl) < 0.005) { skipped++; continue }
            val isLoss = pnl < 0
            val kind = when (country) {
                "DE" -> if (tr.isStock) (if (isLoss) "stockLoss" else "stockGain") else (if (isLoss) "otherLoss" else "otherGain")
                "IN" -> if (isLoss) "stcl" else "stcg"
                "US" -> if (isLoss) "shortLoss" else "shortGain"
                else -> if (isLoss) "loss" else "gain"
            }
            val amount = if (country == "DE" && !isLoss) r2(abs(pnl) * (1 - r.total)) else r2(abs(pnl))
            if (!push(tr.date, "${tr.name.ifEmpty { tr.sym }} · realized", kind, amount, country)) skipped++
        }
        return skipped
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
