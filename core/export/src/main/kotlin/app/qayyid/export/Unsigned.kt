package app.qayyid.export

import app.qayyid.domain.EntryType
import app.qayyid.domain.Side

/**
 * Words instead of signs. No document and no screen prints a plus or a minus in front of a figure: direction is carried
 * by a column (debt or payment) or by a word beside the amount (who owes whom). Every exporter and every screen asks this
 * object, so the formats cannot drift apart.
 *
 * The balance words name the ROLE, not the reader: a statement is read by the merchant and by the customer, so it never
 * says "his" or "mine". A zero balance carries no word. Customer and supplier words never cross.
 *
 * The supplier's two closing words are the two phrases his card's header uses ([SUPPLIER_OWED] / [SUPPLIER_CREDIT], the
 * same constants the header is built from), so the statement under his account and the card above it say the same thing
 * in the same words. They replaced «عليك للمورد» and «لك عند المورد», which named the reader's side of the debt while the
 * card named the debt itself.
 */
object Unsigned : StatementWords {
    const val CUSTOMER_OWES = "دين عنده"
    const val CUSTOMER_CREDIT = "رصيد للعميل"
    const val SUPPLIER_OWED = "دين للمورد"
    const val SUPPLIER_CREDIT = "رصيد المورد"

    /** The summary line's label. A customer in credit is named as a balance, not as a debt; a supplier stays neutral. */
    const val CUSTOMER_OWED_SUMMARY = "باقي الدين عنده"
    const val CUSTOMER_CREDIT_SUMMARY = "رصيد العميل"
    const val SUPPLIER_SUMMARY = "باقي الرصيد"
    /** The supplier page names the direction too: what the shop still owes him, or what he holds for the shop. */
    const val SUPPLIER_OWED_SUMMARY = "باقي عليّ للمورد"
    const val SUPPLIER_CREDIT_SUMMARY = "رصيدك عند المورد"

    /** The short word a single row carries beside its running balance: a row says only that an amount is owed or held. */
    const val ROW_OWED = "دين عنده"
    const val ROW_CREDIT = "رصيد"
    /**
     * The same on a supplier's page. «عليك» and «لك» are gone (the owner's rule, 10 Dec): a supplier's row names the
     * direction as a debt, in the same two phrases the supplier's card headers use. [WE_OWE_SUPPLIER] is what the shop still
     * owes him; [SUPPLIER_OWES_US] is a surplus he holds, so the debt stands on him.
     */
    const val WE_OWE_SUPPLIER = "دين للمورد"
    const val SUPPLIER_OWES_US = "دين على المورد"

    /**
     * A row that stands the other way from the header above it, where the header states one direction and the row cannot
     * simply repeat it. «رصيد زائد» is the owner's phrase for a credit row under a debt header (10 Dec); «دين على العميل» and
     * «دين على المورد» are his for a debt row under a credit header. No row carries a minus sign: direction is a word.
     */
    const val ROW_EXCESS = "رصيد زائد"
    const val ROW_DEBT_ON_CUSTOMER = "دين على العميل"

