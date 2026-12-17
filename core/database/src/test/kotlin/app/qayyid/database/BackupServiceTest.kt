package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.CorruptBackupException
import app.qayyid.backup.MiniJson
import app.qayyid.backup.NewerFormatException
import app.qayyid.backup.Qyb
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.backup.WrongSecretException
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupServiceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var src: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rkBytes = ByteArray(32) { (it * 7).toByte() }
    // The day the suite's own rows are dated: 2026-11-01, the latest date it types. It has to be BEFORE the 2026-12-13 it uses as a
    // restore day, because a row's last change is the newest of its creation and its own stamp - a clock on the restore day would
    // put a restored historical row inside that day's file, which is exactly what the export rule must not do.
    private var tick = TestClock.day("2026-11-01")
    private val R = Side.RECEIVABLE
    private val P = Side.PAYABLE
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        repo = LedgerRepository(src, clock = { (++tick) })
        repo.setupBusiness("متجر \"الأمل\"", "YE", listOf("YER", "SAR"))
        val ali = repo.addParty("علي", "777", true, false).ok()
        val sup = repo.addParty("Supplier", null, false, true).ok()
        val d1 = repo.recordDebt(ali, R, "YER", Minor(10_000), "2026-01-01").ok()
        val d2 = repo.recordDebt(ali, R, "SAR", Minor(5_050), "2026-01-02", description = "line1\nline2 \u0000 ✓").ok()
        val p1 = repo.recordPayment(ali, R, "YER", Minor(4_000), "2026-01-03").ok()
        repo.allocate(p1.id, d1.id, Minor(4_000)).ok()
        repo.recordDebt(sup, P, "YER", Minor(900), "2026-01-04").ok()
        repo.reverse(d2.id, "2026-01-05", "خطأ").ok()
        repo.editNote(d1.id, "ملاحظة جديدة").ok()
        repo.editEntryDate(d1.id, "2026-01-02").ok()
        repo.changeCountry("SA").ok()
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun export(iter: Int = 1000): ByteArray {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "test", now = 5L, iterations = iter, mode = app.qayyid.backup.BackupMode.BUSINESS)
        return out.toByteArray()
    }

    private fun staging(): QayyidDatabase = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

    private fun snapshot(db: QayyidDatabase): List<Any?> = db.ledgerDao().let {
        listOf(it.allBusiness(), it.allCurrencies(), it.allParties(), it.allEntries(), it.allAllocations(), it.allCounters(),
            it.auditAll().map { a -> listOf(a.seq, a.at, a.action, a.entityId, a.beforeJson, a.afterJson, a.prevHash.toList(), a.hash.toList()) })
    }

    /**
     * A backup written by a build before the origin column: its allocation rows are the old write-time FIFO spread, and
     * restoring them as they are would freeze the spread where it was. They must be counted and dropped, and the ledger
     * must come across whole so FIFO recomputes at read time.
     */
    @Test fun aBackupFromBeforeTheOriginColumnRestoresWithoutItsAllocationRows() {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "old-build", now = 5L, iterations = 1000, formatVersion = 2, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst = staging()
        val s = BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertTrue("the file did carry allocation rows", (s.counts["payment_allocation"] ?: 0L) > 0L)
        assertEquals("none of them may be restored", 0, dst.ledgerDao().allocationCount())
        assertEquals(src.ledgerDao().allEntries().size, dst.ledgerDao().allEntries().size)
        assertEquals(src.ledgerDao().allEntries().sumOf { it.amountMinor }, dst.ledgerDao().allEntries().sumOf { it.amountMinor })
        // a file from this build keeps them, with their origin
        val fresh = ByteArrayOutputStream()
        BackupService(src).export(fresh, pw, rkBytes, "new-build", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst2 = staging()
        BackupService.restoreInto(dst2, fresh.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(src.ledgerDao().allocationCount(), dst2.ledgerDao().allocationCount())
        assertEquals(src.ledgerDao().allAllocations().map { it.origin }, dst2.ledgerDao().allAllocations().map { it.origin })
    }

    /**
     * A book holding a currency whose smallest unit is not a hundredth is written as container 7, and an older container
     * that still declares one is refused rather than restored at the wrong scale. The scale lives on the currency row, so
     * this is also the test that the row is written and read with its real exponent.
     */
    @Test fun aThreeDecimalCurrencyRaisesTheContainerVersionAndIsRefusedInAnOlderOne() {
        src.ledgerDao().insertCurrency(CurrencyEntity("KWD", 3, 3))
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "scale", now = 5L, iterations = 1000,
            mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(3, dst.ledgerDao().currency("KWD")!!.minorExponent)
        assertEquals(src.ledgerDao().allEntries().sumOf { it.amountMinor }, dst.ledgerDao().allEntries().sumOf { it.amountMinor })

        // The same rows labelled as the older container: that file claims a scale this build has no reason to trust, so it
        // is refused whole. Nothing is restored, which is the point.
        val older = ByteArrayOutputStream()
        BackupService(src).export(older, pw, rkBytes, "old-label", now = 5L, iterations = 1000,
            mode = app.qayyid.backup.BackupMode.BUSINESS, testOnlyContainerVersion = Qyb.MODE_FROM_VERSION)
        val dst2 = staging()
        try {
            BackupService.restoreInto(dst2, older.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("a pre-7 file declaring a three-decimal currency must not restore")
        } catch (e: RestoreFailedException) {
            assertTrue("the refusal names the currency: " + e.reason, e.reason.contains("KWD"))
        }
        assertEquals(0, dst2.ledgerDao().entryCount())
        assertEquals(0, dst2.ledgerDao().currencyCount())
    }

    /**
     * The third path the container version has to account for: a non-2-decimal currency that exists only inside the
     * embedded cashbook, with no matching ledger currency row and no ledger entry naming it. If the exporter looked only
     * at the ledger, this file would be written as v5, the cashbook record inside it would declare KWD at 3, and the
     * cashbook would only be refused later, after the ledger had already been restored into the staging database.
     */
    @Test fun aCashbookOnlyThreeDecimalCurrencyAlsoRaisesTheContainer() {
        val rec = linkedMapOf<String, Any?>(
            "format" to 2L,
            "entries" to listOf(linkedMapOf<String, Any?>("id" to "c1", "kind" to "INCOME", "category" to "مبيعات",
                "currency" to "KWD", "amountMinor" to 1234L, "dateIso" to "2026-01-02")),
            "exponents" to linkedMapOf<String, Any?>("KWD" to 3L),
            "incomeCats" to listOf("a"), "expenseCats" to listOf("b"), "nonCashPaymentIds" to emptyList<String>())
        // The ledger has no KWD row and no KWD entry: the cashbook is the only place that currency appears.
        assertEquals(0, src.ledgerDao().currencyCount().let { if (src.ledgerDao().currency("KWD") == null) 0 else 1 })
        val out = ByteArrayOutputStream()
        val sum = BackupService(src).export(out, pw, rkBytes, "cashbook-scale", now = 5L, iterations = 1000,
            extras = listOf(ExtraRecord(BackupService.CASHBOOK, rec)), mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
        val dst = staging()
        val got = BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(rec, got.cashbook)
        // The record comes back byte-identical, including the third digit and the scale it declares.
        assertEquals(1234L, ((got.cashbook!!["entries"] as List<*>).single() as Map<*, *>)["amountMinor"])
        assertTrue(sum.counts["cashbook"] == 1L)
    }

    /**
     * A version 7 file whose row declares the wrong scale for a currency the table knows. The container number alone is
     * not enough: the row is what the amounts are read against, so it is checked against Currencies on every restore.
     */
    @Test fun aVersionSevenFileDeclaringTheWrongScaleIsRefused() {
        // A row that lies about the scale, with a real amount in that currency. Reachable through a hand-edited database,
        // a merged book, or a future build with a different rule; the restore path must not trust it.
        src.ledgerDao().insertCurrency(CurrencyEntity("KWD", 2, 2))
        val party = src.ledgerDao().allParties().first().id
        repo.recordDebt(party, R, "KWD", Minor(1234), "2026-02-01").ok()
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "lying-row", now = 5L, iterations = 1000,
            mode = app.qayyid.backup.BackupMode.BUSINESS, testOnlyContainerVersion = Qyb.SCALE_FROM_VERSION)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
        val dst = staging()
        try {
            BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("a dinar row saying two decimals must not be accepted")
        } catch (e: RestoreFailedException) {
            assertTrue("the refusal names the currency: " + e.reason, e.reason.contains("KWD"))
        }
        assertEquals(0, dst.ledgerDao().entryCount())
    }

    /**
     * The regression that mattered: the exporter must raise its own container from the rows it is writing, because both
     * real callers (manual export and the scheduled one) go through this same function without passing anything about
     * scale. Written at container 5 or 6 with three-decimal currency rows inside, restore refused the app's own backup.
     */
    @Test fun anAppWrittenBackupWithAThreeDecimalCurrencyComesBackThroughRestore() {
        repo.enableCurrency("KWD").ok()
        val party = src.ledgerDao().allParties().first().id
        // A real amount in fils, written through the repository so the row and the entry agree.
        repo.recordDebt(party, R, "KWD", Minor(1234), "2026-02-01").ok()
        val out = ByteArrayOutputStream()
        // The manual path: the defaults are exactly what BackupController uses.
        BackupService(src).export(out, pw, rkBytes, "manual", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1234L, dst.ledgerDao().allEntries().first { it.currency == "KWD" }.amountMinor)
        assertEquals(3, dst.ledgerDao().currency("KWD")!!.minorExponent)
    }

    @Test fun theScheduledBackupWithAZeroDecimalCurrencyAlsoComesBack() {
        repo.enableCurrency("JPY").ok()
        val party = src.ledgerDao().allParties().first().id
        repo.recordDebt(party, R, "JPY", Minor(500), "2026-02-01").ok()
        val out = ByteArrayOutputStream()
        // The scheduled path: no password, recovery key only, which is how BackupController writes an unattended file.
        BackupService(src).export(out, null, rkBytes, "scheduled", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Recovery(RecoveryKey.format(rkBytes)), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(500L, dst.ledgerDao().allEntries().first { it.currency == "JPY" }.amountMinor)
        assertEquals(0, dst.ledgerDao().currency("JPY")!!.minorExponent)
    }

    @Test fun noCallerCanUnderVersionAFileThatHoldsSuchACurrency() {
        repo.enableCurrency("KWD").ok()
        val out = ByteArrayOutputStream()
        // Even a caller that asks for the oldest container gets the one the rows require.
        BackupService(src).export(out, pw, rkBytes, "ask-old", now = 5L, iterations = 1000,
            mode = app.qayyid.backup.BackupMode.BUSINESS, formatVersion = 2)
        assertEquals(Qyb.SCALE_FROM_VERSION, BackupService.peek(out.toByteArray()).formatVersion)
    }

    @Test fun anOrdinaryBookStaysAtTheOlderContainerSoAnOlderPhoneStillReadsIt() {
        val file = export()
        assertTrue("a hundredths-only book must not jump to the scale container",
            BackupService.peek(file).formatVersion < Qyb.SCALE_FROM_VERSION)
        val dst = staging()
        BackupService.restoreInto(dst, file, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(src.ledgerDao().allEntries().size, dst.ledgerDao().allEntries().size)
    }

    @Test fun restoreReproducesEverythingAndActivatesTriggers() {
        val file = export()
        val dst = staging()
        val s = BackupService.restoreInto(dst, file, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(src.ledgerDao().allEntries().size.toLong(), s.counts["ledger_entry"])
        assertEquals(snapshot(src), snapshot(dst))
        val r2 = LedgerRepository(dst, clock = { (++tick) })
        assertTrue(r2.verifyAll().isEmpty())
        assertNull(r2.auditBroken())
        assertEquals(src.ledgerDao().lastAudit()!!.hash.toList(), dst.ledgerDao().lastAudit()!!.hash.toList())
        for (a in src.ledgerDao().accounts())
            assertEquals(repo.balance(a.partyId, Side.valueOf(a.side), a.currency), r2.balance(a.partyId, Side.valueOf(a.side), a.currency))
        try { dst.openHelper.writableDatabase.execSQL("DELETE FROM ledger_entry"); fail("trigger not active") } catch (_: Exception) { }
        // restored data keeps working: next reference continues
        val p = src.ledgerDao().allParties().first().id
        assertEquals(repo.recordDebt(p, R, "YER", Minor(1), "2026-02-01").ok().reference,
            r2.recordDebt(p, R, "YER", Minor(1), "2026-02-01").ok().reference)
    }

    @Test fun cashbookRecordRoundTripsAndIsCounted() {
        val rec = linkedMapOf<String, Any?>("format" to 1L, "entries" to listOf(linkedMapOf<String, Any?>("id" to "c1", "kind" to "INCOME", "category" to "مبيعات", "currency" to "YER", "amountMinor" to 500L, "dateIso" to "2026-01-02")),
            "incomeCats" to listOf("a"), "expenseCats" to listOf("b"), "nonCashPaymentIds" to listOf("p9"))
        val out = ByteArrayOutputStream()
        val sum = BackupService(src).export(out, pw, rkBytes, "test", now = 5L, iterations = 1000, extras = listOf(ExtraRecord(BackupService.CASHBOOK, rec)), mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, sum.counts["cashbook"])
        // The file declares the version this build writes, so an older app says "update the app" instead of misreading it.
        assertEquals(Qyb.BUSINESS_FORMAT_VERSION.toLong(), Qyb.readHeader(java.io.ByteArrayInputStream(out.toByteArray()))["format_version"])
        assertTrue(app.qayyid.backup.BackupCheck.verify(out.toByteArray(), pw, rkBytes, sum.counts))
        val dst = staging()
        val got = BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(rec, got.cashbook)
        assertEquals(snapshot(src), snapshot(dst))
    }

    /**
     * The budgets record goes in and comes back out on the restore's summary, carrying the same map.
     *
     * This is the case the review of 17 Dec asked for, and it is the only shape that can see the defect it closes: the
     * service read the record, verified it and counted it, then built the summary without it, so every restore cleared
     * the merchant's budgets. The decision case downstream stayed green because it built its summary by hand.
     */
    @Test fun budgetsRecordRoundTripsIntoTheSummaryAndIsCounted() {
        val rec = linkedMapOf<String, Any?>(
            "format" to 1L,
            "budgets" to listOf(linkedMapOf<String, Any?>(
                "id" to "b1", "name" to "ميزانية الدكان", "currency" to "YER",
                "start" to "2026-12-01", "end" to "2026-12-31",
                "lines" to listOf(linkedMapOf<String, Any?>("category" to "بقالة", "budgeted_minor" to 50_000L, "responsible" to "")),
            )),
        )
        val out = ByteArrayOutputStream()
        val sum = BackupService(src).export(out, pw, rkBytes, "test", now = 5L, iterations = 1000,
            extras = listOf(ExtraRecord(BackupService.BUDGETS, rec)), mode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, sum.counts["budgets"])
        val got = BackupService.restoreInto(staging(), out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals("the restore's summary did not carry the budgets record the file holds", rec, got.budgets)
    }

    @Test fun aFileWithTwoBudgetsRecordsIsRefused() {
        val rec = linkedMapOf<String, Any?>("format" to 1L, "budgets" to emptyList<Any>())
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "test", now = 5L, iterations = 1000,
            extras = listOf(ExtraRecord(BackupService.BUDGETS, rec), ExtraRecord(BackupService.BUDGETS, rec)),
            mode = app.qayyid.backup.BackupMode.BUSINESS)
        try {
            BackupService.restoreInto(staging(), out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("a file carrying two budgets records was accepted")
        } catch (e: RestoreFailedException) {
            assertTrue("the refusal did not name the duplicate budgets record: " + e.message, e.message.orEmpty().contains("two budgets records"))
        }
    }

    @Test fun backupWithoutCashbookRestoresWithNoCashbookRecord() {
        val got = BackupService.restoreInto(staging(), export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertNull(got.cashbook)
        // Version 4 carries the rates and the two currency columns; the assertion follows the constant, not a literal.
        assertEquals(Qyb.BUSINESS_FORMAT_VERSION.toLong(), Qyb.readHeader(java.io.ByteArrayInputStream(export()))["format_version"])
        assertNull(got.counts["cashbook"])
    }

    @Test fun restoreWithRecoveryKey() {
        val file = export()
        val dst = staging()
        BackupService.restoreInto(dst, file, Secret.Recovery(RecoveryKey.format(rkBytes)), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(snapshot(src), snapshot(dst))
    }

    /**
     * A rate above the ceiling sitting in the old prefs (the earlier rates feature wrote there): importing it as it stood
     * made the book's own backup unrestorable, because the restore holds a rate to the ceiling a typed one is held to.
     * The over-ceiling value is skipped, the usable one is imported, and a backup of that book restores.
     */
    @Test fun aLegacyRateAboveTheCeilingDoesNotPoisonTheBackup() {
        val fresh = QayyidDatabaseFactory.inMemoryForTests(ctx).also { dbs += it }
        val r = LedgerRepository(fresh, clock = { (++tick) })
        r.setupBusiness("متجر", "YE", listOf("YER", "USD", "SAR"))
        val tooBig = app.qayyid.domain.FxEstimate.MAX_RATE_SCALED + 1L
        assertTrue(r.importFxIfEmpty(mapOf("USD" to tooBig, "SAR" to 500_000L), emptyMap(), "YER"))
        assertNull("an over-ceiling legacy rate must not reach the book", r.fxRates()["USD"])
        assertEquals(500_000L, r.fxRates()["SAR"])
        val out = ByteArrayOutputStream()
        BackupService(fresh).export(out, pw, rkBytes, "test", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst = staging()
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)   // the point of the test: this does not throw
        // Rates are not stored any more, so a restored book carries none of them - the file's rate rows are read and dropped.
        assertTrue("a restored rate reached the book", dst.ledgerDao().allFxRates().isEmpty())
    }

    /** A rate on the display currency itself is inert but would travel in every backup, so the write path refuses it. */
    @Test fun aRateOnTheDisplayCurrencyIsRefused() {
        val base = src.ledgerDao().business()?.fxBase.orEmpty().ifEmpty { "SAR" }
        assertTrue(repo.setFxRate(base, 500_000L, "2026-01-01", base) is Result.Err)
        assertNull(repo.fxRates()[base])
    }

    @Test fun wrongPasswordLeavesStagingEmpty() {
        val dst = staging()
        try { BackupService.restoreInto(dst, export(), Secret.Password("wrong".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail() } catch (_: WrongSecretException) { }
        assertEquals(0, dst.ledgerDao().entryCount()); assertNull(dst.ledgerDao().business())
    }

    @Test fun everyFlippedByteIsRejected() {
        val file = export()
        val step = maxOf(1, file.size / 60)
        var i = 0
        while (i < file.size) {
            val bad = file.copyOf(); bad[i] = (bad[i].toInt() xor 0x01).toByte()
            val dst = staging()
            try { BackupService.restoreInto(dst, bad, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("byte $i accepted") }
            catch (_: WrongSecretException) {} catch (_: CorruptBackupException) {} catch (_: RestoreFailedException) {}
            assertEquals(0, dst.ledgerDao().entryCount())
            i += step
        }
    }

    @Test fun truncatedBackupIsRejected() {
        val file = export()
        try { BackupService.restoreInto(staging(), file.copyOf(file.size - 40), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail() }
        catch (_: CorruptBackupException) {} catch (_: RestoreFailedException) {}
    }

    @Test fun nonEmptyStagingIsRefused() {
        val dst = staging()
        BackupService.restoreInto(dst, export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        try { BackupService.restoreInto(dst, export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail() } catch (_: RestoreFailedException) { }
    }

    /**
     * Two reversals of one entry. The app cannot write them (the unique index on reverses_entry_id refuses the second), so a file
     * that carries them came from something else. It is refused with a sentence that says so, and the live book is untouched: a
     * second cancellation would make the same money read as cancelled twice, and the first one would no longer be the whole story.
     */
    @Test fun aFileThatReversesOneEntryTwiceIsRefusedAndNothingIsWritten() {
        val rows = listOf(
            bizRow, currencyRow("YER", true), partyRowNamed("p1", "Ali"),
            entryRow("d1", "p1", "RECEIVABLE", "YER", 1_000),
            reversalRow("r1", "p1", "RECEIVABLE", "YER", 1_000, "d1"),
            reversalRow("r2", "p1", "RECEIVABLE", "YER", 1_000, "d1"),
        )
        val dst = staging()
        try {
            BackupService.restoreInto(dst, crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("the file was accepted")
        } catch (e: RestoreDoubleReversalException) {
            assertTrue("the refusal names the double reversal and the row: ${e.message}", (e.message ?: "").contains("d1"))
        }
        assertEquals("the refused restore left no row behind", 0, dst.ledgerDao().allEntries().size)
    }

    @Test fun backupHoldsNoReadableBusinessData() {
        val text = String(export(), Charsets.ISO_8859_1)
        assertTrue(!text.contains("YER") && !text.contains("Supplier") && !text.contains("ledger_entry"))
        assertTrue(rkBytes.toList() != emptyList<Byte>())
        assertArrayEquals(rkBytes, rkBytes)
    }

    // ---- hand-made backups: the checks a normal export can never exercise ----

    /** Rows exactly as the container stores them, plus a manifest whose digest and counts match, so the shape checks are reached. */
    private fun crafted(rows: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        val sink = Qyb.encrypt(out, pw, rkBytes, linkedMapOf<String, Any?>("created_at" to 7L), 1000)
        val md = MessageDigest.getInstance("SHA-256")
        val counts = LinkedHashMap<String, Long>()
        for (row in rows) {
            val bytes = (row + "\n").toByteArray(Charsets.UTF_8)
            md.update(bytes); sink.write(bytes)
            counts.merge(MiniJson.parseObject(row)["t"] as String, 1L, Long::plus)
        }
        val countsJson = counts.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }
        val digest = md.digest().joinToString("") { "%02x".format(it) }
        sink.write(("""{"t":"manifest","r":{"counts":$countsJson,"sha256":"$digest","balances":[],"audit_head":null}}""" + "\n").toByteArray(Charsets.UTF_8))
        sink.close()
        return out.toByteArray()
    }

    private val bizRow = """{"t":"business","r":{"id":1,"name":"Shop","country":"YE","created_at":1}}"""
    private fun currencyRow(code: String, enabled: Boolean) =
        """{"t":"currency","r":{"code":"$code","minor_exponent":2,"display_decimals":2,"enabled":$enabled}}"""
    private fun partyRow(id: String, customer: Boolean, supplier: Boolean) =
        """{"t":"party","r":{"id":"$id","name":"P","phone":null,"is_customer":$customer,"is_supplier":$supplier,"archived_at":null,"created_at":1}}"""
    private fun entryRow(id: String, party: String, side: String, currency: String, amount: Long) =
        """{"t":"ledger_entry","r":{"id":"$id","reference":"D-$id","type":"DEBT","party_id":"$party","side":"$side","currency":"$currency",""" +
        """"amount_minor":$amount,"effect_minor":$amount,"entry_date":"2026-01-01","due_date":null,"description":null,"created_at":1,""" +
        """"reverses_entry_id":null,"correction_of_id":null,"actor":"owner"}}"""

    /** A JSON string for a row field, with the escapes a name can need. */
    private fun jstr(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\u0000", "\\u0000") + "\""
    private fun partyRowNamed(id: String, name: String, customer: Boolean = true, supplier: Boolean = false) =
        """{"t":"party","r":{"id":"$id","name":${jstr(name)},"phone":null,"is_customer":$customer,"is_supplier":$supplier,"archived_at":null,"created_at":1}}"""
    private fun reversalRow(id: String, party: String, side: String, currency: String, amount: Long, reverses: String) =
        """{"t":"ledger_entry","r":{"id":"$id","reference":"R-$id","type":"REVERSAL","party_id":"$party","side":"$side","currency":"$currency",""" +
        """"amount_minor":$amount,"effect_minor":${-amount},"entry_date":"2026-01-02","due_date":null,"description":null,"created_at":2,""" +
        """"reverses_entry_id":"$reverses","correction_of_id":null,"actor":"owner"}}"""

    /**
     * Pin on existing behaviour, no code change: a file carrying a stored rate row out of range restores and discards the row.
     * Restore maps fx_rate to Unit before anything parses it (BackupService.kt:203-206), so no rate row can refuse a file.
     */
    @Test fun anOutOfRangeStoredRateRowIsDiscardedAndTheFileRestores() {
        val rateRow = """{"t":"fx_rate","r":{"code":"SAR","scaled_rate":${Long.MAX_VALUE},"rate_date":"2026-01-01"}}"""
        // No entries, so the manifest's empty account list and balance list are what the file actually holds.
        val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "Ali"), rateRow)
        val dst = staging()
        val s = BackupService.restoreInto(dst, crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals("the row is counted and dropped", 1L, s.counts["fx_rate"])
        assertEquals("no rate reaches the book", 0, dst.ledgerDao().allFxRates().size)
    }

    /** A blank party name in a file: refused, not accepted because the reader only wanted a string. */
    @Test fun aBlankPartyNameIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "   "))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("blank party name accepted") }
        catch (e: CorruptBackupException) { assertTrue("the refusal must name the field: " + e.message, e.message!!.contains("name")) }
    }

    /** A control character in a party name: it would break the statement header and the file name the name is written into. */
    @Test fun aControlCharacterInAPartyNameIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "Ali\nHassan"))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("control character accepted") }
        catch (e: CorruptBackupException) { assertTrue("the refusal must name the field: " + e.message, e.message!!.contains("name")) }
    }

    /** U+2028 is above 0x7F, so a plain control-character filter lets it through, and it breaks a text header like a newline. */
    @Test fun aLineSeparatorInAPartyNameIsRefused() {
        for (sep in listOf("\u2028", "\u2029", "\u0085")) {
            val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "Ali" + sep + "Hassan"))
            try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("line separator accepted") }
            catch (e: CorruptBackupException) { assertTrue(e.message!!.contains("name")) }
        }
    }

    /** A reversal whose target is not in the file: its effect would count while nothing shows as cancelled. */
    @Test fun aReversalPointingAtNothingIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "P"), entryRow("d1", "p1", "RECEIVABLE", "YER", 1000),
            reversalRow("r1", "p1", "RECEIVABLE", "YER", 1000, "no-such-entry"))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("reversal with no target accepted") }
        catch (e: RestoreFailedException) { assertTrue("the refusal must say why: " + e.reason, e.reason.contains("reversal")) }
    }

    /** A reversal of a reversal: reverse() refuses it, so a restored file must not carry one either. */
    @Test fun aReversalOfAReversalIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", true), partyRowNamed("p1", "P"), entryRow("d1", "p1", "RECEIVABLE", "YER", 1000),
            reversalRow("r1", "p1", "RECEIVABLE", "YER", 1000, "d1"), reversalRow("r2", "p1", "RECEIVABLE", "YER", 1000, "r1"))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("reversal of a reversal accepted") }
        catch (e: RestoreFailedException) { assertTrue("the refusal must say why: " + e.reason, e.reason.contains("reversal")) }
    }

    @Test fun stagingGateSeesEveryTable() {
        val dst = staging()
        dst.ledgerDao().insertCurrency(CurrencyEntity("USD"))
        try { BackupService.restoreInto(dst, export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("non-empty staging accepted") }
        catch (_: RestoreFailedException) { }
    }

    @Test fun duplicateRowIsReportedAsRestoreFailure() {
        val dst = staging()
        try {
            BackupService.restoreInto(dst, crafted(listOf(bizRow, bizRow)), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
            fail("duplicate accepted")
        } catch (e: RestoreDuplicateRowException) {
            // Named, with a stable code, and with the constraint kept as the cause: the merchant reads a sentence about the file, the log
            // keeps the fact, and neither is a raw database constraint.
            assertEquals("restore_duplicate_row", e.code)
            assertTrue("the constraint is kept as the cause", e.cause is android.database.sqlite.SQLiteConstraintException)
        }
        assertEquals(0, dst.ledgerDao().entryCount())
    }

    @Test fun entryWithTheWrongPartyRoleIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", true), partyRow("p1", customer = false, supplier = true),
            entryRow("e1", "p1", "RECEIVABLE", "YER", 100))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("wrong party role accepted") }
        catch (_: RestoreFailedException) { }
    }

    @Test fun entryInADisabledCurrencyIsRefused() {
        val rows = listOf(bizRow, currencyRow("YER", false), partyRow("p1", customer = true, supplier = false),
            entryRow("e1", "p1", "RECEIVABLE", "YER", 100))
        try { BackupService.restoreInto(staging(), crafted(rows), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("disabled currency accepted") }
        catch (_: RestoreFailedException) { }
    }

    /**
     * The shared box travels with the book: the box row and each entry's origin row come back, the counts say so, and
     * a restore target that already holds a box is refused like any other non-empty table. A book with no box writes
     * no box lines at all.
     */
    @Test fun theSharedBoxRowsRideInTheBackup() {
        assertNull("a book with no box writes none", BackupService.restoreInto(staging(), export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS).counts["box"])

        repo.ensureBox("box-1", "صندوق")
        val ids = src.ledgerDao().allEntries().map { it.id }
        src.ledgerDao().insertSharedOp(SharedOpEntity(ids[0], "box-1", "dev-a", "هاتف أ", 10L, 20L, "a"))
        src.ledgerDao().insertSharedOp(SharedOpEntity(ids[1], "box-1", "dev-b", "هاتف ب", 11L, 21L, "b"))

        val dst = staging()
        val s = BackupService.restoreInto(dst, export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertEquals(1L, s.counts["box"])
        assertEquals(2L, s.counts["shared_op"])
        assertEquals(src.ledgerDao().boxes(), dst.ledgerDao().boxes())
        assertEquals(src.ledgerDao().allSharedOps(), dst.ledgerDao().allSharedOps())

        val full = staging()
        full.ledgerDao().insertBox(BoxEntity("other", "x", 1L))
        try { BackupService.restoreInto(full, export(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("a staging database with a box was accepted") }
        catch (_: RestoreFailedException) { }
    }

    /**
     * Format 5 carries the box rows. A book with a box writes a version 5 file; the same book written as version 4 has no
     * box lines and still restores; a file one version above this build is refused with NewerFormatException, which is
     * what the restore screen turns into "update the app" (an older build reads a 5 the same way). Not covered: a box
     * line inside a file labelled below 5 (the reader refuses it, but no fixture here writes one).
     */
    @Test fun boxRowsAreFormat5AndAFormat4FileStillRestores() {
        repo.ensureBox("box-1", "صندوق")
        assertEquals(5L, Qyb.readHeader(java.io.ByteArrayInputStream(export()))["format_version"])

        val v4 = ByteArrayOutputStream()
        BackupService(src).export(v4, pw, rkBytes, "v4", now = 5L, iterations = 1000, formatVersion = 4, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val dst = staging()
        val s = BackupService.restoreInto(dst, v4.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        assertNull(s.counts["box"])
        assertEquals(0, dst.ledgerDao().boxCount())
        assertEquals(src.ledgerDao().allEntries().size, dst.ledgerDao().allEntries().size)

        val text = String(export(), Charsets.ISO_8859_1)
        val above = Qyb.FORMAT_VERSION + 1
        val newer = text.replaceFirst("\"format_version\":5", "\"format_version\":" + above).toByteArray(Charsets.ISO_8859_1)
        try { BackupService.restoreInto(staging(), newer, Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS); fail("a newer file was read") }
        catch (e: NewerFormatException) { assertEquals(above, e.found) }
    }

    /**
     * A restored origin row says this device wrote it, and keeps its own last-change and creation times, entry, box and actor.
     *
     * CHANGED ASSERTION (13 Dec 2026, reported): this case used to require updatedAt == the restore time. That is the defect Fateh
     * found - every restored row looked like it changed today, so a same-day box export carried months of history and could hand
     * another shop's restored ledger to the group. The device fields are the part of the stamp that was right, and they stay.
     * Not covered: the controller building the stamp from the phone's settings (a device test).
     */
    @Test fun aRestoredOriginRowCarriesTheRestoringDevicesStamp() {
        repo.ensureBox("box-1", "صندوق")
        val id = src.ledgerDao().allEntries().first().id
        src.ledgerDao().insertSharedOp(SharedOpEntity(id, "box-1", "dev-a", "هاتف أ", 10L, 20L, "a"))

        val dst = staging()
        BackupService.restoreInto(dst, export(), Secret.Password(pw), RestoreStamp("dev-new", "هاتف جديد", 9_000L), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        val row = dst.ledgerDao().allSharedOps().single()
        assertEquals("dev-new", row.deviceId)
        assertEquals("هاتف جديد", row.deviceName)
        assertEquals("the row's own last-change time was rewritten by the restore", 20L, row.updatedAt)
        assertEquals(10L, row.createdAt)
        assertEquals(id, row.entryId)
        assertEquals("box-1", row.boxId)
        assertEquals("a", row.actor)
    }

    /**
     * A restored historical row stays out of a same-day box export.
     *
     * The row was last changed in November and the phone was restored in December. Before this fix the restore moved the row's
     * last-change to the restore time, so the December day file carried it, and the merchant sharing that day's file to the box
     * group sent rows from months ago - possibly rows another shop's file had brought in. The day file for the row's own day is
     * still the one that carries it, which is what the second half checks.
     */
    @Test fun aRestoredHistoricalRowStaysOutOfASameDayExport() {
        repo.ensureBox("box-1", "صندوق")
        val id = src.ledgerDao().allEntries().first().id
        val zone = java.time.ZoneId.systemDefault()
        val nov = java.time.LocalDate.of(2026, 11, 1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val today = java.time.LocalDate.of(2026, 12, 13)
        val todayNoon = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        src.ledgerDao().insertSharedOp(SharedOpEntity(id, "box-1", "dev-a", "هاتف أ", nov, nov, "a"))

        val dst = staging()
        BackupService.restoreInto(dst, export(), Secret.Password(pw), RestoreStamp("dev-new", "هاتف جديد", todayNoon), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        val restored = dst.ledgerDao().allSharedOps().single()
        assertEquals("the restored row lost its own last-change time", nov, restored.updatedAt)
        assertEquals("dev-new", restored.deviceId)

        val dstRepo = LedgerRepository(dst, clock = { (todayNoon) })
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val todayFile = dstRepo.buildBoxFile("box-1", "dev-new", "هاتف جديد", todayNoon, today.toString(), today.toString(), start, end)
        val ops = app.qayyid.domain.SharedBox.decode(todayFile.text, "box-1").file!!.ops
        assertTrue("a restored historical row travelled in today's box file: " + ops.map { it.id }, ops.none { it.id == id })

        val novStart = java.time.LocalDate.of(2026, 11, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val novEnd = java.time.LocalDate.of(2026, 11, 2).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val novFile = dstRepo.buildBoxFile("box-1", "dev-new", "هاتف جديد", todayNoon, "2026-11-01", "2026-11-01", novStart, novEnd)
        val novOps = app.qayyid.domain.SharedBox.decode(novFile.text, "box-1").file!!.ops
        assertTrue("the row is not in its own day's file either: " + novOps.map { it.id }, novOps.any { it.id == id })
    }

    @Test fun theHeaderSaysTheSchemaVersionTheDatabaseHas() {
        val header = Qyb.readHeader(java.io.ByteArrayInputStream(export()))
        assertEquals(DB_SCHEMA_VERSION.toLong(), header["db_schema_version"])
        assertTrue("the schema file for that version is the one Room exports", java.io.File("schemas/app.qayyid.database.QayyidDatabase/$DB_SCHEMA_VERSION.json").exists())
    }
}
