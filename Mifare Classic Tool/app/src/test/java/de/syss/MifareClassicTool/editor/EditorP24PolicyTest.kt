package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorIssue
import de.syss.MifareClassicTool.editor.domain.EditorLibrarySaveOutcome
import de.syss.MifareClassicTool.editor.domain.EditorOpenPolicy
import de.syss.MifareClassicTool.editor.domain.EditorSavePolicy
import de.syss.MifareClassicTool.editor.domain.EditorSession
import de.syss.MifareClassicTool.editor.domain.EditorSourceKind
import de.syss.MifareClassicTool.editor.domain.EditorSourceWriteCheck
import de.syss.MifareClassicTool.editor.domain.EditorValidationResult
import de.syss.MifareClassicTool.editor.draft.EditorDraft
import de.syss.MifareClassicTool.editor.draft.EditorDraftStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** P24.1/P24.4：快照归属、只读锁、保存门禁、来源记录与旧草稿兼容的纯 JVM 测试。 */
class EditorP24PolicyTest {

    private val line = "00" + "00".repeat(15)

    @Test
    fun snapshotAccess_currentOwnedSnapshot_isEditable() {
        val decision = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-current",
            snapshotCardId = "card-1",
            currentSnapshotId = "snap-current"
        )

        assertTrue(decision.allowed)
        assertTrue(decision.isCurrent)
        assertFalse(decision.readOnly)
        assertFalse(decision.librarySnapshotLocked)
    }

    @Test
    fun snapshotAccess_historicalSnapshot_isAllowedButLockedReadOnly() {
        val decision = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-old",
            snapshotCardId = "card-1",
            currentSnapshotId = "snap-current"
        )

        assertTrue(decision.allowed)
        assertFalse(decision.isCurrent)
        assertTrue(decision.readOnly)
        assertTrue(decision.librarySnapshotLocked)
    }

    @Test
    fun snapshotAccess_foreignOrMissingCard_isDeniedAndLocked() {
        val foreign = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-9",
            snapshotCardId = "card-2",
            currentSnapshotId = "snap-9"
        )
        assertFalse(foreign.allowed)
        assertFalse(foreign.isCurrent)
        assertTrue(foreign.readOnly)
        assertTrue(foreign.librarySnapshotLocked)

        val missingCard = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-1",
            snapshotCardId = "card-1",
            currentSnapshotId = "snap-1",
            cardExists = false
        )
        assertFalse(missingCard.allowed)
        assertTrue(missingCard.librarySnapshotLocked)

        val missingSnapshot = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-1",
            snapshotCardId = null,
            currentSnapshotId = "snap-1"
        )
        assertFalse(missingSnapshot.allowed)
    }

    @Test
    fun snapshotAccess_explicitReadOnlyStartsReadOnly_explicitLockedCannotUnlock() {
        val explicitReadOnly = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-current",
            snapshotCardId = "card-1",
            currentSnapshotId = "snap-current",
            explicitReadOnly = true
        )
        assertTrue(explicitReadOnly.allowed)
        assertTrue(explicitReadOnly.isCurrent)
        assertTrue(explicitReadOnly.readOnly)
        assertFalse(explicitReadOnly.librarySnapshotLocked)

        val explicitLocked = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = "card-1",
            requestedSnapshotId = "snap-current",
            snapshotCardId = "card-1",
            currentSnapshotId = "snap-current",
            explicitLocked = true
        )
        assertTrue(explicitLocked.allowed)
        assertTrue(explicitLocked.readOnly)
        assertTrue(explicitLocked.librarySnapshotLocked)

        // 当前快照的“仅只读打开”不是安全锁：用户显式切换后仍可恢复编辑。
        val readOnlySession = EditorSession(DumpDocumentCodec.parse(arrayOf(line)), readOnly = true)
        assertTrue(readOnlySession.setReadOnly(false))
        assertFalse(readOnlySession.readOnly)
    }

    @Test
    fun effectiveReadOnly_isOrOfRequestAndLock() {
        assertFalse(EditorOpenPolicy.effectiveReadOnly(false, false))
        assertTrue(EditorOpenPolicy.effectiveReadOnly(true, false))
        assertTrue(EditorOpenPolicy.effectiveReadOnly(false, true))
        assertTrue(EditorOpenPolicy.effectiveReadOnly(true, true))
    }

    @Test
    fun lockedSession_cannotBeUnlocked_bySetterOrApi() {
        val document = DumpDocumentCodec.parse(arrayOf(line))
        val locked = EditorSession(document, readOnly = true, librarySnapshotLocked = true)

        assertFalse(locked.setReadOnly(false))
        assertTrue(locked.readOnly)
        locked.readOnly = false
        assertTrue(locked.readOnly)

        val editable = EditorSession(document)
        assertTrue(editable.setReadOnly(true))
        assertTrue(editable.readOnly)
        assertTrue(editable.setReadOnly(false))
        assertFalse(editable.readOnly)
    }

    @Test
    fun validationGate_blocksOnlyOnBlockingIssues() {
        val blocking = EditorIssue(EditorIssue.Severity.BLOCKING, "坏 trailer")
        val warning = EditorIssue(EditorIssue.Severity.WARNING, "可疑 trailer")
        val blocked = EditorSavePolicy.checkValidation(EditorValidationResult(listOf(blocking, warning)))
        assertFalse(blocked.allowed)
        assertEquals(listOf(blocking), blocked.blockingIssues)
        assertEquals(listOf(warning), blocked.warningIssues)

        val warningOnly = EditorSavePolicy.checkValidation(EditorValidationResult(listOf(warning)))
        assertTrue(warningOnly.allowed)
        assertEquals(listOf(warning), warningOnly.warningIssues)

        assertTrue(EditorSavePolicy.checkValidation(EditorValidationResult.OK).allowed)
    }

    @Test
    fun sourceWriteCheck_blocksExternalEditOrMissingFile() {
        assertTrue(EditorSavePolicy.checkSourceWrite("aaa", "aaa") is EditorSourceWriteCheck.Allowed)
        assertTrue(EditorSavePolicy.checkSourceWrite(null, null) is EditorSourceWriteCheck.Allowed)

        val changed = EditorSavePolicy.checkSourceWrite("aaa", "bbb")
        assertTrue(changed is EditorSourceWriteCheck.Conflict)
        assertEquals("aaa", (changed as EditorSourceWriteCheck.Conflict).expectedSha256)
        assertEquals("bbb", changed.actualSha256)

        assertTrue(EditorSavePolicy.checkSourceWrite("aaa", null) is EditorSourceWriteCheck.Conflict)
        assertTrue(
            EditorSavePolicy.checkSourceWrite("aaa", "aaa", alreadyConflicted = true)
                is EditorSourceWriteCheck.Conflict
        )
    }

    @Test
    fun librarySaveDecisions_createdUnlocks_duplicateClearsDraftWithoutUnlock_failedKeepsDraft() {
        val created = EditorSavePolicy.decideLibrarySave(
            EditorLibrarySaveOutcome.CREATED,
            createdSnapshotId = "snap-new"
        )
        assertTrue(created.markSaved)
        assertTrue(created.clearDraft)
        assertEquals("snap-new", created.newLibrarySnapshotId)
        assertTrue(created.unlockLibrarySnapshot)
        assertNull(created.existingSnapshotId)

        val duplicate = EditorSavePolicy.decideLibrarySave(
            EditorLibrarySaveOutcome.DUPLICATE,
            existingSnapshotId = "snap-existing"
        )
        assertTrue(duplicate.markSaved)
        assertTrue(duplicate.clearDraft)
        assertNull(duplicate.newLibrarySnapshotId)
        assertFalse(duplicate.unlockLibrarySnapshot)
        assertEquals("snap-existing", duplicate.existingSnapshotId)

        val failed = EditorSavePolicy.decideLibrarySave(EditorLibrarySaveOutcome.FAILED)
        assertFalse(failed.markSaved)
        assertFalse(failed.clearDraft)
        assertNull(failed.newLibrarySnapshotId)
        assertFalse(failed.unlockLibrarySnapshot)
    }

    @Test
    fun draftStore_roundTripsOptionalSourceFields() {
        val root = Files.createTempDirectory("mct-p24-draft-test").toFile()
        try {
            val store = EditorDraftStore(root)
            val draft = EditorDraft(
                id = "source-draft",
                title = "Synthetic snapshot draft",
                sourcePath = null,
                sourceSha256 = null,
                updatedAt = 2_000L,
                readOnly = false,
                selection = null,
                lines = listOf(line),
                dirty = true,
                cardId = "card-1",
                snapshotId = "snap-2",
                sourceKind = EditorSourceKind.SNAPSHOT,
                librarySnapshotLocked = false
            )

            assertTrue(store.save(draft))
            assertEquals(draft, store.load("source-draft"))
            val meta = store.list().single()
            assertEquals("card-1", meta.cardId)
            assertEquals("snap-2", meta.snapshotId)
            assertEquals(EditorSourceKind.SNAPSHOT, meta.sourceKind)
            assertFalse(meta.librarySnapshotLocked)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun draftStore_readsLegacyJsonWithoutSourceFields() {
        val root = Files.createTempDirectory("mct-p24-legacy-draft-test").toFile()
        try {
            val store = EditorDraftStore(root)
            val legacy = JSONObject().apply {
                put("version", 1)
                put("id", "legacy")
                put("title", "Legacy draft")
                put("updatedAt", 1_000L)
                put("readOnly", true)
                put("dirty", true)
                put("lines", JSONArray(listOf(line)))
            }
            File(root, "legacy.json").writeText(legacy.toString(), Charsets.UTF_8)

            val loaded = store.load("legacy")
            assertTrue(loaded != null)
            loaded!!.let {
                assertEquals("legacy", it.id)
                assertTrue(it.readOnly)
                assertTrue(it.dirty)
                assertNull(it.sourcePath)
                assertFalse(it.librarySnapshotLocked)
                assertNull(it.cardId)
                assertNull(it.snapshotId)
                assertNull(it.sourceKind)
            }
            val meta = store.list().single()
            assertEquals("legacy", meta.id)
            assertNull(meta.cardId)
            assertNull(meta.snapshotId)
            assertNull(meta.sourceKind)
            assertFalse(meta.librarySnapshotLocked)
            assertTrue(meta.readOnly)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun restoredDraft_staysDirtyUntilSaved() {
        val document = DumpDocumentCodec.parse(arrayOf(line))
        val session = EditorSession(document)
        assertFalse(session.isDirty)

        session.markRestoredDraftDirty()
        assertTrue(session.isDirty)

        session.markSaved()
        assertFalse(session.isDirty)
    }
}
