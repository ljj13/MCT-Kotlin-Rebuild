package de.syss.MifareClassicTool.library.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.R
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

    private fun text(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<android.content.Context>().getString(id, *args)

    private fun waitText(text: String, timeoutMs: Long = 10_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun libraryToolbar_gridToggleAndSelectionMode() {
        ActivityScenario.launch(LibraryActivity::class.java).use {
            waitText(text(R.string.p22_library_title))
            composeRule.onNodeWithText(text(R.string.p22_multi_select)).assertExists()
            composeRule.onNodeWithText(text(R.string.p22_more)).assertExists()
            composeRule.onNodeWithText(text(R.string.p22_grid_view)).performClick()
            waitText(text(R.string.p22_list_view))
            composeRule.onNodeWithText(text(R.string.p22_grid_view)).assertDoesNotExist()

            composeRule.onNodeWithText(text(R.string.p22_multi_select)).performClick()
            waitText(text(R.string.p22_selected_count, 0))
            composeRule.onNodeWithText(text(R.string.p22_select_all)).assertExists()
            composeRule.onNodeWithText(text(R.string.p22_invert_selection)).assertExists()
            composeRule.onNodeWithText(text(R.string.p22_done)).performClick()
            waitText(text(R.string.p22_library_title))
            composeRule.onNodeWithText(text(R.string.p22_batch_rename)).assertDoesNotExist()
        }
    }

    @Test
    fun libraryMenu_opensAnalysisCenter_andAllTabsRender() {
        ActivityScenario.launch(LibraryActivity::class.java).use {
            waitText(text(R.string.p22_library_title))
            composeRule.onNodeWithText(text(R.string.p22_more)).performClick()
            waitText(text(R.string.p22_analysis_center_menu))
            composeRule.onNodeWithText(text(R.string.p22_analysis_center_menu)).performClick()

            waitText(text(R.string.p22_choose_local_file))
            composeRule.onNodeWithText(text(R.string.library_analysis_title)).assertExists()
            composeRule.onNodeWithText(text(R.string.p22_tab_checks)).performClick()
            waitText(text(R.string.p22_batch_health_title))
            composeRule.onNodeWithText(text(R.string.p22_tab_reports)).performClick()
            waitText(text(R.string.p22_report_none_title))
            composeRule.onNodeWithText(text(R.string.p22_tab_tasks)).performClick()
            waitText(text(R.string.p22_no_tasks))
            composeRule.onNodeWithText(text(R.string.p22_tab_local)).performClick()
            waitText(text(R.string.p22_choose_local_file))
        }
    }
}
