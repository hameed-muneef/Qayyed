package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.domain.StatementPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * A statement for a closed period is a document the merchant may already have printed or sent. Cancelling an entry
 * later must not rewrite it: on 31 January the payment was standing, so the January file must not call it cancelled and
 * the wallet it prints must still count it. The cancellation is dated 10 February, so a February statement, and the
 * whole-book statement, do say so.
 *
 * Balances were already date-aware (the reversal row carries its own date and effect); what drifted was the "cancelled"
 * mark and the wallet, which looked at every cancellation ever made. Every path is covered: single and combined, in
 * CSV, text and Excel; both PDF paths take their set from [StatementExport.reversedAsOf], which is asserted directly
 * (the PDF canvas needs Robolectric, see StatementPdfWalletTest for the rendered checks).
 */
class StatementPeriodCancellationTest {
    private val party = PartyEntity("ali", "علي محمد", null, true, false, null, 1L)

    private fun entry(id: String, type: String, amount: Long, effect: Long, date: String, reverses: String? = null, purpose: String = "") =
        LedgerEntryEntity(id, "R-$id", type, "ali", Side.RECEIVABLE.name, "YER", amount, effect, date, null, null, 1L, reverses, null, "t", purpose)

    /** 1,000 owed; 1,500 deposited on 10 Jan; that deposit cancelled on 10 Feb. */
    private val snap = Snapshot(null, listOf("YER"), listOf(party), listOf(
        entry("d1", "DEBT", 100_000, 100_000, "2026-01-02"),
        entry("p1", "PAYMENT", 150_000, -150_000, "2026-01-10", purpose = "wallet_deposit"),
        entry("r1", "REVERSAL", 150_000, 150_000, "2026-02-10", reverses = "p1"),
    ))
    private val january = StatementPeriod.Period("2026-01-01", "2026-01-31")
    private val february = StatementPeriod.Period("2026-02-01", "2026-02-28")
    private val cancelled = "ملغى"

    private fun text(f: StatementFile?) = f!!.bytes.toString(Charsets.UTF_8)

    private fun xlsxText(f: StatementFile?): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(f!!.bytes)).use { z ->
            while (z.nextEntry != null) sb.append(z.readBytes().toString(Charsets.UTF_8))
        }
        return sb.toString()
    }

    private fun all(period: StatementPeriod.Period?): List<String> = listOf(
        text(StatementExport.csv(snap, "ali", Side.RECEIVABLE, "YER", "2026-12-03", period)),
        text(StatementExport.csvCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03", period)),
        text(StatementExport.txt(snap, "ali", Side.RECEIVABLE, "YER", "2026-12-03", period)),
        text(StatementExport.txtCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03", period)),
        xlsxText(StatementExport.xlsx(snap, "ali", Side.RECEIVABLE, "YER", "2026-12-03", period)),
        xlsxText(StatementExport.xlsxCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03", period)),
    )

    @Test fun aCancellationMadeAfterThePeriodIsNotInThePeriodsStatement() {
        all(january).forEachIndexed { i, t -> assertFalse("january file #$i says cancelled", t.contains(cancelled)) }
    }

    @Test fun theSameCancellationShowsInTheStatementThatContainsIt() {
        // February holds only the cancellation row itself ("إلغاء قيد"); the January payment it cancels is not in it.
        all(february).forEachIndexed { i, t -> assertTrue("february file #$i should show the cancellation row", t.contains("إلغاء قيد")) }
        all(null).forEachIndexed { i, t -> assertTrue("whole-book file #$i should say cancelled", t.contains(cancelled)) }
    }

    @Test fun thePdfPathsUseTheSameDateAwareSet() {
        val rows = snap.entries
        assertEquals(emptySet<String>(), StatementExport.reversedAsOf(rows, january))
        assertEquals(setOf("p1"), StatementExport.reversedAsOf(rows, february))
        assertEquals(setOf("p1"), StatementExport.reversedAsOf(rows, null))
    }

    @Test fun theWalletOnThePeriodsLastDayStillCountsTheLaterCancelledDeposit() {
        assertEquals(50_000L, snap.wallet("ali", Side.RECEIVABLE, "YER", "2026-01-31").total)
        assertEquals(0L, snap.wallet("ali", Side.RECEIVABLE, "YER").total)
        assertEquals(0L, snap.wallet("ali", Side.RECEIVABLE, "YER", "2026-02-28").total)
    }

    @Test fun currentFiguresAreUnchangedByTheDateRule() {
        // No period: the same cancelled set as before the change.
        assertEquals(setOf("p1"), snap.reversedIds)
        assertEquals(0L, snap.wallet("ali", Side.RECEIVABLE, "YER", null).total)
    }
}
