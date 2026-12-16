package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A supplier's statement counts the money he paid in.
 *
 * The statement's wallet field answered 0 for every supplier, on the old rule that a wallet is a customer's prepaid money.
 * Once a deposit can be taken on the payable side, that rule reports a zero in the one field meant to account for the
 * money: the supplier's statement says he holds nothing while the shop holds his credit. The field now reads the side the
 * statement reports, so this case holds a supplier with 300.00 paid in and nothing owed, and reads both sides.
 */
class SupplierStatementWalletTest {
    private val supplier = "s1"

    private val snap = Snapshot(
        null, listOf("YER"),
        listOf(PartyEntity(supplier, "المورد", null, false, true, null, 1L)),
        listOf(
            LedgerEntryEntity("p1", "R-p1", "PAYMENT", supplier, Side.PAYABLE.name, "YER", 30_000L, -30_000L,
                "2026-11-02", null, null, 1L, null, null, "t", ""),
        ),
    )

    @Test fun theSuppliersStatementCountsTheMoneyHePaidIn() {
        assertEquals("the supplier's own side holds his credit",
            30_000L, StatementExport.walletAt(snap, supplier, Side.PAYABLE, "YER", null))
    }

    @Test fun theCustomerSideOfASupplierStaysEmpty() {
        assertEquals("a payment on the payable side is not a customer wallet",
            0L, StatementExport.walletAt(snap, supplier, Side.RECEIVABLE, "YER", null))
    }
}
