package de.syss.MifareClassicTool.library.analysis

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** P23.3：报告按默认 Locale 输出简体中文、繁体中文（台灣用語）或英文。 */
class ReportLocalizationTest {
    private lateinit var originalLocale: Locale

    @Before
    fun rememberDefaultLocale() {
        originalLocale = Locale.getDefault()
    }

    @After
    fun restoreDefaultLocale() {
        Locale.setDefault(originalLocale)
    }

    private fun withLocale(languageTag: String, block: () -> Unit) {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag(languageTag))
        try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }

    private data class Expected(
        val languageTag: String,
        val textLocale: Locale,
        val htmlLang: String,
        val reportTitles: List<String>,
        val batchHealthTitle: String,
        val notice: String,
        val unnamed: String,
        val placeholder: String,
        val overviewTitle: String,
        val fileNameLabel: String,
        val fileFormatLabel: String,
        val formatCheckLabel: String,
        val logicalCapacityLabel: String,
        val capacityValue: String,
        val integritySectionTitle: String,
        val integrityTotalLabel: String,
        val integrityMatchLabel: String,
        val integritySubject: String,
        val diffTargetsTitle: String,
        val sideALabel: String,
        val statsOverviewTitle: String,
        val statsTotalLabel: String,
        val statsCapacityLabel: String,
        val statsCapacityValue: String,
        val healthSummaryTitle: String,
        val healthScopeLabel: String,
        val healthScopeLocal: String,
        val healthScopeGroup: String,
        val itemDetailsTitle: String,
        val unreadableLabel: String,
        val readFailedLabel: String,
        val generatedLabel: String,
        val subjectLabel: String,
        val fieldSeparator: String
    )

    private val expectedLanguages = listOf(
        Expected(
            languageTag = "zh-CN",
            textLocale = Locale.SIMPLIFIED_CHINESE,
            htmlLang = "zh-CN",
            reportTitles = listOf("单文件分析报告", "文件完整性报告", "历史快照差异报告", "批量文件统计报告", "资料库分组健康报告"),
            batchHealthTitle = "批量文件健康统计报告",
            notice = "已脱敏 · 仅本地生成 · 不包含原始凭据、完整 UID 或密钥 · 未上传至任何外部服务",
            unnamed = "未命名",
            placeholder = "[已脱敏]",
            overviewTitle = "文件概况",
            fileNameLabel = "文件名",
            fileFormatLabel = "文件格式",
            formatCheckLabel = "格式校验",
            logicalCapacityLabel = "逻辑容量",
            capacityValue = "1024 字节（64 块）",
            integritySectionTitle = "检查摘要",
            integrityTotalLabel = "检查快照总数",
            integrityMatchLabel = "摘要一致",
            integritySubject = "资料库全部 1 个快照",
            diffTargetsTitle = "比较对象",
            sideALabel = "A 侧",
            statsOverviewTitle = "资料库总览",
            statsTotalLabel = "资料总数",
            statsCapacityLabel = "快照逻辑容量",
            statsCapacityValue = "4096 字节",
            healthSummaryTitle = "健康检查汇总",
            healthScopeLabel = "检查范围",
            healthScopeLocal = "本地文件/资料库快照批量任务",
            healthScopeGroup = "资料库分组",
            itemDetailsTitle = "条目明细",
            unreadableLabel = "无法读取",
            readFailedLabel = "读取或分析失败",
            generatedLabel = "生成时间：",
            subjectLabel = "对象：",
            fieldSeparator = "："
        ),
        Expected(
            languageTag = "zh-TW",
            textLocale = Locale.TRADITIONAL_CHINESE,
            htmlLang = "zh-TW",
            reportTitles = listOf("單檔案分析報告", "檔案完整性報告", "歷史快照差異報告", "批次檔案統計報告", "資料庫分組健康報告"),
            batchHealthTitle = "批次檔案健康統計報告",
            notice = "已脫敏 · 僅本機產生 · 不包含原始憑證、完整 UID 或金鑰 · 未上傳至任何外部服務",
            unnamed = "未命名",
            placeholder = "[已脫敏]",
            overviewTitle = "檔案概況",
            fileNameLabel = "檔案名稱",
            fileFormatLabel = "檔案格式",
            formatCheckLabel = "格式驗證",
            logicalCapacityLabel = "邏輯容量",
            capacityValue = "1024 位元組（64 區塊）",
            integritySectionTitle = "檢查摘要",
            integrityTotalLabel = "檢查快照總數",
            integrityMatchLabel = "摘要一致",
            integritySubject = "資料庫全部 1 個快照",
            diffTargetsTitle = "比較對象",
            sideALabel = "A 側",
            statsOverviewTitle = "資料庫總覽",
            statsTotalLabel = "資料總數",
            statsCapacityLabel = "快照邏輯容量",
            statsCapacityValue = "4096 位元組",
            healthSummaryTitle = "健康檢查彙總",
            healthScopeLabel = "檢查範圍",
            healthScopeLocal = "本機檔案/資料庫快照批次任務",
            healthScopeGroup = "資料庫分組",
            itemDetailsTitle = "條目明細",
            unreadableLabel = "無法讀取",
            readFailedLabel = "讀取或分析失敗",
            generatedLabel = "產生時間：",
            subjectLabel = "對象：",
            fieldSeparator = "："
        ),
        Expected(
            languageTag = "en-US",
            textLocale = Locale.US,
            htmlLang = "en",
            reportTitles = listOf(
                "Single-File Analysis Report",
                "File Integrity Report",
                "Historical Snapshot Difference Report",
                "Batch File Statistics Report",
                "Library Group Health Report"
            ),
            batchHealthTitle = "Batch File Health Statistics Report",
            notice = "Redacted · Generated locally only · No raw credentials, full UID, or keys · Not uploaded to any external service",
            unnamed = "Unnamed",
            placeholder = "[Redacted]",
            overviewTitle = "File Overview",
            fileNameLabel = "File Name",
            fileFormatLabel = "File Format",
            formatCheckLabel = "Format Check",
            logicalCapacityLabel = "Logical Capacity",
            capacityValue = "1024 bytes (64 blocks)",
            integritySectionTitle = "Check Summary",
            integrityTotalLabel = "Total Snapshots Checked",
            integrityMatchLabel = "Digest Match",
            integritySubject = "All 1 snapshots in the library",
            diffTargetsTitle = "Comparison Targets",
            sideALabel = "Side A",
            statsOverviewTitle = "Library Overview",
            statsTotalLabel = "Total Items",
            statsCapacityLabel = "Snapshot Logical Capacity",
            statsCapacityValue = "4096 bytes",
            healthSummaryTitle = "Health Check Summary",
            healthScopeLabel = "Check Scope",
            healthScopeLocal = "Local file / library snapshot batch job",
            healthScopeGroup = "Library group",
            itemDetailsTitle = "Item Details",
            unreadableLabel = "Unreadable",
            readFailedLabel = "Read or analysis failed",
            generatedLabel = "Generated: ",
            subjectLabel = "Subject: ",
            fieldSeparator = ": "
        )
    )

    private fun section(doc: ReportDocument, title: String): ReportSection =
        doc.sections.first { it.title == title }

    private fun field(section: ReportSection, label: String): String =
        section.fields.first { it.label == label }.value

    @Test
    fun localeVariants_resolveToExpectedReportLanguage() {
        val simplified = listOf("zh", "zh-CN", "zh-Hans", "zh-Hans-CN", "zh-SG")
        val traditional = listOf("zh-TW", "zh-Hant", "zh-Hant-TW", "zh-HK", "zh-MO")
        val english = listOf("en", "en-US", "en-GB", "ja-JP", "fr-FR", "und")
        simplified.forEach {
            assertEquals(it, ReportLanguage.SIMPLIFIED, resolveReportLanguage(Locale.forLanguageTag(it)))
        }
        traditional.forEach {
            assertEquals(it, ReportLanguage.TRADITIONAL_TAIWAN, resolveReportLanguage(Locale.forLanguageTag(it)))
        }
        english.forEach {
            assertEquals(it, ReportLanguage.ENGLISH, resolveReportLanguage(Locale.forLanguageTag(it)))
        }
        withLocale("zh-TW") {
            assertEquals("zh-TW", ReportTexts.current().htmlLang)
        }
    }

    @Test
    fun buildersAndRenderers_useLocalizedTitlesLabelsUnitsAndNotices() {
        val generatedAt = AnalysisTestFixtures.GENERATED_AT
        val analysis = LocalFileAnalyzer.analyze("sample.dump", AnalysisTestFixtures.valid1kBytes())
        expectedLanguages.forEach { expected ->
            withLocale(expected.languageTag) {
                assertEquals(ReportType.values().map { it.title }, expected.reportTitles)
                assertEquals(expected.notice, ReportCenter.CONFIDENTIALITY_NOTICE)
                assertEquals(expected.unnamed, ReportSanitizer.subject(" \t "))
                assertEquals("UID: ${expected.placeholder}", ReportSanitizer.text("UID: 04A1B2C3"))
                assertEquals(expected.placeholder, ReportSanitizer.text("04A1B2C3"))

                val single = ReportCenter.singleFileAnalysis(analysis, generatedAt)
                assertEquals(expected.reportTitles[0], single.title)
                assertEquals(expected.notice, single.confidentialityNotice)
                assertEquals(expected.overviewTitle, single.sections.first().title)
                assertEquals("sample.dump", field(single.sections.first(), expected.fileNameLabel))
                assertEquals(analysis.format.label, field(single.sections.first(), expected.fileFormatLabel))
                assertEquals(analysis.formatCheck.status.name, field(single.sections.first(), expected.formatCheckLabel))
                assertEquals(expected.capacityValue, field(single.sections.first(), expected.logicalCapacityLabel))
                assertEquals("single-file-analysis-20250101-000000.md", single.fileName(ReportFormat.MARKDOWN))

                val integrity = ReportCenter.fileIntegrity(
                    listOf(SnapshotIntegrity("snapshot-1", "card-1", "0123456789abcdef", "0123456789abcdef", IntegrityStatus.OK)),
                    emptyMap(),
                    generatedAt
                )
                assertEquals(expected.reportTitles[1], integrity.title)
                assertEquals(expected.integritySubject, integrity.subject)
                assertEquals(expected.notice, integrity.confidentialityNotice)
                val check = section(integrity, expected.integritySectionTitle)
                assertEquals("1", field(check, expected.integrityTotalLabel))
                assertEquals(expected.integrityMatchLabel, ReportCenter.integrityLabel(IntegrityStatus.OK))

                val diff = ReportCenter.diffSummary(AnalysisTestFixtures.changedDiff(), generatedAt)
                assertEquals(expected.reportTitles[2], diff.title)
                assertEquals(expected.notice, diff.confidentialityNotice)
                val targets = diff.sections.first()
                assertEquals(expected.diffTargetsTitle, targets.title)
                assertTrue(targets.fields.any { it.label == expected.sideALabel })

                val stats = ReportCenter.batchLibraryStatistics(
                    LibraryStatsSnapshot(7, 5, 2, 11, 4096L, 1, 2, 3, 1),
                    generatedAt
                )
                assertEquals(expected.reportTitles[3], stats.title)
                assertEquals(expected.notice, stats.confidentialityNotice)
                val library = section(stats, expected.statsOverviewTitle)
                assertEquals("7", field(library, expected.statsTotalLabel))
                assertEquals(expected.statsCapacityValue, field(library, expected.statsCapacityLabel))

                val emptyHealth = BatchHealthSummary(emptyList())
                val batchHealth = ReportCenter.batchHealth(emptyHealth, generatedAt)
                assertEquals(expected.batchHealthTitle, batchHealth.title)
                assertEquals(expected.notice, batchHealth.confidentialityNotice)
                assertEquals(expected.healthScopeLocal, field(section(batchHealth, expected.healthSummaryTitle), expected.healthScopeLabel))
                assertTrue(section(batchHealth, expected.itemDetailsTitle).paragraphs.single().isNotEmpty())

                val groupHealth = ReportCenter.batchHealth(emptyHealth, generatedAt, "Team A")
                assertEquals(expected.reportTitles[4], groupHealth.title)
                assertEquals("Team A", groupHealth.subject)
                assertEquals(expected.healthScopeGroup, field(section(groupHealth, expected.healthSummaryTitle), expected.healthScopeLabel))

                val md = ReportCenter.markdown(single)
                assertTrue(md.contains("- **${expected.fileNameLabel}**${expected.fieldSeparator}sample.dump"))
                assertTrue(md.contains("> ${expected.generatedLabel}2025-01-01 00:00:00 UTC  "))
                assertTrue(md.contains(expected.notice))

                val html = ReportCenter.html(single)
                assertTrue(html.contains("<html lang=\"${expected.htmlLang}\">"))
                assertTrue(html.contains("<p class=\"meta\">${expected.subjectLabel}sample.dump</p>"))
                assertTrue(html.contains("<p class=\"meta\">${expected.generatedLabel}2025-01-01 00:00:00 UTC</p>"))
                assertTrue(html.contains("<h2>${expected.overviewTitle}</h2>"))
                assertTrue(html.contains("<dt>${expected.fileNameLabel}</dt>"))
                assertTrue(html.contains(expected.notice))

                val json = JSONObject(ReportCenter.json(single))
                assertEquals("single_file_analysis", json.getString("type"))
                assertEquals(expected.reportTitles[0], json.getString("title"))
                assertEquals(expected.notice, json.getString("confidentialityNotice"))
                assertEquals("2025-01-01 00:00:00 UTC", json.getString("generatedAtUtc"))
            }
        }
    }

    @Test
    fun switchingLocale_updatesNewReportsAndLeavesOldDocumentsIntact() {
        withLocale("zh-CN") {
            val legacy = ReportCenter.singleFileAnalysis(
                LocalFileAnalyzer.analyze("sample.dump", AnalysisTestFixtures.valid1kBytes()),
                AnalysisTestFixtures.GENERATED_AT
            )
            assertEquals("单文件分析报告", legacy.title)
            Locale.setDefault(Locale.forLanguageTag("zh-TW"))
            assertEquals("單檔案分析報告", ReportType.SINGLE_FILE_ANALYSIS.title)
            assertEquals("檔案完整性報告", ReportType.FILE_INTEGRITY.title)
            assertEquals("单文件分析报告", legacy.title)
            assertEquals("已脱敏 · 仅本地生成 · 不包含原始凭据、完整 UID 或密钥 · 未上传至任何外部服务", legacy.confidentialityNotice)
            Locale.setDefault(Locale.US)
            assertEquals("Single-File Analysis Report", ReportType.SINGLE_FILE_ANALYSIS.title)
            assertEquals("[Redacted]", ReportSanitizer.PLACEHOLDER)
            assertEquals("Unnamed", ReportSanitizer.subject(""))
        }
        assertEquals(originalLocale, Locale.getDefault())
    }

}
