package app.qayyid.domain

/**
 * When a budget line has something to say to him: at 80% and again when it is passed, never a block, and once per line per period.
 *
 * The owner's decision (16 Dec, his words): warn at 80% and again when it is passed, never block, and the responsible person gets no
 * message - the alert comes to him. Two consequences follow, and both live here rather than in a screen:
 * - ONCE per line per period. A merchant who is told at every entry after 80% stops reading the warnings, so the second warning at
 *   82% is worse than none.
 * - A line that jumps straight past 100% warns at the passed level even though it never warned at 80%. The fact that matters is the
 *   one that is true now, not the one it skipped.
 *
 * Pure: given a line's figures and what has already been said this period, it answers "say this now, or say nothing". The memory is a
 * plain map that the caller stores, so nothing here reads a file or a clock.
 */
object BudgetWarnings {
    /** What a line's figures say, right now. [NONE] is below the first threshold. */
    enum class Level { NONE, EIGHTY, PASSED }

    /**
     * The level of one line's figures.
     *
     * The comparison is integer-only: spent * 10 against budgeted * 8 for 80%, and spent against budgeted for passed. No float, so
     * two phones cannot disagree about whether 7,999 of 10,000 is at the threshold. A line budgeted at nothing with anything spent on
     * it is passed, not a division by zero.
     */
    fun levelOf(spentMinor: Long, budgetedMinor: Long): Level {
        if (budgetedMinor <= 0L) return if (spentMinor > 0L) Level.PASSED else Level.NONE
        if (spentMinor >= budgetedMinor) return Level.PASSED
        // 80% exactly is at the threshold, not below it: 8,000 of 10,000 warns.
        return if (spentMinor * 10L >= budgetedMinor * 8L) Level.EIGHTY else Level.NONE
    }

    /**
     * The key that makes a warning once per line per period: the budget, the line's category, and the period's own dates. The period
     * is in the key, so a new month starts clean with nothing to clear.
     */
    fun key(budgetId: String, category: String, period: Budgets.Period): String =
        budgetId + "|" + category + "|" + period.start + ".." + period.end

    /**
     * What to say now, or null when there is nothing new. [alreadyWarned] is the highest level already said for this line this
     * period, or null when nothing has been said.
     */
    fun due(budgetId: String, category: String, period: Budgets.Period, spentMinor: Long, budgetedMinor: Long, alreadyWarned: Level?): Level? {
        val now = levelOf(spentMinor, budgetedMinor)
        // One warning per line per level per crossing, not one per period (S7, 22 Dec 2026). [alreadyWarned] is the level this line
        // stands at as the app last looked, so a line that falls back below a threshold is remembered lower and the next crossing
        // warns again - which is the difference between "he was told once in October" and "he is told each time he goes over".
        return if (now != Level.NONE && now > (alreadyWarned ?: Level.NONE)) now else null
    }

    /**
     * What to remember after looking at a line, whatever was said: its level now, or nothing at all when it is below both
     * thresholds. Storing the fall-back is what re-arms the warning, so a cancellation that takes a line back under its budget
     * does not silence it for the rest of the period.
     */
    fun remembered(now: Level): Level? = if (now == Level.NONE) null else now

    /**
     * The memory after a category is renamed: every line's key moves from [oldName] to [newName], and nothing else changes.
     *
     * The category is the middle segment of [key]. A rename that left the old key behind let the next run find a fresh one and
     * announce the same crossing twice - a line at 120% warned yesterday, he renames its category, and it warns again about the
     * same overspend (main's sweep, 22 Dec 2026). Where both keys exist, because a rename folded one line into another, the
     * further-along level wins: the fault being fixed is a repeat, so a level already said must not be said again.
     */
    fun renamed(entries: Map<String, Level>, oldName: String, newName: String): Map<String, Level> {
        val old = oldName.trim()
        val next = newName.trim()
        if (old.isEmpty() || next.isEmpty() || old == next) return entries
        val moved = LinkedHashMap<String, Level>()
        for ((entry, level) in entries) {
            val parts = entry.split("|")
            val nextKey = if (parts.size >= 3 && parts[1] == old) parts.toMutableList().also { it[1] = next }.joinToString("|") else entry
            val had = moved[nextKey]
            moved[nextKey] = if (had != null && had.ordinal >= level.ordinal) had else level
        }
        return moved
    }

    /** What has already been said, as one stored string: `key=LEVEL` pairs joined by `;`. Empty is "nothing said". */
    fun encode(warned: Map<String, Level>): String =
        warned.entries.filter { it.value != Level.NONE }.joinToString(";") { it.key + "=" + it.value.name }

    /** Reads [encode]. A pair this build does not understand is skipped rather than failing the whole memory. */
    fun decode(text: String): Map<String, Level> {
        if (text.isBlank()) return emptyMap()
        val out = HashMap<String, Level>()
        for (part in text.split(';')) {
            val i = part.lastIndexOf('=')
            if (i <= 0) continue
            val level = Level.values().firstOrNull { it.name == part.substring(i + 1) } ?: continue
            if (level == Level.NONE) continue
            out[part.substring(0, i)] = level
        }
        return out
    }
}
