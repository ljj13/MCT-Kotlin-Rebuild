package de.syss.MifareClassicTool.editor

import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.draft.EditorDraft
import de.syss.MifareClassicTool.editor.draft.EditorDraftStore
import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.Hashing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EditorDraftStoreTest {

    private lateinit var dir: File
    private lateinit var store: EditorDraftStore

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("mct-editor-draft-test").toFile()
        store = EditorDraftStore(dir)
    }

    @After
    fun tearDown() {
        AtomicFileStore.resetRenameForTest()
        dir.deleteRecursively()
    }

    @Test
    fun saveAndLoad_roundTripsDraftMetadataAndLines() {
        val draft = draft(id = "draft-a", updatedAt = 1_000L, selection = EditorSelection(2, 7))

        assertTrue(store.save(draft))
        assertEquals(draft, store.load("draft-a"))
        val meta = store.list().single()
        assertEquals("draft-a", meta.id)
        assertEquals(draft.lines.size, meta.blockCount)
        assertEquals(draft.dirty, meta.dirty)
        assertEquals(draft.readOnly, meta.readOnly)
    }

    @Test
    fun interruptedAtomicReplace_returnsFalseAndKeepsLastGoodDraft() {
        val original = draft(id = "draft-a", updatedAt = 1_000L)
        assertTrue(store.save(original))

        AtomicFileStore.renameForTest = { _, _ -> false }
        val updated = draft(id = "draft-a", updatedAt = 2_000L).copy(lines = listOf("new-content"))

        assertFalse(store.save(updated))
        assertEquals("上一次成功落盘的草稿必须保持完整", original, store.load("draft-a"))
        assertFalse("失败写入不得遗留临时文件", dir.listFiles().orEmpty().any { it.name.startsWith(".tmp-") })
    }

    @Test
    fun corruptDraftIsSkippedWithoutAffectingValidDrafts() {
        assertTrue(store.save(draft(id = "valid", updatedAt = 2_000L)))
        File(dir, "broken.json").writeText("{not-json", Charsets.UTF_8)

        assertEquals(listOf("valid"), store.list().map { it.id })
        assertNull(store.load("broken"))
    }

    @Test
    fun cleanupRemovesOnlyExpiredDrafts() {
        val now = System.currentTimeMillis()
        val old = draft(id = "old", updatedAt = now - 15L * 24 * 60 * 60 * 1000)
        val fresh = draft(id = "fresh", updatedAt = now)
        assertTrue(store.save(old))
        assertTrue(store.save(fresh))

        assertEquals(1, store.cleanup(maxAgeDays = 14))
        assertNull(store.load("old"))
        assertEquals(fresh, store.load("fresh"))
    }

    @Test
    fun sourceChangedDetectsExternalModificationAndMissingFile() {
        val source = File(dir, "source.dump").apply { writeText("original", Charsets.UTF_8) }
        val stored = draft(id = "draft-a", updatedAt = 1_000L).copy(
            sourcePath = source.absolutePath,
            sourceSha256 = Hashing.sha256(source)
        )
        assertFalse(store.sourceChanged(stored))

        source.writeText("externally-modified", Charsets.UTF_8)
        assertTrue(store.sourceChanged(stored))
        assertTrue(source.delete())
        assertTrue(store.sourceChanged(stored))
    }

    private fun draft(
        id: String,
        updatedAt: Long,
        selection: EditorSelection? = null
    ) = EditorDraft(
        id = id,
        title = "Synthetic draft",
        sourcePath = null,
        sourceSha256 = null,
        updatedAt = updatedAt,
        readOnly = false,
        selection = selection,
        lines = listOf("00" + "00".repeat(15), "01" + "00".repeat(15)),
        dirty = true
    )
}
