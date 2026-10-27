/*
 * P18-M1.1: Semantic upgrade of M1 dump analysis.
 *
 * Extends M1Diagnostics (P18-M1) with an explicit READ-STATUS SEMANTICS
 * layer. Core principle (M1.1 goal constraint #4): a deterministic conclusion
 * is only allowed when the dump itself carries the evidence. Everything else
 * stays UNKNOWN.
 *
 *   READ           - block bytes present in the dump (evidence: hex line)
 *   BLOCK_NOT_READ - block line is MCReader.NO_DATA (the reader attempted
 *                    this block but could not read it; typical cause: access
 *                    conditions forbid reading with the known keys)
 *   SECTOR_NO_KEY  - whole sector absent / "*No keys found or dead sector"
 *                    line (no key authenticated for this sector; the sector
 *                    MAY be readable with an unknown key - we do not know)
 *
 * A sector whose trailer IS readable but whose data blocks are NOT is a real,
 * evidence-backed access-restriction signal (the AC bytes usually explain
 * why). A sector we never authenticated carries NO such evidence and stays
 * UNKNOWN - auth failure != encrypted.
 */

package de.syss.MifareClassicTool

/**
 * Evidence-based read status of a single block inside a dump.
 */
enum class BlockReadStatus {
    /** Hex bytes are present in the dump. */
    READ,

    /** NO_DATA placeholder line - this specific block could not be read. */
    BLOCK_NOT_READ,

    /** Whole sector absent / "*No keys found or dead sector" - no evidence at all. */
    SECTOR_NO_KEY
}

/**
 * P18-M1.2 (final): evidence-based attribution of WHY data blocks could not
 * be read.
 *
 * Authentication on MIFARE Classic is per SECTOR: one successful auth grants
 * access to every block whose access-condition row allows reading with the
 * authenticated key. A NO_DATA block therefore has a cause, and the AC bytes
 * can sometimes PROVE it - but only for one configuration:
 *
 *   - AC row 111 ("read: never"): NO key can ever read the block. A NO_DATA
 *     block under this row is fully explained by the AC bytes. CONFIRMED.
 *
 *   - AC rows 011/101 ("read: key B only"): whether the reader COULD have
 *     read the block depends on whether it held key B - and the dump cannot
 *     show that. Key B being unreadable from the trailer does NOT prove the
 *     reader lacked it (a reader may hold key B in its key file and
 *     authenticate with it successfully; that is exactly how MCT itself
 *     reads B-only sectors). Conversely, key B being READABLE from the
 *     trailer means that (read-out) key B cannot be used for authentication
 *     on standard MIFARE Classic cards (NXP MF1S50/MF1S70 datasheet: once
 *     key B is read from the trailer, authentication attempts with it are
 *     rejected), which again does not tell us what the reader held.
 *     -> UNKNOWN_CAUSE in both cases; no guessing.
 *
 *   - Rows 000/010/100/110/001 ("read: key A|B"): a known key A alone would
 *     have been allowed to read the block, so the AC bytes do NOT explain
 *     the failure. The cause is something the dump cannot show (transient
 *     error, halt, timing). UNKNOWN_CAUSE - never claim "restricted".
 */
enum class NotReadAttribution {
    /** All data blocks were read - there is no failure to attribute. */
    NONE,

    /**
     * The AC bytes prove at least one unread block is unreadable with ANY
     * key (AC row 111). Currently only this single configuration qualifies.
     */
    CONFIRMED_BY_AC,

    /**
     * Blocks are unread but the dump carries no proof of the cause: the AC
     * row would allow reading with key A|B, or with a key B the reader may
     * or may not have held.
     */
    UNKNOWN_CAUSE
}

/** One data block with its semantic status and (if parseable) value-block payload. */
data class M1BlockV2(
    val blockIndex: Int,
    val status: BlockReadStatus,
    /** 32-char hex when status == READ, else null. */
    val hex: String?,
    /** Decoded value-block info when the block is READ and is a valid value block. */
    val value: M1ValueBlock?
)

