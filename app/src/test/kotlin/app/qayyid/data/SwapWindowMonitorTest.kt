package app.qayyid.data

import app.qayyid.QayyidApp
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * The restore window in [BackupController.commit] is excluded from background opens by holding the app's own monitor. That only works while
 * store() and closeForSwap() are the methods that take the same monitor, so this pins that: both are @Synchronized on the app instance, and
 * every store overload a background run can reach is among them.
 *
 * It is NOT a two-caller test. Running a real commit() beside a real alarm needs the encrypted files and the Keystore wrapper, which the
 * instrumented tests own; nothing here opens a database. What it covers is the mechanism the fix depends on, and it fails if a later change
 * drops @Synchronized from a store method, which would reopen the window silently.
 */
class SwapWindowMonitorTest {
    @Test fun everyStoreOverloadHoldsTheAppMonitor() {
        val methods = QayyidApp::class.java.declaredMethods.filter { it.name == "store" || it.name == "closeForSwap" }
        assertTrue("the app still declares store() and closeForSwap()", methods.size >= 3)
        methods.forEach { m ->
            assertTrue(
                m.name + "(" + m.parameterTypes.joinToString { it.simpleName } + ") must be @Synchronized: commit() excludes background opens " +
                    "by holding the same monitor, and without it a reminder alarm can reopen the old book inside the swap window",
                Modifier.isSynchronized(m.modifiers),
            )
        }
    }
}
