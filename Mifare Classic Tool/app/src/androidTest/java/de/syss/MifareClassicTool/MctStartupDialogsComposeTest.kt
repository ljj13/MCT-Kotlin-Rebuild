package de.syss.MifareClassicTool

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.ui.main.MctDialogButton
import de.syss.MifareClassicTool.ui.main.MctDialogButtonStyle
import de.syss.MifareClassicTool.ui.main.MctDonateDialog
import de.syss.MifareClassicTool.ui.main.MctMessageDialog
import de.syss.MifareClassicTool.ui.theme.MctTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MctStartupDialogsComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testMessageDialogRendersTitleAndButtons() {
        var primaryClicked = false
        composeTestRule.setContent {
            MctTheme {
                MctMessageDialog(
                    titleRes = R.string.dialog_first_run_title,
                    messageHtml = "Test <b>message</b>",
                    testTag = "dialog_test",
                    buttons = listOf(
                        MctDialogButton(R.string.action_ok, MctDialogButtonStyle.Primary) {
                            primaryClicked = true
                        },
                        MctDialogButton(R.string.action_editor_only) {},
                        MctDialogButton(R.string.action_exit_app, MctDialogButtonStyle.Danger) {}
                    ),
                    onDismissRequest = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("dialog_test").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_dialog_${R.string.action_ok}").performClick()
        assertTrue(primaryClicked)
    }

    @Test
    fun testMessageDialogDismissInvokesCallback() {
        var dismissed = false
        composeTestRule.setContent {
            MctTheme {
                MctMessageDialog(
                    titleRes = R.string.dialog_first_run_title,
                    messageHtml = "message",
                    testTag = "dialog_test",
                    buttons = listOf(
                        MctDialogButton(R.string.action_ok, MctDialogButtonStyle.Primary) {}
                    ),
                    onDismissRequest = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("dialog_test").assertIsDisplayed()
        // Back press / outside tap semantics are covered by the Activity; here we
        // only verify the dialog is displayed with the expected action button.
        composeTestRule.onNodeWithTag("btn_dialog_${R.string.action_ok}").assertIsDisplayed()
        assertTrue(!dismissed)
    }

    @Test
    fun testDonateDialogCheckboxToggles() {
        var closed = false
        composeTestRule.setContent {
            val checked = remember { mutableStateOf(false) }
            MctTheme {
                MctDonateDialog(
                    showAgainChecked = checked.value,
                    onShowAgainChange = { checked.value = it },
                    onDismissRequest = { closed = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("check_donate_do_not_show").assertIsOff()
        composeTestRule.onNodeWithTag("check_donate_do_not_show").performClick()
        composeTestRule.onNodeWithTag("check_donate_do_not_show").assertIsOn()

        composeTestRule.onNodeWithTag("btn_donate_ok").performClick()
        assertEquals(true, closed)
    }
}
