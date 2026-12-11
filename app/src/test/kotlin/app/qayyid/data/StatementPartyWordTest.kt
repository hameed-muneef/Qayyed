package app.qayyid.data

import app.qayyid.P
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The word beside the party's name on a statement says who owes whom. Filed under a side is not the same as owing: a supplier
 * the shop has overpaid is a man who owes the shop, and the page must not call him the supplier while its closing line says the
 * money is owed to the shop.
 */
class StatementPartyWordTest {
    @Test fun theWordFollowsTheMoneyOnEitherSide() {
        // Receivable: a positive balance is money the party owes the shop.
        assertEquals("العميل", StatementExport.partyWord(Side.RECEIVABLE, 5_000L, personal = false))
        assertEquals("المورد", StatementExport.partyWord(Side.RECEIVABLE, -5_000L, personal = false))
        // Payable: a positive balance is money the shop owes the party.
        assertEquals("المورد", StatementExport.partyWord(Side.PAYABLE, 5_000L, personal = false))
        assertEquals("العميل", StatementExport.partyWord(Side.PAYABLE, -5_000L, personal = false))
    }

    @Test fun aSettledAccountKeepsTheWordOfItsOwnSide() {
        assertEquals("العميل", StatementExport.partyWord(Side.RECEIVABLE, 0L, personal = false))
        assertEquals("المورد", StatementExport.partyWord(Side.PAYABLE, 0L, personal = false))
        assertEquals(P.partyDebtor, StatementExport.partyWord(Side.RECEIVABLE, 0L, personal = true))
        assertEquals(P.partyCreditor, StatementExport.partyWord(Side.PAYABLE, 0L, personal = true))
    }

    @Test fun thePersonalBookUsesItsOwnPairAndFollowsTheSameRule() {
        assertEquals(P.partyDebtor, StatementExport.partyWord(Side.RECEIVABLE, 5_000L, personal = true))
        assertEquals(P.partyCreditor, StatementExport.partyWord(Side.PAYABLE, 5_000L, personal = true))
        assertEquals(P.partyCreditor, StatementExport.partyWord(Side.RECEIVABLE, -5_000L, personal = true))
        assertEquals(P.partyDebtor, StatementExport.partyWord(Side.PAYABLE, -5_000L, personal = true))
    }
}
