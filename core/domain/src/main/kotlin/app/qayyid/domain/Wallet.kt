package app.qayyid.domain

/**
 * Customer wallet: a customer's prepaid balance in one currency, derived at read time from the same rule the ledger
 * already applies to payments (Store.openDebts spreads through [CollectionReminders.fifoOpen]), so the wallet and the
 * collection list can never disagree about the same money.
 *
 * The rule, restated: a payment with NO live allocation rows is automatic. Its whole amount joins the pool and covers
 * the debts as they stand NOW, oldest first by (entryDate, createdAt, reference); what the pool does not spend is pool
 * credit. A payment WITH live rows is manual: its rows are its whole coverage, and its leftover is credit that never
 * spills onto other debts. An explicit wallet deposit is an automatic payment marked so the statement can say "deposit"; the balance math
 * does not distinguish it, because an ordinary unallocated payment is the same money under the same rule.
 *
 * Wallet balance = pool credit + manual credit. Conservation holds exactly:
 * balance = sum(open debts) - unallocated credit, where unallocated credit is this total.
 *
 * Nothing here can go negative: the pool spends at most itself, and a manual leftover is at most its payment.
 */
object Wallet {
    /** One debt or payment. [created] and [reference] carry the row's own, so a same-day tie follows the write order. */
    class Entry(val id: String, val amountMinor: Long, val date: String,
                val created: Long = 0L, val reference: String = id)
    class Alloc(val paymentId: String, val debtId: String, val amountMinor: Long)

    data class State(
        /** Unspent part of the automatic pool (explicit deposits and ordinary unallocated payments). */
        val poolCredit: Long,
        /** Leftover of manually placed payments, which stays credit and never spills. */
        val manualCredit: Long,
        /** (date, amountMinor) still open after the pool, oldest first. */
        val openDebts: List<Pair<String, Long>>,
    ) {
        /** The wallet balance shown to the merchant. */
        val total: Long get() = poolCredit + manualCredit
    }

    fun state(debts: List<Entry>, payments: List<Entry>, allocs: List<Alloc>): State {
        val fromPayment = HashMap<String, Long>()
        val toDebt = HashMap<String, Long>()
        for (a in allocs) {
            fromPayment[a.paymentId] = (fromPayment[a.paymentId] ?: 0L) + a.amountMinor
            toDebt[a.debtId] = (toDebt[a.debtId] ?: 0L) + a.amountMinor
        }
        var pool = 0L
        var manual = 0L
        for (p in payments) {
            val placed = fromPayment[p.id] ?: 0L
            if (placed == 0L) pool += p.amountMinor else manual += p.amountMinor - placed
        }
        val rows = debts.map {
            // Same rule as fifoOpen: a debt whose placements exceed it counts as nothing. Without the clamp here the
            // negative row also made poolSpent negative below, which invented credit the customer never paid in.
            CollectionReminders.FifoDebt(it.id, it.date, (it.amountMinor - (toDebt[it.id] ?: 0L)).coerceAtLeast(0L), it.created, it.reference)
        }
        val open = CollectionReminders.fifoOpen(rows, pool)
        val poolSpent = rows.sumOf { it.amountMinor } - open.sumOf { it.second }
        return State(pool - poolSpent, manual, open)
    }
}
