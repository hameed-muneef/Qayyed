package app.qayyid.data

import android.content.pm.ApplicationInfo

/**
 * Debug-only trace of the two write funnels: the thread the work starts on, the thread the continuation comes back on, and the
 * thread the screen's own callback runs on. Nothing else logs a thread id on these paths, so without this a red run cannot say
 * whether a state write reached the composition or the symptom has another cause. It never prints a value, only threads and
 * labels. It is off unless the installed app is a debuggable build, so a release build writes nothing.
 */
object WriteTrace {
    @Volatile private var on = false
    private var seq = 0

    fun init(app: android.app.Application) {
        on = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    fun log(event: String) {
        if (!on) return
        seq += 1
        android.util.Log.w("QAYYID_IO", "#" + seq + " " + event + " thread=" + Thread.currentThread().name)
    }
}
