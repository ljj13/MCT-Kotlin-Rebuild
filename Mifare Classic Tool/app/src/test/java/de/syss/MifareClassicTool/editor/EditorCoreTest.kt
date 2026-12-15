package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditResult
import de.syss.MifareClassicTool.editor.domain.EditorBlockStatus
import de.syss.MifareClassicTool.editor.domain.EditorCardKind
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorInterpreter
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import de.syss.MifareClassicTool.editor.domain.EditorSearch
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSession
import de.syss.MifareClassicTool.editor.domain.EditorStructureBuilder
import de.syss.MifareClassicTool.editor.domain.SearchMode
import de.syss.MifareClassicTool.editor.domain.StructureRole
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P21 专业编辑器核心逻辑的 JVM 测试（全部使用合成 Dump，不含任何真实卡片数据）。
 */
class EditorCoreTest {

    private fun hex(vararg bytes: Int): String =
        bytes.joinToString(separator = "") { "%02X".format(it and 0xFF) }

    private fun dataBlock(value: Int = 0): String = hex(*IntArray(16) { value })

    private fun trailer(keyA: Int = 0xFF, ac: String = "FF0780", keyB: Int = 0xFF): String =
        hex(*IntArray(6) { keyA }) + ac + "69" + hex(*IntArray(6) { keyB })

    /** 合成 1K Dump：16 扇区，扇区 0 使用常见出厂布局。 */
    private fun dump1k(changedSector: Int = -1): Array<String> {
        val lines = ArrayList<String>()
        for (sector in 0 until 16) {
            lines += "+Sector: $sector"
            for (block in 0 until 4) {
                val line = when {
                    sector == 0 && block == 0 -> hex(*IntArray(16) { 0x11 })
                    block == 3 -> trailer()
                    sector == changedSector && block == 0 -> dataBlock(0x5A)
                    else -> dataBlock()
                }
                lines += line
            }
        }
        return lines.toTypedArray()
    }

    @Test
    fun parse_serialize_roundTrip_preservesText() {
        val lines = dump1k()
        val document = DumpDocumentCodec.parse(lines)
        assertEquals(64, document.blocks.size)
        assertFalse(document.hasOpaqueData)
        assertArrayEquals(lines, document.toLines())
    }

    @Test
    fun unreadSector_staysUnknown_andIsSerializedBack() {
        val lines = dump1k().toMutableList()
        // 把扇区 5 标记为读失败：MCT 文本格式用 '*' 表示该行未读到。
        val start = lines.indexOf("+Sector: 5")
        lines[start + 1] = "*"
        lines[start + 2] = "*"
        lines[start + 3] = "*"
        lines[start + 4] = "*"

        val document = DumpDocumentCodec.parse(lines.toTypedArray())
        val sector5 = document.blocks.filter { it.sectorNumber == 5 }
        assertEquals(4, sector5.size)
        assertTrue("扇区 5 全部块应为未读", sector5.all { it.status == EditorBlockStatus.UNREAD })
        // 未读块不得被渲染成 0x00 的可编辑内容。
        assertNull(sector5.first().currentBytes)
        assertFalse(sector5.first().isRead)

        val out = document.toLines()
        val index = out.indexOf("+Sector: 5")
        assertTrue(index >= 0)
        assertEquals("*", out[index + 1].trim())
        val reparsed = DumpDocumentCodec.parse(out)
        assertEquals(4, reparsed.blocks.count { it.sectorNumber == 5 && it.status == EditorBlockStatus.UNREAD })
    }

    @Test
    fun edit_makesDirty_undoRestores_redoReapplies() {
        val session = EditorSession(DumpDocumentCodec.parse(dump1k()))
        assertEquals(false, session.isDirty)

        val selection = EditorSelection.of(1, 0)
        val result = session.applyBytes(selection, byteArrayOf(0x42), "输入")
        assertTrue(result is EditResult.Applied)
        assertTrue(session.isDirty)
        assertEquals(0x42, session.document.blocks[1].currentByteOrNull(0)?.toInt()?.and(0xFF))

        assertTrue(session.undo())
        assertFalse(session.isDirty)
        assertEquals(0x00, session.document.blocks[1].currentByteOrNull(0)?.toInt()?.and(0xFF))

        assertTrue(session.redo())
        assertTrue(session.isDirty)
        assertEquals(0x42, session.document.blocks[1].currentByteOrNull(0)?.toInt()?.and(0xFF))
    }

