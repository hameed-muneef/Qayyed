package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The split bar's arithmetic, on the case the reviewer worked out: 500 due from customers and a 200 credit with suppliers. The
 * bar splits unpaid invoices, so it reads 100/0 on the 500 and takes nothing from the credit; the net line on the same card
 * reads +700 because it includes credits. Two different statements, and this pins the first.
 *
 * It pins the helper, not the card: nothing here proves the card passes the open-invoice totals in.
 */
class SplitBarTest {
    @Test fun theBarSplitsOpenInvoicesAndIgnoresACreditOnTheOtherSide() {
        // 500.00 due, nothing payable: every unpaid invoice is owed to the shop. The 200 credit is not an invoice.
        assertEquals(100, splitPercentOwedToMe(50_000L, 0L))
        // Nothing due, 200.00 payable: the shop owes all of it.
        assertEquals(0, splitPercentOwedToMe(0L, 20_000L))
        // Both sides: 300.00 against 200.00 is 60%.
        assertEquals(60, splitPercentOwedToMe(30_000L, 20_000L))
        // Equal sides is half each.
        assertEquals(50, splitPercentOwedToMe(1_000L, 1_000L))
        // Nothing on either side: the neutral the bar has always drawn, not a claim that all of it is owed one way.
        assertEquals(50, splitPercentOwedToMe(0L, 0L))
    }
}
