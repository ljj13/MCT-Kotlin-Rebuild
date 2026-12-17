package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.editor.diff.EditorDiffer
import de.syss.MifareClassicTool.DiffStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BinaryDumpDiffTest {

    @Test
    fun binary_dump_conversion_uses_exact_capacity_layout() {
        val cases = listOf(
            320 to 5,
            1024 to 16,
            2048 to 32,
            4096 to 40
        )
        for ((capacity, sectorCount) in cases) {
            val bytes = ByteArray(capacity) { index -> ((index / 16) and 0xFF).toByte() }
            val lines = LocalFileAnalyzer.binaryDumpLines(bytes)
            assertNotNull("容量 $capacity 应为受支持的标准镜像", lines)
            val headers = lines!!.filter { it.startsWith("+Sector:") }
            val data = lines.filterNot { it.startsWith("+Sector:") }
            assertEquals("容量 $capacity 的扇区数", sectorCount, headers.size)
            assertEquals("容量 $capacity 的块数", capacity / 16, data.size)
            assertEquals("+Sector: 0", headers.first())
            assertEquals("+Sector: ${sectorCount - 1}", headers.last())
            assertTrue(data.all { it.length == 32 && it.all { ch -> ch in "0123456789ABCDEF" } })
            assertEquals(capacity / 16 - 1, data.last().take(2).toInt(16))
        }
    }

    @Test
    fun binary_dump_conversion_rejects_nonstandard_capacities_instead_of_padding() {
        listOf(0, 16, 321, 1000, 1023, 2047, 4095, 4097, 8192).forEach { size ->
            assertNull("容量 $size 不应被猜测或补齐", LocalFileAnalyzer.binaryDumpLines(ByteArray(size)))
        }
    }

    @Test
    fun binary_mfd_diff_preserves_data_block_change() {
        val before = ByteArray(1024)
        val after = before.copyOf().also { it[5 * 16 + 3] = 0x5A }
        val beforeLines = LocalFileAnalyzer.binaryDumpLines(before)!!
        val afterLines = LocalFileAnalyzer.binaryDumpLines(after)!!

        val diff = EditorDiffer.diff("before.mfd", beforeLines, "after.mfd", afterLines)

        assertTrue(diff.summary.hasChanges)
        assertEquals(1, diff.summary.changedBlocks)
        val sector = diff.sectors.first { it.sectorNumber == 1 }
        assertEquals(1, sector.changedBlocks)
        assertEquals(1, sector.blocks.count { it.status == DiffStatus.CHANGED })
    }
}
