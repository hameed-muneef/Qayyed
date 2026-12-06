package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A restore that was ROLLED BACK at start leaves the OLD book in place, so the cashbook a half-finished restore staged or marked must go:
 * applying it later would put one restore's cashbook on the other book's ledger. This covers the drop itself; that store() calls it on a
 * rollback is the one line in QayyidApp.store.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RollbackForgetsCashbookTest {
    private val app get() = ApplicationProvider.getApplicationContext<QayyidApp>()

    @Test fun aRollbackDropsTheWaitingCashbookAndItsFlags() {
        val mode = Mode.BUSINESS
        val ctl = BackupController(app, mode)
        val prefs = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)
        val staged = java.io.File(app.noBackupFilesDir, mode.cashStem + ".staged")
        val pending = java.io.File(app.noBackupFilesDir, mode.cashStem + ".pending")
        staged.parentFile?.mkdirs(); pending.parentFile?.mkdirs()
        staged.writeText("staged"); pending.writeText("pending")
        prefs.edit()
            .putBoolean(mode.prefPrefix + "cashbook_staged_kept", true)
            .putBoolean(mode.prefPrefix + "cashbook_handoff_open", true)
            .putBoolean(mode.prefPrefix + "cashbook_pending_applied", true)
            .putBoolean(mode.prefPrefix + "cashbook_staged_own", true)
            .commit()

        ctl.forgetCashbookAfterRollback()

        assertFalse("the staged file is gone", staged.exists())
        assertFalse("the pending file is gone", pending.exists())
        assertFalse("kept flag", prefs.getBoolean(mode.prefPrefix + "cashbook_staged_kept", false))
        assertFalse("hand-off open flag", prefs.getBoolean(mode.prefPrefix + "cashbook_handoff_open", false))
        assertFalse("applied flag", prefs.getBoolean(mode.prefPrefix + "cashbook_pending_applied", false))
        assertFalse("staged-own flag", prefs.getBoolean(mode.prefPrefix + "cashbook_staged_own", false))
    }
}
