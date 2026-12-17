package de.syss.MifareClassicTool.editor.diff

import de.syss.MifareClassicTool.library.analysis.LocalFileAnalyzer
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P24.2 Diff 2.0 source loader: UTF-8/BOM text and standard MFD capacities.
 * All bytes are synthetic; no device files, SAF or database are required.
 */
class DiffSourceLoaderTest {

    private inline fun <reified T : Throwable> expectThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.java.simpleName} but got ${e.javaClass.name}: ${e.message}", e)
        }
        throw AssertionError("Expected ${T::class.java.simpleName} but nothing was thrown")
    }

    private fun pattern(size: Int): ByteArray = ByteArray(size) { i -> ((i * 31 + 7) and 0xFF).toByte() }

    @Test
    fun text_loader_strips_utf8_bom_and_handles_crlf_and_trailing_blanks() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = "+Sector: 0\r\n00112233445566778899AABBCCDDEEFF\r\n+Sector: 1\r\n\r\n".toByteArray(Charsets.UTF_8)
        val bytes = bom + body

        val snapshot = DiffSourceLoader.decodeSnapshot(bytes, "DUMP_TEXT")
        assertArrayEquals(
            arrayOf("+Sector: 0", "00112233445566778899AABBCCDDEEFF", "+Sector: 1", "", ""),
            snapshot
        )

        val local = DiffSourceLoader.decodeLocalBytes(bytes, "UID: test card.dump")
        assertArrayEquals(
            arrayOf("+Sector: 0", "00112233445566778899AABBCCDDEEFF", "+Sector: 1"),
            local
        )
        assertEquals("+Sector: 0", local.first())
    }

    @Test
    fun text_loader_handles_empty_lines_and_does_not_treat_standard_length_text_as_binary() {
        val text = "A".repeat(320)
        val decoded = DiffSourceLoader.decodeLocalBytes(text.toByteArray(Charsets.UTF_8), null)
        assertArrayEquals(arrayOf(text), decoded)

        val snapshot = DiffSourceLoader.decodeSnapshot(
            "\uFEFFline-1\n+line-2\n".toByteArray(Charsets.UTF_8),
            "UNKNOWN",
            "dump-without-extension.txt"
        )
        assertArrayEquals(arrayOf("line-1", "+line-2", ""), snapshot)
    }

    @Test
    fun every_standard_mfd_capacity_matches_the_shared_binary_analyzer() {
        val expectedSectorCounts = mapOf(320 to 5, 1024 to 16, 2048 to 32, 4096 to 40)
        assertEquals(setOf(320, 1024, 2048, 4096), DiffSourceLoader.STANDARD_BINARY_SIZES)
        for ((capacity, sectors) in expectedSectorCounts) {
            val bytes = pattern(capacity)
            val expected = LocalFileAnalyzer.binaryDumpLines(bytes)
            assertNotNull("standard capacity $capacity must be accepted by analyzer", expected)
            val expectedLines = requireNotNull(expected)
            assertEquals(capacity / 16 + sectors, expectedLines.size)
            assertEquals("+Sector: 0", expectedLines.first())

            assertArrayEquals("decodeBinary $capacity", expectedLines, DiffSourceLoader.decodeBinary(bytes))
            assertArrayEquals("local .mfd $capacity", expectedLines, DiffSourceLoader.decodeLocalBytes(bytes, "card.mfd"))
            assertArrayEquals("snapshot binary $capacity", expectedLines, DiffSourceLoader.decodeSnapshot(bytes, "DUMP_BINARY"))
            assertArrayEquals(
                "unknown-format .mfd fallback $capacity",
                expectedLines,
                DiffSourceLoader.decodeSnapshot(bytes, "UNKNOWN", "CARD.MFD")
            )
        }
    }

    @Test
    fun mfd_binary_detection_still_works_when_local_display_name_has_no_extension() {
        // The synthetic pattern contains NUL/control bytes, so this is detected
        // as binary by content even without a .mfd filename. 1024 is standard.
        val bytes = pattern(1024)
        val expected = requireNotNull(LocalFileAnalyzer.binaryDumpLines(bytes))
        assertArrayEquals(expected, DiffSourceLoader.decodeLocalBytes(bytes, "content://provider/42"))
    }

    @Test
    fun unsupported_binary_capacities_fail_explicitly_in_every_entry_point() {
        for (size in listOf(0, 16, 319, 321, 512, 1023, 2047, 4095, 8192)) {
            val bytes = ByteArray(size) { 0x11 }
            val fromBinary = expectThrows<DiffSourceLoader.UnsupportedBinaryCapacityException> {
                DiffSourceLoader.decodeBinary(bytes)
            }
            assertEquals(size, fromBinary.actualBytes)
            assertTrue(fromBinary.message!!.contains(size.toString()))

            val fromLocal = expectThrows<DiffSourceLoader.UnsupportedBinaryCapacityException> {
                DiffSourceLoader.decodeLocalBytes(bytes, "broken.mfd")
            }
            assertEquals(size, fromLocal.actualBytes)

            val fromSnapshot = expectThrows<DiffSourceLoader.UnsupportedBinaryCapacityException> {
                DiffSourceLoader.decodeSnapshot(bytes, "DUMP_BINARY")
            }
            assertEquals(size, fromSnapshot.actualBytes)
        }
    }

    @Test
    fun unsupported_local_binary_with_binary_extension_is_rejected_even_without_control_bytes() {
        val bytes = ByteArray(777) { 0x41 } // looks textual, but .bin declares binary
        val error = expectThrows<DiffSourceLoader.UnsupportedBinaryCapacityException> {
            DiffSourceLoader.decodeLocalBytes(bytes, "truncated.BIN")
        }
        assertEquals(777, error.actualBytes)
    }

    @Test
    fun snapshot_format_resolution_prefers_declared_format_then_original_filename() {
        assertEquals(SnapshotFormat.DUMP_BINARY, DiffSourceLoader.resolveSnapshotFormat("dump_binary", null))
        assertEquals(SnapshotFormat.DUMP_TEXT, DiffSourceLoader.resolveSnapshotFormat("DUMP_TEXT", "wrong.mfd"))
        assertEquals(SnapshotFormat.DUMP_BINARY, DiffSourceLoader.resolveSnapshotFormat("UNKNOWN", "dump.MFD"))
        assertEquals(SnapshotFormat.DUMP_TEXT, DiffSourceLoader.resolveSnapshotFormat(null, "notes.txt"))
        assertEquals(SnapshotFormat.UNKNOWN, DiffSourceLoader.resolveSnapshotFormat("not-a-format", "file.xyz"))
    }
}
