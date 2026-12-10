/*
 * P18-M1.1: M1 semantic diff between two dumps.
 *
 * Compares two dumps sector-by-sector and block-by-block with a strict
 * three-way outcome per field (goal constraint #3):
 *
 *   CHANGED / SAME  - both sides have evidence and the bytes differ / match
 *   UNKNOWN_DIFF    - at least one side lacks evidence (not read / no key /
 *                     whole sector missing) -> "cannot compare", NOT "changed"
 *
 * Compared fields: raw data bytes, access conditions (semantic: decoded AC
 * matrix), and value-block payloads (numeric comparison of VALID value
 * blocks; a block that is a value block on one side but plain data on the
 * other is reported as a semantic type change).
 *
 * The diff is a pure function of the two dumps. It NEVER infers card writes
 * from dump differences alone: a dump is a snapshot, and a CHANGED result
 * means "the two snapshots differ", not "the card was written between them"
 * (the reads may have had different key material, different coverage, or the
 * dumps may come from different cards entirely).
 */

package de.syss.MifareClassicTool

/** Comparison outcome for one compared field. */
enum class DiffStatus {
    /** Both sides readable and identical. */
    SAME,

    /** Both sides readable and different. */
    CHANGED,

    /** At least one side has no data evidence - cannot compare. */
    UNKNOWN,

    /** Field exists on one side only (e.g. sector missing from one dump). */
    ONE_SIDED
}

/** Result of comparing one data block. */
data class M1BlockDiff(
    val sectorIndex: Int,
    val blockIndex: Int,
    val status: DiffStatus,
    /** Hex of old side when readable. */
    val oldHex: String?,
    /** Hex of new side when readable. */
    val newHex: String?,
    /** Value comparison when both sides are valid value blocks and hex differs. */
    val valueChange: M1ValueChange?,
    /** True when value-block type changed on one side (value <-> plain data). */
    val valueTypeChanged: Boolean
)

/** Numeric value-block change. */
data class M1ValueChange(
    val oldValue: Long,
    val newValue: Long,
    val oldAddr: Int,
    val newAddr: Int
)

/** Result of comparing one sector. */
data class M1SectorDiff(
    val sectorIndex: Int,
    /** Trailer comparison: AC bytes + keyBReadable verdict. */
    val trailerStatus: DiffStatus,
    val oldAc: String?,
    val newAc: String?,
    /** AC verdict flipped (e.g. keyBReadable true -> false). Null when not comparable. */
    val acVerdictChanged: Boolean?,
    val blocks: List<M1BlockDiff>
)

/** Full diff result. */
data class M1Diff(
    val sectors: List<M1SectorDiff>,
    val changedBlocks: Int,
    val unknownBlocks: Int,
    val sameBlocks: Int,
    /** Sectors where the trailer AC bytes changed. */
    val changedAcSectors: Int,
    /** Value blocks with numeric changes. */
    val changedValueBlocks: Int,
    /** Sectors only present in one of the dumps. */
    val oneSidedSectors: Int
)

object M1Differ {

    private val sectorHeader = Regex("^\\+Sector: ([0-9]{1,2})$")

