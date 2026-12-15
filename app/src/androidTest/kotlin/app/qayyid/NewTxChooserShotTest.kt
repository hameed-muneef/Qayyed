package app.qayyid

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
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

    /**
     * The same screen at 360x800 dp, the ordinary phone, drawn to fit this 320x640 emulator.
     *
     * The window here is 320x640, so a device screenshot of a 360x800 layout would be cropped and would mislead the reader. The density is
     * scaled by 0.8 so the whole 360x800 dp layout lands inside the screen and the node itself is captured: what is shown is the layout a
     * 360dp phone gets, at 288x640 pixels.
     */
    @Test fun theFourTypeChooserOnAnOrdinaryPhone() {
        rule.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * 0.8f, d.fontScale),
            ) {
                QayyidTheme {
                    Box(Modifier.requiredSize(360.dp, 800.dp).testTag("chooser_360")) {
                        NewTxTypeScreen(cashbookEnabled = true, onDebt = {}, onCash = {}, onBack = {})
                    }
                }
            }
        }
        rule.waitForIdle(); Thread.sleep(300)
        val bmp = rule.onNodeWithTag("chooser_360").captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val f = File(dir, "ntx_chooser_360x800.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        ua.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/ntx_chooser_360x800.png")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
        println("SCREENSHOT ntx_chooser_360x800: " + f.absolutePath + " " + bmp.width + "x" + bmp.height)
    }

    /** And with the cashbook off, where only the two debt types exist. */
    @Test fun theChooserWithNoCashbook() {
        rule.setContent {
            QayyidTheme { Box(Modifier.fillMaxSize()) { NewTxTypeScreen(cashbookEnabled = false, onDebt = {}, onCash = {}, onBack = {}) } }
        }
        shot("ntx_chooser_debts_only")
    }
}
