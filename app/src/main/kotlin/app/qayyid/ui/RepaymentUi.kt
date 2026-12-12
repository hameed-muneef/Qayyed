package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.domain.RepaymentBadge.State

/** The three badge words as a small pill. Colour is never the only signal: the word is always there. Customers only. */
@Composable
fun RepaymentChip(state: State, tag: String, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    val (bg, fg) = when (state) {
        State.COMMITTED -> t.tealTint to t.teal
        State.SLIGHT -> t.amberTint to t.amber
        else -> t.rustTint to t.rust
    }
    Text(S.badgeWord(state), color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(bg, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 1.dp)
            .semantics { contentDescription = S.badgeTitle + ": " + S.badgeWord(state) }.testTag(tag))
}

@Composable
fun RepaymentInfoDialog(onDismiss: () -> Unit) {
    QayyidDialog(onDismiss = onDismiss, title = S.badgeInfoLink,
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("badge_info_ok")) { Text(S.ok) } },
        dismissButton = {},
        content = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("badge_info")) { (if (isPersonalBook()) app.qayyid.P.badgeInfoLines else S.badgeInfoLines).forEach { Text(it, fontSize = 14.sp) } } })
}

/** Profile card for one currency: the word, the usual time and the oldest open debt. Shown only on customers. */
@Composable
fun RepaymentProfileBlock(rep: app.qayyid.data.Snapshot.Repayment, cur: String, onInfo: () -> Unit) {
    val t = LocalTokens.current
    val cleared = rep.habit.clearedCount
    val avg = rep.habit.avgDays
    Column(Modifier.testTag("badge_profile_$cur"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(S.badgeTitle, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        when {
            avg == null || cleared < 3 -> Text(S.badgeNoHistory, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("badge_none_$cur"))
            rep.state == null -> Text(S.badgeUsual(avg.toLong()), color = t.text, fontSize = 13.sp, modifier = Modifier.testTag("badge_usual_$cur"))
            else -> {
                RepaymentChip(rep.state, "badge_word_$cur")
                Text(S.badgeAvgLine(avg.toLong()), color = t.text, fontSize = 13.sp)
                rep.oldestOpenDays?.let { Text(S.badgeOldestLine(it), color = t.text, fontSize = 13.sp) }
            }
        }
        Text(S.badgeInfoLink, color = t.navy, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onInfo).padding(vertical = 6.dp).testTag("badge_info_link_$cur"))
    }
}
