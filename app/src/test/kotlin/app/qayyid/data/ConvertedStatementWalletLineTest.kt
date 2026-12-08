package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import app.qayyid.export.StatementTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet's second line survives in both tables.
 *
 * The closing block of a statement is not always one line: when the customer holds money with the shop it states what he
 * owes and what he holds, and the statement has always drawn both. Table one of the converted statement is that same
 * block, currency by currency, so the second line has to be there - and table two has to convert it rather than drop it,
 * or the converted column would lose a component of the balance without saying so.
 *
 * This fixture overpays in both currencies, so both wallets are real: 100.00 owed and 140.00 paid in YER holds 40.00,
 * and 100.00 owed and 200.00 paid in USD holds 100.00, which is 530.00 YER at the rate typed here. The two tables are
 * read as their readers read them, and the shape of the block comes from [StatementTotals] itself, the same rule the
 * per-currency statement prints, rather than a shape written out by hand.
 */
class ConvertedStatementWalletLineTest {
    private val party = "ali"
    private val today = "2026-12-08"
    private val base = "YER"
    private val currencies = listOf("YER", "USD")

    /** 1 USD = 530 YER. */
    private val rates = mapOf("USD" to 530_000_000L)

    private fun entry(id: String, type: String, amountMinor: Long, currency: String, date: String) =
        LedgerEntryEntity(id, "R-$id", type, party, Side.RECEIVABLE.name, currency, amountMinor,
            if (type == "PAYMENT") -amountMinor else amountMinor, date, null, null, 1L, null, null, "t", "")

    private val snap = Snapshot(
        null, currencies,
        listOf(PartyEntity(party, "علي محمد", null, true, false, null, 1L)),
        listOf(
            entry("d1", "DEBT", 10_000L, "YER", "2026-11-01"),
            entry("p1", "PAYMENT", 14_000L, "YER", "2026-11-02"),
            entry("d2", "DEBT", 10_000L, "USD", "2026-11-03"),
            entry("p2", "PAYMENT", 20_000L, "USD", "2026-11-04"),
        ),
    )

    private val walletLabel = StatementCsv.WALLET_LABEL

    private fun document() =
        StatementExport.convertedDocument(snap, party, Side.RECEIVABLE, currencies, base, rates, today, null)!!

    @Test fun tableOneKeepsTheWalletSecondLineForEveryCurrency() {
        val doc = document()
        // The two lines a reader sees, written out: what he still owes (nothing, he overpaid) and what he holds. Literal
        // figures, so this half of the case does not go through the function it is checking.
        val expected = mapOf(
            "YER" to listOf("باقي الدين عنده" to 0L, "رصيد المحفظة عنده" to 4_000L),
            "USD" to listOf("باقي الدين عنده" to 0L, "رصيد المحفظة عنده" to 10_000L),
        )
        for ((code, lines) in expected) {
            assertEquals("$code: the closing block, both lines", lines,
                doc.real.filter { it.currencyCode == code }.map { it.label to it.minor })
        }
        // And the same block read from the rule the per-currency statement prints, so the two cannot drift apart.
        for ((code, wallet) in mapOf("YER" to 4_000L, "USD" to 10_000L)) {
            assertEquals("$code: the fixture really holds money", wallet,
                StatementExport.walletAt(snap, party, Side.RECEIVABLE, code, null))
            val net = snap.entries.filter { it.partyId == party && it.currency == code }.sumOf { it.effectMinor }
            assertEquals("$code: table one is the block StatementTotals.bottom builds", 
                StatementTotals.bottom(net, wallet, Side.RECEIVABLE).map { it.label to it.minor },
                doc.real.filter { it.currencyCode == code }.map { it.label to it.minor })
        }
    }

    @Test fun theConvertedTableConvertsTheWalletLineInsteadOfDroppingIt() {
        val rows = app.qayyid.export.StatementConverted.table(document())
        val wallet = rows.filter { it.label == walletLabel }
        assertEquals("one wallet line closes the converted table", 1, wallet.size)
        // 40.00 in YER as it is, plus 100.00 x 530 for the USD wallet.
        assertEquals("the converted wallet is the sum of both wallets, converted", 4_000L + 5_300_000L, wallet[0].balanceMinor)
        val closing = rows.last { it.label == StatementCsv.wording(Side.RECEIVABLE).remaining }
        assertEquals("the converted column adds up to zero once the wallet is counted", 0L, closing.balanceMinor)
        assertTrue("the wallet line closes the table, after the closing line", rows.indexOf(wallet[0]) > rows.indexOf(closing))
    }
}
