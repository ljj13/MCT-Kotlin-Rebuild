package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.BlockReadStatus
import de.syss.MifareClassicTool.MCReader
import de.syss.MifareClassicTool.M1DiagnosisV2
import de.syss.MifareClassicTool.M1Semantics
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorIssue
import de.syss.MifareClassicTool.editor.domain.EditorStructure
import de.syss.MifareClassicTool.editor.domain.EditorStructureBuilder
import de.syss.MifareClassicTool.library.domain.DumpInspector
import de.syss.MifareClassicTool.library.files.DumpText
import de.syss.MifareClassicTool.library.files.Hashing
import java.util.Locale

/**
 * P22.2 本地文件只读分析。
 *
 * 这里不重新实现 Dump 解析、M1 语义或编辑器结构：
 *  - 字节格式解析 → [DumpDocumentCodec]（EditorStructure 复用同一文档）
 *  - 已读 / 未读 / 未知语义 → [M1Semantics]（P18 M1 v2）
 *  - 角色、扇区结构、备注 → [EditorStructureBuilder]
 *
 * 证据原则：没有读取到的数据只记为“未读取”；没有密钥、未鉴权的扇区只记为“未知”。
 * 二者都不会被计入异常块，也不会被表述为损坏或“已发生变化”。
 */

enum class LocalFileFormat(val label: String) {
    MCT_DUMP_TEXT("MCT Dump 文本"),
    MFD_BINARY("二进制镜像"),
    UNKNOWN("未知格式")
}

enum class FormatCheckStatus { VALID, WARNINGS, INVALID, UNVERIFIED }

data class FormatCheck(
    val format: LocalFileFormat,
    val status: FormatCheckStatus,
    val wellFormed: Boolean,
    val message: String
) {
    val canImport: Boolean get() = status == FormatCheckStatus.VALID ||
        status == FormatCheckStatus.WARNINGS || status == FormatCheckStatus.UNVERIFIED
}

data class AnalysisAnomaly(
    val code: String,
    /** true = 已由结构证据确认的异常；false = 仅提示，不推断损坏。 */
    val confirmed: Boolean,
    val sector: Int? = null,
    val blockInSector: Int? = null,
    val message: String
)

enum class EvidenceKind(val label: String) {
    READ("已读取"),
    UNREAD("未读取"),
    UNKNOWN("未知（无鉴权/无证据）"),
    ANOMALY("结构异常")
}

data class BlockEvidence(
    val blockInSector: Int,
    val cardBlockIndex: Int,
    val role: String,
    val evidence: EvidenceKind,
    val bytes: Int
)

data class SectorEvidence(
    val sectorNumber: Int,
    val expectedBlocks: Int,
    /** 4 块扇区（Mini/1K/前 32 扇区）或 16 块扇区（4K 高扇区）。 */
    val blockCount: Int,
    val readBlocks: Int,
    val unreadBlocks: Int,
    val unknownBlocks: Int,
    val anomalyBlocks: Int,
    val blocks: List<BlockEvidence>
) {
    val capacityBytes: Int get() = expectedBlocks * 16
    val readPercent: Int get() = pct(readBlocks, expectedBlocks)
    val knownPercent: Int get() = pct(readBlocks + unreadBlocks + unknownBlocks, expectedBlocks)

    private fun pct(part: Int, total: Int): Int =
        if (total <= 0) 0 else ((part.toLong() * 100L) / total.toLong()).toInt().coerceIn(0, 100)
}

data class SnapshotHistoryPoint(
    val timestamp: Long,
    val sizeBytes: Long,
    val shortSha256: String,
    val source: String
)

/** 历史快照的“已观察记录”，不是对未读取数据是否变化的推断。 */
data class HistoryTrend(
    val count: Int = 0,
    val points: List<SnapshotHistoryPoint> = emptyList()
) {
    val firstAt: Long? get() = points.firstOrNull()?.timestamp
    val lastAt: Long? get() = points.lastOrNull()?.timestamp
    val minBytes: Long? get() = points.minOfOrNull { it.sizeBytes }
    val maxBytes: Long? get() = points.maxOfOrNull { it.sizeBytes }
    val firstToLastDeltaBytes: Long?
        get() = if (points.size >= 2) points.last().sizeBytes - points.first().sizeBytes else null

    companion object {
        val NONE = HistoryTrend()
    }
}

