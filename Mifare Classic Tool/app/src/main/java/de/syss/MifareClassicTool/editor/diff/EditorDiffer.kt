package de.syss.MifareClassicTool.editor.diff

import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.M1Differ
import de.syss.MifareClassicTool.M1ValueChange
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorBlock
import de.syss.MifareClassicTool.editor.domain.EditorCardKind
import de.syss.MifareClassicTool.editor.domain.EditorDocument

/** 一个可被"上一处/下一处"跳转的差异位置。 */
data class DiffRowKey(val sector: Int, val blockInSector: Int)

/** 差异视图中的一行（扇区标题或块）。 */
sealed interface DiffDisplayRow {
    data class SectorHeader(val sector: DiffSectorRow) : DiffDisplayRow
    data class Block(val sector: DiffSectorRow, val block: DiffBlockRow) : DiffDisplayRow
}

data class DiffBlockRow(
    val sectorNumber: Int,
    val blockInSector: Int,
    val cardBlockIndex: Int,
    val status: DiffStatus,
    val isTrailer: Boolean,
    val isManufacturer: Boolean,
    val oldBytes: ByteArray?,
    val newBytes: ByteArray?,
    /** 仅在 status == CHANGED 时非空：两侧不同的字节偏移（0..15）。 */
    val changedOffsets: IntArray?,
    /** 默认遮蔽的字节偏移（trailer 的 Key A/B、厂商块的 UID）。 */
    val maskedOffsets: IntArray,
    val valueChange: M1ValueChange?,
    val valueTypeChanged: Boolean,
    val semanticNote: String?
) {
    val isChange: Boolean get() = status == DiffStatus.CHANGED || status == DiffStatus.ONE_SIDED
    val changedByteCount: Int get() = changedOffsets?.size ?: 0
    val key: DiffRowKey get() = DiffRowKey(sectorNumber, blockInSector)
}

data class DiffSectorRow(
    val sectorNumber: Int,
    val trailerStatus: DiffStatus,
    val oneSided: Boolean,
    val acChanged: Boolean,
    val acVerdictChanged: Boolean?,
    val keyChanged: Boolean,
    val oldAc: String?,
    val newAc: String?,
    val blocks: List<DiffBlockRow>
) {
    val changedBlocks: Int get() = blocks.count { it.status == DiffStatus.CHANGED }
    val unknownBlocks: Int get() = blocks.count { it.status == DiffStatus.UNKNOWN }
    val oneSidedBlocks: Int get() = blocks.count { it.status == DiffStatus.ONE_SIDED }
    val sameBlocks: Int get() = blocks.count { it.status == DiffStatus.SAME }
    val hasDifferences: Boolean get() = blocks.any { it.isChange }
    val hasUnknown: Boolean get() = blocks.any { it.status == DiffStatus.UNKNOWN }
}

data class DiffSummary(
    val totalBlocks: Int,
    val sameBlocks: Int,
    val changedBlocks: Int,
    val unknownBlocks: Int,
    val oneSidedBlocks: Int,
    val changedBytes: Int,
    val changedSectors: Int,
    val sameSectors: Int,
    val unknownSectors: Int,
    val oneSidedSectors: Int,
    val changedAcSectors: Int,
    val changedValueBlocks: Int
) {
    val totalSectors: Int get() = changedSectors + sameSectors + unknownSectors + oneSidedSectors
    val hasChanges: Boolean get() = changedBlocks > 0 || oneSidedBlocks > 0 || oneSidedSectors > 0
}

/**
 * P21.1 Diff 2.0 语义引擎。
 *
 * 复用 [M1Differ] 的扇区/块/值块语义（SAME / CHANGED / UNKNOWN / ONE_SIDED），
 * 并补充字节级差异偏移、遮蔽区域与报告导出。
 *
 * 约束：未读取的块（currentBytes == null）永远不当作全 0 参与比较，
 * 状态只能落在 UNKNOWN（两侧扇区都在但至少一侧缺数据）或 ONE_SIDED（扇区仅一侧存在）。
 */
