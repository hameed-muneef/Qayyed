package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.domain.Result
import app.qayyid.domain.SharedBox
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The box as the screens drive it: the code, the day, the file in and out. Two phones, the way a merchant and his partner
 * would use it, with the clock left alone so the day window is the real one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxControllerTest {
    private class FakeIdentity(override val deviceId: String, override val deviceName: String) : BoxIdentity {
        override var boxId: String? = null
        override var boxName: String = ""
        val seen = HashMap<String, String>()
        override fun memberSeen(deviceId: String, name: String, date: String) { seen[deviceId] = date }
    }

    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var storeA: Store
    private lateinit var storeB: Store
    private lateinit var idA: FakeIdentity
    private lateinit var idB: FakeIdentity
    private lateinit var a: SharedBoxController
    private lateinit var b: SharedBoxController
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now()

    @Before fun setUp() {
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        storeA = Store(dbA, Mode.BUSINESS)
        storeB = Store(dbB, Mode.BUSINESS)
        for (s in listOf(storeA, storeB)) s.setup("Shop", "YE", listOf("YER"))
        idA = FakeIdentity("dev-a", "هاتف أ")
        idB = FakeIdentity("dev-b", "هاتف ب")
        a = SharedBoxController(ctx, storeA, idA, Mode.BUSINESS)
        b = SharedBoxController(ctx, storeB, idB, Mode.BUSINESS)
    }

    @After fun tearDown() {
        dbA.close()
        dbB.close()
    }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Test fun aControllerOnThePersonalBooksStoreIsRefusedEvenWithTheBusinessMode() {
        // The guard used to read the mode ARGUMENT, so the personal store with Mode.BUSINESS passed it and wrote box rows into the personal
        // book. The store carries its own mode now, and that is what is checked.
        val dbP = QayyidDatabaseFactory.inMemoryForTests(ctx)
        val personal = Store(dbP, Mode.PERSONAL)
        val refused = try { SharedBoxController(ctx, personal, idA, Mode.BUSINESS); false } catch (_: IllegalArgumentException) { true }
        assertTrue("the guard reads the store's own mode, not the argument", refused)
        dbP.close()
    }

    @Test fun theCodeIsReadableOutLoudAndHasNoCharactersPeopleConfuse() {
        val code = a.newCode()
        assertEquals(SharedBoxController.CODE_LENGTH, code.length)
        assertFalse(code, code.any { it in "01IO" })
        assertTrue(code, code.all { it in SharedBoxController.ALPHABET })
    }

    @Test fun creatingABoxPutsThisPhoneInIt() {
        val code = a.createBox("محل الحاج سالم")
        assertEquals(code, idA.boxId)
        assertEquals("محل الحاج سالم", idA.boxName)
        assertNotNull(storeA.snapshot())
    }

    @Test fun aCodeThatIsNotABoxCodeIsRefusedAndNothingChanges() {
        assertFalse(b.joinBox("ABC"))
        assertFalse(b.joinBox(""))
        assertFalse(b.joinBox("OOOOOOOO"))
        assertNull(idB.boxId)
    }

    @Test fun thePartnersCodeJoinsHisBoxWithSpacesAndLowerCase() {
        val code = a.createBox("المحل")
        val typed = code.lowercase().chunked(4).joinToString(" ")
        assertTrue(b.joinBox(typed))
        assertEquals(code, idB.boxId)
    }

    @Test fun aDayOfTradingTravelsFromOnePhoneToTheOther() {
        val code = a.createBox("المحل")
        b.joinBox(code)
        val cust = storeA.addParty("علي", "777123456", customer = true, supplier = false).ok()
        storeA.addDebt(cust, Side.RECEIVABLE, "YER", 10_000, "دين", today.toString()).ok()

        val text = a.exportDay(today)
        assertNotNull(text)
        assertEquals(1, SharedBox.decode(text!!, code).file!!.ops.size)

        val outcome = b.importText(text)!!
        assertTrue("refused: ${outcome.readError} ${outcome.refusal}", outcome.ok)
        assertEquals(1, outcome.counts!!.entriesAdded)
        assertEquals("علي", storeB.snapshot().parties.single().name)
        assertEquals(10_000L, storeB.snapshot().balance(cust, Side.RECEIVABLE, "YER"))
        // the phone records that a file arrived from the other one, and says nothing about what it sent
        assertEquals(today.toString(), idB.seen["dev-a"])
    }

    @Test fun aDayThatWasHandedOffIsStillBuiltWhenItIsSentAgainAndEarnsNoNewStamp() {
        // The only way back from a cancelled handoff: the rows already carry their stamps, and a re-send must still carry
        // them. A stamp says "this went out", never "this day is closed".
        val code = a.createBox("المحل")
        b.joinBox(code)
        val cust = storeA.addParty("علي", null, customer = true, supplier = false).ok()
        storeA.addDebt(cust, Side.RECEIVABLE, "YER", 10_000, "دين", today.toString()).ok()

        val first = a.exportDay(today)
        assertNotNull(first)
        a.stampDay(today)                                   // the file left the phone
        val again = a.exportDay(today)
        assertNotNull("a day that went out is built again when it is sent again", again)
        assertEquals("with the same rows", 1, SharedBox.decode(again!!, code).file!!.ops.size)

        a.stampDay(today)                                   // stamping a re-send writes nothing
        val (from, to) = a.dayWindow(today)
        assertEquals("a re-send earns no new stamp", 0,
            storeA.buildBoxFile(idA.boxId!!, "dev-a", "هاتف أ", System.currentTimeMillis(), today.toString(), today.toString(), from, to).stamps.size)
    }

    @Test fun aCancelledHandoffIsRecoveredBySendingTheSameDayAgain() {
        // The file was written and the share sheet was cancelled: the stamps landed, so this phone counts the day as handed
        // off, and the partner has nothing. Sending the same day again is the recovery, and it must not be treated as empty.
        val code = a.createBox("المحل")
        b.joinBox(code)
        val cust = storeA.addParty("علي", null, customer = true, supplier = false).ok()
        storeA.addDebt(cust, Side.RECEIVABLE, "YER", 7_000, "دين", today.toString()).ok()
        a.exportDay(today)
        a.stampDay(today)
        assertEquals("nothing arrived on the other phone", 0, storeB.snapshot().entries.size)

        val outcome = b.importText(a.exportDay(today)!!)!!
        assertTrue("the re-sent day lands", outcome.ok)
        assertEquals(1, outcome.counts!!.entriesAdded)
        assertEquals(7_000L, storeB.snapshot().balance(cust, Side.RECEIVABLE, "YER"))
    }

    @Test fun aDayWithNothingNewSendsNothing() {
        a.createBox("المحل")
        assertNull(a.exportDay(today.minusDays(5)))
    }

    @Test fun aPhoneWithNoBoxSendsNothing() {
        assertNull(a.exportDay(today))
    }

    @Test fun aFileFromAnotherShopIsRefused() {
        val code = a.createBox("المحل")
        b.joinBox(code)
        storeA.addDebt(storeA.addParty("علي", null, customer = true, supplier = false).ok(),
            Side.RECEIVABLE, "YER", 1_000, null, today.toString()).ok()
        val text = a.exportDay(today)!!

        val stranger = FakeIdentity("dev-x", "هاتف آخر")
        val other = SharedBoxController(ctx, storeB, stranger, Mode.BUSINESS)
        other.joinBox("ZZZZ2345")
        val outcome = other.importText(text)!!
        assertEquals(SharedBox.ReadError.FOREIGN_BOX, outcome.readError)
        assertNull(outcome.counts)
    }

    @Test fun aPhoneWithNoBoxTakesNoFileFromAnybody() {
        // no box on B: a book that shares with nobody must not take another shop's day
        val cust = storeA.addParty("علي", null, customer = true, supplier = false).ok()
        storeA.addDebt(cust, Side.RECEIVABLE, "YER", 5_000, null, today.toString()).ok()
        a.createBox("المحل")
        val text = a.exportDay(today)!!
        assertNull(b.importText(text))
        assertEquals(0, storeB.snapshot().entries.size)
    }

    @Test fun leavingTheBoxStopsTheSharingAndLeavesTheBookAlone() {
        a.createBox("المحل")
        val cust = storeA.addParty("علي", null, customer = true, supplier = false).ok()
        storeA.addDebt(cust, Side.RECEIVABLE, "YER", 2_000, null, today.toString()).ok()

        a.leaveBox()
        assertNull(idA.boxId)
        assertNull(a.exportDay(today))
        assertEquals(2_000L, storeA.snapshot().balance(cust, Side.RECEIVABLE, "YER"))
        assertEquals(1, storeA.snapshot().entries.size)
    }
}

