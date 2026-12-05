package app.qayyid.export

import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bottom block of a statement, which every exporter asks for: one line when the customer holds no money with the
 * shop, two when he does, and never a minus sign on a document that goes to the customer's hands. The label says what
 * the line is, in the words the owner set: what is still owed, the credit he holds, or the supplier's own two words.
 */
class StatementTotalsTest {
    @Test fun aZeroWalletLeavesTheSingleLineExactlyAsItWas() {
        val lines = StatementTotals.bottom(12_000, 0)
        assertEquals(1, lines.size)
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, lines[0].label)
        assertEquals(12_000, lines[0].minor)
    }

    @Test fun aCustomerInCreditGetsWhatHeOwesAndWhatHeHoldsWithNoMinusSign() {
        // He paid 150,000 into his wallet against a 100,000 debt: the net is -50,000 and the wallet is 50,000.
        // Printed as a single line that read "-50,000" beside a wallet of "50,000": the same money, twice, two signs.
        val lines = StatementTotals.bottom(-50_000, 50_000)
        assertEquals(listOf(Unsigned.CUSTOMER_OWED_SUMMARY to 0L, StatementCsv.WALLET_LABEL to 50_000L), lines.map { it.label to it.minor })
        assertTrue(lines.all { it.minor >= 0L }, "neither line may carry a minus sign")
    }

    @Test fun aCustomerWhoOwesAndHoldsMoneyShowsBothAndTheySubtract() {
        // A merchant placed money by hand, so an open debt and credit can both exist: 7,000 owed, 2,000 held, net 5,000.
        val lines = StatementTotals.bottom(5_000, 2_000)
        assertEquals(listOf(Unsigned.CUSTOMER_OWED_SUMMARY to 7_000L, StatementCsv.WALLET_LABEL to 2_000L), lines.map { it.label to it.minor })
        assertEquals(5_000L, lines[0].minor - lines[1].minor, "the two lines subtract to the net")
    }

    @Test fun aCustomerWhoHoldsMoneyAndNoWalletIsNamedAsACreditNotAsADebt() {
        // 50,000 in credit and nothing held in a wallet: the one line is a balance for him, and it says so.
        val lines = StatementTotals.bottom(-50_000, 0)
        assertEquals(1, lines.size)
        assertEquals(Unsigned.CUSTOMER_CREDIT_SUMMARY, lines[0].label)
        assertEquals(50_000L, lines[0].minor, "the figure is the amount, without a sign")
    }

    @Test fun theSupplierPageNamesItsOwnDirection() {
        // What the shop still owes him, what he holds for the shop, and a zero that states no direction at all.
        assertEquals(Unsigned.SUPPLIER_OWED_SUMMARY, StatementTotals.bottom(5_000, 0, Side.PAYABLE)[0].label)
        assertEquals(Unsigned.SUPPLIER_CREDIT_SUMMARY, StatementTotals.bottom(-5_000, 0, Side.PAYABLE)[0].label)
        assertEquals(Unsigned.SUPPLIER_SUMMARY, StatementTotals.bottom(0, 0, Side.PAYABLE)[0].label)
    }

    @Test fun theTwoSidesNeverBorrowEachOthersWords() {
        // A customer statement that talks about a supplier, or the reverse, is a document the merchant cannot hand over.
        val customer = listOf(-9_000L, 0L, 9_000L).map { StatementTotals.bottom(it, 0)[0].label }
        val supplier = listOf(-9_000L, 0L, 9_000L).map { StatementTotals.bottom(it, 0, Side.PAYABLE)[0].label }
        assertTrue(customer.none { it.contains("المورد") }, "customer labels never mention the supplier: $customer")
        assertTrue(supplier.none { it.contains("العميل") }, "supplier labels never mention the customer: $supplier")
    }

    @Test fun theTwoCancellationTotalsSplitByWhichWayTheBalanceMoves() {
        // A cancellation row's effect says what it undoes: a cancelled debt is negative (it takes a debt back out of
        // the book), a cancelled payment positive. They are two totals because one unsigned figure cannot say which.
        assertEquals(0L, StatementTotals.cancelledDebts(emptyList()))
        assertEquals(0L, StatementTotals.cancelledPayments(emptyList()))
        assertEquals(7_000L, StatementTotals.cancelledDebts(listOf(-7_000L)))
        assertEquals(0L, StatementTotals.cancelledPayments(listOf(-7_000L)))
        assertEquals(2_500L, StatementTotals.cancelledPayments(listOf(2_500L)))
        assertEquals(0L, StatementTotals.cancelledDebts(listOf(2_500L)))
        // Both kinds in one statement stay apart, never netted into one number.
        assertEquals(7_000L, StatementTotals.cancelledDebts(listOf(-7_000L, 2_500L)))
        assertEquals(2_500L, StatementTotals.cancelledPayments(listOf(-7_000L, 2_500L)))
    }

    @Test fun aRowWordIsShortAndAZeroRowCarriesNone() {
        // Rows say only whether the running balance stands as an amount owed or as money held; the summary says who.
        assertEquals(Unsigned.ROW_OWED, Unsigned.rowWord(Side.RECEIVABLE, 1L))
        assertEquals(Unsigned.ROW_CREDIT, Unsigned.rowWord(Side.RECEIVABLE, -1L))
        assertNull(Unsigned.rowWord(Side.RECEIVABLE, 0L), "a zero balance shows no word")
        assertFalse(Unsigned.ROW_OWED.contains("العميل"), "the row word does not name the party")
    }
}
