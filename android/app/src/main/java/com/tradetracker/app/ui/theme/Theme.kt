package com.tradetracker.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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

val LocalPnl = staticCompositionLocalOf { PnlColors(Color(0xFF4ADE80), Color(0xFFFF6B6B), Color(0xFFFFD36E), true) }

fun parseHex(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) { fallback }

// Two looks the person can switch between in Settings:
//  "Black & gold" near-black surfaces with gold (dark)
//  "Bright sky"  airy blue-white surfaces with cobalt (light)
// Each page also gets its own accent colour (see pageAccent), and profit/loss stay green/red.
private val GoldDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFF2C14E), onPrimary = Color(0xFF241A00),
    primaryContainer = Color(0xFF3A3220), onPrimaryContainer = Color(0xFFF5F1E6),
    secondary = Color(0xFFD9CBA3), onSecondary = Color(0xFF17171B),
    secondaryContainer = Color(0xFF2A2A31), onSecondaryContainer = Color(0xFFF5F1E6),
    tertiary = Color(0xFF7FD3FF), onTertiary = Color(0xFF00253A),
    background = Color(0xFF0B0B0D), onBackground = Color(0xFFF5F1E6),
    surface = Color(0xFF0B0B0D), onSurface = Color(0xFFF5F1E6),
    surfaceVariant = Color(0xFF26262C), onSurfaceVariant = Color(0xFFB5AE9C),
    surfaceContainerLowest = Color(0xFF070708),
    surfaceContainerLow = Color(0xFF111114),
    surfaceContainer = Color(0xFF17171B),
    surfaceContainerHigh = Color(0xFF1F1F24),
    surfaceContainerHighest = Color(0xFF28282E),
    inverseSurface = Color(0xFFF5F1E6), inverseOnSurface = Color(0xFF17171B),
    outline = Color(0xFF4A4A52), outlineVariant = Color(0xFF26262C),
    error = Color(0xFFFF6B6B),
)

private val SkyLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF1F5EFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF), onPrimaryContainer = Color(0xFF0E1A2F),
    secondary = Color(0xFF6C4DFF), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EAFB), onSecondaryContainer = Color(0xFF0E1A2F),
    tertiary = Color(0xFF0089A8), onTertiary = Color.White,
    background = Color(0xFFF4F7FC), onBackground = Color(0xFF0E1A2F),
    surface = Color(0xFFF4F7FC), onSurface = Color(0xFF0E1A2F),
    surfaceVariant = Color(0xFFE1E8F5), onSurfaceVariant = Color(0xFF55627A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFBFE),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEAF0FA),
    surfaceContainerHighest = Color(0xFFE1E8F5),
    outline = Color(0xFFB9C3D6), outlineVariant = Color(0xFFDCE3EF),
    error = Color(0xFFD93025),
)

/** Each page's own accent colour, as in the design preview. */
fun pageAccent(route: String, dark: Boolean): Color {
    val r = route.substringBefore('?')
    return if (dark) when (r) {
        "insights" -> Color(0xFFFF9F45)
        "history" -> Color(0xFF7FD3FF)
        "watch" -> Color(0xFFFF7EB6)
        "tools" -> Color(0xFFC9B8FF)
        "settings" -> Color(0xFFB5AE9C)
        else -> Color(0xFFF2C14E)
    } else when (r) {
        "insights" -> Color(0xFF0089A8)
        "history" -> Color(0xFF6C4DFF)
        "watch" -> Color(0xFFB86A00)
        "tools" -> Color(0xFFD1356B)
        "settings" -> Color(0xFF55627A)
        else -> Color(0xFF1F5EFF)
    }
}

/** The theme's colours with one page's accent mixed in (buttons, FAB, nav pill, hero tint). */
fun ColorScheme.withAccent(accent: Color, dark: Boolean): ColorScheme {
    val base = surfaceContainer
    fun mix(a: Float) = Color(
        accent.red * a + base.red * (1 - a), accent.green * a + base.green * (1 - a), accent.blue * a + base.blue * (1 - a), 1f,
    )
    val ink = if (accent.luminance() > 0.5f) Color(0xFF14102A) else Color.White
    return copy(
        primary = accent, onPrimary = ink,
        primaryContainer = mix(if (dark) 0.20f else 0.14f), onPrimaryContainer = onSurface,
        // Dark keeps its indigo pill/segment colour; light takes a soft accent tint
        secondaryContainer = if (dark) secondaryContainer else mix(0.18f),
        onSecondaryContainer = if (dark) accent else onSurface,
    )
}

/** Inter for text, Space Grotesk for headings and numbers (bundled, works offline). */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)
val Grotesk = FontFamily(
    Font(R.font.grotesk_medium, FontWeight.Medium),
    Font(R.font.grotesk_medium, FontWeight.SemiBold),
    Font(R.font.grotesk_bold, FontWeight.Bold),
    Font(R.font.grotesk_bold, FontWeight.ExtraBold),
)

private val AppTypography = Typography().let { t ->
    fun TextStyle.ui(w: FontWeight? = null) = copy(fontFamily = Inter, fontWeight = w ?: fontWeight)
    fun TextStyle.display(w: FontWeight) = copy(fontFamily = Grotesk, fontWeight = w, letterSpacing = (-0.3).sp)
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

val NumberStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 18.sp)

/** The big "amount in hand" figure on the Overview. */
val HeroNumberStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1).sp)

@Composable
fun TradeTrackerTheme(settings: AppSettings, content: @Composable () -> Unit) {
    // "dark" = Black & gold, "light" = Bright sky, "system" = follow the phone
    val dark = when (settings.theme) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val scheme = if (dark) GoldDark else SkyLight
    val pnl = PnlColors(
        profit = Color(if (dark) Catalog.PROFIT_COLOR else Catalog.PROFIT_COLOR_LIGHT),
        loss = Color(if (dark) Catalog.LOSS_COLOR else Catalog.LOSS_COLOR_LIGHT),
        warn = if (dark) Color(0xFFFFD36E) else Color(0xFFB86A00),
        dark = dark,
    )
    // Status and navigation bar icons must contrast with the app's theme, not the phone's mode
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalPnl provides pnl) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
