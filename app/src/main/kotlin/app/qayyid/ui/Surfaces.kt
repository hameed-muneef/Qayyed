package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared surfaces for the inner screens (settings, licence, dialogs). Same palette and gradient as the home hero card; no strings, no logic. */

/** Gradient hero card, the home screen's net card style. [positive] swaps the violet-blue wash for a soft green one (an active plan). */
@Composable
fun HeroCard(modifier: Modifier = Modifier, positive: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(20.dp)
    val colors = when {
        positive && t.isDark -> listOf(Color(0xFF214A59), Color(0xFF20615D))
        positive -> listOf(Color(0xFFE3F4EA), Color(0xFFDDEFF6))
        t.isDark -> listOf(Color(0xFF1C2F3B), Color(0xFF213C47))
        else -> listOf(Color(0xFFE6F1EF), Color(0xFFE4EEF3))
    }
    Column(
        modifier.fillMaxWidth()
            .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, shape, ambientColor = Color(0x141C2D3A), spotColor = Color(0x1E1C2D3A)))
            .background(Brush.linearGradient(colors), shape)
            .border(1.dp, if (t.isDark) Color(0x477BC4BC) else Color(0xFFCFE0DD), shape)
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

/** Item descriptor for an intact 2-column square tile grid; details open cleanly in a modal bottom sheet. */
/** The note under a card's figure: the one style it is drawn with and the one line count it may take. */
// Five: the estimate line names the day of the rate it used and wraps to two lines on the narrowest card, and the two facts under it (a
// currency with no rate, and a row too large to represent) are lines of their own. Four still clipped the last of them (run 49025314815).
internal const val NOTE_LINES = 5
private val NoteStyle = androidx.compose.ui.text.TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.Medium,
    lineHeight = 13.sp,
    // No font padding: the paragraph a font lays out otherwise carries the font's own space above the first line and below the last
    // (Tajawal adds 3.9px at 10sp), so three lines of a 13sp line height measured 42.9px inside a 39px slot and the third line was
    // cut. Without it the paragraph is exactly the three line boxes the style declares, which is what the slot reserves.
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
)

class SquareTileItem(
    val key: String,
    val expanded: Boolean,
    val content: @Composable (Modifier) -> Unit,
)

/** Always keeps square tiles symmetrically paired in 2-column rows so opening details never breaks grid alignment. */
fun LazyListScope.squareTileGrid(tiles: List<SquareTileItem>) {
    var i = 0
    while (i < tiles.size) {
        val left = tiles[i]
        val right = tiles.getOrNull(i + 1)
        if (right != null) {
            item(key = "pair_${left.key}_${right.key}") {
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) {
                    // Big phone font: one tile per row, so an amount gets the full width.
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        left.content(Modifier.fillMaxWidth())
                        right.content(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        left.content(Modifier.weight(1f))
                        right.content(Modifier.weight(1f))
                    }
                }
            }
            i += 2
        } else {
            item(key = "single_${left.key}") {
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) {
                    left.content(Modifier.fillMaxWidth())
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        left.content(Modifier.weight(1f))
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            i++
        }
    }
}

