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

enum class ReportType(val code: String, val title: String, val fileStem: String) {
    SINGLE_FILE_ANALYSIS("single_file_analysis", "单文件分析报告", "single-file-analysis"),
    FILE_INTEGRITY("file_integrity", "文件完整性报告", "file-integrity"),
    SNAPSHOT_DIFF("snapshot_diff", "历史快照差异报告", "snapshot-diff"),
    BATCH_STATISTICS("batch_statistics", "批量文件统计报告", "batch-statistics"),
    GROUP_HEALTH("group_health", "资料库分组健康报告", "group-health")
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
    const val PLACEHOLDER = "[已脱敏]"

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
        var out = raw.replace("\r\n", "\n").replace('\r', '\n')
        out = labelledSecret.replace(out) { "${it.groupValues[1]}: $PLACEHOLDER" }
        out = spacedBytes.replace(out, PLACEHOLDER)
        out = contiguousHex.replace(out, PLACEHOLDER)
        // 去掉控制字符，保留换行/制表符，避免报告注入终端或 HTML 控制符。
        return out.filter { it == '\n' || it == '\t' || it.code >= 0x20 }
    }

    fun subject(raw: String, fallback: String = "未命名"): String {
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
    const val CONFIDENTIALITY_NOTICE = "已脱敏 · 仅本地生成 · 不包含原始凭据、完整 UID 或密钥 · 未上传至任何外部服务"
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
        val subject = ReportSanitizer.subject(analysis.fileName, "未命名文件")
        val total = analysis.capacityBlocks
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = "文件概况",
            fields = listOf(
                f("文件名", subject),
                f("文件格式", analysis.format.label),
                f("格式校验", analysis.formatCheck.status.name),
                f("校验说明", analysis.formatCheck.message),
                f("卡型", analysis.cardKindLabel),
                f("文件容量", "${analysis.fileSizeBytes} 字节"),
                f("逻辑容量", "${analysis.capacityBytes} 字节（${analysis.capacityBlocks} 块）"),
                f("扇区数", analysis.sectorCount.toString()),
                f("内容摘要（短）", ReportSanitizer.shortDigest(analysis.contentSha256))
            )
        )
        sections += ReportSection(
            title = "结构与容量统计",
            fields = listOf(
                f("结构可解析", if (analysis.formatCheck.wellFormed) "是" else "否（或未验证）"),
                f("已确认结构异常块", analysis.anomalyBlocks.toString()),
                f("异常/提示总数", analysis.anomalies.size.toString()),
                f("已读取", "${analysis.readBlocks} 块 / ${analysis.readBytes} 字节 / ${percent(analysis.readBlocks, total)}"),
                f("未读取", "${analysis.unreadBlocks} 块 / ${analysis.unreadBytes} 字节 / ${percent(analysis.unreadBlocks, total)}"),
                f("未知（无鉴权/无证据）", "${analysis.unknownBlocks} 块 / ${analysis.unknownBytes} 字节 / ${percent(analysis.unknownBlocks, total)}"),
                f("结构异常", "${analysis.anomalyBlocks} 块 / ${analysis.anomalyBytes} 字节 / ${percent(analysis.anomalyBlocks, total)}"),
                f("健康结论", analysis.health.label)
            ),
            paragraphs = listOf(
                "证据原则：未读取与未知数据不被判定为损坏，也不被推断为已发生变化。只有解析器确认的结构问题才计入异常。"
            )
        )
        if (analysis.sectors.isNotEmpty()) {
            val table = ReportTable(
                headers = listOf("扇区", "容量块", "已读取", "未读取", "未知", "异常"),
                rows = analysis.sectors.map {
                    listOf(
                        "S%02d".format(it.sectorNumber), it.expectedBlocks.toString(), it.readBlocks.toString(),
                        it.unreadBlocks.toString(), it.unknownBlocks.toString(), it.anomalyBlocks.toString()
                    )
                }
            )
            sections += ReportSection(title = "扇区证据分布", table = table)
        }
        if (analysis.format == LocalFileFormat.MCT_DUMP_TEXT) {
            sections += ReportSection(
                title = "M1 只读语义摘要",
                fields = listOf(
                    f("无密钥/无鉴权扇区", analysis.noKeySectors.toString()),
                    f("访问条件受限扇区", analysis.accessRestrictedSectors.toString()),
                    f("访问条件不可解码扇区", analysis.invalidAcSectors.toString()),
                    f("识别到的值块", analysis.valueBlocks.toString()),
                    f("结构备注数", analysis.structure?.notes?.size?.toString() ?: "0")
                ),
                paragraphs = listOf("复用 M1Semantics 与 EditorStructure；本报告不包含块内容、访问条件字节、Key A/B 或 UID。")
            )
        }
        if (analysis.anomalies.isEmpty()) {
            sections += ReportSection(
                title = "异常与提示",
                paragraphs = listOf("未记录到结构异常或解析提示。证据不完整不等同于数据无误，见上方未读取/未知统计。")
            )
        } else {
            sections += ReportSection(
                title = "异常与提示",
                table = ReportTable(
                    headers = listOf("位置", "类型", "确认", "说明"),
                    rows = analysis.anomalies.map { a ->
                        listOf(
                            location(a.sector, a.blockInSector),
                            a.code,
                            if (a.confirmed) "已确认" else "提示（不推断损坏）",
                            ReportSanitizer.text(a.message)
                        )
                    }
                )
            )
        }
        sections += historySection(analysis.history, "历史快照趋势")
        return ReportDocument(
            type = ReportType.SINGLE_FILE_ANALYSIS,
            title = ReportType.SINGLE_FILE_ANALYSIS.title,
            subject = subject,
            generatedAt = generatedAt,
            sections = sections
        )
    }

    private fun historySection(history: HistoryTrend, title: String): ReportSection = ReportSection(
        title = title,
        fields = listOf(
            f("历史快照数量", history.count.toString()),
            f("最早快照时间", history.firstAt?.let { displayTimestamp(it) } ?: "—"),
            f("最新快照时间", history.lastAt?.let { displayTimestamp(it) } ?: "—"),
            f("容量变化（首→末）", history.firstToLastDeltaBytes?.let { "$it 字节" } ?: "证据不足（少于 2 个快照）"),
            f("容量范围", if (history.minBytes != null && history.maxBytes != null) "${history.minBytes}–${history.maxBytes} 字节" else "—")
        ),
        paragraphs = listOf("趋势仅描述已保存快照的数量与容量观察值，不代表未读取区域发生过变化。")
    )

    private fun location(sector: Int?, block: Int?): String = when {
        sector != null && block != null -> "S%02d / B%02d".format(sector, block)
        sector != null -> "S%02d".format(sector)
        block != null -> "B%02d".format(block)
        else -> "文件级"
    }

    // ------------------------------------------------------------------
    // 完整性
    // ------------------------------------------------------------------

    fun fileIntegrity(
        records: List<SnapshotIntegrity>,
        labels: Map<String, String>,
        generatedAt: Long = System.currentTimeMillis()
    ): ReportDocument {
        val ok = records.count { it.status == IntegrityStatus.OK }
        val missing = records.count { it.status == IntegrityStatus.MISSING }
        val mismatch = records.count { it.status == IntegrityStatus.HASH_MISMATCH }
        val unreadable = records.count { it.status == IntegrityStatus.UNREADABLE }
        val issues = records.filter { it.isIssue }
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = "检查摘要",
            fields = listOf(
                f("检查快照总数", records.size.toString()),
                f("摘要一致", ok.toString()),
                f("文件缺失", missing.toString()),
                f("SHA-256 不一致", mismatch.toString()),
                f("无法读取/未验证", unreadable.toString())
            ),
            paragraphs = listOf(
                "检查方法：读取本地快照文件并重新计算 SHA-256，与资料库保存的摘要比较。文件缺失只说明磁盘文件不可用，不推断内容是否损坏。"
            )
        )
        sections += if (issues.isEmpty()) {
            ReportSection(title = "异常明细", paragraphs = listOf("未发现文件缺失、摘要不一致或不可读的快照。"))
        } else {
            ReportSection(
                title = "异常明细",
                table = ReportTable(
                    headers = listOf("资料", "快照", "状态", "预期摘要", "实际摘要"),
                    rows = issues.map { record ->
                        listOf(
                            ReportSanitizer.subject(labels[record.snapshotId] ?: "未知资料"),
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
            subject = "资料库全部 ${records.size} 个快照",
            generatedAt = generatedAt,
            sections = sections
        )
    }

    fun integrityLabel(status: IntegrityStatus): String = when (status) {
        IntegrityStatus.OK -> "摘要一致"
        IntegrityStatus.MISSING -> "文件缺失"
        IntegrityStatus.HASH_MISMATCH -> "SHA-256 不一致"
        IntegrityStatus.UNREADABLE -> "无法读取/未验证"
    }

    // ------------------------------------------------------------------
    // Diff 2.0（脱敏摘要）
    // ------------------------------------------------------------------

    fun diffSummary(
        diff: EditorDiff,
        generatedAt: Long = System.currentTimeMillis(),
        subjectLabel: String? = null
    ): ReportDocument {
        val s = diff.summary
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = "比较对象",
            fields = listOf(
                f("A 侧", diff.oldTitle),
                f("B 侧", diff.newTitle),
                f("A 卡型 / 扇区数", "${diff.oldCardKind.label} / ${diff.oldSectorCount}"),
                f("B 卡型 / 扇区数", "${diff.newCardKind.label} / ${diff.newSectorCount}"),
                f("A 结构完整", if (diff.oldWellFormed) "是" else "否（按容错解析）"),
                f("B 结构完整", if (diff.newWellFormed) "是" else "否（按容错解析）")
            ),
            paragraphs = listOfNotNull(diff.structuralNote?.let { ReportSanitizer.text(it) })
        )
        sections += ReportSection(
            title = "差异汇总",
            fields = listOf(
                f("块总数", s.totalBlocks.toString()),
                f("相同 / 变化 / 未知 / 单侧", "${s.sameBlocks} / ${s.changedBlocks} / ${s.unknownBlocks} / ${s.oneSidedBlocks}"),
                f("扇区总数", s.totalSectors.toString()),
                f("相同 / 变化 / 未知 / 单侧", "${s.sameSectors} / ${s.changedSectors} / ${s.unknownSectors} / ${s.oneSidedSectors}"),
                f("变化字节数", s.changedBytes.toString()),
                f("访问条件变化扇区", s.changedAcSectors.toString()),
                f("值块变化", s.changedValueBlocks.toString())
            ),
            paragraphs = listOf(
                "结论：${if (s.hasChanges) "存在可证实的差异，见下方扇区与块索引。" else "未发现可证实的差异。"}",
                "未知块/扇区表示至少一侧未读取或缺少证据，不参与“已变化”判断，也不被视为损坏。",
                "脱敏说明：本报告仅复用 Diff 2.0 的语义状态；不包含新旧块原始字节、Key A/B、访问条件原始值或 UID。"
            )
        )
        val rows = diff.sectors.mapNotNull { sector ->
            val hasNonSame = sector.blocks.any { it.status != DiffStatus.SAME }
            if (!hasNonSame && !sector.oneSided && sector.trailerStatus == DiffStatus.SAME) return@mapNotNull null
            val status = when {
                sector.oneSided -> "单侧"
                sector.blocks.any { it.status == DiffStatus.CHANGED } ||
                    sector.acChanged || sector.keyChanged || sector.acVerdictChanged == true -> "存在变化"
                sector.blocks.any { it.status == DiffStatus.UNKNOWN } || sector.trailerStatus == DiffStatus.UNKNOWN -> "证据未知"
                else -> "无变化"
            }
            listOf(
                "S%02d".format(sector.sectorNumber),
                status,
                sector.changedBlocks.toString(),
                sector.unknownBlocks.toString(),
                sector.oneSidedBlocks.toString(),
                if (sector.acChanged) "是" else "否",
                if (sector.keyChanged) "是（内容已遮蔽）" else "否"
            )
        }
        sections += ReportSection(
            title = "扇区差异索引",
            table = if (rows.isEmpty()) null else ReportTable(
                headers = listOf("扇区", "状态", "变化块", "未知块", "单侧块", "AC 变化", "密钥标记变化"),
                rows = rows
            ),
            paragraphs = if (rows.isEmpty()) listOf("所有扇区均无可报告的差异或未知证据。") else emptyList()
        )
        return ReportDocument(
            type = ReportType.SNAPSHOT_DIFF,
            title = ReportType.SNAPSHOT_DIFF.title,
            subject = ReportSanitizer.subject(subjectLabel ?: "历史快照 A ↔ B"),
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
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = "资料库总览",
            fields = listOf(
                f("资料总数", stats.totalCards.toString()),
                f("有效资料", stats.activeCards.toString()),
                f("回收站资料", stats.trashCards.toString()),
                f("历史快照总数", stats.totalSnapshots.toString()),
                f("快照逻辑容量", "${stats.totalBytes} 字节"),
                f("收藏资料", stats.favorites.toString()),
                f("分组数量", stats.folders.toString()),
                f("标签数量", stats.tags.toString()),
                f("检测到缺失文件的快照", stats.missingFiles.toString())
            ),
            paragraphs = listOf("容量按已保存快照的逻辑文件大小汇总，不等同于磁盘占用；未读取/未知证据不会计入异常。")
        )
        if (stats.snapshotsByFormat.isNotEmpty()) {
            sections += ReportSection(
                title = "快照格式分布",
                table = ReportTable(
                    headers = listOf("格式", "快照数"),
                    rows = stats.snapshotsByFormat.toSortedMap().map { (format, count) ->
                        listOf(ReportSanitizer.text(format), count.toString())
                    }
                )
            )
        }
        return ReportDocument(
            type = ReportType.BATCH_STATISTICS,
            title = ReportType.BATCH_STATISTICS.title,
            subject = "资料库批量统计",
            generatedAt = generatedAt,
            sections = sections
        )
    }

    fun batchHealth(
        summary: BatchHealthSummary,
        generatedAt: Long = System.currentTimeMillis(),
        groupName: String? = null
    ): ReportDocument {
        val effectiveGroupName = groupName?.takeIf { it.isNotBlank() }
        val isGroup = effectiveGroupName != null
        val sections = ArrayList<ReportSection>()
        sections += ReportSection(
            title = "健康检查汇总",
            fields = listOf(
                f("检查范围", if (isGroup) "资料库分组" else "本地文件/资料库快照批量任务"),
                f("任务条目", summary.total.toString()),
                f("结构完好", summary.healthy.toString()),
                f("证据不完整", summary.partialEvidence.toString()),
                f("存在结构异常", summary.attention.toString()),
                f("格式无效", summary.invalidFormat.toString()),
                f("格式未验证", summary.unverifiedFormat.toString()),
                f("无法读取/分析失败", summary.unreadable.toString()),
                f("逻辑容量合计", "${summary.capacityBlocks * 16L} 字节"),
                f("已读取 / 未读取 / 未知 / 异常块", "${summary.readBlocks} / ${summary.unreadBlocks} / ${summary.unknownBlocks} / ${summary.anomalyBlocks}"),
                f("历史快照观察点", summary.historySnapshots.toString())
            ),
            paragraphs = listOf(
                "健康结论由格式结构与证据完整度共同决定；证据不完整或格式未验证不等同于文件损坏。"
            )
        )
        sections += if (summary.items.isEmpty()) {
            ReportSection(title = "条目明细", paragraphs = listOf("本次任务没有可汇总的条目。"))
        } else {
            ReportSection(
                title = "条目明细",
                table = ReportTable(
                    headers = listOf("资料", "文件", "健康结论", "已读/未读/未知/异常块", "说明"),
                    rows = summary.items.map { item ->
                        val a = item.analysis
                        if (a == null) {
                            listOf(
                                ReportSanitizer.subject(item.cardName),
                                ReportSanitizer.subject(item.fileName),
                                "无法读取",
                                "—",
                                ReportSanitizer.text(item.error ?: "读取或分析失败")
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
            title = if (isGroup) ReportType.GROUP_HEALTH.title else "批量文件健康统计报告",
            subject = ReportSanitizer.subject(effectiveGroupName ?: "本地文件批量健康检查"),
            generatedAt = generatedAt,
            sections = sections
        )
    }

    // ------------------------------------------------------------------
    // 格式渲染
    // ------------------------------------------------------------------

    fun markdown(doc: ReportDocument): String = buildString {
        appendLine("# ${ReportSanitizer.text(doc.title)}")
        appendLine()
        appendLine("> **${ReportSanitizer.subject(doc.subject)}**  ")
        appendLine("> 生成时间：${displayTimestamp(doc.generatedAt)}  ")
        appendLine("> ${ReportSanitizer.text(doc.confidentialityNotice)}")
        appendLine()
        doc.sections.forEach { section ->
            appendLine("## ${ReportSanitizer.text(section.title)}")
            appendLine()
            section.fields.forEach { field ->
                appendLine("- **${ReportSanitizer.text(field.label)}**：${ReportSanitizer.text(field.value)}")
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
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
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
        appendLine("<p class=\"meta\">对象：${esc(doc.subject)}</p>")
        appendLine("<p class=\"meta\">生成时间：${esc(displayTimestamp(doc.generatedAt))}</p>")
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
