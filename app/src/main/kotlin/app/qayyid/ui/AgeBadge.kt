package app.qayyid.ui

import app.qayyid.S

/**
 * The age badge a row shows, or null when the row has no age to show.
 *
 * -1 is the sentinel for "nothing open" (Store.collectionRows and Store.aging both write it): a settled party, or one in credit. Rendered
 * through [S.daysAgo] it printed «اليوم» - today - on a row that may have been settled for months, which reads as activity that never
 * happened. A row with no open debt shows no badge at all, the same as a party with nothing outstanding.
 */
internal fun ageBadgeText(days: Long): String? = if (days < 0L) null else S.daysAgo(days)
