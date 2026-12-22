package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The two modes' cashbooks, in the one folder the app really uses (no-backup storage), with the names the app gives them. */
class CashbookModesTest {
    @get:Rule val tmp = TemporaryFolder()

    private class W : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray = blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    private fun store(d: File, m: Mode): CashbookStore { val w = W(); return CashbookStore(CashbookFiles(d, w, null, base = m.cashStem, mode = m), w) }
    private val ledger = Snapshot(null, listOf("YER"), emptyList(), emptyList())

    @Test fun businessKeepsCashbookEncAndPersonalHasItsOwnFile() {
        val d = tmp.newFolder()
        store(d, Mode.BUSINESS).addEntry(CashKind.INCOME, "مبيعات", "YER", 100, "2026-03-04", null)
        store(d, Mode.PERSONAL).addEntry(CashKind.INCOME, "راتب", "YER", 200, "2026-03-04", null)
        assertTrue(File(d, "cashbook.enc").exists()); assertTrue(File(d, "cashbook.personal.enc").exists())
    }

    @Test fun aBusinessCashEntryNeverAppearsInThePersonalFeed() {
        val d = tmp.newFolder()
        store(d, Mode.BUSINESS).addEntry(CashKind.INCOME, "مبيعات", "YER", 100, "2026-03-04", null)
        val personal = store(d, Mode.PERSONAL).snapshot()
        assertTrue(CashbookAggregator.unifiedItems(ledger, personal).isEmpty())
        assertEquals(0, personal.entries.size)
    }

    @Test fun aPersonalCashEntryNeverAppearsInTheBusinessFeed() {
        val d = tmp.newFolder()
        store(d, Mode.PERSONAL).addEntry(CashKind.EXPENSE, "طعام", "YER", 100, "2026-03-04", null)
        assertTrue(CashbookAggregator.unifiedItems(ledger, store(d, Mode.BUSINESS).snapshot()).isEmpty())
    }

    @Test fun twoStoresNeverReadTheSameFile() {
        val d = tmp.newFolder()
        val b = store(d, Mode.BUSINESS); val p = store(d, Mode.PERSONAL)
        b.addEntry(CashKind.INCOME, "أ", "YER", 1, "2026-03-04", null)
        p.addEntry(CashKind.INCOME, "ب", "YER", 2, "2026-03-04", null)
        assertEquals("أ", b.snapshot().entries.single().category)
        assertEquals("ب", p.snapshot().entries.single().category)
        // damage one file: the other still reads
        File(d, "cashbook.personal.enc").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals("أ", store(d, Mode.BUSINESS).snapshot().entries.single().category)
        try { store(d, Mode.PERSONAL).snapshot(); org.junit.Assert.fail() } catch (_: CashbookUnreadableException) { }
    }

    @Test fun theTwoStemsNeverTouchEachOthersSiblings() {
        val d = tmp.newFolder()
        val b = store(d, Mode.BUSINESS); val p = store(d, Mode.PERSONAL)
        repeat(2) { b.addEntry(CashKind.INCOME, "أ", "YER", 1, "2026-03-04", null) }
        assertTrue(File(d, "cashbook.enc.bak").exists())
        val business = fingerprint(d, "cashbook.enc")
        repeat(2) { p.addEntry(CashKind.INCOME, "ب", "YER", 2, "2026-03-04", null) }
        assertEquals("no business-stem file appeared, changed, was rewritten or vanished while personal saved", business, fingerprint(d, "cashbook.enc"))
        val personal = fingerprint(d, "cashbook.personal.enc")
        assertTrue(personal.any { it.startsWith("cashbook.personal.enc.bak|") })
        repeat(2) { b.addEntry(CashKind.INCOME, "أ", "YER", 1, "2026-03-04", null) }
        assertEquals("and no personal-stem file changed while business saved", personal, fingerprint(d, "cashbook.personal.enc"))
    }