class EditorDiff(
    val oldTitle: String,
    val newTitle: String,
    val oldCardKind: EditorCardKind,
    val newCardKind: EditorCardKind,
    val oldSectorCount: Int,
    val newSectorCount: Int,
    val sectors: List<DiffSectorRow>,
    val summary: DiffSummary,
    val structuralNote: String?,
    val oldWellFormed: Boolean,
    val newWellFormed: Boolean
) {
    /** 所有可跳转的差异行（CHANGED / ONE_SIDED），按显示顺序。 */
    val changeRows: List<DiffRowKey> = sectors.flatMap { s ->
        s.blocks.filter { it.isChange }.map { it.key }
    }

    /**
     * P24.2: navigation targets backed by evidence of an actual change.
     * ONE_SIDED (only present on one side) and UNKNOWN (unreadable) are shown
     * as differences but never counted as changed blocks.
     */
    val changedRows: List<DiffRowKey> = sectors.flatMap { s ->
        s.blocks.filter { it.status == DiffStatus.CHANGED }.map { it.key }
    }

    /** Changed-only targets within the optional sector filter, in display order. */
    fun changedRowsFor(sectorFilter: Int?): List<DiffRowKey> =
        if (sectorFilter == null) changedRows
        else changedRows.filter { it.sector == sectorFilter }

    /** 仅一侧存在的扇区号（用于扇区筛选菜单/提示）。 */
    val oneSidedSectorNumbers: List<Int> = sectors.filter { it.oneSided }.map { it.sectorNumber }

    fun displayRows(onlyDifferences: Boolean, sectorFilter: Int?): List<DiffDisplayRow> {
        val out = ArrayList<DiffDisplayRow>()
        for (sector in sectors) {
            if (sectorFilter != null && sector.sectorNumber != sectorFilter) continue
            val blocks = if (onlyDifferences) {
                sector.blocks.filter { it.isChange }
            } else {
                sector.blocks
            }
            if (onlyDifferences && blocks.isEmpty() && sectorFilter == null) continue
            out += DiffDisplayRow.SectorHeader(sector)
            blocks.forEach { out += DiffDisplayRow.Block(sector, it) }
        }
        return out
    }

    /** 与 [displayRows] 中 Block 行对应的下标（用于跳转到指定差异行）。 */
    fun displayIndexOf(rows: List<DiffDisplayRow>, key: DiffRowKey): Int =
        rows.indexOfFirst { it is DiffDisplayRow.Block && it.block.key == key }

    /**
     * 导出脱敏差异报告。密钥（Key A/B）与厂商块 UID 永远以 "**" 遮蔽，
     * 任何情况下都不会输出真实密钥字节。
     */
    fun exportReport(): String {
        val sb = StringBuilder()
        sb.appendLine("=== MCT Professional Diff Report ===")
        sb.appendLine("A: $oldTitle (${oldCardKind.label}, $oldSectorCount 扇区)")
        sb.appendLine("B: $newTitle (${newCardKind.label}, $newSectorCount 扇区)")
        if (structuralNote != null) sb.appendLine("结构说明: $structuralNote")
        sb.appendLine("块: ${summary.sameBlocks} 相同 | ${summary.changedBlocks} 变化 | ${summary.unknownBlocks} 未知(不可比较) | ${summary.oneSidedBlocks} 单侧")
        sb.appendLine("扇区: ${summary.changedSectors} 变化 | ${summary.sameSectors} 相同 | ${summary.unknownSectors} 未知 | ${summary.oneSidedSectors} 单侧")
        sb.appendLine("变化字节: ${summary.changedBytes} | AC 变化扇区: ${summary.changedAcSectors} | 值块变化: ${summary.changedValueBlocks}")
        sb.appendLine("敏感信息: 已脱敏（Key A/B、厂商块 UID 以 ** 表示）")
        sb.appendLine()
        if (!summary.hasChanges) {
            sb.appendLine("未发现可证实的差异（evidence-backed）。")
            if (summary.unknownBlocks > 0 || summary.unknownSectors > 0) {
                sb.appendLine("（${summary.unknownBlocks} 块 / ${summary.unknownSectors} 扇区缺少证据，无法比较。）")
            }
            if (summary.unknownBlocks == 0 && summary.unknownSectors == 0) {
                return sb.toString()
            }
            sb.appendLine()
        }
        for (sector in sectors) {
            val interesting = sector.blocks.any { it.status != DiffStatus.SAME }
            if (!interesting && !sector.oneSided) continue
            val notes = ArrayList<String>()
            if (sector.oneSided) notes += "仅一侧存在"
            if (sector.acChanged) notes += "AC: ${sector.oldAc ?: "??"} -> ${sector.newAc ?: "??"}"
            if (sector.acVerdictChanged == true) notes += "AC 语义判定: keyBReadable 翻转"
            if (sector.keyChanged) notes += "Key A/B 已变化（内容已遮蔽）"
            sb.appendLine("S%02d  %s".format(sector.sectorNumber, notes.joinToString(" | ").ifEmpty { "trailer 无变化" }))
            for (b in sector.blocks) {
                when (b.status) {
                    DiffStatus.CHANGED -> {
                        val semantic = buildString {
                            b.valueChange?.let {
                                append(" 值块: ${it.oldValue}@${it.oldAddr} -> ${it.newValue}@${it.newAddr}")
                            }
                            if (b.valueTypeChanged) append(" 值块类型变化（值块 <-> 普通数据）")
                        }
                        sb.appendLine("  B%02d (卡块 %d) CHANGED%s".format(b.blockInSector, b.cardBlockIndex, semantic))
                        sb.appendLine("    old: ${maskedHex(b.oldBytes, b.maskedOffsets)}")
                        sb.appendLine("    new: ${maskedHex(b.newBytes, b.maskedOffsets)}")
                        val changed = b.changedOffsets?.joinToString(",") {
                            it.toString(16).uppercase().padStart(2, '0')
                        } ?: ""
                        sb.appendLine("    变化字节偏移: $changed")
                    }
                    DiffStatus.UNKNOWN -> sb.appendLine(
                        "  B%02d (卡块 %d) UNKNOWN — 至少一侧未读取/无数据，不可比较".format(b.blockInSector, b.cardBlockIndex)
                    )
                    DiffStatus.ONE_SIDED -> sb.appendLine(
                        "  B%02d (卡块 %d) ONE_SIDED — 仅一侧存在".format(b.blockInSector, b.cardBlockIndex)
                    )
                    DiffStatus.SAME -> Unit
                }
            }
        }
        return sb.toString().trimEnd()
    }

    companion object {
        fun maskedHex(bytes: ByteArray?, masked: IntArray): String {
            if (bytes == null) return "（未读取）"
            val maskedSet = masked.toSet()
            return bytes.indices.joinToString(" ") { i ->
                if (i in maskedSet) "**" else (bytes[i].toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
            }
        }
    }
}

object EditorDiffer {

    fun diff(
        oldTitle: String,
        oldLines: Array<String>,
        newTitle: String,
        newLines: Array<String>
    ): EditorDiff {
        val oldDoc = DumpDocumentCodec.parse(oldLines)
        val newDoc = DumpDocumentCodec.parse(newLines)
        val m1 = runCatching { M1Differ.diff(oldLines, newLines) }.getOrNull()
        val m1BySector = m1?.sectors?.associateBy { it.sectorIndex } ?: emptyMap()

        val sectorNumbers = (oldDoc.sectors.map { it.number } + newDoc.sectors.map { it.number })
            .distinct().sorted()
        val sectorRows = ArrayList<DiffSectorRow>(sectorNumbers.size)

        var total = 0
        var same = 0
        var changed = 0
        var unknown = 0
        var oneSidedBlocks = 0
        var changedBytes = 0
        var changedSectors = 0
        var sameSectors = 0
        var unknownSectors = 0
        var oneSidedSectors = 0
        var changedAc = 0
        var changedValues = 0

        for (n in sectorNumbers) {
            val oldSec = oldDoc.sectorOf(n)
            val newSec = newDoc.sectorOf(n)
            val oneSided = oldSec == null || newSec == null
            val m1Sec = m1BySector[n]

            val oldByIn = oldSec?.blocks?.associateBy { it.blockInSector } ?: emptyMap()
            val newByIn = newSec?.blocks?.associateBy { it.blockInSector } ?: emptyMap()
            val blockIns = (oldByIn.keys + newByIn.keys).sorted()

            val rows = ArrayList<DiffBlockRow>(blockIns.size)
            for (bi in blockIns) {
                val o = oldByIn[bi]
                val nb = newByIn[bi]
                val ref = o ?: nb
                if (ref == null) continue
                val isTrailer = ref.isTrailer
                val masked = if (isTrailer) {
                    intArrayOf(0, 1, 2, 3, 4, 5, 10, 11, 12, 13, 14, 15)
                } else if (ref.isManufacturer) {
                    intArrayOf(0, 1, 2, 3, 4)
                } else {
                    IntArray(0)
                }
                val ob = o?.currentBytes
                val nby = nb?.currentBytes
                val status: DiffStatus
                val changedOffsets: IntArray?
                when {
                    oneSided -> {
                        status = DiffStatus.ONE_SIDED
                        changedOffsets = null
                    }
                    o == null || nb == null -> {
                        status = DiffStatus.UNKNOWN
                        changedOffsets = null
                    }
                    ob != null && nby != null -> {
                        if (ob.contentEquals(nby)) {
                            status = DiffStatus.SAME
                            changedOffsets = null
                        } else {
                            status = DiffStatus.CHANGED
                            changedOffsets = (0 until 16).filter { ob[it] != nby[it] }.toIntArray()
                        }
                    }
                    else -> {
                        status = DiffStatus.UNKNOWN
                        changedOffsets = null
                    }
                }
                val m1Block = if (isTrailer) null else m1Sec?.blocks?.firstOrNull { it.blockIndex == bi }
                val row = DiffBlockRow(
                    sectorNumber = n,
                    blockInSector = bi,
                    cardBlockIndex = ref.cardBlockIndex,
                    status = status,
                    isTrailer = isTrailer,
                    isManufacturer = ref.isManufacturer,
                    oldBytes = ob,
                    newBytes = nby,
                    changedOffsets = changedOffsets,
                    maskedOffsets = masked,
                    valueChange = m1Block?.valueChange,
                    valueTypeChanged = m1Block?.valueTypeChanged == true,
                    semanticNote = semanticNote(m1Block?.valueChange, m1Block?.valueTypeChanged == true)
                )
                rows += row
                total++
                when (status) {
                    DiffStatus.SAME -> same++
                    DiffStatus.CHANGED -> changed++
                    DiffStatus.UNKNOWN -> unknown++
                    DiffStatus.ONE_SIDED -> oneSidedBlocks++
                }
                if (status == DiffStatus.CHANGED) changedBytes += (changedOffsets?.size ?: 0)
                if (row.valueChange != null) changedValues++
            }

            val trailerRow = rows.firstOrNull { it.isTrailer }
            val trailerStatus = trailerRow?.status ?: if (oneSided) DiffStatus.ONE_SIDED else DiffStatus.UNKNOWN
            val oldAc = oldByIn.values.firstOrNull { it.isTrailer }?.currentBytes
                ?.let { acHex(it) }
            val newAc = newByIn.values.firstOrNull { it.isTrailer }?.currentBytes
                ?.let { acHex(it) }
            val acChangedNow = oldAc != null && newAc != null && oldAc != newAc
            if (acChangedNow) changedAc++
            val keyChangedNow = oldByIn.values.firstOrNull { it.isTrailer }?.currentBytes?.let { ob ->
                newByIn.values.firstOrNull { it.isTrailer }?.currentBytes?.let { nby -> keysDiffer(ob, nby) }
            } ?: false

            val sectorRow = DiffSectorRow(
                sectorNumber = n,
                trailerStatus = trailerStatus,
                oneSided = oneSided,
                acChanged = acChangedNow,
                acVerdictChanged = m1Sec?.acVerdictChanged,
                keyChanged = keyChangedNow,
                oldAc = oldAc,
                newAc = newAc,
                blocks = rows
            )
            sectorRows += sectorRow

            when {
                oneSided -> oneSidedSectors++
                rows.any { it.status == DiffStatus.CHANGED } -> changedSectors++
                rows.any { it.status == DiffStatus.UNKNOWN } -> unknownSectors++
                else -> sameSectors++
            }
        }

        val summary = DiffSummary(
            totalBlocks = total,
            sameBlocks = same,
            changedBlocks = changed,
            unknownBlocks = unknown,
            oneSidedBlocks = oneSidedBlocks,
            changedBytes = changedBytes,
            changedSectors = changedSectors,
            sameSectors = sameSectors,
            unknownSectors = unknownSectors,
            oneSidedSectors = oneSidedSectors,
            changedAcSectors = changedAc,
            changedValueBlocks = changedValues
        )

        val structuralNote = buildString {
            val kindDiffers = oldDoc.cardKind != newDoc.cardKind
            val sectorSetDiffers = oldDoc.sectors.map { it.number } != newDoc.sectors.map { it.number }
            if (kindDiffers || sectorSetDiffers) {
                append("结构不同：A 为 ${oldDoc.cardKind.label}（${oldDoc.sectors.size} 扇区），")
                append("B 为 ${newDoc.cardKind.label}（${newDoc.sectors.size} 扇区）；")
                append("仅一侧存在的扇区/块标记为「单侧」，不做错位比较。")
            }
            if (!oldDoc.wellFormed || !newDoc.wellFormed) {
                if (isNotEmpty()) append(" ")
                append("至少一侧文件存在格式问题，已按容错解析。")
            }
        }.ifEmpty { null }

        return EditorDiff(
            oldTitle = oldTitle,
            newTitle = newTitle,
            oldCardKind = oldDoc.cardKind,
            newCardKind = newDoc.cardKind,
            oldSectorCount = oldDoc.sectors.size,
            newSectorCount = newDoc.sectors.size,
            sectors = sectorRows,
            summary = summary,
            structuralNote = structuralNote,
            oldWellFormed = oldDoc.wellFormed,
            newWellFormed = newDoc.wellFormed
        )
    }

    private fun acHex(trailer: ByteArray): String =
        (6..9).joinToString("") { (trailer[it].toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

    private fun keysDiffer(a: ByteArray, b: ByteArray): Boolean {
        for (i in 0..5) if (a[i] != b[i]) return true
        for (i in 10..15) if (a[i] != b[i]) return true
        return false
    }

    private fun semanticNote(valueChange: M1ValueChange?, valueTypeChanged: Boolean): String? {
        if (valueChange != null) {
            return "值块: ${valueChange.oldValue}@${valueChange.oldAddr} -> ${valueChange.newValue}@${valueChange.newAddr}"
        }
        if (valueTypeChanged) return "值块类型变化（值块 <-> 普通数据）"
        return null
    }
}
