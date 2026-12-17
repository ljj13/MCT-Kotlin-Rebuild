package de.syss.MifareClassicTool.editor

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.ui.EditorActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 专业编辑器真机/模拟器冒烟测试（P21.11）。
 *
 * 覆盖：使用合成 1K dump 打开编辑器、HEX 视图渲染、只读标记、正常退出。
 * 合成数据全部为公开示例字节，不含任何真实凭证。
 */
@RunWith(AndroidJUnit4::class)
class EditorSmokeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun synthetic1k(): Array<String> {
        val lines = mutableListOf<String>()
        for (sector in 0 until 16) {
            lines.add("+Sector: $sector")
            for (block in 0 until 3) {
                lines.add("11223344440804006263646566676869")
            }
            lines.add("FFFFFFFFFFFFFF078069FFFFFFFFFFFF")
        }
        return lines.toTypedArray()
    }

    @Test
    fun opensSyntheticDumpAndShowsHexView() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scenario = ActivityScenario.launch<EditorActivity>(
            EditorActivity.intentForLines(context, synthetic1k(), "合成测试卡")
        )
        try {
            val offsetLabel = context.getString(R.string.p23_ed_column_offset)
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTextCount(offsetLabel) > 0
            }
            composeRule.onNodeWithText(offsetLabel).assertExists()
            composeRule.onNodeWithText("  ASCII").assertExists()
            composeRule.onNodeWithText(context.getString(R.string.p23_ed_back)).assertExists()
        } finally {
            scenario.close()
        }
    }

    @Test
    fun opensReadOnlyDocumentShowsReadOnlyBadge() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = EditorActivity.intentForLines(context, synthetic1k(), "只读示例卡 A")
            .putExtra(EditorActivity.EXTRA_READ_ONLY, true)
        val scenario = ActivityScenario.launch<EditorActivity>(intent)
        try {
            val readOnlyLabel = context.getString(R.string.p23_ed_read_only)
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTextCount(readOnlyLabel) > 0
            }
            composeRule.onNodeWithText("· $readOnlyLabel", substring = true).assertExists()
        } finally {
            scenario.close()
        }
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String): Int =
    onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().size
