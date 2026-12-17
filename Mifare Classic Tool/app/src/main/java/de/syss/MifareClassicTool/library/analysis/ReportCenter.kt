package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.editor.diff.EditorDiff
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * P22.3 专业报告中心（纯 JVM 部分）。
 *
 * 报告只消费已经脱敏/汇总后的模型：
 *  - 文件分析：容量、证据计数、异常索引，不读取或嵌入块内容；
 *  - 完整性：摘要比对结论，不包含凭据；
 *  - Diff 2.0：复用 [EditorDiff] 的摘要与状态，不输出 old/new 原始字节、Key 或 AC；
 *  - 批量统计：聚合数字与名称（名称统一经过脱敏）。
 *
 * 默认脱敏由 [ReportSanitizer] 在模型构建时强制执行，导出器不会接受未脱敏的原始数据。
 * 所有渲染均为本地字符串/字节处理，不发起网络请求。
 */

enum class ReportType(val code: String, val fileStem: String) {
    SINGLE_FILE_ANALYSIS("single_file_analysis", "single-file-analysis"),
    FILE_INTEGRITY("file_integrity", "file-integrity"),
    SNAPSHOT_DIFF("snapshot_diff", "snapshot-diff"),
    BATCH_STATISTICS("batch_statistics", "batch-statistics"),
    GROUP_HEALTH("group_health", "group-health");

    /** 标题随 [Locale.getDefault] 动态本地化；code / fileStem 保持稳定。 */
    val title: String
        get() = ReportTexts.current().reportTitle(this)
}

enum class ReportFormat(val code: String, val mimeType: String, val extension: String) {
    HTML("html", "text/html", "html"),
    PDF("pdf", "application/pdf", "pdf"),
    MARKDOWN("markdown", "text/markdown", "md"),
    JSON("json", "application/json", "json")
}

data class ReportField(val label: String, val value: String)

data class ReportTable(val headers: List<String>, val rows: List<List<String>>)

data class ReportSection(
    val title: String,
    val fields: List<ReportField> = emptyList(),
    val paragraphs: List<String> = emptyList(),
    val table: ReportTable? = null
)

data class ReportDocument(
    val type: ReportType,
    val title: String,
    val subject: String,
    val generatedAt: Long,
    val sections: List<ReportSection>,
    val confidentialityNotice: String = ReportCenter.CONFIDENTIALITY_NOTICE
) {
    fun fileName(format: ReportFormat): String =
        "${type.fileStem}-${ReportCenter.compactTimestamp(generatedAt)}.${format.extension}"
}

data class LibraryStatsSnapshot(
    val totalCards: Int,
    val activeCards: Int,
    val trashCards: Int,
    val totalSnapshots: Int,
    val totalBytes: Long,
    val favorites: Int,
    val folders: Int,
    val tags: Int,
    val missingFiles: Int,
    val snapshotsByFormat: Map<String, Int> = emptyMap()
)

/** 报告脱敏器：比“遮蔽密钥”更保守，任何疑似凭据/完整 UID 的 hex 串都替换为占位符。 */
object ReportSanitizer {
    val PLACEHOLDER: String
        get() = ReportTexts.current().redactedPlaceholder

    // 连续 8+ 位 hex（完整 4 字节 UID 起），或同一分隔符（空格/冒号/连字符）分隔的 4+ 字节序列。
    // 分隔符必须一致，避免把 `2025-01-01 00:00:00` 这类 ISO/UTC 时间戳误判成字节序列。
    private val contiguousHex = Regex("(?i)(?<![0-9a-z])(?:[0-9a-f]{8,})(?![0-9a-z])")
    private val spacedBytes = Regex(
        "(?i)(?<![0-9a-z])(?:(?:[0-9a-f]{2}:){3,}[0-9a-f]{2}|(?:[0-9a-f]{2}-){3,}[0-9a-f]{2}|(?:[0-9a-f]{2} ){3,}[0-9a-f]{2})(?![0-9a-z])"
    )
    private val labelledSecret = Regex(
        "(?i)(?<![0-9a-z_])(uid|key\\s*[ab]?|key|secret|token|password|passwd|credential|pwd)\\s*[:=：]\\s*([^\\s,;，；]+)((?:[ \\t]+[^\\s,;，；]+){0,15})"
    )

