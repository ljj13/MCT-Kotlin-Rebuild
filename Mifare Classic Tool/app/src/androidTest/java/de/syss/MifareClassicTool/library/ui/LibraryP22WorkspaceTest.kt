package de.syss.MifareClassicTool.library.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * P22 Android 模拟器 UI 验收：真实 Activity + Compose 语义树，无 Mock。
 *
 * 验证现有资料库与新增分析中心可启动、工具栏模式切换、多选入口、菜单导航、
 * 四个分析/报告页签切换及空状态。完整 SAF 文件往返由 JVM 核心测试与设备手工验收覆盖。
 */
@RunWith(AndroidJUnit4::class)
class LibraryP22WorkspaceTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun waitText(text: String, timeoutMs: Long = 10_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun libraryToolbar_gridToggleAndSelectionMode() {
        ActivityScenario.launch(LibraryActivity::class.java).use {
            waitText("卡片资料库")
            composeRule.onNodeWithText("多选").assertExists()
            composeRule.onNodeWithText("更多").assertExists()
            composeRule.onNodeWithText("网格").performClick()
            waitText("列表")
            composeRule.onNodeWithText("网格").assertDoesNotExist()

            composeRule.onNodeWithText("多选").performClick()
            waitText("已选择 0 项")
            composeRule.onNodeWithText("全选").assertExists()
            composeRule.onNodeWithText("反选").assertExists()
            composeRule.onNodeWithText("完成").performClick()
            waitText("卡片资料库")
            composeRule.onNodeWithText("批量重命名").assertDoesNotExist()
        }
    }

    @Test
    fun libraryMenu_opensAnalysisCenter_andAllTabsRender() {
        ActivityScenario.launch(LibraryActivity::class.java).use {
            waitText("卡片资料库")
            composeRule.onNodeWithText("更多").performClick()
            waitText("分析与报告中心")
            composeRule.onNodeWithText("分析与报告中心").performClick()

            waitText("选择本地文件分析")
            composeRule.onNodeWithText("专业分析与报告中心").assertExists()
            composeRule.onNodeWithText("资料库检查").performClick()
            waitText("本地文件批量健康检查")
            composeRule.onNodeWithText("报告中心").performClick()
            waitText("尚无报告可预览")
            composeRule.onNodeWithText("任务列表").performClick()
            waitText("暂无分析任务。")
            composeRule.onNodeWithText("本地分析").performClick()
            waitText("选择本地文件分析")
        }
    }
}