    /** Name, size, modification time and content of every file under [stem]: a same-name rewrite of the other book's copy would show up here. */
    private fun fingerprint(d: File, stem: String): List<String> =
        (d.list() ?: emptyArray()).filter { it.startsWith(stem) }.sorted().map { n ->
            val f = File(d, n)
            n + "|" + f.length() + "|" + f.lastModified() + "|" + f.readBytes().contentHashCode()
        }

    @Test fun aPersonalStoreCannotBeBuiltWithALegacyPlainFile() {
        val d = tmp.newFolder()
        val legacy = File(d, "qayyid_cashbook.json").also { it.writeText("{}") }
        val message = try {
            CashbookFiles(d, W(), legacy, base = Mode.PERSONAL.cashStem, mode = Mode.PERSONAL); null
        } catch (e: IllegalArgumentException) { e.message }
        assertTrue("a personal store built with the business plain file is refused: " + message,
            message != null && message.contains("must not be built with a legacy plain file"))
        assertEquals("and the file was not touched", "{}", legacy.readText())
        // controls: the business book may have one, and either book may have none
        CashbookFiles(d, W(), legacy, base = Mode.BUSINESS.cashStem, mode = Mode.BUSINESS)
        CashbookFiles(d, W(), null, base = Mode.PERSONAL.cashStem, mode = Mode.PERSONAL)
        CashbookFiles(d, W(), null, base = Mode.BUSINESS.cashStem, mode = Mode.BUSINESS)
    }

    @Test fun onlyTheBusinessBookAdoptsTheLegacyPlainFile() {
        val d = tmp.newFolder()
        assertEquals(File(d, "qayyid_cashbook.json"), CashbookStore.legacyPlainFile(d, Mode.BUSINESS))
        assertNull("personal never adopts the business plain file", CashbookStore.legacyPlainFile(d, Mode.PERSONAL))
    }

    @Test fun personalStartsWithItsOwnDefaultCategories() {
        val d = tmp.newFolder()
        val p = store(d, Mode.PERSONAL).snapshot()
        // The opening balance is gone (22 Dec 2026): it is not one of the personal book's income categories any more.
        assertEquals(listOf("راتب", "مدخول آخر"), p.categoriesFor(CashKind.INCOME))
        assertEquals(listOf("طعام", "إيجار", "مواصلات", "فواتير", "صحة", "تعليم", "مصروف آخر"), p.categoriesFor(CashKind.EXPENSE))
        assertEquals(CashbookSnapshot.DEFAULT_EXPENSE_CATS, store(d, Mode.BUSINESS).snapshot().categoriesFor(CashKind.EXPENSE))
        // a reset in personal goes back to personal's lists, not business's
        val s = store(d, Mode.PERSONAL)
        s.addCategory(CashKind.EXPENSE, "هدايا")
        assertTrue("هدايا" in s.snapshot().categoriesFor(CashKind.EXPENSE))
        assertEquals(Mode.PERSONAL.let { CashbookSnapshot.PERSONAL_EXPENSE_CATS }, s.resetCategories(CashKind.EXPENSE).categoriesFor(CashKind.EXPENSE))
    }

    @Test fun readingAMissingPersonalBookCreatesNoFile() {
        val d = tmp.newFolder()
        store(d, Mode.PERSONAL).snapshot()
        assertFalse(File(d, "cashbook.personal.enc").exists()); assertFalse(File(d, "cashbook.enc").exists())
    }

    @Test fun modeKeyRoundTripsAndUnknownReadsAsBusiness() {
        assertEquals(Mode.PERSONAL, Mode.fromKey("personal")); assertEquals(Mode.BUSINESS, Mode.fromKey("business"))
        assertEquals(Mode.BUSINESS, Mode.fromKey(null)); assertEquals(Mode.BUSINESS, Mode.fromKey("x"))
        assertEquals("cashbook", Mode.BUSINESS.cashStem); assertEquals("qayyid.db", Mode.BUSINESS.slot.db)
    }
}
