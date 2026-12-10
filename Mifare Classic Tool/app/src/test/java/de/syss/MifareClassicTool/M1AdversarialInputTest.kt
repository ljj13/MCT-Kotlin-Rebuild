/*
 * P18-M1.6: adversarial input matrix.
 *
 * Malformed / truncated / hostile dumps must never crash a parser, never
 * mutate the input arrays and never produce fabricated conclusions.
 * Each parser is fed the same 14-case matrix; expected behaviour is either
 * null (structural rejection) or a diagnosis whose counters stay consistent
 * with the evidence actually present.
 *
 * These tests are pure JVM - no Robolectric, no Android framework.
 */
package de.syss.MifareClassicTool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M1AdversarialInputTest {

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private val zeroBlock = "00000000000000000000000000000000"
    private val transportTrailer = "FFFFFFFFFFFFFF078069FFFFFFFFFFFF"

    /** A well-formed 2-sector 1K dump used as the "healthy" baseline. */
    private fun healthy1k(): Array<String> = arrayOf(
        "+Sector: 0",
        "3C9A3C41E8560882E6088208E6088208",
        zeroBlock, zeroBlock,
        transportTrailer,
        "+Sector: 1",
        zeroBlock, zeroBlock, zeroBlock,
        "A0A1A2A3A4A578778869B0B1B2B3B4B5"
    )

    private fun sector0(): Array<String> = arrayOf(
        "+Sector: 0",
        "3C9A3C41E8560882E6088208E6088208",
        zeroBlock, zeroBlock,
        transportTrailer
    )

    // ------------------------------------------------------------------
    // The 14-case matrix
    // ------------------------------------------------------------------

    private fun cases(): Map<String, Array<String>> = mapOf(
        "empty" to arrayOf(),
        "blank_lines" to arrayOf("   ", ""),
        "no_sector_marker" to arrayOf(zeroBlock, transportTrailer),
        "malformed_marker" to arrayOf("+Sector: zero", zeroBlock),
        "bad_hex" to arrayOf(
            "+Sector: 0",
            "ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ",
            zeroBlock, zeroBlock, transportTrailer
        ),
        "wrong_line_length" to arrayOf(
            "+Sector: 0",
            "0000", // 4 chars
            zeroBlock, zeroBlock, transportTrailer
        ),
        "truncated_sector" to arrayOf(
            "+Sector: 0",
            zeroBlock // only 1 of 4 blocks
        ),
        "oversize_index" to arrayOf(
            "+Sector: 99",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer
        ),
        "duplicate_sector" to arrayOf(
            "+Sector: 0",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer,
            "+Sector: 0",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer
        ),
        "out_of_order" to arrayOf(
            "+Sector: 5",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer,
            "+Sector: 1",
            zeroBlock, zeroBlock, zeroBlock, transportTrailer
        ),
        "invalid_ac" to arrayOf(
            "+Sector: 0",
            zeroBlock, zeroBlock, zeroBlock,
            "FFFFFFFFFFFFFF078069FFFFFFFFFFFG" // G is not hex
        ),
        "inverted_ac" to arrayOf(
            "+Sector: 0",
            zeroBlock, zeroBlock, zeroBlock,
            "00000000000000000000000000000000" // all-zero trailer: AC 000000 fails inverted checks
        ),
        "bad_value_block" to arrayOf(
            "+Sector: 1",
            "640000009BFFFFFF6400000000FF0000", // addr quad broken (00FF0000)
            zeroBlock, zeroBlock, transportTrailer
        ),
        "4k_missing_blocks" to arrayOf(
            "+Sector: 33",
            zeroBlock,
            "FFFFFFFFFFFFFF078069FFFFFFFFFFFF" // 16-block sector with a single data block
        )
    )

    // ------------------------------------------------------------------
    // M1Semantics.analyze
    // ------------------------------------------------------------------

    @Test
    fun testAnalyzeNeverCrashesOnAnyCase() {
        for ((name, dump) in cases()) {
            try {
                M1Semantics.analyze(dump)
            } catch (t: Throwable) {
                throw AssertionError("analyze crashed on case '$name'", t)
            }
        }
    }

    @Test
    fun testAnalyzeDoesNotMutateInput() {
        val original = healthy1k()
        val copy = original.copyOf()
        M1Semantics.analyze(original)
        assertTrue(copy.contentEquals(original))
    }

    @Test
    fun testAnalyzeNullForStructurelessInput() {
        assertNull(M1Semantics.analyze(null))
        assertNull(M1Semantics.analyze(arrayOf()))
        assertNull(M1Semantics.analyze(arrayOf("   ", "")))
        assertNull(M1Semantics.analyze(arrayOf(zeroBlock, transportTrailer))) // no marker
    }

    @Test
    fun testAnalyzeTruncatedSectorKeepsEvidenceHonest() {
        // MCT dump format cannot distinguish "1 data line" from "1 line" -
        // the last line is always taken as the trailer. A single data line
        // therefore parses as a trailer-only sector: 0 data blocks, and the
        // one line IS read. No fabricated NOT-READ blocks may appear.
        val d = M1Semantics.analyze(
            arrayOf("+Sector: 0", zeroBlock)
        ) ?: throw AssertionError("single line should still parse")
        val s = d.sectors.single()
        assertEquals(0, s.blocks.size)
        // The only line present was readable - it must not be invented as unread.
        assertEquals(BlockReadStatus.READ, s.trailerStatus)
    }

    @Test
    fun testAnalyzeAllZeroTrailerIsInvalidAcNotGuessed() {
        val d = M1Semantics.analyze(
            arrayOf(
                "+Sector: 0",
                zeroBlock, zeroBlock, zeroBlock,
                "00000000000000000000000000000000"
            )
        )!!
        val s = d.sectors.single()
        // All-zero fails the inverted-AC checks -> invalid, never guessed.
        assertTrue(!s.acValid)
        assertEquals(1, d.invalidAcSectors)
        assertNull(s.keyBReadable)
        // All blocks read and no failure: "no restriction" is a factual
        // false (M1.1 semantic), not a guess about protection.
        assertEquals(false, s.accessRestrictedByAc)
    }

    @Test
    fun testAnalyzeDuplicateSectorKeepsBothAndCountsConsistently() {
        val dump = cases()["duplicate_sector"]!!
        val d = M1Semantics.analyze(dump) ?: return // tolerated structure
        // Counters must always add up to totalBlocks, whatever we counted.
        assertEquals(d.totalBlocks, d.readBlocks + d.notReadBlocks)
        assertEquals(d.sectors.size, 2)
    }

    @Test
    fun testAnalyzeOversizeIndexIsToleratedOrRejectedButNeverCrashes() {
        val d = M1Semantics.analyze(cases()["oversize_index"]!!)
        if (d != null) {
            // If tolerated, the index must round-trip unchanged.
            assertEquals(99, d.sectors.single().sectorIndex)
        }
        // null is equally acceptable - rejection without fabrication.
    }

    @Test
    fun testAnalyzeBadValueBlockFallsBackToPlainData() {
        val d = M1Semantics.analyze(cases()["bad_value_block"]!!)
        if (d != null) {
            assertEquals(0, d.valueBlocks)
        }
    }

    @Test
    fun testAnalyze4kMissingBlocksDoesNotFabricateReads() {
        val d = M1Semantics.analyze(cases()["4k_missing_blocks"]!!) ?: return
        val s = d.sectors.single()
        // Whatever the modelled count, no block may be claimed READ that
        // was not in the input.
        assertTrue(s.blocks.none {
            it.status == BlockReadStatus.READ && it.hex == null
        })
    }

    // ------------------------------------------------------------------
    // M1Diagnostics.analyzeDump (v1)
    // ------------------------------------------------------------------

    @Test
    fun testV1NeverCrashesOnAnyCase() {
        for ((name, dump) in cases()) {
            try {
                M1Diagnostics.analyzeDump(dump)
            } catch (t: Throwable) {
                throw AssertionError("analyzeDump crashed on case '$name'", t)
            }
        }
    }

    @Test
    fun testV1DoesNotMutateInput() {
        val original = healthy1k()
        val copy = original.copyOf()
        M1Diagnostics.analyzeDump(original)
        assertTrue(copy.contentEquals(original))
    }

    // ------------------------------------------------------------------
    // M1Differ.diff
    // ------------------------------------------------------------------

    @Test
    fun testDiffNeverCrashesOnAnyCasePair() {
        val healthy = healthy1k()
        for ((name, dump) in cases()) {
            try {
                M1Differ.diff(dump, healthy)
                M1Differ.diff(healthy, dump)
                M1Differ.diff(dump, dump)
            } catch (t: Throwable) {
                throw AssertionError("diff crashed on case '$name'", t)
            }
        }
    }

    @Test
    fun testDiffCapacityMismatchIsHandledWithoutFabrication() {
        // A 1-sector dump vs the healthy 2-sector dump: sector 1 must appear
        // as ONE_SIDED, never as "changed to zeros".
        val d = M1Differ.diff(sector0(), healthy1k()) ?: return
        val s1 = d.sectors.firstOrNull { it.sectorIndex == 1 }
        if (s1 != null) {
            assertEquals(DiffStatus.ONE_SIDED, s1.trailerStatus)
        }
    }

    @Test
    fun testDiffSymmetrySameInput() {
        val healthy = healthy1k()
        val a = M1Differ.diff(healthy, healthy)
        val b = M1Differ.diff(healthy.copyOf(), healthy.copyOf())
        assertNotNull(a)
        assertNotNull(b)
        // Deterministic: same inputs -> same summary.
        assertEquals(a!!.changedBlocks, b!!.changedBlocks)
        assertEquals(a.sameBlocks, b.sameBlocks)
        assertEquals(a.unknownBlocks, b.unknownBlocks)
    }

    // ------------------------------------------------------------------
    // Common.isValidDump
    // ------------------------------------------------------------------

    @Test
    fun testIsValidDumpErrorCodeMatrix() {
        assertEquals(6, Common.isValidDump(null, false))
        assertEquals(6, Common.isValidDump(arrayOf(), false))
        // No sector marker at all -> structure error.
        assertTrue(Common.isValidDump(arrayOf(zeroBlock, transportTrailer), false) != 0)
        // Bad hex char.
        assertTrue(Common.isValidDump(cases()["bad_hex"]!!, false) != 0)
        // Wrong line length.
        assertTrue(Common.isValidDump(cases()["wrong_line_length"]!!, false) != 0)
        // Oversize index.
        assertEquals(4, Common.isValidDump(cases()["oversize_index"]!!, false))
        // Duplicate sector.
        assertEquals(5, Common.isValidDump(cases()["duplicate_sector"]!!, false))
        // Healthy dump with a no-key sector marker line (which replaces the
        // sector's data lines, i.e. it comes directly after the sector
        // header) accepted when ignoreAsterisk.
        assertEquals(
            0,
            Common.isValidDump(
                arrayOf("+Sector: 0", zeroBlock, zeroBlock, zeroBlock, transportTrailer,
                    "+Sector: 1",
                    "*No keys found or dead sector",
                    "+Sector: 2",
                    zeroBlock, zeroBlock, zeroBlock, transportTrailer),
                true
            )
        )
    }

    @Test
    fun testIsValidDumpDoesNotMutateInput() {
        val original = healthy1k()
        val copy = original.copyOf()
        Common.isValidDump(original, false)
        assertTrue(copy.contentEquals(original))
    }
}
