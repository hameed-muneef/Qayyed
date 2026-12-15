package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Entry
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The statement prints one day's rows in the book's order, not in the order they arrived.
 *
 * The defect this covers: the CSV writer sorted by the entry date alone, and `Ledger.entries` keeps insertion order, so
 * two rows written on the same day printed in whatever sequence the caller handed them over. The running balance is a
 * running sum, so a different sequence prints a different balance on each line, and the file disagreed with the screen the
 * merchant was reading. Closing totals were never affected, which is why it survived.
 *
 * The order asserted here is app.qayyid.domain.BookOrder: date, then the moment the row was written, then the reference
 * read as a number, then the id. The screen orders stored rows through app.qayyid.database.entryOrder, which calls the
 * same function, so the two cannot drift apart. That equality is a claim about source, not something this module can
 * assert: core/export does not depend on core:database.
 */
class StatementSameDayOrderTest {
    private val customer = AccountKey("p1", Side.RECEIVABLE, "YER")

    private fun debt(id: String, amount: Long, date: String, written: Long, reference: String) =
        Entry(
            id = id, type = EntryType.DEBT, account = customer,
            amount = Minor(amount), effect = amount, entryDate = date,
            createdAt = written, reference = reference,
        )

    private fun payment(id: String, amount: Long, date: String, written: Long, reference: String) =
        Entry(
            id = id, type = EntryType.PAYMENT, account = customer,
            amount = Minor(amount), effect = -amount, entryDate = date,
            createdAt = written, reference = reference,
        )

    /** The rows of the file after the header, each as its cells. */
    private fun rows(csv: ByteArray): List<List<String>> =
        String(csv, Charsets.UTF_8).removePrefix("\uFEFF").trimEnd().split("\r\n").drop(1).map { line ->
            val out = mutableListOf<String>(); val cur = StringBuilder(); var quoted = false; var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                    else -> cur.append(c)
                }
                i++
            }
            out += cur.toString(); out
        }

    @Test fun sameDayDebtsPrintInTheOrderTheyWereWrittenNotTheOrderTheyArrived() {
        // Arrival order is 3, 1, 2 (a row inserted out of sequence, an import, or two phones' rows merged).
        val stored = listOf(
            debt("e3", 300, "2026-03-09", 3_000, "D-000003"),
            debt("e1", 100, "2026-03-09", 1_000, "D-000001"),
            debt("e2", 200, "2026-03-09", 2_000, "D-000002"),
        )
        val rows = rows(StatementCsv.exportAccount(Ledger.ofStoredEntries(setOf("YER"), stored), customer)).dropLast(1)
        assertEquals(listOf("1", "2", "3"), rows.map { it[4] }, "the debt column is in written order")
        // The running balance is what the reader acts on: it has to follow the same sequence.
        assertEquals(listOf("1", "3", "6"), rows.map { it[6] })
    }

    @Test fun oneWrittenMomentFallsBackToTheReferenceReadAsANumber() {
        // Same day, same written millisecond: only the reference separates them, and "D-000009" comes before "D-000010".
        val stored = listOf(
            debt("e10", 1_000, "2026-03-09", 5_000, "D-000010"),
            debt("e9", 900, "2026-03-09", 5_000, "D-000009"),
        )
        val rows = rows(StatementCsv.exportAccount(Ledger.ofStoredEntries(setOf("YER"), stored), customer)).dropLast(1)
        assertEquals(listOf("9", "10"), rows.map { it[4] })
        assertEquals(listOf("9", "19"), rows.map { it[6] })
    }

    @Test fun aPaymentWrittenBetweenTwoDebtsPrintsBetweenThemAndTheBalanceFollows() {
        // The sequence a merchant actually produces in one day: debt, then the payment against it, then a second debt.
        // Handed over in a different order, it must still print in the order the book shows.
        val stored = listOf(
            debt("d2", 500, "2026-03-09", 3_000, "D-000002"),
            payment("p1", 200, "2026-03-09", 2_000, "P-000001"),
            debt("d1", 1_000, "2026-03-09", 1_000, "D-000001"),
        )
        val all = rows(StatementCsv.exportAccount(Ledger.ofStoredEntries(setOf("YER"), stored), customer))
        val rows = all.dropLast(1)
        assertEquals(listOf("10", "2", "5"), rows.map { it[4].ifEmpty { it[5] } })
        assertEquals(listOf("10", "8", "13"), rows.map { it[6] })
        // The closing block is unchanged by the order: the period ends on the same money either way.
        assertEquals("13", all.last()[6])
    }

    @Test fun rowsOfDifferentDaysKeepDateOrderWhateverTheirWrittenTime() {
        val stored = listOf(
            debt("late", 100, "2026-03-11", 1_000, "D-000001"),
            debt("early", 200, "2026-03-09", 9_000, "D-000002"),
        )
        val rows = rows(StatementCsv.exportAccount(Ledger.ofStoredEntries(setOf("YER"), stored), customer)).dropLast(1)
        assertEquals(listOf("2", "1"), rows.map { it[4] })
    }
}