/**
 * Decoded MIFARE value block (MF1S50 datasheet section 8.3):
 * value stored 3x (LE, inverted, LE) + addr stored 4x (addr, ~addr, addr, ~addr).
 */
data class M1ValueBlock(
    /** Signed 32-bit value as defined by the datasheet. */
    val value: Long,
    /** 1-byte address. */
    val addr: Int
) {
    companion object {
        /**
         * Parse a 16-byte value block from 32 hex chars.
         * Returns null when any consistency check fails (triplicated value or
         * inverted address fields disagree) - such blocks are reported as
         * plain data, never as value blocks.
         */
        fun parse(hex: String): M1ValueBlock? {
            if (hex.length != 32) return null
            val b = Common.hex2Bytes(hex) ?: return null
            fun u(i: Int): Long = (b[i].toLong() and 0xFF)
            val v0 = u(0) or (u(1) shl 8) or (u(2) shl 16) or (u(3) shl 24)
            val v1 = u(4) or (u(5) shl 8) or (u(6) shl 16) or (u(7) shl 24)
            val v2 = u(8) or (u(9) shl 8) or (u(10) shl 16) or (u(11) shl 24)
            if (v0 != v2) return null
            if ((v0 xor v1) != 0xFFFFFFFFL) return null
            val addr = b[12].toInt() and 0xFF
            val addrInv = b[13].toInt() and 0xFF
            val addr2 = b[14].toInt() and 0xFF
            val addrInv2 = b[15].toInt() and 0xFF
            if (addr != (addrInv.inv() and 0xFF)) return null
            if (addr != addr2 || addrInv != addrInv2) return null
            val signed = if (v0 >= 0x80000000L) v0 - 0x100000000L else v0
            return M1ValueBlock(value = signed, addr = addr)
        }
    }
}

/**
 * Semantic v2 view of one sector: per-block statuses, trailer state and the
 * evidence-based flags required by M1.1 (no guessing).
 */
data class M1SectorV2(
    val sectorIndex: Int,
    val blocks: List<M1BlockV2>,
    /** Trailer block read status. */
    val trailerStatus: BlockReadStatus,
    /** Access bytes hex when trailer READ and structurally parseable. */
    val accessBytes: String?,
    /** True only when AC matrix decoded successfully. */
    val acValid: Boolean,
    /**
     * Whether key B is readable from the sector trailer per the AC bytes
     * (verdict from [Common.isKeyBReadable]); null when no AC evidence.
     *
     * NXP MF1S50/MF1S70 caveat (standard MIFARE Classic cards): a key B that
     * IS readable from the trailer cannot be used for authentication (the
     * card rejects auth with a read-out key B), while a key B that is NOT
     * readable may still be held by the reader and authenticate fine. So
     * this flag describes CARD STORAGE, not reader knowledge - do not use it
     * to infer whether the reader could read B-only blocks.
     */
    val keyBReadable: Boolean?,
    /**
     * P18-M1.2 semantic projection of [notReadAttribution]:
     * true  only when the AC bytes CONFIRM the unread blocks are unreadable
     *       with any key the reader could have had;
     * false when all blocks are readable OR unread blocks have UNKNOWN cause;
     * null  when there is no AC evidence (trailer unread / AC invalid) or no
     *       failure at all (all read -> false, kept for "no restriction").
     */
    val accessRestrictedByAc: Boolean?,
    /**
     * P18-M1.2: full attribution verdict (see [NotReadAttribution]).
     * null when no AC evidence exists (trailer unread or AC invalid).
     */
    val notReadAttribution: NotReadAttribution?,
    /** Sector carried "*No keys found or dead sector" or was entirely absent. */
    val noKeyAuthenticated: Boolean,
    /** Value blocks among READ data blocks as (blockIndex, value). */
    val valueBlocks: List<Pair<Int, M1ValueBlock>>
)

/**
 * Full v2 diagnosis.
 */
data class M1DiagnosisV2(
    val sectors: List<M1SectorV2>,
    val totalBlocks: Int,
    val readBlocks: Int,
    val notReadBlocks: Int,
    val noKeySectors: Int,
    val accessRestrictedSectors: Int,
    val invalidAcSectors: Int,
    val valueBlocks: Int
)