    /**
     * Compare two raw dumps. Accepts the same formats as M1Semantics.analyze
     * (NO_DATA lines, "*No keys..." markers, trailing asterisks).
     */
    fun diff(oldDump: Array<String>?, newDump: Array<String>?): M1Diff? {
        if (oldDump == null || newDump == null) return null
        val oldSectors = parseSectors(oldDump) ?: return null
        val newSectors = parseSectors(newDump) ?: return null

        val sectorDiffs = mutableListOf<M1SectorDiff>()
        var changed = 0
        var unknown = 0
        var same = 0
        var changedAc = 0
        var changedValues = 0
        var oneSided = 0

        val allIndices = (oldSectors.keys + newSectors.keys).toSortedSet()
        for (idx in allIndices) {
            val oldS = oldSectors[idx]
            val newS = newSectors[idx]
            if (oldS == null || newS == null) {
                oneSided++
                sectorDiffs.add(
                    M1SectorDiff(
                        sectorIndex = idx,
                        trailerStatus = DiffStatus.ONE_SIDED,
                        oldAc = oldS?.ac, newAc = newS?.ac,
                        acVerdictChanged = null,
                        blocks = emptyList()
                    )
                )
                continue
            }

            // --- trailer comparison (semantic: AC bytes) -------------------
            val trailerComparable = oldS.trailerReadable && newS.trailerReadable
            val trailerStatus = when {
                !trailerComparable -> DiffStatus.UNKNOWN
                oldS.ac == newS.ac -> DiffStatus.SAME
                else -> DiffStatus.CHANGED
            }
            if (trailerStatus == DiffStatus.CHANGED) changedAc++
            val acVerdictChanged: Boolean? = if (trailerComparable &&
                oldS.acValid && newS.acValid
            ) oldS.keyBReadable != newS.keyBReadable else null

            // --- data block comparison -------------------------------------
            val blockDiffs = mutableListOf<M1BlockDiff>()
            val maxBlocks = maxOf(oldS.data.size, newS.data.size)
            for (b in 0 until maxBlocks) {
                val o = oldS.data.getOrNull(b)
                val n = newS.data.getOrNull(b)
                val st: DiffStatus
                var vc: M1ValueChange? = null
                var typeChanged = false
                when {
                    o == null || n == null -> {
                        st = DiffStatus.UNKNOWN
                    }
                    o.readable && n.readable -> {
                        if (o.hex == n.hex) {
                            st = DiffStatus.SAME
                        } else {
                            st = DiffStatus.CHANGED
                            val ov = o.value
                            val nv = n.value
                            if (ov != null && nv != null) {
                                vc = M1ValueChange(ov.value, nv.value, ov.addr, nv.addr)
                                changedValues++
                            } else if (ov != null || nv != null) {
                                typeChanged = true
                            }
                        }
                    }
                    else -> st = DiffStatus.UNKNOWN
                }
                when (st) {
                    DiffStatus.CHANGED -> changed++
                    DiffStatus.SAME -> same++
                    DiffStatus.UNKNOWN -> unknown++
                    DiffStatus.ONE_SIDED -> {}
                }
                blockDiffs.add(
                    M1BlockDiff(idx, b, st, o?.hex, n?.hex, vc, typeChanged)
                )
            }

            sectorDiffs.add(
                M1SectorDiff(
                    sectorIndex = idx,
                    trailerStatus = trailerStatus,
                    oldAc = oldS.ac,
                    newAc = newS.ac,
                    acVerdictChanged = acVerdictChanged,
                    blocks = blockDiffs
                )
            )
        }

        return M1Diff(
            sectors = sectorDiffs,
            changedBlocks = changed,
            unknownBlocks = unknown,
            sameBlocks = same,
            changedAcSectors = changedAc,
            changedValueBlocks = changedValues,
            oneSidedSectors = oneSided
        )
    }

