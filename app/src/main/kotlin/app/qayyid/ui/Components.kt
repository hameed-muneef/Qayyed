package app.qayyid.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BigButton(text: String, tag: String, modifier: Modifier = Modifier, color: Color = LocalTokens.current.navy,
              onColor: Color = LocalTokens.current.onNavy, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = onColor),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SoftButton(text: String, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, LocalTokens.current.border),
        modifier = modifier.height(48.dp).testTag(tag),
    ) { Text(text, fontSize = 14.sp, color = LocalTokens.current.text, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().background(t.bar).padding(horizontal = 8.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            // In RTL the back arrow points right (towards the start).
            Box(Modifier.width(48.dp).height(48.dp).clickable(onClick = onBack).testTag("back"), contentAlignment = Alignment.Center) {
                Text("→", color = t.onBar, fontSize = 22.sp)
            }
        } else Spacer(Modifier.width(16.dp))
        Text(title, color = t.onBar, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(16.dp)).border(1.dp, t.border, RoundedCornerShape(16.dp)).padding(12.dp)) { content() }
}

/** Round badge with a glyph. */
@Composable
fun IconBadge(glyph: String, tint: Color, fg: Color, size: Int = 30, modifier: Modifier = Modifier) {
    Box(modifier.size(size.dp).background(tint, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        Text(glyph, color = fg, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Pastel stat card with a round icon badge (design direction A, Telegram 33194372). One line per currency, never summed. */
@Composable
fun SummaryCard(title: String, rows: List<Pair<String, Long>>, accent: Color, tint: Color, modifier: Modifier = Modifier, big: Boolean = false,
                glyph: String? = null, lineTag: ((String) -> String)? = null) {
    val t = LocalTokens.current
    Column(modifier.fillMaxWidth().background(tint, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}) {
        if (glyph != null) { IconBadge(glyph, t.surface.copy(alpha = 0.85f), accent, 26); Spacer(Modifier.height(6.dp)) }
        Text(title, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        Spacer(Modifier.height(2.dp))
        if (rows.isEmpty()) Text(formatMinor(0), color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        rows.forEach { (cur, v) ->
            val txt = formatMinor(v)
            // Long amounts get a smaller size instead of being cut off.
            val base = if (big) 24f else if (txt.length <= 9) 15f else if (txt.length <= 11) 13f else 11f
            // Shrinks until the amount fits its card, whatever the screen or font size (fixes clipped amounts).
            var sz by androidx.compose.runtime.remember(txt, base) { androidx.compose.runtime.mutableStateOf(base) }
            Row(Modifier.fillMaxWidth().let { m -> if (lineTag != null) m.testTag(lineTag(cur)) else m }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text(txt, color = accent, fontSize = sz.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f, fill = false),
                    onTextLayout = { r -> if (r.hasVisualOverflow && sz > 8f) sz -= 1f })
                Spacer(Modifier.width(6.dp))
                Text(if (big) app.qayyid.S.currencyName(cur) else app.qayyid.S.currencyShort(cur), color = t.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
fun EmptyState(text: String, actionText: String?, actionTag: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("📒", fontSize = 48.sp)
        Spacer(Modifier.height(12.dp))
        Text(text, color = LocalTokens.current.textSecondary, fontSize = 16.sp)
        if (actionText != null) { Spacer(Modifier.height(16.dp)); BigButton(actionText, actionTag, onClick = onAction) }
    }
}

/** Large in-app number pad (no system keyboard, no digit-locale surprises). Keys: 0-9, dot, backspace. */
@Composable
fun NumberPad(dot: Boolean = true, onKey: (String) -> Unit) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(if (dot) "." else "", "0", "⌫"))
    val t = LocalTokens.current
    // Digits keep their usual left-to-right grid even in a right-to-left screen.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.forEach { k ->
                    if (k.isEmpty()) { Spacer(Modifier.weight(1f)); return@forEach }
                    Box(
                        Modifier.weight(1f).height(48.dp).background(t.surface, RoundedCornerShape(14.dp))
                            .border(1.dp, t.border, RoundedCornerShape(14.dp)).clickable { onKey(k) }
                            .testTag(if (k == "⌫") "key_back" else if (k == ".") "key_dot" else "key_$k"),
                        contentAlignment = Alignment.Center,
                    ) { Text(k, fontSize = 24.sp, color = t.text, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
    }
}
