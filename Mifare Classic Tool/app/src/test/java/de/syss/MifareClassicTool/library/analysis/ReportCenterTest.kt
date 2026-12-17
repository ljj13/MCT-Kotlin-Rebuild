package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.editor.diff.EditorDiffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P22.3 报告中心与四种导出格式的纯 JVM 测试。
 * 所有姓名、摘要、密钥样式均来自合成夹具，不读取真实资料库。
 */
class ReportCenterTest {
    private val t = AnalysisTestFixtures.GENERATED_AT
    private val uidLabel = AnalysisTestFixtures.UID_LABEL
    private val keyA = AnalysisTestFixtures.KEY_A
    private val keyB = AnalysisTestFixtures.KEY_B
    private val fullShaA = AnalysisTestFixtures.FULL_SHA_A
    private val fullShaB = AnalysisTestFixtures.FULL_SHA_B

    private fun fixtureBytes(lines: Array<String>): ByteArray =
        lines.joinToString("\n").toByteArray(Charsets.UTF_8)

    private fun partialAnalysis(): FileAnalysis = LocalFileAnalyzer.analyze(
        "UID: $uidLabel.dump",
        fixtureBytes(AnalysisTestFixtures.dump1k(unreadSectors = setOf(3), noDataBlock = 5 to 0))
    )

    private fun section(doc: ReportDocument, title: String): ReportSection =
        doc.sections.first { it.title == title }

    private fun field(section: ReportSection, label: String): String =
        section.fields.first { it.label == label }.value

    private fun documentText(doc: ReportDocument): String = buildString {
        appendLine(doc.title)
        appendLine(doc.subject)
        appendLine(doc.confidentialityNotice)
        doc.sections.forEach { s ->
            appendLine(s.title)
            s.fields.forEach { appendLine(it.label); appendLine(it.value) }
            s.paragraphs.forEach { appendLine(it) }
            s.table?.let { table ->
                table.headers.forEach { appendLine(it) }
                table.rows.forEach { row -> row.forEach { appendLine(it) } }
            }
        }
    }

    private fun assertNoRawSecrets(text: String, vararg secrets: String) {
        secrets.forEach { secret ->
            assertFalse("报告不应包含原始凭据: $secret", text.contains(secret, ignoreCase = true))
        }
    }

    private fun renderAll(doc: ReportDocument): Map<ReportFormat, String> = mapOf(
        ReportFormat.MARKDOWN to String(ReportRenderer.render(doc, ReportFormat.MARKDOWN), Charsets.UTF_8),
        ReportFormat.HTML to String(ReportRenderer.render(doc, ReportFormat.HTML), Charsets.UTF_8),
        ReportFormat.JSON to String(ReportRenderer.render(doc, ReportFormat.JSON), Charsets.UTF_8),
        ReportFormat.PDF to String(ReportRenderer.render(doc, ReportFormat.PDF), Charsets.ISO_8859_1)
    )

    /** 解析 JVM PDF 输出中的文本、对象、页码和 xref，验证基本 PDF 结构可被阅读器定位。 */
    private data class ParsedPdf(
        val raw: String,
        val pageCount: Int,
        val objects: Map<Int, String>,
        val lines: List<String>
    ) {
        val plainText: String get() = lines.joinToString("")
    }

    private fun decodePdfHex(hex: String): String {
        assertEquals("UTF-16BE hex 必须为偶数长度", 0, hex.length % 2)
        val bytes = ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return String(bytes, Charsets.UTF_16BE)
    }

