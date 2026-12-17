package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S

/**
 * Tall enough for about seven rows at the default text size and fewer at 2.0, short enough that the menu never covers
 * the whole 320x480 screen it opens on. The menu scrolls past this, it does not grow.
 */
internal val MENU_MAX_HEIGHT_DP = 264.dp

/**
 * The one currency field: a closed control that shows the chosen currency, and a list that opens under it to pick from.
 *
 * The owner asked for this on 15 Dec 2026: «اريد العملات تظهر على هيئة ليست مسدلة اليوزر ممكن يختار الذي يريده في كل
 * التبويبات اللي تحتاج اختيار العملة». Before this every surface drew its own horizontal row of chips, so the same
 * choice looked like eight different controls, and a book with many currencies pushed the chosen one off the screen edge.
 *
 * Three things decide whether it is usable, and each is answered here rather than left to a caller:
 *
 * - At 2.0 font the label wraps to two lines instead of clipping, the field grows with it, and the menu keeps its own
 *   scroll so a long list is never taller than the screen.
 * - The list is capped at [MENU_MAX_HEIGHT_DP] and scrolls inside that cap, so twelve currencies do not make a menu
 *   that runs off the bottom of a 320dp-wide phone.
 * - The menu is a popup window, not a child of the card that holds the field. A dropdown drawn inline inside a
 *   scrolling card would take the drag that the card needs; a popup never becomes part of that scroll.
 *
 * [fieldTag] and [itemTag] are the test handles. They keep the per-currency tag the chips used (`cur_SAR`,
 * `stmt_cur_ALL`), so a case that picked a currency only has to open the field first.
 */
@Composable
fun CurrencyDropdown(
    codes: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    fieldTag: String,
    itemTag: (String) -> String,
    modifier: Modifier = Modifier,
    // The closed field says the same name its menu says. It used to show the short form, so the menu offered «ريال يمني» and the
    // field answered «ر.ي» (owner's call, 17 Dec 2026). A bar that shares its line with a total still passes the short form.
    fieldLabel: (String) -> String = { S.currencyName(it) },
    itemLabel: (String) -> String = { S.currencyName(it) },
    compact: Boolean = false,
    enabled: Boolean = true,
    /** Full width for a form field; otherwise the field hugs its label, for a bar that shares the line. */
    fillWidth: Boolean = false,
) {
    val t = LocalTokens.current
    var open by remember { mutableStateOf(false) }
    // The field names the value the caller gave, even when that value is not among the options: the figures beside it are in
    // that currency, and labelling them with the first option's name is a false statement about money (the cashbook's
    // single-currency session base is app-wide, so a base that this book does not list is reachable by switching books). No
    // option is ticked in that case. A caller with nothing selected passes an empty string and the field says what it is for.
    val shown = selected
    val fieldShape = RoundedCornerShape(if (compact) 9.dp else 12.dp)
    val fieldText = if (shown.isEmpty()) S.currencyAddTitle else fieldLabel(shown)
    Box(modifier) {
        Row(
            (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .background(t.surface, fieldShape)
                .border(1.dp, if (open) t.navy else t.border, fieldShape)
                .clickable(enabled = enabled) { open = true }
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 5.dp else 9.dp)
                .testTag(fieldTag)
                .semantics { contentDescription = fieldText },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                fieldText,
                color = if (enabled) t.text else t.textSecondary,
                fontSize = if (compact) 12.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = if (fillWidth) Modifier.weight(1f) else Modifier,
            )
            Text("▾", color = t.textSecondary, fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier
                .widthIn(min = 168.dp, max = 300.dp)
                .heightIn(max = MENU_MAX_HEIGHT_DP)
                .background(t.surface)
                .testTag(fieldTag + "_menu"),
        ) {
            codes.forEach { code ->
                val sel = code == shown
                // A plain row rather than DropdownMenuItem: the stock item paints a band on the row that takes focus when the
                // list opens, and a band on the first row while the tick sits on another reads as two current currencies at
                // once. Nothing here paints a background; the tick and the weight of the text say which one is in use.
                // The popup gives its initial focus to the first focusable row, and Compose's default indication paints a state
                // layer for that focus: a grey band on the first row while the tick sits on the currency actually in use, which
                // reads as two current currencies at once (renders of 15 Dec, and it survived replacing DropdownMenuItem with a
                // plain Row, so the band was never the stock item's). The row paints nothing now; the tick and the weight of
                // the text are what say which currency is in use. The list closes on a tap, so no press feedback is lost that
                // the person needs.
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(
                            interactionSource = remember(code) { MutableInteractionSource() },
                            indication = null,
                        ) {
                            open = false
                            // Every pick reaches the caller, including a pick of the currency already chosen. Callers differ:
                            // the aging card collapses its open detail on a pick, the statement clears its action message, the
                            // wallet clears a typed amount and a field error - all of them on a re-pick too. Suppressing it here
                            // made those three silent (Fateh's review, 16 Dec), so the one place that must not act on a re-pick,
                            // the default-currency dropdown, carries its own comparison at its call site.
                            onSelect(code)
                        }
                        .heightIn(min = if (compact) 44.dp else 48.dp)
                        .padding(horizontal = 16.dp, vertical = if (compact) 9.dp else 12.dp)
                        .testTag(itemTag(code)),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        itemLabel(code),
                        color = if (sel) t.navy else t.text,
                        fontSize = if (compact) 13.sp else 15.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        softWrap = true,
                        // The name carries its own tag: a case that measures "the row" gets whatever the row measured, which
                        // is not the same thing as the name the person reads.
                        modifier = Modifier.weight(1f, fill = false).testTag(itemTag(code) + "_label"),
                    )
                    if (sel) Text("✓", color = t.navy, fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
