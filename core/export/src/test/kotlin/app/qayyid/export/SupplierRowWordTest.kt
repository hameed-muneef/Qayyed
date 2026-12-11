package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * A supplier's page names the direction as a debt, in the owner's two phrases (10 Dec): what the shop still owes him is
 * "دين للمورد", and a surplus he holds is "دين على المورد". "عليك" and "لك" are gone from every supplier row. A customer's
 * page keeps its own two words. The two never cross, and a zero balance says nothing at all.
 */
class SupplierRowWordTest {
    private val supplier = AccountKey("s1", Side.PAYABLE, "YER")
    private val customer = AccountKey("p1", Side.RECEIVABLE, "YER")

    private fun ledger() = Ledger(setOf("YER"))
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun ByteArray.text(): String = String(this, Charsets.UTF_8)
    private fun ByteArray.rows(): List<List<String>> = text().removePrefix("\uFEFF").trimEnd().split("\r\n").map { it.split(",") }

    @Test fun theWordFollowsTheSide() {
        assertEquals(Unsigned.WE_OWE_SUPPLIER, Unsigned.rowWord(Side.PAYABLE, 1L))
        assertEquals(Unsigned.SUPPLIER_OWES_US, Unsigned.rowWord(Side.PAYABLE, -1L))
        assertNull(Unsigned.rowWord(Side.PAYABLE, 0L))
        assertEquals(Unsigned.ROW_OWED, Unsigned.rowWord(Side.RECEIVABLE, 1L))
        assertEquals(Unsigned.ROW_CREDIT, Unsigned.rowWord(Side.RECEIVABLE, -1L))
        assertNull(Unsigned.rowWord(Side.RECEIVABLE, 0L))
    }

    @Test fun aSupplierStatementNamesTheDebtAndNeverACustomerWord() {
        val l = ledger()
        l.recordDebt(supplier, Minor(10_000), "2026-01-01").ok()
        val owed = StatementCsv.exportAccount(l, supplier)
        assertEquals(Unsigned.WE_OWE_SUPPLIER, owed.rows()[1][6], "what the shop still owes the supplier")
        assertFalse(owed.text().contains(Unsigned.ROW_OWED), "a supplier page never carries the customer's word")
        // A payment bigger than the bill leaves the supplier holding money for the shop: the debt stands on him.
        l.recordPayment(supplier, Minor(14_000), "2026-01-02").ok()
        assertEquals(Unsigned.SUPPLIER_OWES_US, StatementCsv.exportAccount(l, supplier).rows()[2][6])
    }

    @Test fun aCustomerStatementKeepsItsOwnWords() {
        val l = ledger()
        l.recordDebt(customer, Minor(10_000), "2026-01-01").ok()
        val csv = StatementCsv.exportAccount(l, customer)
        assertEquals(Unsigned.ROW_OWED, csv.rows()[1][6])
        assertFalse(csv.text().contains(Unsigned.WE_OWE_SUPPLIER), "a customer page never carries the supplier's word")
    }
}
