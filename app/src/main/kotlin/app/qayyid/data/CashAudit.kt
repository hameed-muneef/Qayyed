package app.qayyid.data

/**
 * Before/after images for manual cash movements and daily close revisions in the ledger audit log.
 */
object CashAudit {
    /** The stored fields that say what the movement was. Notes are kept as they are, trimmed. */
    fun before(e: CashEntry): String = obj(
        "date" to e.dateIso,
        "kind" to if (e.kind == CashKind.INCOME) "income" else "expense",
        "category" to e.category,
        "amount_minor" to e.amountMinor.toString(),
        "currency" to e.currency,
        "note" to (e.note ?: ""),
    )

    fun cancelled(e: CashEntry): String = obj(
        "date" to e.dateIso,
        "kind" to if (e.kind == CashKind.INCOME) "income" else "expense",
        "category" to e.category,
        "amount_minor" to e.amountMinor.toString(),
        "currency" to e.currency,
        "note" to (e.note ?: ""),
        "cancelled" to e.cancelled.toString(),
        "cancelled_at" to (e.cancelledAt?.toString() ?: ""),
    )

    fun closing(revision: CashCloseRevision): String = obj(
        "revision" to revision.revision.toString(),
        "closed_at" to revision.closedAt.toString(),
        "expected_minor" to revision.expectedBalanceMinor.toString(),
        "income_minor" to revision.incomeMinor.toString(),
        "expense_minor" to revision.expenseMinor.toString(),
        "customer_collections_minor" to revision.customerCollectionsMinor.toString(),
        "supplier_payments_minor" to revision.supplierPaymentsMinor.toString(),
        "counted_minor" to revision.countedMinor.toString(),
        "difference_minor" to revision.differenceMinor.toString(),
        "status" to revision.status.name,
        "note" to (revision.note ?: ""),
        "correction_reason" to (revision.correctionReason ?: ""),
        "transaction_fingerprint" to revision.transactionFingerprint,
    )

    private fun obj(vararg pairs: Pair<String, String>): String =
        pairs.joinToString(",", "{", "}") { (k, v) -> quote(k) + ":" + quote(v) }

    /** A JSON string with the four characters that would break it escaped. Latin digits stay as they are. */
    private fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> b.append("\\\"")
            '\\' -> b.append("\\\\")
            '\n' -> b.append("\\n")
            '\r' -> b.append("\\r")
            else -> if (c < ' ') b.append(" ") else b.append(c)
        }
        return b.append("\"").toString()
    }
}
