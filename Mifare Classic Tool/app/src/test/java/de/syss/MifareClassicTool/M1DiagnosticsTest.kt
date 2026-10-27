/*
 * P18-M1: Unit tests for read-only M1 diagnostics.
 * Pure functions - no Android NFC, no Robolectric required beyond what
 * Common/MCReader constants need (they are plain Kotlin/Java objects).
 */

package de.syss.MifareClassicTool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M1DiagnosticsTest {

    // Standard transport sector: keyA=FFFFFFFFFFFF, AC=FF0780, GPB=69, keyB=FFFFFFFFFFFF
    private val transportTrailer = "FFFFFFFFFFFF" + "FF0780" + "69" + "FFFFFFFFFFFF"
    private val zeroBlock = "00000000000000000000000000000000"

    private fun sectorDump(index: Int, blocks: List<String>): Array<String> {
        val lines = mutableListOf("+Sector: $index")
        lines.addAll(blocks)
        return lines.toTypedArray()
    }

    @Test
    fun testTransportSectorAnalysis() {
        val dump = sectorDump(1, listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        val d = M1Diagnostics.analyzeDump(dump)
        assertNotNull(d)
        assertEquals(1, d!!.sectorCount)
        val s = d.sectors[0]
        assertTrue(s.trailerReadable)
        assertEquals("FFFFFFFFFFFF", s.keyA)
        assertEquals("FF0780", s.accessBytes)
        assertEquals("69", s.gpb)
        assertNotNull(s.acMatrix)
        assertEquals(1, d.defaultTransportSectors)
    }

    @Test
    fun testUnknownSectorIsNotCalledEncrypted() {
        // All blocks unreadable -> must be classified UNKNOWN, never "encrypted"
        val noData = MCReader.NO_DATA
        val dump = sectorDump(4, listOf(noData, noData, noData, noData))
        val d = M1Diagnostics.analyzeDump(dump)!!
        val s = d.sectors[0]
        assertFalse(s.trailerReadable)
        assertEquals(0, d.readableSectors)
        assertEquals(1, d.unknownSectors)
        assertNull(s.accessBytes)
        assertNull(s.acMatrix)
        // The formatted report must not label it encrypted
        val report = M1Diagnostics.formatReport(d)
        assertTrue(report.contains("UNKNOWN"))
        assertFalse(report.lowercase().contains("encrypted sector"))
    }

    @Test
    fun testValueBlockDetection() {
        // Valid value block: value=100 (0x64), addr=0x00
        // b0..b3 = 64 00 00 00, inverted = 9B FF FF FF, addr = 00 FF 00 FF
        val vb = "64000000" + "9BFFFFFF" + "64000000" + "00FF00FF"
        val dump = sectorDump(2, listOf(vb, zeroBlock, zeroBlock, transportTrailer))
        val d = M1Diagnostics.analyzeDump(dump)!!
        assertTrue(d.valueBlockCount >= 1)
        assertTrue(d.sectors[0].valueBlocks.contains(0))
    }

    @Test
    fun testValueBlockNegativeCase() {
        // Corrupted value inversion -> NOT a value block
        val badVb = "64000000" + "9CFFFFFF" + "64000000" + "00FF00FF"
        val dump = sectorDump(2, listOf(badVb, zeroBlock, zeroBlock, transportTrailer))
        val d = M1Diagnostics.analyzeDump(dump)!!
        assertEquals(0, d.valueBlockCount)
        // Corrupted addr inversion -> NOT a value block
        val badAddr = "64000000" + "9BFFFFFF" + "64000000" + "00FF0000"
        val dump2 = sectorDump(2, listOf(badAddr, zeroBlock, zeroBlock, transportTrailer))
        val d2 = M1Diagnostics.analyzeDump(dump2)!!
        assertEquals(0, d2.valueBlockCount)
    }

    @Test
    fun testInvalidAcBytesFlagged() {
        // Broken inversion pattern: AC bytes that fail the xor check
        val badTrailer = "FFFFFFFFFFFF" + "1807F8" + "00" + "FFFFFFFFFFFF"
        val dump = sectorDump(3, listOf(zeroBlock, zeroBlock, zeroBlock, badTrailer))
        val d = M1Diagnostics.analyzeDump(dump)!!
        val s = d.sectors[0]
        assertTrue(s.trailerReadable)
        assertNull(s.acMatrix)
        assertEquals(1, d.invalidAcSectors)
    }

    @Test
    fun testKeyBReadableFromAccessConditions() {
        // C1C2C3 = 000 for the trailer -> key B readable
        val dump = sectorDump(1, listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        val s = M1Diagnostics.analyzeDump(dump)!!.sectors[0]
        assertEquals(true, s.keyBReadable)

        // C1C2C3 = 011 for all blocks: key B NOT readable (MCT semantics:
        // readable only for 000/001/010; 011 hides key B).
        // AC byte encoding for all-blocks 011: 0F 00 FF (verified by probe)
        val acBytes = byteArrayOf(0x0F, 0x00, 0xFF.toByte())
        val m = Common.acBytesToACMatrix(acBytes)
        assertNotNull(m)
        // verify encoding: every block must resolve to 0,1,1
        for (b in 0..3) {
            assertEquals(0.toByte(), m!![0][b])
            assertEquals(1.toByte(), m[1][b])
            assertEquals(1.toByte(), m[2][b])
        }
        // trailer block index 3 -> key B not readable
        assertFalse(Common.isKeyBReadable(m!![0][3], m[1][3], m[2][3]))
    }

    @Test
    fun test4kSector16Blocks() {
        val blocks16 = (1..16).map { zeroBlock }.toMutableList()
        blocks16[15] = transportTrailer
        val dump = sectorDump(33, blocks16)
        val d = M1Diagnostics.analyzeDump(dump)!!
        assertEquals(16, d.sectors[0].dataBlockPermissions?.size?.plus(1))
        // 15 data blocks analyzed
        assertEquals(15, d.sectors[0].dataBlockPermissions!!.size)
    }

    @Test
    fun testMixedDumpSummaryCounts() {
        val noData = MCReader.NO_DATA
        val all = mutableListOf<String>()
        // sector 0: readable transport
        all.addAll(sectorDump(0, listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer)))
        // sector 1: unknown
        all.addAll(sectorDump(1, listOf(noData, noData, noData, noData)))
        val d = M1Diagnostics.analyzeDump(all.toTypedArray())!!
        assertEquals(2, d.sectorCount)
        assertEquals(1, d.readableSectors)
        assertEquals(1, d.unknownSectors)
    }

    @Test
    fun testInvalidDumpReturnsNull() {
        assertNull(M1Diagnostics.analyzeDump(null))
        assertNull(M1Diagnostics.analyzeDump(emptyArray()))
        assertNull(M1Diagnostics.analyzeDump(arrayOf("garbage line", "another")))
    }

    @Test
    fun testReportFormatContainsEssentials() {
        val dump = sectorDump(0, listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        val d = M1Diagnostics.analyzeDump(dump)!!
        val report = M1Diagnostics.formatReport(d)
        assertTrue(report.contains("S00"))
        assertTrue(report.contains("FF0780"))
        assertTrue(report.contains("keyBReadable=true"))
    }
}
