package app.qayyid.data

import app.qayyid.database.KeyWrapper
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Plain JUnit: encrypted file, legacy migration, loud failure on damage, backup copy, strict reading, payment method rule. */
class CashbookStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Stand-in for the Keystore wrapper: XOR plus a check tail, so a changed byte is detected like a GCM tag would. */
    private class FakeWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray {
            if (blob.size < 2 || blob[blob.size - 2] != 0x11.toByte() || blob[blob.size - 1] != 0x22.toByte()) throw IllegalStateException("tag mismatch")
            return blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private fun dir() = tmp.newFolder()
    private fun files(d: File, legacy: File? = null) = CashbookFiles(d, FakeWrapper(), legacy, base = "cashbook", mode = Mode.BUSINESS)
    private fun store(d: File, legacy: File? = null) = CashbookStore(files(d, legacy), FakeWrapper())
    private fun unreadable(block: () -> Unit): CashbookUnreadableException {
        try { block() } catch (e: CashbookUnreadableException) { return e }
        fail("expected CashbookUnreadableException"); throw IllegalStateException()
    }

    @Test fun fileIsEncryptedAtRest() {
        val d = dir(); val s = store(d)
        s.addEntry(CashKind.INCOME, "SecretCategoryXYZ", "YER", 12345, "2026-03-04", "private note")
        val bytes = File(d, "cashbook.enc").readBytes()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertFalse(text.contains("SecretCategoryXYZ")); assertFalse(text.contains("private note")); assertFalse(text.contains("amountMinor"))
        assertEquals(1, store(d).snapshot().entries.size)
    }

    @Test fun missingCashbookIsEmptyButNotUnreadable() {
        assertTrue(store(dir()).snapshot().entries.isEmpty())
    }

    @Test fun legacyPlainFileIsMigratedVerifiedAndRemoved() {
        val d = dir(); val legacy = File(d, "qayyid_cashbook.json")
        legacy.writeText("""{"entries":[{"id":"c_1","kind":"EXPENSE","category":"إيجار","currency":"YER","amountMinor":5000,"dateIso":"2026-02-01","note":"x"}],"incomeCats":["مبيعات نقدية"],"expenseCats":["إيجار","مخصص"]}""")
        val snap = store(d, legacy).snapshot()
        assertEquals(1, snap.entries.size); assertEquals(5000L, snap.entries[0].amountMinor)
        assertEquals(listOf("إيجار", "مخصص"), snap.expenseCats)
        assertFalse(legacy.exists()); assertTrue(File(d, "cashbook.enc").exists())
        assertEquals(snap, store(d, legacy).snapshot())
    }

    @Test fun damagedLegacyFileFailsLoudlyAndStaysUntouched() {
        val d = dir(); val legacy = File(d, "qayyid_cashbook.json")
        legacy.writeText("""{"entries":[{"id":"c_1","kind":"EXPENSE","category":"x","amountMinor":5000,"dateIso":"2026-02-01"}]}""") // no currency
        unreadable { store(d, legacy).snapshot() }
        assertTrue(legacy.exists()); assertFalse(File(d, "cashbook.enc").exists())
    }

    @Test fun corruptFileIsNeverShownAsEmptyAndNeverOverwritten() {
        val d = dir(); val s = store(d)
        s.addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", null)
        val f = File(d, "cashbook.enc"); val b = f.readBytes(); b[b.size - 3] = (b[b.size - 3] + 1).toByte(); f.writeBytes(b)
        val damaged = f.readBytes()
        unreadable { store(d).snapshot() }
        unreadable { store(d).addEntry(CashKind.INCOME, "b", "YER", 5, "2026-01-02", null) }
        unreadable { store(d).deleteEntry("x") }
        unreadable { store(d).setPaymentCash("p1", false) }
        assertTrue(damaged.contentEquals(f.readBytes()))
        f.writeBytes(byteArrayOf(1, 2, 3)); unreadable { store(d).snapshot() }
    }

    @Test fun lastGoodCopyIsKeptAndCanBeRestored() {
        val d = dir(); val s = store(d)
        s.addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", null)
        s.addEntry(CashKind.INCOME, "b", "YER", 200, "2026-01-02", null) // the copy now holds the state with one entry
        val f = File(d, "cashbook.enc"); f.writeBytes(ByteArray(40) { 7 })
        val e = unreadable { store(d).snapshot() }
        assertTrue(e.hasBackupCopy)
        val back = store(d).restoreBackupCopy()
        assertEquals(1, back.entries.size)
        assertTrue(File(d, "cashbook.enc.corrupt").exists())
        assertEquals(1, store(d).snapshot().entries.size)
    }

    @Test fun noCopyMeansNoRestore() {
        val d = dir(); store(d).addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", null)
        File(d, "cashbook.enc").writeBytes(ByteArray(40) { 7 })
        val e = unreadable { store(d).snapshot() }
        assertFalse(e.hasBackupCopy)
        unreadable { store(d).restoreBackupCopy() }
    }

    @Test fun strictReaderRefusesMissingOrWrongFieldsAndNewerFormat() {
        fun bad(entry: String) = try { CashbookCodec.fromMap(CashbookCodec.parse("""{"format":1,"entries":[$entry]}"""), mode = Mode.BUSINESS); false } catch (_: CashbookCodec.FormatException) { true }
        val ok = """"id":"c","kind":"INCOME","category":"x","currency":"YER","amountMinor":5,"dateIso":"2026-01-01""""
        assertFalse(bad("{$ok}"))
        assertTrue(bad("""{"id":"c","kind":"INCOME","category":"x","amountMinor":5,"dateIso":"2026-01-01"}""")) // no currency
        assertTrue(bad("""{"id":"c","kind":"INCOME","category":"x","currency":"YER","dateIso":"2026-01-01"}""")) // no amount
        assertTrue(bad("""{"id":"c","kind":"INCOME","category":"x","currency":"YER","amountMinor":5}""")) // no date
        assertTrue(bad("""{"id":"c","kind":"INCOME","category":"x","currency":"YER","amountMinor":5,"dateIso":"2026-13-45"}"""))
        assertTrue(bad("""{"id":"c","kind":"OTHER","category":"x","currency":"YER","amountMinor":5,"dateIso":"2026-01-01"}"""))
        assertTrue(bad("""{"id":"c","kind":"INCOME","category":"x","currency":"YER","amountMinor":"5","dateIso":"2026-01-01"}"""))
        try { CashbookCodec.fromMap(CashbookCodec.parse("""{"format":2,"entries":[]}"""), mode = Mode.BUSINESS); fail() } catch (_: CashbookCodec.FormatException) { }
        try { CashbookCodec.fromMap(CashbookCodec.parse("""{"entries":[]}"""), mode = Mode.BUSINESS); fail() } catch (_: CashbookCodec.FormatException) { }
    }

    /**
     * The sheet's ceiling used to be a UI rule: the reader accepted an entry of 10^15 minor that no screen would have let
     * him type, so a hand-edited backup could put a number in the book that the app then shows and cannot explain. The
     * refusal names the entry, so a refused restore says which row is wrong.
     */
    @Test fun theAmountCeilingIsABookRuleNotAScreenRule() {
        val over = app.qayyid.domain.Ledger.MAX_UNITS + 1L
        val entry = """{"id":"cash-7","kind":"INCOME","category":"x","currency":"YER","amountMinor":$over,"dateIso":"2026-01-01"}"""
        val e = try { CashbookCodec.fromMap(CashbookCodec.parse("""{"format":1,"entries":[$entry]}"""), mode = Mode.BUSINESS); null } catch (x: CashbookCodec.FormatException) { x }
        assertNotNull("an amount above the ceiling must be refused", e)
        assertTrue("the refusal must name the entry: " + e!!.message, e.message!!.contains("cash-7"))
        // at the ceiling it is accepted, so the bound is the same one the sheet uses and not a tighter one
        val atCap = """{"id":"cash-8","kind":"INCOME","category":"x","currency":"YER","amountMinor":${app.qayyid.domain.Ledger.MAX_UNITS},"dateIso":"2026-01-01"}"""
        assertEquals(1, CashbookCodec.fromMap(CashbookCodec.parse("""{"format":1,"entries":[$atCap]}"""), mode = Mode.BUSINESS).entries.size)
        // and the store refuses to write one, so nothing this app writes can be refused by its own reader
        val d = dir(); val st = store(d)
        try { st.addEntry(CashKind.INCOME, "x", "YER", over, "2026-01-01", null); fail("the store accepted an amount above the ceiling") } catch (_: IllegalArgumentException) { }
    }

    @Test fun codecRoundTripKeepsEverything() {
        val s = CashbookSnapshot(listOf(CashEntry("c1", CashKind.EXPENSE, "إيجار \"x\"", "SAR", 99, "2026-05-06", "سطر\nثان")), listOf("a"), listOf("b", "c"), setOf("p2", "p1"), mode = Mode.BUSINESS)
        assertEquals(s, CashbookCodec.fromMap(CashbookCodec.parse(CashbookCodec.json(s)), mode = Mode.BUSINESS))
    }

    /**
     * Format 3 is cancellations as well as closes, and the decoder refuses a format-3 file with no dailyClosings array.
     *
     * The closing writer was deleted on 20 Dec 2026. If the field went with it, a file this build writes and an older build reads
     * would be rejected on a file that merely holds a cancelled row - data loss by format, not by intent. So the array is still
     * written, empty, and this case pins both halves: what this build writes carries it, and a format-3 map that has it empty
     * with a cancelled row still decodes.
     */
    @Test fun aFormatThreeFileStillCarriesAnEmptyClosingsArrayAndStillDecodes() {
        val s = store(dir())
        val entry = s.addEntry(CashKind.INCOME, "مبيعات", "YER", 500, LocalClock.today().toString(), "note").entries.single()
        val cancelled = s.cancelEntry(entry.id, at = 100L)
        assertEquals("this case needs a cancelled row to be format 3", 3L, CashbookCodec.toMap(cancelled)["format"])
        val map = CashbookCodec.toMap(cancelled)
        assertTrue("a file this build writes no longer carries the dailyClosings array", map.containsKey("dailyClosings"))
        assertEquals("the closings array this build writes is not empty", emptyList<Any?>(), map["dailyClosings"])
        val back = CashbookCodec.fromMap(map, mode = Mode.BUSINESS)
        assertEquals("a format-3 map with an empty closings array and a cancelled row did not decode", cancelled.entries.size, back.entries.size)
        assertTrue("the cancelled row came back live", back.entries.single().cancelled)
        assertTrue("a decoded file grew closings out of nothing", back.dailyClosings.isEmpty())
    }

    @Test fun manualCashCancellationIsPreservedAsTombstoneAndExcludedFromTotals() {
        val s = store(dir())
        val entry = s.addEntry(CashKind.INCOME, "مبيعات", "YER", 500, LocalClock.today().toString(), "note").entries.single()
        val cancelled = s.cancelEntry(entry.id, at = 100L).entries.single()
        assertTrue(cancelled.cancelled)
        assertEquals(100L, cancelled.cancelledAt)
        assertEquals(1, s.snapshot().entries.size)
        assertEquals(3L, CashbookCodec.toMap(s.snapshot())["format"])
        val summary = CashbookAggregator.summarize(
            CashbookAggregator.unifiedItems(Snapshot(null, listOf("YER"), emptyList(), emptyList()), s.snapshot()),
            "YER",
        )
        assertEquals(0L, summary.incomeMinor)
        assertTrue(summary.items.single().cancelled)
    }

    @Test fun backupRecordRoundTrip() {
        val d = dir(); val s = store(d)
        assertEquals(null, s.backupRecord())
        s.addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", "n"); s.setPaymentCash("p1", false)
        val rec = s.backupRecord()!!
        val d2 = dir(); val s2 = store(d2); s2.applyBackupRecord(rec)
        assertEquals(s.snapshot(), s2.snapshot())
    }

    @Test fun paymentMethodRule() {
        val party = PartyEntity("p", "n", null, true, false, null, 1L)
        fun pay(id: String, amt: Long) = LedgerEntryEntity(id, "R-$id", "PAYMENT", "p", "RECEIVABLE", "YER", amt, -amt, "2026-01-02", null, null, 2L, null, null, "t")
        val ledger = Snapshot(null, listOf("YER"), listOf(party), listOf(pay("pay1", 100), pay("pay2", 300)))
        val d = dir(); val s = store(d)
        // Decided by Hameed: every payment counts. A non-cash flag left in an older cashbook is kept but has no effect.
        s.setPaymentCash("pay2", false)
        val items = CashbookAggregator.unifiedItems(ledger, s.snapshot())
        assertEquals(setOf("auto_pay1", "auto_pay2"), items.map { it.id }.toSet())
        assertFalse(CashPolicy.ONLY_CASH_PAYMENTS)
        assertTrue(CashPolicy.moves("anything", CashbookSnapshot.EMPTY))
    }

    @Test fun futureDatedEntryIsRefusedAndTodayIsAccepted() {
        val s = store(dir())
        s.addEntry(CashKind.INCOME, "a", "YER", 100, LocalClock.today().toString(), null)
        try { s.addEntry(CashKind.INCOME, "a", "YER", 100, LocalClock.today().plusDays(1).toString(), null); fail("future date accepted") } catch (_: IllegalArgumentException) {}
        assertEquals(1, s.snapshot().entries.size)
    }

    @Test fun reservedCategoryNamesCannotBeAddedOrRenamedTo() {
        val s = store(dir())
        val before = s.snapshot()
        assertEquals(before, s.addCategory(CashKind.INCOME, "  تحصيل عملاء "))
        assertEquals(before, s.addCategory(CashKind.EXPENSE, "سداد موردين"))
        val first = before.incomeCats.first()
        assertEquals(before, s.renameCategory(CashKind.INCOME, first, "تحصيل عملاء"))
        assertTrue(s.addCategory(CashKind.INCOME, "اسم عادي").incomeCats.contains("اسم عادي"))
    }

    /**
     * The opening balance is gone (22 Dec 2026): its category is not offered, a stored list that still carries it is shown without it, and a
     * row written in it before the rule is ignored by every figure rather than counted as income.
     */
    @Test fun theOpeningBalanceCategoryIsNoLongerOfferedAndAStoredOneIsIgnored() {
        val d = dir()
        val f = files(d)
        f.save(CashbookSnapshot(emptyList(), listOf("a", "b"), listOf("x"), mode = Mode.BUSINESS))
        val s = CashbookStore(f, FakeWrapper())
        val inc = s.snapshot().categoriesFor(CashKind.INCOME)
        assertFalse("the opening balance is still offered as an income category", inc.contains(CashbookSnapshot.OPENING_BALANCE_CAT))
        assertFalse(CashbookSnapshot.DEFAULT_INCOME_CATS.contains(CashbookSnapshot.OPENING_BALANCE_CAT))
        // A file written by an older build still carries it in its saved list: the screen must not put it back in front of him.
        f.save(CashbookSnapshot(emptyList(), listOf("a", CashbookSnapshot.OPENING_BALANCE_CAT), listOf("x"), mode = Mode.BUSINESS))
        assertFalse(CashbookStore(f, FakeWrapper()).snapshot().categoriesFor(CashKind.INCOME).contains(CashbookSnapshot.OPENING_BALANCE_CAT))
        // And a row already written in it stays in the file, ignored by the feed the figures are built from.
        val e = s.addEntry(CashKind.INCOME, CashbookSnapshot.OPENING_BALANCE_CAT, "YER", 5000, LocalClock.today().toString(), null)
        assertEquals("the stored row must not be rewritten", CashbookSnapshot.OPENING_BALANCE_CAT, e.entries.first().category)
        val items = CashbookAggregator.unifiedItems(
            Snapshot(null, listOf("YER"), emptyList(), emptyList()), e,
        )
        assertTrue("an opening-balance row is still in the cashbook feed", items.none { it.category == CashbookSnapshot.OPENING_BALANCE_CAT })
    }

    @Test fun renamingAnotherCategoryToOpeningBalanceIsRefused() {
        val s = store(dir())
        val before = s.snapshot()
        val first = before.categoriesFor(CashKind.INCOME).first { it != CashbookSnapshot.OPENING_BALANCE_CAT }
        assertEquals(before, s.renameCategory(CashKind.INCOME, first, " " + CashbookSnapshot.OPENING_BALANCE_CAT + " "))
    }

    @Test fun addingACategoryDoesNotBringTheOpeningBalanceBackAndResetRestoresDefaults() {
        val f = files(dir())
        f.save(CashbookSnapshot(emptyList(), listOf("a"), listOf("x"), mode = Mode.BUSINESS))
        val s = CashbookStore(f, FakeWrapper())
        val inc = s.addCategory(CashKind.INCOME, "b").categoriesFor(CashKind.INCOME)
        assertFalse("adding a category brought the opening balance back", inc.contains(CashbookSnapshot.OPENING_BALANCE_CAT))
        assertEquals(CashbookSnapshot.DEFAULT_INCOME_CATS, s.resetCategories(CashKind.INCOME).categoriesFor(CashKind.INCOME))
    }

    @Test fun openingBalanceIsNeverOfferedAsExpenseCategory() {
        assertFalse(store(dir()).snapshot().categoriesFor(CashKind.EXPENSE).contains(CashbookSnapshot.OPENING_BALANCE_CAT))
    }
}
