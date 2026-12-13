package de.syss.MifareClassicTool

import de.syss.MifareClassicTool.Activities.CloneUidTool
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 基线回归：Common / MCReader / CloneUidTool 的纯函数行为。
 *
 * 原为 Java 版 `BaselineTest.java`（迁移自上游基线），现改写为 Kotlin，
 * 断言与原测试逐条一一对应，仓库内不再保留 Java 源码。
 */
class BaselineTest {

    @Test
    fun testHexAndBytesConversion() {
        val expectedBytes = byteArrayOf(
            0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte()
        )
        val hexString = "0123456789ABCDEF"

        val convertedBytes = Common.hex2Bytes(hexString)
        assertArrayEquals(expectedBytes, convertedBytes)

        val convertedHex = Common.bytes2Hex(convertedBytes)
        assertEquals(hexString, convertedHex)

        // Edge cases
        assertNull(Common.hex2Bytes(null))
        assertNull(Common.hex2Bytes("123")) // Odd length
        assertNull(Common.hex2Bytes("123G")) // Non-hex
        assertEquals("", Common.bytes2Hex(null))
        assertEquals("", Common.bytes2Hex(ByteArray(0)))
    }

    @Test
    fun testAsciiAndHexConversion() {
        val ascii = "Test 123!"
        val hex = Common.ascii2Hex(ascii)
        val convertedAscii = Common.hex2Ascii(hex)
        assertEquals(ascii, convertedAscii)

        assertNull(Common.ascii2Hex(null))
        assertNull(Common.ascii2Hex(""))
        assertNull(Common.hex2Ascii(null))
        assertNull(Common.hex2Ascii("ZZ"))
    }

    @Test
    fun testBccCalculation() {
        val uid = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        val expectedBcc = (0x12 xor 0x34 xor 0x56 xor 0x78).toByte()

        val bcc = Common.calcBcc(uid)
        assertEquals(expectedBcc.toInt(), bcc.toInt())
        assertTrue(Common.isValidBcc(uid, expectedBcc))
        assertFalse(Common.isValidBcc(uid, (expectedBcc.toInt() xor 0x01).toByte()))
    }

    @Test
    fun testIsValueBlock() {
        // Value: 1, inverted: ~1, Value: 1, Addr: 5, inverted Addr: ~5, Addr: 5, inverted Addr: ~5
        val validValueBlock = "01000000FEFFFFFF0100000005FA05FA"
        assertTrue(Common.isValueBlock(validValueBlock))

        val invalidValueBlock = "01000000000000000100000005FA05FA"
        assertFalse(Common.isValueBlock(invalidValueBlock))
        assertFalse(Common.isValueBlock("SHORT"))
    }

    @Test
    fun testReverseByteArrayInPlace() {
        val data = byteArrayOf(1, 2, 3, 4)
        Common.reverseByteArrayInPlace(data)
        assertArrayEquals(byteArrayOf(4, 3, 2, 1), data)

        val single = byteArrayOf(42)
        Common.reverseByteArrayInPlace(single)
        assertArrayEquals(byteArrayOf(42), single)
    }

    @Test
    fun testIsValidKeyFile() {
        assertEquals(1, Common.isValidKeyFile(null))
        assertEquals(1, Common.isValidKeyFile(emptyArray()))
        assertEquals(1, Common.isValidKeyFile(arrayOf("# Only comments", "   ")))

        val validKeys = arrayOf(
            "# Header comment",
            "FFFFFFFFFFFF",
            "A0B1C2D3E4F5 # Trailing comment",
            "  a0a1a2a3a4a5  "
        )
        assertEquals(0, Common.isValidKeyFile(validKeys))

        assertEquals(2, Common.isValidKeyFile(arrayOf("FFFFFFFFFFFZ")))
        assertEquals(3, Common.isValidKeyFile(arrayOf("FFFF")))
    }

