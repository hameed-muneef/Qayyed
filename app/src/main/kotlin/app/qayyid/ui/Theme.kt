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
    val blue: Color = Color(0xFF2D5F8B), val blueTint: Color = Color(0xFFE8F1F8), val lav: Color = Color(0xFF4E6288), val lavTint: Color = Color(0xFFECF0F6),
    val bar: Color = Color(0xFF1C2D3A), val onBar: Color = Color(0xFFF6FAF9),
    val isDark: Boolean = false,
    val btnNavy: Color = navy, val btnTeal: Color = teal, val btnRust: Color = rust, val btnBlue: Color = blue,
    val bgEnd: Color = bg,
    val barEnd: Color = bar,
    val onBarMuted: Color = Color(0xFFC2D2DC),
    val barAccent: Color = Color(0xFF9CD8D0),
    val barSurface: Color = Color(0x1EFFFFFF),
    val barBorder: Color = Color(0x30FFFFFF),
    val navBg: Color = bar,
    val navBorder: Color = barBorder,
    val navActive: Color = Color(0xFFFFFFFF),
    val navInactive: Color = Color(0xFFB1C4CE),
    val navIndicator: Color = Color(0x385FA8A1),
)

/**
 * Calm, low-fatigue financial palette for Qayyed (Light & Dark).
 * Deep muted teal primary (#1F6662 light / #7BC4BC dark), calm slate chrome (#1C2D3A), muted rust (#A84642 / #E3948F),
 * and soft warm amber (#8C5F18 / #EBC579). All text/surface pairs meet WCAG AA (>= 4.5:1).
 */
val LightTokens = Tokens(
    navy = Color(0xFF1F6662), onNavy = Color.White, teal = Color(0xFF1E6E5C), tealTint = Color(0xFFE4F3EE),
    rust = Color(0xFFA84642), rustTint = Color(0xFFFAECEB), amber = Color(0xFF8C5F18), amberTint = Color(0xFFFBF3E0),
    bg = Color(0xFFF2F5F4), surface = Color.White, border = Color(0xFFD5DFDC),
    text = Color(0xFF142028), textSecondary = Color(0xFF4D5E6B), onTeal = Color.White, onRust = Color.White,
    blue = Color(0xFF2D5F8B), blueTint = Color(0xFFE8F1F8), lav = Color(0xFF4E6288), lavTint = Color(0xFFECF0F6),
    bar = Color(0xFF1C2D3A), onBar = Color(0xFFF6FAF9),
    bgEnd = Color(0xFFE9EFED),
    barEnd = Color(0xFF233B48),
    onBarMuted = Color(0xFFC2D2DC),
    barAccent = Color(0xFF9CD8D0),
    barSurface = Color(0x1EFFFFFF),
    barBorder = Color(0x30FFFFFF),
    navBg = Color(0xFF1C2D3A),
    navBorder = Color(0x26FFFFFF),
    navActive = Color(0xFFFFFFFF),
    navInactive = Color(0xFFB1C4CE),
    navIndicator = Color(0x385FA8A1),
)
val DarkTokens = Tokens(
    navy = Color(0xFF7BC4BC), onNavy = Color(0xFF0E2322), teal = Color(0xFF6EC5B0), tealTint = Color(0xFF173432),
    rust = Color(0xFFE3948F), rustTint = Color(0xFF392325), amber = Color(0xFFEBC579), amberTint = Color(0xFF3A301F),
    bg = Color(0xFF111920), surface = Color(0xFF19242D), border = Color(0xFF2B3B48),
    text = Color(0xFFEFF4F6), textSecondary = Color(0xFFAABAC6), onTeal = Color(0xFF0B2421), onRust = Color(0xFF2D1211),
    blue = Color(0xFF8CB9E3), blueTint = Color(0xFF1D334A), lav = Color(0xFFA6B9D9), lavTint = Color(0xFF243146),
    bar = Color(0xFF15212B), onBar = Color(0xFFEFF4F6), isDark = true,
    btnNavy = Color(0xFF26706B), btnTeal = Color(0xFF1D6B5B), btnRust = Color(0xFFA24541), btnBlue = Color(0xFF2B5B87),
    bgEnd = Color(0xFF0C1319),
    barEnd = Color(0xFF1B2C38),
    onBarMuted = Color(0xFFA6B9C7),
    barAccent = Color(0xFF8ED3CB),
    barSurface = Color(0x18FFFFFF),
    barBorder = Color(0x2E8EB2C6),
    navBg = Color(0xFF142029),
    navBorder = Color(0x298EB2C6),
    navActive = Color(0xFFEFF8F7),
    navInactive = Color(0xFF93A8B8),
    navIndicator = Color(0x337BC4BC),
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