/** Mutable accumulator used while parsing one raw sector. */
private class RawSectorAcc(val index: Int) {
    val lines = mutableListOf<String?>()
    var noKey: Boolean = false
}

object M1Semantics {

    /** Marker line produced by ReadTag.createTagDump for fully unread sectors. */
    const val NO_KEYS_MARKER = "*No keys found or dead sector"

    /**
     * NXP MF1S70 datasheet: 16-block sectors (4K, sector index >= 32) map
     * their four AC groups onto block ranges:
     *   group 0 -> blocks 0..4, group 1 -> blocks 5..9,
     *   group 2 -> blocks 10..14, group 3 -> block 15 (trailer).
     * For 4-block sectors the block index IS the AC group index.
     */
    fun acGroupIndex(sectorIndex: Int, blockIndex: Int): Int {
        if (sectorIndex < 32) {
            return blockIndex.coerceIn(0, 3)
        }
        return when (blockIndex) {
            in 0..4 -> 0
            in 5..9 -> 1
            in 10..14 -> 2
            else -> 3
        }
    }

    /** Data-block "read" permission from an AC matrix row (NXP datasheet). */
    private fun dataBlockReadPermission(c1: Byte, c2: Byte, c3: Byte): DataReadPermission {
        val c = Triple(c1.toInt(), c2.toInt(), c3.toInt())
        return when (c) {
            Triple(1, 1, 1) -> DataReadPermission.NEVER
            Triple(0, 1, 1), Triple(1, 0, 1) -> DataReadPermission.KEY_B_ONLY
            else -> DataReadPermission.KEY_A_OR_B // 000/010/100/110/001
        }
    }

    private enum class DataReadPermission { KEY_A_OR_B, KEY_B_ONLY, NEVER }

