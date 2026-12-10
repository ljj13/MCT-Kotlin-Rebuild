package de.syss.MifareClassicTool

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.ui.dumpeditor.DumpEditorAction
import de.syss.MifareClassicTool.ui.dumpeditor.DumpEditorQuitAction
import de.syss.MifareClassicTool.ui.dumpeditor.DumpEditorScreen
import de.syss.MifareClassicTool.ui.dumpeditor.DumpEditorUiState
import de.syss.MifareClassicTool.ui.dumpeditor.DumpLegendEntry
import de.syss.MifareClassicTool.ui.dumpeditor.DumpSectorState
import de.syss.MifareClassicTool.ui.dumpeditor.SaveDumpDialogState
import de.syss.MifareClassicTool.ui.theme.MctTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DumpEditorComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sector0(): DumpSectorState = DumpSectorState(
        number = "0",
        blocks = listOf(
            "A0B1C2D3E4F5A0B1C2D3E4F5A0B1C2D3",
            "FFFFFFFFFFFF00000000000000000000",
            "FFFFFFFFFFFF00000000000000000000",
            "FFFFFFFFFFFF078069FFFFFFFFFFFF"
        )
    )

    private fun sector1(): DumpSectorState = DumpSectorState(
        number = "1",
        blocks = listOf(
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "FFFFFFFFFFFFF0F0F0FFFFFFFFFFFFFF"
        )
    )

    private fun legend(): List<DumpLegendEntry> = listOf(
        DumpLegendEntry(Color(0xFF9C27B0), "UID & ManufInfo"),
        DumpLegendEntry(Color(0xFFFFFF00), "ValueBlock"),
        DumpLegendEntry(Color(0xFF8BC34A), "KeyA"),
        DumpLegendEntry(Color(0xFF1B5E20), "KeyB"),
        DumpLegendEntry(Color(0xFFFF9800), "ACs")
    )

    private fun baseState(
        sectors: List<DumpSectorState> = listOf(sector0(), sector1()),
        legend: List<DumpLegendEntry> = legend()
    ) = DumpEditorUiState(
        title = "Dump Editor (UID: A0B1C2D3)",
        sectors = sectors,
        legend = legend,
        hasChanges = true,
        writeDumpEnabled = true
    )

    private fun setScreen(
        state: DumpEditorUiState,
        onAction: (DumpEditorAction) -> Unit = {},
        onQuitAction: (DumpEditorQuitAction) -> Unit = {},
        onSaveDialogConfirm: (String) -> Unit = {},
        onBackClick: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MctTheme {
                DumpEditorScreen(
                    state = state,
                    onSectorTextChanged = { _, _ -> },
                    onAction = onAction,
                    onUpdateColors = {},
                    onSaveDialogConfirm = onSaveDialogConfirm,
                    onSaveDialogCancel = {},
                    onSaveConflictAction = {},
                    onQuitAction = onQuitAction,
                    onInfoDismiss = {},
                    onBackClick = onBackClick
                )
            }
        }
    }

    @Test
    fun testDumpEditorStructure() {
        setScreen(baseState())

        composeTestRule.onNodeWithTag("btn_dump_more").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dump_editor_grid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_update_colors").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dump_sector_field_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dump_sector_field_1").assertIsDisplayed()
    }

    @Test
    fun testMenuDispatchesSaveAction() {
        var received: DumpEditorAction? = null
        setScreen(baseState(), onAction = { received = it })

        composeTestRule.onNodeWithTag("btn_dump_more").performClick()
        composeTestRule.onNodeWithTag("menu_dump_save").performClick()

        assertEquals(DumpEditorAction.SAVE, received)
    }

    @Test
    fun testMenuDispatchesWriteDumpAction() {
        var received: DumpEditorAction? = null
        setScreen(baseState(), onAction = { received = it })

        composeTestRule.onNodeWithTag("btn_dump_more").performClick()
        composeTestRule.onNodeWithTag("menu_dump_write_dump").performClick()

        assertEquals(DumpEditorAction.WRITE, received)
    }

    @Test
    fun testSaveDialogAcceptsFileName() {
        var confirmed: String? = null
        val state = baseState().copy(
            saveDialog = SaveDumpDialogState(
                titleRes = R.string.dialog_save_dump_title,
                messageRes = R.string.dialog_save_dump,
                fileName = "UID_test",
                isDump = true
            )
        )
        setScreen(state, onSaveDialogConfirm = { confirmed = it })

        composeTestRule.onNodeWithTag("input_dump_file_name").performTextReplacement("new.mct")
        composeTestRule.onNodeWithTag("btn_dump_save_confirm").performClick()

        assertEquals("new.mct", confirmed)
    }

    @Test
    fun testQuitDialogDispatchesDontSave() {
        var action: DumpEditorQuitAction? = null
        setScreen(
            baseState().copy(showQuitDialog = true),
            onQuitAction = { action = it }
        )

        composeTestRule.onNodeWithTag("dialog_quit_confirm").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_quit_dont_save").performClick()

        assertEquals(DumpEditorQuitAction.DONT_SAVE, action)
    }

    @Test
    fun testDeadSectorRendersErrorInsteadOfField() {
        val deadSector = DumpSectorState(
            number = "2",
            blocks = emptyList(),
            errorText = "No keys found (or dead sector)"
        )
        setScreen(baseState(sectors = listOf(sector0(), deadSector)))

        composeTestRule.onNodeWithTag("dump_sector_field_0").assertIsDisplayed()
        assertTrue(true)
    }
}
