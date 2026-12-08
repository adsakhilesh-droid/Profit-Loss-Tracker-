package com.tradetracker.app.domain

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class CountryInfo(
    val code: String,
    val flag: String,
    val name: String,
    val currency: String,
    val locale: String,
    val sub: String,
)

object Catalog {
    /** Top 7 economies, each with its own tax model. */
    val COUNTRIES: Map<String, CountryInfo> = linkedMapOf(
        "DE" to CountryInfo("DE", "🇩🇪", "Germany", "EUR", "de-DE", "Capital gains • loss pots • Sparer-Pauschbetrag"),
        "US" to CountryInfo("US", "🇺🇸", "United States", "USD", "en-US", "ST vs LT • 0/15/20% • NIIT"),
        "CN" to CountryInfo("CN", "🇨🇳", "China", "CNY", "zh-CN", "Listed A-share gains exempt"),
        "JP" to CountryInfo("JP", "🇯🇵", "Japan", "JPY", "ja-JP", "Listed shares • 20.315%"),
        "IN" to CountryInfo("IN", "🇮🇳", "India", "INR", "en-IN", "STCG • LTCG • ₹1.25L exemption"),
        "GB" to CountryInfo("GB", "🇬🇧", "United Kingdom", "GBP", "en-GB", "CGT • £3,000 AEA • 18/24%"),
        "FR" to CountryInfo("FR", "🇫🇷", "France", "EUR", "fr-FR", "PFU flat tax 31.4%"),
    )

    fun country(code: String): CountryInfo = COUNTRIES[code] ?: COUNTRIES.getValue("DE")

    val KINDS_DE = linkedMapOf(
        "stockGain" to "Stock gain", "stockLoss" to "Stock loss",
        "otherGain" to "Other gain", "otherLoss" to "Other loss", "taxRefund" to "Tax refund",
    )
    val KINDS_IN = linkedMapOf(
        "stcg" to "STCG (≤12 mo)", "ltcg" to "LTCG (>12 mo)",
        "stcl" to "STCL (short-term loss)", "ltcl" to "LTCL (long-term loss)", "taxRefund" to "Tax refund",
    )
    val KINDS_US = linkedMapOf(
        "shortGain" to "ST gain (≤1 yr)", "longGain" to "LT gain (>1 yr)",
        "shortLoss" to "ST loss", "longLoss" to "LT loss", "taxRefund" to "Tax refund",
    )
    val KINDS_SIMPLE = linkedMapOf("gain" to "Capital gain", "loss" to "Capital loss", "taxRefund" to "Tax refund")
    val ALL_KINDS: Map<String, String> = LinkedHashMap<String, String>().apply {
        putAll(KINDS_SIMPLE); putAll(KINDS_US); putAll(KINDS_DE); putAll(KINDS_IN)
    }
    val GENERIC_KINDS = setOf("shortGain", "longGain", "shortLoss", "longLoss", "gain", "loss")

    private val GAINS = setOf("stockGain", "otherGain", "stcg", "ltcg", "shortGain", "longGain", "gain")
    private val LOSSES = setOf("stockLoss", "otherLoss", "stcl", "ltcl", "shortLoss", "longLoss", "loss")
    fun isGain(k: String) = k in GAINS
    fun isLoss(k: String) = k in LOSSES

    fun kindsFor(country: String): Map<String, String> = when (country) {
        "DE" -> KINDS_DE
        "IN" -> KINDS_IN
        "US" -> KINDS_US
        else -> KINDS_SIMPLE
    }

    fun label(kind: String, country: String): String = kindsFor(country)[kind] ?: ALL_KINDS[kind] ?: kind

    val EMOTIONS = linkedMapOf(
        "calm" to "😌 Calm", "confident" to "😎 Confident", "excited" to "🤩 Excited", "fomo" to "😰 FOMO",
        "fear" to "😨 Fear", "revenge" to "😤 Revenge", "neutral" to "😐 Neutral", "bored" to "😑 Bored",
    )
    fun emotionLabel(e: String): String = EMOTIONS[e] ?: ""

    val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    val FX_CURRENCIES = listOf(
        "EUR", "USD", "GBP", "JPY", "INR", "CNY", "CHF", "CAD", "AUD", "HKD",
        "SGD", "KRW", "SEK", "NOK", "DKK", "PLN", "BRL", "MXN", "TRY", "ZAR",
    )

