package de.syss.MifareClassicTool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 回归测试：审计 P0-2。
 *
 * `Common.saveFileAppend(file, lines, comment)` 的第三参是“是否插入
 * `# Append` 注释头”，不是“是否为转储”。把转储当注释写会让 .mct 文件
 * 不再满足 [Common.isValidDump]，之后无法再打开（数据不可用）。
 */
class DumpAppendIoTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun block(fill: Int): String = "%02X".format(fill).repeat(16)

    private fun sectors(from: Int, until: Int): Array<String> {
        val lines = ArrayList<String>((until - from) * 5)
        for (sector in from until until) {
            lines += "+Sector: $sector"
            repeat(4) { lines += block(sector) }
        }
        return lines.toTypedArray()
    }

    @Test
    fun `dump appended without comment stays parseable`() {
        val file = tmp.newFile("dump.mct")
        assertTrue(Common.saveFile(file, sectors(0, 8), false))

        // 真实用法：向已有转储追加剩余扇区。
        assertTrue(Common.saveFileAppend(file, sectors(8, 16), false))

        val lines = file.readLines()
        assertFalse("转储文件不应包含注释行", lines.any { it.startsWith("#") })
        assertEquals(
            "追加后的转储应仍可通过 isValidDump",
            0,
            Common.isValidDump(lines.toTypedArray(), false)
        )
    }

    @Test
    fun `dump appended with comment breaks parseability`() {
        // 固化 P0-2 的失败形态，防止误把 `comment = isDump` 传回来。
        val file = tmp.newFile("bad.mct")
        assertTrue(Common.saveFile(file, sectors(0, 8), false))

        assertTrue(Common.saveFileAppend(file, sectors(8, 16), true))

        val lines = file.readLines()
        assertTrue(lines.any { it.contains("# Append") })
        assertEquals("带注释的转储必须被判为非法", 1, Common.isValidDump(lines.toTypedArray(), false))
    }

    @Test
    fun `keys appended with comment keeps comment header`() {
        val file = tmp.newFile("keys.keys")
        assertTrue(Common.saveFile(file, arrayOf("FFFFFFFFFFFF"), false))

        assertTrue(Common.saveFileAppend(file, arrayOf("0123456789AB"), true))

        val lines = file.readLines()
        assertTrue(lines.any { it.contains("# Append") })
        assertTrue(lines.any { it == "0123456789AB" })
    }
}
