package de.syss.MifareClassicTool.library.analysis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipInputStream

class ZipBatchExporterTest {

    @Test
    fun export_writes_safe_unique_entries_with_exact_bytes_and_progress() {
        val output = ByteArrayOutputStream()
        val first = "第一份".toByteArray()
        val second = "second".toByteArray()
        val third = byteArrayOf(0, 1, 2, 127, -1)
        val fourth = ByteArray(257) { (it and 0xFF).toByte() }
        val entries = listOf(
            ZipExportEntry("dir/报告.txt") { first },
            ZipExportEntry("报告.txt") { second },
            ZipExportEntry("../same.TXT") { third },
            ZipExportEntry("SAME.txt") { fourth }
        )
        val progress = ArrayList<Pair<Int, Int>>()

        val outcome = ZipBatchExporter.write(output, entries, onProgress = { done, total ->
            progress += done to total
        })

        assertTrue(outcome.success)
        assertEquals(4, outcome.exported)
        assertTrue(outcome.failed.isEmpty())
        assertFalse(outcome.cancelled)
        assertEquals(output.size().toLong(), outcome.bytesWritten)
        assertEquals((1..4).map { it to 4 }, progress)

        val readBack = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                readBack[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        assertEquals(
            listOf("报告.txt", "报告_2.txt", "same.TXT", "SAME_2.txt"),
            readBack.keys.toList()
        )
        assertArrayEquals(first, readBack["报告.txt"])
        assertArrayEquals(second, readBack["报告_2.txt"])
        assertArrayEquals(third, readBack["same.TXT"])
        assertArrayEquals(fourth, readBack["SAME_2.txt"])
        readBack.keys.forEach { name ->
            assertFalse(name.contains('/'))
            assertFalse(name.contains('\\'))
            assertFalse(name.contains(".."))
        }
    }

    @Test
    fun export_sanitizes_path_traversal_and_empty_entry_names() {
        val output = ByteArrayOutputStream()
        val entries = listOf(
            ZipExportEntry("../../evil.sh") { byteArrayOf(1) },
            ZipExportEntry("..\\..\\evil2.bat") { byteArrayOf(2) },
            ZipExportEntry("") { byteArrayOf(3) }
        )
        val outcome = ZipBatchExporter.write(output, entries)
        assertTrue(outcome.success)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                names += entry.name
                assertFalse(entry.name.contains('/'))
                assertFalse(entry.name.contains('\\'))
                assertFalse(entry.name.contains(".."))
                zip.readBytes()
            }
        }
        assertEquals(listOf("evil.sh", "evil2.bat", "file"), names)
        assertEquals(3, outcome.exported)
        assertEquals(output.size().toLong(), outcome.bytesWritten)
    }

    @Test
    fun missing_or_throwing_entry_provider_is_recorded_and_other_entries_continue() {
        val output = ByteArrayOutputStream()
        val good = "still exported".toByteArray()
        val progress = ArrayList<Int>()
        val entries = listOf(
            ZipExportEntry("missing.bin") { null },
            ZipExportEntry("nested\\thrower.txt") { throw IOException("source vanished") },
            ZipExportEntry("folder/good.txt") { good },
            ZipExportEntry("also-missing") { throw IllegalStateException("locked") }
        )

        val outcome = ZipBatchExporter.write(output, entries) { done, _ -> progress += done }

        assertFalse(outcome.success)
        assertFalse(outcome.cancelled)
        assertEquals(1, outcome.exported)
        assertEquals(listOf("missing.bin", "thrower.txt", "also-missing"), outcome.failed)
        assertEquals(listOf(1, 2, 3, 4), progress)
        assertEquals(output.size().toLong(), outcome.bytesWritten)
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            val entry = zip.nextEntry
            assertNotNull(entry)
            assertEquals("good.txt", entry!!.name)
            assertArrayEquals(good, zip.readBytes())
        }
    }

    @Test
    fun cancellation_before_start_opens_nothing_and_writes_zero_bytes() {
        val output = ByteArrayOutputStream()
        var opens = 0
        var progressCalls = 0
        val outcome = ZipBatchExporter.write(
            out = output,
            entries = listOf(ZipExportEntry("a.txt") { opens++; byteArrayOf(1) }),
            isCancelled = { true },
            onProgress = { _, _ -> progressCalls++ }
        )
        assertTrue(outcome.cancelled)
        assertFalse(outcome.success)
        assertEquals(0, outcome.exported)
        assertTrue(outcome.failed.isEmpty())
        assertEquals(0L, outcome.bytesWritten)
        assertEquals(0, opens)
        assertEquals(0, progressCalls)
        assertEquals(0, output.size())
    }

    @Test
    fun cancellation_after_first_entry_stops_future_opens_and_marks_outcome_cancelled() {
        val output = ByteArrayOutputStream()
        var cancel = false
        var opens = 0
        val progress = ArrayList<Int>()
        val entries = listOf(
            ZipExportEntry("one.txt") { opens++; "one".toByteArray() },
            ZipExportEntry("two.txt") { opens++; "two".toByteArray() },
            ZipExportEntry("three.txt") { opens++; "three".toByteArray() }
        )
        val outcome = ZipBatchExporter.write(
            out = output,
            entries = entries,
            isCancelled = { cancel },
            onProgress = { done, _ ->
                progress += done
                if (done == 1) cancel = true
            }
        )
        assertTrue(outcome.cancelled)
        assertFalse(outcome.success)
        assertEquals(1, outcome.exported)
        assertEquals(1, opens)
        assertTrue(outcome.failed.isEmpty())
        assertEquals(listOf(1), progress)
        assertTrue(outcome.bytesWritten > 0L)
        assertEquals(output.size().toLong(), outcome.bytesWritten)
    }

    @Test
    fun empty_batch_produces_a_valid_empty_zip_outcome() {
        val output = ByteArrayOutputStream()
        val outcome = ZipBatchExporter.write(output, emptyList())
        assertTrue(outcome.success)
        assertEquals(0, outcome.exported)
        assertTrue(outcome.failed.isEmpty())
        assertFalse(outcome.cancelled)
        assertEquals(output.size().toLong(), outcome.bytesWritten)
        assertTrue(output.size() > 0)
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            assertEquals(null, zip.nextEntry)
        }
    }

    @Test
    fun output_stream_failure_is_never_swallowed_as_a_successful_archive() {
        // 让底层输出在写入大条目时恰好抛一次 IOException；这属于目标文件 I/O 失败，
        // 不能被当成“单个条目读取失败”后继续并报告整个 ZIP 导出成功。
        val payload = ByteArray(40_000) { i -> ((i * 131 + 17) and 0xFF).toByte() }
        val target = FlakyOutputStream(failAfter = 700)
        val entries = listOf(
            ZipExportEntry("big.bin") { payload },
            ZipExportEntry("after.txt") { "after".toByteArray() }
        )
        val result = runCatching { ZipBatchExporter.write(target, entries) }
        val outcome = result.getOrNull()
        if (outcome != null) {
            assertFalse(
                "底层输出流已失败时绝不能返回 success=true",
                outcome.success
            )
        } else {
            assertTrue(
                "应抛出 IOException 或其子类，实际为 ${result.exceptionOrNull()}",
                result.exceptionOrNull() is IOException
            )
        }
    }

    private class FlakyOutputStream(private val failAfter: Int) : OutputStream() {
        private val sink = ByteArrayOutputStream()
        private var failed = false

        override fun write(b: Int) {
            ensureCanWrite(1)
            sink.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureCanWrite(len)
            sink.write(b, off, len)
        }

        private fun ensureCanWrite(len: Int) {
            if (!failed && sink.size() + len > failAfter) {
                val allowed = (failAfter - sink.size()).coerceAtLeast(0)
                failed = true
                throw IOException("simulated transient disk failure after ${sink.size() + allowed} bytes")
            }
        }
    }
}
