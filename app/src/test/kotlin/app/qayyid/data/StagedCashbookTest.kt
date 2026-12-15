package app.qayyid.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A restore whose cashbook could not be handed over keeps the staged file, and nothing deletes it unapplied. */
class StagedCashbookTest {
    @get:Rule val tmp = TemporaryFolder()
    private var kept = false

    private fun make(blockRename: Boolean): Triple<StagedCashbook, File, File> {
        val staged = tmp.newFile("cashbook.staged").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending")
        // A non-empty directory under the pending name makes the rename fail, as a refused rename does.
        if (blockRename) { pending.mkdir(); File(pending, "x").writeText("x") }
        return Triple(StagedCashbook(staged, pending, { kept }, { kept = it }), staged, pending)
    }

    @Test fun aRenameThatFailsReportsNotAppliedAndKeepsTheStagedFile() {
        val (c, staged, _) = make(true)
        assertFalse(c.handOff { true })
        assertTrue(staged.exists()); assertTrue(kept)
    }

    @Test fun theKeptFileSurvivesTheDiscardsThatUsedToDeleteIt() {
        val (c, staged, _) = make(true)
        c.handOff { true }
        c.discard() // the back press and the next restore's stage both call this
        assertTrue("the staged cashbook was not deleted unapplied", staged.exists())
    }

    @Test fun aLaterStartAppliesTheKeptFileOnceTheRenameWorks() {
        val (c, staged, pending) = make(true)
        c.handOff { true }
        File(pending, "x").delete(); pending.delete()
        assertTrue(c.retry { pending.exists() })
        assertFalse(staged.exists()); assertFalse(kept)
    }

    @Test fun anAppliedHandOffLeavesNothingKeptAndTheNormalDiscardStillDeletes() {
        val (c, staged, pending) = make(false)
        assertTrue(c.handOff { true })
        assertTrue(pending.exists()); assertFalse(kept)
        val (c2, staged2, _) = make(false).also { }
        c2.discard()
        assertFalse(staged2.exists())
    }

    @Test fun aKeptFileFromRestoreANeverReachesRestoreBWhichCarriesNoCashbook() {
        val (c, staged, pending) = make(true)
        c.handOff { true } // restore A: hand-over failed, file kept
        File(pending, "x").delete(); pending.delete()
        c.forget() // restore B carries no cashbook: commit forgets what A left
        var applied = false
        assertTrue(c.handOff { applied = true; true })
        assertFalse("B's ledger got no cashbook from A", applied)
        assertFalse(staged.exists()); assertFalse(pending.exists()); assertFalse(kept)
    }

    @Test fun aPendingFileLeftByRestoreAIsForgottenToo() {
        val (c, staged, pending) = make(false)
        staged.delete(); pending.writeText("old cashbook")
        c.forget()
        assertFalse(pending.exists())
    }

    private var unreadable = false

    @Test fun aPendingFileThatCannotBeOpenedIsKeptNotRetriedAndDoesNotBlock() {
        val staged = tmp.newFile("s"); val pending = tmp.newFile("cashbook.pending2").apply { writeText("sealed") }
        val c = StagedCashbook(staged, pending, { kept }, { kept = it }, { unreadable }, { unreadable = it })
        var reads = 0
        assertTrue("the cashbook is not blocked", c.applyPending<String>({ reads++; throw IllegalStateException("wrong key") }, { }))
        assertTrue("the file is kept, never deleted unread", pending.exists()); assertTrue(unreadable)
        assertTrue(c.applyPending<String>({ reads++; "x" }, { }))
        assertEquals("no second attempt", 1, reads)
        c.clearUnreadable()
        assertFalse(unreadable)
    }

    /**
     * The two ways a hand-over used to fail with nothing to record: a rename that returned false, and a pending file that could not be read
     * when an unreadable file must not pass. Both still return false, and now they also say which of the two it was, from a closed set.
     */
    @Test fun aRefusedRenameNamesItselfRatherThanFailingSilently() {
        val (c, _, _) = make(true)
        assertFalse(c.handOff { true })
        assertEquals(StagedCashbook.HandOverFailure.STAGED_NOT_MOVED, c.handOverFailure)
        assertNull("nothing threw, so there is no exception to report", c.applyFailure)
    }

