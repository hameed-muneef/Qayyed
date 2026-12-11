package app.qayyid.data

/**
 * A cashbook entry as the audit log's before-image: the date, the kind, the category, the amount and the currency.
 *
 * The cashbook is a separate file that hard-deletes, and the ledger's log is the one place the merchant can look for what
 * happened to his book. This is the shape written there, so a deleted or added cash movement leaves a line naming the day, the
 * kind and the amount instead of nothing. Plain and pure, so a test can read it without a database.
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
