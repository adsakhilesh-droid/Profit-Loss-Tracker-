package com.tradetracker.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tradetracker.app.R
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.domain.Catalog

/** Profit / loss colours used for numbers and charts (losses always red). */
@Immutable
data class PnlColors(val profit: Color, val loss: Color, val warn: Color, val dark: Boolean)

val LocalPnl = staticCompositionLocalOf { PnlColors(Color(0xFF34D399), Color(0xFFF87171), Color(0xFFFBBF24), true) }

fun parseHex(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) { fallback }

private fun inkFor(c: Color) = if (c.luminance() > 0.45f) Color.Black else Color.White

// "Aurora" palette: deep navy surfaces, violet accent (user-changeable), teal highlight.
private val Teal = Color(0xFF2DD4BF)
private val TealDark = Color(0xFF0D9488)

private fun darkScheme(accent: Color): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = inkFor(accent),
    primaryContainer = accent.copy(alpha = 0.24f).compositeOver(Color(0xFF121A30)),
    onPrimaryContainer = Color(0xFFEEF1FB),
    secondary = accent,
    secondaryContainer = Color(0xFF222D52),
    onSecondaryContainer = Color(0xFFE6E9F8),
    tertiary = Teal,
    onTertiary = Color(0xFF00201C),
    background = Color(0xFF0A0F1F),
    onBackground = Color(0xFFEEF1FB),
    surface = Color(0xFF0A0F1F),
    onSurface = Color(0xFFEEF1FB),
    surfaceVariant = Color(0xFF1B2444),
    onSurfaceVariant = Color(0xFFAEB6D3),
    surfaceContainerLowest = Color(0xFF070B17),
    surfaceContainerLow = Color(0xFF0E1428),
    surfaceContainer = Color(0xFF121A30),
    surfaceContainerHigh = Color(0xFF182241),
    surfaceContainerHighest = Color(0xFF1F2A4E),
    outline = Color(0xFF3A4675),
    outlineVariant = Color(0xFF222C4F),
    error = Color(0xFFF87171),
)

private fun lightScheme(accent: Color): ColorScheme {
    // Darken pastel accents so text on white stays readable.
    val strong = if (accent.luminance() > 0.35f) Color(
        red = accent.red * 0.55f, green = accent.green * 0.5f, blue = accent.blue * 0.75f,
    ) else accent
    return lightColorScheme(
        primary = strong,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.22f).compositeOver(Color.White),
        onPrimaryContainer = Color(0xFF0F172A),
        secondary = strong,
        secondaryContainer = Color(0xFFE6E9F8),
        tertiary = TealDark,
        onTertiary = Color.White,
        background = Color(0xFFF3F5FC),
        onBackground = Color(0xFF0F172A),
        surface = Color(0xFFF3F5FC),
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFE3E7F5),
        onSurfaceVariant = Color(0xFF4B5675),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFAFBFF),
        surfaceContainer = Color.White,
        surfaceContainerHigh = Color(0xFFEEF1FB),
        surfaceContainerHighest = Color(0xFFE4E8F7),
        outline = Color(0xFFB4BCD8),
        outlineVariant = Color(0xFFDDE2F2),
        error = Color(0xFFDC2626),
    )
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

/** Inter for text, Plus Jakarta Sans for headings and numbers (bundled, works offline). */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)
val Jakarta = FontFamily(
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
    Font(R.font.jakarta_extrabold, FontWeight.ExtraBold),
)

private val AppTypography = Typography().let { t ->
    fun TextStyle.ui(w: FontWeight? = null) = copy(fontFamily = Inter, fontWeight = w ?: fontWeight)
    fun TextStyle.display(w: FontWeight) = copy(fontFamily = Jakarta, fontWeight = w, letterSpacing = (-0.3).sp)
    t.copy(
        displayLarge = t.displayLarge.display(FontWeight.ExtraBold),
        displayMedium = t.displayMedium.display(FontWeight.ExtraBold),
        displaySmall = t.displaySmall.display(FontWeight.ExtraBold),
        headlineLarge = t.headlineLarge.display(FontWeight.Bold),
        headlineMedium = t.headlineMedium.display(FontWeight.Bold),
        headlineSmall = t.headlineSmall.display(FontWeight.Bold),
        titleLarge = t.titleLarge.display(FontWeight.Bold),
        titleMedium = t.titleMedium.display(FontWeight.Bold),
        titleSmall = t.titleSmall.display(FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.ui(),
        bodyMedium = t.bodyMedium.ui(),
        bodySmall = t.bodySmall.ui(),
        labelLarge = t.labelLarge.ui(FontWeight.SemiBold),
        labelMedium = t.labelMedium.ui(FontWeight.Medium),
        labelSmall = t.labelSmall.ui(FontWeight.Medium),
    )
}

val NumberStyle = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Bold, fontSize = 18.sp)

/** The big "amount in hand" figure on the Overview. */
val HeroNumberStyle = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1).sp)

@Composable
fun TradeTrackerTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val accent = parseHex(settings.accent, Color(0xFF8B7CFF))
    val context = LocalContext.current
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) darkScheme(accent) else lightScheme(accent)

    val swatch = Catalog.PROFIT_SWATCHES.firstOrNull { it.key.equals(settings.chartProfit, ignoreCase = true) }
    val profit = when {
        swatch != null -> Color(if (dark) swatch.dark else swatch.light)
        else -> parseHex(settings.chartProfit, Color(0xFF34D399))
    }
    val pnl = PnlColors(
        profit = profit,
        loss = if (dark) Color(Catalog.LOSS_COLOR) else Color(Catalog.LOSS_COLOR_LIGHT),
        warn = if (dark) Color(0xFFFBBF24) else Color(0xFFB45309),
        dark = dark,
    )
    CompositionLocalProvider(LocalPnl provides pnl) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
