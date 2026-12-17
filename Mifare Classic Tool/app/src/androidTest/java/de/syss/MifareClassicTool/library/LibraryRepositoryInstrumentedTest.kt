package de.syss.MifareClassicTool.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import de.syss.MifareClassicTool.library.data.LibraryDatabase
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import de.syss.MifareClassicTool.library.analysis.TagBatchMode
import de.syss.MifareClassicTool.library.files.LibraryPaths
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 资料库端到端（instrumentation）测试：全部使用合成的 dump 文本与临时目录。
 */
@RunWith(AndroidJUnit4::class)
@SmallTest
class LibraryRepositoryInstrumentedTest {

    private lateinit var db: LibraryDatabase
    private lateinit var repo: LibraryRepository
    private lateinit var context: Context

    private val sampleDump = buildString {
        appendLine("+Sector: 0")
        appendLine("000102030405060708090A0B0C0D0E0F")
        appendLine("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF")
        appendLine("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF")
        appendLine("FFFFFFFFFFFFFF078069FFFFFFFFFFFF")
        appendLine("+Sector: 1")
        appendLine("11111111111111111111111111111111")
        appendLine("22222222222222222222222222222222")
        appendLine("33333333333333333333333333333333")
        appendLine("FFFFFFFFFFFFFF078069FFFFFFFFFFFF")
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LibraryRepository(context, db)
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "library").deleteRecursively()
    }

    @Test
    fun snapshotIsImmutable_whenNewVersionAdded() = runBlocking {
        val card = repo.createCard(name = "合成测试卡", notes = "instrumentation")
        val first = repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.LIBRARY_CREATE, "初始版本")
        assertTrue(first is SnapshotWriteResult.Created)
        val firstSnapshot = (first as SnapshotWriteResult.Created).snapshot

        val firstFile = LibraryPaths.resolveInside(context, firstSnapshot.relativePath)
        assertNotNull(firstFile)
        val firstContent = firstFile!!.readText()

        val second = repo.addSnapshotFromText(
            card.id,
            sampleDump + "\n+Sector: 2\n",
            SnapshotSource.SAVE_VERSION,
            "第二版本"
        )
        assertTrue(second is SnapshotWriteResult.Created)

        assertEquals(firstContent, firstFile.readText())
        assertEquals(2, repo.snapshotsOf(card.id).size)
    }

    @Test
    fun identicalContent_isDetectedAsDuplicate() = runBlocking {
        val card = repo.createCard(name = "重复内容卡")
        repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.LIBRARY_CREATE, "初始")
        val again = repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.MANUAL_SNAPSHOT, "重复")
        assertTrue(again is SnapshotWriteResult.Duplicate)
        assertEquals(1, repo.snapshotsOf(card.id).size)
    }

    @Test
    fun recycleBin_restoreAndPurge_works() = runBlocking {
        val card = repo.createCard(name = "回收站卡")
        val created = repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.LIBRARY_CREATE, "初始")
        val snapshot = (created as SnapshotWriteResult.Created).snapshot
        val path = LibraryPaths.resolveInside(context, snapshot.relativePath)!!
        assertEquals(1, repo.observeItems().first().size)

        repo.moveToTrash(card.id)
        assertEquals(0, repo.observeItems().first().size)
        assertEquals(1, repo.observeTrash().first().size)
        assertTrue(path.exists())

        repo.restoreFromTrash(card.id)
        assertEquals(1, repo.observeItems().first().size)

        repo.moveToTrash(card.id)
        repo.purgeCard(card.id)
        assertEquals(0, repo.observeTrash().first().size)
        assertFalse(path.exists())
    }

    @Test
    fun missingSnapshotFile_isReported() = runBlocking {
        val card = repo.createCard(name = "缺失文件卡")
        val created = repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.LIBRARY_CREATE, "初始")
        val snapshot = (created as SnapshotWriteResult.Created).snapshot
        LibraryPaths.resolveInside(context, snapshot.relativePath)!!.delete()

        assertTrue(repo.findMissingFiles().any { it.id == snapshot.id })
    }

    @Test
    fun legacyScan_doesNotModifySourceFiles() = runBlocking {
        val legacyDir = LibraryPaths.legacyDumpDir()
        legacyDir.mkdirs()
        val legacyFile = File(legacyDir, "legacy-test-${System.currentTimeMillis()}.dump")
        legacyFile.writeText(sampleDump)
        val before = legacyFile.readText()

        val scanned = repo.scanLegacyDumps()
        assertTrue(scanned.any { it.name == legacyFile.name })

        repo.importLegacyDumps(scanned.filter { it.name == legacyFile.name })
        assertEquals(before, legacyFile.readText())
    }

    @Test
    fun tagRemove_doesNotCreateUnknownTag_andExistingTagIsRemoved() = runBlocking {
        val card = repo.createCard(name = "标签测试卡")
        val beforeTags = repo.observeTags().first().size

        val missing = repo.applyTagBatch(
            cardIds = listOf(card.id),
            tagNames = setOf("不存在的标签"),
            mode = TagBatchMode.REMOVE
        )

        assertEquals(0, missing.succeeded)
        assertTrue(missing.failed.isEmpty())
        assertEquals(beforeTags, repo.observeTags().first().size)
        assertTrue(repo.tagsOf(card.id).isEmpty())

        val added = repo.applyTagBatch(
            cardIds = listOf(card.id),
            tagNames = setOf("已有标签"),
            mode = TagBatchMode.ADD
        )
        assertEquals(1, added.succeeded)
        assertEquals(listOf(card.id), added.succeededIds)
        assertEquals(1, repo.tagsOf(card.id).size)

        val removed = repo.applyTagBatch(
            cardIds = listOf(card.id),
            tagNames = setOf("已有标签"),
            mode = TagBatchMode.REMOVE
        )
        assertEquals(1, removed.succeeded)
        assertEquals(listOf(card.id), removed.succeededIds)
        assertTrue(repo.tagsOf(card.id).isEmpty())
    }

    @Test
    fun cancelledBatch_reportsExactCommittedIds_forUiCleanup() = runBlocking {
        val first = repo.createCard(name = "第一张")
        val second = repo.createCard(name = "第二张")
        var checks = 0

        val outcome = repo.renameCards(
            updates = listOf(first.id to "已重命名", second.id to "不应执行"),
            isCancelled = { ++checks > 1 }
        )

        assertTrue(outcome.cancelled)
        assertEquals(1, outcome.succeeded)
        assertEquals(listOf(first.id), outcome.succeededIds)
        val cards = repo.observeItems().first().associateBy { it.card.id }
        assertEquals("已重命名", cards.getValue(first.id).card.name)
        assertEquals("第二张", cards.getValue(second.id).card.name)
    }

    @Test
    fun listProjectionAndTrash_keepSnapshotCountsSizesAndCurrentSnapshot() = runBlocking {
        val card = repo.createCard(name = "投影测试卡", notes = "保留备注")
        val first = repo.addSnapshotFromText(card.id, sampleDump, SnapshotSource.LIBRARY_CREATE, "v1")
        assertTrue(first is SnapshotWriteResult.Created)
        val secondDump = sampleDump + "\n+Sector: 2\n"
        val second = repo.addSnapshotFromText(card.id, secondDump, SnapshotSource.SAVE_VERSION, "v2")
        assertTrue(second is SnapshotWriteResult.Created)
        val current = (second as SnapshotWriteResult.Created).snapshot
        val expectedBytes = repo.snapshotsOf(card.id).sumOf { it.sizeBytes }

        val item = repo.observeItems().first().single { it.card.id == card.id }
        assertEquals(2, item.snapshotCount)
        assertEquals(expectedBytes, item.totalBytes)
        assertEquals(current.id, item.currentSnapshot?.id)
        assertEquals(current.sha256, item.currentSnapshot?.sha256)
        assertNotNull(item.fileType)

        repo.moveToTrash(card.id)
        assertTrue(repo.observeItems().first().none { it.card.id == card.id })
        val trashed = repo.observeTrash().first().single { it.card.id == card.id }
        assertEquals(2, trashed.snapshotCount)
        assertEquals(expectedBytes, trashed.totalBytes)
    }

    @Test
    fun batchRename_changesOnlyNameAndPreservesOtherMetadata() = runBlocking {
        val card = repo.createCard(name = "原名", notes = "不应被覆盖的备注")
        repo.updateMetadata(card.id, "原名", "不应被覆盖的备注", null)

        val first = repo.renameCards(listOf(card.id to "新名字"))
        assertEquals(1, first.succeeded)
        val renamed = repo.getCard(card.id)!!
        assertEquals("新名字", renamed.name)
        assertEquals("不应被覆盖的备注", renamed.notes)

        // 同名操作是幂等跳过；不得误报成功或写入第二条记录。
        val second = repo.renameCards(listOf(card.id to "新名字"))
        assertEquals(0, second.succeeded)
        assertEquals(1, second.skipped)
        assertTrue(second.failed.isEmpty())

        // 回收站条目不能被批量改名。
        repo.moveToTrash(card.id)
        val trashed = repo.renameCards(listOf(card.id to "不应写入"))
        assertEquals(0, trashed.succeeded)
        assertEquals(1, trashed.failed.size)
        assertEquals("新名字", repo.getCard(card.id)!!.name)
    }
}
