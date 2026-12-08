package com.tradetracker.app.ui

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.domain.r2
import com.tradetracker.app.domain.yearOf
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Yearly tax report → Android print dialog, where "Save as PDF" makes the PDF. */
object Report {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun html(e: TaxEngine, year: Int): String {
        val c = e.calcYear(year)
        val m = e.fmt::money
        val p = e.fmt.info
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'><title>Tax report $year</title><style>")
        sb.append("body{font-family:sans-serif;margin:24px;color:#111}h1{font-size:20px;margin:0 0 4px}h2{font-size:15px;margin:22px 0 8px}")
        sb.append("table{width:100%;border-collapse:collapse;font-size:12px}td,th{border:1px solid #ccc;padding:6px;text-align:left}th{background:#f2f2f5}")
        sb.append("td.n{text-align:right;white-space:nowrap}.muted{color:#666;font-size:11px}</style></head><body>")
        sb.append("<h1>${p.flag} ${esc(p.name)} Trade Tracker — $year</h1>")
        sb.append("<p class='muted'>Generated ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))} · Estimates only</p>")
        sb.append("<h2>Summary</h2><table>")
        fun row(a: String, b: String) = sb.append("<tr><td>${esc(a)}</td><td class='n'>${esc(b)}</td></tr>")
        row("Net (after tax est.)", m(c.net))
        row("Gross P/L", m(c.grossPL))
        row("Gains before tax", m(c.grossGains))
        row("Losses booked", m(c.grossLosses))
        row("Tax estimate", m(c.totalTax))
        row("Allowance used", m(c.allowanceUsed))
        if (e.country == "DE" || e.country == "IN") {
            row(if (e.country == "DE") "Aktienverlusttopf (carry)" else "STCL carryforward", m(c.stockCarry))
            row(if (e.country == "DE") "Sonstiger Verlusttopf (carry)" else "LTCL carryforward", m(c.otherCarry))
        }
        sb.append("</table><h2>Tax estimate</h2><table>")
        c.lines.forEach { (a, b) -> row(a, b) }
        sb.append("</table>")
        val list = e.trades.filter { yearOf(it.date) == year && e.txnCountry(it) == e.country }.sortedBy { it.date }
        sb.append("<h2>Transactions (${list.size})</h2><table><tr><th>Date</th><th>Description</th><th>Category</th><th>Broker</th><th>Before tax</th><th>After tax</th></tr>")
        list.forEach { x ->
            val before = if (x.kind == "taxRefund") "" else r2(e.value(x, "gross")).toString()
            val after = if (x.kind == "taxRefund") r2(x.amount).toString() else r2(e.value(x, "net")).toString()
            sb.append("<tr><td>${x.date}</td><td>${esc(x.desc)}</td><td>${esc(Catalog.label(x.kind, e.country))}</td><td>${esc(x.broker)}</td><td class='n'>$before</td><td class='n'>$after</td></tr>")
        }
        sb.append("</table><p class='muted' style='margin-top:24px'>Not tax advice. Your bank statements and tax return control.</p></body></html>")
        return sb.toString()
    }

    private var printView: WebView? = null

    fun print(context: Context, html: String, jobName: String) {
        val web = WebView(context)
        printView = web
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(jobName, view.createPrintDocumentAdapter(jobName),
                    PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
            }
        }
        web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
}
