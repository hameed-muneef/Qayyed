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
        return when {
            now == Level.NONE -> null
            // Nothing is said twice, and nothing is said after the highest one.
            alreadyWarned == now || alreadyWarned == Level.PASSED -> null
            // Passed outranks the level it skipped: a line that jumped from 50% to 120% hears about the 120.
            now == Level.PASSED -> Level.PASSED
            // 80% only once, and only when nothing was said yet.
            now == Level.EIGHTY -> if (alreadyWarned == null) Level.EIGHTY else null
            else -> null
        }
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
