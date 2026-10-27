/*
 * P18-M1.1: Tests for the semantic v2 layer (M1Semantics), the dump diff
 * (M1Differ) and the sanitizer (M1Sanitizer).
 *
 * Coverage per goal constraint #6:
 *   - 1K (4-block sectors) and 4K (16-block sectors, sector index >= 32)
 *   - access-condition anomalies (invalid AC bytes, AC-restricted sectors)
 *   - partially read sectors (block-level NO_DATA)
 *   - unread sectors ("*No keys found or dead sector")
 *   - value blocks: parse, numeric diff, type change
 *   - key material masking in reports and raw dumps
 */

package de.syss.MifareClassicTool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M1SemanticsV2Test {

    // Standard transport trailer: keyA / AC / GPB / keyB
    private val transportTrailer = "FFFFFFFFFFFF" + "FF0780" + "69" + "FFFFFFFFFFFF"
    private val zeroBlock = "00000000000000000000000000000000"
    private val noData = MCReader.NO_DATA

    // Valid value block: value 100 (0x00000064), addr 0x00
    private val value100 = "64000000" + "9BFFFFFF" + "64000000" + "00FF00FF"
    // Valid value block: value 300 (0x0000012C), addr 0x00
    private val value300 = "2C010000" + "D3FEFFFF" + "2C010000" + "00FF00FF"
    // Valid value block: value -1, addr 0x0A (addr quadruple 0A F5 0A F5)
    private val valueMinus1AddrA = "FFFFFFFF" + "00000000" + "FFFFFFFF" + "0AF50AF5"

    private fun dump(vararg sectorLines: List<String>): Array<String> {
        val out = mutableListOf<String>()
        for ((idx, blocks) in sectorLines.withIndex()) {
            out.add("+Sector: $idx")
            out.addAll(blocks)
        }
        return out.toTypedArray()
    }

    // ---------------------------------------------------------- 1K basics

    @Test
    fun testFullReadSectorStatuses() {
        val d = M1Semantics.analyze(
            dump(
                listOf(zeroBlock, value100, zeroBlock, transportTrailer)
            )
        )!!
        assertEquals(4, d.totalBlocks)
        assertEquals(4, d.readBlocks)
        assertEquals(0, d.notReadBlocks)
        val s = d.sectors[0]
        assertEquals(BlockReadStatus.READ, s.trailerStatus)
        assertEquals("FF0780", s.accessBytes)
        assertTrue(s.acValid)
        // FF0780 decoded: c1=0000 c2=0000 c3=0001 -> block3 c=001, which IS
        // keyB-readable per MCT's isKeyBReadable (000/010/001 rule, computed).
        assertEquals(true, s.keyBReadable)
        assertEquals(false, s.noKeyAuthenticated)
        // value block detected with numeric value
        assertEquals(1, s.valueBlocks.size)
        assertEquals(100L, s.valueBlocks[0].second.value)
        assertEquals(0, s.valueBlocks[0].second.addr)
    }

    @Test
    fun testPartiallyReadSectorWithOpenAcIsUnknownCauseNotRestricted() {
        // P18-M1.2 semantic fix: AC=FF0780 decodes to data-block rows c=000
        // (read allowed for key A|B). A NO_DATA block under an OPEN AC row
        // can NOT be attributed to the AC bytes - the failure must stay
        // UNKNOWN, never "ACCESS-RESTRICTED" and never "encrypted".
        val d = M1Semantics.analyze(
            dump(listOf(zeroBlock, noData, zeroBlock, transportTrailer))
        )!!
        val s = d.sectors[0]
        assertEquals(BlockReadStatus.BLOCK_NOT_READ, s.blocks[1].status)
        assertEquals(NotReadAttribution.UNKNOWN_CAUSE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
        assertEquals(0, d.accessRestrictedSectors)
        assertEquals(1, d.notReadBlocks)
        // report must NOT call it encrypted; must state cause UNKNOWN
        val report = M1Semantics.formatReportV2(d)
        assertFalse(report.contains("encrypted", ignoreCase = true))
        assertFalse(report.contains("ACCESS-RESTRICTED"))
        assertTrue(report.contains("cause UNKNOWN"))
    }

    @Test
    fun testNeverRowBlockIsConfirmedByAc() {
        // AC "630007" ... build a valid AC with data-block row 111 (never):
        // C1=0111 C2=1111 C3=1111 -> byte6=~C2=0x0? compute: group rows
        // all 111 -> C1 nibble=1111(0xF), C2 nibble=1111(0xF), C3 nibble=0xF.
        // byte6=~0xF=0x0 high|0x0 low = 0x00, byte7=0x0F? Use verified bytes:
        // "000780"? Rather than hand-derive, use acMatrixToACBytes round-trip.
        val m = Array(3) { ByteArray(4) }
        for (g in 0..2) { m[0][g]=1; m[1][g]=1; m[2][g]=1 } // rows 111 data
        m[0][3]=0; m[1][3]=0; m[2][3]=1                     // trailer 001
        val acBytes = Common.acMatrixToACBytes(m)!!
        val acHex = Common.bytes2Hex(acBytes)
        val neverTrailer = "A0A1A2A3A4A5" + acHex + "69" + "B0B1B2B3B4B5"
        val d = M1Semantics.analyze(
            dump(listOf(noData, zeroBlock, zeroBlock, neverTrailer))
        )!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        // data row 111 = read never for ANY key -> AC-confirmed restriction
        assertEquals(NotReadAttribution.CONFIRMED_BY_AC, s.notReadAttribution)
        assertEquals(true, s.accessRestrictedByAc)
        assertEquals(1, d.accessRestrictedSectors)
    }

    @Test
    fun testBOnlyRowWithUnreadableKeyBStaysUnknown() {
        // P18-M1.2 FINAL correction (NXP MF1S50/MF1S70 rule): data rows 011
        // (B-only) with key B NOT readable from the trailer do NOT prove the
        // reader had no key B - a reader may pre-hold key B in its key file
        // and authenticate with it (this is exactly how MCT itself reads
        // B-only sectors). The dump carries no authentication events, so the
        // cause must stay UNKNOWN. (Regression: this used to be wrongly
        // CONFIRMED_BY_AC.)
        val m = Array(3) { ByteArray(4) }
        for (g in 0..2) { m[0][g]=0; m[1][g]=1; m[2][g]=1 } // rows 011 data
        m[0][3]=1; m[1][3]=1; m[2][3]=0                     // trailer 110: keyB NOT readable
        val acBytes = Common.acMatrixToACBytes(m)!!
        val acHex = Common.bytes2Hex(acBytes)
        val trailer = "A0A1A2A3A4A5" + acHex + "69" + "B0B1B2B3B4B5"
        val d = M1Semantics.analyze(
            dump(listOf(noData, noData, zeroBlock, trailer))
        )!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        assertEquals(false, s.keyBReadable)
        assertEquals(NotReadAttribution.UNKNOWN_CAUSE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
        // report must not claim an AC-proven restriction for B-only rows
        val report = M1Semantics.formatReportV2(d)
        assertFalse(report.contains("ACCESS-RESTRICTED"))
        assertTrue(report.contains("cause UNKNOWN"))
    }

    @Test
    fun testBOnlyRowWithReadableKeyBStaysUnknown() {
        // B-only data rows (011) with trailer 000 -> key B readable from the
        // trailer. Per NXP (standard Classic cards), a read-out key B cannot
        // be used for authentication at all - which again does NOT prove why
        // the block could not be read. Cause stays UNKNOWN either way.
        val m = Array(3) { ByteArray(4) }
        for (g in 0..2) { m[0][g]=0; m[1][g]=1; m[2][g]=1 } // rows 011 data
        m[0][3]=0; m[1][3]=0; m[2][3]=0                     // trailer 000: keyB readable
        val acBytes = Common.acMatrixToACBytes(m)!!
        val acHex = Common.bytes2Hex(acBytes)
        val trailer = "A0A1A2A3A4A5" + acHex + "69" + "B0B1B2B3B4B5"
        val d = M1Semantics.analyze(
            dump(listOf(noData, zeroBlock, zeroBlock, trailer))
        )!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        assertEquals(true, s.keyBReadable)
        assertEquals(NotReadAttribution.UNKNOWN_CAUSE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
    }

    @Test
    fun testNoKeySectorStaysUnknown() {
        val d = M1Semantics.analyze(
            arrayOf(
                "+Sector: 0",
                M1Semantics.NO_KEYS_MARKER,
                "+Sector: 1",
                zeroBlock, zeroBlock, zeroBlock, transportTrailer
            )
        )!!
        assertEquals(1, d.noKeySectors)
        val s0 = d.sectors[0]
        assertTrue(s0.noKeyAuthenticated)
        // 3 modeled data blocks, all SECTOR_NO_KEY (no evidence!)
        assertEquals(3, s0.blocks.size)
        assertTrue(s0.blocks.all { it.status == BlockReadStatus.SECTOR_NO_KEY })
        assertNull(s0.accessBytes)
        assertNull(s0.accessRestrictedByAc)
        // modeled blocks carry no evidence: they are not in totalBlocks
        assertEquals(4, d.totalBlocks)
        // report labels UNKNOWN and explains, never "encrypted"
        val report = M1Semantics.formatReportV2(d)
        assertTrue(report.contains("UNKNOWN"))
        assertTrue(report.contains("no key authenticated"))
        assertFalse(report.lowercase().contains("encrypt"))
    }

    @Test
    fun testAllNoDataSectorIsNotRestricted() {
        // Whole sector read attempt failed (all NO_DATA incl. trailer):
        // NO access-restriction claim is allowed - no AC evidence exists.
        val d = M1Semantics.analyze(
            dump(listOf(noData, noData, noData, noData))
        )!!
        val s = d.sectors[0]
        assertEquals(0, d.accessRestrictedSectors)
        assertNull(s.accessRestrictedByAc)
        assertEquals(4, d.notReadBlocks)
    }

    @Test
    fun testInvalidAcBytesCountedButNeverGuessed() {
        // "000000" and "FF077F" fail the c1/c2/c3 complement checks
        // (verified: acBytesToACMatrix returns null for both).
        val badTrailer = "FFFFFFFFFFFF" + "000000" + "00" + "FFFFFFFFFFFF"
        val d = M1Semantics.analyze(
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, badTrailer))
        )!!
        assertEquals(1, d.invalidAcSectors)
        val s = d.sectors[0]
        assertFalse(s.acValid)
        assertNull(s.keyBReadable)
        // All blocks read -> no failure to attribute (attribution = NONE
        // even though AC bytes are invalid; "no failure" is a fact, and the
        // invalid AC only blocks *causal* verdicts, not the trivial one).
        assertEquals(NotReadAttribution.NONE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
    }

    // ---------------------------------------------------------- 4K / 16-block

    @Test
    fun test4KGroupMapping() {
        // P18-M1.2: NXP MF1S70 group mapping 0..4->0, 5..9->1, 10..14->2, 15->3.
        assertEquals(0, M1Semantics.acGroupIndex(0, 0))
        assertEquals(3, M1Semantics.acGroupIndex(0, 3))
        assertEquals(0, M1Semantics.acGroupIndex(36, 0))
        assertEquals(0, M1Semantics.acGroupIndex(36, 4))
        assertEquals(1, M1Semantics.acGroupIndex(36, 5))
        assertEquals(1, M1Semantics.acGroupIndex(36, 9))
        assertEquals(2, M1Semantics.acGroupIndex(36, 10))
        assertEquals(2, M1Semantics.acGroupIndex(36, 14))
        assertEquals(3, M1Semantics.acGroupIndex(36, 15))
    }

    @Test
    fun test4KRestrictionAttributedPerGroup() {
        // Sector 33: groups 0/1 readable rows (000), group 2 rows = 111 never.
        // Blocks 10..14 unread -> CONFIRMED via group 2; blocks 5..9 read OK.
        val m = Array(3) { ByteArray(4) }
        m[0][0]=0; m[1][0]=0; m[2][0]=0   // group 0 (blocks 0..4): 000 open
        m[0][1]=0; m[1][1]=0; m[2][1]=0   // group 1 (blocks 5..9): 000 open
        m[0][2]=1; m[1][2]=1; m[2][2]=1   // group 2 (blocks 10..14): 111 never
        m[0][3]=0; m[1][3]=0; m[2][3]=1   // trailer: 001 (keyB readable)
        val acBytes = Common.acMatrixToACBytes(m)!!
        val acHex = Common.bytes2Hex(acBytes)
        val trailer = "A0A1A2A3A4A5" + acHex + "69" + "B0B1B2B3B4B5"
        val lines = mutableListOf("+Sector: 33")
        repeat(5) { lines.add(zeroBlock) }    // blocks 0..4 read (group 0)
        repeat(5) { lines.add(zeroBlock) }    // blocks 5..9 read (group 1)
        repeat(5) { lines.add(noData) }       // blocks 10..14 unread (group 2)
        lines.add(trailer)
        val d = M1Semantics.analyze(lines.toTypedArray())!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        assertEquals(true, s.keyBReadable)
        // group 2 is 111-never with unread blocks -> AC-confirmed
        assertEquals(NotReadAttribution.CONFIRMED_BY_AC, s.notReadAttribution)
        assertEquals(true, s.accessRestrictedByAc)
        assertEquals(5, d.notReadBlocks)
    }

    @Test
    fun test4KUnreadBlocksInOpenGroupsStayUnknown() {
        // Same trailer shape but unread blocks ONLY in groups 0/1 (open rows):
        // no confirmation possible -> UNKNOWN_CAUSE, not restricted.
        val m = Array(3) { ByteArray(4) }
        m[0][0]=0; m[1][0]=0; m[2][0]=0
        m[0][1]=0; m[1][1]=0; m[2][1]=0
        m[0][2]=1; m[1][2]=1; m[2][2]=1
        m[0][3]=0; m[1][3]=0; m[2][3]=1
        val acBytes = Common.acMatrixToACBytes(m)!!
        val acHex = Common.bytes2Hex(acBytes)
        val trailer = "A0A1A2A3A4A5" + acHex + "69" + "B0B1B2B3B4B5"
        val lines = mutableListOf("+Sector: 33")
        repeat(3) { lines.add(noData) }       // blocks 0..2 unread (group 0 open)
        repeat(12) { lines.add(zeroBlock) }   // blocks 3..14 read
        lines.add(trailer)
        val d = M1Semantics.analyze(lines.toTypedArray())!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        assertEquals(NotReadAttribution.UNKNOWN_CAUSE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
    }

    @Test
    fun test4KLargeSectorTrailerAcCoversBlocks3To15() {
        // Sector 36 (first large sector): 15 data blocks + trailer.
        // AC 787788: c1=1110 c2=0001 c3=0001 (verified) -> block3 c=011,
        // blocks 0..2 c=100. Data blocks 3..14 unread -> evidence-backed
        // restriction. keyBReadable@block3 (c=011) = false per MCT's
        // isKeyBReadable (computed, not guessed).
        val restrictiveTrailer = "A0A1A2A3A4A5" + "787788" + "69" + "B0B1B2B3B4B5"
        val blocks = mutableListOf<String>()
        blocks.add(zeroBlock); blocks.add(zeroBlock); blocks.add(zeroBlock)
        repeat(12) { blocks.add(noData) }   // blocks 3..14 unread
        blocks.add(restrictiveTrailer)
        val lines = mutableListOf("+Sector: 36")
        lines.addAll(blocks)
        val d = M1Semantics.analyze(lines.toTypedArray())!!
        val s = d.sectors[0]
        // 15 modeled data blocks
        assertEquals(15, s.blocks.size)
        // AC 787788 decoded (computed from acBytesToACMatrix bit layout):
        //   groups 0/1/2 rows c=(1,0,0) -> read A|B (open)
        //   group 3 (trailer)  c=(0,1,1) -> keyBReadable=false
        // Open rows everywhere + keyB unreadable does NOT let the AC bytes
        // explain block 3..14 failures with key A -> cause stays UNKNOWN.
        assertEquals(false, s.keyBReadable)
        assertEquals(NotReadAttribution.UNKNOWN_CAUSE, s.notReadAttribution)
        assertEquals(false, s.accessRestrictedByAc)
    }

    @Test
    fun test4KTrailerIndexUsesBlock3NotLast() {
        // For a 16-block sector the trailer AC verdict must be evaluated at
        // AC index 3, not at the raw last index (15).
        // FF0780 decoded: c1=0000 c2=0000 c3=0001 -> block3 has c=001 which
        // is keyB-readable per MCT's isKeyBReadable (verified by computation).
        val transport4K = "FFFFFFFFFFFF" + "FF0780" + "69" + "FFFFFFFFFFFF"
        val blocks = mutableListOf<String>()
        repeat(15) { blocks.add(zeroBlock) }
        blocks.add(transport4K)
        val lines = mutableListOf("+Sector: 33")
        lines.addAll(blocks)
        val d = M1Semantics.analyze(lines.toTypedArray())!!
        val s = d.sectors[0]
        assertTrue(s.acValid)
        // If the code wrongly used index 15 (out of matrix bounds semantics)
        // or index 0, the verdict would differ from the block-3 value (true).
        assertEquals(true, s.keyBReadable)
        assertEquals(false, s.accessRestrictedByAc!!)
    }

    // ---------------------------------------------------------- value blocks

    @Test
    fun testValueBlockParsing() {
        val vb = M1ValueBlock.parse(value100)
        assertNotNull(vb)
        assertEquals(100L, vb!!.value)
        assertEquals(0, vb.addr)
        val vb2 = M1ValueBlock.parse(valueMinus1AddrA)
        assertNotNull(vb2)
        assertEquals(-1L, vb2!!.value)
        assertEquals(0x0A, vb2.addr)
        // corrupted value triple -> not a value block
        assertNull(M1ValueBlock.parse("64000000" + "9BFFFFFF" + "64000001" + "00FF00FF"))
        // corrupted addr quadruple -> not a value block
        assertNull(M1ValueBlock.parse("64000000" + "9BFFFFFF" + "64000000" + "01FF00FF"))
    }

    @Test
    fun testValueBlocksCountedInSummary() {
        val d = M1Semantics.analyze(
            dump(
                listOf(zeroBlock, value100, value300, transportTrailer),
                listOf(valueMinus1AddrA, zeroBlock, zeroBlock, transportTrailer)
            )
        )!!
        assertEquals(3, d.valueBlocks)
    }

    // ---------------------------------------------------------- sanitizer

    @Test
    fun testSanitizeReportMasksKeysButKeepsStructure() {
        val raw = M1Diagnostics.formatReport(
            M1Diagnostics.analyzeDump(
                dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
            )!!
        )
        assertFalse(raw.contains("SAFE"))  // sanity: formatter has no surprises
        val clean = M1Sanitizer.sanitizeReport(raw, includeKeys = false)
        assertFalse(clean.contains("FFFFFFFFFFFF"))
        assertTrue(clean.contains("XXXXXXXXXXXX"))
        // structure survives
        assertTrue(clean.contains("keyA="))
        assertTrue(clean.contains("FF0780"))
        // opt-in keeps keys
        val withKeys = M1Sanitizer.sanitizeReport(raw, includeKeys = true)
        assertTrue(withKeys.contains("FFFFFFFFFFFF"))
    }

    @Test
    fun testSanitizeDumpMasksTrailersOnly() {
        val lines = arrayOf(
            "+Sector: 0",
            zeroBlock,
            "0102030405060708090A0B0C0D0E0F10",
            zeroBlock,
            transportTrailer
        )
        val clean = M1Sanitizer.sanitizeDump(lines)
        assertEquals("+Sector: 0", clean[0])
        assertEquals(zeroBlock, clean[1])
        assertEquals("0102030405060708090A0B0C0D0E0F10", clean[2])
        assertEquals(zeroBlock, clean[3])
        assertEquals("XXXXXXXXXXXXFF078069XXXXXXXXXXXX", clean[4])
        assertEquals(32, clean[4].length)
    }

    @Test
    fun testSanitizeDump4KAndMarkers() {
        val lines = arrayOf(
            "+Sector: 0",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer,   // idx 1..4
            "+Sector: 32",                                        // idx 5
            M1Semantics.NO_KEYS_MARKER,                           // idx 6
            zeroBlock, zeroBlock, zeroBlock, zeroBlock,           // idx 7..10
            zeroBlock, zeroBlock, zeroBlock, zeroBlock,           // idx 11..14
            zeroBlock, zeroBlock, zeroBlock, zeroBlock,           // idx 15..18
            zeroBlock, zeroBlock, zeroBlock, transportTrailer     // idx 19..22
        )
        val clean = M1Sanitizer.sanitizeDump(lines)
        // sector 0 trailer masked
        assertEquals("XXXXXXXXXXXXFF078069XXXXXXXXXXXX", clean[4])
        // marker line untouched
        assertEquals(M1Semantics.NO_KEYS_MARKER, clean[6])
        // sector 32 (4K, 16-block): header at 5, marker resets position,
        // blocks 7..21 are 15 data blocks, idx 22 = block #15 = trailer.
        assertEquals("XXXXXXXXXXXXFF078069XXXXXXXXXXXX", clean[22])
        // 1K sector 0 data blocks untouched
        assertEquals(zeroBlock, clean[1])
    }
}

class M1DifferTest {

    private val transportTrailer = "FFFFFFFFFFFF" + "FF0780" + "69" + "FFFFFFFFFFFF"
    private val restrictiveTrailer = "A0A1A2A3A4A5" + "08778F" + "69" + "B0B1B2B3B4B5"
    private val zeroBlock = "00000000000000000000000000000000"
    private val onesBlock = "11111111111111111111111111111111"
    private val value100 = "64000000" + "9BFFFFFF" + "64000000" + "00FF00FF"
    private val value300 = "2C010000" + "D3FEFFFF" + "2C010000" + "00FF00FF"

    private fun dump(vararg sectorLines: List<String>): Array<String> {
        val out = mutableListOf<String>()
        for ((idx, blocks) in sectorLines.withIndex()) {
            out.add("+Sector: $idx")
            out.addAll(blocks)
        }
        return out.toTypedArray()
    }

    @Test
    fun testIdenticalDumpsAllSame() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer))
        )!!
        // 3 data blocks compared per 4-block sector; trailer is compared
        // separately (trailerStatus), not counted in sameBlocks.
        assertEquals(3, d.sameBlocks)
        assertEquals(0, d.changedBlocks)
        assertEquals(0, d.unknownBlocks)
        assertEquals(0, d.changedAcSectors)
    }

    @Test
    fun testChangedDataBlock() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, onesBlock, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        )!!
        assertEquals(1, d.changedBlocks)
        assertEquals(2, d.sameBlocks)
        val bd = d.sectors[0].blocks[1]
        assertEquals(DiffStatus.CHANGED, bd.status)
        assertEquals(onesBlock, bd.oldHex)
        assertEquals(zeroBlock, bd.newHex)
        assertNull(bd.valueChange)
    }

    @Test
    fun testValueBlockNumericChange() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, value300, zeroBlock, transportTrailer))
        )!!
        assertEquals(1, d.changedBlocks)
        assertEquals(1, d.changedValueBlocks)
        val vc = d.sectors[0].blocks[1].valueChange
        assertNotNull(vc)
        assertEquals(100L, vc!!.oldValue)
        assertEquals(300L, vc.newValue)
    }

    @Test
    fun testValueTypeChangeIsFlaggedNotNumbered() {
        // old = value block 100, new = plain data (invalid value triple)
        val plain = "64000000" + "9BFFFFFF" + "64000001" + "00FF00FF"
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, plain, zeroBlock, transportTrailer))
        )!!
        assertEquals(1, d.changedBlocks)
        assertEquals(0, d.changedValueBlocks)
        assertTrue(d.sectors[0].blocks[1].valueTypeChanged)
    }

    @Test
    fun testUnknownWhenOneSideUnread() {
        val noData = MCReader.NO_DATA
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, noData, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, onesBlock, zeroBlock, transportTrailer))
        )!!
        assertEquals(DiffStatus.UNKNOWN, d.sectors[0].blocks[1].status)
        assertEquals(1, d.unknownBlocks)
        assertEquals(0, d.changedBlocks)
    }

    @Test
    fun testUnknownWhenOneSideNoKeySector() {
        val d = M1Differ.diff(
            arrayOf("+Sector: 0", M1Semantics.NO_KEYS_MARKER),
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        )!!
        // no-key side has no blocks to compare -> all UNKNOWN, never CHANGED
        assertEquals(3, d.unknownBlocks)
        assertEquals(0, d.changedBlocks)
    }

    @Test
    fun testAcChangeDetected() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, restrictiveTrailer))
        )!!
        assertEquals(1, d.changedAcSectors)
        assertEquals("FF0780", d.sectors[0].oldAc)
        assertEquals("08778F", d.sectors[0].newAc)
        // data blocks all SAME (zero blocks)
        assertEquals(3, d.sameBlocks)
    }

    @Test
    fun testOneSidedSector() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer)),
            dump(
                listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer),
                listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer)
            )
        )!!
        assertEquals(1, d.oneSidedSectors)
        assertEquals(DiffStatus.ONE_SIDED, d.sectors[1].trailerStatus)
    }

    @Test
    fun testDiffReportHasNoKeyMaterial() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, zeroBlock, zeroBlock, transportTrailer))
        )!!
        val report = M1Differ.formatDiffReport(d)
        assertFalse(report.contains("FFFFFFFFFFFF"))
        assertTrue(report.contains("CHANGED"))
    }

    @Test
    fun testDiffReportValueChangeShown() {
        val d = M1Differ.diff(
            dump(listOf(zeroBlock, value100, zeroBlock, transportTrailer)),
            dump(listOf(zeroBlock, value300, zeroBlock, transportTrailer))
        )!!
        val report = M1Differ.formatDiffReport(d)
        assertTrue(report.contains("value: 100@0 -> 300@0"))
    }
}
