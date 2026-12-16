package app.qayyid.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BigButton(text: String, tag: String, modifier: Modifier = Modifier, color: Color = LocalTokens.current.btnNavy,
              onColor: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = onColor),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SoftButton(text: String, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val t = LocalTokens.current
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, t.border),
        modifier = modifier.heightIn(min = 48.dp).testTag(tag), // grows with a large font instead of clipping
    ) { Text(text, fontSize = 14.sp, color = if (enabled) t.text else t.textSecondary, fontWeight = FontWeight.SemiBold) }
}

val LocalOnOpenSettings = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

/**
 * The mode switch as the header shows it: the name of the book that is open now, the tap that moves to the other one, and the
 * sentence a refused switch leaves behind. MainActivity provides it once, for the routes that may show it; null means no chip, which
 * is how the first-run screens, the lock, the restore and backup flow, and the screens that hold an unsaved draft stay out of it.
 */
class ModeChip(val book: String, val onSwitch: () -> Unit, val refusal: String?)

val LocalModeChip = androidx.compose.runtime.compositionLocalOf<ModeChip?> { null }

/**
 * Asks before a form's typing is thrown away. [dirty] is true only when something was actually typed, so an untouched form closes
 * as it always did. The returned function runs [proceed] at once on a clean form, and after a confirm on a dirty one. One guard per
 * form covers every exit it has: the back arrow, the system back gesture, the gear in the bar, and the mode switch in the bar (both of
 * the bar's controls go through it in [GuardedExit]).
 */
@Composable
fun rememberLeaveGuard(dirty: Boolean): (proceed: () -> Unit) -> Unit {
    var ask by remember { androidx.compose.runtime.mutableStateOf(false) }
    var pending by remember { androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null) }
    if (ask) QayyidDialog(
        onDismiss = { ask = false; pending = null }, title = app.qayyid.S.unsavedTitle,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { ask = false; val p = pending; pending = null; p?.invoke() }, modifier = Modifier.testTag("leave_unsaved")) { Text(app.qayyid.S.leaveUnsaved) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { ask = false; pending = null }, modifier = Modifier.testTag("keep_editing")) { Text(app.qayyid.S.keepEditing) }
        },
        content = { Text(app.qayyid.S.unsavedBody, modifier = Modifier.testTag("unsaved_body")) },
    )
    return { proceed -> if (dirty) { pending = proceed; ask = true } else proceed() }
}

/**
 * Wraps a form so every control in its bar that leaves the screen goes through the same guard as its back arrow. Two of them do: the
 * gear, which pushes Settings, and the mode switch, which opens the other book and clears the stack behind it. Both dispose the form,
 * so both used to throw typing away without asking. The guard is the form's own [rememberLeaveGuard], which means the switch raises the
 * same dialog the back arrow does and not a second copy of it, and a clean form still switches in one tap with no question.
 */