    fun text(raw: String): String {
        val placeholder = PLACEHOLDER
        var out = raw.replace("\r\n", "\n").replace('\r', '\n')
        out = labelledSecret.replace(out) { "${it.groupValues[1]}: $placeholder" }
        out = spacedBytes.replace(out, placeholder)
        out = contiguousHex.replace(out, placeholder)
        // 去掉控制字符，保留换行/制表符，避免报告注入终端或 HTML 控制符。
        return out.filter { it == '\n' || it == '\t' || it.code >= 0x20 }
    }

    fun subject(raw: String, fallback: String = ReportTexts.current().unnamed): String {
        val singleLine = text(raw).replace('\n', ' ').replace('\t', ' ').trim()
        return singleLine.ifEmpty { fallback }
    }

    fun shortDigest(sha256: String?): String {
        if (sha256.isNullOrBlank()) return "—"
        // 插入间隔符，避免在展示层被误判为完整 UID/密钥摘要而再次替换。
        return sha256.take(12).chunked(4).joinToString("·") + "…"
    }
}

object ReportCenter {
    val CONFIDENTIALITY_NOTICE: String
        get() = ReportTexts.current().confidentialityNotice
    private const val SCHEMA_VERSION = 1

    fun compactTimestamp(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(epochMs))
    }

    fun displayTimestamp(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(epochMs)) + " UTC"
    }

    private fun f(label: String, value: String): ReportField =
        ReportField(label, ReportSanitizer.text(value))

    private fun percent(part: Int, total: Int): String =
        if (total <= 0) "0.0%" else String.format(Locale.ROOT, "%.1f%%", part * 100.0 / total)

    // ------------------------------------------------------------------
    // 单文件分析
    // ------------------------------------------------------------------

    fun singleFileAnalysis(analysis: FileAnalysis, generatedAt: Long = System.currentTimeMillis()): ReportDocument {
        val t = ReportTexts.current()
        val subject = ReportSanitizer.subject(analysis.fileName, t.unnamedFile)
        val total = analysis.capacityBlocks
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = t.overviewSectionTitle,
            fields = listOf(
                f(t.fileNameLabel, subject),
                f(t.fileFormatLabel, analysis.format.label),
                f(t.formatCheckLabel, analysis.formatCheck.status.name),
                f(t.validationNotesLabel, analysis.formatCheck.message),
                f(t.cardTypeLabel, analysis.cardKindLabel),
                f(t.fileSizeLabel, t.bytes(analysis.fileSizeBytes)),
                f(t.logicalCapacityLabel, t.logicalCapacity(analysis.capacityBytes, analysis.capacityBlocks)),
                f(t.sectorCountLabel, analysis.sectorCount.toString()),
                f(t.contentDigestShortLabel, ReportSanitizer.shortDigest(analysis.contentSha256))
            )
        )
        sections += ReportSection(
            title = t.structureCapacitySectionTitle,
            fields = listOf(
                f(t.structurallyParsableLabel, if (analysis.formatCheck.wellFormed) t.yesLabel else t.noOrUnverified),
                f(t.confirmedAnomalyBlocksLabel, analysis.anomalyBlocks.toString()),
                f(t.anomalyNoticeTotalLabel, analysis.anomalies.size.toString()),
                f(t.readBlocksLabel, "${t.blocks(analysis.readBlocks.toLong())} / ${t.bytes(analysis.readBytes.toLong())} / ${percent(analysis.readBlocks, total)}"),
                f(t.unreadBlocksLabel, "${t.blocks(analysis.unreadBlocks.toLong())} / ${t.bytes(analysis.unreadBytes.toLong())} / ${percent(analysis.unreadBlocks, total)}"),
                f(t.unknownBlocksLabel, "${t.blocks(analysis.unknownBlocks.toLong())} / ${t.bytes(analysis.unknownBytes.toLong())} / ${percent(analysis.unknownBlocks, total)}"),
                f(t.structuralAnomaliesLabel, "${t.blocks(analysis.anomalyBlocks.toLong())} / ${t.bytes(analysis.anomalyBytes.toLong())} / ${percent(analysis.anomalyBlocks, total)}"),
                f(t.healthConclusionLabel, analysis.health.label)
            ),
            paragraphs = listOf(
                t.evidencePrincipleParagraph
            )
        )
        if (analysis.sectors.isNotEmpty()) {
            val table = ReportTable(
                headers = listOf(
                    t.sectorTableSectorHeader, t.sectorCapacityBlocksHeader, t.sectorReadHeader,
                    t.sectorUnreadHeader, t.sectorUnknownHeader, t.sectorAnomalyHeader
                ),
                rows = analysis.sectors.map {
                    listOf(
                        "S%02d".format(it.sectorNumber), it.expectedBlocks.toString(), it.readBlocks.toString(),
                        it.unreadBlocks.toString(), it.unknownBlocks.toString(), it.anomalyBlocks.toString()
                    )
                }
            )
            sections += ReportSection(title = t.sectorEvidenceSectionTitle, table = table)
        }
        if (analysis.format == LocalFileFormat.MCT_DUMP_TEXT) {
            sections += ReportSection(
                title = t.m1SummarySectionTitle,
                fields = listOf(
                    f(t.noKeySectorsLabel, analysis.noKeySectors.toString()),
                    f(t.accessRestrictedSectorsLabel, analysis.accessRestrictedSectors.toString()),
                    f(t.invalidAcSectorsLabel, analysis.invalidAcSectors.toString()),
                    f(t.valueBlocksLabel, analysis.valueBlocks.toString()),
                    f(t.structureNotesCountLabel, analysis.structure?.notes?.size?.toString() ?: "0")
                ),
                paragraphs = listOf(t.m1SemanticsParagraph)
            )
        }
        if (analysis.anomalies.isEmpty()) {
            sections += ReportSection(
                title = t.anomaliesNoticesSectionTitle,
                paragraphs = listOf(t.noAnomaliesParagraph)
            )
        } else {
            sections += ReportSection(
                title = t.anomaliesNoticesSectionTitle,
                table = ReportTable(
                    headers = listOf(
                        t.anomalyTableLocationHeader, t.anomalyTableTypeHeader,
                        t.anomalyTableConfirmedHeader, t.anomalyTableDescriptionHeader
                    ),
                    rows = analysis.anomalies.map { a ->
                        listOf(
                            location(a.sector, a.blockInSector),
                            a.code,
                            if (a.confirmed) t.confirmedLabel else t.noticeNoDamage,
                            ReportSanitizer.text(a.message)
                        )
                    }
                )
            )
        }
        sections += historySection(analysis.history, t.historyTrendTitle)
        return ReportDocument(
            type = ReportType.SINGLE_FILE_ANALYSIS,
            title = ReportType.SINGLE_FILE_ANALYSIS.title,
            subject = subject,
            generatedAt = generatedAt,
            sections = sections
        )
    }

    private fun historySection(history: HistoryTrend, title: String): ReportSection {
        val t = ReportTexts.current()
        val minBytes = history.minBytes
        val maxBytes = history.maxBytes
        return ReportSection(
            title = title,
            fields = listOf(
                f(t.historyCountLabel, history.count.toString()),
                f(t.earliestSnapshotLabel, history.firstAt?.let { displayTimestamp(it) } ?: "—"),
                f(t.latestSnapshotLabel, history.lastAt?.let { displayTimestamp(it) } ?: "—"),
                f(t.capacityChangeLabel, history.firstToLastDeltaBytes?.let { t.bytes(it) } ?: t.insufficientEvidenceHistory),
                f(t.capacityRangeLabel, if (minBytes != null && maxBytes != null) t.bytesRange(minBytes, maxBytes) else "—")
            ),
            paragraphs = listOf(t.historyTrendParagraph)
        )
    }

    private fun location(sector: Int?, block: Int?): String = when {
        sector != null && block != null -> "S%02d / B%02d".format(sector, block)
        sector != null -> "S%02d".format(sector)
        block != null -> "B%02d".format(block)
        else -> ReportTexts.current().fileLevel
    }

    // ------------------------------------------------------------------
    // 完整性
    // ------------------------------------------------------------------

    fun fileIntegrity(
        records: List<SnapshotIntegrity>,
        labels: Map<String, String>,
        generatedAt: Long = System.currentTimeMillis()
    ): ReportDocument {
        val t = ReportTexts.current()
        val ok = records.count { it.status == IntegrityStatus.OK }
        val missing = records.count { it.status == IntegrityStatus.MISSING }
        val mismatch = records.count { it.status == IntegrityStatus.HASH_MISMATCH }
        val unreadable = records.count { it.status == IntegrityStatus.UNREADABLE }
        val issues = records.filter { it.isIssue }
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = t.checkSummarySectionTitle,
            fields = listOf(
                f(t.totalSnapshotsCheckedLabel, records.size.toString()),
                f(t.digestMatchLabel, ok.toString()),
                f(t.fileMissingLabel, missing.toString()),
                f(t.sha256MismatchLabel, mismatch.toString()),
                f(t.unreadableUnverifiedLabel, unreadable.toString())
            ),
            paragraphs = listOf(
                t.integrityMethodParagraph
            )
        )
        sections += if (issues.isEmpty()) {
            ReportSection(title = t.issueDetailsSectionTitle, paragraphs = listOf(t.noIntegrityIssuesParagraph))
        } else {
            ReportSection(
                title = t.issueDetailsSectionTitle,
                table = ReportTable(
                    headers = listOf(
                        t.integrityTableItemHeader, t.integrityTableSnapshotHeader, t.integrityTableStatusHeader,
                        t.integrityTableExpectedHeader, t.integrityTableActualHeader
                    ),
                    rows = issues.map { record ->
                        listOf(
                            ReportSanitizer.subject(labels[record.snapshotId] ?: t.unknownItem),
                            ReportSanitizer.text(record.snapshotId.take(8)),
                            integrityLabel(record.status),
                            ReportSanitizer.shortDigest(record.expectedSha256),
                            ReportSanitizer.shortDigest(record.actualSha256)
                        )
                    }
                )
            )
        }
        return ReportDocument(
            type = ReportType.FILE_INTEGRITY,
            title = ReportType.FILE_INTEGRITY.title,
            subject = t.allSnapshotsSubject(records.size),
            generatedAt = generatedAt,
            sections = sections
        )
    }

    fun integrityLabel(status: IntegrityStatus): String {
        val t = ReportTexts.current()
        return when (status) {
            IntegrityStatus.OK -> t.digestMatchLabel
            IntegrityStatus.MISSING -> t.fileMissingLabel
            IntegrityStatus.HASH_MISMATCH -> t.sha256MismatchLabel
            IntegrityStatus.UNREADABLE -> t.unreadableUnverifiedLabel
        }
    }

    // ------------------------------------------------------------------
    // Diff 2.0（脱敏摘要）
    // ------------------------------------------------------------------

    fun diffSummary(
        diff: EditorDiff,
        generatedAt: Long = System.currentTimeMillis(),
        subjectLabel: String? = null
    ): ReportDocument {
        val t = ReportTexts.current()
        val s = diff.summary
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = t.comparisonTargetsSectionTitle,
            fields = listOf(
                f(t.sideALabel, diff.oldTitle),
                f(t.sideBLabel, diff.newTitle),
                f(t.sideACardTypeSectorCountLabel, "${diff.oldCardKind.label} / ${diff.oldSectorCount}"),
                f(t.sideBCardTypeSectorCountLabel, "${diff.newCardKind.label} / ${diff.newSectorCount}"),
                f(t.sideAStructurallyCompleteLabel, if (diff.oldWellFormed) t.yesLabel else t.noTolerant),
                f(t.sideBStructurallyCompleteLabel, if (diff.newWellFormed) t.yesLabel else t.noTolerant)
            ),
            paragraphs = listOfNotNull(diff.structuralNote?.let { ReportSanitizer.text(it) })
        )
        sections += ReportSection(
            title = t.diffSummarySectionTitle,
            fields = listOf(
                f(t.totalBlocksLabel, s.totalBlocks.toString()),
                f(t.sameChangedUnknownOneSidedLabel, "${s.sameBlocks} / ${s.changedBlocks} / ${s.unknownBlocks} / ${s.oneSidedBlocks}"),
                f(t.totalSectorsLabel, s.totalSectors.toString()),
                f(t.sameChangedUnknownOneSidedLabel, "${s.sameSectors} / ${s.changedSectors} / ${s.unknownSectors} / ${s.oneSidedSectors}"),
                f(t.changedBytesLabel, s.changedBytes.toString()),
                f(t.changedAcSectorsLabel, s.changedAcSectors.toString()),
                f(t.changedValueBlocksLabel, s.changedValueBlocks.toString())
            ),
            paragraphs = listOf(
                "${t.conclusionPrefix}${if (s.hasChanges) t.conclusionChanged else t.conclusionUnchanged}",
                t.unknownDiffParagraph,
                t.diffRedactionParagraph
            )
        )
        val rows = diff.sectors.mapNotNull { sector ->
            val hasNonSame = sector.blocks.any { it.status != DiffStatus.SAME }
            if (!hasNonSame && !sector.oneSided && sector.trailerStatus == DiffStatus.SAME) return@mapNotNull null
            val status = when {
                sector.oneSided -> t.sideOneSided
                sector.blocks.any { it.status == DiffStatus.CHANGED } ||
                    sector.acChanged || sector.keyChanged || sector.acVerdictChanged == true -> t.sectorStatusChanged
                sector.blocks.any { it.status == DiffStatus.UNKNOWN } || sector.trailerStatus == DiffStatus.UNKNOWN -> t.sectorStatusUnknown
                else -> t.sectorStatusUnchanged
            }
            listOf(
                "S%02d".format(sector.sectorNumber),
                status,
                sector.changedBlocks.toString(),
                sector.unknownBlocks.toString(),
                sector.oneSidedBlocks.toString(),
                if (sector.acChanged) t.yesLabel else t.noLabel,
                if (sector.keyChanged) t.maskedYes else t.noLabel
            )
        }
        sections += ReportSection(
            title = t.sectorDiffIndexSectionTitle,
            table = if (rows.isEmpty()) null else ReportTable(
                headers = listOf(
                    t.sectorDiffSectorHeader, t.sectorDiffStatusHeader, t.sectorDiffChangedBlocksHeader,
                    t.sectorDiffUnknownBlocksHeader, t.sectorDiffOneSidedBlocksHeader,
                    t.sectorDiffAcChangedHeader, t.sectorDiffKeyMarkerHeader
                ),
                rows = rows
            ),
            paragraphs = if (rows.isEmpty()) listOf(t.noDiffParagraph) else emptyList()
        )
        return ReportDocument(
            type = ReportType.SNAPSHOT_DIFF,
            title = ReportType.SNAPSHOT_DIFF.title,
            subject = ReportSanitizer.subject(subjectLabel ?: t.defaultDiffSubject),
            generatedAt = generatedAt,
            sections = sections
        )
    }

    // ------------------------------------------------------------------
    // 批量/分组统计
    // ------------------------------------------------------------------

    fun batchLibraryStatistics(
        stats: LibraryStatsSnapshot,
        generatedAt: Long = System.currentTimeMillis()
    ): ReportDocument {
        val t = ReportTexts.current()
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = t.libraryOverviewSectionTitle,
            fields = listOf(
                f(t.totalItemsLabel, stats.totalCards.toString()),
                f(t.activeItemsLabel, stats.activeCards.toString()),
                f(t.trashItemsLabel, stats.trashCards.toString()),
                f(t.totalHistorySnapshotsLabel, stats.totalSnapshots.toString()),
                f(t.snapshotLogicalCapacityLabel, t.bytes(stats.totalBytes)),
                f(t.favoriteItemsLabel, stats.favorites.toString()),
                f(t.groupCountLabel, stats.folders.toString()),
                f(t.tagCountLabel, stats.tags.toString()),
                f(t.missingFileSnapshotsLabel, stats.missingFiles.toString())
            ),
            paragraphs = listOf(t.capacityOverviewParagraph)
        )
        if (stats.snapshotsByFormat.isNotEmpty()) {
            sections += ReportSection(
                title = t.snapshotFormatDistributionTitle,
                table = ReportTable(
                    headers = listOf(t.formatHeader, t.snapshotCountHeader),
                    rows = stats.snapshotsByFormat.toSortedMap().map { (format, count) ->
                        listOf(ReportSanitizer.text(format), count.toString())
                    }
                )
            )
        }
        return ReportDocument(
            type = ReportType.BATCH_STATISTICS,
            title = ReportType.BATCH_STATISTICS.title,
            subject = t.libraryBatchStatsSubject,
            generatedAt = generatedAt,
            sections = sections
        )
    }

    fun batchHealth(
        summary: BatchHealthSummary,
        generatedAt: Long = System.currentTimeMillis(),
        groupName: String? = null
    ): ReportDocument {
        val t = ReportTexts.current()
        val effectiveGroupName = groupName?.takeIf { it.isNotBlank() }
        val isGroup = effectiveGroupName != null
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = t.healthCheckSummaryTitle,
            fields = listOf(
                f(t.checkScopeLabel, if (isGroup) t.scopeGroupLabel else t.scopeLocalBatchLabel),
                f(t.taskItemsLabel, summary.total.toString()),
                f(t.structurallyHealthyLabel, summary.healthy.toString()),
                f(t.incompleteEvidenceLabel, summary.partialEvidence.toString()),
                f(t.structuralAnomaliesPresentLabel, summary.attention.toString()),
                f(t.invalidFormatLabel, summary.invalidFormat.toString()),
                f(t.unverifiedFormatLabel, summary.unverifiedFormat.toString()),
                f(t.unreadableAnalysisFailedLabel, summary.unreadable.toString()),
                f(t.totalLogicalCapacityLabel, t.bytes(summary.capacityBlocks * 16L)),
                f(t.readUnreadUnknownAnomalyBlocksLabel, "${summary.readBlocks} / ${summary.unreadBlocks} / ${summary.unknownBlocks} / ${summary.anomalyBlocks}"),
                f(t.historyObservationPointsLabel, summary.historySnapshots.toString())
            ),
            paragraphs = listOf(
                t.healthConclusionParagraph
            )
        )
        sections += if (summary.items.isEmpty()) {
            ReportSection(title = t.itemDetailsTitle, paragraphs = listOf(t.noTaskItemsParagraph))
        } else {
            ReportSection(
                title = t.itemDetailsTitle,
                table = ReportTable(
                    headers = listOf(
                        t.itemTableItemHeader, t.itemTableFileHeader, t.itemTableHealthHeader,
                        t.itemTableBlocksHeader, t.itemTableDescriptionHeader
                    ),
                    rows = summary.items.map { item ->
                        val a = item.analysis
                        if (a == null) {
                            listOf(
                                ReportSanitizer.subject(item.cardName),
                                ReportSanitizer.subject(item.fileName),
                                t.unreadableLabel,
                                "—",
                                ReportSanitizer.text(item.error ?: t.readOrAnalysisFailed)
                            )
                        } else {
                            listOf(
                                ReportSanitizer.subject(item.cardName),
                                ReportSanitizer.subject(item.fileName),
                                a.health.label,
                                "${a.readBlocks}/${a.unreadBlocks}/${a.unknownBlocks}/${a.anomalyBlocks}",
                                ReportSanitizer.subject(a.formatCheck.message)
                            )
                        }
                    }
                )
            )
        }
        val type = if (isGroup) ReportType.GROUP_HEALTH else ReportType.BATCH_STATISTICS
        return ReportDocument(
            type = type,
            title = if (isGroup) ReportType.GROUP_HEALTH.title else t.reportTitleBatchHealth,
            subject = ReportSanitizer.subject(effectiveGroupName ?: t.localBatchHealthSubject),
            generatedAt = generatedAt,
            sections = sections
        )
    }

    // ------------------------------------------------------------------
    // 格式渲染
    // ------------------------------------------------------------------

    fun markdown(doc: ReportDocument): String = buildString {
        val t = ReportTexts.current()
        appendLine("# ${ReportSanitizer.text(doc.title)}")
        appendLine()
        appendLine("> **${ReportSanitizer.subject(doc.subject)}**  ")
        appendLine("> ${t.generatedAtLabel}${displayTimestamp(doc.generatedAt)}  ")
        appendLine("> ${ReportSanitizer.text(doc.confidentialityNotice)}")
        appendLine()
        doc.sections.forEach { section ->
            appendLine("## ${ReportSanitizer.text(section.title)}")
            appendLine()
            section.fields.forEach { field ->
                appendLine("- **${ReportSanitizer.text(field.label)}**${t.fieldSeparator}${ReportSanitizer.text(field.value)}")
            }
            if (section.fields.isNotEmpty()) appendLine()
            section.paragraphs.forEach { paragraph ->
                appendLine(ReportSanitizer.text(paragraph))
                appendLine()
            }
            section.table?.let { table ->
                appendLine("| " + table.headers.joinToString(" | ") { mdCell(it) } + " |")
                appendLine("| " + table.headers.joinToString(" | ") { "---" } + " |")
                table.rows.forEach { row ->
                    appendLine("| " + row.joinToString(" | ") { mdCell(it) } + " |")
                }
                appendLine()
            }
        }
        appendLine("---")
        appendLine("*${ReportSanitizer.text(doc.confidentialityNotice)}*")
    }

    private fun mdCell(raw: String): String =
        ReportSanitizer.text(raw).replace("|", "\\|").replace("\n", "<br>")

    fun html(doc: ReportDocument): String = buildString {
        val t = ReportTexts.current()
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"${t.htmlLang}\"><head><meta charset=\"utf-8\">")
        appendLine("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        appendLine("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">")
        appendLine("<title>${esc(doc.title)}</title>")
        appendLine(
            "<style>" +
                ":root{color-scheme:light dark;--bg:#f5f7fb;--card:#fff;--fg:#182033;--muted:#5d667a;--line:#dbe1ec;--accent:#2457c5}" +
                "@media(prefers-color-scheme:dark){:root{--bg:#0e131d;--card:#171f2d;--fg:#eef2fa;--muted:#a8b2c5;--line:#2c384d;--accent:#8ab4ff}}" +
                "*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:15px/1.65 system-ui,-apple-system,'Segoe UI','Noto Sans SC',sans-serif}" +
                "main{max-width:980px;margin:0 auto;padding:28px 18px 48px}article{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:28px}" +
                "h1{margin:0 0 8px;font-size:28px;line-height:1.25}h2{margin:28px 0 12px;padding-bottom:6px;border-bottom:2px solid var(--accent);font-size:19px}" +
                ".meta{color:var(--muted);font-size:13px;margin:0 0 4px}.notice{padding:10px 12px;border-radius:8px;border:1px solid var(--line);background:color-mix(in srgb,var(--accent) 8%,transparent);font-size:13px;margin:16px 0 22px}" +
                "dl{display:grid;grid-template-columns:minmax(140px,220px) 1fr;gap:0;margin:0;border:1px solid var(--line);border-radius:8px;overflow:hidden}" +
                "dt,dd{margin:0;padding:8px 11px;border-bottom:1px solid var(--line);overflow-wrap:anywhere}dt{color:var(--muted);font-weight:600;background:color-mix(in srgb,var(--fg) 4%,transparent)}" +
                "p{margin:10px 0;overflow-wrap:anywhere}.table-wrap{overflow-x:auto;border:1px solid var(--line);border-radius:8px}table{border-collapse:collapse;width:100%;font-size:13px}" +
                "th,td{padding:8px 10px;border-bottom:1px solid var(--line);text-align:left;vertical-align:top;overflow-wrap:anywhere}th{background:color-mix(in srgb,var(--accent) 12%,transparent);font-weight:700}tr:last-child td{border-bottom:0}" +
                "footer{margin-top:26px;padding-top:12px;border-top:1px solid var(--line);color:var(--muted);font-size:12px}" +
                "@media(max-width:560px){main{padding:12px}article{padding:18px}dl{grid-template-columns:1fr}dt{border-bottom:0;padding-bottom:2px}dd{padding-top:2px}}" +
                "@media print{body{background:#fff}main{padding:0;max-width:none}article{border:0;padding:0}th{background:#eee}h2{break-after:avoid}tr{break-inside:avoid}}" +
                "</style></head><body><main><article>")
        appendLine("<h1>${esc(doc.title)}</h1>")
        appendLine("<p class=\"meta\">${t.subjectLabel}${esc(doc.subject)}</p>")
        appendLine("<p class=\"meta\">${t.generatedAtLabel}${esc(displayTimestamp(doc.generatedAt))}</p>")
        appendLine("<div class=\"notice\" role=\"note\">${esc(doc.confidentialityNotice)}</div>")
        doc.sections.forEach { section ->
            appendLine("<section><h2>${esc(section.title)}</h2>")
            if (section.fields.isNotEmpty()) {
                appendLine("<dl>")
                section.fields.forEach { field ->
                    appendLine("<dt>${escMultiline(field.label)}</dt><dd>${escMultiline(field.value)}</dd>")
                }
                appendLine("</dl>")
            }
            section.paragraphs.forEach { paragraph ->
                appendLine("<p>${escMultiline(paragraph)}</p>")
            }
            section.table?.let { table ->
                appendLine("<div class=\"table-wrap\"><table><thead><tr>")
                table.headers.forEach { appendLine("<th scope=\"col\">${escMultiline(it)}</th>") }
                appendLine("</tr></thead><tbody>")
                table.rows.forEach { row ->
                    appendLine("<tr>" + row.joinToString("") { "<td>${escMultiline(it)}</td>" } + "</tr>")
                }
                appendLine("</tbody></table></div>")
            }
            appendLine("</section>")
        }
        appendLine("<footer>${esc(doc.confidentialityNotice)}</footer>")
        appendLine("</article></main></body></html>")
    }

    private fun esc(raw: String): String = ReportSanitizer.text(raw)
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun escMultiline(raw: String): String = esc(raw).replace("\n", "<br>")

    fun json(doc: ReportDocument): String = buildString {
        appendLine("{")
        appendLine("  \"schemaVersion\": $SCHEMA_VERSION,")
        appendLine("  \"type\": ${jsonString(doc.type.code)},")
        appendLine("  \"title\": ${jsonString(ReportSanitizer.text(doc.title))},")
        appendLine("  \"subject\": ${jsonString(ReportSanitizer.subject(doc.subject))},")
        appendLine("  \"generatedAt\": ${doc.generatedAt},")
        appendLine("  \"generatedAtUtc\": ${jsonString(displayTimestamp(doc.generatedAt))},")
        appendLine("  \"redacted\": true,")
        appendLine("  \"confidentialityNotice\": ${jsonString(ReportSanitizer.text(doc.confidentialityNotice))},")
        appendLine("  \"sections\": [")
        doc.sections.forEachIndexed { si, section ->
            appendLine("    {")
            appendLine("      \"title\": ${jsonString(ReportSanitizer.text(section.title))},")
            appendLine("      \"fields\": [")
            section.fields.forEachIndexed { fi, field ->
                appendLine(
                    "        {\"label\": ${jsonString(ReportSanitizer.text(field.label))}, \"value\": ${jsonString(ReportSanitizer.text(field.value))}}" +
                        if (fi < section.fields.lastIndex) "," else ""
                )
            }
            appendLine("      ],")
            appendLine("      \"paragraphs\": [")
            section.paragraphs.forEachIndexed { pi, paragraph ->
                appendLine("        ${jsonString(ReportSanitizer.text(paragraph))}" + if (pi < section.paragraphs.lastIndex) "," else "")
            }
            appendLine("      ],")
            val table = section.table
            if (table == null) {
                appendLine("      \"table\": null")
            } else {
                appendLine("      \"table\": {")
                appendLine("        \"headers\": [${table.headers.joinToString(", ") { jsonString(ReportSanitizer.text(it)) }}],")
                appendLine("        \"rows\": [")
                table.rows.forEachIndexed { ri, row ->
                    appendLine("          [${row.joinToString(", ") { jsonString(ReportSanitizer.text(it)) }}]" + if (ri < table.rows.lastIndex) "," else "")
                }
                appendLine("        ]")
                appendLine("      }")
            }
            appendLine("    }" + if (si < doc.sections.lastIndex) "," else "")
        }
        appendLine("  ]")
        appendLine("}")
    }

    private fun jsonString(raw: String): String = buildString {
        append('"')
        raw.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
