package de.syss.MifareClassicTool

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.ui.main.MainMenuScreen
import de.syss.MifareClassicTool.ui.main.NfcHardwareState
import de.syss.MifareClassicTool.ui.theme.MctTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainMenuComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testAllMainMenuEntriesDisplayed() {
        composeTestRule.setContent {
            MctTheme {
                MainMenuScreen(
                    versionName = "1.0.1",
                    isEditorOnly = false,
                    nfcState = NfcHardwareState.Ready,
                    onReadTagClick = {},
                    onWriteTagClick = {},
                    onOpenTagDumpEditorClick = {},
                    onOpenKeyEditorClick = {},
                    onHelpClick = {},
                    onPreferencesClick = {},
                    onAboutClick = {},
                    onEnableNfcClick = {},
                    onTagInfoClick = {},
                    onCloneUidClick = {},
                    onDiffToolClick = {},
                    onAccessConditionToolClick = {},
                    onValueBlockToolClick = {},
                    onBccToolClick = {},
                    onDataConversionToolClick = {},
                    onUidLogToolClick = {},
                    onImportExportToolClick = {},
                    showAboutDialog = false,
                    onAboutDismiss = {},
                    onHceDiagClick = {}
                )
            }
        }

        // Core entries
        // 页面本来就在 verticalScroll 中；小屏（如 API 23）需像用户一样滚动后
        // 才完整可见。逐项滚动并保留 IsDisplayed 断言，不降低验收标准。
        composeTestRule.onNodeWithTag("nfc_status_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_read_tag").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_write_tag").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_edit_dump").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_edit_keys").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_tools").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_help").performScrollTo().assertIsDisplayed()
        // 两个信息入口固定在顶部工具栏，不属于下方滚动容器。
        composeTestRule.onNodeWithTag("btn_preferences").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_about").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_version_footer").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testToolsDialogOpensAndCloses() {
        composeTestRule.setContent {
            MctTheme {
                MainMenuScreen(
                    versionName = "1.0.1",
                    isEditorOnly = false,
                    nfcState = NfcHardwareState.Ready,
                    onReadTagClick = {},
                    onWriteTagClick = {},
                    onOpenTagDumpEditorClick = {},
                    onOpenKeyEditorClick = {},
                    onHelpClick = {},
                    onPreferencesClick = {},
                    onAboutClick = {},
                    onEnableNfcClick = {},
                    onTagInfoClick = {},
                    onCloneUidClick = {},
                    onDiffToolClick = {},
                    onAccessConditionToolClick = {},
                    onValueBlockToolClick = {},
                    onBccToolClick = {},
                    onDataConversionToolClick = {},
                    onUidLogToolClick = {},
                    onImportExportToolClick = {},
                    showAboutDialog = false,
                    onAboutDismiss = {},
                    onHceDiagClick = {}
                )
            }
        }

        // Open tools dialog
        composeTestRule.onNodeWithTag("btn_tools").performScrollTo().performClick()

        // Verify sub-tools are listed
        composeTestRule.onNodeWithTag("tool_tag_info").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tool_bcc").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tool_ac").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tool_vb").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_close_tools").assertIsDisplayed()

        // Close dialog
        composeTestRule.onNodeWithTag("btn_close_tools").performClick()
        composeTestRule.onNodeWithTag("btn_tools").assertIsDisplayed()
    }

    @Test
    fun testAboutDialogOpensAndClosesAndReopens() {
        val showAbout = androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            MctTheme {
                MainMenuScreen(
                    versionName = "1.0.1",
                    isEditorOnly = false,
                    nfcState = NfcHardwareState.Ready,
                    onReadTagClick = {},
                    onWriteTagClick = {},
                    onOpenTagDumpEditorClick = {},
                    onOpenKeyEditorClick = {},
                    onHelpClick = {},
                    onPreferencesClick = {},
                    onAboutClick = { showAbout.value = true },
                    onEnableNfcClick = {},
                    onTagInfoClick = {},
                    onCloneUidClick = {},
                    onDiffToolClick = {},
                    onAccessConditionToolClick = {},
                    onValueBlockToolClick = {},
                    onBccToolClick = {},
                    onDataConversionToolClick = {},
                    onUidLogToolClick = {},
                    onImportExportToolClick = {},
                    showAboutDialog = showAbout.value,
                    onAboutDismiss = { showAbout.value = false },
                    onHceDiagClick = {}
                )
            }
        }

        // 1. Initial click opens About dialog
        composeTestRule.onNodeWithTag("btn_about").performClick()
        composeTestRule.onNodeWithTag("dialog_about").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_about_close").assertIsDisplayed()

        // 2. Click OK closes About dialog
        composeTestRule.onNodeWithTag("btn_about_close").performClick()
        composeTestRule.onNodeWithTag("dialog_about").assertDoesNotExist()

        // 3. Repeated click reopens About dialog safely without crash
        composeTestRule.onNodeWithTag("btn_about").performClick()
        composeTestRule.onNodeWithTag("dialog_about").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_about_close").performClick()
        composeTestRule.onNodeWithTag("dialog_about").assertDoesNotExist()
    }
}
