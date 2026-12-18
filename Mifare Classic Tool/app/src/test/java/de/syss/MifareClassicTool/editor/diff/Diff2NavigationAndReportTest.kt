package de.syss.MifareClassicTool.editor.diff

import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P24.2 JVM tests for evidence-scoped navigation and shared-format reports.
 * All data is synthetic.
 */
class Diff2NavigationAndReportTest {

    private fun hex(vararg bytes: Int): String =
        bytes.joinToString(separator = "") { "%02X".format(it and 0xFF) }

    private fun dataBlock(value: Int = 0): String = hex(*IntArray(16) { value })

    private fun trailer(keyA: Int = 0xA0, ac: String = "FF0780", keyB: Int = 0xB0): String =
        hex(*IntArray(6) { keyA }) + ac + "69" + hex(*IntArray(6) { keyB })

    private fun dump1k(
        changedSector: Int = -1,
        unreadSector: Int = -1,
        sectors: Int = 16
    ): Array<String> {
        val lines = ArrayList<String>()
        for (sector in 0 until sectors) {
            lines += "+Sector: $sector"
            if (sector == unreadSector) {
                lines += "*Sector: $sector was not read (synthetic)"
                continue
            }
            for (block in 0 until 4) {
                lines += when {
                    sector == 0 && block == 0 -> hex(*IntArray(16) { 0x11 })
                    block == 3 -> trailer()
                    sector == changedSector && block == 0 -> dataBlock(0x5A)
                    else -> dataBlock()
                }
            }
        }
        return lines.toTypedArray()
    }

    @Test
    fun changed_rows_are_only_proven_changes_and_sector_filter_scopes_navigation() {
        val diff = EditorDiffer.diff(
            "A.dump", dump1k(changedSector = 2, unreadSector = 4),
            "B.dump", dump1k(unreadSector = 4)
        )
        assertEquals(listOf(DiffRowKey(2, 0)), diff.changedRows)
        assertEquals(listOf(DiffRowKey(2, 0)), diff.changedRowsFor(null))
        assertEquals(listOf(DiffRowKey(2, 0)), diff.changedRowsFor(2))
        assertTrue(diff.changedRowsFor(4).isEmpty()) // UNKNOWN sector
        assertTrue(diff.changedRowsFor(5).isEmpty())

        val rows = diff.displayRows(onlyDifferences = true, sectorFilter = 2)
        val index = diff.displayIndexOf(rows, diff.changedRowsFor(2).single())
        assertTrue(index >= 0)
        assertTrue(rows.any { it is DiffDisplayRow.Block && it.block.key == DiffRowKey(2, 0) })
    }

    @Test
    fun one_sided_legacy_changes_are_never_valid_navigation_targets() {
        val partial = EditorDiffer.diff("A.dump", dump1k(sectors = 16), "B.dump", dump1k(sectors = 8))
        // Preserve the legacy list including ONE_SIDED blocks for old display
        // callers, but P24.2 navigation/count must stay on proven changes.
        assertTrue(partial.changeRows.any { it.sector >= 8 })
        assertTrue(partial.changedRows.none { it.sector >= 8 })
        assertTrue(partial.changedRowsFor(null).isEmpty())
        assertTrue(partial.changedRowsFor(8).isEmpty())
    }

    @Test
    fun all_shared_report_formats_render_and_never_include_raw_keys_or_uid() {
        val rawKeyA = "A0A0A0A0A0A0"
        val rawKeyB = "B0B0B0B0B0B0"
        val rawUid = "11223344"
        val diff = EditorDiffer.diff(
            "UID: $rawUid / Key A: $rawKeyA",
            dump1k(changedSector = 1),
            "UID: $rawUid / Key A: $rawKeyA",
            dump1k()
        )
        // Exercise a caller-supplied subject containing sensitive tokens too.
        val doc = ReportCenter.diffSummary(
            diff = diff,
            generatedAt = 1_700_000_000_000L,
            subjectLabel = "UID: $rawUid / Key A: $rawKeyA / Key B: $rawKeyB"
        )
        val markdown = String(ReportRenderer.render(doc, ReportFormat.MARKDOWN), Charsets.UTF_8)
        val html = String(ReportRenderer.render(doc, ReportFormat.HTML), Charsets.UTF_8)
        val json = String(ReportRenderer.render(doc, ReportFormat.JSON), Charsets.UTF_8)
        val pdf = ReportRenderer.render(doc, ReportFormat.PDF)

        assertTrue(markdown.length > 100)
        assertTrue(html.contains("<html", ignoreCase = true) || html.contains("<!DOCTYPE html>", ignoreCase = true))
        assertTrue(json.trimStart().startsWith("{"))
        assertTrue(String(pdf, Charsets.ISO_8859_1).startsWith("%PDF-1.4"))

        for ((format, text) in listOf(
            ReportFormat.MARKDOWN to markdown,
            ReportFormat.HTML to html,
            ReportFormat.JSON to json,
            ReportFormat.PDF to String(pdf, Charsets.ISO_8859_1)
        )) {
            for (secret in listOf(rawKeyA, rawKeyB, rawUid)) {
                assertFalse(
                    "$format report leaked raw value $secret",
                    text.contains(secret, ignoreCase = true)
                )
            }
            val fileName = ReportRenderer.safeFileName(doc, format)
            assertTrue("$format filename should end in .${format.extension}: $fileName", fileName.endsWith(".${format.extension}"))
        }
    }
}
