package de.syss.MifareClassicTool.library.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisCenterTest {

    private fun analyze(lines: Array<String>, name: String = "synthetic.dump"): FileAnalysis =
        LocalFileAnalyzer.analyze(name, lines.joinToString("\n").toByteArray(Charsets.UTF_8))

    @Test
    fun completeValidDumpReportsPositiveEvidenceWithoutConfirmedAnomaly() {
        val a = analyze(AnalysisTestFixtures.dump1k())
        val insights = AnalysisCenter.insights(a)
        val codes = insights.map { it.code }
        assertTrue(codes.contains(InsightCode.FORMAT_VALID))
        assertTrue(codes.contains(InsightCode.EVIDENCE_COMPLETE))
        assertFalse(codes.contains(InsightCode.ANOMALY_CONFIRMED))
        assertEquals(a.capacityBlocks, insights.first { it.code == InsightCode.EVIDENCE_COMPLETE }.count)
    }

    @Test
    fun unreadSectorIsPartialEvidenceNotConfirmedAnomaly() {
        val a = analyze(AnalysisTestFixtures.dump1k(unreadSectors = setOf(4)), "unread.dump")
        val insights = AnalysisCenter.insights(a)
        val codes = insights.map { it.code }
        assertTrue(codes.contains(InsightCode.EVIDENCE_PARTIAL))
        assertFalse(codes.contains(InsightCode.ANOMALY_CONFIRMED))
        // 整个 `*Sector` 没有密钥/读取证据：沿用 P22 引擎归为 UNKNOWN，而不是已确认异常。
        assertTrue(a.sectors.first { it.sectorNumber == 4 }.unknownBlocks > 0)
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.UNKNOWN).any { it.sectorNumber == 4 })
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.ANOMALY).none { it.sectorNumber == 4 })
    }

    @Test
    fun explicitNoDataBlockIsUnreadEvidenceNotUnknownOrAnomaly() {
        val a = analyze(AnalysisTestFixtures.dump1k(noDataBlock = 4 to 0), "no-data.dump")
        val sector = a.sectors.first { it.sectorNumber == 4 }
        assertEquals(1, sector.unreadBlocks)
        assertEquals(EvidenceKind.UNREAD, sector.blocks.first { it.blockInSector == 0 }.evidence)
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.UNREAD).any { it.sectorNumber == 4 })
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.ANOMALY).none { it.sectorNumber == 4 })
        assertTrue(AnalysisCenter.insights(a).any { it.code == InsightCode.EVIDENCE_PARTIAL })
        assertFalse(AnalysisCenter.insights(a).any { it.code == InsightCode.ANOMALY_CONFIRMED })
    }

    @Test
    fun confirmedTruncationAppearsAsAnomalyAndFilterKeepsSectorOrder() {
        val a = analyze(AnalysisTestFixtures.dump1k(truncatedSector = 5), "truncated.dump")
        val insights = AnalysisCenter.insights(a)
        assertTrue(insights.any { it.code == InsightCode.ANOMALY_CONFIRMED && it.confirmed })
        val anomalySectors = AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.ANOMALY)
        assertTrue(anomalySectors.any { it.sectorNumber == 5 })
        assertEquals(anomalySectors.map { it.sectorNumber }.sorted(), anomalySectors.map { it.sectorNumber })
        assertEquals(AnalysisCenter.countFor(a.sectors, EvidenceFilter.ANOMALY), anomalySectors.size)
    }

    @Test
    fun blockFilterNeverShowsUnrelatedEvidenceClasses() {
        val a = analyze(
            AnalysisTestFixtures.dump1k(unreadSectors = setOf(4), noDataBlock = 6 to 0, truncatedSector = 5)
        )
        a.sectors.forEach { sector ->
            listOf(
                EvidenceFilter.READ to EvidenceKind.READ,
                EvidenceFilter.UNREAD to EvidenceKind.UNREAD,
                EvidenceFilter.UNKNOWN to EvidenceKind.UNKNOWN,
                EvidenceFilter.ANOMALY to EvidenceKind.ANOMALY
            ).forEach { (filter, expected) ->
                assertTrue(AnalysisCenter.blocksFor(sector, filter).all { it.evidence == expected })
            }
        }
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.UNREAD).any { it.sectorNumber == 6 })
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.UNKNOWN).any { it.sectorNumber == 4 })
        assertTrue(AnalysisCenter.filterSectors(a.sectors, EvidenceFilter.ANOMALY).any { it.sectorNumber == 5 })
        val all = a.sectors.flatMap { it.blocks }.map { it.cardBlockIndex }.toSet()
        val filtered = a.sectors.flatMap { AnalysisCenter.blocksFor(it, EvidenceFilter.READ) }
            .map { it.cardBlockIndex }.toSet()
        assertTrue(all.containsAll(filtered))
    }

    @Test
    fun unknownBlocksStayUnknownAndDoNotBecomeAnomalies() {
        val valid = analyze(AnalysisTestFixtures.dump1k())
        val syntheticUnknown = valid.copy(
            readBlocks = valid.readBlocks - 1,
            unknownBlocks = valid.unknownBlocks + 1,
            anomalyBlocks = 0,
            anomalies = emptyList(),
            health = FileHealth.PARTIAL_EVIDENCE
        )
        val insights = AnalysisCenter.insights(syntheticUnknown)
        assertTrue(insights.any { it.code == InsightCode.EVIDENCE_PARTIAL })
        assertFalse(insights.any { it.code == InsightCode.ANOMALY_CONFIRMED })
    }

    @Test
    fun sourceContextsAreAlwaysReadOnlyAndSafeTitlesAreSingleLine() {
        val local = AnalysisCenter.contextForLocalFile("card.dump")
        val snapshot = AnalysisCenter.contextForSnapshot("Card", "1234567890abcdef", "card.dump", 0L)
        val editor = AnalysisCenter.contextForEditorBuffer("draft.dump")
        assertTrue(local.readOnly && snapshot.readOnly && editor.readOnly)
        assertEquals(AnalysisSourceKind.LIBRARY_SNAPSHOT, snapshot.kind)
        assertEquals("1234567890abcdef", snapshot.snapshotId)
        assertEquals("a b", AnalysisCenter.safeTitle("a\nb\r"))
        assertEquals("未命名来源", AnalysisCenter.safeTitle("  \n "))
    }
}