    /**
     * Build the v2 semantic diagnosis from raw dump lines.
     * Tolerates: "*No keys found or dead sector" whole-sector markers,
     * block-level NO_DATA lines and trailing "*" suffixes (DumpEditor style).
     * Returns null for structurally invalid input (no sectors at all).
     */
    fun analyze(dumpLines: Array<String>?): M1DiagnosisV2? {
        if (dumpLines == null || dumpLines.isEmpty()) return null

        // --- parse into per-sector raw line lists --------------------------
        val rawSectors = mutableListOf<RawSectorAcc>()
        var current: RawSectorAcc? = null
        for (line in dumpLines) {
            val l = line.trim()
            if (l.matches(Regex("^\\+Sector: [0-9]{1,2}$"))) {
                current = RawSectorAcc(l.substringAfter(": ").toInt())
                rawSectors.add(current)
            } else if (current != null && l.isNotEmpty()) {
                if (l.startsWith("*") &&
                    !l.matches(Regex("^\\*[0-9A-Fa-f-]{32}\\*?$"))
                ) {
                    // "*No keys found or dead sector" (ReadTag) -> whole sector unknown
                    current.lines.add(null)
                    current.noKey = true
                } else {
                    val hex = if (l.endsWith("*")) l.dropLast(1).trim() else l
                    current.lines.add(hex)
                }
            }
        }
        if (rawSectors.isEmpty()) return null

        // --- semantic lift --------------------------------------------------
        val sectorsV2 = mutableListOf<M1SectorV2>()
        var total = 0
        var read = 0
        var notRead = 0
        var noKeySectors = 0
        var restricted = 0
        var invalidAc = 0
        var vblocks = 0

        for (raw in rawSectors) {
            val blocksV2 = mutableListOf<M1BlockV2>()
            val valueList = mutableListOf<Pair<Int, M1ValueBlock>>()

            val nData: Int
            if (raw.noKey) {
                // No evidence for any block. Model the standard block count
                // (3 data blocks, or 15 in 16-block sectors) as SECTOR_NO_KEY.
                // NOTE: these modeled blocks are NOT counted in totalBlocks -
                // the card never reported them (no evidence exists).
                nData = if (raw.index >= 32) 15 else 3
            } else {
                nData = raw.lines.size - 1
            }

            for (b in 0 until nData) {
                val line: String? = if (raw.noKey) null else raw.lines.getOrNull(b)
                val st = when {
                    raw.noKey -> BlockReadStatus.SECTOR_NO_KEY
                    line == null || line.equals(MCReader.NO_DATA, true) ->
                        BlockReadStatus.BLOCK_NOT_READ
                    else -> BlockReadStatus.READ
                }
                val hex = if (st == BlockReadStatus.READ) line else null
                val vb = if (st == BlockReadStatus.READ && hex != null &&
                    Common.isValueBlock(hex)
                ) M1ValueBlock.parse(hex) else null
                if (vb != null) valueList.add(b to vb)
                blocksV2.add(M1BlockV2(b, st, hex, vb))
                // Modeled SECTOR_NO_KEY blocks carry NO evidence (the sector
                // was never read): they are excluded from all counters.
                if (st != BlockReadStatus.SECTOR_NO_KEY) {
                    total++
                    when (st) {
                        BlockReadStatus.READ -> read++
                        BlockReadStatus.BLOCK_NOT_READ -> notRead++
                        else -> {}
                    }
                }
            }

            // Trailer (last line) when the sector was actually read.
            var trailerStatus = BlockReadStatus.SECTOR_NO_KEY
            var accessBytes: String? = null
            var acValid = false
            var keyBReadable: Boolean? = null
            var restrictedByAc: Boolean? = null
            var attribution: NotReadAttribution? = null
            if (raw.noKey) {
                noKeySectors++
            } else {
                val trailerLine = raw.lines.lastOrNull()
                trailerStatus = when {
                    trailerLine == null || trailerLine.equals(MCReader.NO_DATA, true) ->
                        BlockReadStatus.BLOCK_NOT_READ
                    else -> BlockReadStatus.READ
                }
                if (trailerStatus == BlockReadStatus.READ) {
                    total++
                    read++
                } else if (trailerStatus == BlockReadStatus.BLOCK_NOT_READ) {
                    total++
                    notRead++
                }
                if (trailerStatus == BlockReadStatus.READ && trailerLine!!.length >= 32) {
                    accessBytes = trailerLine.substring(12, 18)
                    val ac = Common.acBytesToACMatrix(Common.hex2Bytes(accessBytes))
                    acValid = ac != null
                    if (ac != null) {
                        // MCT's matrix is fixed 3x4. For 16-block sectors the
                        // access bits of "block 3" apply to all blocks 3..15.
                        val trailerAcIdx = if (raw.lines.size - 1 > 3) 3 else raw.lines.size - 1
                        keyBReadable = Common.isKeyBReadable(
                            ac[0][trailerAcIdx], ac[1][trailerAcIdx], ac[2][trailerAcIdx]
                        )
                    } else {
                        invalidAc++
                    }

                    // P18-M1.2 (final): attribute the unread data blocks using
                    // the AC rows of THEIR AC GROUP (4K: 0..4/5..9/10..14/
                    // trailer). Only the never-row (111) PROVES the failure -
                    // B-only rows stay UNKNOWN: key B unreadable from the
                    // trailer does not prove the reader lacked it (it may
                    // authenticate with a pre-held key B), and key B readable
                    // would invalidate that key for authentication anyway.
                    val unread = blocksV2.filter {
                        it.status == BlockReadStatus.BLOCK_NOT_READ
                    }
                    attribution = when {
                        unread.isEmpty() -> NotReadAttribution.NONE
                        !acValid -> null // no AC evidence: no verdict at all
                        else -> {
                            val confirmed = unread.any { blk ->
                                val g = acGroupIndex(raw.index, blk.blockIndex)
                                dataBlockReadPermission(
                                    ac!![0][g], ac[1][g], ac[2][g]
                                ) == DataReadPermission.NEVER
                            }
                            if (confirmed) NotReadAttribution.CONFIRMED_BY_AC
                            else NotReadAttribution.UNKNOWN_CAUSE
                        }
                    }
                    // Semantic projection: "restricted by AC" is only claimed
                    // when the AC bytes PROVE the failure - not merely when a
                    // failure coexists with any AC value.
                    restrictedByAc = attribution == NotReadAttribution.CONFIRMED_BY_AC
                    if (restrictedByAc == true) restricted++
                }
            }

            vblocks += valueList.size
            sectorsV2.add(
                M1SectorV2(
                    sectorIndex = raw.index,
                    blocks = blocksV2,
                    trailerStatus = trailerStatus,
                    accessBytes = accessBytes,
                    acValid = acValid,
                    keyBReadable = keyBReadable,
                    accessRestrictedByAc = restrictedByAc,
                    notReadAttribution = attribution,
                    noKeyAuthenticated = raw.noKey,
                    valueBlocks = valueList
                )
            )
        }

        return M1DiagnosisV2(
            sectors = sectorsV2,
            totalBlocks = total,
            readBlocks = read,
            notReadBlocks = notRead,
            noKeySectors = noKeySectors,
            accessRestrictedSectors = restricted,
            invalidAcSectors = invalidAc,
            valueBlocks = vblocks
        )
    }