    private fun parsePdf(pdf: ByteArray): ParsedPdf {
        assertTrue("PDF 应至少有数百字节", pdf.size > 500)
        val raw = String(pdf, Charsets.ISO_8859_1)
        assertTrue(raw.startsWith("%PDF-1.4\n"))
        val eofIndex = raw.lastIndexOf("%%EOF")
        assertTrue("PDF 应有 %%EOF 结束标记", eofIndex > 0)
        assertTrue(raw.substring(eofIndex + 5).isBlank())

        val startxrefIndex = raw.lastIndexOf("startxref", eofIndex)
        assertTrue(startxrefIndex > 0)
        val xrefOffset = raw.substring(startxrefIndex + "startxref".length, eofIndex).trim().toInt()
        assertEquals("startxref 必须指向 xref 表", "xref", raw.substring(xrefOffset, xrefOffset + 4))
        val xrefFirstNewline = raw.indexOf('\n', xrefOffset)
        val xrefSecondNewline = raw.indexOf('\n', xrefFirstNewline + 1)
        assertEquals("xref", raw.substring(xrefOffset, xrefFirstNewline))
        val subsection = raw.substring(xrefFirstNewline + 1, xrefSecondNewline)
        assertTrue("xref 子节头应为 0 N: $subsection", Regex("0 \\d+").matches(subsection))
        val entryCount = subsection.substringAfter(' ').toInt()
        assertTrue(entryCount >= 7)
        val entriesStart = xrefSecondNewline + 1
        var previousOffset = -1
        for (i in 0 until entryCount) {
            val start = entriesStart + i * 20
            assertTrue("xref 表项应完整", start + 20 <= raw.length)
            val entry = raw.substring(start, start + 20)
            if (i == 0) {
                assertTrue(entry.startsWith("0000000000 65535 f "))
            } else {
                assertEquals(" ", entry[10].toString())
                assertEquals("00000", entry.substring(11, 16))
                assertTrue(entry.substring(17, 18).let { it == "n" || it == "f" })
                assertEquals(" ", entry[18].toString())
                assertEquals("\n", entry[19].toString())
                val offset = entry.substring(0, 10).toInt()
                assertTrue("对象 $i 的偏移应递增且位于 xref 前", offset > previousOffset && offset < xrefOffset)
                previousOffset = offset
            }
        }
        val trailerStart = entriesStart + entryCount * 20
        val trailer = raw.substring(trailerStart, startxrefIndex)
        assertTrue(trailer.startsWith("trailer\n"))
        assertTrue(trailer.contains("/Size $entryCount"))
        assertTrue(trailer.contains("/Root 1 0 R"))
        assertTrue(raw.substring(entriesStart + entryCount * 20, startxrefIndex).isNotBlank())

        val objects = HashMap<Int, String>()
        for (id in 1 until entryCount) {
            val entry = raw.substring(entriesStart + id * 20, entriesStart + id * 20 + 20)
            val offset = entry.substring(0, 10).toInt()
            val marker = "$id 0 obj\n"
            assertTrue("xref 偏移必须指向对象 $id", raw.startsWith(marker, offset))
            val end = raw.indexOf("\nendobj", offset + marker.length)
            assertTrue("对象 $id 应有 endobj", end > 0)
            objects[id] = raw.substring(offset + marker.length, end)
        }

        val catalog = objects.getValue(1)
        assertTrue(catalog.contains("/Type /Catalog"))
        assertTrue(catalog.contains("/Pages 2 0 R"))
        val pagesObject = objects.getValue(2)
        val pagesMatch = Regex("/Type /Pages /Kids \\[([^]]*)] /Count (\\d+)").find(pagesObject)
        assertNotNull("Pages 对象应包含 Kids 与 Count", pagesMatch)
        val kids = pagesMatch!!.groupValues[1].split(' ').filter { it.isNotBlank() }.chunked(3)
        val pageCount = pagesMatch.groupValues[2].toInt()
        assertEquals("Kids 数量必须等于 Count", pageCount, kids.size)
        assertTrue("必须至少有一页", pageCount >= 1)
        assertTrue(objects.getValue(3).contains("/Type /Font /Subtype /Type0"))
        assertTrue(objects.getValue(3).contains("/Encoding /UniGB-UCS2-H"))
        assertTrue(objects.getValue(3).contains("/DescendantFonts [4 0 R]"))
        assertTrue(objects.getValue(4).contains("/Type /Font /Subtype /CIDFontType0"))
        assertTrue(objects.getValue(4).contains("/FontDescriptor 5 0 R"))
        assertTrue(objects.getValue(5).contains("/Type /FontDescriptor"))

        val lines = ArrayList<String>()
        kids.forEachIndexed { pageIndex, ref ->
            assertEquals((6 + pageIndex * 2).toString(), ref[0])
            assertEquals("0", ref[1])
            assertEquals("R", ref[2])
            val pageObject = objects.getValue(6 + pageIndex * 2)
            assertTrue(pageObject.contains("/Type /Page"))
            assertTrue(pageObject.contains("/Parent 2 0 R"))
            assertTrue(pageObject.contains("/MediaBox [0 0 595 842]"))
            assertTrue(pageObject.contains("/Resources << /Font << /F1 3 0 R >> >>"))
            val contentsMatch = Regex("/Contents (\\d+) 0 R").find(pageObject)
            assertNotNull(contentsMatch)
            val contentId = contentsMatch!!.groupValues[1].toInt()
            assertEquals(7 + pageIndex * 2, contentId)
            val contentObject = objects.getValue(contentId)
            val streamMatch = Regex("\\A<< /Length (\\d+) >>\\nstream\\n").find(contentObject)
            assertNotNull("内容流应有 Length 和 stream 头", streamMatch)
            val length = streamMatch!!.groupValues[1].toInt()
            val streamStart = streamMatch.range.last + 1
            assertTrue("内容流长度应与 /Length 一致", streamStart + length <= contentObject.length)
            assertEquals("\nendstream", contentObject.substring(streamStart + length))
            val stream = contentObject.substring(streamStart, streamStart + length)
            assertTrue("内容流应使用已嵌入映射的 F1 字体绘制文本", stream.contains("BT /F1"))
            val drawn = Regex("<([0-9A-F]+)> Tj").findAll(stream).map {
                decodePdfHex(it.groupValues[1])
            }.toList()
            assertTrue("每页应含可见文本", drawn.isNotEmpty())
            lines += drawn
        }
        assertEquals("对象数应为 5 个基础对象加每页 2 个对象", entryCount - 1, 5 + pageCount * 2)
        return ParsedPdf(raw, pageCount, objects, lines)
    }

    @Test
    fun sanitizer_redacts_credentials_uid_and_key_material_without_swallowing_next_line() {
        val raw = listOf(
            "UID: 04A1B2C3",
            "用户UID: alice-super-secret-token",
            "Key A: $keyA",
            "key B: $keyB",
            "token=abc123; 普通",
            "04-A1-B2-C3-F5",
            "FF-BB-CC-DD-EE-00",
            "04:A1:B2:C3",
            "AA BB CC DD EE",
            "SHA=$fullShaA",
            "普通说明保留"
        ).joinToString("\n")
        val out = ReportSanitizer.text(raw)
        val lines = out.lines()

        assertEquals("UID: [已脱敏]", lines[0])
        assertEquals("用户UID: [已脱敏]", lines[1])
        assertEquals("Key A: [已脱敏]", lines[2])
        assertEquals("key B: [已脱敏]", lines[3])
        assertEquals("token: [已脱敏]; 普通", lines[4])
        repeat(4) { index -> assertEquals("[已脱敏]", lines[5 + index]) }
        assertEquals("SHA=[已脱敏]", lines[9])
        assertEquals("普通说明保留", lines[10])
        assertEquals(11, lines.size)
        assertEquals(10, Regex(Regex.escape(ReportSanitizer.PLACEHOLDER)).findAll(out).count())
        assertEquals("2025-01-01 00:00:00 UTC", ReportSanitizer.text("2025-01-01 00:00:00 UTC"))
        assertNoRawSecrets(
            out,
            "04A1B2C3", "alice-", "super-secret-token", "abc123", keyA, keyB,
            "04-A1-B2-C3", "FF-BB-CC", "04:A1:B2:C3", "AA BB CC DD", fullShaA
        )
    }

