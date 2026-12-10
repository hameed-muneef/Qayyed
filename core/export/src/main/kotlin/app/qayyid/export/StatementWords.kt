package app.qayyid.export

import app.qayyid.domain.Side

/**
 * The words a statement puts beside a figure: the word on one row, the word under the closing figure, and the label of
 * the closing line.
 *
 * This module owns the business vocabulary ([Unsigned]) and knows nothing about books. A book whose party is neither a
 * customer nor a supplier (the personal book) has its own two phrases for the two directions, and its own layer supplies
 * them by passing its own implementation: the writers here never ask which book they are drawing, so no book flag enters
 * this module and no exporter has to learn a second vocabulary. The three signatures are the ones [Unsigned] already
 * has, so the business book passes [Unsigned] itself and its output does not change by a character.
 */
interface StatementWords {
    /** The short word beside one row's running balance. Null at zero. */
    fun rowWord(side: Side, minor: Long): String?

    /** The word under the closing figure. Null at zero. */
    fun balanceWord(side: Side, minor: Long): String?

    /** The label of the closing line, which is never null: a zero balance still says what the line is. */
    fun summaryLabel(side: Side, minor: Long): String
}