@Composable
fun GuardedExit(guard: (proceed: () -> Unit) -> Unit, content: @Composable () -> Unit) {
    val open = LocalOnOpenSettings.current
    val chip = LocalModeChip.current
    androidx.compose.runtime.CompositionLocalProvider(
        LocalOnOpenSettings provides open?.let { o -> { guard(o) } },
        LocalModeChip provides chip?.let { c -> ModeChip(c.book, { guard(c.onSwitch) }, c.refusal) },
    ) { content() }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?) {
    TopBar(title = title, onBack = onBack, subtitle = null, trailing = null)
}

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String?,
    trailing: (@Composable () -> Unit)? = null,
    // Only the screens whose title cannot fit at the largest system text ask for this: the bar then drops the app pill (a name, not a
    // control) so the title gets its width and keeps its size. The settings shortcut stays at every size, and the flag is off by
    // default so every other bar is untouched.
    hideChromeAtLargeText: Boolean = false,
) {
    val t = LocalTokens.current
    val onOpenSettings = LocalOnOpenSettings.current
    val showSettings = onOpenSettings != null && title != app.qayyid.S.settings
    // At the largest system text the bar keeps only the back arrow and the title: the app pill and the settings shortcut took about
    // a third of a 320dp bar, and a 22-character title at twice the type then wrapped and still ellipsised («توزيع الدفعة على
    // الديون» read «توزيع الدفعة…», run 49336364058). The settings shortcut is on More either way, and the pill only names the app.
    // Nothing is shrunk: the title keeps the size the merchant chose and gets the width instead.
    val bigFontBar = hideChromeAtLargeText && androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
    val logoShape = RoundedCornerShape(11.dp)
    val logoBg = if (t.isDark) Color(0x26C4A5FF) else Color(0xFFF2EEFF)
    val logoBorder = if (t.isDark) Color(0x47C4A5FF) else Color(0x55FFFFFF)
    @Composable
    fun SettingsActionButton() {
        val btnShape = RoundedCornerShape(12.dp)
        Box(
            Modifier.size(38.dp)
                .background(t.barSurface, btnShape)
                .border(1.dp, t.barBorder, btnShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { onOpenSettings?.invoke() })
                .semantics { contentDescription = app.qayyid.S.settings }
                .testTag("topbar_settings"),
            contentAlignment = Alignment.Center,
        ) {
            NavGlyph("settings", t.onBar, false)
        }
    }
    // The switch sits under the bar rather than inside it. On a 320dp screen at twice the font size the bar's own row is already a
    // back arrow, the title, the app pill and the settings button; a fourth control in it squeezes the title to nothing. A row of its
    // own keeps the book's whole name readable on every screen that has a header, and costs one line of height. The refusal sentence
    // goes under it, in the same place it had on Home, so a refused switch is reported wherever it was attempted.
    @Composable
    fun ModeChipRow() {
        val chip = LocalModeChip.current ?: return
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Box(
                Modifier
                    .background(t.barSurface, RoundedCornerShape(12.dp))
                    .border(1.dp, t.border, RoundedCornerShape(12.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = chip.onSwitch)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("mode_switch"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chip.book, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("mode_line"),
                    )
                    Text("  ⇄", color = t.textSecondary, fontSize = 12.sp)
                }
            }
            if (chip.refusal != null) Text(
                chip.refusal, color = t.rust, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).testTag("mode_switch_refused"),
            )
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(t.bar, t.barEnd)))
                .drawBehind {
                    drawLine(t.barBorder, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx())
                }
                .padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 58.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onBack != null) {
                // In RTL the back arrow points right (towards the start).
                Box(Modifier.size(42.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBack)
                    .semantics { contentDescription = app.qayyid.S.back }.testTag("back"), contentAlignment = Alignment.Center) {
                    Text("→", color = t.onBar, fontSize = 22.sp, modifier = Modifier.clearAndSetSemantics {}) // the arrow glyph is not read; the box says "back"
                }
                // Two lines rather than a cut word: «الصندوق والمصروفات» does not fit beside the back arrow, the app pill and the
                // settings button on a 320dp screen, and one line turned it into «الصندوق والـ...». The bar grows by a line only
                // when a title actually wraps.
                Text(
                    title,
                    color = t.onBar,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // Tagged so a screen can assert that the title is not ellipsised at the largest system text: a bar that cut a word
                    // still reports a title node that is "shown", which is what the 2.0 allocation picture got past (run 49336364058).
                    modifier = Modifier.weight(1f).testTag("topbar_title"),
                )
                if (!bigFontBar) {
                    Row(
                        Modifier.background(t.barSurface, RoundedCornerShape(10.dp))
                            .border(1.dp, t.barBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier.size(20.dp).background(logoBg, RoundedCornerShape(6.dp)).padding(2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(app.qayyid.R.drawable.logo_icon), contentDescription = app.qayyid.S.appName, modifier = Modifier.fillMaxSize())
                        }
                        Text(app.qayyid.S.appName, color = t.onBar, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                }
                // The settings shortcut stays at every text size: it is the one control in the bar a merchant may need, and taking it
                // away on a screen he reached by tapping would be a loss with nothing in its place. Only the app pill gives way.
                if (showSettings) SettingsActionButton()
            } else {
                Box(
                    Modifier.size(38.dp)
                        .background(logoBg, logoShape)
                        .border(1.dp, logoBorder, logoShape)
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(app.qayyid.R.drawable.logo_icon), contentDescription = app.qayyid.S.appName, modifier = Modifier.fillMaxSize())
                }
                if (title == app.qayyid.S.appName) {
                    Column(Modifier.weight(1f)) {
                        Text(app.qayyid.S.appName, color = t.onBar, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, color = t.onBarMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(app.qayyid.S.appName, color = t.barAccent, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        Box(Modifier.width(1.dp).height(18.dp).background(t.barBorder))
                        Text(title, color = t.onBar, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (trailing != null) trailing()
                if (showSettings) SettingsActionButton()
            }
        }
        ModeChipRow()
    }
}

/** Calm card surface: rounded corners, crisp hairline frame, and soft layered elevation. */
fun Modifier.softCard(t: Tokens, radius: Int = 22): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val shadowed = if (t.isDark) this else this.shadow(6.dp, shape, ambientColor = Color(0x14121833), spotColor = Color(0x1A1E1B4B))
    return shadowed.background(t.surface, shape).border(1.dp, t.border, shape)
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.fillMaxWidth().softCard(t).padding(16.dp)) { content() }
}

/** Squircle badge with a glyph and subtle tonal ring. */
@Composable
fun IconBadge(glyph: String, tint: Color, fg: Color, size: Int = 34, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.size(size.dp).clearAndSetSemantics {}.background(tint, shape).border(1.dp, fg.copy(alpha = 0.18f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = fg, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Tonal stat card with a subtle semantic wash, refined accent hairline frame, and squircle icon badge. One line per currency, never summed. */
@Composable
fun SummaryCard(title: String, rows: List<Pair<String, Long>>, accent: Color, tint: Color, modifier: Modifier = Modifier, big: Boolean = false,
                glyph: String? = null, lineTag: ((String) -> String)? = null) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(22.dp)
    val washBottom = if (t.isDark) Color(0xFF1F3029) else Color(0xFFEAF4EC)
    val frameColor = accent.copy(alpha = if (t.isDark) 0.28f else 0.22f)
    val cardMod = modifier.fillMaxWidth()
        .then(if (t.isDark) Modifier else Modifier.shadow(6.dp, shape, ambientColor = Color(0x14121833), spotColor = Color(0x1A1E1B4B)))
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(washBottom, washBottom)), shape)
        .border(1.dp, frameColor, shape)
        .padding(horizontal = 15.dp, vertical = 14.dp)
        .semantics(mergeDescendants = true) {}
    Column(cardMod) {
        if (glyph != null) { IconBadge(glyph, tint, accent, 32); Spacer(Modifier.height(8.dp)) }
        Text(title, color = t.text.copy(alpha = 0.82f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        Spacer(Modifier.height(3.dp))
        if (rows.isEmpty()) Text("—", color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        rows.forEach { (cur, v) ->
            val txt = formatMinor(v, cur)
            // Long amounts get a smaller size instead of being cut off.
            val base = if (big) 26f else if (txt.length <= 9) 18f else if (txt.length <= 11) 15f else 12f
            // Shrinks until the amount fits its card, whatever the screen or font size (fixes clipped amounts).
            var sz by androidx.compose.runtime.remember(txt, base) { androidx.compose.runtime.mutableStateOf(base) }
            Row(Modifier.fillMaxWidth().let { m -> if (lineTag != null) m.testTag(lineTag(cur)) else m }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text(txt, color = accent, fontSize = sz.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f, fill = false),
                    onTextLayout = { r -> if (r.hasVisualOverflow && sz > 8f) sz -= 1f })
                Spacer(Modifier.width(6.dp))
                Text(if (big) app.qayyid.S.currencyName(cur) else app.qayyid.S.currencyShort(cur), color = t.text.copy(alpha = 0.82f), fontSize = 11.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
fun EmptyState(text: String, actionText: String?, actionTag: String, onAction: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        // A soft violet disc behind the glyph, the same wash as the home hero card.
        Box(Modifier.size(96.dp).background(androidx.compose.ui.graphics.Brush.linearGradient(
            if (t.isDark) listOf(Color(0xFF0C2B66), Color(0xFF0E5A66)) else listOf(Color(0xFFEBE3FC), Color(0xFFDDE8FE))), androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) { Text("📒", fontSize = 44.sp) }
        Spacer(Modifier.height(16.dp))
        Text(text, color = t.textSecondary, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (actionText != null) { Spacer(Modifier.height(20.dp)); BigButton(actionText, actionTag, onClick = onAction) }
    }
}

/** Large in-app number pad (no system keyboard, no digit-locale surprises). Keys: 0-9, dot, backspace. */
@Composable
fun NumberPad(dot: Boolean = true, compact: Boolean = false, onKey: (String) -> Unit) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(if (dot) "." else "", "0", "⌫"))
    val t = LocalTokens.current
    // [compact] takes the height out of the gaps between the rows, never out of a key: at the largest system text the keys are already
    // at their 48.dp floor, and a smaller target is the one thing a merchant on large text cannot afford (run 49388308560).
    val rowGap = if (compact) 2.dp else 6.dp
    val padPad = if (compact) 2.dp else 4.dp
    // Digits keep their usual left-to-right grid even in a right-to-left screen.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = padPad), verticalArrangement = Arrangement.spacedBy(rowGap)) {
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.forEach { k ->
                    if (k.isEmpty()) { Spacer(Modifier.weight(1f)); return@forEach }
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).background(t.surface, RoundedCornerShape(14.dp))
                            .border(1.dp, t.border, RoundedCornerShape(14.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { onKey(k) }
                            .then(if (k == "⌫") Modifier.semantics { contentDescription = app.qayyid.S.deleteDigit } else Modifier)
                            .testTag(if (k == "⌫") "key_back" else if (k == ".") "key_dot" else "key_$k"),
                        contentAlignment = Alignment.Center,
                    ) { Text(k, fontSize = 24.sp, color = t.text, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
    }
}

/** One consistent line-icon set for the bottom bar (owner: cleaner, modern, no emoji). 24x24 grid, round caps. */
@Composable
fun NavGlyph(kind: String, color: Color, selected: Boolean) {
    val paths = when (kind) {
        "home" -> listOf("M3 11 L12 3 L21 11", "M5 10 V20 H10 V14 H14 V20 H19 V10")
        "users" -> listOf("M2.5 20 C2.5 16.4 5.4 14 9 14 C12.6 14 15.5 16.4 15.5 20", "M16 5 A3.3 3.3 0 0 1 16 11.2", "M18 14.5 C20 15.2 21.5 17 21.5 20")
        "truck" -> listOf("M2 6 H14 V16 H2 Z", "M14 9 H18 L21 12 V16 H14")
        // One person and an arrow leaving them: the personal book's «له دين» side, where a truck would read as shipping. Drawn in the same
        // 24dp box and stroke as the rest of this set - no icon dependency is added.
        "personArrow" -> listOf("M2.5 20 C2.5 16.4 5.4 14 9 14 C12.6 14 15.5 16.4 15.5 20", "M16.5 9 H21.5", "M19.5 7 L21.5 9 L19.5 11")
        // The same person, mirrored, with the arrow arriving at him: the other side of the debt. Only the arrow's direction and side differ
        // from "personArrow", so the two tabs read as one pair.
        "personArrowIn" -> listOf("M21.5 20 C21.5 16.4 18.6 14 15 14 C11.4 14 8.5 16.4 8.5 20", "M2.5 9 H7.5", "M5.5 6.5 L7.5 9 L5.5 11.5")
        "bell" -> listOf("M6 16 V11 A6 6 0 0 1 18 11 V16 L19.5 18 H4.5 Z", "M10 21 H14")
        "calendar" -> listOf("M4 6 H20 V20 H4 Z", "M4 10 H20", "M8 3 V7", "M16 3 V7", "M8 14 H10", "M14 14 H16")
        "cashbook" -> listOf("M3 6 H21 V19 H3 Z", "M3 10 H21", "M15 14 H19")
        "search" -> listOf("M15.5 15.5 L20 20")
        "backup" -> listOf("M7 18 H17 A4 4 0 0 0 17.5 10 A5.5 5.5 0 0 0 6.8 9.2 A4 4 0 0 0 7 18 Z", "M12 11 V16", "M9.5 13.5 L12 11 L14.5 13.5")
        "rates" -> listOf("M4 9 H18", "M14.5 5.5 L18 9 L14.5 12.5", "M20 15 H6", "M9.5 11.5 L6 15 L9.5 18.5")
        "license" -> listOf("M12 3 L14.7 8.5 L20.8 9.4 L16.4 13.6 L17.4 19.6 L12 16.8 L6.6 19.6 L7.6 13.6 L3.2 9.4 L9.3 8.5 Z")
        "security" -> listOf("M12 3 L19 6 V11 C19 15.8 16 19.3 12 21 C8 19.3 5 15.8 5 11 V6 Z", "M9.5 12 L11.2 13.8 L14.8 10")
        "settings" -> listOf("M4 7 H13", "M17 7 H20", "M4 12 H7", "M11 12 H20", "M4 17 H14", "M18 17 H20")
        // Three bars on a baseline: a budget is a set of headings with an amount against each.
        "budgets" -> listOf("M4 20 H20", "M7.5 20 V12", "M12 20 V7", "M16.5 20 V15")
        "about" -> listOf("M12 11 V16")
        else -> emptyList()
    }
    // A Canvas draws in absolute coordinates and is never mirrored by the layout direction: each arrow comes from the debt's own
    // side, so the pair reads the same in Arabic and in any other direction. The tag names the glyph so a test can prove it.
    androidx.compose.foundation.Canvas(Modifier.size(24.dp).testTag("glyph_$kind")) {
        val k = size.width / 24f
        val st = androidx.compose.ui.graphics.drawscope.Stroke(width = (if (selected) 2f else 1.7f) * k, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) =
            drawCircle(color, r * k, androidx.compose.ui.geometry.Offset(cx * k, cy * k), style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else st)
        val parser = androidx.compose.ui.graphics.vector.PathParser()
        paths.forEach { d ->
            val p = parser.parsePathString(d).toPath()
            p.transform(androidx.compose.ui.graphics.Matrix().apply { scale(k, k) })
            drawPath(p, color, style = st)
        }
        when (kind) {
            "users" -> circle(9f, 8f, 3.5f)
            "truck" -> { circle(6.5f, 17.5f, 1.8f); circle(17f, 17.5f, 1.8f) }
            "personArrow" -> circle(9f, 8f, 3.5f)
            "personArrowIn" -> circle(15f, 8f, 3.5f)
            "more" -> { circle(5f, 12f, 1.4f, true); circle(12f, 12f, 1.4f, true); circle(19f, 12f, 1.4f, true) }
            "search" -> circle(10.5f, 10.5f, 6f)
            "settings" -> { circle(15f, 7f, 2f); circle(9f, 12f, 2f); circle(16f, 17f, 2f) }
            "about" -> { circle(12f, 12f, 9f); circle(12f, 8f, 1f, true) }
        }
    }
}

@Composable
fun CalendarGlyph(color: Color) {
    NavGlyph("calendar", color, false)
}

@Composable
fun SearchGlyph(color: Color) {
    NavGlyph("search", color, false)
}

/** An amount that shrinks until it fits its line (never clipped), whatever the phone font size. Same idea as the summary cards. */
@Composable
fun FitAmountText(txt: String, color: Color, startSp: Float, weight: FontWeight, modifier: Modifier = Modifier, minSp: Float = 9f, strike: Boolean = false) {
    var sz by androidx.compose.runtime.remember(txt, startSp) { androidx.compose.runtime.mutableStateOf(startSp) }
    Text(
        txt, color = color, fontSize = sz.sp, fontWeight = weight, maxLines = 1, softWrap = false,
        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        textDecoration = if (strike) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
        modifier = modifier,
        onTextLayout = { r -> if (r.hasVisualOverflow && sz > minSp) sz -= 1f },
    )
}

/** Amount plus currency name. At big font sizes the name goes under the amount, so it cannot take width the amount needs. */
@Composable
fun AmountWithCurrency(
    txt: String, color: Color, startSp: Float, currencyName: String, nameColor: Color, nameSp: Float,
    nameWeight: FontWeight = FontWeight.SemiBold, modifier: Modifier = Modifier,
) {
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) {
        Column(modifier.fillMaxWidth()) {
            FitAmountText(txt, color, startSp, FontWeight.ExtraBold, Modifier.fillMaxWidth())
            Text(currencyName, color = nameColor, fontSize = nameSp.sp, fontWeight = nameWeight, maxLines = 1, softWrap = false)
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            FitAmountText(txt, color, startSp, FontWeight.ExtraBold, Modifier.weight(1f, fill = false))
            Text(currencyName, color = nameColor, fontSize = nameSp.sp, fontWeight = nameWeight, maxLines = 1, softWrap = false)
        }
    }
}