    /** Compact, shareable diff report. Keys are NOT included (sanitized). */
    fun formatDiffReport(d: M1Diff): String {
        val sb = StringBuilder()
        sb.appendLine("=== MCT P18-M1.1 Semantic Diff ===")
        sb.appendLine("Blocks: ${d.sameBlocks} same | ${d.changedBlocks} CHANGED | ${d.unknownBlocks} unknown (cannot compare)")
        sb.appendLine("AC changes: ${d.changedAcSectors} sectors | value changes: ${d.changedValueBlocks} | one-sided sectors: ${d.oneSidedSectors}")
        sb.appendLine()
        if (d.changedBlocks == 0 && d.changedAcSectors == 0 && d.oneSidedSectors == 0) {
            sb.appendLine("No evidence-backed changes between the two dumps.")
            if (d.unknownBlocks > 0) {
                sb.appendLine("($d.unknownBlocks blocks could not be compared - missing data on at least one side.)")
            }
            return sb.toString()
        }
        for (s in d.sectors) {
            val header = when (s.trailerStatus) {
                DiffStatus.CHANGED -> "S%02d  AC CHANGED: %s -> %s".format(s.sectorIndex, s.oldAc, s.newAc)
                DiffStatus.SAME -> "S%02d  AC=%s".format(s.sectorIndex, s.newAc ?: "------")
                DiffStatus.UNKNOWN -> "S%02d  AC UNKNOWN (trailer not readable on both sides)".format(s.sectorIndex)
                DiffStatus.ONE_SIDED -> "S%02d  present in only ONE dump".format(s.sectorIndex)
            }
            sb.appendLine(header)
            for (b in s.blocks) {
                when (b.status) {
                    DiffStatus.CHANGED -> {
                        val v = b.valueChange?.let { "  value: ${it.oldValue}@${it.oldAddr} -> ${it.newValue}@${it.newAddr}" } ?: ""
                        val t = if (b.valueTypeChanged) "  VALUE-BLOCK TYPE CHANGED" else ""
                        sb.appendLine("  B%02d  CHANGED".format(b.blockIndex))
                        sb.appendLine("      old: ${b.oldHex}$v$t")
                        sb.appendLine("      new: ${b.newHex}")
                    }
                    DiffStatus.UNKNOWN -> sb.appendLine("  B%02d  UNKNOWN (insufficient data on one side)".format(b.blockIndex))
                    DiffStatus.SAME, DiffStatus.ONE_SIDED -> {}
                }
            }
        }
        return sb.toString()
    }

    // --- internal parsing (kept local to stay independent of M1Semantics) --

    private class ParsedSector(val index: Int) {
        val data = mutableListOf<BlockLine>()
        var trailer: BlockLine? = null
        var ac: String? = null
        var acValid: Boolean = false
        var keyBReadable: Boolean? = null
        val trailerReadable: Boolean get() = trailer?.readable == true

        fun finishTrailer() {
            val t = trailer
            if (t != null && t.readable && t.hex!!.length >= 32) {
                ac = t.hex.substring(12, 18)
                val matrix = Common.acBytesToACMatrix(Common.hex2Bytes(ac))
                acValid = matrix != null
                if (matrix != null) {
                    val n = data.size + 1
                    val acIdx = if (n > 3) 3 else n - 1
                    keyBReadable = Common.isKeyBReadable(
                        matrix[0][acIdx], matrix[1][acIdx], matrix[2][acIdx]
                    )
                }
            }
        }
    }

    private class BlockLine(val readable: Boolean, val hex: String?) {
        val value: M1ValueBlock? =
            if (readable && hex != null && Common.isValueBlock(hex))
                M1ValueBlock.parse(hex) else null
    }

    private fun parseSectors(lines: Array<String>): Map<Int, ParsedSector>? {
        val sectors = linkedMapOf<Int, ParsedSector>()
        var cur: ParsedSector? = null
        for (raw in lines) {
            val l = raw.trim()
            val m = sectorHeader.matchEntire(l)
            if (m != null) {
                cur = ParsedSector(m.groupValues[1].toInt())
                sectors[cur.index] = cur
            } else if (cur != null && l.isNotEmpty()) {
                if (l.startsWith("*") && !l.matches(Regex("^\\*[0-9A-Fa-f-]{32}\\*?$"))) {
                    // whole-sector unknown marker
                    cur.trailer = BlockLine(false, null)
                } else {
                    val hex = if (l.endsWith("*")) l.dropLast(1).trim() else l
                    val line = BlockLine(!hex.equals(MCReader.NO_DATA, true), hex)
                    cur.data.add(line)
                }
            }
        }
        if (sectors.isEmpty()) return null
        for (s in sectors.values) {
            // last data line is the trailer
            if (s.data.isNotEmpty()) {
                s.trailer = s.data.removeAt(s.data.size - 1)
            }
            s.finishTrailer()
        }
        return sectors
    }
}
