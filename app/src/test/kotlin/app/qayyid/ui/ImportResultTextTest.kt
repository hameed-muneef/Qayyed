package app.qayyid.ui

import app.qayyid.S
import app.qayyid.database.LedgerRepository
import app.qayyid.domain.SharedBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the merchant reads after a file lands or is refused. Every branch here is a sentence he will act on, so each one is
 * pinned: a refusal never reads like a success, and a count of rows the clock guard threw out is never dropped.
 */
class ImportResultTextTest {

    private fun counts(
        added: Int = 0, updated: Int = 0, same: Int = 0, kept: Int = 0, rejected: Int = 0,
        partiesRejected: Int = 0,
    ) = LedgerRepository.ImportCounts(added, updated, same, kept, rejected, 0, 0, partiesRejected, 0, 0, 0, 0)

    @Test fun aFileThatLandedSaysWhatItAddedAndUpdated() {
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts(added = 3, updated = 1)))
        assertEquals(S.boxImportDone(3, 1), text)
        assertFalse(bad)
    }

    @Test fun aFileWithNothingNewSaysSoRatherThanShowingZeros() {
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts(same = 5)))
        assertEquals(S.boxImportNothing, text)
        assertFalse(bad)
    }

    @Test fun aRowThatWasNewerHereIsCountedAndSaidOutLoud() {
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts(added = 2, kept = 4)))
        assertTrue(text, text.contains(S.boxImportKept(4)))
        assertTrue(text, text.contains(S.boxImportDone(2, 0)))
    }

    @Test fun theEntriesThatStayedAsTheyWereAreNamedByDayPartyAndAmount() {
        val rows = (1..7).map { LedgerRepository.KeptRow("2026-12-0$it", "أبو أحمد", "YER", it * 1_000L) }
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts(added = 1, kept = 7), keptLocalRows = rows))
        // The app's own date shape, as every other screen prints it: the stored ISO value never reaches the screen. Flagged as a
        // changed assertion, because the date shape changed on purpose in the same batch.
        val day = app.qayyid.export.StatementCsv.dateText("2026-12-01")
        assertTrue(text, text.contains(day + " · أبو أحمد · " + formatMinor(1_000L, "YER")))
        assertTrue("the fifth is named", text.contains(app.qayyid.export.StatementCsv.dateText("2026-12-05")))
        assertFalse("the sixth is counted, not named", text.contains(app.qayyid.export.StatementCsv.dateText("2026-12-06")))
        assertTrue(text, text.contains(S.boxImportKeptMore(2)))
    }

    @Test fun rowsRefusedByTheClockGuardAreCountedAndNeverSwallowed() {
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts(rejected = 2, partiesRejected = 1)))
        assertTrue(text, text.contains(S.boxImportRejected(3)))
        assertFalse("a clock guard is not a refusal of the file", bad)
    }

    @Test fun everyRefusalReadsAsARefusal() {
        for (e in SharedBox.ReadError.values()) {
            val (text, bad) = importResultText(LedgerRepository.ImportOutcome(readError = e))
            assertTrue("$e should read as bad", bad)
            assertTrue("$e has no words", text.isNotBlank())
            assertFalse("$e must not claim a count", text.contains(S.boxImportDone(0, 0)))
        }
        for (r in LedgerRepository.Refusal.values()) {
            val (text, bad) = importResultText(LedgerRepository.ImportOutcome(refusal = r))
            assertTrue("$r should read as bad", bad)
            assertTrue("$r has no words", text.isNotBlank())
        }
    }

    @Test fun aLockedEntrySaysWhichKindOfProblemItIsRatherThanAFailureInGeneral() {
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(refusal = LedgerRepository.Refusal.LOCKED_ENTRY))
        assertEquals(S.boxImportLocked, text)
        val (other, _) = importResultText(LedgerRepository.ImportOutcome(refusal = LedgerRepository.Refusal.LEDGER))
        assertEquals(S.boxImportFailed, other)
    }

    @Test fun aPlacementClashNamesTheSituationAndTheScreenThatClearsIt() {
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(refusal = LedgerRepository.Refusal.PLACEMENT_CONFLICT))
        assertTrue(bad)
        assertEquals(S.boxImportPlacementClash, text)
        // The way out is the screen's own title, not a description of it, and the house closing line says nothing moved.
        assertTrue("the screen is named by its title", text.contains(S.allocTitle))
        assertTrue("the house line", text.contains("لم يتغير شيء في دفترك"))
        // Both ways out are named with the step that follows them, and so is what to do once the import lands.
        assertTrue("the merchant's own way out", text.contains("ألغِ توزيعك من «توزيع الدفعة على الديون»، أو ألغِ توزيعه من الجهاز الآخر، ثم أعد الاستيراد"))
        assertTrue("what to do after the import", text.contains("بعد الاستيراد وزّع الدفعة بنفسك"))
        assertFalse("the old second way out named the partner as the one to act", text.contains("اطلب من شريكك"))
        // A clash must never fall back to the generic failure: the merchant would have no way out.
        assertFalse(text.contains(S.boxImportFailed))
    }

    @Test fun aPartiesOnlyImportAndAnArchiveRefusalHaveTheirOwnLines() {
        val (t, bad) = importResultText(LedgerRepository.ImportOutcome(LedgerRepository.ImportCounts(0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0)))
        org.junit.Assert.assertEquals("تم استيراد تغييرات العملاء. لم تُضف قيود.", t); org.junit.Assert.assertFalse(bad)
        val (r, rbad) = importResultText(LedgerRepository.ImportOutcome(refusal = LedgerRepository.Refusal.PARTY_HAS_BALANCE))
        org.junit.Assert.assertEquals("تعذّر الاستيراد: العميل لا يزال عليه دين، ولا يمكن أرشفته قبل السداد. لم يتغيّر شيء.", r); org.junit.Assert.assertTrue(rbad)
    }

    @Test fun aPartyBroughtBackNamesItAndSaysWhy() {
        val (text, bad) = importResultText(LedgerRepository.ImportOutcome(counts(added = 1), reactivated = listOf("أحمد", "سعيد")))
        assertTrue(text.contains(S.boxImportReactivated(listOf("أحمد", "سعيد"))))
        assertTrue(text.contains("أحمد، سعيد"))
        assertTrue(text.contains("غير صفري"))
        assertTrue(text.contains("بسبب قيد في هذا الملف"))
        assertFalse(bad)
    }

    @Test fun aPartyThatArrivedActiveAfterBeingArchivedHereIsNamed() {
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts(updated = 1), cameBack = listOf("منى")))
        assertTrue(text.contains(S.boxImportCameBack(listOf("منى"))))
    }

    @Test fun noNamesMeansNoExtraLine() {
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts(added = 3, updated = 1)))
        assertEquals(S.boxImportDone(3, 1), text)
    }

    @Test fun restoreLineNamesThePartiesOrIsAbsent() {
        assertEquals(null, restoreReactivatedLine(emptyList()))
        assertTrue(restoreReactivatedLine(listOf("علي"))!!.contains("علي"))
        assertTrue(restoreReactivatedLine(listOf("علي"))!!.contains("غير صفري"))
    }

    @Test fun namesAreTheNewsSoTheLineDoesNotAlsoSayNothingNew() {
        val (text, _) = importResultText(LedgerRepository.ImportOutcome(counts(same = 2), reactivated = listOf("أحمد")))
        assertFalse(text.contains(S.boxImportNothing))
        assertTrue(text.contains("أحمد"))
        assertFalse("no blank first line", text.startsWith("\n"))
        val (kept, _) = importResultText(LedgerRepository.ImportOutcome(counts(same = 2), keptActive = listOf("منى")))
        assertFalse(kept.contains(S.boxImportNothing)); assertTrue(kept.contains(S.boxImportKeptActive(listOf("منى"))))
        assertFalse("it does not say who held the balance", S.boxImportKeptActive(listOf("منى")).contains("عندك"))
        assertTrue(S.boxImportKeptActive(listOf("منى")).contains("وصل مؤرشفًا") && S.boxImportKeptActive(listOf("منى")).contains("رصيد غير صفري"))
        val (plain, _) = importResultText(LedgerRepository.ImportOutcome(counts(same = 2)))
        assertEquals(S.boxImportNothing, plain)
    }
}