enum class FileHealth(val label: String) {
    HEALTHY("结构完好"),
    PARTIAL_EVIDENCE("证据不完整（未读取/未知）"),
    ATTENTION("存在结构异常"),
    INVALID_FORMAT("格式无效"),
    UNVERIFIED_FORMAT("未验证格式")
}

data class FileAnalysis(
    val id: String,
    val fileName: String,
    val format: LocalFileFormat,
    val formatCheck: FormatCheck,
    val fileSizeBytes: Long,
    val capacityBytes: Long,
    val capacityBlocks: Int,
    val sectorCount: Int,
    val readBlocks: Int,
    val unreadBlocks: Int,
    val unknownBlocks: Int,
    val anomalyBlocks: Int,
    val readBytes: Long,
    val unreadBytes: Long,
    val unknownBytes: Long,
    val anomalyBytes: Long,
    val sectors: List<SectorEvidence>,
    val anomalies: List<AnalysisAnomaly>,
    val health: FileHealth,
    val contentSha256: String,
    val cardKindLabel: String,
    val history: HistoryTrend = HistoryTrend.NONE,
    val noKeySectors: Int = 0,
    val accessRestrictedSectors: Int = 0,
    val invalidAcSectors: Int = 0,
    val valueBlocks: Int = 0,
    /** 复用 EditorStructure 的只读结构摘要，不写入报告原始块内容。 */
    val structure: EditorStructure? = null
) {
    val readRatio: Float get() = ratio(readBlocks.toLong(), capacityBlocks.toLong())
    val unreadRatio: Float get() = ratio(unreadBlocks.toLong(), capacityBlocks.toLong())
    val unknownRatio: Float get() = ratio(unknownBlocks.toLong(), capacityBlocks.toLong())
    val anomalyRatio: Float get() = ratio(anomalyBlocks.toLong(), capacityBlocks.toLong())
    /** 实际获得内容证据的比例（已读 + 明确未读）；未知不伪装成已检查。 */
    val inspectedRatio: Float
        get() = ratio((readBlocks + unreadBlocks).toLong(), capacityBlocks.toLong())

    companion object {
        fun ratio(value: Float, total: Float): Float = ratio(value.toLong(), total.toLong())
        fun ratio(value: Long, total: Long): Float =
            if (total <= 0L) 0f else (value.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }
}

data class BatchHealthItem(
    val cardId: String,
    val cardName: String,
    val snapshotId: String,
    val fileName: String,
    val analysis: FileAnalysis? = null,
    val error: String? = null
)

data class BatchHealthSummary(val items: List<BatchHealthItem>) {
    private val analyses: List<FileAnalysis> get() = items.mapNotNull { it.analysis }
    val total: Int get() = items.size
    val healthy: Int get() = analyses.count { it.health == FileHealth.HEALTHY }
    val partialEvidence: Int get() = analyses.count { it.health == FileHealth.PARTIAL_EVIDENCE }
    val attention: Int get() = analyses.count { it.health == FileHealth.ATTENTION }
    val invalidFormat: Int get() = analyses.count { it.health == FileHealth.INVALID_FORMAT }
    val unverifiedFormat: Int get() = analyses.count { it.health == FileHealth.UNVERIFIED_FORMAT }
    val unreadable: Int get() = items.count { it.analysis == null }
    val totalFileBytes: Long get() = analyses.sumOf { it.fileSizeBytes }
    val readBlocks: Int get() = analyses.sumOf { it.readBlocks }
    val unreadBlocks: Int get() = analyses.sumOf { it.unreadBlocks }
    val unknownBlocks: Int get() = analyses.sumOf { it.unknownBlocks }
    val anomalyBlocks: Int get() = analyses.sumOf { it.anomalyBlocks }
    val capacityBlocks: Int get() = analyses.sumOf { it.capacityBlocks }
    val historySnapshots: Int get() = analyses.sumOf { it.history.count }
}

object LocalFileAnalyzer {

    /** 单文件只读分析上限，防止误选超大文件导致一次性内存占用过高。 */
    const val MAX_IN_MEMORY_BYTES: Int = 8 * 1024 * 1024

    private val headerRegex = Regex("^\\+Sector:\\s*(\\d{1,2})$")
    private val trailingStarBlock = Regex("^([0-9A-Fa-f]{32})\\*$")
    private val binaryCapacities = mapOf(320 to 20, 1024 to 64, 2048 to 128, 4096 to 256)

    /**
     * 将已验证容量的原始 MFD 镜像无损映射为编辑器可解析的扇区/块文本。
     * 仅接受 320 / 1024 / 2048 / 4096 字节的标准布局；其他长度返回 null，
     * 由调用方明确拒绝比较，绝不按猜测的布局截断或补零。
     */
    fun binaryDumpLines(bytes: ByteArray): Array<String>? {
        val blocks = binaryCapacities[bytes.size] ?: return null
        val out = ArrayList<String>(blocks + 40)
        var offset = 0
        for ((sector, count) in expectedLayout(blocks)) {
            out += "+Sector: $sector"
            repeat(count) {
                out += DumpDocumentCodec.bytesToHex(bytes.copyOfRange(offset, offset + 16))
                offset += 16
            }
        }
        return if (offset == bytes.size) out.toTypedArray() else null
    }

    fun analyze(
        fileName: String,
        bytes: ByteArray,
        history: HistoryTrend = HistoryTrend.NONE
    ): FileAnalysis {
        val safeName = fileName.trim().ifEmpty { "未命名文件" }
        val sha = Hashing.sha256(bytes)
        val id = "fa-" + sha.take(16) + "-" + bytes.size
        val lower = safeName.lowercase(Locale.ROOT)
        if (bytes.isEmpty()) {
            val check = FormatCheck(LocalFileFormat.MCT_DUMP_TEXT, FormatCheckStatus.INVALID, false, "文件为空，无法识别任何结构")
            return emptyAnalysis(id, safeName, bytes.size.toLong(), sha, check, history)
        }

        val binary = DumpText.isProbablyBinary(bytes) || bytes.take(minOf(bytes.size, 4096)).any { it == 0.toByte() }
        if (binary) {
            val looksBinaryName = lower.endsWith(".mfd") || lower.endsWith(".bin") || lower.endsWith(".dump")
            val knownCapacity = binaryCapacities[bytes.size]
            val isBinary = looksBinaryName || knownCapacity != null
            val format = if (isBinary) LocalFileFormat.MFD_BINARY else LocalFileFormat.UNKNOWN
            val message = when {
                isBinary && knownCapacity != null ->
                    "识别为二进制镜像；二进制内容不做文本结构推断，所有块记为未知，不判定为损坏"
                isBinary -> "识别为二进制文件；格式布局未经验证，仅统计文件容量与 SHA-256"
                else -> "内容为二进制或无法按 UTF-8 文本解析，格式未知，不判定为损坏"
            }
            val check = FormatCheck(format, FormatCheckStatus.UNVERIFIED, false, message)
            if (knownCapacity == null) {
                return FileAnalysis(
                    id = id, fileName = safeName, format = format, formatCheck = check,
                    fileSizeBytes = bytes.size.toLong(), capacityBytes = 0L,
                    capacityBlocks = 0, sectorCount = 0,
                    readBlocks = 0, unreadBlocks = 0, unknownBlocks = 0, anomalyBlocks = 0,
                    readBytes = 0L, unreadBytes = 0L, unknownBytes = 0L, anomalyBytes = 0L,
                    sectors = emptyList(), anomalies = emptyList(), health = FileHealth.UNVERIFIED_FORMAT,
                    contentSha256 = sha, cardKindLabel = "未验证（非文本结构）", history = history
                )
            }
            val sectors = expectedLayout(knownCapacity).map { (number, blocks) ->
                val evidence = (0 until blocks).map { i ->
                    BlockEvidence(i, cardBlockIndex(number, i), roleOf(number, i), EvidenceKind.UNKNOWN, 16)
                }
                SectorEvidence(number, blocks, blocks, 0, 0, blocks, 0, evidence)
            }
            val blocks = knownCapacity
            return FileAnalysis(
                id = id, fileName = safeName, format = format, formatCheck = check,
                fileSizeBytes = bytes.size.toLong(), capacityBytes = blocks * 16L,
                capacityBlocks = blocks, sectorCount = sectors.size,
                readBlocks = 0, unreadBlocks = 0, unknownBlocks = blocks, anomalyBlocks = 0,
                readBytes = 0L, unreadBytes = 0L, unknownBytes = blocks * 16L, anomalyBytes = 0L,
                sectors = sectors, anomalies = emptyList(), health = FileHealth.UNVERIFIED_FORMAT,
                contentSha256 = sha, cardKindLabel = "二进制镜像（未验证）", history = history
            )
        }

        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val rawLines = text.lines()
        val normalized = normalizeLines(rawLines)
        val hasHeader = normalized.any { headerRegex.matches(it) }
        val extSaysDump = lower.endsWith(".dump") || lower.endsWith(".txt")
        val looksLikeDump = hasHeader || DumpInspector.looksLikeDumpText(normalized)
        if (!looksLikeDump && !extSaysDump) {
            val check = FormatCheck(
                LocalFileFormat.UNKNOWN, FormatCheckStatus.UNVERIFIED, false,
                "未识别为 MCT Dump 文本；不推断内容损坏，仅统计文件容量与 SHA-256"
            )
            return emptyAnalysis(id, safeName, bytes.size.toLong(), sha, check, history)
        }

        val document = DumpDocumentCodec.parse(normalized.toTypedArray())
        val diagnosis = M1Semantics.analyze(normalized.toTypedArray())
        if (document.sectors.isEmpty() || diagnosis == null) {
            val reason = document.issues.firstOrNull()?.message?.let { raw ->
                when {
                    raw.contains("扇区头") -> "缺少合法的 +Sector 扇区头"
                    raw.contains("内容为空") -> "文件内容为空"
                    else -> "未找到可校验的扇区结构"
                }
            } ?: "未找到可校验的扇区结构"
            val check = FormatCheck(LocalFileFormat.MCT_DUMP_TEXT, FormatCheckStatus.INVALID, false, reason)
            return emptyAnalysis(id, safeName, bytes.size.toLong(), sha, check, history)
        }

        val structure = EditorStructureBuilder.build(document)
        val anomalies = ArrayList<AnalysisAnomaly>()
        // DumpDocumentCodec 将 NO_DATA 与截断一样记成 UNREAD + warning；这里按 M1 语义过滤：
        // NO_DATA 是明确的“未读取”证据，不是结构异常。
        document.issues.forEach { issue ->
            if (isStandardUnreadWarning(issue)) return@forEach
            val confirmed = issue.severity == EditorIssue.Severity.BLOCKING
            anomalies += AnalysisAnomaly(
                code = if (confirmed) "STRUCTURE_INCOMPLETE" else "BLOCK_UNPARSABLE",
                confirmed = confirmed,
                sector = issue.sectorNumber,
                blockInSector = issue.blockInSector,
                message = issueText(issue)
            )
        }
        diagnosis.sectors.forEach { sector ->
            if (!sector.acValid && sector.trailerStatus == BlockReadStatus.READ) {
                anomalies += AnalysisAnomaly(
                    code = "INVALID_ACCESS_CONDITIONS",
                    confirmed = false,
                    sector = sector.sectorIndex,
                    message = "扇区 ${sector.sectorIndex} 的访问条件位无法解码；仅表示访问语义未知，不推断数据损坏"
                )
            }
        }
        // DumpDocumentCodec 遇到下一个扇区头时会静默结束不完整扇区，不记录 issue；
        // 分析层已把缺失块计为异常，因此必须同步给出可定位的已确认异常。
        document.sectors.forEach { sec ->
            val expected = if (sec.number >= 32) 16 else 4
            if (sec.blocks.size < expected) {
                val missingIndex = sec.blocks.size
                val alreadyReported = anomalies.any {
                    it.code == "STRUCTURE_INCOMPLETE" && it.sector == sec.number
                }
                if (!alreadyReported) {
                    anomalies += AnalysisAnomaly(
                        code = "STRUCTURE_INCOMPLETE",
                        confirmed = true,
                        sector = sec.number,
                        blockInSector = missingIndex,
                        message = "扇区 ${sec.number} 的块数量不足（缺少第 $missingIndex 块），文件可能被截断"
                    )
                }
            }
        }

        val diagBySector = diagnosis.sectors.associateBy { it.sectorIndex }
        val sectorEvidence = document.sectors.map { sec ->
            val expected = if (sec.number >= 32) 16 else 4
            val diag = diagBySector[sec.number]
            val docBlocks = sec.blocks.associateBy { it.blockInSector }
            val blocks = (0 until expected).map { i ->
                val docBlock = docBlocks[i]
                val diagBlock = diag?.blocks?.firstOrNull { it.blockIndex == i }
                val isTrailer = i == expected - 1
                val diagStatus = when {
                    diag == null -> null
                    isTrailer -> diag.trailerStatus
                    else -> diagBlock?.status
                }
                val kind = when {
                    docBlock?.isRead == true -> EvidenceKind.READ
                    diagStatus == BlockReadStatus.SECTOR_NO_KEY -> EvidenceKind.UNKNOWN
                    docBlock == null -> EvidenceKind.ANOMALY
                    isTrailer && diagStatus == BlockReadStatus.BLOCK_NOT_READ -> EvidenceKind.UNREAD
                    !isTrailer && diagBlock?.status == BlockReadStatus.BLOCK_NOT_READ -> EvidenceKind.UNREAD
                    diagStatus == null -> EvidenceKind.ANOMALY
                    // Dump 行不是合法 hex 但 M1 文本层计为 READ：结构解析已确认不可解析。
                    else -> EvidenceKind.ANOMALY
                }
                BlockEvidence(
                    blockInSector = i,
                    cardBlockIndex = cardBlockIndex(sec.number, i),
                    role = roleOf(sec.number, i),
                    evidence = kind,
                    bytes = 16
                )
            }
            SectorEvidence(
                sectorNumber = sec.number,
                expectedBlocks = expected,
                blockCount = blocks.size,
                readBlocks = blocks.count { it.evidence == EvidenceKind.READ },
                unreadBlocks = blocks.count { it.evidence == EvidenceKind.UNREAD },
                unknownBlocks = blocks.count { it.evidence == EvidenceKind.UNKNOWN },
                anomalyBlocks = blocks.count { it.evidence == EvidenceKind.ANOMALY },
                blocks = blocks
            )
        }

        // 扇区头存在但扇区号越界/重复时，EditorDocument 仍可能保留该扇区；异常列表已包含阻塞项。
        val allBlocks = sectorEvidence.flatMap { it.blocks }
        val read = allBlocks.count { it.evidence == EvidenceKind.READ }
        val unread = allBlocks.count { it.evidence == EvidenceKind.UNREAD }
        val unknown = allBlocks.count { it.evidence == EvidenceKind.UNKNOWN }
        val anomaly = allBlocks.count { it.evidence == EvidenceKind.ANOMALY }
        val capacityBlocks = sectorEvidence.sumOf { it.expectedBlocks }
        val hasConfirmedAnomaly = anomalies.any { it.confirmed } || anomaly > 0
        val status = when {
            anomalies.isNotEmpty() || anomaly > 0 -> FormatCheckStatus.WARNINGS
            sectionHasUnreadOrUnknown(document, diagnosis) -> FormatCheckStatus.WARNINGS
            else -> FormatCheckStatus.VALID
        }
        val message = when {
            status == FormatCheckStatus.VALID -> "MCT Dump 文本结构校验通过"
            hasConfirmedAnomaly -> "MCT Dump 文本存在可定位的结构异常，详见异常列表"
            else -> "MCT Dump 文本结构可解析；包含未读取或未知证据，未将其视为损坏"
        }
        val check = FormatCheck(LocalFileFormat.MCT_DUMP_TEXT, status, hasConfirmedAnomaly.not(), message)
        val health = when {
            hasConfirmedAnomaly -> FileHealth.ATTENTION
            unread > 0 || unknown > 0 -> FileHealth.PARTIAL_EVIDENCE
            else -> FileHealth.HEALTHY
        }
        val cardKindLabel = when (document.cardKind.label) {
            "未知 / 不完整结构" -> "未确认卡型（结构不完整或非标准布局）"
            else -> document.cardKind.label
        }
        return FileAnalysis(
            id = id, fileName = safeName, format = LocalFileFormat.MCT_DUMP_TEXT, formatCheck = check,
            fileSizeBytes = bytes.size.toLong(), capacityBytes = capacityBlocks * 16L,
            capacityBlocks = capacityBlocks, sectorCount = sectorEvidence.size,
            readBlocks = read, unreadBlocks = unread, unknownBlocks = unknown, anomalyBlocks = anomaly,
            readBytes = read * 16L, unreadBytes = unread * 16L,
            unknownBytes = unknown * 16L, anomalyBytes = anomaly * 16L,
            sectors = sectorEvidence, anomalies = anomalies, health = health,
            contentSha256 = sha, cardKindLabel = cardKindLabel, history = history,
            noKeySectors = diagnosis.noKeySectors,
            accessRestrictedSectors = diagnosis.accessRestrictedSectors,
            invalidAcSectors = diagnosis.invalidAcSectors,
            valueBlocks = diagnosis.valueBlocks,
            structure = structure
        )
    }

    fun analyzeFile(
        file: java.io.File,
        history: HistoryTrend = HistoryTrend.NONE,
        maxBytes: Int = MAX_IN_MEMORY_BYTES
    ): FileAnalysis {
        val name = file.name
        val length = file.length()
        if (length > maxBytes) {
            val id = "fa-oversize-" + length
            val check = FormatCheck(
                LocalFileFormat.UNKNOWN, FormatCheckStatus.UNVERIFIED, false,
                "文件超过单文件分析内存上限（${maxBytes / (1024 * 1024)} MB），未载入内容；文件未修改"
            )
            return emptyAnalysis(id, name, length, "", check, history)
        }
        val bytes = file.readBytes()
        return analyze(name, bytes, history)
    }

    fun aggregate(items: List<BatchHealthItem>): BatchHealthSummary = BatchHealthSummary(items)

    fun historyFromSnapshots(
        snapshots: List<Pair<Long, Triple<Long, String, String>>> // (timestamp, size, sha, sourceLabel)
    ): HistoryTrend = HistoryTrend(
        count = snapshots.size,
        points = snapshots.sortedBy { it.first }.map { (ts, rest) ->
            SnapshotHistoryPoint(ts, rest.first, rest.second.take(12), rest.third)
        }
    )

    private fun sectionHasUnreadOrUnknown(document: EditorDocument, diagnosis: M1DiagnosisV2): Boolean =
        diagnosis.readBlocks < diagnosis.totalBlocks || diagnosis.noKeySectors > 0 || document.hasOpaqueData

    private fun normalizeLines(rawLines: List<String>): List<String> {
        val out = ArrayList<String>(rawLines.size)
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val header = headerRegex.matchEntire(trimmed)
            if (header != null) {
                val number = header.groupValues[1].toInt()
                if (number <= 39) {
                    out += "+Sector: $number"
                } else {
                    out += trimmed
                }
                continue
            }
            val trailing = trailingStarBlock.matchEntire(trimmed)
            out += if (trailing != null) trailing.groupValues[1] else raw
        }
        return out
    }

    private fun isStandardUnreadWarning(issue: EditorIssue): Boolean {
        val marker = MCReader.NO_DATA
        return issue.severity == EditorIssue.Severity.WARNING &&
            issue.message.contains(marker) &&
            issue.blockInSector != null
    }

    private fun issueText(issue: EditorIssue): String {
        val sector = issue.sectorNumber
        val block = issue.blockInSector
        return when {
            sector != null && block != null -> "扇区 $sector 第 $block 块无法解析为合法块或未读取占位符"
            sector != null && issue.message.contains("缺少第") -> "扇区 $sector 的块数量不足，文件可能被截断"
            sector != null && issue.message.contains("重复") -> "扇区 $sector 重复出现"
            sector != null && issue.message.contains("越界") -> "扇区号 $sector 超出标准布局"
            issue.message.contains("扇区头") -> "存在不是合法扇区头的非空行"
            else -> if (issue.severity == EditorIssue.Severity.BLOCKING) "文件结构校验未通过" else "存在无法解析的块内容"
        }
    }

    private fun emptyAnalysis(
        id: String,
        fileName: String,
        fileSize: Long,
        sha: String,
        check: FormatCheck,
        history: HistoryTrend
    ): FileAnalysis = FileAnalysis(
        id = id, fileName = fileName, format = check.format, formatCheck = check,
        fileSizeBytes = fileSize, capacityBytes = 0L, capacityBlocks = 0, sectorCount = 0,
        readBlocks = 0, unreadBlocks = 0, unknownBlocks = 0, anomalyBlocks = 0,
        readBytes = 0L, unreadBytes = 0L, unknownBytes = 0L, anomalyBytes = 0L,
        sectors = emptyList(), anomalies = emptyList(),
        health = if (check.status == FormatCheckStatus.INVALID) FileHealth.INVALID_FORMAT else FileHealth.UNVERIFIED_FORMAT,
        contentSha256 = sha, cardKindLabel = "未确认", history = history
    )

    private fun expectedLayout(blocks: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var remaining = blocks
        var sector = 0
        while (remaining > 0 && sector < 40) {
            val n = if (sector < 32) 4 else 16
            if (remaining < n) break
            out += sector to n
            remaining -= n
            sector++
        }
        return out
    }

    private fun cardBlockIndex(sector: Int, blockInSector: Int): Int =
        if (sector < 32) sector * 4 + blockInSector else 128 + (sector - 32) * 16 + blockInSector

    private fun roleOf(sector: Int, blockInSector: Int): String = when {
        sector == 0 && blockInSector == 0 -> "厂商块"
        blockInSector == 3 || blockInSector == 15 -> "扇区尾块"
        else -> "数据块"
    }

}
