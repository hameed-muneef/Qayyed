package app.qayyid

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.ui.NewTxTypeScreen
import app.qayyid.ui.QayyidTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The four-type chooser as the merchant sees it, photographed rather than described.
 *
 * The owner reads pictures himself - he caught a clipped title on the allocation screen from one - so this case exists to hand him the
 * screen rather than a paragraph about it. It renders the real composable with the real strings; nothing is stubbed but the callbacks.
 *
 * The four labels here are the chooser's own (S.newTxDebtForMe «لك دين», S.newTxDebtOnMe «عليك دين», and the cash pair when the
 * cashbook is on). The two direction words «دين لك» / «دين عليك» are the person picker's and the debts tab's, not this screen's.
 */
@RunWith(AndroidJUnit4::class)
class NewTxChooserShotTest {
    @get:Rule val rule = createComposeRule()

    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(300)
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val bmp: Bitmap = ua.takeScreenshot()
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        ua.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name.png")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
        // Also beside the app's own files, which is where the screenshot artifact is collected from.
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val f = File(dir, "$name.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT $name: " + f.absolutePath)
    }

    /** The chooser with the cashbook on: all four types, which is what a shop with a cashbook sees. */
    @Test fun theFourTypeChooserWithACashbook() {
        rule.setContent {
            QayyidTheme { Box(Modifier.fillMaxSize()) { NewTxTypeScreen(cashbookEnabled = true, onDebt = {}, onCash = {}, onBack = {}) } }
        }
        rule.onNodeWithTag("ntx_debt_for_me").assertExists()
        shot("ntx_chooser_four")
    }

    /** And with the cashbook off, where only the two debt types exist. */
    @Test fun theChooserWithNoCashbook() {
        rule.setContent {
            QayyidTheme { Box(Modifier.fillMaxSize()) { NewTxTypeScreen(cashbookEnabled = false, onDebt = {}, onCash = {}, onBack = {}) } }
        }
        shot("ntx_chooser_debts_only")
    }
}
