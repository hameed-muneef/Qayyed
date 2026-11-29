package app.qayyid.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection

/** Tokens from docs/design/DESIGN_SYSTEM.md. Teal = money in / owed to me, rust = money out / I owe, amber = attention. */
class Tokens(
    val navy: Color, val onNavy: Color, val teal: Color, val tealTint: Color, val rust: Color, val rustTint: Color,
    val amber: Color, val amberTint: Color, val bg: Color, val surface: Color, val border: Color,
    val text: Color, val textSecondary: Color, val onTeal: Color, val onRust: Color,
    val blue: Color = Color(0xFF3D6F9E), val blueTint: Color = Color(0xFFE6F0FA), val lav: Color = Color(0xFF6657A3), val lavTint: Color = Color(0xFFEEEAF8),
    val bar: Color = Color(0xFFF6F8F7), val onBar: Color = Color(0xFF26332E),
    val isDark: Boolean = false,
)

/**
 * Palette taken from the official logo (owner's Telegram 34560886): violet #6B17CD (wordmark), blue #294AF1 (pen), deep navy #031231 (dark logo ground).
 * Text pairs are checked for WCAG AA (4.5:1) against their surfaces: violet on white 8.0, secondary text on tints 5.3, money green 5.4 and rust 5.2 on their tints.
 * Money colours keep their meaning (green = owed to me, rust = I owe): only darkened until they pass AA. `navy` is the primary action colour (violet).
 */
val LightTokens = Tokens(
    navy = Color(0xFF6B17CD), onNavy = Color.White, teal = Color(0xFF1F6E52), tealTint = Color(0xFFE3F4EA),
    rust = Color(0xFF9E4A33), rustTint = Color(0xFFFCEBE4), amber = Color(0xFF7A5812), amberTint = Color(0xFFFFF4D6),
    bg = Color(0xFFFAF9FD), surface = Color.White, border = Color(0xFFE9E6F3),
    text = Color(0xFF14193A), textSecondary = Color(0xFF575E80), onTeal = Color.White, onRust = Color.White,
    blue = Color(0xFF294AF1), blueTint = Color(0xFFE6ECFE), lav = Color(0xFF5B3FB5), lavTint = Color(0xFFEEE8FB),
    bar = Color(0xFFFAF9FD), onBar = Color(0xFF14193A),
)
val DarkTokens = Tokens(
    navy = Color(0xFFB692FF), onNavy = Color(0xFF1A0B3A), teal = Color(0xFF4FD1BF), tealTint = Color(0xFF0F3A37),
    rust = Color(0xFFF4A28C), rustTint = Color(0xFF3A1D14), amber = Color(0xFFF2C66D), amberTint = Color(0xFF3A2C0B),
    bg = Color(0xFF031231), surface = Color(0xFF0F2250), border = Color(0xFF2B4086),
    text = Color(0xFFEAF0FF), textSecondary = Color(0xFFA9B6DA), onTeal = Color(0xFF06231F), onRust = Color(0xFF2A0E06),
    blue = Color(0xFF8FB0FF), blueTint = Color(0xFF14285A), lav = Color(0xFFC3A8FF), lavTint = Color(0xFF22174D),
    bar = Color(0xFF031231), onBar = Color(0xFFEAF0FF), isDark = true,
)

/** Tajawal (SIL Open Font License 1.1, docs/licenses/Tajawal-OFL.txt): a modern geometric Arabic face with Western digits. */
val Tajawal = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(app.qayyid.R.font.tajawal_regular, androidx.compose.ui.text.font.FontWeight.Normal),
    androidx.compose.ui.text.font.Font(app.qayyid.R.font.tajawal_medium, androidx.compose.ui.text.font.FontWeight.Medium),
    androidx.compose.ui.text.font.Font(app.qayyid.R.font.tajawal_medium, androidx.compose.ui.text.font.FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(app.qayyid.R.font.tajawal_bold, androidx.compose.ui.text.font.FontWeight.Bold),
    androidx.compose.ui.text.font.Font(app.qayyid.R.font.tajawal_extrabold, androidx.compose.ui.text.font.FontWeight.ExtraBold),
)

private fun tajawalTypography(): androidx.compose.material3.Typography {
    val b = androidx.compose.material3.Typography()
    fun f(x: androidx.compose.ui.text.TextStyle) = x.copy(fontFamily = Tajawal)
    return androidx.compose.material3.Typography(
        displayLarge = f(b.displayLarge), displayMedium = f(b.displayMedium), displaySmall = f(b.displaySmall),
        headlineLarge = f(b.headlineLarge), headlineMedium = f(b.headlineMedium), headlineSmall = f(b.headlineSmall),
        titleLarge = f(b.titleLarge), titleMedium = f(b.titleMedium), titleSmall = f(b.titleSmall),
        bodyLarge = f(b.bodyLarge), bodyMedium = f(b.bodyMedium), bodySmall = f(b.bodySmall),
        labelLarge = f(b.labelLarge), labelMedium = f(b.labelMedium), labelSmall = f(b.labelSmall),
    )
}

val LocalTokens = staticCompositionLocalOf { LightTokens }

@Composable
fun QayyidTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val t = if (dark) DarkTokens else LightTokens
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = t.navy, onPrimary = t.onNavy, background = t.bg, onBackground = t.text,
        surface = t.surface, onSurface = t.text, outline = t.border, onSurfaceVariant = t.textSecondary,
        error = t.rust,
    )
    // Version 1 is Arabic only (OD-20): force right-to-left whatever the phone language is.
    CompositionLocalProvider(LocalTokens provides t, LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, typography = tajawalTypography()) {
            androidx.compose.material3.ProvideTextStyle(androidx.compose.ui.text.TextStyle(fontFamily = Tajawal), content)
        }
    }
}