/** Direct-action square tile (e.g. Backup card or More menu item) matching CollapsibleCard square styling. */
@Composable
fun SquareActionTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    valueText: String? = null,
    valueColor: Color? = null,
    tint: Color? = null,
    borderColor: Color? = null,
    iconBg: Color? = null,
    heroGradient: List<Color>? = null,
    iconContent: @Composable () -> Unit,
) {
    val t = LocalTokens.current
    val valueColor = valueColor?.let { onCardColor(it) }
    val iconBg = if (!t.isDark && iconBg == Color(0x29FFFFFF)) null else iconBg
    val isHero = false
    val shape = RoundedCornerShape(22.dp)
    val resolvedBorder = borderColor ?: if (isHero) Color(0x3DFFFFFF) else t.border
    val cardMod = modifier
        .defaultMinSize(minHeight = 150.dp)
        .fillMaxHeight()
        .then(
            if (isHero) {
                Modifier
                    .shadow(if (t.isDark) 8.dp else 10.dp, shape, ambientColor = Color(0x33141E30), spotColor = Color(0x44141E30))
                    .clip(shape)
                    .background(Brush.linearGradient(heroGradient!!), shape)
                    .border(1.dp, resolvedBorder, shape)
            } else {
                Modifier
                    .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, shape, ambientColor = Color(0x101C2D3A), spotColor = Color(0x161C2D3A)))
                    .clip(shape)
                    .then(
                        if (tint != null) Modifier.background(Brush.verticalGradient(listOf(quietCardColor(), quietCardColor())), shape)
                        else Modifier.background(quietCardColor(), shape)
                    )
                    .border(1.dp, resolvedBorder, shape)
            }
        )
        .clickable(onClick = onClick)
        .padding(16.dp)
    val titleColor = if (isHero) Color(0xF0FFFFFF) else t.text
    val subColor = if (isHero) Color(0xCCE8EEFF) else t.text.copy(alpha = 0.82f)
    val indBg = if (isHero) Color(0x24FFFFFF) else t.bg.copy(alpha = 0.7f)
    val indBorder = if (isHero) Color(0x2EFFFFFF) else t.border.copy(alpha = 0.7f)
    val indFg = if (isHero) Color(0xE6FFFFFF) else t.navy

    Column(cardMod, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).background(iconBg ?: if (isHero) Color(0x29FFFFFF) else t.lavTint, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) { iconContent() }
            Box(
                Modifier
                    .size(28.dp)
                    .background(indBg, RoundedCornerShape(10.dp))
                    .border(1.dp, indBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = indFg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (!valueText.isNullOrBlank()) {
                Text(valueText, color = valueColor ?: titleColor, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
            }
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = subColor, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Tap-to-open square tile card: stays a clean 1:1 square inside the grid and presents
 * its detailed content inside a smooth native Material3 ModalBottomSheet when opened.
 */
@OptIn(ExperimentalMaterial3Api::class)
/**
 * The pale colours that were chosen for the dark hero gradients (mint, rose, sky, lilac, sand) are unreadable on the pale card in light mode (1.3 to 1.7:1).
 * In light mode map each one to the theme colour of the same hue family (teal, rust, navy, amber); dark mode keeps it unchanged.
 */
@Composable
internal fun onCardColor(c: Color): Color {
    val t = LocalTokens.current
    if (t.isDark) return c
    return when {
        c.red > c.green && c.red > c.blue && c.green < 0.75f -> t.rust
        c.red > 0.9f && c.green > 0.75f && c.red > c.blue && c.green > c.blue -> t.amber
        c.blue > c.green && c.blue > 0.9f -> t.navy
        else -> t.teal
    }
}

/** One calm, light card colour for every card (replaces the per-card tints and hero gradients). */
@Composable
internal fun quietCardColor(): Color = if (LocalTokens.current.isDark) Color(0xFF1F3029) else Color(0xFFEAF4EC)

/** One line of a card's figure area: its text, and the colour its own sign calls for (null keeps the card's colour). */
data class SummaryLine(val text: String, val color: Color? = null)

@Composable
fun CollapsibleCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    pageTag: String? = null,
    subtitle: String? = null,
    glyph: String? = null,
    glyphBg: Color? = null,
    glyphColor: Color? = null,
    summaryText: String? = null,
    /**
     * One line per currency when a card carries several balances: the first at the figure size, the rest a step down. Takes
     * the place of [summaryText], so a card passes one or the other, never both.
     */
    summaryLines: List<SummaryLine>? = null,
    /** How many currencies the card is not showing, as a short marker ("+2"). Null when everything fits. */
    summaryMore: String? = null,
    summaryColor: Color? = null,
    summaryNote: String? = null,
    summaryExclusions: String? = null,
    /** Content starts at the top instead of spreading to the bottom: two tiles in one row then put their figures at one height. */
    topAligned: Boolean = false,
    tint: Color? = null,
    borderColor: Color? = null,
    heroGradient: List<Color>? = null,
    heroSheet: Boolean = false,
    sheetGlyphBg: Color? = null,
    sheetGlyphColor: Color? = null,
    headerTag: String? = null,
    /**
     * The base for the open card's own header tags. A constant tag here would identify "a sheet header" rather than which card's
     * header, and the collapsed face behind the sheet already draws the same title, so a case reading it by text counts two nodes
     * (run 50476269993). Each caller that wants its header read from a test passes its own base.
     */
    sheetTagBase: String? = null,
    @Suppress("UNUSED_PARAMETER") squareWhenCollapsed: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalTokens.current
    // White glyphs and pale summary colours were made for the old dark hero faces; on the pale card in light mode they are invisible.
    val whiteGlyph = !t.isDark && glyphColor == Color.White
    val glyphBg = if (whiteGlyph) null else glyphBg
    val glyphColor = if (whiteGlyph) null else glyphColor
    val summaryColor = summaryColor?.let { onCardColor(it) }
    val isHero = false
    val useHeroSheet = false
    val shape = RoundedCornerShape(22.dp)
    val resolvedBorder = when {
        expanded && !isHero -> t.navy
        borderColor != null -> borderColor
        isHero -> if (t.isDark) Color(0x4793F0CE) else Color(0x30FFFFFF)
        else -> t.border
    }
    val cardMod = modifier
        .defaultMinSize(minHeight = 150.dp)
        .fillMaxHeight()
        .then(
            if (isHero) {
                Modifier
                    .shadow(if (t.isDark) 8.dp else 10.dp, shape, ambientColor = Color(0x28182C38), spotColor = Color(0x36182C38))
                    .clip(shape)
                    .background(Brush.linearGradient(heroGradient!!), shape)
                    .border(1.dp, resolvedBorder, shape)
            } else if (tint != null) {
                Modifier
                    .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, shape, ambientColor = Color(0x101C2D3A), spotColor = Color(0x161C2D3A)))
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(quietCardColor(), quietCardColor())), shape)
                    .border(if (expanded) 1.5.dp else 1.dp, resolvedBorder, shape)
            } else {
                Modifier
                    .then(if (t.isDark) Modifier else Modifier.shadow(4.dp, shape, ambientColor = Color(0x101C2D3A), spotColor = Color(0x161C2D3A)))
                    .clip(shape)
                    .background(quietCardColor(), shape)
                    .border(if (expanded) 1.5.dp else 1.dp, resolvedBorder, shape)
            }
        )
    val titleColor = if (isHero) Color(0xF0FFFFFF) else t.text
    val subColor = if (isHero) Color(0xCCE8EEFF) else t.text.copy(alpha = 0.82f)

    Column(
        cardMod
            .clickable(onClick = onToggle)
            .then(if (headerTag != null) Modifier.testTag(headerTag) else Modifier)
            .padding(16.dp),
        verticalArrangement = if (topAligned) Arrangement.Top else Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (glyph != null) {
                Box(
                    Modifier
                        .size(42.dp)
                        .background(glyphBg ?: t.lavTint, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(glyph, color = glyphColor ?: t.navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Spacer(Modifier.size(1.dp))
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = titleColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summaryLines.isNullOrEmpty()) {
                // Every currency the card holds, in the order the caller set: a merchant with two currencies sees both without
                // opening the card, and nothing is added up across them. Each line carries its own sign's colour, so a negative
                // amount is never printed in the colour of a positive one; the heading above is the caller's to neutralise.
                summaryLines.forEachIndexed { i, line ->
                    val c = line.color?.let { onCardColor(it) } ?: (summaryColor ?: titleColor)
                    // FitAmountText for every line, not an ellipsis: a figure that does not fit shrinks to the 9sp floor and is
                    // never cut with "...", which would be a number the merchant cannot read.
                    FitAmountText(line.text, c, if (i == 0) 17f else 14f, FontWeight.ExtraBold, Modifier.fillMaxWidth().testTag("summary_line_$i"))
                }
                if (!summaryMore.isNullOrBlank()) {
                    // The rest are in the card when it is open. A count, not a sentence: the wording for it is the owner's to
                    // choose, and this marker has to exist now so a fifth currency cannot vanish without a trace.
                    Text(summaryMore, color = subColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.testTag("summary_more"))
                }
            } else if (!summaryText.isNullOrBlank()) {
                // An amount stays on one line and shrinks to fit (never split or cut with "..."); other summaries wrap as before.
                val amountLike = summaryText.firstOrNull { it !in "+-\u2212\u2066\u2068" }?.isDigit() == true
                if (amountLike) {
                    FitAmountText(summaryText, summaryColor ?: titleColor, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth().testTag("summary_amount"))
                } else {
                    Text(
                        summaryText,
                        color = summaryColor ?: titleColor,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("summary_amount"),
                    )
                }
            }
            if (!summaryExclusions.isNullOrBlank()) {
                // These lines explain the figure immediately above; no line cap can hide a currency from its total.
                Text(summaryExclusions, color = subColor, style = NoteStyle, modifier = Modifier.testTag("summary_exclusions"))
            }
            if (!summaryNote.isNullOrBlank()) {
                // The lines under the figure that say what it is and what it leaves out, in small print: the same wording the rows
                // use. Three of them, because the estimate line and the name of a currency that could not be converted are two
                // different facts and the second one is the whole rule: a two-line cap cut «ريال سعودي» down to «ريال…» on a card.
                // minLines with maxLines: the note always takes the height of the three lines it is allowed, so the pair row's
                // intrinsic height cannot squeeze it to one clipped line whatever the width, the font scale or the screen. The note
                // only exists in the one-currency view, so the reserved height is confined to that mode.
                Text(
                    summaryNote,
                    color = subColor,
                    style = androidx.compose.material3.LocalTextStyle.current.merge(NoteStyle),
                    minLines = NOTE_LINES,
                    maxLines = NOTE_LINES,
                    overflow = TextOverflow.Ellipsis,
                    // minLines does not reach the pair row's intrinsic measurement, so the height is also set exactly, because an exact
                    // height has an exact intrinsic height and a minimum does not: NOTE_LINES of the style's own line height, from the
                    // same object the text draws with, so there is one number and no second one.
                    //
                    // One line is converted, then multiplied by three. Converting the total instead is what made the slot 39px at every
                    // font scale (measured on the device, run 48187082844: (13.sp * 3).toPx() is 39.0 at font scale 1.5): with
                    // non-linear font scaling active, TextUnit.toDp() runs the sp value through the font scale table (FontScaling.android
                    // .kt in compose-ui 1.7.5), and the table compresses large sp values, so 39sp comes back as 39dp while the three
                    // 13sp lines the text really draws come to 20px each. Each line is also rounded up on its own, the way the text
                    // engine rounds each line box: 13px at 1.0, 17px at 1.3, 20px at 1.5, so the slot is 39, 51 and 60.
                    modifier = Modifier.height(
                        with(androidx.compose.ui.platform.LocalDensity.current) {
                            val linePx = NoteStyle.lineHeight.toPx()
                            val reservePx = kotlin.math.ceil(linePx).toInt() * NOTE_LINES
                            val reserveDp = reservePx.toDp()
                            // TEMPORARY DIAGNOSTIC, removed once the 1.3 clamp is explained: the reserve in dp and the px it really
                            // becomes, because this is where a fraction of a pixel turns into a clipped note.
                            if (fontScale > 1.2f) {
                                android.util.Log.w(
                                    "QayyidNoteReserve",
                                    "fontScale=" + fontScale + " density=" + density + " reserveDp=" + reserveDp +
                                        " requestedPx=" + reservePx + " appliedPx=" + reserveDp.roundToPx() +
                                        " linePx=" + linePx + " slotPx=" + reservePx +
                                        " rawToPx=" + (NoteStyle.lineHeight * NOTE_LINES).toPx(),
                                )
                            }
                            reserveDp
                        },
                    ).testTag("summary_note"),
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = subColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (expanded) {
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        val dividerColor = if (useHeroSheet) Color(0x28FFFFFF) else t.border
        val closeBg = if (useHeroSheet) Color(0x24FFFFFF) else t.bg
        val closeBorder = if (useHeroSheet) Color(0x38FFFFFF) else t.border
        val closeFg = if (useHeroSheet) Color.White else t.text
        val handleColor = if (useHeroSheet) Color(0x4DFFFFFF) else t.border
        val sheetSubColor = if (useHeroSheet) Color(0xCCE8EEFF) else t.textSecondary

        // Close once: a second Back/tap during the exit cannot toggle the page open again.
        val closed = remember { booleanArrayOf(false) }
        // With the keyboard up the header shrinks (title one line, no subtitle) so the field and its results keep the room.
        val closeOnce: () -> Unit = { if (!closed[0]) { closed[0] = true; onToggle() } }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = closeOnce,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false),
        ) {
            val containerMod = if (useHeroSheet) {
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(heroGradient!!))
            } else {
                Modifier
                    .fillMaxSize()
                    .background(t.surface)
            }
            // Insets handle the keyboard; stop the window itself from panning up (that hid the header on API 36).
            val dialogView = androidx.compose.ui.platform.LocalView.current
            SideEffect {
                (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                    ?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
            val imeOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            Column((if (pageTag != null) containerMod.testTag(pageTag) else containerMod).statusBarsPadding().navigationBarsPadding().imePadding()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .testTag("page_back").clickable(onClick = closeOnce)
                            .padding(5.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(closeBg, RoundedCornerShape(12.dp))
                            .border(1.dp, closeBorder, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("→", color = closeFg, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    if (glyph != null) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .background(sheetGlyphBg ?: glyphBg ?: t.lavTint, RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(glyph, color = sheetGlyphColor ?: glyphColor ?: t.navy, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        // The open card's own header carries a tag: the collapsed face behind it draws the same title and subtitle, so a
                        // case that counted the text found two nodes (run 50476269993). This is the one on the sheet.
                        Text(
                            title,
                            color = if (useHeroSheet) Color.White else t.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = if (imeOpen) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag((sheetTagBase ?: "page") + "_title"),
                        )
                        if (!subtitle.isNullOrBlank() && !imeOpen) {
                            Text(
                                subtitle,
                                color = sheetSubColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag((sheetTagBase ?: "page") + "_subtitle"),
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    content()
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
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
