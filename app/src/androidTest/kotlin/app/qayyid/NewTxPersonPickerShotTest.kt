package app.qayyid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.Snapshot
import app.qayyid.domain.Side
import app.qayyid.ui.NewTxScreen
import app.qayyid.ui.QayyidTheme
import java.io.ByteArrayOutputStream
import org.junit.Rule
import org.junit.Test

class NewTxPersonPickerShotTest {
    @get:Rule val rule = createComposeRule()

    private fun render(width: Int, height: Int, scale: Float, name: String) {
        lateinit var dismissKeyboard: () -> Unit
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
                QayyidTheme {
                    val keyboard = LocalSoftwareKeyboardController.current
                    val focus = LocalFocusManager.current
                    SideEffect { dismissKeyboard = { keyboard?.hide(); focus.clearFocus() } }
                    Box(Modifier.requiredSize(width.dp, height.dp).testTag("person_picker_shot")) {
                        NewTxScreen(Snapshot(null, listOf("YER"), emptyList(), emptyList()),
                            onPicked = { _, _, _ -> }, onAddNamed = { _, _, _, _ -> },
                            onAddByPhone = { _, _ -> }, onBack = {}, presetSide = Side.RECEIVABLE)
                    }
                }
            }
        }
        rule.onNodeWithTag("person_search").performTextInput("أحمد")
        rule.runOnIdle { dismissKeyboard() }
        rule.onNodeWithTag("picker_add_debt").performScrollTo().performClick()
        rule.onNodeWithTag("picker_debt_for_me").assertIsDisplayed().assertTextContains(S.pickerDebtForMe)
        rule.onNodeWithTag("picker_debt_on_me").assertIsDisplayed().assertTextContains(S.pickerDebtOnMe)
        val image = rule.onNodeWithTag("person_picker_shot").captureToImage().asAndroidBitmap()
        val bytes = ByteArrayOutputStream().also { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val output = automation.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(output[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(output[0]).use { it.readBytes() }
    }

    @Test fun pickerAt320x640() = render(320, 640, 1f, "ntx_person_picker_320x640.png")
    @Test fun pickerAt360x800() = render(360, 800, 0.8f, "ntx_person_picker_360x800.png")
}
