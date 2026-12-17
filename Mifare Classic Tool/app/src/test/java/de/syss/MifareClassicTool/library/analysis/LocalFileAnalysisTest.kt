package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.library.files.Hashing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalFileAnalysisTest {

    @Test
    fun valid_text_dump_reports_complete_read_evidence_and_consistent_capacity() {
        val bytes = AnalysisTestFixtures.valid1kBytes()
        val analysis = LocalFileAnalyzer.analyze("  valid-card.dump  ", bytes)

        assertEquals("valid-card.dump", analysis.fileName)
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT, analysis.format)
        assertEquals(FormatCheckStatus.VALID, analysis.formatCheck.status)
        assertTrue(analysis.formatCheck.wellFormed)
        assertTrue(analysis.formatCheck.canImport)
        assertEquals("MCT Dump 文本结构校验通过", analysis.formatCheck.message)
        assertEquals(FileHealth.HEALTHY, analysis.health)
        assertEquals(bytes.size.toLong(), analysis.fileSizeBytes)
        assertEquals(Hashing.sha256(bytes), analysis.contentSha256)
        assertEquals("fa-" + Hashing.sha256(bytes).take(16) + "-" + bytes.size, analysis.id)
        assertEquals(1024L, analysis.capacityBytes)
        assertEquals(64, analysis.capacityBlocks)
        assertEquals(16, analysis.sectorCount)
        assertEquals(64, analysis.readBlocks)
        assertEquals(0, analysis.unreadBlocks)
        assertEquals(0, analysis.unknownBlocks)
        assertEquals(0, analysis.anomalyBlocks)
        assertEquals(1024L, analysis.readBytes)
        assertEquals(0L, analysis.unreadBytes)
        assertEquals(0L, analysis.unknownBytes)
        assertEquals(0L, analysis.anomalyBytes)
        assertEquals(1.0f, analysis.readRatio, 0.0001f)
        assertEquals(1.0f, analysis.inspectedRatio, 0.0001f)
        assertTrue(analysis.anomalies.isEmpty())
        assertTrue(analysis.sectors.all { it.expectedBlocks == 4 && it.readBlocks == 4 })
        assertTrue(analysis.sectors.flatMap { it.blocks }.all { it.evidence == EvidenceKind.READ })
        assertEquals(1, analysis.valueBlocks)
        assertEquals(0, analysis.noKeySectors)
        assertEquals(0, analysis.invalidAcSectors)
        assertNotNull(analysis.structure)
        assertCapacityInvariants(analysis)
    }

    @Test
    fun known_binary_sizes_map_to_the_exact_mifare_classic_sector_geometry() {
        val expected = mapOf(
            320 to Triple(5, 20, 320L),
            1024 to Triple(16, 64, 1024L),
            2048 to Triple(32, 128, 2048L),
            4096 to Triple(40, 256, 4096L)
        )
        for ((size, geometry) in expected) {
            val bytes = ByteArray(size)
            val analysis = LocalFileAnalyzer.analyze("card-$size.mfd", bytes)
            assertEquals(LocalFileFormat.MFD_BINARY, analysis.format)
            assertEquals(FormatCheckStatus.UNVERIFIED, analysis.formatCheck.status)
            assertFalse(analysis.formatCheck.wellFormed)
            assertTrue(analysis.formatCheck.canImport)
            assertEquals(FileHealth.UNVERIFIED_FORMAT, analysis.health)
            assertEquals(size.toLong(), analysis.fileSizeBytes)
            assertEquals(geometry.first, analysis.sectorCount)
            assertEquals(geometry.second, analysis.capacityBlocks)
            assertEquals(geometry.third, analysis.capacityBytes)
            assertEquals(0, analysis.readBlocks)
            assertEquals(0, analysis.unreadBlocks)
            assertEquals(geometry.second, analysis.unknownBlocks)
            assertEquals(0, analysis.anomalyBlocks)
            assertEquals(0L, analysis.readBytes)
            assertEquals(0L, analysis.unreadBytes)
            assertEquals(geometry.third, analysis.unknownBytes)
            assertEquals(0L, analysis.anomalyBytes)
            assertEquals(0.0f, analysis.readRatio, 0.0001f)
            assertEquals(0.0f, analysis.inspectedRatio, 0.0001f)
            assertTrue(analysis.sectors.all { it.unknownBlocks == it.expectedBlocks })
            assertTrue(analysis.sectors.flatMap { it.blocks }.all { it.evidence == EvidenceKind.UNKNOWN })
            assertTrue(analysis.anomalies.isEmpty())
            assertNull(analysis.structure)
            assertCapacityInvariants(analysis)
        }

        val fourK = LocalFileAnalyzer.analyze("four-k.mfd", ByteArray(4096))
        val high = fourK.sectors.first { it.sectorNumber == 32 }
        assertEquals(16, high.expectedBlocks)
        assertEquals(256, high.capacityBytes)
        assertEquals(128, high.blocks.first().cardBlockIndex)
        assertEquals(143, high.blocks.last().cardBlockIndex)
        assertEquals("数据块", high.blocks.first().role)
        assertEquals("扇区尾块", high.blocks.last().role)
        assertTrue(fourK.sectors.filter { it.sectorNumber < 32 }.all { it.expectedBlocks == 4 })
        assertTrue(fourK.sectors.filter { it.sectorNumber >= 32 }.all { it.expectedBlocks == 16 })
    }

    @Test
    fun unrecognized_binary_does_not_invent_logical_capacity_or_partial_unknown_bytes() {
        // .bin/.mfd/.dump 按二进制候选处理；其他扩展名走文本探测，不在此处假定二进制。
        for (name in listOf("mystery.bin", "mystery.mfd")) {
            val bytes = byteArrayOf(0, 1, 2, 3)
            val analysis = LocalFileAnalyzer.analyze(name, bytes)

            assertEquals(LocalFileFormat.MFD_BINARY, analysis.format)
            assertEquals(FormatCheckStatus.UNVERIFIED, analysis.formatCheck.status)
            assertTrue(analysis.formatCheck.canImport)
            assertEquals("未验证（非文本结构）", analysis.cardKindLabel)
            assertEquals(4L, analysis.fileSizeBytes)
            assertEquals(Hashing.sha256(bytes), analysis.contentSha256)
            // 没有块布局证据时不能杜撰容量，也不能出现“有未知字节、却无对应未知块”的不一致。
            assertEquals(0L, analysis.capacityBytes)
            assertEquals(0, analysis.capacityBlocks)
            assertEquals(0, analysis.sectorCount)
            assertEquals(0, analysis.unknownBlocks)
            assertEquals(0L, analysis.unknownBytes)
            assertEquals(0L, analysis.readBytes + analysis.unreadBytes + analysis.anomalyBytes)
            assertEquals(FileHealth.UNVERIFIED_FORMAT, analysis.health)
            assertTrue(analysis.sectors.isEmpty())
            assertCapacityInvariants(analysis)
        }
    }

    @Test
    fun whole_unread_sector_and_nodata_block_are_partial_evidence_not_confirmed_damage() {
        val bytes = fixtureBytes(
            AnalysisTestFixtures.dump1k(
                unreadSectors = setOf(3),
                noDataBlock = 5 to 0
            )
        )
        val analysis = LocalFileAnalyzer.analyze("partial.dump", bytes)

        assertEquals(LocalFileFormat.MCT_DUMP_TEXT, analysis.format)
        assertEquals(FormatCheckStatus.WARNINGS, analysis.formatCheck.status)
        assertTrue(analysis.formatCheck.wellFormed)
        assertTrue(analysis.formatCheck.canImport)
        assertTrue(analysis.formatCheck.message.contains("未将其视为损坏"))
        assertEquals(FileHealth.PARTIAL_EVIDENCE, analysis.health)
        assertEquals(64, analysis.capacityBlocks)
        assertEquals(1024L, analysis.capacityBytes)
        assertEquals(16, analysis.sectorCount)
        assertEquals(59, analysis.readBlocks)
        assertEquals(1, analysis.unreadBlocks)
        assertEquals(4, analysis.unknownBlocks)
        assertEquals(0, analysis.anomalyBlocks)
        assertEquals(59 * 16L, analysis.readBytes)
        assertEquals(16L, analysis.unreadBytes)
        assertEquals(64L, analysis.unknownBytes)
        assertEquals(0L, analysis.anomalyBytes)
        assertEquals(1, analysis.noKeySectors)
        assertTrue(analysis.anomalies.none { it.confirmed })
        assertTrue(analysis.sectors.none { it.anomalyBlocks > 0 })
        val unreadSector = analysis.sectors.first { it.sectorNumber == 3 }
        assertEquals(4, unreadSector.unknownBlocks)
        assertEquals(0, unreadSector.readBlocks)
        assertEquals(0, unreadSector.readPercent)
        val noDataSector = analysis.sectors.first { it.sectorNumber == 5 }
        assertEquals(3, noDataSector.readBlocks)
        assertEquals(1, noDataSector.unreadBlocks)
        assertEquals(EvidenceKind.UNREAD, noDataSector.blocks.first { it.blockInSector == 0 }.evidence)
        assertEquals(EvidenceKind.READ, noDataSector.blocks.first { it.blockInSector == 1 }.evidence)
        assertEquals(75, noDataSector.readPercent)
        assertEquals(59f / 64f, analysis.readRatio, 0.0001f)
        assertEquals(60f / 64f, analysis.inspectedRatio, 0.0001f)
        assertEquals(1f / 64f, analysis.unreadRatio, 0.0001f)
        assertEquals(4f / 64f, analysis.unknownRatio, 0.0001f)
        assertCapacityInvariants(analysis)
    }

    @Test
    fun nodata_block_only_is_never_counted_as_an_anomaly_or_confirmed_damage() {
        val bytes = fixtureBytes(AnalysisTestFixtures.dump1k(noDataBlock = 2 to 1))
        val analysis = LocalFileAnalyzer.analyze("missing-one-block.dump", bytes)

        assertEquals(FormatCheckStatus.WARNINGS, analysis.formatCheck.status)
        assertTrue(analysis.formatCheck.wellFormed)
        assertEquals(FileHealth.PARTIAL_EVIDENCE, analysis.health)
        assertEquals(63, analysis.readBlocks)
        assertEquals(1, analysis.unreadBlocks)
        assertEquals(0, analysis.unknownBlocks)
        assertEquals(0, analysis.anomalyBlocks)
        assertEquals(1008L, analysis.readBytes)
        assertEquals(16L, analysis.unreadBytes)
        assertTrue(analysis.anomalies.isEmpty())
        assertTrue(analysis.anomalies.none { it.confirmed })
        // 明确的“未读取”仍属于已获得的检查结果；未知鉴权才不计入 inspectedRatio。
        assertEquals(1.0f, analysis.inspectedRatio, 0.0001f)
        assertCapacityInvariants(analysis)
    }

    @Test
    fun truncated_sector_produces_a_confirmed_structural_anomaly() {
        val bytes = fixtureBytes(AnalysisTestFixtures.dump1k(truncatedSector = 6))
        val analysis = LocalFileAnalyzer.analyze("truncated.dump", bytes)

        assertEquals(LocalFileFormat.MCT_DUMP_TEXT, analysis.format)
        assertEquals(FormatCheckStatus.WARNINGS, analysis.formatCheck.status)
        assertFalse(analysis.formatCheck.wellFormed)
        assertTrue(analysis.formatCheck.canImport)
        assertTrue(analysis.formatCheck.message.contains("结构异常"))
        assertEquals(FileHealth.ATTENTION, analysis.health)
        val confirmed = analysis.anomalies.filter { it.confirmed }
        assertTrue(confirmed.isNotEmpty())
        assertTrue(confirmed.any { it.code == "STRUCTURE_INCOMPLETE" && it.sector == 6 })
        assertCapacityInvariants(analysis)
    }

    @Test
    fun empty_and_unknown_files_are_not_misrepresented_as_parsed_structurally_valid_dumps() {
        val empty = LocalFileAnalyzer.analyze("  ", ByteArray(0))
        assertEquals("未命名文件", empty.fileName)
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT, empty.format)
        assertEquals(FormatCheckStatus.INVALID, empty.formatCheck.status)
        assertFalse(empty.formatCheck.wellFormed)
        assertFalse(empty.formatCheck.canImport)
        assertEquals(FileHealth.INVALID_FORMAT, empty.health)
        assertEquals(0L, empty.fileSizeBytes)
        assertEquals(Hashing.sha256(ByteArray(0)), empty.contentSha256)
        assertTrue(empty.formatCheck.message.contains("文件为空"))
        assertCapacityInvariants(empty)

        val plain = "plain notes, definitely not a dump".toByteArray()
        val unknown = LocalFileAnalyzer.analyze("notes.md", plain)
        assertEquals(LocalFileFormat.UNKNOWN, unknown.format)
        assertEquals(FormatCheckStatus.UNVERIFIED, unknown.formatCheck.status)
        assertFalse(unknown.formatCheck.wellFormed)
        assertTrue(unknown.formatCheck.canImport)
        assertEquals(FileHealth.UNVERIFIED_FORMAT, unknown.health)
        assertEquals(plain.size.toLong(), unknown.fileSizeBytes)
        assertEquals(0L, unknown.capacityBytes)
        assertEquals(0L, unknown.unknownBytes)
        assertEquals("未确认", unknown.cardKindLabel)
        assertTrue(unknown.anomalies.isEmpty())
        assertCapacityInvariants(unknown)

        val mislabeled = LocalFileAnalyzer.analyze("notes.txt", plain)
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT, mislabeled.format)
        assertEquals(FormatCheckStatus.INVALID, mislabeled.formatCheck.status)
        assertFalse(mislabeled.formatCheck.canImport)
        assertEquals(FileHealth.INVALID_FORMAT, mislabeled.health)
        assertTrue(mislabeled.formatCheck.message.contains("扇区头"))
        assertCapacityInvariants(mislabeled)
    }

    @Test
    fun analyze_file_honors_the_in_memory_limit_without_reading_oversize_content() {
        val bytes = AnalysisTestFixtures.valid1kBytes()
        val file = File.createTempFile("p22-analysis-", ".dump")
        try {
            file.writeBytes(bytes)

            val atLimit = LocalFileAnalyzer.analyzeFile(file, maxBytes = bytes.size)
            assertEquals(LocalFileFormat.MCT_DUMP_TEXT, atLimit.format)
            assertEquals(FormatCheckStatus.VALID, atLimit.formatCheck.status)
            assertEquals(FileHealth.HEALTHY, atLimit.health)
            assertEquals(1024L, atLimit.capacityBytes)
            assertEquals(Hashing.sha256(bytes), atLimit.contentSha256)
            assertEquals(file.name, atLimit.fileName)

            val overLimit = LocalFileAnalyzer.analyzeFile(file, maxBytes = 32)
            assertEquals(file.name, overLimit.fileName)
            assertEquals(bytes.size.toLong(), overLimit.fileSizeBytes)
            assertEquals("fa-oversize-${bytes.size}", overLimit.id)
            assertEquals("", overLimit.contentSha256)
            assertEquals(LocalFileFormat.UNKNOWN, overLimit.format)
            assertEquals(FormatCheckStatus.UNVERIFIED, overLimit.formatCheck.status)
            assertTrue(overLimit.formatCheck.canImport)
            assertTrue(overLimit.formatCheck.message.contains("超过"))
            assertEquals(FileHealth.UNVERIFIED_FORMAT, overLimit.health)
            assertEquals(0L, overLimit.capacityBytes)
            assertEquals(0L, overLimit.unknownBytes)
            assertEquals(0, overLimit.sectorCount)
            assertCapacityInvariants(overLimit)
        } finally {
            file.delete()
        }
    }

    @Test
    fun history_points_are_sorted_and_batch_summaries_count_only_available_evidence() {
        val samples = listOf(
            300L to Triple(2048L, AnalysisTestFixtures.FULL_SHA_B, "source-b"),
            100L to Triple(1024L, AnalysisTestFixtures.FULL_SHA_A, "source-a"),
            200L to Triple(1536L, "0123456789abcdef0123456789abcdef", "source-c")
        )
        val trend = LocalFileAnalyzer.historyFromSnapshots(samples)
        assertEquals(3, trend.count)
        assertEquals(listOf(100L, 200L, 300L), trend.points.map { it.timestamp })
        assertEquals(100L, trend.firstAt)
        assertEquals(300L, trend.lastAt)
        assertEquals(1024L, trend.minBytes)
        assertEquals(2048L, trend.maxBytes)
        assertEquals(1024L, trend.firstToLastDeltaBytes)
        assertEquals("source-a", trend.points.first().source)
        assertTrue(trend.points.all { it.shortSha256.length == 12 })
        assertEquals(AnalysisTestFixtures.FULL_SHA_B.take(12), trend.points.last().shortSha256)
        assertEquals(0, HistoryTrend.NONE.count)
        assertNull(HistoryTrend.NONE.firstAt)
        assertNull(HistoryTrend.NONE.firstToLastDeltaBytes)

        val valid = LocalFileAnalyzer.analyze("valid.dump", AnalysisTestFixtures.valid1kBytes(), trend)
        val partial = LocalFileAnalyzer.analyze("partial.dump", AnalysisTestFixtures.unread1kBytes())
        val attention = LocalFileAnalyzer.analyze(
            "truncated.dump",
            fixtureBytes(AnalysisTestFixtures.dump1k(truncatedSector = 6))
        )
        val invalid = LocalFileAnalyzer.analyze("empty.dump", ByteArray(0))
        val unknown = LocalFileAnalyzer.analyze("notes.md", "not a dump".toByteArray())
        val binary = LocalFileAnalyzer.analyze("card.mfd", ByteArray(320))
        val summary = LocalFileAnalyzer.aggregate(
            listOf(
                BatchHealthItem("c1", "资料 1", "s1", "valid.dump", valid),
                BatchHealthItem("c2", "资料 2", "s2", "partial.dump", partial),
                BatchHealthItem("c3", "资料 3", "s3", "truncated.dump", attention),
                BatchHealthItem("c4", "资料 4", "s4", "empty.dump", invalid),
                BatchHealthItem("c5", "资料 5", "s5", "notes.md", unknown),
                BatchHealthItem("c6", "资料 6", "s6", "card.mfd", binary),
                BatchHealthItem("c7", "资料 7", "s7", "missing.dump", null, "无法读取")
            )
        )
        assertEquals(7, summary.total)
        assertEquals(1, summary.healthy)
        assertEquals(1, summary.partialEvidence)
        assertEquals(1, summary.attention)
        assertEquals(1, summary.invalidFormat)
        assertEquals(2, summary.unverifiedFormat)
        assertEquals(1, summary.unreadable)
        val analyzed = listOf(valid, partial, attention, invalid, unknown, binary)
        assertEquals(analyzed.sumOf { it.fileSizeBytes }, summary.totalFileBytes)
        assertEquals(analyzed.sumOf { it.capacityBlocks }, summary.capacityBlocks)
        assertEquals(analyzed.sumOf { it.readBlocks }, summary.readBlocks)
        assertEquals(analyzed.sumOf { it.unreadBlocks }, summary.unreadBlocks)
        assertEquals(analyzed.sumOf { it.unknownBlocks }, summary.unknownBlocks)
        assertEquals(analyzed.sumOf { it.anomalyBlocks }, summary.anomalyBlocks)
        assertEquals(3, summary.historySnapshots)
        assertEquals(1024L * 3 + 320L, summary.capacityBlocks.toLong() * 16L)
    }

    private fun assertCapacityInvariants(analysis: FileAnalysis) {
        assertEquals(analysis.capacityBlocks.toLong() * 16L, analysis.capacityBytes)
        assertEquals(analysis.sectors.size, analysis.sectorCount)
        assertEquals(analysis.capacityBlocks, analysis.sectors.sumOf { it.expectedBlocks })
        assertEquals(analysis.capacityBytes, analysis.sectors.sumOf { it.capacityBytes.toLong() })
        for (sector in analysis.sectors) {
            assertEquals(sector.expectedBlocks, sector.blockCount)
            assertEquals(sector.expectedBlocks, sector.blocks.size)
            assertEquals(sector.expectedBlocks.toLong() * 16L, sector.capacityBytes.toLong())
            assertEquals(sector.expectedBlocks * 16, sector.blocks.sumOf { it.bytes })
            assertEquals(sector.readBlocks, sector.blocks.count { it.evidence == EvidenceKind.READ })
            assertEquals(sector.unreadBlocks, sector.blocks.count { it.evidence == EvidenceKind.UNREAD })
            assertEquals(sector.unknownBlocks, sector.blocks.count { it.evidence == EvidenceKind.UNKNOWN })
            assertEquals(sector.anomalyBlocks, sector.blocks.count { it.evidence == EvidenceKind.ANOMALY })
            assertEquals(sector.blockCount, sector.readBlocks + sector.unreadBlocks + sector.unknownBlocks + sector.anomalyBlocks)
            assertEquals(sector.blocks.map { it.blockInSector }, (0 until sector.expectedBlocks).toList())
        }
        assertEquals(analysis.sectors.sumOf { it.readBlocks }, analysis.readBlocks)
        assertEquals(analysis.sectors.sumOf { it.unreadBlocks }, analysis.unreadBlocks)
        assertEquals(analysis.sectors.sumOf { it.unknownBlocks }, analysis.unknownBlocks)
        assertEquals(analysis.sectors.sumOf { it.anomalyBlocks }, analysis.anomalyBlocks)
        assertEquals(analysis.readBlocks * 16L, analysis.readBytes)
        assertEquals(analysis.unreadBlocks * 16L, analysis.unreadBytes)
        assertEquals(analysis.unknownBlocks * 16L, analysis.unknownBytes)
        assertEquals(analysis.anomalyBlocks * 16L, analysis.anomalyBytes)
        assertEquals(analysis.capacityBlocks, analysis.readBlocks + analysis.unreadBlocks + analysis.unknownBlocks + analysis.anomalyBlocks)
        assertEquals(analysis.capacityBytes, analysis.readBytes + analysis.unreadBytes + analysis.unknownBytes + analysis.anomalyBytes)
        assertTrue(analysis.readRatio in 0.0f..1.0f)
        assertTrue(analysis.inspectedRatio in 0.0f..1.0f)
    }

    private fun fixtureBytes(lines: Array<String>): ByteArray =
        lines.joinToString("\n").toByteArray(Charsets.UTF_8)
}
