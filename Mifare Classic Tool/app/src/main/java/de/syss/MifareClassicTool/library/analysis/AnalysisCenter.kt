package de.syss.MifareClassicTool.library.analysis

/**
 * P24 统一只读分析中心的纯 Kotlin 模型。
 *
 * 本文件不依赖 Android，所有证据分类与筛选规则都能在 JVM 回归测试中验证。
 * 证据原则保持不变：未读取与未知不是异常；只有结构证据确认的问题才标记为已确认。
 */
enum class AnalysisSourceKind {
    LOCAL_FILE,
    LIBRARY_SNAPSHOT,
    EDITOR_BUFFER,
    DIFF,
    LIBRARY_BATCH,
    LIBRARY_STATS,
    LIBRARY_INTEGRITY
}

/**
 * 一次分析所依托的只读上下文。界面始终展示它，避免用户误以为分析会写回来源。
 */
data class AnalysisContext(
    val kind: AnalysisSourceKind,
    val title: String,
    val subtitle: String,
    val cardId: String? = null,
    val snapshotId: String? = null,
    val sourceLabel: String? = null
) {
    /** 分析中心不提供任何写入入口。 */
    val readOnly: Boolean get() = true
}

/** 证据筛选器；ALL 不隐藏任何扇区。 */
enum class EvidenceFilter {
    ALL,
    READ,
    UNREAD,
    UNKNOWN,
    ANOMALY
}

enum class InsightSeverity {
    POSITIVE,
    NEUTRAL,
    WARNING,
    ERROR
}

enum class InsightCode {
    FORMAT_VALID,
    FORMAT_WARNING,
    FORMAT_INVALID,
    FORMAT_UNVERIFIED,
    EVIDENCE_COMPLETE,
    EVIDENCE_PARTIAL,
    ANOMALY_CONFIRMED,
    ANOMALY_HINT,
    AUTH_NO_KEY,
    AUTH_ACCESS_RESTRICTED,
    AUTH_INVALID_AC,
    VALUE_BLOCKS_FOUND,
    HISTORY_OBSERVED
}

/**
 * UI 可直接消费的单条洞察。[count] 与 [sector] 用于本地化文案，不持久化、不进入原始报告。
 */
data class AnalysisInsight(
    val code: InsightCode,
    val severity: InsightSeverity,
    val count: Int = 1,
    val sector: Int? = null,
    val confirmed: Boolean = true
)

object AnalysisCenter {

    fun contextForLocalFile(fileName: String): AnalysisContext = AnalysisContext(
        kind = AnalysisSourceKind.LOCAL_FILE,
        title = fileName,
        subtitle = "SAF · 只读分析",
        sourceLabel = "本地文件"
    )

    fun contextForSnapshot(cardName: String, snapshotId: String, fileName: String, createdAt: Long): AnalysisContext =
        AnalysisContext(
            kind = AnalysisSourceKind.LIBRARY_SNAPSHOT,
            title = cardName,
            subtitle = "$fileName · #${snapshotId.take(8)}",
            cardId = null,
            snapshotId = snapshotId,
            sourceLabel = "资料库快照"
        )

    fun contextForEditorBuffer(fileName: String): AnalysisContext = AnalysisContext(
        kind = AnalysisSourceKind.EDITOR_BUFFER,
        title = fileName,
        subtitle = "编辑器当前草稿 · 不保存、不写回",
        sourceLabel = "编辑器缓冲"
    )

    fun contextForDiff(title: String): AnalysisContext = AnalysisContext(
        kind = AnalysisSourceKind.DIFF,
        title = title,
        subtitle = "只读对比视图",
        sourceLabel = "差异分析"
    )