/** A storage failure on the box paths is a result the screen can show, never an empty day and never an exception out of a click. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxFailureTest {
    private class Id : BoxIdentity {
        override val deviceId = "dev-a"; override val deviceName = "هاتف أ"
        override var boxId: String? = null; override var boxName: String = ""
        override fun memberSeen(deviceId: String, name: String, date: String) {}
    }
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun make(): Triple<QayyidDatabase, SharedBoxController, Id> {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        val store = Store(db, Mode.BUSINESS); store.setup("Shop", "YE", listOf("YER"))
        val id = Id()
        return Triple(db, SharedBoxController(ctx, store, id, Mode.BUSINESS), id)
    }

    @Test fun aFailedExportIsFailedNotNothing() {
        val (db, c, id) = make()
        id.boxId = "BOX12345"
        db.openHelper.writableDatabase.execSQL("ALTER TABLE party RENAME TO party_gone")
        assertTrue(c.exportDayChecked(LocalDate.now()) is SharedBoxController.DayFile.Failed)
    }

    @Test fun aDayWithNothingIsNothing() {
        val (db, c, id) = make()
        c.createBox("دفتر"); 
        assertTrue(c.exportDayChecked(LocalDate.now()) is SharedBoxController.DayFile.Nothing)
        db.close()
    }

    /**
     * The day the screen hands off is recorded in the book, not only in the DAO.
     *
     * SharedBoxScreen writes this after WhatsApp actually opened (SharedBoxScreen.kt, the send path); this is the same call on the
     * same controller, so a change that stops the bookkeeping - or writes it before the send - shows up here rather than only in a
     * device walk nobody repeats.
     */
    @Test fun aDayHandedOffIsRecordedInTheBook() {
        val (db, c, _) = make()
        c.createBox("دفتر")
        assertTrue("a fresh box has no days yet", c.sentDays().isEmpty())
        val day = LocalDate.now()
        c.markDaySent(day)
        assertTrue("the day the screen handed off is not in the book", c.sentDays().contains(day.toString()))
        c.markDaySent(day)
        assertEquals("the same day twice is one day", 1, c.sentDays().size)
        db.close()
    }

    /** A box made here is remembered as made here; a box joined by code is not, which is the whole reason the line can differ. */
    @Test fun aBoxMadeHereIsNotABoxJoinedByCode() {
        val (dbA2, made, madeId) = make()
        made.createBox("دفتر")
        assertEquals("a box made here is not recorded as made here", true, dbA2.ledgerDao().box(madeId.boxId!!)?.createdHere)
        dbA2.close()

        val (dbB2, joined, joinedId) = make()
        joined.joinBox("ABCDEFGH")
        assertEquals("a box joined by code claims to have been made here", false, dbB2.ledgerDao().box(joinedId.boxId!!)?.createdHere)
        dbB2.close()
    }

    @Test fun createJoinAndLeaveReturnTheFailureAndLeaveTheBoxStateAlone() {
        val (db, c, id) = make()
        db.openHelper.writableDatabase.execSQL("ALTER TABLE box RENAME TO box_gone")
        assertTrue(c.tryCreateBox("دفتر").isFailure); assertNull(id.boxId)
        assertTrue(c.tryJoinBox("ABCDEFGH").isFailure); assertNull(id.boxId)
        id.boxId = "ABCDEFGH"
        assertTrue(c.tryLeaveBox().isFailure); assertEquals("ABCDEFGH", id.boxId)
    }
}
