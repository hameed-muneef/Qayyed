package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.entryOrder
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side

/**
 * App path for manual payment allocation: what the allocation screen reads and saves.
 * Reads come straight from the stored rows (the only truth); saving replaces the payment's
 * whole distribution atomically through [LedgerRepository.replaceAllocations]. The unallocated
 * part of the payment is never given a row: it keeps spreading FIFO by (entryDate, createdAt, reference) on read,
 * exactly as an automatic payment's remainder does. Nothing here grows a debt: no interest,
 * no time-based charge, only rows that say which debt a payment covered.
 *
 * Blocking calls: call from a background dispatcher, like [Store].
 */
class PaymentAllocations(private val db: QayyidDatabase) {
    private val repo = LedgerRepository(db)
    private val dao = db.ledgerDao()

    /** One debt of the payment's account, with what this payment already has on it. */
    class DebtLine(
        val debtId: String,
        val reference: String,
        val date: String,
        val amountMinor: Long,
        /** Still open on the debt, counting every payment's rows (this payment's included). */
        val openMinor: Long,
        /** This payment's live rows to this debt. */
        val fromThisPayment: Long,
    )

    class View(
        val payment: LedgerEntryEntity,
        val reversed: Boolean,
        val lines: List<DebtLine>,
        /** Sum of the payment's live rows. */
        val allocatedTotal: Long,
        /** payment - allocatedTotal: the part that still spreads FIFO on read. */
        val unallocated: Long,
    )

    /** The payment and its account's debts, oldest first by (entryDate, createdAt, reference): the write path's order. */
    fun view(paymentId: String): Result<View> {
        val p = dao.entry(paymentId) ?: return Result.Err(LedgerError.UnknownEntry)
        if (p.type != "PAYMENT") return Result.Err(LedgerError.NotAPayment)
        val reversed = dao.isReversed(paymentId)
        val own = dao.activeAllocationsOfPayment(paymentId).groupBy { it.debtEntryId }.mapValues { (_, v) -> v.sumOf { it.amountMinor } }
        val lines = dao.activeEntries(p.partyId, p.side, p.currency, "DEBT")
            .sortedWith(entryOrder)
            .map { d ->
                DebtLine(d.id, d.reference, d.entryDate, d.amountMinor,
                    (d.amountMinor - dao.allocatedToDebt(d.id)).coerceAtLeast(0L), own[d.id] ?: 0L)
            }
        val allocated = own.values.sum()
        return Result.Ok(View(p, reversed, lines, allocated, p.amountMinor - allocated))
    }

    /**
     * Save a new distribution for an existing payment. Zero and negative entries mean "no row"
     * and are dropped here; everything else is checked by the repository, atomically.
     */
    fun save(paymentId: String, allocs: Map<String, Long>): Result<Unit> {
        val clean = allocs.filterValues { it > 0 }
        return repo.replaceAllocations(paymentId, clean.mapValues { (_, v) -> Minor(v) })
    }

    /**
     * Record a new payment with a hand-written distribution. Unlike [Store.addPayment] nothing is
     * auto-allocated beyond [allocs]: the rest stays unallocated and spreads FIFO on read.
     */
    fun recordPayment(partyId: String, side: Side, currency: String, amount: Long, note: String?, date: String, allocs: Map<String, Long>): Result<LedgerEntryEntity> {
        val used = repo.useCurrency(currency)
        if (used is Result.Err) return used
        val clean = allocs.filterValues { it > 0 }
        return repo.recordPayment(partyId, side, currency, Minor(amount), date, clean.mapValues { (_, v) -> Minor(v) }, note?.trim()?.ifEmpty { null })
    }
}
