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
    val bar: Color = Color(0xFF232A4B), val onBar: Color = Color(0xFFF8FAFF),
    val isDark: Boolean = false,
    val btnNavy: Color = navy, val btnTeal: Color = teal, val btnRust: Color = rust, val btnBlue: Color = blue,
    val bgEnd: Color = bg,
    val barEnd: Color = bar,
    val onBarMuted: Color = Color(0xFFC5CFE8),
    val barAccent: Color = Color(0xFFD8C8FF),
    val barSurface: Color = Color(0x1EFFFFFF),
    val barBorder: Color = Color(0x33FFFFFF),
    val navBg: Color = bar,
    val navBorder: Color = barBorder,
    val navActive: Color = Color(0xFFFFFFFF),
    val navInactive: Color = Color(0xFFB4C0DE),
    val navIndicator: Color = Color(0x38C4A5FF),
)

/**
 * Palette taken from the official logo (owner's Telegram 34560886): violet #6B17CD (wordmark), blue #294AF1 (pen), deep navy #031231 (dark logo ground).
 * Text pairs are checked for WCAG AA (4.5:1) against their surfaces: violet on white 8.0, secondary text on tints 5.3, money green 5.4 and rust 5.2 on their tints.
 * Money colours keep their meaning (green = owed to me, rust = I owe): only darkened until they pass AA. `navy` is the primary action colour (violet).
 */
val LightTokens = Tokens(
    navy = Color(0xFF5B21B6), onNavy = Color.White, teal = Color(0xFF157355), tealTint = Color(0xFFE2F5ED),
    rust = Color(0xFFB5422E), rustTint = Color(0xFFFDECE8), amber = Color(0xFF8A5B0C), amberTint = Color(0xFFFEF3D4),
    bg = Color(0xFFE4E8F3), surface = Color.White, border = Color(0xFFD0D8E8),
    text = Color(0xFF121833), textSecondary = Color(0xFF4A5476), onTeal = Color.White, onRust = Color.White,
    blue = Color(0xFF2548E8), blueTint = Color(0xFFE6ECFF), lav = Color(0xFF5C3DC4), lavTint = Color(0xFFEFEAFD),
    bar = Color(0xFF232A4B), onBar = Color(0xFFF8FAFF),
    bgEnd = Color(0xFFD9E0EE),
    barEnd = Color(0xFF2E3660),
    onBarMuted = Color(0xFFC5CFE8),
    barAccent = Color(0xFFD8C8FF),
    barSurface = Color(0x1EFFFFFF),
    barBorder = Color(0x30FFFFFF),
    navBg = Color(0xFF232A4B),
    navBorder = Color(0x26FFFFFF),
    navActive = Color(0xFFFFFFFF),
    navInactive = Color(0xFFB4C0DE),
    navIndicator = Color(0x38C4A5FF),
)
val DarkTokens = Tokens(
    navy = Color(0xFFC4A5FF), onNavy = Color(0xFF1F1147), teal = Color(0xFF5EEAD4), tealTint = Color(0xFF193B3F),
    rust = Color(0xFFFDA494), rustTint = Color(0xFF3D242C), amber = Color(0xFFFCD374), amberTint = Color(0xFF453924),
    bg = Color(0xFF121A2B), surface = Color(0xFF1D2840), border = Color(0xFF31405E),
    text = Color(0xFFF4F7FF), textSecondary = Color(0xFFBCC7DF), onTeal = Color(0xFF0B2B27), onRust = Color(0xFF2E1210),
    blue = Color(0xFF9EC0FF), blueTint = Color(0xFF233B6B), lav = Color(0xFFCDB8FF), lavTint = Color(0xFF322C5C),
    bar = Color(0xFF172136), onBar = Color(0xFFF4F7FF), isDark = true,
    btnNavy = Color(0xFF523BC4), btnTeal = Color(0xFF126E65), btnRust = Color(0xFFA93F31), btnBlue = Color(0xFF2557C7),
    bgEnd = Color(0xFF0E1422),
    barEnd = Color(0xFF1C2842),
    onBarMuted = Color(0xFFB0BEDB),
    barAccent = Color(0xFFD6C2FF),
    barSurface = Color(0x18FFFFFF),
    barBorder = Color(0x2E9FB4E0),
    navBg = Color(0xFF162035),
    navBorder = Color(0x299FB4E0),
    navActive = Color(0xFFF4F0FF),
    navInactive = Color(0xFF9AA9C8),
    navIndicator = Color(0x33C4A5FF),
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