    @Test
    fun testIsValidDump() {
        assertEquals(6, Common.isValidDump(null, false))
        assertEquals(6, Common.isValidDump(emptyArray(), false))

        // Valid dump of sector 0 (4 blocks)
        val validSector0 = arrayOf(
            "+Sector: 0",
            "0102030405060708090A0B0C0D0E0F10",
            "00000000000000000000000000000000",
            "--------------------------------",
            "A0B1C2D3E4F5FF078069FFFFFFFFFFFF"
        )
        assertEquals(0, Common.isValidDump(validSector0, false))

        // Invalid: 5th block where a sector header is expected
        val fiveBlocks = arrayOf(
            "+Sector: 0",
            "0102030405060708090A0B0C0D0E0F10",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000"
        )
        assertEquals(1, Common.isValidDump(fiveBlocks, false))

        // Invalid characters in block
        val invalidBlockChars = arrayOf(
            "+Sector: 0",
            "0102030405060708090A0B0C0D0E0FZZ",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000"
        )
        assertEquals(2, Common.isValidDump(invalidBlockChars, false))

        // Invalid block length
        val invalidBlockLength = arrayOf(
            "+Sector: 0",
            "0102030405060708",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000"
        )
        assertEquals(3, Common.isValidDump(invalidBlockLength, false))

        // Invalid: bad sector number
        val outOfRange = arrayOf(
            "+Sector: 45",
            "0102030405060708090A0B0C0D0E0F10",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000",
            "00000000000000000000000000000000"
        )
        assertEquals(4, Common.isValidDump(outOfRange, false))
    }

    @Test
    fun testHex2BinAndBin2Hex() {
        assertEquals("00001111", Common.hex2Bin("0F"))
        assertEquals("0f", Common.bin2Hex("00001111"))
        assertNull(Common.hex2Bin(null))
        assertNull(Common.bin2Hex(null))
    }

    @Test
    fun testAccessConditionsMatrixAndRoundTrip() {
        // Transport configuration AC bytes: FF 07 80
        val transportAc = byteArrayOf(0xFF.toByte(), 0x07, 0x80.toByte())
        val matrix = Common.acBytesToACMatrix(transportAc)!!
        assertEquals(3, matrix.size)
        assertEquals(4, matrix[0].size)

        // Blocks 0..2 should have C1=0, C2=0, C3=0
        for (block in 0..2) {
            assertEquals(0, matrix[0][block].toInt())
            assertEquals(0, matrix[1][block].toInt())
            assertEquals(0, matrix[2][block].toInt())
        }
        // Sector trailer (block 3) should have C1=0, C2=0, C3=1
        assertEquals(0, matrix[0][3].toInt())
        assertEquals(0, matrix[1][3].toInt())
        assertEquals(1, matrix[2][3].toInt())

        // Round-trip encoding
        val encodedAc = Common.acMatrixToACBytes(matrix)
        assertArrayEquals(transportAc, encodedAc)

        // Invalid AC bytes (inverted bits do not match)
        assertNull(Common.acBytesToACMatrix(byteArrayOf(0x00, 0x00, 0x00)))

        // Invalid inputs
        assertNull(Common.acBytesToACMatrix(null))
        assertNull(Common.acBytesToACMatrix(byteArrayOf(1, 2)))
        assertNull(Common.acMatrixToACBytes(null))
    }

    @Test
    fun testIsKeyBReadable() {
        assertTrue(Common.isKeyBReadable(0, 0, 0))
        assertTrue(Common.isKeyBReadable(0, 1, 0))
        assertTrue(Common.isKeyBReadable(0, 0, 1))

        assertFalse(Common.isKeyBReadable(0, 1, 1))
        assertFalse(Common.isKeyBReadable(1, 0, 0))
        assertFalse(Common.isKeyBReadable(1, 1, 0))
        assertFalse(Common.isKeyBReadable(1, 0, 1))
        assertFalse(Common.isKeyBReadable(1, 1, 1))
    }

    @Test
    fun testOperationRequirements() {
        // Data block with C1=0, C2=0, C3=0 and Key B readable
        assertEquals(
            1,
            Common.getOperationRequirements(0, 0, 0, Common.Operation.Read, false, true)
        )
        assertEquals(
            3,
            Common.getOperationRequirements(0, 0, 0, Common.Operation.Read, false, false)
        )

        // Sector trailer with C1=0, C2=0, C3=1
        assertEquals(
            0,
            Common.getOperationRequirements(0, 0, 1, Common.Operation.ReadKeyA, true, false)
        )
        assertEquals(
            1,
            Common.getOperationRequirements(0, 0, 1, Common.Operation.ReadAC, true, false)
        )
    }

