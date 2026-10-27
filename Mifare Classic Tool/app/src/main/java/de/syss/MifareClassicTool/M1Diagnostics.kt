/*
 * P18-M1: Read-only MIFARE Classic diagnostics.
 *
 * Reuses MCT's existing primitives (Common.isValueBlock,
 * Common.acBytesToACMatrix, Common.isKeyBReadable, MCReader.blockToSector)
 * instead of duplicating data structures. Produces a structured, shareable
 * diagnostic report from a raw dump (as produced by ReadTag / key map runs)
 * WITHOUT touching the card: no authentication, no transceive, no writes.
 *
 * Design rules (P18-M1 constraints):
 * - Auth failure != "encrypted". A sector with no known key is UNKNOWN, not
 *   encrypted. isEncrypted-like flags are only derived from decoded access
 *   conditions of a READABLE sector trailer, never from failed auth alone.
 * - No card type inference from UID or city names. Tag type display stays a
 *   guess (isTagTypeGuessed) exactly like TagInfoTool.
 */

package de.syss.MifareClassicTool

/**
 * Result of analyzing one sector's trailer (block 3 / 15) bytes.
 */
data class SectorDiagnostics(
    val sectorIndex: Int,
    /** True when the trailer block was readable (not MCReader.NO_DATA). */
    val trailerReadable: Boolean,
    /** Key A as stored in the dump (may be NO_KEY placeholder). */
    val keyA: String,
    /** Key B as stored in the dump (may be NO_KEY placeholder). */
    val keyB: String,
    /** Access bytes raw (6 hex chars) or null if unreadable/invalid. */
    val accessBytes: String?,
    /** Resolved C1/C2/C3 per block, or null if AC bytes failed inversion check. */
    val acMatrix: Array<ByteArray>?,
    /** GPB (general purpose byte, byte 9 of trailer) hex. */
    val gpb: String?,
    /** Per data-block permissions decoded from the AC matrix (null if unknown). */
    val dataBlockPermissions: List<String>?,
    /** True only when AC matrix decoded AND key B is not readable (C1==0 pattern). */
    val keyBReadable: Boolean?,
    /** Value blocks detected among this sector's data blocks (block indices). */
    val valueBlocks: List<Int>
)

/**
 * Whole-tag read-only diagnosis assembled from a raw dump.
 */
data class M1Diagnosis(
    val sectorCount: Int,
    val sectors: List<SectorDiagnostics>,
    /** Sectors where at least one block is readable (data known). */
    val readableSectors: Int,
    /** Sectors whose trailer could not be read (no known key): NOT "encrypted". */
    val unknownSectors: Int,
    /** Sectors with an invalid AC byte inversion pattern (rare, worth flagging). */
    val invalidAcSectors: Int,
    /** Total value blocks found across readable sectors. */
    val valueBlockCount: Int,
    /** Sectors that look like standard transport config (AC=FF0780, GPB=0x69). */
    val defaultTransportSectors: Int
)

/**
 * Static analyzer for MIFARE Classic dumps. All methods are pure functions of
 * the dump content - zero NFC access, safe for unit tests.
 */
object M1Diagnostics {

    /** Standard MIFARE Classic 1K transport configuration access bytes. */
    const val AC_TRANSPORT_1K = "FF0780"
    /** Standard transport GPB ( MAD availability + read/write B allowed). */
    const val GPB_TRANSPORT_MAD = "69"
    /** MIFARE Application Directory AID in block 1 of sector 0. */
    const val MAD_AID = "03EC" // MAD v1: Info byte + CRC in first 4 bytes of block1

    /**
     * Analyze a raw dump as produced by ReadTag (MCReader.readAsMuchAsPossible
     * -> DumpEditor format): "+Sector: N" headers followed by 4 (or 16) hex
     * block lines of 32 chars each. NO_DATA placeholders are tolerated.
     *
     * @param dumpLines raw dump lines, may contain NO_DATA ("*"-marked) blocks
     * @return full diagnosis, or null if the dump is structurally invalid
     */
    fun analyzeDump(dumpLines: Array<String>?): M1Diagnosis? {
        if (dumpLines == null || dumpLines.isEmpty()) return null

        val sectors = mutableMapOf<Int, MutableList<String>>()
        var current = -1
        var is16Block = false
        for (line in dumpLines) {
            if (line.matches(Regex("^\\+Sector: [0-9]{1,2}$"))) {
                current = line.substringAfter(": ").trim().toInt()
                // 4K: sectors 32..39 have 16 blocks
                is16Block = current >= 32
                sectors[current] = mutableListOf()
            } else if (current >= 0 && line.isNotBlank()) {
                val l = line.trim()
                // tolerate trailing "*" markers produced by dump editors
                val hex = if (l.endsWith("*")) l.dropLast(1).trim() else l
                sectors[current]?.add(hex)
            }
        }
        if (sectors.isEmpty()) return null

        val sectorDiags = mutableListOf<SectorDiagnostics>()
        var invalidAc = 0
        var valueBlocks = 0
        var defaultTransport = 0

        for ((idx, blocks) in sectors.toSortedMap()) {
            val d = analyzeSector(idx, blocks)
            sectorDiags.add(d)
            if (d.trailerReadable) {
                if (d.acMatrix == null) invalidAc++
                if (d.accessBytes == AC_TRANSPORT_1K && d.gpb == GPB_TRANSPORT_MAD) {
                    defaultTransport++
                }
            }
            valueBlocks += d.valueBlocks.size
        }

        val readable = sectorDiags.count { it.trailerReadable }
        val unknown = sectorDiags.size - readable
        return M1Diagnosis(
            sectorCount = sectors.size,
            sectors = sectorDiags,
            readableSectors = readable,
            unknownSectors = unknown,
            invalidAcSectors = invalidAc,
            valueBlockCount = valueBlocks,
            defaultTransportSectors = defaultTransport
        )
    }