    /**
     * 将 FileAnalysis 归一化为经过证据约束的洞察列表。
     * 顺序固定：格式 → 证据完整性 → 已确认异常 → 提示 → 访问控制/语义信息 → 历史观察。
     */
    fun insights(analysis: FileAnalysis): List<AnalysisInsight> {
        val out = ArrayList<AnalysisInsight>()
        when (analysis.formatCheck.status) {
            FormatCheckStatus.VALID -> out += AnalysisInsight(InsightCode.FORMAT_VALID, InsightSeverity.POSITIVE)
            FormatCheckStatus.WARNINGS -> out += AnalysisInsight(InsightCode.FORMAT_WARNING, InsightSeverity.WARNING)
            FormatCheckStatus.INVALID -> out += AnalysisInsight(InsightCode.FORMAT_INVALID, InsightSeverity.ERROR)
            FormatCheckStatus.UNVERIFIED -> out += AnalysisInsight(InsightCode.FORMAT_UNVERIFIED, InsightSeverity.NEUTRAL)
        }

        if (analysis.capacityBlocks > 0 && analysis.readBlocks == analysis.capacityBlocks) {
            out += AnalysisInsight(InsightCode.EVIDENCE_COMPLETE, InsightSeverity.POSITIVE, analysis.capacityBlocks)
        } else if (analysis.unreadBlocks > 0 || analysis.unknownBlocks > 0) {
            out += AnalysisInsight(
                InsightCode.EVIDENCE_PARTIAL,
                InsightSeverity.WARNING,
                analysis.unreadBlocks + analysis.unknownBlocks
            )
        }

        if (analysis.anomalyBlocks > 0) {
            out += AnalysisInsight(
                InsightCode.ANOMALY_CONFIRMED,
                InsightSeverity.ERROR,
                analysis.anomalyBlocks,
                confirmed = true
            )
        }
        val hintCount = analysis.anomalies.count { !it.confirmed }
        if (hintCount > 0) {
            out += AnalysisInsight(InsightCode.ANOMALY_HINT, InsightSeverity.NEUTRAL, hintCount, confirmed = false)
        }
        if (analysis.noKeySectors > 0) {
            out += AnalysisInsight(InsightCode.AUTH_NO_KEY, InsightSeverity.NEUTRAL, analysis.noKeySectors, confirmed = false)
        }
        if (analysis.accessRestrictedSectors > 0) {
            out += AnalysisInsight(
                InsightCode.AUTH_ACCESS_RESTRICTED,
                InsightSeverity.WARNING,
                analysis.accessRestrictedSectors,
                confirmed = false
            )
        }
        if (analysis.invalidAcSectors > 0) {
            out += AnalysisInsight(
                InsightCode.AUTH_INVALID_AC,
                InsightSeverity.WARNING,
                analysis.invalidAcSectors,
                confirmed = true
            )
        }
        if (analysis.valueBlocks > 0) {
            out += AnalysisInsight(InsightCode.VALUE_BLOCKS_FOUND, InsightSeverity.NEUTRAL, analysis.valueBlocks, confirmed = true)
        }
        if (analysis.history.count > 1) {
            out += AnalysisInsight(InsightCode.HISTORY_OBSERVED, InsightSeverity.NEUTRAL, analysis.history.count, confirmed = true)
        }
        return out
    }

    fun matches(sector: SectorEvidence, filter: EvidenceFilter): Boolean = when (filter) {
        EvidenceFilter.ALL -> true
        EvidenceFilter.READ -> sector.readBlocks > 0
        EvidenceFilter.UNREAD -> sector.unreadBlocks > 0
        EvidenceFilter.UNKNOWN -> sector.unknownBlocks > 0
        EvidenceFilter.ANOMALY -> sector.anomalyBlocks > 0
    }

    /** 筛选并不修改原始分析；返回顺序仍为原始扇区顺序。 */
    fun filterSectors(sectors: List<SectorEvidence>, filter: EvidenceFilter): List<SectorEvidence> =
        if (filter == EvidenceFilter.ALL) sectors else sectors.filter { matches(it, filter) }

    fun countFor(sectors: List<SectorEvidence>, filter: EvidenceFilter): Int =
        sectors.count { matches(it, filter) }

    fun blocksFor(sector: SectorEvidence, filter: EvidenceFilter): List<BlockEvidence> = when (filter) {
        EvidenceFilter.ALL -> sector.blocks
        EvidenceFilter.READ -> sector.blocks.filter { it.evidence == EvidenceKind.READ }
        EvidenceFilter.UNREAD -> sector.blocks.filter { it.evidence == EvidenceKind.UNREAD }
        EvidenceFilter.UNKNOWN -> sector.blocks.filter { it.evidence == EvidenceKind.UNKNOWN }
        EvidenceFilter.ANOMALY -> sector.blocks.filter { it.evidence == EvidenceKind.ANOMALY }
    }

    /** 对来源标题做纯文本清洗，保留原始文件名但不允许换行注入 UI。 */
    fun safeTitle(raw: String, fallback: String = "未命名来源"): String =
        raw.replace('\n', ' ').replace('\r', ' ').trim().take(120).ifEmpty { fallback }
}