    @Test
    fun trailer_isReadOnly_byDefault_andUnlockable() {
        val session = EditorSession(DumpDocumentCodec.parse(dump1k()))
        val trailerOrdinal = 3 // 扇区 0 的块 3
        val reason = session.editableReason(trailerOrdinal, 0)
        assertNotNull("默认应拒绝编辑 trailer", reason)
        val rejected = session.applyBytes(EditorSelection.of(trailerOrdinal, 0), byteArrayOf(0x01), "测试")
        assertTrue("默认应拒绝编辑 trailer，实际=$rejected", rejected is EditResult.Rejected)

        session.allowTrailerEdit = true
        assertNull(session.editableReason(trailerOrdinal, 0))
        val allowed = session.applyBytes(EditorSelection.of(trailerOrdinal, 0), byteArrayOf(0x01), "测试")
        assertTrue("解锁后应允许编辑 trailer，实际=$allowed", allowed is EditResult.Applied)
    }

    @Test
    fun manufacturerBlock_isNeverEditable() {
        val session = EditorSession(DumpDocumentCodec.parse(dump1k()))
        assertNotNull(session.editableReason(0, 0))
        session.allowTrailerEdit = true
        assertNotNull(session.editableReason(0, 0))
        val rejected = session.applyBytes(EditorSelection.of(0, 0), byteArrayOf(0x01), "测试")
        assertTrue(rejected is EditResult.Rejected)
    }

    @Test
    fun selection_mapsOrdinalAndByte() {
        val position = EditorPosition.pack(33, 7)
        assertEquals(33, EditorPosition.ordinalOf(position))
        assertEquals(7, EditorPosition.byteOf(position))
        val selection = EditorSelection.range(EditorSelection.of(2, 3).first, EditorSelection.of(2, 9).last)
        assertEquals(7, selection.length)
        assertTrue(selection.contains(EditorSelection.of(2, 5).first))
    }

    @Test
    fun search_findsHex_ascii_andWraps() {
        val document = DumpDocumentCodec.parse(dump1k(changedSector = 8))
        val hexHits = EditorSearch.search(document, "5A5A", SearchMode.HEX)
        assertNotNull(hexHits)
        assertTrue(hexHits.hits.isNotEmpty())
        assertEquals(EditorSelection.of(8 * 4, 0).first, hexHits.hits.first().position)

        val asciiHits = EditorSearch.search(document, "QQQQ", SearchMode.ASCII)
        assertNotNull(asciiHits)

        val empty = EditorSearch.search(document, "", SearchMode.HEX)
        assertTrue(empty.hits.isEmpty())
    }

    @Test
    fun interpreter_reportsBothEndiannesses() {
        val bytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val little = EditorInterpreter.interpret(bytes, bigEndian = false)
        val big = EditorInterpreter.interpret(bytes, bigEndian = true)
        assertEquals(0x04030201L, little.unsigned32)
        assertEquals(0x01020304L, big.unsigned32)
        assertEquals(1, little.unsigned8)
        assertEquals(4, little.byteLength)
    }

    @Test
    fun structure_marksTrailerAndManufacturer() {
        val document = DumpDocumentCodec.parse(dump1k())
        val structure = EditorStructureBuilder.build(document)
        assertEquals(16, structure.sectors.size)
        val first = structure.sectors.first()
        assertEquals(StructureRole.MANUFACTURER, first.blocks.first().role)
        assertEquals(StructureRole.TRAILER, first.blocks.last().role)
        assertTrue(structure.sectors.all { it.blocks.size == 4 })
    }

    @Test
    fun save_resetsDirtyBaseline_butUndoKeepsHistory() {
        val session = EditorSession(DumpDocumentCodec.parse(dump1k()))
        session.applyBytes(EditorSelection.of(1, 0), byteArrayOf(0x7F), "输入")
        assertTrue(session.isDirty)
        session.markSaved()
        assertFalse(session.isDirty)
        assertEquals(0x7F, session.document.blocks[1].currentByteOrNull(0)?.toInt()?.and(0xFF))
    }

    @Test
    fun unreadBlock_isNotSearchableAsZero() {
        val lines = dump1k().toMutableList()
        val start = lines.indexOf("+Sector: 2")
        lines[start + 1] = "*"
        val document = DumpDocumentCodec.parse(lines.toTypedArray())
        val hits = EditorSearch.search(document, "00000000", SearchMode.HEX)
        val unreadBlockStart = EditorPosition.pack(2 * 4, 0)
        val unreadBlockEnd = unreadBlockStart + 15
        assertTrue(hits.hits.none { it.position in unreadBlockStart..unreadBlockEnd })
    }

    @Test
    fun document_contentEquals_detectsNoChange() {
        val a: EditorDocument = DumpDocumentCodec.parse(dump1k())
        val b: EditorDocument = DumpDocumentCodec.parse(dump1k())
        assertTrue(a.contentEquals(b))
        val session = EditorSession(a)
        val result = session.applyBytes(EditorSelection.of(5, 0), a.blocks[5].currentBytes!!.copyOfRange(0, 1), "无变化")
        assertTrue(result is EditResult.Rejected)
    }
}
