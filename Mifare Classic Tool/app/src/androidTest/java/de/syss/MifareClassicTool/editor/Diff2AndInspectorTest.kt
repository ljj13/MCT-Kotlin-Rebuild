package de.syss.MifareClassicTool.editor

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
            waitText("专业差异比较")
            waitText("扇区: 变化 1")
            assertTrue(count("A.dump") > 0)
            assertTrue(count("B.dump") > 0)
            assertTrue(count("仅显示差异") > 0)
            assertTrue(count("上一处") > 0)
            assertTrue(count("下一处") > 0)
            assertTrue(count("5A 5A") > 0)
            // 关闭「仅显示差异」以显示相同行（含 trailer），验证默认遮蔽
            composeRule.onNodeWithText("仅显示差异").performClick()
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
            waitText("专业差异比较")
            waitText("未发现可证实的差异")
            assertEquals(0, count("扇区 0"))
            composeRule.onNodeWithText("仅显示差异").performClick()
            composeRule.waitUntil(5_000) { count("扇区 0") > 0 }
            assertEquals(0, count("未发现可证实的差异"))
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
            waitText("偏移")
            // 跳转到扇区 0 的 trailer 块（卡块 3），使选区落在敏感字节上
            composeRule.onNodeWithText("跳转").performClick()
            waitText("块号")
            composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("3")
            composeRule.onNodeWithText("跳块").performClick()
            composeRule.waitUntil(5_000) { count("块 3") > 0 }
            composeRule.onNodeWithText("解释").performClick()
            waitText("数据解释")
            assertTrue(count("UInt8") > 0)
            assertTrue(count("UInt16 LE") > 0)
            assertTrue(count("UTF-8") > 0)
            assertTrue(count("已遮蔽") > 0)
            assertEquals(0, count("A0A0A0A0A0A0"))
            composeRule.onNodeWithText("关闭").performClick()
            composeRule.waitUntil(5_000) { count("数据解释") == 0 }
        } finally {
            scenario.close()
        }
    }
}