    /**
     * Evidence-first v2 report. Key material is ALWAYS masked here; use
     * M1Sanitizer.sanitizeReport(..., includeKeys = true) only when the user
     * explicitly opted in for a local export.
     */
    fun formatReportV2(d: M1DiagnosisV2): String {
        val sb = StringBuilder()
        sb.appendLine("=== MCT P18-M1.2 Read-Only Diagnosis (semantic) ===")
        sb.appendLine("Blocks: ${d.readBlocks} read | ${d.notReadBlocks} NOT read | ${d.totalBlocks} total")
        sb.appendLine("Sectors: ${d.sectors.size} | no-key (UNKNOWN): ${d.noKeySectors} | AC-confirmed unread: ${d.accessRestrictedSectors} | invalid AC: ${d.invalidAcSectors}")
        sb.appendLine("Value blocks: ${d.valueBlocks}")
        sb.appendLine()
        sb.appendLine("Legend: UNKNOWN means no evidence - it is NOT a protection verdict.")
        sb.appendLine()
        for (s in d.sectors) {
            when {
                s.noKeyAuthenticated -> {
                    sb.appendLine("S%02d  UNKNOWN  (no key authenticated - sector unreadable with known keys)".format(s.sectorIndex))
                }
                s.trailerStatus == BlockReadStatus.BLOCK_NOT_READ -> {
                    sb.appendLine("S%02d  PARTIAL  (trailer not readable; data blocks: %d read / %d not read)".format(
                        s.sectorIndex,
                        s.blocks.count { it.status == BlockReadStatus.READ },
                        s.blocks.count { it.status == BlockReadStatus.BLOCK_NOT_READ }
                    ))
                }
                else -> {
                    val ac = s.accessBytes ?: "------"
                    val verdict = when {
                        !s.acValid -> "TRAILER READ, AC BYTES INVALID"
                        s.notReadAttribution == NotReadAttribution.CONFIRMED_BY_AC ->
                            "ACCESS-RESTRICTED (AC row 111: unread blocks are readable by NO key)"
                        s.notReadAttribution == NotReadAttribution.UNKNOWN_CAUSE ->
                            "NOT READ - cause UNKNOWN (AC rows would allow reading with key A|B, or with a key B the reader may have held)"
                        else -> "OK"
                    }
                    sb.appendLine("S%02d  AC=%s  keyBReadable=%s  %s".format(
                        s.sectorIndex, ac,
                        s.keyBReadable?.toString() ?: "?",
                        verdict
                    ))
                }
            }
            if (s.valueBlocks.isNotEmpty()) {
                sb.appendLine("     value blocks: " + s.valueBlocks.joinToString(", ") { (b, v) ->
                    "B%d=%d@%d".format(b, v.value, v.addr)
                })
            }
        }
        return sb.toString()
    }
}
