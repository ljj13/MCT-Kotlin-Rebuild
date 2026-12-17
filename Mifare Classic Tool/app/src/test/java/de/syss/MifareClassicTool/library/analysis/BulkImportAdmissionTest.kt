package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.library.files.Hashing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class BulkImportAdmissionTest {

    @Test
    fun valid_mct_dump_is_ready_only_as_a_confirmation_candidate() {
        val bytes = AnalysisTestFixtures.valid1kBytes()
        val review = BulkImportAdmission.review(
            displayName = "../../cards/good.dump",
            sizeBytes = bytes.size.toLong(),
            bytes = bytes,
            existingHashToCardNames = emptyMap()
        )
        assertEquals("good.dump", review.displayName)
        assertEquals(bytes.size.toLong(), review.sizeBytes)
        assertEquals(ImportAdmission.READY, review.admission)
        assertTrue(review.canSave)
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT.label, review.formatLabel)
        assertEquals(Hashing.sha256(bytes).lowercase(Locale.ROOT), review.sha256)
        assertTrue(review.message.contains("等待用户确认保存"))
        assertTrue(review.duplicateOfCardNames.isEmpty())
    }

    @Test
    fun format_with_warnings_can_be_admitted_but_message_keeps_the_warning() {
        val bytes = AnalysisTestFixtures.unread1kBytes()
        val analysis = LocalFileAnalyzer.analyze("partial.dump", bytes)
        assertEquals(FormatCheckStatus.WARNINGS, analysis.formatCheck.status)

        val review = BulkImportAdmission.review("partial.dump", bytes.size.toLong(), bytes, emptyMap())

        assertEquals(ImportAdmission.READY, review.admission)
        assertTrue(review.canSave)
        assertTrue(review.message.contains("存在提示"))
        assertTrue(review.message.contains(analysis.formatCheck.message))
        assertEquals(analysis.contentSha256, review.sha256)
    }

    @Test
    fun duplicate_detection_normalizes_existing_map_keys_and_never_auto_deletes() {
        val bytes = AnalysisTestFixtures.valid1kBytes()
        val sha = Hashing.sha256(bytes)
        val existing = linkedMapOf(
            sha.uppercase(Locale.ROOT) to listOf("已有资料 A", "已有资料 B", "已有资料 A")
        )
        val snapshot = existing.toMap()

        val review = BulkImportAdmission.review("copy.dump", bytes.size.toLong(), bytes, existing)

        assertEquals(ImportAdmission.DUPLICATE, review.admission)
        assertFalse(review.canSave)
        assertEquals(listOf("已有资料 A", "已有资料 B"), review.duplicateOfCardNames)
        assertTrue(review.message.contains("默认跳过"))
        assertTrue(review.message.contains("不会自动删除或覆盖"))
        assertEquals(sha.lowercase(Locale.ROOT), review.sha256)
        assertEquals(snapshot, existing)
        assertTrue(review.duplicateOfCardNames.containsAll(listOf("已有资料 A", "已有资料 B")))
    }

    @Test
    fun duplicates_are_also_detected_across_candidates_in_the_same_review_batch() {
        val bytes = AnalysisTestFixtures.valid1kBytes()
        val hashToNames = LinkedHashMap<String, MutableList<String>>()
        val first = BulkImportAdmission.review("first.dump", bytes.size.toLong(), bytes, hashToNames)
        assertEquals(ImportAdmission.READY, first.admission)
        // review() 只读，不修改传入映射。
        assertTrue(hashToNames.isEmpty())
        hashToNames.getOrPut(first.sha256!!.lowercase(Locale.ROOT)) { ArrayList() }.add(first.displayName)

        val second = BulkImportAdmission.review("second.dump", bytes.size.toLong(), bytes, hashToNames)

        assertEquals(ImportAdmission.DUPLICATE, second.admission)
        assertFalse(second.canSave)
        assertEquals(listOf("first.dump"), second.duplicateOfCardNames)
        assertEquals(listOf("first.dump"), hashToNames[first.sha256!!.lowercase(Locale.ROOT)])
    }

    @Test
    fun declared_or_actual_size_over_limit_is_too_large_not_unreadable() {
        val declared = BulkImportAdmission.review(
            displayName = "huge.dump",
            sizeBytes = 2049,
            bytes = null,
            existingHashToCardNames = emptyMap(),
            maxBytes = 2048
        )
        assertEquals(ImportAdmission.TOO_LARGE, declared.admission)
        assertFalse(declared.canSave)
        assertEquals("未载入", declared.formatLabel)
        assertNull(declared.sha256)
        assertEquals(2049L, declared.sizeBytes)

        val actual = BulkImportAdmission.review(
            displayName = "actual.bin",
            sizeBytes = 10,
            bytes = ByteArray(2049),
            existingHashToCardNames = emptyMap(),
            maxBytes = 2048
        )
        assertEquals(ImportAdmission.TOO_LARGE, actual.admission)
        assertFalse(actual.canSave)
        assertNull(actual.sha256)
        assertEquals("未载入", actual.formatLabel)

        assertEquals(8 * 1024 * 1024, BulkImportAdmission.MAX_FILE_BYTES)
        assertEquals(LocalFileAnalyzer.MAX_IN_MEMORY_BYTES, BulkImportAdmission.MAX_FILE_BYTES)
    }

    @Test
    fun read_error_or_missing_payload_is_unreadable_and_keeps_the_reason() {
        val failed = BulkImportAdmission.review(
            displayName = "..\\private\\secret.dump",
            sizeBytes = 500,
            bytes = null,
            existingHashToCardNames = emptyMap(),
            readError = "权限不足"
        )
        assertEquals("secret.dump", failed.displayName)
        assertEquals(ImportAdmission.UNREADABLE, failed.admission)
        assertFalse(failed.canSave)
        assertNull(failed.sha256)
        assertEquals("未读取", failed.formatLabel)
        assertTrue(failed.message.contains("权限不足"))

        val missing = BulkImportAdmission.review("empty.dump", 0, null, emptyMap())
        assertEquals(ImportAdmission.UNREADABLE, missing.admission)
        assertTrue(missing.message.contains("没有返回内容"))
        assertTrue(missing.duplicateOfCardNames.isEmpty())
    }

    @Test
    fun empty_or_malformed_dump_is_invalid_and_cannot_be_saved() {
        val empty = BulkImportAdmission.review("empty.dump", 0, ByteArray(0), emptyMap())
        assertEquals(ImportAdmission.INVALID, empty.admission)
        assertFalse(empty.canSave)
        assertNull(empty.sha256)
        assertTrue(empty.message.contains("文件为空"))

        val garbage = "this is not a MCT dump".toByteArray()
        val invalid = BulkImportAdmission.review("garbage.txt", garbage.size.toLong(), garbage, emptyMap())
        assertEquals(ImportAdmission.INVALID, invalid.admission)
        assertFalse(invalid.canSave)
        assertEquals(LocalFileFormat.MCT_DUMP_TEXT.label, invalid.formatLabel)
        assertNotNull(invalid.sha256)
        assertFalse(invalid.message.contains("格式校验通过"))
    }

    @Test
    fun unknown_and_unverified_binary_formats_are_admitted_as_unverified_candidates() {
        val unknownBytes = "plain notes, not a dump".toByteArray()
        val unknown = BulkImportAdmission.review("notes.md", unknownBytes.size.toLong(), unknownBytes, emptyMap())
        assertEquals(LocalFileFormat.UNKNOWN.label, unknown.formatLabel)
        assertEquals(ImportAdmission.READY, unknown.admission)
        assertTrue(unknown.canSave)
        assertTrue(unknown.message.contains("格式校验通过"))
        assertEquals(Hashing.sha256(unknownBytes), unknown.sha256)

        val image = ByteArray(1024)
        val binary = BulkImportAdmission.review("card.mfd", image.size.toLong(), image, emptyMap())
        assertEquals(LocalFileFormat.MFD_BINARY.label, binary.formatLabel)
        assertEquals(ImportAdmission.READY, binary.admission)
        assertTrue(binary.canSave)
    }
}
