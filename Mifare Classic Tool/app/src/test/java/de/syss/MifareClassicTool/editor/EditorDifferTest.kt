package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.editor.diff.DiffRowKey
import de.syss.MifareClassicTool.editor.diff.EditorDiffer
import de.syss.MifareClassicTool.editor.diff.EditorDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P21.1 Diff 2.0 语义引擎测试（全合成 Dump）。
 */
class EditorDifferTest {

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

    private fun diff(old: Array<String>, new: Array<String>): EditorDiff =
        EditorDiffer.diff("A.dump", old, "B.dump", new)

    @Test
    fun identical_dumps_have_no_changes_and_no_unknown() {
        val d = diff(dump1k(), dump1k())
        assertEquals(0, d.summary.changedBlocks)
        assertEquals(0, d.summary.unknownBlocks)
        assertEquals(0, d.summary.oneSidedBlocks)
        assertEquals(0, d.summary.changedBytes)
        assertFalse(d.summary.hasChanges)
        assertTrue(d.changeRows.isEmpty())
        assertNull(d.structuralNote)
        assertTrue(d.oldWellFormed && d.newWellFormed)
        val report = d.exportReport()
        assertTrue(report.contains("未发现可证实的差异"))
        assertTrue(report.contains("已脱敏"))
        assertFalse(report.contains("A0A0A0A0A0A0"))
    }

    @Test
    fun single_changed_block_reports_offsets_bytes_and_row_key() {
        val d = diff(dump1k(changedSector = 2), dump1k())
        assertEquals(1, d.summary.changedBlocks)
        assertEquals(16, d.summary.changedBytes)
        assertEquals(1, d.summary.changedSectors)
        assertEquals(listOf(DiffRowKey(2, 0)), d.changeRows)
        val sector = d.sectors.first { it.sectorNumber == 2 }
        assertTrue(sector.hasDifferences)
        val block = sector.blocks.first { it.blockInSector == 0 }
        assertEquals(DiffStatus.CHANGED, block.status)
        assertEquals(16, block.changedOffsets!!.size)
        assertTrue(block.oldBytes!!.all { it == 0x5A.toByte() })
        assertTrue(block.newBytes!!.all { it == 0.toByte() })
        // 其他扇区状态为 SAME
        assertEquals(DiffStatus.SAME, d.sectors.first { it.sectorNumber == 1 }.blocks[0].status)
        // 仅显示差异时只剩目标扇区与块
        val rows = d.displayRows(onlyDifferences = true, sectorFilter = null)
        assertTrue(rows.size == 2) // sector header + block
        assertEquals(1, d.displayRows(onlyDifferences = true, sectorFilter = 5).size)
    }

    @Test
    fun unread_sector_is_unknown_not_zero_and_not_change() {
        val d = diff(dump1k(unreadSector = 4), dump1k())
        val sector = d.sectors.first { it.sectorNumber == 4 }
        assertTrue(sector.hasUnknown)
        assertEquals(4, sector.unknownBlocks)
        assertTrue(sector.blocks.all { it.status == DiffStatus.UNKNOWN })
        assertTrue(sector.blocks.all { it.oldBytes == null || it.newBytes != null })
        assertEquals(1, d.summary.unknownSectors)
        assertFalse(d.changeRows.any { it.sector == 4 })
        assertEquals(0, d.summary.changedBytes)
        // 未知不能被当成差异
        assertFalse(d.summary.hasChanges)
        val report = d.exportReport()
        assertTrue(report.contains("未知"))
        assertTrue(report.contains("无法比较"))
    }

    @Test
    fun one_sided_sectors_when_side_missing() {
        val d = diff(dump1k(sectors = 16), dump1k(sectors = 8))
        assertTrue(d.summary.oneSidedSectors >= 8 || d.summary.oneSidedBlocks > 0)
        assertNotNull(d.structuralNote)
        assertTrue(d.structuralNote!!.contains("扇区"))
        // 至少有一个扇区被标为单侧
        assertTrue(d.sectors.any { it.oneSided })
    }

    @Test
    fun export_report_masks_keys_and_uid() {
        val d = diff(dump1k(changedSector = 3), dump1k())
        // 改动 trailer 的 keyA 所在扇区，确认报告不泄漏原始密钥
        val changedLines = dump1k()
        changedLines[3 * 5 + 3] = trailer(keyA = 0x12) // 扇区 3 的 trailer (index 3*5+3)
        val d2 = diff(dump1k(), changedLines)
        val report = d2.exportReport()
        assertTrue(report.contains("已脱敏"))
        assertFalse(report.contains("A0A0A0A0A0A0"))
        assertFalse(report.contains("121212121212"))
        assertFalse(report.contains("B0B0B0B0B0B0"))
        // 任意被遮蔽字节在报告中以 ** 呈现
        assertTrue(report.contains("**"))
        // 数据区差异在报告中保留真实值
        assertTrue(d.exportReport().contains("5A 5A 5A 5A"))
    }

    @Test
    fun structural_and_display_index_lookup() {
        val d = diff(dump1k(changedSector = 1), dump1k(changedSector = 6))
        val rows = d.displayRows(onlyDifferences = true, sectorFilter = null)
        val keys = d.changeRows
        assertEquals(2, keys.size)
        assertTrue(d.displayIndexOf(rows, keys[0]) >= 0)
        assertTrue(d.displayIndexOf(rows, keys[1]) > d.displayIndexOf(rows, keys[0]))
        assertEquals(-1, d.displayIndexOf(rows, DiffRowKey(9, 3)))
        assertEquals(16, d.oldSectorCount)
        assertEquals(16, d.newSectorCount)
    }
}