    @Test fun anUnreadableHandOverFileNamesItselfRatherThanPassingAsNothingToDo() {
        val staged = tmp.newFile("s3").apply { writeText("sealed") }
        val pending = File(staged.parentFile, "cashbook.pending4")
        val c = StagedCashbook(staged, pending, { kept }, { kept = it })
        val ok = c.handOff { c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }, unreadableIsOk = false) }
        assertFalse(ok)
        assertEquals(StagedCashbook.HandOverFailure.PENDING_UNREADABLE, c.handOverFailure)
    }

    @Test fun theStartPathStillTreatsAnUnreadableFileAsNothingToDoAndNamesNothing() {
        val staged = tmp.newFile("s4").apply { writeText("sealed") }
        val pending = File(staged.parentFile, "cashbook.pending5").apply { writeText("sealed") }
        val c = StagedCashbook(staged, pending, { kept }, { kept = it })
        assertTrue("a start must not be blocked by a file this phone cannot open", c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }))
        assertNull("the start path is not a hand-over and has no failure to name", c.handOverFailure)
    }

    @Test fun aHandOverThatAppliesNamesNoFailure() {
        val (c, _, _) = make(false)
        assertTrue(c.handOff { c.applyPending<String>({ "cash" }, { }) })
        assertNull(c.handOverFailure)
        assertNull(c.applyFailure)
    }

    /**
     * The retry path's own failures, each named. It used to return false with nothing recorded, so a retry that could not hand the cash book over
     * reached the merchant's warning with nothing in the ring to identify it by.
     */
    @Test fun aRetryWhoseRenameFailsNamesItself() {
        // The staged file is owed (kept is true) and the pending name sits in a directory that does not exist, so the move cannot happen while
        // pending itself is absent - that is the rename failure, not a pending file in the way.
        val staged = tmp.newFile("retry1").apply { writeText("cash") }
        val pending = File(tmp.root, "missing-dir/cashbook.pending")
        val c = StagedCashbook(staged, pending, { true }, { })
        assertFalse(c.retry { true })
        assertEquals(StagedCashbook.HandOverFailure.STAGED_NOT_MOVED, c.handOverFailure)
    }

    @Test fun aRetryWithAPendingFileInTheWayNamesThatRatherThanTheRename() {
        val staged = tmp.newFile("retry2").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.retry2").apply { writeText("earlier") }
        val c = StagedCashbook(staged, pending, { true }, { })
        assertFalse(c.retry { true })
        assertEquals(StagedCashbook.HandOverFailure.PENDING_ALREADY_PRESENT, c.handOverFailure)
    }

    @Test fun aHandOverWhoseOwnCashbookCannotBeOpenedIsNotApplied() {
        val staged = tmp.newFile("s2").apply { writeText("sealed") }; val pending = File(staged.parentFile, "cashbook.pending3")
        val c = StagedCashbook(staged, pending, { kept }, { kept = it }, { unreadable }, { unreadable = it })
        val ok = c.handOff { c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }, unreadableIsOk = false) }
        assertFalse("restored but not applied, never a plain success", ok)
        assertTrue("the file is kept", pending.exists())
        // start-up on the same file still does not block the cashbook
        assertTrue(c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }))
    }

    private var open = false
    private fun withFlag(staged: File, pending: File) =
        StagedCashbook(staged, pending, { kept }, { kept = it }, { false }, { }, { open }, { open = it })

    @Test fun aKillBetweenTheSwapAndTheRenameStillGetsTheCashbookAppliedAtNextStart() {
        val staged = tmp.newFile("cashbook.staged.k").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.k")
        kept = false; open = false
        // the commit: swap is final, the flag goes up, and the process dies before handOff renames anything
        withFlag(staged, pending).markHandoffOpen(true)
        assertTrue(open); assertFalse("no rename ever failed, so the kept flag is not raised", kept)
        assertTrue(staged.exists()); assertFalse(pending.exists())
        // a back press or a later stage must not delete it unapplied
        withFlag(staged, pending).discard()
        assertTrue("the staged cashbook survived the discard", staged.exists())
        // next start: a fresh object over the same files and flags
        var applied = false
        assertTrue(withFlag(staged, pending).retry { applied = pending.exists(); true })
        assertTrue("the staged cashbook was applied at start", applied)
        assertFalse(open); assertFalse(kept)
    }

    @Test fun withoutTheFlagAStagedFileFromAnUncommittedStageIsNotAppliedAtStart() {
        val staged = tmp.newFile("cashbook.staged.u").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.u")
        kept = false; open = false
        var applied = false
        withFlag(staged, pending).retry { applied = pending.exists(); true }
        assertFalse("a stage that was never committed is not applied", applied)
        assertTrue(staged.exists())
    }

    @Test fun anAppliedHandOverClearsTheFlag() {
        val staged = tmp.newFile("cashbook.staged.a").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.a")
        kept = false; open = false
        val c = withFlag(staged, pending); c.markHandoffOpen(true)
        assertTrue(c.handOff { true }); assertFalse(open)
    }

    @Test fun aStageThatWasNeverCommittedDoesNotRaiseTheFlag() {
        val staged = tmp.newFile("cashbook.staged.n").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.n")
        open = false
        withFlag(staged, pending).markHandoffOpen(false) // cashbook_staged_own is false: this restore did not stage it
        assertFalse(open)
    }

    @Test fun noStagedFileMeansNoFlag() {
        val staged = File(tmp.root, "cashbook.staged.none"); val pending = File(tmp.root, "cashbook.pending.none")
        open = false
        withFlag(staged, pending).markHandoffOpen(true)
        assertFalse(open)
    }

    private var applied = false
    private fun withApplied(staged: File, pending: File) =
        StagedCashbook(staged, pending, { kept }, { kept = it }, { false }, { }, { open }, { open = it }, { applied }, { applied = it })

    @Test fun aPendingFileThatCannotBeDeletedIsNotAppliedASecondTime() {
        val staged = File(tmp.root, "cashbook.staged.d")
        // a directory with a file inside under the pending name: readable by our fake read, not deletable
        val pending = File(tmp.root, "cashbook.pending.d"); pending.mkdir(); File(pending, "x").writeText("x")
        applied = false
        var applies = 0
        val c = withApplied(staged, pending)
        assertTrue(c.applyPending({ "snap" }, { applies++ }))
        assertEquals(1, applies); assertTrue("the applied marker is up", applied)
        // the next start: no second application
        assertTrue(withApplied(staged, pending).applyPending({ "snap" }, { applies++ }))
        assertEquals("not applied again", 1, applies)
        // once the file can be deleted, the next start clears the marker and still does not apply
        File(pending, "x").delete()
        assertTrue(withApplied(staged, pending).applyPending({ "snap" }, { applies++ }))
        assertFalse(applied); assertEquals(1, applies)
    }

    @Test fun aNewRestoreAfterAFailedDeleteIsApplied() {
        val staged = tmp.newFile("cashbook.staged.e").apply { writeText("cash") }
        val pending = File(tmp.root, "cashbook.pending.e")
        applied = true // left by an earlier restore
        var applies = 0
        assertTrue(withApplied(staged, pending).handOff { withApplied(staged, pending).applyPending({ "snap" }, { applies++ }) })
        assertEquals("the new restore was applied", 1, applies)
    }

    @Test fun aStagedFileWaitingBehindAnEarlierPendingIsNeverSilentlyDiscarded() {
        // restore 1 was applied but its pending could not be deleted: the pending is still there and the applied marker is up.
        // restore 2 staged a file and its rename failed: kept and the hand-off flag are up.
        val staged = tmp.newFile("cashbook.staged.z").apply { writeText("new") }
        val pending = File(tmp.root, "cashbook.pending.z").apply { writeText("old") }
        var applied = true; var open2 = true; kept = true
        val appliedContents = mutableListOf<String>()
        val c = StagedCashbook(staged, pending, { kept }, { kept = it }, { false }, { }, { open2 }, { open2 = it }, { applied }, { applied = it })
        val ok = c.retry { c.applyPending<String>({ pending.readText() }, { appliedContents += it }) }
        c.discard()
        assertTrue("restore 2's cashbook was applied, not thrown away", ok && appliedContents == listOf("new"))
        assertFalse("nothing waits any more", staged.exists() || pending.exists() || kept || open2 || applied)
        assertFalse("the earlier restore was not applied a second time", appliedContents.contains("old"))
    }

    @Test fun aStagedFileWhoseRenameStillFailsStaysOnDiskAndKeepsWaiting() {
        val staged = tmp.newFile("cashbook.staged.y").apply { writeText("new") }
        val pending = File(tmp.root, "cashbook.pending.y").apply { writeText("old") }
        var applied = true; var open2 = true; kept = true
        val c = StagedCashbook(staged, pending, { kept }, { kept = it }, { false }, { }, { open2 }, { open2 = it }, { applied }, { applied = it })
        // the earlier pending goes away but a directory now sits under the pending name, so the rename cannot land
        val ok = c.retry { val r = c.applyPending<String>({ "x" }, { }); pending.mkdir(); File(pending, "z").writeText("z"); r }
        c.discard()
        assertFalse(ok)
        assertTrue("the staged file is still on disk", staged.exists())
        assertTrue("and still marked as waiting", kept || open2)
    }

    @Test fun aSecondRestoreCannotStageOverAWaitingCashbookAndNothingIsReset() {
        // restore 1 committed, its hand-over rename failed: kept is up and the staged file holds cashbook 1, not applied.
        val (c, staged, _) = make(true)
        assertFalse(c.handOff { true })
        val before = staged.readText()
        var wrote = false
        val refused = try { c.stageNew { it.writeText("cashbook 2"); wrote = true }; false } catch (e: CashbookStillWaitingException) { true }
        assertTrue("restore 2 was refused", refused)
        assertFalse("restore 2 never wrote", wrote)
        assertEquals("cashbook 1 is untouched", before, staged.readText())
        assertTrue("and still marked as waiting, the flag was not reset", kept)
        // the cancel path of restore 2 leaves it alone too
        c.discard()
        assertEquals(before, staged.readText())
    }

    @Test fun aSecondRestoreStagesNormallyWhenNothingIsWaiting() {
        val staged = tmp.newFile("cashbook.staged.w")
        val pending = File(tmp.root, "cashbook.pending.w")
        val c = StagedCashbook(staged, pending, { kept }, { kept = it })
        kept = false
        c.stageNew { it.writeText("cashbook 2") }
        assertEquals("cashbook 2", staged.readText())
    }

    @Test fun afterTheMerchantAgreesTheWaitingCashbookIsGoneAndTheNewRestoreStages() {
        val (c, staged, pending) = make(true) // restore 1's hand-over failed: kept is up, staged holds cashbook 1
        assertFalse(c.handOff { true })
        // refused first, and nothing was touched by the refusal
        assertTrue(try { c.refuseIfWaiting(); false } catch (e: CashbookStillWaitingException) { true })
        assertTrue(staged.exists()); assertTrue(kept)
        // he agrees: the waiting cashbook goes, then the new restore stages
        c.discardWaiting()
        assertFalse("the waiting cashbook is gone", staged.exists())
        assertFalse("and the flag is clear", kept)
        c.stageNew { it.writeText("cashbook 2") }
        assertEquals("cashbook 2", staged.readText())
    }

    @Test fun aRestoreWithoutACashbookAlsoGetsThroughAfterTheMerchantAgrees() {
        val (c, staged, _) = make(true)
        assertFalse(c.handOff { true })
        assertTrue(try { c.refuseIfWaiting(); false } catch (e: CashbookStillWaitingException) { true })
        c.discardWaiting()
        c.refuseIfWaiting() // no longer refused; this restore stages no file at all
        assertFalse(staged.exists()); assertFalse(kept)
    }
}
