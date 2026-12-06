package app.qayyid.data

import app.qayyid.QayyidApp
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Secret
import app.qayyid.database.BackupService

/**
 * A restore on a FRESH INSTALL, meaning no mode exists at all (neither database file nor a swap marker), can bring in a personal file and
 * has no mode to put it in. The decisions are pure and tested; the one function that touches the phone proves the file first.
 *
 * An install that already has ANY mode is left alone: it upgrades to business and touches nothing. The mode check of the ordinary restore
 * still refuses a personal file there, with no side effects.
 */
object FreshInstallRestore {

    /** True only for the case that needs a mode made: nothing exists yet and the file is personal. */
    fun needsCreate(fileMode: BackupMode, hasAnyMode: Boolean): Boolean = !hasAnyMode && fileMode == BackupMode.PERSONAL

    /** The mode a restore must run in. Without a create it is whatever the app is already in, and the ordinary mode check decides. */
    fun target(fileMode: BackupMode, hasAnyMode: Boolean, active: Mode): Mode =
        if (needsCreate(fileMode, hasAnyMode)) Mode.PERSONAL else active

    /**
     * Proves the file, then makes the personal mode and makes it active, and returns the mode the ordinary restore must use. The order is
     * the validate-first ruling: the whole file is checked in a scratch database with NO side effect, and only a file that passed makes a
     * mode. A file that fails leaves nothing behind: no database, no key, no pref.
     */
    fun prepare(app: QayyidApp, bytes: ByteArray, secret: Secret): Mode {
        val info = BackupService.peek(bytes)
        val any = app.hasAnyMode()
        if (!needsCreate(info.mode, any)) return app.mode()
        BackupController(app, Mode.PERSONAL).validate(bytes, secret, BackupMode.PERSONAL)
        app.createMode(Mode.PERSONAL)
        // The mode is MADE here but not made ACTIVE: the pref is written by the screen only after commit() succeeded. Writing it now would
        // leave the pointer on an empty personal book if the staging or the swap failed, and hasAnyMode() is true from this line on, so the
        // fresh-install path would never offer itself again.
        return Mode.PERSONAL
    }
}
