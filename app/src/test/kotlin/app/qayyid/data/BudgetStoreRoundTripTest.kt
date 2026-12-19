package app.qayyid.data

import app.qayyid.database.KeyWrapper
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A budget written by one store and read by another, over the same file, the way a new process reads what the last one wrote.
 *
 * This case exists because the personal store shipped with a writer and a reader that disagreed about the shape of the file: the write
 * landed and was correct, the read threw, the throw was swallowed into an empty list, and a merchant's budget was gone the next morning.
 * A round trip is the cheapest case in the feature and it was the one missing.
 *
 * Robolectric is here for org.json, nothing else: the store's file shape is Android's JSON classes and the JVM stubs throw.
 */
// Pinned to 34 like every other Robolectric case in this module: the app targets 36 and Robolectric here tops out at 35, so an
// unpinned runner cannot configure the class at all (run 49936192298: "Package targetSdkVersion=36 > maxSdkVersion=35").
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreRoundTripTest {
    @get:Rule val tmp = TemporaryFolder()

    /** The store's key wrapper, stood in for: this case is about the bytes, not about the Keystore. */
    private class Plain : KeyWrapper {
        override fun wrap(plain: ByteArray): ByteArray = plain
        override fun unwrap(blob: ByteArray): ByteArray = blob
    }

    private val december = Budgets.Period("2026-12-01", "2026-12-31")

    private fun shopBudget() = Budgets.Budget(
        "shop-1", "ميزانية الدكان", "YER", december,
        listOf(Budgets.Line("بضاعة", 200000L, "حامد", null), Budgets.Line("إيجار", 60000L, "", "party-9")),
    )

    @Test fun aBudgetWrittenInOneProcessIsReadInTheNext() {
        val writer = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertTrue(writer.save(listOf(shopBudget())))
        // A new store object, a new wrapper, the same directory: what a fresh process has.
        val reader = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        val read = reader.loadOrNull()
        assertEquals(1, read?.size)
        assertEquals("ميزانية الدكان", read!!.first().name)
        assertEquals("YER", read.first().currency)
        assertEquals("2026-12-01..2026-12-31", read.first().period.toString())
        assertEquals(2, read.first().lines.size)
        assertEquals(200000L, read.first().lines.first().budgetedMinor)
        assertEquals("حامد", read.first().lines.first().responsible)
        assertEquals("party-9", read.first().lines[1].partyId)
    }

    @Test fun theShopAndThePersonalBookKeepSeparateFiles() {
        val shop = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        val personal = BudgetStore(tmp.root, Plain(), Mode.PERSONAL.budgetStem)
        assertTrue(shop.save(listOf(shopBudget())))
        assertTrue(personal.save(listOf(Budgets.Budget("p1", "البيت", "YER", december, listOf(Budgets.Line("طعام", 50000L, "حامد"))))))
        assertEquals(listOf("ميزانية الدكان"), shop.load().map { it.name })
        assertEquals(listOf("البيت"), personal.load().map { it.name })
    }

    @Test fun aFileThisStoreCannotReadIsNotAnEmptyBook() {
        val store = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertTrue(store.save(listOf(shopBudget())))
        java.io.File(tmp.root, Mode.BUSINESS.budgetStem + ".enc").writeBytes("not a budget file".toByteArray())
        assertEquals(null, store.loadOrNull())
        assertEquals(emptyList<Budgets.Budget>(), store.load())
    }

    @Test fun noFileIsAnEmptyBookAndNotAFailure() {
        val store = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertEquals(emptyList<Budgets.Budget>(), store.loadOrNull())
    }

    /**
     * A second save over a file that is already there: the new list is what loads, and the temp file is not left beside it.
     *
     * Every edit rewrites the whole list, so this is the ordinary path now, not a corner. A .part left behind is not only litter: it is
     * the shape the old save left when it deleted the real file and then failed to rename, so the file's absence is worth asserting.
     */
    @Test fun aSecondSaveReplacesTheFirstAndLeavesNoTempBehind() {
        val store = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertTrue(store.save(listOf(shopBudget())))
        val edited = Budgets.Budget(
            "shop-1", "ميزانية الدكان بعد التعديل", "YER", december,
            listOf(Budgets.Line("بضاعة", 250000L, "حامد", null)),
        )
        assertTrue(store.save(listOf(edited)))
        val read = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem).loadOrNull()
        assertEquals(listOf("ميزانية الدكان بعد التعديل"), read?.map { it.name })
        assertEquals(250000L, read!!.first().lines.first().budgetedMinor)
        assertEquals(emptyList<String>(), tmp.root.listFiles().orEmpty().map { it.name }.filter { it.endsWith(".part") })
    }

    /**
     * A save whose rename fails leaves the previous list whole and loadable.
     *
     * The failure is real, not simulated: the temp file already exists and is writable, so writing the new list into it succeeds, while
     * the directory itself is read-only, so putting it over the real file cannot. What this case cannot reproduce is the old code's own
     * window - a delete that succeeded followed by a rename that failed - because both need write permission on the same directory, so
     * the delete could not have gone through in this state either. So it proves the surviving-list invariant on a real rename failure,
     * and the removed delete is what makes that invariant hold in the state that cannot be produced here.
     */
    @Test fun aRenameThatFailsLeavesThePreviousListWhole() {
        val store = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertTrue(store.save(listOf(shopBudget())))
        java.io.File(tmp.root, Mode.BUSINESS.budgetStem + ".enc.part").writeBytes(byteArrayOf(0))
        val madeReadOnly = tmp.root.setWritable(false)
        org.junit.Assume.assumeTrue(
            "this filesystem still lets the directory be written to, so a failed rename cannot be produced here",
            madeReadOnly || !tmp.root.canWrite(),
        )
        try {
            val refused = store.save(
                listOf(Budgets.Budget("shop-2", "لن تُحفظ", "YER", december, listOf(Budgets.Line("بضاعة", 1000L, "")))),
            )
            assertFalse("the save reported success although the rename could not happen", refused)
        } finally {
            tmp.root.setWritable(true)
        }
        // The write itself did land - the temp file is no longer the single byte it was planted with - so what failed was the rename,
        // which is the step this case is about.
        val planted = java.io.File(tmp.root, Mode.BUSINESS.budgetStem + ".enc.part")
        assertTrue("the temp file was never written, so this case did not exercise a failed rename", planted.length() > 1L)
        assertEquals(listOf("ميزانية الدكان"), BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem).load().map { it.name })
    }
    /**
     * A category or a name that arrives with a space around it is the same words as one typed cleanly, so the load trims it: otherwise
     * «بضاعة » opens a second line for a category the budget already has, and a person appears twice in the by-person view under two
     * spellings of one name (19 Dec 2026).
     */
    @Test fun aCategoryAndANameAreReadBackTrimmed() {
        val store = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)
        assertTrue(store.save(listOf(Budgets.Budget("b1", "ميزانية", "YER", december, listOf(Budgets.Line("  بضاعة  ", 100000L, "  حامد "))))))
        val read = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem).load().single()
        assertEquals("بضاعة", read.lines.single().category)
        assertEquals("حامد", read.lines.single().responsible)
    }

    /**
     * The legacy reader - the one a hand-edited or older file arrives through - trims too, and it had no case while the record reader did
     * (audit, 19 Dec 2026). This hands the store a JSON body with the spaces in it, exactly as such a file would carry them.
     */
    @Test fun theLegacyReaderTrimsACategoryAndANameToo() {
        val json = "{\"budgets\":[{\"id\":\"b1\",\"name\":\"ميزانية\",\"currency\":\"YER\",\"start\":\"2026-12-01\",\"end\":\"2026-12-31\"," +
            "\"lines\":[{\"category\":\"  بضاعة  \",\"budgeted_minor\":100000,\"responsible\":\"  حامد \"}]}]}"
        val read = BudgetStore.decode(json)
        assertEquals(1, read.size)
        assertEquals("بضاعة", read.single().lines.single().category)
        assertEquals("حامد", read.single().lines.single().responsible)
    }

}
