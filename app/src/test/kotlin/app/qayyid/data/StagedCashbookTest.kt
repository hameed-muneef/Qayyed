package app.qayyid.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun aHandOverWhoseOwnCashbookCannotBeOpenedIsNotApplied() {
        val staged = tmp.newFile("s2").apply { writeText("sealed") }; val pending = File(staged.parentFile, "cashbook.pending3")
        val c = StagedCashbook(staged, pending, { kept }, { kept = it }, { unreadable }, { unreadable = it })
        val ok = c.handOff { c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }, unreadableIsOk = false) }
        assertFalse("restored but not applied, never a plain success", ok)
        assertTrue("the file is kept", pending.exists())
        // start-up on the same file still does not block the cashbook
        assertTrue(c.applyPending<String>({ throw IllegalStateException("wrong key") }, { }))
    }
}
