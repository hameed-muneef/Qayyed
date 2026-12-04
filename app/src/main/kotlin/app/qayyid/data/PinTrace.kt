package app.qayyid.data

import android.content.pm.ApplicationInfo

/**
 * Debug-only trace of the PIN path: what arrived, how many digits, where the entered digits were cleared and why, and what the
 * check returned. It never prints a digit or anything derived from one. It is off unless the installed app is a debuggable
 * build, so a release build writes nothing.
 */
object PinTrace {
    @Volatile private var on = false
    private var seq = 0

    fun init(app: android.app.Application) {
        on = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    fun log(event: String) {
        if (!on) return
        seq += 1
        android.util.Log.w("QAYYID_PIN", "#" + seq + " " + event)
    }
}
