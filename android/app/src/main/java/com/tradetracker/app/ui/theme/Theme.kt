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

val LocalPnl = staticCompositionLocalOf { PnlColors(Color(0xFF81C995), Color(0xFFF28B82), Color(0xFFFDD663), true) }

fun parseHex(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) { fallback }

// Pixel-style Material You. On Android 12+ the colours come from the wallpaper,
// exactly like Pixel's own apps. Older phones get Pixel's default blue tonal palette.
private val PixelLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF415F91), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF284777),
    secondary = Color(0xFF565F71), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF3E4759),
    tertiary = Color(0xFF705575), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFAD8FD), onTertiaryContainer = Color(0xFF573E5C),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F3FA),
    surfaceContainer = Color(0xFFEDEDF4),
    surfaceContainerHigh = Color(0xFFE7E8EE),
    surfaceContainerHighest = Color(0xFFE2E2E9),
    outline = Color(0xFF74777F), outlineVariant = Color(0xFFC4C6D0),
    error = Color(0xFFBA1A1A),
)

private val PixelDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFAAC7FF), onPrimary = Color(0xFF0A305F),
    primaryContainer = Color(0xFF284777), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFBEC6DC), onSecondary = Color(0xFF283141),
    secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFDDBCE0), onTertiary = Color(0xFF3F2844),
    tertiaryContainer = Color(0xFF573E5C), onTertiaryContainer = Color(0xFFFAD8FD),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474E), onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474E),
    error = Color(0xFFFFB4AB),
)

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
fun TradeTrackerTheme(@Suppress("UNUSED_PARAMETER") settings: AppSettings, content: @Composable () -> Unit) {
    // One look only: follows the phone's light/dark mode and wallpaper colours, like a Pixel.
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) PixelDark else PixelLight

    val pnl = PnlColors(
        profit = Color(if (dark) Catalog.PROFIT_COLOR else Catalog.PROFIT_COLOR_LIGHT),
        loss = Color(if (dark) Catalog.LOSS_COLOR else Catalog.LOSS_COLOR_LIGHT),
        warn = if (dark) Color(0xFFFDD663) else Color(0xFFE37400),
        dark = dark,
    )
    CompositionLocalProvider(LocalPnl provides pnl) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
