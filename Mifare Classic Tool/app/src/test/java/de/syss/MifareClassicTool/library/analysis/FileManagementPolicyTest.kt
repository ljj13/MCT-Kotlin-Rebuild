package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.library.analysis.AnalysisTestFixtures.UID_LABEL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class FileManagementPolicyTest {

    @Test
    fun file_name_policy_accepts_normal_names_and_rejects_unsafe_ones() {
        val valid = listOf("dump.txt", ".hidden", "资料_01.mfd", "a".repeat(120), "😀".repeat(120))
        valid.forEach { assertNull("应接受: $it，实际原因: ${FileNamePolicy.validate(it)}", FileNamePolicy.validate(it)) }

        val invalid = listOf(
            "", "   ", ".", "..", "a".repeat(121), "😀".repeat(121),
            " lead.txt", "trail.txt ", "name.", "name ", "a/b.txt", "a\\b.txt",
            "bad\u0001.txt", "bad\n.txt", "bad\u007f.txt"
        )
        invalid.forEach { assertTrue("应拒绝: ${it.replace("\n", "\\n")}", FileNamePolicy.validate(it) != null) }
    }

    @Test
    fun sanitize_strips_directories_controls_and_keeps_astral_result_valid() {
        assertEquals("passwd", FileNamePolicy.sanitize("../../etc/passwd", "fallback"))
        assertEquals("boot.ini", FileNamePolicy.sanitize("..\\..\\boot.ini", "fallback"))
        assertEquals("a_b_c.txt", FileNamePolicy.sanitize("a\u0001b\u007fc.txt", "fallback"))
        assertEquals("fallback", FileNamePolicy.sanitize(" ... ", "fallback"))

        val longEmoji = "😀".repeat(130)
        val sanitized = FileNamePolicy.sanitize(longEmoji, "fallback")
        assertEquals(FileNamePolicy.MAX_NAME_LENGTH, sanitized.codePointCount(0, sanitized.length))
        assertNull("截断后的名称必须仍能通过校验", FileNamePolicy.validate(sanitized))
    }

    @Test
    fun unique_name_is_case_insensitive_and_respects_length_limit_for_long_extensions() {
        assertEquals("dump_2.txt", FileNamePolicy.uniqueName("dump.txt", setOf("DUMP.TXT")))
        assertEquals(
            "dump_3.txt",
            FileNamePolicy.uniqueName("dump.txt", setOf("DUMP.TXT", "dump_2.TXT"))
        )
        assertEquals("notes_2", FileNamePolicy.uniqueName("notes", setOf("NOTES")))

        val longExt = "a." + "x".repeat(200)
        val existing = setOf("a." + "x".repeat(118))
        val unique = FileNamePolicy.uniqueName(longExt, existing)
        assertNull("去重后的名称不得超过上限: $unique", FileNamePolicy.validate(unique))
        assertTrue(unique.codePointCount(0, unique.length) <= FileNamePolicy.MAX_NAME_LENGTH)
        assertEquals(FileNamePolicy.MAX_NAME_LENGTH, unique.length)
        assertTrue(unique.endsWith("_2." + "x".repeat(116)))
    }

    @Test
    fun archive_entry_name_never_contains_directory_components() {
        assertEquals("passwd", FileNamePolicy.archiveEntryName("../../etc/passwd"))
        assertEquals("boot.ini", FileNamePolicy.archiveEntryName("..\\..\\boot.ini"))
        assertEquals("file", FileNamePolicy.archiveEntryName(""))
        val longExt = "a." + "x".repeat(300)
        assertTrue(FileNamePolicy.archiveEntryName(longExt).length <= 120)
    }

    @Test
    fun batch_rename_plan_builds_expected_names_with_padding_and_start_index() {
        val plan = BatchRenamePlanner.plan(
            items = listOf(
                RenameItem("c1", "alpha.dump"),
                RenameItem("c2", "beta.txt"),
                RenameItem("c3", "noext")
            ),
            pattern = "{name}_{n}{ext}",
            startIndex = 7,
            padding = 3
        )
        assertTrue(plan.errors.toString(), plan.canApply)
        assertEquals(
            listOf("alpha_007.dump", "beta_008.txt", "noext_009"),
            plan.updates.map { it.second }
        )
        assertEquals(listOf("c1", "c2", "c3"), plan.updates.map { it.first })
    }

    @Test
    fun batch_rename_does_not_reinterpret_placeholders_inside_original_names() {
        val plan = BatchRenamePlanner.plan(
            items = listOf(RenameItem("c1", "{n}.dump"), RenameItem("c2", "a{ext}b.txt")),
            pattern = "{name}-{n}{ext}",
            startIndex = 2
        )
        assertTrue(plan.errors.toString(), plan.canApply)
        assertEquals(
            listOf("{n}-2.dump", "a{ext}b-3.txt"),
            plan.updates.map { it.second }
        )
    }

    @Test
    fun batch_rename_reports_reserved_and_duplicate_conflicts_without_claiming_can_apply() {
        val reserved = BatchRenamePlanner.plan(
            items = listOf(RenameItem("c1", "a.dump"), RenameItem("c2", "b.dump")),
            pattern = "same{ext}",
            reservedNames = listOf("SAME.DUMP")
        )
        assertFalse(reserved.canApply)
        assertTrue(reserved.errors.size >= 2)
        assertTrue(reserved.errors.any { it.contains("SAME.DUMP") || it.contains("same.dump", ignoreCase = true) })

        val duplicated = BatchRenamePlanner.plan(
            items = listOf(RenameItem("c1", "a.dump"), RenameItem("c2", "b.dump")),
            pattern = "dup{ext}"
        )
        assertFalse(duplicated.canApply)
        assertTrue(duplicated.errors.any { it.contains("dup.dump", ignoreCase = true) })
    }

    @Test
    fun batch_rename_validates_pattern_parameters_and_resulting_names() {
        val item = listOf(RenameItem("c1", "a.dump"))
        assertFalse(BatchRenamePlanner.plan(emptyList(), "{name}{ext}").canApply)
        assertFalse(BatchRenamePlanner.plan(item, "   ").canApply)
        assertFalse(BatchRenamePlanner.plan(item, "x".repeat(101)).canApply)
        assertFalse(BatchRenamePlanner.plan(item, "{name}", startIndex = -1).canApply)
        assertFalse(BatchRenamePlanner.plan(item, "{name}", padding = 0).canApply)
        assertFalse(BatchRenamePlanner.plan(item, "{name}", padding = 7).canApply)
        assertFalse(BatchRenamePlanner.plan(listOf(RenameItem("c1", ".")), "{name}{ext}").canApply)
    }

    @Test
    fun duplicate_detector_groups_case_insensitively_without_deleting_or_mutating_occurrences() {
        val occurrences = listOf(
            HashOccurrence("s3", "c3", "ABCDEF".repeat(10) + UID_LABEL),
            HashOccurrence("s1", "c1", ("abcdef".repeat(10) + UID_LABEL).uppercase(Locale.ROOT)),
            HashOccurrence("s2", "c2", "abcdef".repeat(10) + UID_LABEL),
            HashOccurrence("s4", "c4", "unique-hash"),
            HashOccurrence("s5", "c5", "   ")
        )
        val original = occurrences.toList()
        val groups = DuplicateDetector.detect(occurrences)
        assertEquals(1, groups.size)
        assertEquals(("abcdef".repeat(10) + UID_LABEL).lowercase(Locale.ROOT), groups.single().sha256)
        assertEquals(listOf("s1", "s2", "s3"), groups.single().occurrences.map { it.snapshotId })
        assertEquals(3, groups.single().occurrences.size)
        assertEquals(original, occurrences)
        assertTrue(groups.single().occurrences.all { it.cardId in setOf("c1", "c2", "c3") })
    }

    @Test
    fun duplicate_detector_omits_singletons_and_orders_larger_groups_first() {
        val groups = DuplicateDetector.detect(
            listOf(
                HashOccurrence("a1", "c1", "aa"),
                HashOccurrence("a2", "c2", "AA"),
                HashOccurrence("b1", "c1", "bb"),
                HashOccurrence("b2", "c2", "BB"),
                HashOccurrence("b3", "c3", "bB"),
                HashOccurrence("single", "c4", "cc")
            )
        )
        assertEquals(listOf("bb", "aa"), groups.map { it.sha256 })
        assertEquals(listOf(3, 2), groups.map { it.occurrences.size })
    }

    @Test
    fun file_integrity_evaluator_uses_only_hash_and_existence_evidence() {
        val expected = "abcdef".repeat(10) + UID_LABEL
        val ok = FileIntegrityEvaluator.evaluate("s1", "c1", expected, expected.uppercase(Locale.ROOT))
        assertEquals(IntegrityStatus.OK, ok.status)
        assertFalse(ok.isIssue)

        val missing = FileIntegrityEvaluator.evaluate("s2", "c2", expected, null)
        assertEquals(IntegrityStatus.MISSING, missing.status)
        assertTrue(missing.isIssue)

        val unreadable = FileIntegrityEvaluator.evaluate("s3", "c3", expected, null, readFailed = true)
        assertEquals(IntegrityStatus.UNREADABLE, unreadable.status)
        assertTrue(unreadable.isIssue)

        val mismatch = FileIntegrityEvaluator.evaluate("s4", "c4", expected, expected.reversed())
        assertEquals(IntegrityStatus.HASH_MISMATCH, mismatch.status)
        assertTrue(mismatch.isIssue)

        val unknownBaseline = FileIntegrityEvaluator.evaluate("s5", "c5", "  ", expected)
        assertEquals(IntegrityStatus.UNREADABLE, unknownBaseline.status)
    }

    @Test
    fun tag_and_notes_batch_planners_are_pure_and_follow_modes() {
        val current = linkedSetOf("已有", "Remove")
        assertEquals(
            setOf("已有", "Remove", "New"),
            TagBatchPlanner.apply(current, setOf("New"), TagBatchMode.ADD)
        )
        assertEquals(setOf("已有", "Remove"), current)
        assertEquals(
            setOf("已有"),
            TagBatchPlanner.apply(setOf("已有", "Remove"), setOf("Remove"), TagBatchMode.REMOVE)
        )
        assertEquals(
            setOf("A", "B"),
            TagBatchPlanner.apply(setOf("old"), setOf("A", "B"), TagBatchMode.REPLACE)
        )

        assertEquals("", NotesBatchPlanner.apply("旧备注", "", NotesBatchMode.CLEAR))
        assertEquals("旧备注\n新备注", NotesBatchPlanner.apply("旧备注", "  新备注  ", NotesBatchMode.APPEND))
        assertEquals("新备注", NotesBatchPlanner.apply("旧备注", "  新备注  ", NotesBatchMode.REPLACE))
        assertEquals("旧备注", NotesBatchPlanner.apply("旧备注", "   ", NotesBatchMode.APPEND))
        assertEquals("新备注", NotesBatchPlanner.apply("   ", "新备注", NotesBatchMode.APPEND))
    }
}
