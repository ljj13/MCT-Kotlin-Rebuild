/*
 * P18-M1.7: report leakage regression + large-dump smoke benchmark.
 *
 * 1) The v2 semantic report and the diff report are DESIGNED to never
 *    contain key material. These tests pin that property against future
 *    regressions, using dumps whose key fields hold the sentinel
 *    FFFFFFFFFFFFFF / B0B1... values that MUST NOT appear.
 * 2) A full 4K dump (40 sectors / 256 blocks) is analyzed and diffed with
 *    a generous wall-clock budget - a smoke test for accidental O(n^2)
 *    regressions, not a benchmark.
 */
package de.syss.MifareClassicTool

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M1ReportLeakageAndPerfTest {

    private val keyASentinel = "A1A1A1A1A1A1"
    private val keyBSentinel = "B2B2B2B2B2B2"

    /** Trailer whose key fields carry recognizable sentinels. */
    private val trailer = keyASentinel + "FF0780" + "69" + keyBSentinel

    private fun full1k(): Array<String> {
        val lines = mutableListOf<String>()
        for (s in 0..15) {
            lines.add("+Sector: $s")
            repeat(3) { lines.add("00000000000000000000000000000000") }
            lines.add(trailer)
        }
        return lines.toTypedArray()
    }

    /** Full 4K: 32 x 4-block sectors + 8 x 16-block sectors. */
    private fun full4k(): Array<String> {
        val lines = mutableListOf<String>()
        for (s in 0..39) {
            lines.add("+Sector: $s")
            val dataBlocks = if (s >= 32) 15 else 3
            repeat(dataBlocks) { lines.add("00000000000000000000000000000000") }
            lines.add(trailer)
        }
        return lines.toTypedArray()
    }

    // ------------------------------------------------------------------
    // Report leakage
    // ------------------------------------------------------------------

    @Test
    fun testV2ReportNeverContainsKeyMaterial() {
        val d = M1Semantics.analyze(full1k())!!
        val report = M1Semantics.formatReportV2(d)
        assertFalse(report.contains("keyA="))
        assertFalse(report.contains("keyB="))
        assertFalse(report.contains(keyASentinel))
        assertFalse(report.contains(keyBSentinel))
    }

    @Test
    fun testV2Report4kNeverContainsKeyMaterial() {
        val d = M1Semantics.analyze(full4k())!!
        val report = M1Semantics.formatReportV2(d)
        assertFalse(report.contains(keyASentinel))
        assertFalse(report.contains(keyBSentinel))
    }

    @Test
    fun testDiffReportNeverContainsKeyMaterial() {
        val a = full1k()
        val b = full1k().also {
            it[2] = "11111111111111111111111111111111" // change one data block
        }
        val diff = M1Differ.diff(a, b)!!
        val report = M1Differ.formatDiffReport(diff)
        assertFalse(report.contains(keyASentinel))
        assertFalse(report.contains(keyBSentinel))
        assertFalse(report.contains("keyA="))
        assertFalse(report.contains("keyB="))
    }

    @Test
    fun testSanitizerMasksSentinelKeys() {
        val raw = M1Diagnostics.formatReport(M1Diagnostics.analyzeDump(full1k())!!)
        val clean = M1Sanitizer.sanitizeReport(raw, includeKeys = false)
        assertFalse(clean.contains(keyASentinel))
        assertFalse(clean.contains(keyBSentinel))
    }

    // ------------------------------------------------------------------
    // Large-dump smoke (generous budget, smoke not benchmark)
    // ------------------------------------------------------------------

    @Test
    fun testFull4kAnalyzeAndDiffSmoke() {
        val dump1 = full4k()
        val dump2 = full4k().also {
            it[6] = "22222222222222222222222222222222"  // sector 1, data block 0
            it[201] = "33333333333333333333333333333333" // sector 34, data block 1
        }

        val t0 = System.nanoTime()
        val d1 = M1Semantics.analyze(dump1)
        val d2 = M1Semantics.analyze(dump2)
        val diff = M1Differ.diff(dump1, dump2)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000

        assertTrue(d1 != null && d2 != null && diff != null)
        assertEquals256(d1!!)
        // Two blocks changed + nothing else: sane smoke expectation.
        assertTrue(diff!!.changedBlocks >= 2)
        // Generous ceiling: a pathological O(n^2) blow-up or UI-blocking
        // parse would fail this long before a user notices.
        assertTrue("parse took ${elapsedMs}ms (budget 5000ms)", elapsedMs < 5000)
    }

    private fun assertEquals256(d: M1DiagnosisV2) {
        // 40 sectors: 32 x (3 data + trailer) + 8 x (15 data + trailer)
        // = 32*4 + 8*16 = 256 blocks total.
        assertTrue("expected 256 blocks, got ${d.totalBlocks}", d.totalBlocks == 256)
    }
}
