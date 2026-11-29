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
)

/** Light calm palette, approved by the owner (mock-e3, Telegram 33136471). `navy` is now the calm primary green used for buttons. */
val LightTokens = Tokens(
    navy = Color(0xFF3E9B78), onNavy = Color.White, teal = Color(0xFF2A7F5F), tealTint = Color(0xFFE3F4EA),
    rust = Color(0xFFB25D44), rustTint = Color(0xFFFCEBE4), amber = Color(0xFF8A6418), amberTint = Color(0xFFFFF4D6),
    bg = Color(0xFFF6F8F7), surface = Color.White, border = Color(0xFFE2E8E5),
    text = Color(0xFF26332E), textSecondary = Color(0xFF66746D), onTeal = Color.White, onRust = Color.White,
)
val DarkTokens = Tokens(
    navy = Color(0xFF8DB8EC), onNavy = Color(0xFF0B1620), teal = Color(0xFF4FD1BF), tealTint = Color(0xFF0F3A37),
    rust = Color(0xFFF4A28C), rustTint = Color(0xFF3A1D14), amber = Color(0xFFF2C66D), amberTint = Color(0xFF3A2C0B),
    bg = Color(0xFF0B1620), surface = Color(0xFF122230), border = Color(0xFF243A4E),
    text = Color(0xFFE8EEF4), textSecondary = Color(0xFFA9B8C7), onTeal = Color(0xFF06231F), onRust = Color(0xFF2A0E06),
    blue = Color(0xFF8DB8EC), blueTint = Color(0xFF16304A), lav = Color(0xFFB9ADEB), lavTint = Color(0xFF241F3D),
    bar = Color(0xFF0B1620), onBar = Color(0xFFE8EEF4),
)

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
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
