package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.editor.domain.DataInspector
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P21.1 Data Inspector 的 JVM 测试：数值/文本解释、长度不足、遮蔽与截断。
 */
class DataInspectorTest {

    private fun field(insp: DataInspector.Inspection, label: String): DataInspector.Field =
        insp.fields.first { it.label == label }

    private val sample = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x41, 0x42, 0x00, 0xFF.toByte(),
        0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70, 0x80.toByte())

    @Test
    fun formats_hex_ascii_binary_present() {
        val insp = DataInspector.inspect(sample)
        assertEquals(16, insp.byteLength)
        assertEquals("01020304414200FF1020304050607080", insp.hex)
        assertTrue(insp.spacedHex.startsWith("01 02 03 04 41 42 00 FF"))
        assertTrue(insp.ascii.startsWith("....AB.."))
        assertTrue(insp.binary.startsWith("00000001 00000010"))
        assertEquals(16, insp.ascii.length)
        assertFalse(insp.truncated)
        assertTrue(insp.maskedIndices.isEmpty())
        assertTrue(insp.toText().contains("HEX: 01 02 03 04"))
    }

    @Test
    fun integer_fields_le_be_unsigned_and_signed() {
        val insp = DataInspector.inspect(sample)
        assertEquals("1", field(insp, "UInt8").value)
        assertEquals("1", field(insp, "Int8").value)
        // 前两字节 0x01 0x02
        assertEquals("513", field(insp, "UInt16 LE").value)
        assertEquals("258", field(insp, "UInt16 BE").value)
        // 前四字节 01 02 03 04
        assertEquals("67305985", field(insp, "UInt32 LE").value)
        assertEquals("16909060", field(insp, "UInt32 BE").value)
        assertNotNull(field(insp, "UInt64 LE").value)
        assertNotNull(field(insp, "UInt64 BE").value)
    }

    @Test
    fun signed_negative_values() {
        val insp = DataInspector.inspect(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        assertEquals("255", field(insp, "UInt8").value)
        assertEquals("-1", field(insp, "Int8").value)
        assertEquals("65535", field(insp, "UInt16 LE").value)
        assertEquals("-1", field(insp, "Int16 BE").value)
        assertEquals("4294967295", field(insp, "UInt32 LE").value)
        assertEquals("-1", field(insp, "Int32 BE").value)
    }

    @Test
    fun uint64_unsigned_string_and_int64() {
        val insp = DataInspector.inspect(ByteArray(8) { 0xFF.toByte() })
        assertEquals("18446744073709551615", field(insp, "UInt64 LE").value)
        assertEquals("18446744073709551615", field(insp, "UInt64 BE").value)
        assertEquals("-1", field(insp, "Int64 LE").value)
        assertEquals("-1", field(insp, "Int64 BE").value)
    }

    @Test
    fun insufficient_length_returns_null_not_zero() {
        val insp = DataInspector.inspect(byteArrayOf(0x7F))
        val u16 = field(insp, "UInt16 LE")
        assertNull(u16.value)
        assertEquals("需要 2 字节，当前 1 字节", u16.unavailableReason)
        val u64 = field(insp, "UInt64 BE")
        assertNull(u64.value)
        assertTrue(u64.unavailableReason!!.contains("需要 8 字节"))
        assertEquals("127", field(insp, "UInt8").value)
    }

    @Test
    fun utf8_valid_and_invalid() {
        val ok = DataInspector.inspect("OK".toByteArray(Charsets.UTF_8))
        assertEquals("OK", field(ok, "UTF-8").value)
        val bad = DataInspector.inspect(byteArrayOf(0xC3.toByte(), 0x28))
        assertNull(field(bad, "UTF-8").value)
        assertEquals("非法 UTF-8 序列", field(bad, "UTF-8").unavailableReason)
    }

    @Test
    fun masked_bytes_hide_formats_and_dependent_fields() {
        val mask = BooleanArray(16) { it < 6 }
        val insp = DataInspector.inspect(sample, mask)
        assertEquals(setOf(0, 1, 2, 3, 4, 5), insp.maskedIndices)
        assertTrue(insp.spacedHex.startsWith("** ** ** ** ** ** 00 FF"))
        assertTrue(insp.hex.startsWith("************00FF"))
        assertTrue(insp.ascii.startsWith("******"))
        assertTrue(insp.binary.startsWith("******** ********"))
        val u8 = field(insp, "UInt8")
        assertNull(u8.value)
        assertEquals("含已遮蔽字节", u8.unavailableReason)
        assertNull(field(insp, "UTF-8").value)
        assertNull(field(insp, "UInt64 LE").value)
        assertTrue(insp.toText().contains("已遮蔽") || insp.toText().contains("**"))
        assertFalse(insp.toText().contains("010203"))
    }

    @Test
    fun long_selection_is_truncated_at_limit() {
        val insp = DataInspector.inspect(ByteArray(200) { it.toByte() })
        assertEquals(DataInspector.MAX_INSPECT_BYTES, insp.byteLength)
        assertTrue(insp.truncated)
        assertTrue(insp.toText().contains("仅解释前"))
    }

    @Test
    fun sensitiveMask_covers_trailer_keys_and_manufacturer_uid() {
        val lines = ArrayList<String>()
        for (sector in 0 until 2) {
            lines += "+Sector: $sector"
            for (block in 0 until 4) lines += "00".repeat(16)
        }
        val doc = DumpDocumentCodec.parse(lines.toTypedArray())
        // 扇区 0 厂商块：UID/BCC (0..4) 敏感，其余不敏感
        val mfr = doc.blocks[0]
        assertTrue(mfr.isManufacturer)
        assertTrue(DataInspector.isSensitiveByte(mfr, 0))
        assertTrue(DataInspector.isSensitiveByte(mfr, 4))
        assertFalse(DataInspector.isSensitiveByte(mfr, 5))
        assertFalse(DataInspector.isSensitiveByte(mfr, 8))
        // 扇区 0 trailer（块 3）：Key A 0..5 / Key B 10..15 敏感；AC 6..9 不敏感
        val trailer = doc.blocks[3]
        assertTrue(trailer.isTrailer)
        for (i in 0..5) assertTrue(DataInspector.isSensitiveByte(trailer, i))
        for (i in 6..9) assertFalse(DataInspector.isSensitiveByte(trailer, i))
        for (i in 10..15) assertTrue(DataInspector.isSensitiveByte(trailer, i))
        // 数据块不敏感
        assertFalse(DataInspector.isSensitiveByte(doc.blocks[1], 0))
        // 文档级：整块 trailer 选区
        val start = EditorPosition.pack(3, 0)
        val end = EditorPosition.pack(3, 15)
        val mask = DataInspector.sensitiveMask(doc, start, end)
        assertEquals(16, mask.size)
        assertEquals((0..5).toSet() + (10..15).toSet(), mask.indices.filter { mask[it] }.toSet())
    }
}
