package de.syss.MifareClassicTool

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.Activities.WriteTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Non-write UI test of the WriteTag screen (fully Compose since P19).
 * It verifies the M3 shell, the six write-mode selectors and mode switching.
 * It never clicks any write/confirm/format button, so no NFC write path can
 * be triggered.
 */
@RunWith(AndroidJUnit4::class)
class WriteTagComposeTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<WriteTag>()

    private val modes = listOf(
        "write_block",
        "write_dump",
        "clone_uid",
        "factory_format",
        "write_value_block",
        "transfer_restore"
    )

    @Test
    fun testShellAndSixModeSelectorsPresent() {
        composeTestRule.onNodeWithTag("write_tag_shell").assertIsDisplayed()
        composeTestRule.onNodeWithTag("write_tag_safety_notice").assertIsDisplayed()

        for (mode in modes) {
            composeTestRule.onNodeWithTag("radio_write_tag_mode_$mode").assertExists()
        }
    }

    @Test
    fun testDefaultModeIsWriteBlock() {
        composeTestRule.onNodeWithTag("write_tag_content_write_block").assertIsDisplayed()
        composeTestRule.onNodeWithTag("write_tag_content_write_dump").assertDoesNotExist()
        composeTestRule.onNodeWithTag("write_tag_content_transfer_restore").assertDoesNotExist()
    }

    @Test
    fun testModeSwitchRevealsOnlyTargetContent() {
        // 六个模式在同一个 verticalScroll 表单内。API 23 小屏上靠后的模式
        // 当前不在视口内，先滚动到模式入口再点击，保留原有内容切换断言。
        composeTestRule.onNodeWithTag("radio_write_tag_mode_write_dump").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("write_tag_content_write_dump").assertExists()
        composeTestRule.onNodeWithTag("write_tag_content_write_block").assertDoesNotExist()

        composeTestRule.onNodeWithTag("radio_write_tag_mode_transfer_restore").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("write_tag_content_transfer_restore").assertExists()
        composeTestRule.onNodeWithTag("write_tag_content_write_dump").assertDoesNotExist()
    }
}
