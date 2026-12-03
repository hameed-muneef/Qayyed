package app.qayyid.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The bottom block of a statement, which every exporter asks for: one line when the customer holds no money with the
 * shop, two when he does, and never a minus sign on a document that goes to the customer's hands.
 */
class StatementTotalsTest {
    private val remaining = "الدين باقي عنده"

    @Test fun aZeroWalletLeavesTheSingleLineExactlyAsItWas() {
        val lines = StatementTotals.bottom(remaining, 12_000, 0)
        assertEquals(1, lines.size)
        assertEquals(remaining, lines[0].label)
        assertEquals(12_000, lines[0].minor)
    }

    @Test fun aCustomerInCreditGetsWhatHeOwesAndWhatHeHoldsWithNoMinusSign() {
        // He paid 150,000 into his wallet against a 100,000 debt: the net is -50,000 and the wallet is 50,000.
        // Printed as a single line that reads "-50,000" beside a wallet of "50,000": the same money, twice, two signs.
        val lines = StatementTotals.bottom(remaining, -50_000, 50_000)
        assertEquals(listOf(remaining to 0L, StatementCsv.WALLET_LABEL to 50_000L), lines.map { it.label to it.minor })
        assertTrue(lines.all { it.minor >= 0L }, "neither line may carry a minus sign")
    }

    @Test fun aCustomerWhoOwesAndHoldsMoneyShowsBothAndTheySubtract() {
        // A merchant placed money by hand, so an open debt and credit can both exist: 7,000 owed, 2,000 held, net 5,000.
        val lines = StatementTotals.bottom(remaining, 5_000, 2_000)
        assertEquals(listOf(remaining to 7_000L, StatementCsv.WALLET_LABEL to 2_000L), lines.map { it.label to it.minor })
        assertEquals(5_000L, lines[0].minor - lines[1].minor, "the two lines subtract to the net")
    }
}