    @Test
    fun testDecimalAndHexConversionBigInteger() {
        // Large decimal requiring BigInteger (> 18 digits)
        val largeDec = "12345678901234567890"
        val hexFromDec = Common.decBE2Hex(largeDec)
        val decFromHex = Common.hex2DecBE(hexFromDec)
        assertEquals(largeDec, decFromHex)

        assertEquals("0A", Common.decBE2Hex("10"))
        assertEquals("10", Common.hex2DecBE("0A"))

        // Little Endian conversion: 256 = 0x0100, LE = 0001
        val leHex = Common.decLE2Hex("256")
        assertEquals("0001", leHex)
        assertEquals("256", Common.hex2DecLE(leHex))

        assertNull(Common.decBE2Hex("not_a_number"))
        assertNull(Common.decLE2Hex(null))
        assertNull(Common.hex2DecBE("invalid_hex"))
        assertNull(Common.hex2DecLE(null))
    }

    @Test
    fun testByte2FmtString() {
        val bytes = byteArrayOf(0x12, 0x34)
        assertEquals("1234", Common.byte2FmtString(bytes, 0))
        assertEquals("4660", Common.byte2FmtString(bytes, 1))
        assertEquals("13330", Common.byte2FmtString(bytes, 2))
    }

    @Test
    fun testBlockToSector() {
        // Standard 1K/2K sectors (4 blocks each, sectors 0..31)
        assertEquals(0, MCReader.blockToSector(0))
        assertEquals(0, MCReader.blockToSector(3))
        assertEquals(1, MCReader.blockToSector(4))
        assertEquals(31, MCReader.blockToSector(127))

        // 4K large sectors (16 blocks each, sectors 32..39)
        assertEquals(32, MCReader.blockToSector(128))
        assertEquals(32, MCReader.blockToSector(143))
        assertEquals(33, MCReader.blockToSector(144))
        assertEquals(39, MCReader.blockToSector(255))
    }

    @Test(expected = IndexOutOfBoundsException::class)
    fun testBlockToSectorNegativeThrows() {
        MCReader.blockToSector(-1)
    }

    @Test(expected = IndexOutOfBoundsException::class)
    fun testBlockToSectorOver255Throws() {
        MCReader.blockToSector(256)
    }

    @Test
    fun testIsValidBlock0() {
        // UID: 01020304, BCC: 04, SAK: 08 (MFC 1K), ATQA: 0400
        val validBlock0 = "01020304040804000000000000000000"
        assertTrue(Common.isValidBlock0(validBlock0, 4, 1024, false))

        // Invalid BCC
        val badBccBlock0 = "01020304FF0804000000000000000000"
        assertFalse(Common.isValidBlock0(badBccBlock0, 4, 1024, false))

        // Skip BCC check should pass
        assertTrue(Common.isValidBlock0(badBccBlock0, 4, 1024, true))

        // Forbidden initial byte 0x88 for 4-byte UID
        val forbidden88 = "880203048D0804000000000000000000"
        assertFalse(Common.isValidBlock0(forbidden88, 4, 1024, true))

        // Invalid length / null
        assertFalse(Common.isValidBlock0("SHORT", 4, 1024, true))
        assertFalse(Common.isValidBlock0(null, 4, 1024, true))
    }

    @Test
    fun testCloneUidCalcSakAtqa() {
        assertEquals("080400", CloneUidTool.calcSakAtqa(4, 1024))
        assertEquals("080400", CloneUidTool.calcSakAtqa(4, 2048))
        assertEquals("180200", CloneUidTool.calcSakAtqa(4, 4096))
        assertEquals("090400", CloneUidTool.calcSakAtqa(4, 320))
        assertEquals("084400", CloneUidTool.calcSakAtqa(7, 1024))
        assertEquals("184200", CloneUidTool.calcSakAtqa(7, 4096))

        assertNull(CloneUidTool.calcSakAtqa(10, 1024))
        assertNull(CloneUidTool.calcSakAtqa(4, 512))
    }
}
