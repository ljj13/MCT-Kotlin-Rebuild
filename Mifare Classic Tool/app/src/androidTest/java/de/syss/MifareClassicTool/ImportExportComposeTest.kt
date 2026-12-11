package de.syss.MifareClassicTool

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.ui.importexport.DumpFormatChoice
import de.syss.MifareClassicTool.ui.importexport.ExportFormatRequest
import de.syss.MifareClassicTool.ui.importexport.ExportKind
import de.syss.MifareClassicTool.ui.importexport.ImportExportScreen
import de.syss.MifareClassicTool.ui.importexport.KeysFormatChoice
import de.syss.MifareClassicTool.ui.theme.MctTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportExportComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testImportExportScreenStructure() {
        composeTestRule.setContent {
            MctTheme {
                ImportExportScreen(
                    onBackClick = {},
                    onImportDumpFormatSelected = {},
                    onExportDumpClick = {},
                    onImportKeysFormatSelected = {},
                    onExportKeysClick = {},
                    onBackupAllClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("card_dump_operations").assertIsDisplayed()
        composeTestRule.onNodeWithTag("card_key_operations").assertIsDisplayed()
        composeTestRule.onNodeWithTag("card_backup_operations").assertIsDisplayed()
        composeTestRule.onNodeWithTag("card_instructions").assertIsDisplayed()

        composeTestRule.onNodeWithTag("btn_import_dump").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_export_dump").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_import_keys").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_export_keys").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_backup_all").assertIsDisplayed()
    }

    @Test
    fun testImportDumpFormatDialogSelection() {
        var selectedFormat: DumpFormatChoice? = null

        composeTestRule.setContent {
            MctTheme {
                ImportExportScreen(
                    onBackClick = {},
                    onImportDumpFormatSelected = { selectedFormat = it },
                    onExportDumpClick = {},
                    onImportKeysFormatSelected = {},
                    onExportKeysClick = {},
                    onBackupAllClick = {}
                )
            }
        }

        // Open dump format dialog
        composeTestRule.onNodeWithTag("btn_import_dump").performClick()

        // Format items visible
        composeTestRule.onNodeWithTag("format_dump_JSON").assertIsDisplayed()
        composeTestRule.onNodeWithTag("format_dump_MCT").assertIsDisplayed()

        // Select JSON
        composeTestRule.onNodeWithTag("format_dump_JSON").performClick()
        assertEquals(DumpFormatChoice.JSON, selectedFormat)
    }

    @Test
    fun testExportDumpFormatDialogFromRequest() {
        var selectedFormat: DumpFormatChoice? = null
        val request = ExportFormatRequest(ExportKind.DUMP, "/tmp/test.mct", 1L)

        composeTestRule.setContent {
            MctTheme {
                ImportExportScreen(
                    onBackClick = {},
                    onImportDumpFormatSelected = {},
                    onExportDumpClick = {},
                    onImportKeysFormatSelected = {},
                    onExportKeysClick = {},
                    onBackupAllClick = {},
                    exportRequest = request,
                    onExportDumpFormatSelected = { selectedFormat = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Activity 传入导出请求后，导出格式对话框自动弹出（与导入同一 M3 组件）
        composeTestRule.onNodeWithTag("format_export_dump_JSON").assertIsDisplayed()
        composeTestRule.onNodeWithTag("format_export_dump_EML").assertIsDisplayed()

        composeTestRule.onNodeWithTag("format_export_dump_JSON").performClick()
        assertEquals(DumpFormatChoice.JSON, selectedFormat)
        composeTestRule.onNodeWithTag("format_export_dump_JSON").assertDoesNotExist()
    }

    @Test
    fun testExportKeysFormatDialogFromRequest() {
        var selectedFormat: KeysFormatChoice? = null
        val request = ExportFormatRequest(ExportKind.KEYS, "/tmp/test.keys", 2L)

        composeTestRule.setContent {
            MctTheme {
                ImportExportScreen(
                    onBackClick = {},
                    onImportDumpFormatSelected = {},
                    onExportDumpClick = {},
                    onImportKeysFormatSelected = {},
                    onExportKeysClick = {},
                    onBackupAllClick = {},
                    exportRequest = request,
                    onExportKeysFormatSelected = { selectedFormat = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("format_export_keys_BIN").assertIsDisplayed()
        composeTestRule.onNodeWithTag("format_export_keys_BIN").performClick()
        assertEquals(KeysFormatChoice.BIN, selectedFormat)
    }
}