    @Test
    fun sanitizer_normalizes_subjects_short_digests_timestamps_and_placeholders() {
        assertEquals("姓名 A B", ReportSanitizer.subject("  姓名\u0007\tA\nB  ", "后备"))
        assertEquals("后备", ReportSanitizer.subject(" \n\t ", "后备"))
        assertEquals("后备", ReportSanitizer.subject("\u0000\u0001", "后备"))
        assertEquals("UID: [已脱敏] 下一行", ReportSanitizer.subject(" UID: 04A1B2C3\n下一行 "))
        assertEquals("0123·4567·89ab…", ReportSanitizer.shortDigest(fullShaA))
        assertEquals("FEDC·BA98·7654…", ReportSanitizer.shortDigest(fullShaB.uppercase()))
        assertEquals("—", ReportSanitizer.shortDigest(null))
        assertEquals("—", ReportSanitizer.shortDigest(""))
        assertEquals("20250101-000000", ReportCenter.compactTimestamp(t))
        assertEquals("2025-01-01 00:00:00 UTC", ReportCenter.displayTimestamp(t))
        assertEquals(ReportSanitizer.PLACEHOLDER, ReportSanitizer.text("UID: 04A1B2C3").substringAfter("UID: "))
    }

    @Test
    fun single_file_report_reports_evidence_counts_and_never_confirms_unread_as_damage() {
        val analysis = partialAnalysis()
        assertEquals(59, analysis.readBlocks)
        assertEquals(1, analysis.unreadBlocks)
        assertEquals(4, analysis.unknownBlocks)
        assertEquals(0, analysis.anomalyBlocks)
        assertTrue(analysis.anomalies.isEmpty())

        val doc = ReportCenter.singleFileAnalysis(analysis, t)
        assertEquals(ReportType.SINGLE_FILE_ANALYSIS, doc.type)
        assertEquals("单文件分析报告", doc.title)
        assertEquals("UID: [已脱敏]", doc.subject)
        assertEquals("single-file-analysis-20250101-000000.md", doc.fileName(ReportFormat.MARKDOWN))
        assertNoRawSecrets(documentText(doc), uidLabel, keyA, keyB)

        val overview = section(doc, "文件概况")
        assertEquals(doc.subject, field(overview, "文件名"))
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT.label, field(overview, "文件格式"))
        assertEquals(FormatCheckStatus.WARNINGS.name, field(overview, "格式校验"))
        assertEquals(analysis.formatCheck.message, field(overview, "校验说明"))
        assertEquals(analysis.cardKindLabel, field(overview, "卡型"))
        assertEquals("${analysis.fileSizeBytes} 字节", field(overview, "文件容量"))
        assertEquals("1024 字节（64 块）", field(overview, "逻辑容量"))
        assertEquals("16", field(overview, "扇区数"))
        assertEquals(ReportSanitizer.shortDigest(analysis.contentSha256), field(overview, "内容摘要（短）"))
        assertTrue(field(overview, "校验说明").contains("未将其视为损坏"))

        val stats = section(doc, "结构与容量统计")
        assertEquals("是", field(stats, "结构可解析"))
        assertEquals("0", field(stats, "已确认结构异常块"))
        assertEquals("0", field(stats, "异常/提示总数"))
        assertEquals("59 块 / 944 字节 / 92.2%", field(stats, "已读取"))
        assertEquals("1 块 / 16 字节 / 1.6%", field(stats, "未读取"))
        assertEquals("4 块 / 64 字节 / 6.3%", field(stats, "未知（无鉴权/无证据）"))
        assertEquals("0 块 / 0 字节 / 0.0%", field(stats, "结构异常"))
        assertEquals(FileHealth.PARTIAL_EVIDENCE.label, field(stats, "健康结论"))
        assertTrue(stats.paragraphs.single().contains("未读取与未知数据不被判定为损坏"))

        val sectorTable = section(doc, "扇区证据分布").table
        assertNotNull(sectorTable)
        assertEquals(listOf("扇区", "容量块", "已读取", "未读取", "未知", "异常"), sectorTable!!.headers)
        assertEquals(16, sectorTable.rows.size)
        val s03 = sectorTable.rows.first { it[0] == "S03" }
        assertEquals(listOf("S03", "4", "0", "0", "4", "0"), s03)
        val s05 = sectorTable.rows.first { it[0] == "S05" }
        assertEquals(listOf("S05", "4", "3", "1", "0", "0"), s05)

        val m1 = section(doc, "M1 只读语义摘要")
        assertEquals(analysis.noKeySectors.toString(), field(m1, "无密钥/无鉴权扇区"))
        assertEquals(analysis.accessRestrictedSectors.toString(), field(m1, "访问条件受限扇区"))
        assertEquals(analysis.invalidAcSectors.toString(), field(m1, "访问条件不可解码扇区"))
        assertEquals("1", field(m1, "识别到的值块"))
        assertEquals((analysis.structure?.notes?.size ?: 0).toString(), field(m1, "结构备注数"))
        assertTrue(m1.paragraphs.single().contains("不包含块内容"))

        val anomalies = section(doc, "异常与提示")
        assertNull(anomalies.table)
        assertTrue(anomalies.paragraphs.single().contains("未记录到结构异常"))
        assertTrue(anomalies.paragraphs.single().contains("证据不完整不等同于数据无误"))