    /**
     * Analyze one sector given its block lines (last line = trailer).
     */
    fun analyzeSector(sectorIndex: Int, blocks: List<String>): SectorDiagnostics {
        val trailer = blocks.lastOrNull() ?: ""
        val trailerReadable = trailer.isNotEmpty() &&
                !trailer.equals(MCReader.NO_DATA, ignoreCase = true)

        var keyA = MCReader.NO_KEY
        var keyB = MCReader.NO_KEY
        var accessBytes: String? = null
        var gpb: String? = null
        var acMatrix: Array<ByteArray>? = null
        var keyBReadable: Boolean? = null
        var perms: List<String>? = null

        if (trailerReadable && trailer.length >= 32) {
            keyA = trailer.substring(0, 12)
            accessBytes = trailer.substring(12, 18)
            gpb = trailer.substring(18, 20)
            keyB = trailer.substring(20, 32)

            val ac = Common.acBytesToACMatrix(Common.hex2Bytes(accessBytes))
            acMatrix = ac
            if (ac != null) {
                // MCT's AC matrix is fixed 3x4 (4-block sectors). For 16-block
                // sectors (4K, sector index >= 32) the MF1S50 spec applies the
                // access bits of "block 3" to all blocks 3..15.
                val lastIdx = blocks.size - 1
                val trailerAcIdx = if (lastIdx > 3) 3 else lastIdx
                keyBReadable = Common.isKeyBReadable(ac[0][trailerAcIdx], ac[1][trailerAcIdx], ac[2][trailerAcIdx])
                perms = (0 until lastIdx).map { b ->
                    val acIdx = if (b > 3) 3 else b
                    describeDataBlockPermissions(ac[0][acIdx], ac[1][acIdx], ac[2][acIdx])
                }
            }
        }

        // Value blocks among data blocks (only detectable when block readable)
        val valueBlockIdx = (0 until blocks.size - 1).filter { b ->
            val line = blocks.getOrNull(b)
            line != null && !line.equals(MCReader.NO_DATA, ignoreCase = true) &&
                    Common.isValueBlock(line)
        }

        return SectorDiagnostics(
            sectorIndex = sectorIndex,
            trailerReadable = trailerReadable,
            keyA = keyA,
            keyB = keyB,
            accessBytes = accessBytes,
            acMatrix = acMatrix,
            gpb = gpb,
            dataBlockPermissions = perms,
            keyBReadable = keyBReadable,
            valueBlocks = valueBlockIdx
        )
    }

    /**
     * Human-readable permission summary for a DATA block (not the trailer),
     * from resolved C1/C2/C3. Follows NXP MF1S50 datasheet Table 8.
     */
    fun describeDataBlockPermissions(c1: Byte, c2: Byte, c3: Byte): String {
        val c1i = c1.toInt()
        val c2i = c2.toInt()
        val c3i = c3.toInt()
        return when (Triple(c1i, c2i, c3i)) {
            Triple(0, 0, 0) -> "R:AB W:AB D:AB I:AB (transport)"
            Triple(0, 1, 0) -> "R:AB W:- D:- I:AB (read/write A|B, dec only AB)"
            Triple(1, 0, 0) -> "R:AB W:- D:- I:- (read-only)"
            Triple(1, 1, 0) -> "R:A W:B D:AB I:AB (value block, key B restricted)"
            Triple(1, 0, 1) -> "R:A W:- D:- I:- (read-only key A)"
            Triple(0, 0, 1) -> "R:AB W:B D:- I:- (write B, dec B)"
            Triple(1, 1, 1) -> "R:AB W:B D:- I:- (never transport value)"
            Triple(0, 1, 1) -> "R:AB W:- D:- I:- (read-only AB)"
            Triple(1, 0, 0) -> "R:AB W:- D:- I:- (read-only)" // never hit, kept for exhaustiveness
            else -> "C1C2C3=${c1i}${c2i}${c3i} (see datasheet)"
        }
    }

    /**
     * Produce a compact shareable text report (no card data leaves the user's
     * device unless they share it).
     */
    fun formatReport(d: M1Diagnosis): String {
        val sb = StringBuilder()
        sb.appendLine("=== MCT P18-M1 Read-Only Diagnosis ===")
        sb.appendLine("Sectors: ${d.sectorCount}  | readable: ${d.readableSectors}  | unknown(no key): ${d.unknownSectors}")
        sb.appendLine("Invalid AC pattern sectors: ${d.invalidAcSectors}  | value blocks: ${d.valueBlockCount}  | std transport: ${d.defaultTransportSectors}")
        sb.appendLine()
        for (s in d.sectors) {
            val ac = s.accessBytes ?: "------"
            val state = when {
                !s.trailerReadable -> "UNKNOWN (no key authenticated - not necessarily encrypted)"
                s.acMatrix == null -> "TRAILER READ but AC bytes INVALID"
                else -> {
                    val perms = s.dataBlockPermissions?.joinToString("; ") ?: ""
                    "keyBReadable=${s.keyBReadable}  $perms"
                }
            }
            sb.appendLine(String.format(
                "S%02d  AC=%s GPB=%-2s keyA=%s keyB=%s  %s",
                s.sectorIndex, ac, s.gpb ?: "--",
                if (s.trailerReadable) s.keyA else MCReader.NO_KEY,
                if (s.trailerReadable) s.keyB else MCReader.NO_KEY,
                state
            ))
            if (s.valueBlocks.isNotEmpty()) {
                sb.appendLine("     value blocks: ${s.valueBlocks.joinToString(",")}")
            }
        }
        return sb.toString()
    }
}
