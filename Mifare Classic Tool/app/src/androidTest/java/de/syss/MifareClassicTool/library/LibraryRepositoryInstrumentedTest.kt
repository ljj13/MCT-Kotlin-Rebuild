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
}
