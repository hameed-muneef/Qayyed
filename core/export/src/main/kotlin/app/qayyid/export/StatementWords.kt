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
 *
 * Why a value handed in rather than a `personal: Boolean` read inside: an exporter here is a pure function of a book's
 * rows, and it has to stay testable without a book being open. A flag would make every writer ask which book is current,
 * and then a test of the business file would have to answer a question it does not have, and a caller that forgot the flag
 * would quietly print the wrong book's words. Passing the vocabulary keeps the choice at the layer that already knows the
 * book and keeps the function pure. The writers here default the parameter to the business vocabulary so the business files
 * read as they always did, and every app-layer caller passes the book's own words; the book guard test asserts, surface by
 * surface, that the words each one draws are the right book's. (Dropping the defaults so a forgotten book cannot compile is
 * the stronger guard and is queued; it touches every existing call and does not belong in this commit.)
 */
interface StatementWords {
    /**
     * The label a debt row carries in the البيان column, and [paymentLabel] for a payment row.
     *
     * The business book names the reader's side of each («دين عنده», «دفع لي» on a customer's page); a book whose party is
     * neither a customer nor a supplier says only what the row is («دين», «دفعة»), the same neutral column words its
     * headers already use. The closing line of the same document was in the personal pair while these labels were in the
     * business book's, so one personal statement described the same account two ways.
     */
    fun debtLabel(side: Side): String

    fun paymentLabel(side: Side): String

    /** The second line of the bottom block, for a party who holds money with the shop. */
    val walletLabel: String

    /** The short word beside one row's running balance. Null at zero. */
    fun rowWord(side: Side, minor: Long): String?

    /** The word under the closing figure. Null at zero. */
    fun balanceWord(side: Side, minor: Long): String?

    /** The label of the closing line, which is never null: a zero balance still says what the line is. */
    fun summaryLabel(side: Side, minor: Long): String
}
