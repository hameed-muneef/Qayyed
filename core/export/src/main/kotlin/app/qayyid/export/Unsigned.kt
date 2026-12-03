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
 */
object Unsigned {
    const val CUSTOMER_OWES = "مستحق على العميل"
    const val CUSTOMER_CREDIT = "رصيد للعميل"
    const val SUPPLIER_OWED = "عليك للمورد"
    const val SUPPLIER_CREDIT = "لك عند المورد"

    /** The summary line's label. A customer in credit is named as a balance, not as a debt; a supplier stays neutral. */
    const val CUSTOMER_OWED_SUMMARY = "باقي الدين عنده"
    const val CUSTOMER_CREDIT_SUMMARY = "رصيد العميل"
    const val SUPPLIER_SUMMARY = "باقي الرصيد"
    /** The supplier page names the direction too: what the shop still owes him, or what he holds for the shop. */
    const val SUPPLIER_OWED_SUMMARY = "باقي عليّ للمورد"
    const val SUPPLIER_CREDIT_SUMMARY = "رصيدك عند المورد"

    /** The short word a single row carries beside its running balance: a row says only that an amount is owed or held. */
    const val ROW_OWED = "مستحق"
    const val ROW_CREDIT = "رصيد"

    /** Column headers: the same words as the row types, so no reader can mistake them. */
    const val DEBT_COLUMN = "دين"
    const val PAYMENT_COLUMN = "دفعة"
    const val BALANCE_COLUMN = "الرصيد"
    /** The column and word for a cancellation row: it is neither a debt nor a payment and is in neither total. */
    const val CANCEL_COLUMN = "إلغاء"
    /** The two cancellation totals, each printed only when the statement has one of that kind. */
    const val CANCEL_DEBT_TOTAL = "إلغاء دين"
    const val CANCEL_PAYMENT_TOTAL = "إلغاء دفعة"
    const val BALANCE_WORD_COLUMN = "حالة الرصيد"

    /** The word for a balance (net effect: positive means the debt side is owed). Null at zero. */
    fun balanceWord(side: Side, netMinor: Long): String? = when {
        netMinor == 0L -> null
        side == Side.RECEIVABLE -> if (netMinor > 0) CUSTOMER_OWES else CUSTOMER_CREDIT
        else -> if (netMinor > 0) SUPPLIER_OWED else SUPPLIER_CREDIT
    }

    /**
     * The word for a running balance on one row. Short on purpose: the summary says who owes whom, a row only says
     * whether the balance stands as an amount owed ([ROW_OWED]) or as money held ([ROW_CREDIT]). Zero carries none.
     */
    fun rowWord(netMinor: Long): String? = when {
        netMinor > 0L -> ROW_OWED
        netMinor < 0L -> ROW_CREDIT
        else -> null
    }

    /** The label of the bottom line: what is still owed, or the credit the party holds. */
    fun summaryLabel(side: Side, netMinor: Long): String = when {
        // A zero balance states no direction, so it keeps the neutral label on both pages.
        netMinor == 0L -> if (side == Side.PAYABLE) SUPPLIER_SUMMARY else CUSTOMER_OWED_SUMMARY
        side == Side.PAYABLE -> if (netMinor > 0) SUPPLIER_OWED_SUMMARY else SUPPLIER_CREDIT_SUMMARY
        netMinor < 0L -> CUSTOMER_CREDIT_SUMMARY
        else -> CUSTOMER_OWED_SUMMARY
    }

    /** The figure without its sign. */
    fun magnitude(minor: Long): Long = if (minor < 0L) -minor else minor

    /** The word for an entry type as it is named inside a reversal label. */
    fun typeWord(type: EntryType): String = if (type == EntryType.DEBT) DEBT_COLUMN else PAYMENT_COLUMN

    /** "إلغاء قيد: دفعة 2026-03-09": a cancellation row says which entry it cancels, by type and date. */
    fun reversalLabel(targetType: EntryType?, targetDate: String?): String =
        if (targetType == null || targetDate == null) "إلغاء قيد" else "إلغاء قيد: " + typeWord(targetType) + " " + targetDate
}
