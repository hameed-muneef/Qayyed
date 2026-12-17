package app.qayyid.data

import app.qayyid.database.KeyWrapper
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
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
}