        val history = section(doc, "历史快照趋势")
        assertEquals("0", field(history, "历史快照数量"))
        assertEquals("—", field(history, "最早快照时间"))
        assertEquals("—", field(history, "最新快照时间"))
        assertTrue(field(history, "容量变化（首→末）").startsWith("证据不足"))
        assertEquals("—", field(history, "容量范围"))
        assertTrue(history.paragraphs.single().contains("不代表未读取区域发生过变化"))
    }

    @Test
    fun file_integrity_report_counts_each_status_and_sanitizes_ids_labels_and_hashes() {
        val records = listOf(
            SnapshotIntegrity("snap-ok-1", "card-1", fullShaA, fullShaA, IntegrityStatus.OK),
            SnapshotIntegrity("DEADBEEF-0001", "card-2", fullShaA, null, IntegrityStatus.MISSING),
            SnapshotIntegrity("CAFEBABE-snap2", "card-3", fullShaA, fullShaB, IntegrityStatus.HASH_MISMATCH),
            SnapshotIntegrity("snap-bad", "card-4", "ABCDEF0123456789", null, IntegrityStatus.UNREADABLE)
        )
        val labels = mapOf(
            "snap-ok-1" to "正常卡",
            "DEADBEEF-0001" to "UID: 04A1B2C3 的卡",
            "CAFEBABE-snap2" to "Key A: $keyA 的卡"
        )
        val doc = ReportCenter.fileIntegrity(records, labels, t)
        assertEquals(ReportType.FILE_INTEGRITY, doc.type)
        assertEquals("文件完整性报告", doc.title)
        assertEquals("资料库全部 4 个快照", doc.subject)
        assertNoRawSecrets(documentText(doc), "DEADBEEF", "CAFEBABE", "04A1B2C3", keyA, fullShaA, fullShaB)

        val summary = section(doc, "检查摘要")
        assertEquals("4", field(summary, "检查快照总数"))
        assertEquals("1", field(summary, "摘要一致"))
        assertEquals("1", field(summary, "文件缺失"))
        assertEquals("1", field(summary, "SHA-256 不一致"))
        assertEquals("1", field(summary, "无法读取/未验证"))
        assertTrue(summary.paragraphs.single().contains("不推断内容是否损坏"))

        val issues = section(doc, "异常明细").table!!
        assertEquals(listOf("资料", "快照", "状态", "预期摘要", "实际摘要"), issues.headers)
        assertEquals(3, issues.rows.size)
        assertEquals(
            listOf("UID: [已脱敏]", "[已脱敏]", "文件缺失", "0123·4567·89ab…", "—"),
            issues.rows[0]
        )
        assertEquals(
            listOf("Key A: [已脱敏]", "[已脱敏]", "SHA-256 不一致", "0123·4567·89ab…", "fedc·ba98·7654…"),
            issues.rows[1]
        )
        assertEquals(
            listOf("未知资料", "snap-bad", "无法读取/未验证", "ABCD·EF01·2345…", "—"),
            issues.rows[2]
        )
        assertEquals("摘要一致", ReportCenter.integrityLabel(IntegrityStatus.OK))
        assertEquals("文件缺失", ReportCenter.integrityLabel(IntegrityStatus.MISSING))
        assertEquals("SHA-256 不一致", ReportCenter.integrityLabel(IntegrityStatus.HASH_MISMATCH))
        assertEquals("无法读取/未验证", ReportCenter.integrityLabel(IntegrityStatus.UNREADABLE))

        val okOnly = ReportCenter.fileIntegrity(records.take(1), labels, t)
        val okTable = section(okOnly, "异常明细")
        assertNull(okTable.table)
        assertTrue(okTable.paragraphs.single().contains("未发现文件缺失、摘要不一致或不可读"))
        assertEquals("1", field(section(okOnly, "检查摘要"), "摘要一致"))
    }

    @Test
    fun diff_report_lists_changed_masked_and_unknown_sectors_without_raw_bytes_or_keys() {
        val diff = AnalysisTestFixtures.changedDiff()
        assertTrue(diff.summary.hasChanges)
        val s2 = diff.sectors.first { it.sectorNumber == 2 }
        assertTrue(s2.acChanged)
        assertTrue(s2.keyChanged)
        val s3 = diff.sectors.first { it.sectorNumber == 3 }
        assertTrue(s3.blocks.any { it.status == DiffStatus.UNKNOWN })

        val doc = ReportCenter.diffSummary(diff, t, "UID: $uidLabel / Key A: $keyA")
        assertEquals(ReportType.SNAPSHOT_DIFF, doc.type)
        assertEquals("历史快照差异报告", doc.title)
        assertTrue(doc.subject.contains("[已脱敏]"))
        assertNoRawSecrets(
            documentText(doc),
            uidLabel, keyA, keyB,
            "DEADBEEF0102030405060708090A0B0C", "7F0780", "FF0780"
        )

        val compared = section(doc, "比较对象")
        assertEquals("A UID: [已脱敏]", field(compared, "A 侧"))
        assertEquals("B [已脱敏].dump", field(compared, "B 侧"))
        assertEquals("${diff.oldCardKind.label} / ${diff.oldSectorCount}", field(compared, "A 卡型 / 扇区数"))
        assertEquals("${diff.newCardKind.label} / ${diff.newSectorCount}", field(compared, "B 卡型 / 扇区数"))
        assertEquals(if (diff.oldWellFormed) "是" else "否（按容错解析）", field(compared, "A 结构完整"))
        assertEquals(if (diff.newWellFormed) "是" else "否（按容错解析）", field(compared, "B 结构完整"))

        val summary = section(doc, "差异汇总")
        val s = diff.summary
        assertEquals(s.totalBlocks.toString(), field(summary, "块总数"))
        val splitFields = summary.fields.filter { it.label == "相同 / 变化 / 未知 / 单侧" }
        assertEquals(2, splitFields.size)
        assertEquals("${s.sameBlocks} / ${s.changedBlocks} / ${s.unknownBlocks} / ${s.oneSidedBlocks}", splitFields[0].value)
        assertEquals(s.totalSectors.toString(), field(summary, "扇区总数"))
        assertEquals("${s.sameSectors} / ${s.changedSectors} / ${s.unknownSectors} / ${s.oneSidedSectors}", splitFields[1].value)
        assertEquals(s.changedBytes.toString(), field(summary, "变化字节数"))
        assertEquals(s.changedAcSectors.toString(), field(summary, "访问条件变化扇区"))
        assertEquals(s.changedValueBlocks.toString(), field(summary, "值块变化"))
        assertTrue(s.changedBlocks > 0 && s.unknownBlocks > 0)
        val paragraphs = summary.paragraphs.joinToString("\n")
        assertTrue(paragraphs.contains("存在可证实的差异"))
        assertTrue(paragraphs.contains("不参与“已变化”判断"))
        assertTrue(paragraphs.contains("不包含新旧块原始字节、Key A/B、访问条件原始值或 UID"))

        val index = section(doc, "扇区差异索引")
        val table = index.table
        assertNotNull(table)
        assertEquals(listOf("扇区", "状态", "变化块", "未知块", "单侧块", "AC 变化", "密钥标记变化"), table!!.headers)
        assertEquals(3, table.rows.size)
        assertTrue(table.rows.none { it[0] == "S00" })
        val row1 = table.rows.first { it[0] == "S01" }
        assertEquals("存在变化", row1[1])
        val d1 = diff.sectors.first { it.sectorNumber == 1 }
        assertEquals(d1.changedBlocks.toString(), row1[2])
        assertEquals("否", row1[5])
        assertEquals("否", row1[6])
        val row2 = table.rows.first { it[0] == "S02" }
        assertEquals("存在变化", row2[1])
        assertEquals(s2.changedBlocks.toString(), row2[2])
        assertEquals("是", row2[5])
        assertEquals("是（内容已遮蔽）", row2[6])
        val row3 = table.rows.first { it[0] == "S03" }
        assertEquals("证据未知", row3[1])
        assertEquals(s3.unknownBlocks.toString(), row3[3])
        assertEquals("否", row3[5])
        assertEquals("否", row3[6])
        assertTrue(index.paragraphs.isEmpty())

        val sameDiff = EditorDiffer.diff("same-a.dump", AnalysisTestFixtures.dump1k(), "same-b.dump", AnalysisTestFixtures.dump1k())
        val sameDoc = ReportCenter.diffSummary(sameDiff, t)
        assertFalse(sameDiff.summary.hasChanges)
        assertTrue(section(sameDoc, "差异汇总").paragraphs.first().contains("未发现可证实的差异"))
        val sameIndex = section(sameDoc, "扇区差异索引")
        assertNull(sameIndex.table)
        assertTrue(sameIndex.paragraphs.single().contains("所有扇区均无可报告的差异或未知证据"))
    }

    @Test
    fun batch_library_statistics_report_aggregates_numbers_and_sanitizes_format_rows() {
        val stats = LibraryStatsSnapshot(
            totalCards = 7, activeCards = 5, trashCards = 2, totalSnapshots = 11,
            totalBytes = 4096L, favorites = 1, folders = 2, tags = 3, missingFiles = 1,
            snapshotsByFormat = mapOf("mct" to 8, "UID: $uidLabel" to 3)
        )
        val doc = ReportCenter.batchLibraryStatistics(stats, t)
        assertEquals(ReportType.BATCH_STATISTICS, doc.type)
        assertEquals("批量文件统计报告", doc.title)
        assertEquals("资料库批量统计", doc.subject)
        assertNoRawSecrets(documentText(doc), uidLabel)

        val overview = section(doc, "资料库总览")
        assertEquals("7", field(overview, "资料总数"))
        assertEquals("5", field(overview, "有效资料"))
        assertEquals("2", field(overview, "回收站资料"))
        assertEquals("11", field(overview, "历史快照总数"))
        assertEquals("4096 字节", field(overview, "快照逻辑容量"))
        assertEquals("1", field(overview, "收藏资料"))
        assertEquals("2", field(overview, "分组数量"))
        assertEquals("3", field(overview, "标签数量"))
        assertEquals("1", field(overview, "检测到缺失文件的快照"))
        assertTrue(overview.paragraphs.single().contains("不等同于磁盘占用"))

        val distribution = section(doc, "快照格式分布").table!!
        assertEquals(listOf("格式", "快照数"), distribution.headers)
        assertEquals(listOf(listOf("UID: [已脱敏]", "3"), listOf("mct", "8")), distribution.rows)
        assertNoRawSecrets(documentText(doc), uidLabel, "UID: DEADBEEF01")

        val withoutFormats = ReportCenter.batchLibraryStatistics(stats.copy(snapshotsByFormat = emptyMap()), t)
        assertTrue(withoutFormats.sections.none { it.title == "快照格式分布" })
    }

    @Test
    fun batch_health_report_covers_all_health_states_unreadable_items_and_group_scope() {
        val healthy = LocalFileAnalyzer.analyze("healthy.dump", AnalysisTestFixtures.valid1kBytes())
        val partial = partialAnalysis()
        val attention = LocalFileAnalyzer.analyze(
            "truncated.dump",
            fixtureBytes(AnalysisTestFixtures.dump1k(truncatedSector = 6))
        )
        val invalid = LocalFileAnalyzer.analyze("invalid.txt", "plain text without blocks".toByteArray())
        val items = listOf(
            BatchHealthItem("c1", "健康卡 <一>", "s1", "healthy.dump", healthy),
            BatchHealthItem("c2", "证据卡 & \"二\"", "s2", "UID: $uidLabel.dump", partial),
            BatchHealthItem("c3", "异常卡", "s3", "truncated.dump", attention),
            BatchHealthItem("c4", "无效卡", "s4", "invalid.txt", invalid),
            BatchHealthItem("c5", "失败卡", "s5", "missing.dump", analysis = null, error = "读取失败 UID: DEADBEEF01020304"),
            BatchHealthItem("c6", "空错误卡", "s6", "missing2.dump", analysis = null, error = null)
        )
        val summary = BatchHealthSummary(items)
        assertEquals(6, summary.total)
        assertEquals(1, summary.healthy)
        assertEquals(1, summary.partialEvidence)
        assertEquals(1, summary.attention)
        assertEquals(1, summary.invalidFormat)
        assertEquals(2, summary.unreadable)
        assertEquals(FileHealth.ATTENTION, attention.health)
        assertEquals(FileHealth.INVALID_FORMAT, invalid.health)

        val doc = ReportCenter.batchHealth(summary, t)
        assertEquals(ReportType.BATCH_STATISTICS, doc.type)
        assertEquals("批量文件健康统计报告", doc.title)
        assertEquals("本地文件批量健康检查", doc.subject)
        assertNoRawSecrets(documentText(doc), uidLabel, "DEADBEEF01020304", "DEADBEEF0102")

        val totals = section(doc, "健康检查汇总")
        assertEquals("本地文件/资料库快照批量任务", field(totals, "检查范围"))
        assertEquals("6", field(totals, "任务条目"))
        assertEquals("1", field(totals, "结构完好"))
        assertEquals("1", field(totals, "证据不完整"))
        assertEquals("1", field(totals, "存在结构异常"))
        assertEquals("1", field(totals, "格式无效"))
        assertEquals("0", field(totals, "格式未验证"))
        assertEquals("2", field(totals, "无法读取/分析失败"))
        assertEquals("${summary.capacityBlocks * 16L} 字节", field(totals, "逻辑容量合计"))
        assertEquals(
            "${summary.readBlocks} / ${summary.unreadBlocks} / ${summary.unknownBlocks} / ${summary.anomalyBlocks}",
            field(totals, "已读取 / 未读取 / 未知 / 异常块")
        )
        assertEquals(summary.historySnapshots.toString(), field(totals, "历史快照观察点"))
        assertTrue(totals.paragraphs.single().contains("不等同于文件损坏"))

        val table = section(doc, "条目明细").table!!
        assertEquals(listOf("资料", "文件", "健康结论", "已读/未读/未知/异常块", "说明"), table.headers)
        assertEquals(6, table.rows.size)
        assertEquals("健康卡 <一>", table.rows[0][0])
        assertEquals(healthy.health.label, table.rows[0][2])
        assertEquals("${healthy.readBlocks}/${healthy.unreadBlocks}/${healthy.unknownBlocks}/${healthy.anomalyBlocks}", table.rows[0][3])
        assertEquals("证据卡 & \"二\"", table.rows[1][0])
        assertEquals("UID: [已脱敏]", table.rows[1][1])
        assertEquals(FileHealth.PARTIAL_EVIDENCE.label, table.rows[1][2])
        assertEquals("59/1/4/0", table.rows[1][3])
        assertEquals(FileHealth.ATTENTION.label, table.rows[2][2])
        assertEquals("${attention.readBlocks}/${attention.unreadBlocks}/${attention.unknownBlocks}/${attention.anomalyBlocks}", table.rows[2][3])
        assertEquals(FileHealth.INVALID_FORMAT.label, table.rows[3][2])
        assertEquals("0/0/0/0", table.rows[3][3])
        assertEquals(listOf("失败卡", "missing.dump", "无法读取", "—", "读取失败 UID: [已脱敏]"), table.rows[4])
        assertEquals(listOf("空错误卡", "missing2.dump", "无法读取", "—", "读取或分析失败"), table.rows[5])
        assertFalse(documentText(doc).contains("DEADBEEF"))

        val group = ReportCenter.batchHealth(summary, t, "研发组 <一> & 测试")
        assertEquals(ReportType.GROUP_HEALTH, group.type)
        assertEquals("资料库分组健康报告", group.title)
        assertEquals("研发组 <一> & 测试", group.subject)
        assertEquals("资料库分组", field(section(group, "健康检查汇总"), "检查范围"))

        val blankGroup = ReportCenter.batchHealth(summary, t, " \t ")
        assertEquals(ReportType.BATCH_STATISTICS, blankGroup.type)
        assertEquals("批量文件健康统计报告", blankGroup.title)
        assertEquals("本地文件批量健康检查", blankGroup.subject)

        val emptyDoc = ReportCenter.batchHealth(BatchHealthSummary(emptyList()), t)
        val emptyItems = section(emptyDoc, "条目明细")
        assertNull(emptyItems.table)
        assertEquals("本次任务没有可汇总的条目。", emptyItems.paragraphs.single())
    }

    private fun syntheticEscapingDocument(): ReportDocument = ReportDocument(
        type = ReportType.SINGLE_FILE_ANALYSIS,
        title = "报告 <script>alert('x')</script> & \"quote\"",
        subject = "资料 <b>\"A&B\"</b> $uidLabel",
        generatedAt = t,
        sections = listOf(
            ReportSection(
                title = "概览 & <检查>",
                fields = listOf(
                    ReportField("标签 <x>", "值 & \"带引号\" <b>bold</b>"),
                    ReportField("原始 UID", "UID: alice-super-secret-token"),
                    ReportField("Key A: $keyA", fullShaA)
                ),
                paragraphs = listOf("段落 <img src=x onerror=alert(1)> | 换行\n第二行 访问条件 & 值")
            ),
            ReportSection(
                title = "证据表",
                paragraphs = listOf("普通说明，不应被删除。"),
                table = ReportTable(
                    headers = listOf("列一", "列二 & <x>"),
                    rows = listOf(
                        listOf("a|b", uidLabel),
                        listOf("line1\nline2", "04-A1-B2-C3-F5")
                    )
                )
            )
        )
    )

    @Test
    fun rendered_formats_are_structured_escaped_and_redact_secrets_consistently() {
        val doc = syntheticEscapingDocument()
        val rendered = renderAll(doc)
        val md = rendered.getValue(ReportFormat.MARKDOWN)
        val html = rendered.getValue(ReportFormat.HTML)
        val jsonRaw = rendered.getValue(ReportFormat.JSON)
        val pdfRaw = rendered.getValue(ReportFormat.PDF)
        val pdf = parsePdf(ReportRenderer.render(doc, ReportFormat.PDF))
        val secrets = arrayOf(
            uidLabel, keyA, fullShaA, "alice-super-secret-token", "04-A1-B2-C3-F5", "04A1B2C3"
        )

        assertNoRawSecrets(md, *secrets)
        assertNoRawSecrets(html, *secrets)
        assertNoRawSecrets(jsonRaw, *secrets)
        assertNoRawSecrets(pdf.plainText, *secrets)
        assertFalse("PDF 原始字节中也不应存在明文 UID", pdfRaw.contains(uidLabel))

        // Markdown：标题、元信息、字段、表格转义与页脚。
        assertTrue(md.startsWith("# 报告 <script>alert('x')</script> & \"quote\"\n"))
        assertTrue(md.contains("> **资料 <b>\"A&B\"</b> [已脱敏]**  \n"))
        assertTrue(md.contains("> 生成时间：2025-01-01 00:00:00 UTC  \n"))
        assertTrue(md.contains("> ${ReportCenter.CONFIDENTIALITY_NOTICE}\n"))
        assertTrue(md.contains("## 概览 & <检查>"))
        assertTrue(md.contains("- **标签 <x>**：值 & \"带引号\" <b>bold</b>"))
        assertTrue(md.contains("- **原始 UID**：UID: [已脱敏]"))
        assertTrue(md.contains("- **Key A: [已脱敏]**：[已脱敏]"))
        assertTrue(md.contains("段落 <img src=x onerror=alert(1)> | 换行\n第二行 访问条件 & 值"))
        assertTrue(md.contains("| 列一 | 列二 & <x> |"))
        assertTrue(md.contains("| --- | --- |"))
        assertTrue(md.contains("| a\\|b | [已脱敏] |"))
        assertTrue(md.contains("| line1<br>line2 | [已脱敏] |"))
        assertTrue(md.contains("普通说明，不应被删除。"))
        assertTrue(md.endsWith("---\n*${ReportCenter.CONFIDENTIALITY_NOTICE}*\n"))

        // HTML：所有动态文本 HTML 转义，CSP 禁止脚本/外部资源，表格换行转 <br>。
        assertTrue(html.startsWith("<!DOCTYPE html>\n"))
        assertTrue(html.contains("<html lang=\"zh-CN\">"))
        assertTrue(html.contains("<meta charset=\"utf-8\">"))
        assertTrue(html.contains("Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">"))
        assertTrue(html.contains("<title>报告 &lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;quote&quot;</title>"))
        assertTrue(html.contains("<h1>报告 &lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;quote&quot;</h1>"))
        assertTrue(html.contains("<p class=\"meta\">对象：资料 &lt;b&gt;&quot;A&amp;B&quot;&lt;/b&gt; [已脱敏]</p>"))
        assertTrue("应含 UTC 生成时间，实际 HTML：\n$html", html.contains("<p class=\"meta\">生成时间：2025-01-01 00:00:00 UTC</p>"))
        assertTrue(html.contains("<div class=\"notice\" role=\"note\">${ReportCenter.CONFIDENTIALITY_NOTICE}</div>"))
        assertTrue(html.contains("<h2>概览 &amp; &lt;检查&gt;</h2>"))
        assertTrue(html.contains("<dt>标签 &lt;x&gt;</dt><dd>值 &amp; &quot;带引号&quot; &lt;b&gt;bold&lt;/b&gt;</dd>"))
        assertTrue(html.contains("<dt>原始 UID</dt><dd>UID: [已脱敏]</dd>"))
        assertTrue(html.contains("<dt>Key A: [已脱敏]</dt><dd>[已脱敏]</dd>"))
        assertTrue(html.contains("<p>段落 &lt;img src=x onerror=alert(1)&gt; | 换行<br>第二行 访问条件 &amp; 值</p>"))
        assertTrue(html.contains("<th scope=\"col\">列二 &amp; &lt;x&gt;</th>"))
        assertTrue(html.contains("<tr><td>a|b</td><td>[已脱敏]</td></tr>"))
        assertTrue(html.contains("<tr><td>line1<br>line2</td><td>[已脱敏]</td></tr>"))
        assertTrue(html.contains("<footer>${ReportCenter.CONFIDENTIALITY_NOTICE}</footer>"))
        assertTrue(html.endsWith("</article></main></body></html>\n"))
        assertFalse(html.contains("<script>alert"))
        assertFalse(html.contains("<img src=x"))
        assertFalse(html.contains("<b>bold</b>"))

        // JSON：可被标准解析器读取，字段/段落/表格结构保留，所有字符串已脱敏。
        val json = JSONObject(jsonRaw)
        assertEquals(1, json.getInt("schemaVersion"))
        assertEquals("single_file_analysis", json.getString("type"))
        assertEquals(ReportSanitizer.text(doc.title), json.getString("title"))
        assertEquals(ReportSanitizer.subject(doc.subject), json.getString("subject"))
        assertEquals(t, json.getLong("generatedAt"))
        assertEquals("2025-01-01 00:00:00 UTC", json.getString("generatedAtUtc"))
        assertTrue(json.getBoolean("redacted"))
        assertEquals(ReportCenter.CONFIDENTIALITY_NOTICE, json.getString("confidentialityNotice"))
        val sections = json.getJSONArray("sections")
        assertEquals(2, sections.length())
        val first = sections.getJSONObject(0)
        assertEquals("概览 & <检查>", first.getString("title"))
        assertTrue(first.isNull("table"))
        val fields = first.getJSONArray("fields")
        assertEquals(3, fields.length())
        assertEquals("标签 <x>", fields.getJSONObject(0).getString("label"))
        assertEquals("值 & \"带引号\" <b>bold</b>", fields.getJSONObject(0).getString("value"))
        assertEquals("UID: [已脱敏]", fields.getJSONObject(1).getString("value"))
        assertEquals("Key A: [已脱敏]", fields.getJSONObject(2).getString("label"))
        assertEquals("[已脱敏]", fields.getJSONObject(2).getString("value"))
        assertEquals("段落 <img src=x onerror=alert(1)> | 换行\n第二行 访问条件 & 值", first.getJSONArray("paragraphs").getString(0))
        val second = sections.getJSONObject(1)
        assertEquals("证据表", second.getString("title"))
        val table = second.getJSONObject("table")
        assertEquals("列二 & <x>", table.getJSONArray("headers").getString(1))
        val rows = table.getJSONArray("rows")
        assertEquals(2, rows.length())
        assertEquals("a|b", rows.getJSONArray(0).getString(0))
        assertEquals("[已脱敏]", rows.getJSONArray(0).getString(1))
        assertEquals("line1\nline2", rows.getJSONArray(1).getString(0))
        assertEquals("[已脱敏]", rows.getJSONArray(1).getString(1))
        assertTrue(jsonRaw.contains("\"line1\\nline2\""))

        // PDF：解码文本流后内容完整（原始 < > 在 PDF 中是普通字形，不构成 HTML 注入）。
        assertTrue(pdf.plainText.contains(ReportSanitizer.text(doc.title)))
        assertTrue(pdf.plainText.contains("资料 <b>\"A&B\"</b> [已脱敏]"))
        assertTrue(pdf.plainText.contains("标签 <x>"))
        assertTrue(pdf.plainText.contains("值 & \"带引号\" <b>bold</b>"))
        assertTrue(pdf.plainText.contains("UID: [已脱敏]"))
        assertTrue(pdf.plainText.contains("line1"))
        assertTrue(pdf.plainText.contains("a|b"))
        assertTrue(pdf.plainText.contains("普通说明，不应被删除。"))
        assertTrue(pdf.lines.any { it.contains("第 1 / ${pdf.pageCount} 页 · 已脱敏 · 仅本地生成") })
    }

    @Test
    fun pdf_export_has_valid_xref_objects_trailer_and_decodable_single_file_content() {
        val analysis = partialAnalysis()
        val doc = ReportCenter.singleFileAnalysis(analysis, t)
        val bytes = ReportRenderer.render(doc, ReportFormat.PDF)
        val pdf = parsePdf(bytes)
        assertTrue(pdf.pageCount >= 1)
        assertEquals(5 + pdf.pageCount * 2, pdf.objects.size)
        assertTrue(pdf.raw.startsWith("%PDF-1.4\n%"))
        assertTrue(pdf.objects.getValue(1).contains("/Type /Catalog /Pages 2 0 R"))
        assertTrue(pdf.objects.getValue(2).contains("/Count ${pdf.pageCount}"))
        assertTrue(pdf.lines.contains("单文件分析报告"))
        assertTrue(pdf.lines.contains("生成时间：2025-01-01 00:00:00 UTC"))
        assertTrue(pdf.lines.contains("UID: [已脱敏]"))
        assertTrue(pdf.lines.any { it.contains("59 块 / 944 字节 / 92.2%") })
        assertTrue(pdf.lines.any { it.contains("1 块 / 16 字节 / 1.6%") })
        assertTrue(pdf.lines.any { it.contains("4 块 / 64 字节 / 6.3%") })
        assertTrue(pdf.lines.any { it.contains("证据原则") || it.contains("未读取与未知数据不被判定为损坏") })
        assertTrue(pdf.lines.any { it.startsWith("S03") && it.contains("  |  4  |  0") })
        assertTrue(pdf.lines.any { it.contains("第 1 / ${pdf.pageCount} 页 · 已脱敏 · 仅本地生成") })
        assertNoRawSecrets(pdf.plainText, uidLabel, keyA, keyB)
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains(uidLabel))
    }

    @Test
    fun pdf_export_paginates_large_reports_and_keeps_all_pages_and_content() {
        val rows = (1..90).map { index ->
            listOf("S%02d".format(index % 16), "行 $index " + "证据完整性".repeat(14))
        }
        val paragraphs = (1..25).map { index ->
            "说明段落 $index：" + "未知与未读取不推断为损坏。".repeat(8)
        }
        val doc = ReportDocument(
            type = ReportType.BATCH_STATISTICS,
            title = "超长批量报告",
            subject = "分页验证",
            generatedAt = t,
            sections = listOf(
                ReportSection(title = "长文本与明细", paragraphs = paragraphs, table = ReportTable(listOf("扇区", "说明"), rows))
            )
        )
        val pdf = parsePdf(ReportRenderer.render(doc, ReportFormat.PDF))
        assertTrue("长报告应自动分页，实际页数=${pdf.pageCount}", pdf.pageCount >= 3)
        assertEquals(pdf.pageCount, pdf.objects.keys.count { it >= 6 && it % 2 == 0 })
        for (page in 1..pdf.pageCount) {
            assertTrue("每页应有页码 $page", pdf.lines.any { it == "第 $page / ${pdf.pageCount} 页 · 已脱敏 · 仅本地生成" })
        }
        assertTrue(pdf.plainText.contains("超长批量报告"))
        assertTrue(pdf.plainText.contains("说明段落 1："))
        assertTrue(pdf.plainText.contains("说明段落 25："))
        assertTrue(pdf.plainText.contains("行 1 证据完整性证据完整性"))
        assertTrue(pdf.plainText.contains("行 90 证据完整性证据完整性"))
        assertTrue(pdf.lines.any { it.contains("证据完整性证据完整性证据完整性") })
    }

    @Test
    fun report_metadata_filenames_renderer_contract_and_empty_document_are_consistent() {
        val stems = mapOf(
            ReportType.SINGLE_FILE_ANALYSIS to "single-file-analysis",
            ReportType.FILE_INTEGRITY to "file-integrity",
            ReportType.SNAPSHOT_DIFF to "snapshot-diff",
            ReportType.BATCH_STATISTICS to "batch-statistics",
            ReportType.GROUP_HEALTH to "group-health"
        )
        val mime = mapOf(
            ReportFormat.HTML to "text/html",
            ReportFormat.PDF to "application/pdf",
            ReportFormat.MARKDOWN to "text/markdown",
            ReportFormat.JSON to "application/json"
        )
        val extensions = mapOf(
            ReportFormat.HTML to "html",
            ReportFormat.PDF to "pdf",
            ReportFormat.MARKDOWN to "md",
            ReportFormat.JSON to "json"
        )
        for ((type, stem) in stems) {
            val doc = ReportDocument(type, type.title, "对象", t, emptyList())
            for (format in ReportFormat.values()) {
                assertEquals("$stem-20250101-000000.${extensions.getValue(format)}", doc.fileName(format))
                assertEquals(doc.fileName(format), ReportRenderer.safeFileName(doc, format))
                assertEquals(mime.getValue(format), ReportRenderer.mimeType(format))
                assertEquals(extensions.getValue(format), ReportRenderer.extension(format))
                assertTrue(Regex("[A-Za-z0-9._-]+").matches(ReportRenderer.safeFileName(doc, format)))
            }
        }
        val empty = ReportDocument(ReportType.FILE_INTEGRITY, ReportType.FILE_INTEGRITY.title, "空报告", t, emptyList())
        val md = String(ReportRenderer.render(empty, ReportFormat.MARKDOWN), Charsets.UTF_8)
        assertEquals(md, ReportRenderer.previewText(empty))
        assertTrue(md.startsWith("# 文件完整性报告\n"))
        assertTrue(md.contains("> **空报告**  "))
        assertTrue(md.contains("*${ReportCenter.CONFIDENTIALITY_NOTICE}*"))
        assertTrue(String(ReportRenderer.render(empty, ReportFormat.HTML), Charsets.UTF_8).contains("<h1>文件完整性报告</h1>"))
        val json = JSONObject(String(ReportRenderer.render(empty, ReportFormat.JSON), Charsets.UTF_8))
        assertEquals("file_integrity", json.getString("type"))
        assertEquals(0, json.getJSONArray("sections").length())
        val pdf = parsePdf(ReportRenderer.render(empty, ReportFormat.PDF))
        assertEquals(1, pdf.pageCount)
        assertTrue(pdf.plainText.contains("文件完整性报告"))
        assertTrue(pdf.plainText.contains("空报告"))
        assertTrue(pdf.lines.any { it.contains("第 1 / 1 页 · 已脱敏 · 仅本地生成") })
    }
}