    /** Pastel profit colours; losses always stay red. dark = shade on dark surfaces, light = on light. */
    data class Swatch(val key: String, val name: String, val dark: Long, val light: Long)
    val PROFIT_SWATCHES = listOf(
        Swatch("#34D399", "Emerald", 0xFF34D399, 0xFF047857),
        Swatch("#81C784", "Mint", 0xFF81C784, 0xFF1B5E20),
        Swatch("#64B5F6", "Sky", 0xFF64B5F6, 0xFF0D47A1),
        Swatch("#BA68C8", "Lavender", 0xFFBA68C8, 0xFF6A1B9A),
        Swatch("#4DD0E1", "Aqua", 0xFF4DD0E1, 0xFF006064),
        Swatch("#FFD54F", "Butter", 0xFFFFD54F, 0xFF8D6E00),
        Swatch("#FFB74D", "Peach", 0xFFFFB74D, 0xFFBF360C),
        Swatch("#F48FB1", "Rose", 0xFFF48FB1, 0xFFAD1457),
        Swatch("#AED581", "Sage", 0xFFAED581, 0xFF33691E),
    )
    val ACCENTS = listOf("#8B7CFF", "#2DD4BF", "#8AB4F8", "#81C784", "#BA68C8", "#FFB74D", "#F48FB1", "#4DD0E1", "#FFD54F", "#E0E0E0")
    const val LOSS_COLOR = 0xFFF87171L
    const val LOSS_COLOR_LIGHT = 0xFFDC2626L

    val ALLOWANCE_TITLE = mapOf(
        "DE" to "Sparer-Pauschbetrag", "IN" to "LTCG exemption", "US" to "LT 0% bracket",
        "GB" to "Annual exempt amount", "FR" to "Annual exemption", "JP" to "Annual exemption", "CN" to "Exemption",
    )

    val MODEL_NOTES = mapOf(
        "DE" to "Tax model: 25% Abgeltungsteuer plus 5.5% solidarity surcharge on that tax. With church tax (8/9%) the base rate is reduced to 25% ÷ (1 + 25% × church rate). Gains are entered after tax. The year is replayed in date order: the first gains use up the Sparer-Pauschbetrag and any loss pots tax-free, later losses earn back tax already paid. Estimates only.",
        "IN" to "Tax model (India, listed equity): STCG 20% + optional 4% cess on gains held ≤ 12 months. LTCG 12.5% + optional 4% cess on gains held > 12 months, after the annual exemption (default ₹1.25 lakh). STCL offsets STCG then LTCG; LTCL offsets LTCG only. Amounts are entered before tax. Estimates only.",
        "US" to "Tax model (US): short-term gains taxed at your marginal ordinary rate. Long-term gains 0% up to \$49,450 (single) / \$98,900 (MFJ) in 2026 (\$48,350 / \$96,700 in 2025), then 15% or 20%. ST losses offset ST gains, LT losses offset LT gains, then net ST offsets net LT. NIIT optional; wash sales not modeled. Estimates only.",
        "CN" to "Tax model (China): gains on listed A-shares are currently exempt from individual income tax, so the estimate is 0%. Dividends (20%) not modeled. Amounts entered before tax. Estimates only.",
        "JP" to "Tax model (Japan): gains on listed shares are taxed separately at 20.315% (15% income tax + 5% local tax + 0.315% reconstruction surtax). No exemption. Losses offset gains in the same year and carry forward up to 3 years if you file. Estimates only.",
        "GB" to "Tax model (UK, 2024/25+): gains above the annual exempt amount (£3,000) are taxed at 18% (basic) or 24% (higher) for shares. Losses offset gains and carry forward; the AEA is use-it-or-lose-it. Estimates only.",
        "FR" to "Tax model (France): securities gains are taxed at the flat PFU of 31.4% from 2026 (12.8% income tax + 18.6% social contributions; 30% before 2026). Progressive-scale opt-in, holding allowances and the PEA are not modeled. Estimates only.",
    )
}

fun r2(v: Double): Double = round(v * 100.0) / 100.0

fun yearOf(date: String): Int = date.take(4).toIntOrNull() ?: 0
fun monthOf(date: String): Int = (date.drop(5).take(2).toIntOrNull() ?: 1).coerceIn(1, 12) - 1

/** Number formatting in the active country's locale and currency. */
class Fmt(countryCode: String) {
    val info = Catalog.country(countryCode)
    val locale: Locale = Locale.forLanguageTag(info.locale)
    private val currency: NumberFormat = NumberFormat.getCurrencyInstance(locale).apply {
        currency = Currency.getInstance(info.currency)
        maximumFractionDigits = 2
    }

    fun money(v: Double): String = currency.format(if (abs(v) < 0.005) 0.0 else v)
    fun signed(v: Double): String = (if (v > 0.005) "+" else "") + money(v)

    fun number(v: Double, maxDigits: Int = 2): String =
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = maxDigits }.format(v)

    fun pct(fraction: Double, maxDigits: Int = 3): String = number(fraction * 100, maxDigits) + " %"

    fun compact(v: Double): String {
        val a = abs(v)
        val sign = if (v < 0) "-" else if (v > 0) "+" else ""
        if (a >= 1000) {
            val k = a / 1000
            return sign + (if (k >= 10) String.format(Locale.US, "%.0f", k) else String.format(Locale.US, "%.1f", k)) + "k"
        }
        return sign + NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 0 }.format(a)
    }
}

fun pct2(f: Double): String {
    val v = f * 100
    val s = String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    return "$s%"
}
