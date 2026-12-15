package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditResult
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import de.syss.MifareClassicTool.editor.domain.EditorSearch
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSession
import de.syss.MifareClassicTool.editor.domain.EditorStructureBuilder
import de.syss.MifareClassicTool.editor.domain.SearchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P21.9：专业编辑器核心逻辑的可重复性能基准（纯 JVM、合成数据）。
 *
 * 只记录并断言「不会出现明显的算法级退化」（上限给得非常宽松），
 * 实际耗时打印在测试输出中，便于在发布前对比。
 */
class EditorPerformanceTest {

    private fun hex(vararg bytes: Int): String = bytes.joinToString("") { "%02X".format(it and 0xFF) }

    private fun dataBlock(value: Int): String = hex(*IntArray(16) { value })
    private fun trailer(): String =
        hex(*IntArray(6) { 0xFF }) + "FF0780" + "69" + hex(*IntArray(6) { 0xFF })

    private fun dump(sectorCount: Int): Array<String> {
        val lines = ArrayList<String>()
        for (sector in 0 until sectorCount) {
            val blocks = if (sector >= 32) 16 else 4
            lines += "+Sector: $sector"
            for (block in 0 until blocks) {
                val line = when {
                    sector == 0 && block == 0 -> dataBlock(0x11)
                    block == blocks - 1 -> trailer()
                    else -> dataBlock(0x22 + (sector % 16))
                }
                lines += line
            }
        }
        return lines.toTypedArray()
    }

    private fun <T> measure(label: String, body: () -> T): T {
        val start = System.nanoTime()
        val result = body()
        val ms = (System.nanoTime() - start) / 1_000_000
        println("[perf] $label = ${ms}ms")
        return result
    }

    private fun timed(label: String, body: () -> Unit): Long {
        val start = System.nanoTime()
        body()
        val ms = (System.nanoTime() - start) / 1_000_000
        println("[perf] $label = ${ms}ms")
        return ms
    }

    @Test
    fun parseSerializeAndStructure_1kAnd4k() {
        val text1k = dump(16)
        val text4k = dump(40)

        val doc1k = measure("parse 1K (64 blocks)") { DumpDocumentCodec.parse(text1k) }
        assertEquals(64, doc1k.blocks.size)

        val doc4k: EditorDocument = measure("parse 4K (256 blocks)") { DumpDocumentCodec.parse(text4k) }
        assertEquals(256, doc4k.blocks.size)

        measure("structure 4K") {
            val structure = EditorStructureBuilder.build(doc4k)
            assertEquals(256, structure.totalBlocks)
            assertEquals(40, structure.sectors.size)
        }

        measure("serialize 4K") {
            val out = DumpDocumentCodec.serialize(doc4k)
            // 40 扇区头 + 256 块 = 296 行
            assertEquals(296, out.size)
        }
    }

    @Test
    fun repeatedEditsUndoRedoAndSearch_4k() {
        val doc = DumpDocumentCodec.parse(dump(40))
        val session = EditorSession(doc)

        val editableBlocks = doc.blocks.filter {
            it.isRead && !it.isTrailer && !it.isManufacturer
        }.map { it.ordinal }
        assertTrue(editableBlocks.size > 200)

        // 搜索在编辑之前对原始合成数据执行（编辑会改动 0x22 填充块，之后不再整块匹配）
        var hits = 0
        val searchMs = timed("hex search 4K (pristine)") {
            val result = EditorSearch.search(doc, "22222222222222222222222222222222", SearchMode.HEX)
            assertTrue(result.error == null)
            hits = result.hits.size
        }
        assertTrue("search too slow: ${searchMs}ms", searchMs < 3_000)
        assertTrue("expected at least one synthetic data block hit, got $hits", hits > 0)

        // 有界历史：EditorHistory 默认上限 200 步，这里正好用满
        val rounds = 200
        val editMs = timed("200 single-byte edits") {
            for (i in 0 until rounds) {
                val ordinal = editableBlocks[i % editableBlocks.size]
                val selection = EditorSelection.of(ordinal, i % 16)
                val result = session.applyBytes(selection, byteArrayOf((i and 0xFF).toByte()), "perf-$i")
                assertTrue("edit $i should apply: $result", result is EditResult.Applied)
            }
        }
        assertTrue("300 edits too slow: ${editMs}ms", editMs < 5_000)
        assertTrue(session.isDirty)
        assertEquals(rounds, session.history.undoCount)

        val undoMs = timed("200 undos") {
            for (i in 0 until rounds) {
                assertTrue(session.undo())
            }
        }
        assertTrue("200 undos too slow: ${undoMs}ms", undoMs < 5_000)
        assertFalse(session.isDirty)

        val redoMs = timed("200 redos") {
            for (i in 0 until rounds) {
                assertTrue(session.redo())
            }
        }
        assertTrue("200 redos too slow: ${redoMs}ms", redoMs < 5_000)
        assertTrue(session.isDirty)

        val lastBlock = doc.blocks.last()
        val packed = EditorPosition.pack(lastBlock.ordinal, 15)
        assertEquals(lastBlock.ordinal, EditorPosition.ordinalOf(packed))
        assertEquals(15, EditorPosition.byteOf(packed))
    }
}
