package de.syss.MifareClassicTool.library

import de.syss.MifareClassicTool.library.backup.BackupArchive
import de.syss.MifareClassicTool.library.backup.BackupCard
import de.syss.MifareClassicTool.library.backup.BackupEntry
import de.syss.MifareClassicTool.library.backup.BackupFolder
import de.syss.MifareClassicTool.library.backup.BackupManifest
import de.syss.MifareClassicTool.library.backup.BackupRef
import de.syss.MifareClassicTool.library.backup.BackupSnapshot
import de.syss.MifareClassicTool.library.backup.BackupTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {

    private val tempDirs = mutableListOf<File>()

    private fun tempDir(): File {
        val dir = Files.createTempDirectory("mct-archive-test").toFile()
        tempDirs.add(dir)
        return dir
    }

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    private fun manifest(entryPath: String = "files/snap-1.dump", sha: String = "abc") = BackupManifest(
        formatVersion = BackupManifest.CURRENT_FORMAT,
        appVersion = "1.1.0",
        createdAt = 1_700_000_000_000L,
        dbSchemaVersion = 2,
        cards = listOf(
            BackupCard(
                id = "card-1", name = "测试卡", notes = "notes", folderId = "folder-1",
                cardType = "CLASSIC_1K", sectorCount = 16, isFavorite = true,
                createdAt = 1L, updatedAt = 2L, lastAccessedAt = 3L,
                currentSnapshotId = "snap-1", deletedAt = null, uidDigest = null, legacyPath = null
            )
        ),
        snapshots = listOf(
            BackupSnapshot(
                id = "snap-1", cardId = "card-1", createdAt = 5L, source = "MANUAL_SNAPSHOT",
                note = "note", format = "DUMP_TEXT", sizeBytes = 7L, sha256 = sha,
                relativePath = "snapshots/card-1/snap-1.dump", diagnosticSummary = null,
                uidDigest = null, sectorCount = 16, originalFileName = "a.dump", entryPath = entryPath
            )
        ),
        tags = listOf(BackupTag("tag-1", "门禁", 0, 1L)),
        folders = listOf(BackupFolder("folder-1", "家里", 0, 1L)),
        refs = listOf(BackupRef("card-1", "tag-1")),
        entries = listOf(BackupEntry(entryPath, sha, 7L, "snap-1"))
    )

    @Test
    fun buildAndExtract_roundTrip() {
        val payload = "00112233".toByteArray()
        val zip = BackupArchive.buildZip(manifest(), mapOf("snap-1" to payload))
        val dir = tempDir()
        val result = BackupArchive.extractTo(zip, dir)
        assertTrue(result is BackupArchive.ExtractResult.Success)
        val success = result as BackupArchive.ExtractResult.Success
        assertEquals(1, success.manifest.cards.size)
        assertEquals("测试卡", success.manifest.cards[0].name)
        assertTrue(File(dir, "files/snap-1.dump").exists())
        assertTrue(File(dir, BackupArchive.MANIFEST_NAME).exists())
    }

    @Test
    fun buildZipToFile_syncsAndProducesExtractableArchive() {
        val dir = tempDir()
        val payload = "00112233".toByteArray()
        val source = File(dir, "snapshot.dump").apply { writeBytes(payload) }
        val target = File(dir, "backup.zip")
        val written = BackupArchive.buildZipToFile(
            manifest(sha = "sha-of-synthetic"),
            mapOf("snap-1" to source),
            target
        )
        assertEquals(target.length(), written)
        assertTrue(target.length() > 0)
        val extracted = BackupArchive.extractTo(target.readBytes(), File(dir, "out"))
        assertTrue(extracted is BackupArchive.ExtractResult.Success)
        assertTrue(File(dir, "out/files/snap-1.dump").readBytes().contentEquals(payload))
    }

    @Test
    fun extract_rejectsPathTraversal() {
        val dir = tempDir()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        val result = BackupArchive.extractTo(buffer.toByteArray(), dir)
        assertTrue(result is BackupArchive.ExtractResult.Failure)
        assertFalse(File(dir.parentFile, "evil.txt").exists())
    }

    @Test
    fun extract_rejectsAbsolutePath() {
        val dir = tempDir()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("/tmp/evil.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        val result = BackupArchive.extractTo(buffer.toByteArray(), dir)
        assertTrue(result is BackupArchive.ExtractResult.Failure)
    }

    @Test
    fun extract_rejectsDuplicateEntriesAfterNormalisation() {
        val dir = tempDir()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("{}".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("files/a.dump"))
            zip.write("1".toByteArray())
            zip.closeEntry()
            // 反斜杠会被规范化成同样的路径，从而命中"重复条目"防护
            zip.putNextEntry(ZipEntry("files\\a.dump"))
            zip.write("2".toByteArray())
            zip.closeEntry()
        }
        val result = BackupArchive.extractTo(buffer.toByteArray(), dir)
        assertTrue(result is BackupArchive.ExtractResult.Failure)
    }

    @Test
    fun extract_rejectsMissingManifest() {
        val dir = tempDir()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("files/only.bin"))
            zip.write("x".toByteArray())
            zip.closeEntry()
        }
        val result = BackupArchive.extractTo(buffer.toByteArray(), dir)
        assertTrue(result is BackupArchive.ExtractResult.Failure)
    }

    @Test
    fun extract_rejectsBrokenManifest() {
        val dir = tempDir()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(BackupArchive.MANIFEST_NAME))
            zip.write("{\"formatVersion\": 999}".toByteArray())
            zip.closeEntry()
        }
        val result = BackupArchive.extractTo(buffer.toByteArray(), dir)
        assertTrue(result is BackupArchive.ExtractResult.Failure)
    }

    @Test
    fun manifest_jsonRoundTrip() {
        val original = manifest()
        val restored = BackupManifest.fromJson(original.toJson())
        assertEquals(original.cards, restored.cards)
        assertEquals(original.snapshots, restored.snapshots)
        assertEquals(original.tags, restored.tags)
        assertEquals(original.folders, restored.folders)
        assertEquals(original.refs, restored.refs)
        assertEquals(original.entries, restored.entries)
        assertEquals(original.dbSchemaVersion, restored.dbSchemaVersion)
    }

    @Test
    fun safeRelativePath_rules() {
        assertTrue(BackupArchive.isSafeRelative("files/a.dump"))
        assertTrue(BackupArchive.isSafeRelative("manifest.json"))
        assertFalse(BackupArchive.isSafeRelative("../a"))
        assertFalse(BackupArchive.isSafeRelative("a/../../b"))
        assertFalse(BackupArchive.isSafeRelative("/abs/a"))
        assertFalse(BackupArchive.isSafeRelative("C:/windows"))
        assertFalse(BackupArchive.isSafeRelative("./a"))
    }
}
