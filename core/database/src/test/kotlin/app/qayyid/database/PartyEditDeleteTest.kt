package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Editing and deleting a customer, played through the merchant situations the owner named (Telegram 51972617):
 * a customer deleted while having history, a customer with a zero balance, and a customer who still owes money.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartyEditDeleteTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = 1_000L
    private var idSeq = 0
    private lateinit var cust: String
    private val R = Side.RECEIVABLE

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { ++tick }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
        cust = (repo.addParty("علي", null, isCustomer = true, isSupplier = false) as Result.Ok).value
    }

    @After fun tearDown() = db.close()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.error(): LedgerError = (this as Result.Err).error
    private fun dao() = db.ledgerDao()
    private fun party() = dao().party(cust)!!
    private fun audits(action: String) = dao().auditAll().filter { it.action == action }

    @Test fun editChangesNameAndPhoneAndKeepsTheSameAccount() {
        val before = dao().entryCount()
        assertEquals(Result.Ok(Unit), repo.editParty(cust, "  علي محمد  ", " 777123456 "))
        assertEquals("علي محمد", party().name)          // trimmed, then kept as typed
        assertEquals("777123456", party().phone)
        assertEquals(cust, party().id)                   // the id never changes, so history keeps pointing at him
        assertEquals(before, dao().entryCount())
        val a = audits("party.edit").single()
        assertEquals("party", a.entityType)
        assertEquals(cust, a.entityId)
        assertTrue(a.beforeJson!!.contains("علي"))
        assertTrue(a.afterJson!!.contains("علي محمد"))
    }

    @Test fun editWithABlankPhoneClearsIt() {
        repo.editParty(cust, "علي", "777")
        repo.editParty(cust, "علي", "   ")
        assertNull(party().phone)
    }

    @Test fun editRefusesABlankNameAndAControlCharacter() {
        assertEquals(LedgerError.PartyNameInvalid, repo.editParty(cust, "   ", null).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.editParty(cust, "علي\nمحمد", null).error())
        assertEquals("علي", party().name)                // nothing was written
    }

    @Test fun editOfAnUnknownCustomerIsRefused() {
        assertEquals(LedgerError.UnknownParty, repo.editParty("nobody", "x", null).error())
    }

    @Test fun deleteKeepsHistoryAndTakesHimOffTheList() {
        val debt = repo.recordDebt(cust, R, "YER", Minor(10_000), "2026-11-01").ok()
        repo.recordPayment(cust, R, "YER", Minor(10_000), "2026-11-05")   // settles it, so the balance is zero
        assertEquals(0L, repo.balance(cust, R, "YER"))

        assertEquals(Result.Ok(Unit), repo.deleteParty(cust))

        assertNotNull(party().archivedAt)                 // archived, never removed
        assertEquals(1, dao().allParties().size)          // the row is still there
        assertTrue(dao().allEntries().any { it.id == debt.id })   // his history is untouched
        assertEquals(debt.id, dao().entry(debt.id)!!.id)
        assertEquals(0L, repo.balance(cust, R, "YER"))    // and the books still balance
        val a = audits("party.delete").single()
        assertEquals(cust, a.entityId)
    }

    @Test fun deleteIsRefusedWhileHeStillOwesMoney() {
        repo.recordDebt(cust, R, "YER", Minor(25_000), "2026-09-30")
        repo.recordPayment(cust, R, "YER", Minor(5_000), "2026-10-10")
        assertEquals(20_000L, repo.balance(cust, R, "YER"))

        assertEquals(LedgerError.PartyHasBalance, repo.deleteParty(cust).error())

        assertNull(party().archivedAt)                    // nothing changed
        assertTrue(audits("party.delete").isEmpty())
    }

    @Test fun deleteIsRefusedWhenOnlyAnotherCurrencyStillOwes() {
        repo.recordDebt(cust, R, "YER", Minor(10_000), "2026-11-01")
        repo.recordPayment(cust, R, "YER", Minor(10_000), "2026-11-02")
        repo.recordDebt(cust, R, "SAR", Minor(7_000), "2026-11-03")

        assertEquals(LedgerError.PartyHasBalance, repo.deleteParty(cust).error())
        assertNull(party().archivedAt)
    }

    @Test fun deleteTwiceIsANoOpNotAnError() {
        repo.deleteParty(cust)
        val firstAt = party().archivedAt
        assertEquals(Result.Ok(Unit), repo.deleteParty(cust))
        assertEquals(firstAt, party().archivedAt)
        assertEquals(1, audits("party.delete").size)      // one audit entry, not two
    }

    @Test fun aCustomerWhoNeverTradedCanBeDeleted() {
        assertEquals(Result.Ok(Unit), repo.deleteParty(cust))
        assertNotNull(party().archivedAt)
    }

    @Test fun deleteOfAnUnknownCustomerIsRefused() {
        assertEquals(LedgerError.UnknownParty, repo.deleteParty("nobody").error())
    }

    @Test fun aPartyNameFollowsTheShopNameRule() {
        // a direction override is refused on add and on edit, as it is for the shop name
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("علي\u202Eمحمد", null, true, false).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.editParty(cust, "علي\u202Eمحمد", null).error())
        assertEquals("علي", party().name)
        // every kind of space is one ASCII space, and the edges are trimmed
        repo.editParty(cust, "\u00A0 علي\u00A0\u3000  محمد\u2009", null).ok()
        assertEquals("علي محمد", party().name)
        // the joiners stay
        repo.editParty(cust, "a\u200Db", null).ok()
        assertEquals("a\u200Db", party().name)
        // 120 code points is accepted; one more is refused, on add and on edit, and nothing is written or cut
        val emoji = "\uD83D\uDE00"
        repo.editParty(cust, emoji.repeat(120), null).ok()
        assertEquals(120, party().name.codePointCount(0, party().name.length))
        assertEquals(LedgerError.PartyNameTooLong, repo.editParty(cust, emoji.repeat(121), null).error())
        assertEquals(LedgerError.PartyNameTooLong, repo.addParty("x".repeat(121), null, true, false).error())
        assertEquals(emoji.repeat(120), party().name)
        assertEquals(120, repo.addParty("x".repeat(120), null, true, false).let { dao().party(it.ok())!!.name.length })
    }
}
