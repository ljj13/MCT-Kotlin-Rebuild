package de.syss.MifareClassicTool.editor

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.diff.Diff2Activity
import de.syss.MifareClassicTool.editor.ui.EditorActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * P21.1 验收：Diff 2.0 界面冒烟 + 编辑器 Data Inspector 面板。
 * 全部使用公开合成字节，不含任何真实凭证。
 */
@RunWith(AndroidJUnit4::class)
class Diff2AndInspectorTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun dump1k(changedSector: Int = -1, key: String = "A0A0A0A0A0A0"): Array<String> {
        val lines = mutableListOf<String>()
        for (sector in 0 until 16) {
            lines.add("+Sector: $sector")
            for (block in 0 until 3) {
                val value = if (sector == changedSector && block == 0) "5A5A5A5A5A5A5A5A5A5A5A5A5A5A5A5A" else "00".repeat(16)
                lines.add(value)
            }
            lines.add(key + "FF078069" + "B0B0B0B0B0B0")
        }
        return lines.toTypedArray()
    }

    private fun count(text: String): Int =
        composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size

    private fun waitText(text: String, timeout: Long = 8_000) {
        composeRule.waitUntil(timeout) { count(text) > 0 }
    }

    @Test
    fun diff2_showsSummary_filters_and_neverLeaksKeys() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scenario = ActivityScenario.launch<Diff2Activity>(
            Diff2Activity.intentForLines(context, "A.dump", dump1k(changedSector = 2), "B.dump", dump1k())
        )
        try {
            waitText(context.getString(R.string.p23_diff_title))
            waitText(context.getString(R.string.p23_diff_sector_summary, 1, 0, 0, 0, 0, 0, 0).substringBefore(" ·"))
            assertTrue(count("A.dump") > 0)
            assertTrue(count("B.dump") > 0)
            val onlyChangesLabel = context.getString(R.string.p23_diff_only_changes)
            assertTrue(count(onlyChangesLabel) > 0)
            assertTrue(count(context.getString(R.string.p23_diff_prev)) > 0)
            assertTrue(count(context.getString(R.string.p23_diff_next)) > 0)
            // The compact API23 display (360x640dp) must scroll the unified
            // Diff2 list rather than squeeze the block card under fixed chrome.
            val list = composeRule.onNodeWithTag("diff2_list")
            list.performScrollToNode(hasText("5A 5A", substring = true))
            waitText("5A 5A")
            assertTrue(count("5A 5A") > 0)
            list.performScrollToIndex(0)
            // 关闭「仅显示差异」以显示相同行（含 trailer），验证默认遮蔽
            waitText(onlyChangesLabel)
            composeRule.onNodeWithText(onlyChangesLabel).performClick()
            list.performScrollToNode(hasText("**", substring = true))
            composeRule.waitUntil(5_000) { count("**") > 0 }
            // trailer 中的密钥字节在默认视图中以 ** 遮蔽，任何节点都不得出现原始 Key A/B
            val leakedTexts = composeRule.onAllNodes(hasText("A0A0A0A0A0A0", substring = true))
                .fetchSemanticsNodes()
                .map { it.config.toString() }
            assertTrue("leaked A: $leakedTexts", leakedTexts.isEmpty())
            val leakedTextsB = composeRule.onAllNodes(hasText("B0B0B0B0B0B0", substring = true))
                .fetchSemanticsNodes()
                .map { it.config.toString() }
            assertTrue("leaked B: $leakedTextsB", leakedTextsB.isEmpty())
            assertTrue(count("**") > 0)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun diff2_onlyDifferencesToggle_hidesIdenticalRows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scenario = ActivityScenario.launch<Diff2Activity>(
            Diff2Activity.intentForLines(context, "A.dump", dump1k(), "B.dump", dump1k())
        )
        try {
            val title = context.getString(R.string.p23_diff_title)
            val noDifferences = context.getString(R.string.p23_diff_no_proven_differences)
            val sectorZero = context.getString(R.string.p23_diff_sector_n, 0)
            waitText(title)
            val list = composeRule.onNodeWithTag("diff2_list")
            list.performScrollToNode(hasText(noDifferences))
            waitText(noDifferences)
            assertEquals(0, count(sectorZero))
            list.performScrollToIndex(0)
            waitText(context.getString(R.string.p23_diff_only_changes))
            composeRule.onNodeWithText(context.getString(R.string.p23_diff_only_changes)).performClick()
            list.performScrollToNode(hasText(sectorZero))
            composeRule.waitUntil(5_000) { count(sectorZero) > 0 }
            assertEquals(0, count(noDifferences))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun editor_dataInspector_opensAndShowsValues() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scenario = ActivityScenario.launch<EditorActivity>(
            EditorActivity.intentForLines(context, dump1k(), "检查器示例卡")
        )
        try {
            waitText(context.getString(R.string.p23_ed_column_offset))
            // 跳转到扇区 0 的 trailer 块（卡块 3），使选区落在敏感字节上
            composeRule.onNodeWithText(context.getString(R.string.editor_jump)).performClick()
            waitText(context.getString(R.string.editor_jump_block))
            composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("3")
            composeRule.onNodeWithText(context.getString(R.string.editor_jump_block_short)).performClick()
            val blockPrefix = context.getString(R.string.p23_ed_block_byte_offset, 3, 0, "03").substringBefore(" ·")
            composeRule.waitUntil(5_000) { count(blockPrefix) > 0 }
            composeRule.onNodeWithText(context.getString(R.string.p23_ed_inspect)).performClick()
            waitText(context.getString(R.string.p23_ed_inspect_title))
            assertTrue(count("UInt8") > 0)
            assertTrue(count("UInt16 LE") > 0)
            assertTrue(count("UTF-8") > 0)
            assertTrue(count(context.getString(R.string.p23_ed_masked_sensitive_notice)) > 0)
            assertEquals(0, count("A0A0A0A0A0A0"))
            composeRule.onNodeWithText(context.getString(R.string.editor_close)).performClick()
            composeRule.waitUntil(5_000) { count(context.getString(R.string.p23_ed_inspect_title)) == 0 }
        } finally {
            scenario.close()
        }
    }
}
