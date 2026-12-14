package app.qayyid

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.ui.RStep
import app.qayyid.ui.RestoreProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The restore screen's completion state across a recreation.
 *
 * The state used to be plain `remember`, so a recreation during the completion step sent the merchant back to file selection as though the
 * restore had never run, and the line saying the cash book was not applied disappeared with it. These cases hold the saving in place: they
 * go red if the saver is removed, because the recreated composition would come back on the picking step with the cash book assumed applied.
 *
 * The screen itself is not composed here - reaching its completion step means performing a restore - so what is tested is the state the
 * screen declares, through the same `rememberSaveable` and the same saver.
 */
@RunWith(AndroidJUnit4::class)
class RestoreCompletionStateTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theCompletionStepAndItsOutcomeSurviveRecreation() {
        val tester = StateRestorationTester(rule)
        // Set once, outside the recreated composition: if the values were re-applied after the recreation, the case would pass whether the
        // state was saved or not.
        var firstRun = true
        var seenStep: RStep? = null
        var seenCash: Boolean? = null
        tester.setContent {
            val progress = rememberSaveable(saver = RestoreProgress.Saver) { RestoreProgress() }
            if (firstRun) {
                firstRun = false
                // What the screen holds after a commit whose cash book did not apply.
                progress.stepState.value = RStep.DONE
                progress.cashAppliedState.value = false
            }
            seenStep = progress.stepState.value
            seenCash = progress.cashAppliedState.value
        }
        assertEquals("the screen is on the completion step before the recreation", RStep.DONE, seenStep)
        tester.emulateSavedInstanceStateRestore()
        assertEquals("the completion step survives a recreation", RStep.DONE, seenStep)
        assertEquals("and so does its outcome: a recreation must not turn it into a plain success", false, seenCash)
    }

    @Test fun whatIsSavedCarriesNoSecret() {
        // SaverScope as an object, not a lambda: `SaverScope { true }` is a SAM conversion the compiler does not accept here
        // (run 49366909775: "Cannot infer type for this parameter" on the lambda, and then `save` unresolved because the receiver's
        // type was never inferred). The interface has one method, so the object is the same thing written plainly.
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        // Both receivers implicit: `Saver.save` is a member of Saver with a SaverScope receiver, and calling it as
        // `Saver.save(...)` inside `with(scope)` does not resolve in Kotlin 2.0 (verified with the compiler on this box, and the
        // reason run 49369450327 still said "Unresolved reference 'save'"). Written as the two nested receivers it resolves.
        val saved: Any? = with(RestoreProgress.Saver) { with(scope) { save(RestoreProgress(RStep.DONE, false)) } }
        assertEquals("the step's name and the cash-book answer, nothing else", listOf<Any>("DONE", false), saved)
        assertFalse(
            "no string but the step's name may be saved",
            (saved as List<*>).any { it is String && it != "DONE" },
        )
    }
}
