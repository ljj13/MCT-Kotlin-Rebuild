package de.syss.MifareClassicTool.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.MctConfirmDialog
import de.syss.MifareClassicTool.ui.components.MctLoadingState
import de.syss.MifareClassicTool.ui.components.MctStatePanel
import de.syss.MifareClassicTool.ui.components.MctTopAppBar
import de.syss.MifareClassicTool.ui.components.StatusTone
import de.syss.MifareClassicTool.ui.theme.MctShapes
import de.syss.MifareClassicTool.ui.theme.MctTheme
import de.syss.MifareClassicTool.ui.theme.MctTypography
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MctUi3ComponentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun statePanelShowsMergedContentAndInvokesAction() {
        var actionClicks = 0

        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                MctStatePanel(
                    tone = StatusTone.Warning,
                    title = "Storage almost full",
                    message = "Keep at least one backup copy.",
                    actionText = "Manage storage",
                    onActionClick = { actionClicks++ },
                    testTag = "ui3_state_panel"
                )
            }
        }

        composeTestRule.onNodeWithTag("ui3_state_panel")
            .assertIsDisplayed()
            .assertTextContains("Storage almost full")
            .assertTextContains("Keep at least one backup copy.")
        composeTestRule.onNodeWithText("Manage storage")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()

        composeTestRule.runOnIdle {
            assertEquals(1, actionClicks)
        }
    }

    @Test
    fun loadingStateShowsMessage() {
        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                MctLoadingState(message = "Loading library…")
            }
        }

        composeTestRule.onNodeWithText("Loading library…").assertIsDisplayed()
    }

    @Test
    fun confirmDialogInvokesConfirmAndDismissCallbacks() {
        var confirmed = 0
        var dismissed = 0

        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                MctConfirmDialog(
                    title = "Discard changes?",
                    message = "Your unsaved edits will be lost.",
                    confirmText = "Discard",
                    dismissText = "Keep editing",
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ },
                    danger = true,
                    testTag = "ui3_confirm_dialog"
                )
            }
        }

        composeTestRule.onNodeWithTag("ui3_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Discard changes?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ui3_confirm_dialog_confirm")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()
        composeTestRule.onNodeWithTag("ui3_confirm_dialog_dismiss")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()

        composeTestRule.runOnIdle {
            assertEquals(1, confirmed)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun topAppBarBackExposesLocalizedDescriptionAndInvokesCallback() {
        var backClicks = 0
        var expectedBackLabel: String? = null

        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                expectedBackLabel = stringResource(R.string.p22_back)
                MctTopAppBar(
                    title = "Settings",
                    onBackClick = { backClicks++ }
                )
            }
        }

        val backLabel = requireNotNull(expectedBackLabel)
        composeTestRule.onNodeWithTag("top_bar_back")
            .assertIsDisplayed()
            .assertContentDescriptionEquals(backLabel)
            .assertHasClickAction()
            .performClick()

        composeTestRule.runOnIdle {
            assertEquals(1, backClicks)
        }
    }

    @Test
    fun themeAppliesDesignTokens() {
        var shapes = MctThemeTokensSnapshot()

        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                shapes = MctThemeTokensSnapshot(
                    shapes = MaterialTheme.shapes,
                    typography = MaterialTheme.typography
                )
            }
        }

        composeTestRule.runOnIdle {
            assertEquals(MctShapes, shapes.shapes)
            assertEquals(MctTypography, shapes.typography)
        }
    }

    private data class MctThemeTokensSnapshot(
        val shapes: Shapes? = null,
        val typography: Typography? = null
    )
}
