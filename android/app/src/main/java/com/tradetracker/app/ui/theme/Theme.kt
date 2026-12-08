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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tradetracker.app.data.AppSettings
import com.tradetracker.app.domain.Catalog

/** Profit / loss colours used for numbers and charts (losses always red). */
@Immutable
data class PnlColors(val profit: Color, val loss: Color, val warn: Color, val dark: Boolean)

val LocalPnl = staticCompositionLocalOf { PnlColors(Color(0xFF81C784), Color(0xFFFF453A), Color(0xFFFFB74D), true) }

fun parseHex(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) { fallback }

private fun inkFor(c: Color) = if (c.luminance() > 0.45f) Color.Black else Color.White

private fun darkScheme(accent: Color): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = inkFor(accent),
    primaryContainer = accent.copy(alpha = 0.22f).compositeOver(Color(0xFF15161B)),
    onPrimaryContainer = Color(0xFFF1F1F5),
    secondary = accent,
    secondaryContainer = Color(0xFF2A2B33),
    onSecondaryContainer = Color(0xFFE8E8EE),
    background = Color(0xFF0B0B0F),
    onBackground = Color(0xFFF1F1F5),
    surface = Color(0xFF0B0B0F),
    onSurface = Color(0xFFF1F1F5),
    surfaceVariant = Color(0xFF1F2026),
    onSurfaceVariant = Color(0xFFA9AAB4),
    surfaceContainerLowest = Color(0xFF08080B),
    surfaceContainerLow = Color(0xFF121318),
    surfaceContainer = Color(0xFF16171D),
    surfaceContainerHigh = Color(0xFF1C1D24),
    surfaceContainerHighest = Color(0xFF24252D),
    outline = Color(0xFF45464F),
    outlineVariant = Color(0xFF2C2D35),
    error = Color(0xFFFF453A),
)

private fun lightScheme(accent: Color): ColorScheme {
    // Darken pastel accents so text on white stays readable.
    val strong = if (accent.luminance() > 0.35f) Color(
        red = accent.red * 0.45f, green = accent.green * 0.45f, blue = accent.blue * 0.55f,
    ) else accent
    return lightColorScheme(
        primary = strong,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.28f).compositeOver(Color.White),
        onPrimaryContainer = Color(0xFF1B1B1F),
        secondary = strong,
        secondaryContainer = Color(0xFFE6E6EE),
        background = Color(0xFFF4F4F8),
        surface = Color(0xFFF4F4F8),
        surfaceVariant = Color(0xFFE4E4EA),
        onSurfaceVariant = Color(0xFF5B5C66),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFAFAFD),
        surfaceContainer = Color.White,
        surfaceContainerHigh = Color(0xFFF0F0F5),
        surfaceContainerHighest = Color(0xFFE8E8EE),
        outlineVariant = Color(0xFFDDDDE4),
        error = Color(0xFFD70015),
    )
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

val NumberStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp)

@Composable
fun TradeTrackerTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val accent = parseHex(settings.accent, Color(0xFF8AB4F8))
    val context = LocalContext.current
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) darkScheme(accent) else lightScheme(accent)

    val swatch = Catalog.PROFIT_SWATCHES.firstOrNull { it.key.equals(settings.chartProfit, ignoreCase = true) }
    val profit = when {
        swatch != null -> Color(if (dark) swatch.dark else swatch.light)
        else -> parseHex(settings.chartProfit, Color(0xFF81C784))
    }
    val pnl = PnlColors(
        profit = profit,
        loss = if (dark) Color(Catalog.LOSS_COLOR) else Color(0xFFD70015),
        warn = if (dark) Color(0xFFFFB74D) else Color(0xFFB45309),
        dark = dark,
    )
    CompositionLocalProvider(LocalPnl provides pnl) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
