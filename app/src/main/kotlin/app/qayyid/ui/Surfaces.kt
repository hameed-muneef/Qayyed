package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared surfaces for the inner screens (settings, licence, dialogs). Same palette and gradient as the home hero card; no strings, no logic. */

/** Gradient hero card, the home screen's net card style. [positive] swaps the violet-blue wash for a soft green one (an active plan). */
@Composable
fun HeroCard(modifier: Modifier = Modifier, positive: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(20.dp)
    val colors = when {
        positive && t.isDark -> listOf(Color(0xFF0E3B47), Color(0xFF0F5A52))
        positive -> listOf(Color(0xFFE3F4EA), Color(0xFFDDEFF6))
        t.isDark -> listOf(Color(0xFF0C2B66), Color(0xFF0E5A66))
        else -> listOf(Color(0xFFEBE3FC), Color(0xFFDDE8FE))
    }
    Column(
        modifier.fillMaxWidth()
            .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, shape, ambientColor = Color(0x206B17CD), spotColor = Color(0x286B17CD)))
            .background(Brush.linearGradient(colors), shape)
            .border(1.dp, if (t.isDark) Color(0x332DD4BF) else Color(0xFFE2DAF6), shape)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        content = content,
    )
}

/** Muted text on a hero card (the home screen uses the same light blue-grey in dark mode). */
@Composable
fun heroMuted(): Color = LocalTokens.current.let { if (it.isDark) Color(0xFFC9D6F2) else it.textSecondary }

/**
 * Teal for small text on a hero card. The plain dark teal (#4FD1BF) measures 4.19 to 4.30 against the hero gradients (below AA 4.5);
 * this lighter teal measures 5.5 to 5.6 at every gradient stop. Light mode keeps the normal teal (4.96 to 5.21, passes).
 */
@Composable
fun heroTeal(): Color = LocalTokens.current.let { if (it.isDark) Color(0xFF8DE8DA) else it.teal }

/** Small bold heading above a group of settings. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = LocalTokens.current.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(horizontal = 4.dp))
}

/** A soft card that groups related settings. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    Column(modifier.fillMaxWidth().softCard(t).padding(14.dp), content = content)
}

/** Rounded filter chips in the brand violet. */
@Composable
fun qChipColors(): SelectableChipColors {
    val t = LocalTokens.current
    return FilterChipDefaults.filterChipColors(selectedContainerColor = t.lavTint, selectedLabelColor = t.navy)
}

/** Outline for a chip: the unselected outline uses the secondary text colour (about 3:1 or better on the surface), the selected one the brand violet. */
@Composable
fun qChipBorder(selected: Boolean): androidx.compose.foundation.BorderStroke {
    val t = LocalTokens.current
    return FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = t.textSecondary, selectedBorderColor = t.navy)
}

/** Dialog with the app's rounded surface, token colours and bold title. Buttons are passed in so each caller keeps its own tags and actions. */
@Composable
fun QayyidDialog(
    onDismiss: () -> Unit, title: String,
    confirmButton: @Composable () -> Unit, dismissButton: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val t = LocalTokens.current
    AlertDialog(
        onDismissRequest = onDismiss, shape = RoundedCornerShape(24.dp),
        containerColor = t.surface, titleContentColor = t.text, textContentColor = t.text, tonalElevation = 0.dp,
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        text = content, confirmButton = confirmButton, dismissButton = dismissButton,
    )
}