    /** Column headers: the same words as the row types, so no reader can mistake them. */
    const val DEBT_COLUMN = "دين"
    /** A payment, named for what happened to the money rather than for the act (owner's order, 19 Dec 2026). A column header. */
    const val PAYMENT_COLUMN = "ما تم دفعه"
    /**
     * The act itself, as a noun: what a receipt prints in front of the amount and what a cancellation sentence names ("إلغاء قيد: دفعة").
     * A sentence is not a column header, and «إلغاء قيد: ما تم دفعه» is a clause where the entry type belongs (19 Dec 2026). The
     * supplier's own receipt keeps its longer phrase, [SUPPLIER_PAYMENT_ROW].
     */
    const val PAYMENT_WORD = "دفعة"
    /** The receipt line for a payment made to a supplier: the money left the till for him, so the receipt names him. */
    const val SUPPLIER_PAYMENT_ROW = "دفعة للمورد"
    /**
     * The running balance a row carries: the balance AFTER that movement, not the balance at the top of the page and not what is still
     * owed at the end. One constant used to be all three at once - a column header, a closing figure and a summary heading - so a reader
     * could not tell which figure he was looking at (19 Dec 2026). The role word in [BALANCE_WORD_COLUMN] is a third thing again: it
     * says whether the figure is owed or held, and it keeps its own words.
     */
    const val ROW_BALANCE_COLUMN = "الرصيد بعد الحركة"
    /** What is still owed at the end of the statement, and only that. */
    const val REMAINING = "المتبقي"
    /** The column and word for a cancellation row: it is neither a debt nor a payment and is in neither total. */
    const val CANCEL_COLUMN = "إلغاء"
    /** The two cancellation totals, each printed only when the statement has one of that kind. */
    const val CANCEL_DEBT_TOTAL = "إلغاء دين"
    const val CANCEL_PAYMENT_TOTAL = "إلغاء دفعة"
    const val BALANCE_WORD_COLUMN = "حالة الرصيد"

    /** The word for a balance (net effect: positive means the debt side is owed). Null at zero. */
    override fun balanceWord(side: Side, netMinor: Long): String? = when {
        netMinor == 0L -> null
        side == Side.RECEIVABLE -> if (netMinor > 0) CUSTOMER_OWES else CUSTOMER_CREDIT
        else -> if (netMinor > 0) SUPPLIER_OWED else SUPPLIER_CREDIT
    }

    /**
     * The word for a running balance on one row. Short on purpose: the summary says who owes whom, a row only says
     * whether the balance stands as an amount owed or as money held. Zero carries none.
     *
     * The side decides who is speaking. A customer's page names the party ([ROW_OWED], [ROW_CREDIT]); a supplier's page
     * names the debt the same way its card headers do ([WE_OWE_SUPPLIER], [SUPPLIER_OWES_US]).
     */
    override fun rowWord(side: Side, netMinor: Long): String? = when {
        netMinor == 0L -> null
        side == Side.RECEIVABLE -> if (netMinor > 0L) ROW_OWED else ROW_CREDIT
        else -> if (netMinor > 0L) WE_OWE_SUPPLIER else SUPPLIER_OWES_US
    }

    /** The label of the bottom line: what is still owed, or the credit the party holds. */
    override fun summaryLabel(side: Side, netMinor: Long): String = when {
        // A zero balance states no direction, so it keeps the neutral label on both pages.
        netMinor == 0L -> if (side == Side.PAYABLE) SUPPLIER_SUMMARY else CUSTOMER_OWED_SUMMARY
        side == Side.PAYABLE -> if (netMinor > 0) SUPPLIER_OWED_SUMMARY else SUPPLIER_CREDIT_SUMMARY
        netMinor < 0L -> CUSTOMER_CREDIT_SUMMARY
        else -> CUSTOMER_OWED_SUMMARY
    }

    override fun debtLabel(side: Side): String = StatementCsv.wording(side).debt

    override fun paymentLabel(side: Side): String = StatementCsv.wording(side).payment

    override val walletLabel: String = StatementCsv.WALLET_LABEL

    /** The figure without its sign. */
    fun magnitude(minor: Long): Long = if (minor < 0L) -minor else minor

    /** The word for an entry type as it is named inside a reversal label. */
    fun typeWord(type: EntryType): String = if (type == EntryType.DEBT) DEBT_COLUMN else PAYMENT_WORD

    /** "إلغاء قيد: دفعة 2026-03-09": a cancellation row says which entry it cancels, by type and date. */
    fun reversalLabel(targetType: EntryType?, targetDate: String?): String =
        if (targetType == null || targetDate == null) "إلغاء قيد" else "إلغاء قيد: " + typeWord(targetType) + " " + targetDate
}
