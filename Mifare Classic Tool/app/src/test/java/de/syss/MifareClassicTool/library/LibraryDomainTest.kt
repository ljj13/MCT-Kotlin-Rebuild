package de.syss.MifareClassicTool.library

import de.syss.MifareClassicTool.library.data.CardEntity
import de.syss.MifareClassicTool.library.domain.CardSort
import de.syss.MifareClassicTool.library.domain.CardListItem
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.DumpInspector
import de.syss.MifareClassicTool.library.domain.FolderFilter
import de.syss.MifareClassicTool.library.domain.LibraryFilter
import de.syss.MifareClassicTool.library.domain.LibraryQuery
import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.Hashing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryDomainTest {

    private val tempDirs = mutableListOf<File>()

    private fun tempDir(): File {
        val dir = Files.createTempDirectory("mct-lib-test").toFile()
        tempDirs.add(dir)
        return dir
    }

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    // ---------------- Dump 解析 ----------------

    private val dumpWithHeaders = listOf(
        "+Sector: 0",
        "A1B2C3D4040000000000000000000000",
        "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
        "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
        "A1B2C3D404000000000000 FF078069 FFFFFFFFFFFFFFFF".replace(" ", ""),
        "+Sector: 1",
        "0" .repeat(32)
    )

    @Test
    fun sectorCount_prefersSectorHeaders() {
        assertEquals(2, DumpInspector.sectorCount(dumpWithHeaders))
    }

    @Test
    fun sectorCount_fallsBackToBlockCount() {
        val lines = (1..64).map { "0".repeat(32) }
        assertEquals(16, DumpInspector.sectorCount(lines))
    }

    @Test
    fun uidDigest_onlyWhenBccMatches() {
        val digest = DumpInspector.uidDigest(dumpWithHeaders)
        assertNotNull(digest)
        assertEquals(64, digest!!.length)

        val corrupted = dumpWithHeaders.toMutableList()
        corrupted[1] = "A1B2C3D4050000000000000000000000" // BCC 错
        assertNull(DumpInspector.uidDigest(corrupted))
    }

    @Test
    fun maskedUid_hiddenWhenUnknown() {
        assertNotNull(DumpInspector.maskedUid(dumpWithHeaders))
        assertNull(DumpInspector.maskedUid(listOf("+Sector: 0", "zzzz")))
    }

    @Test
    fun cardType_inferredOnlyFromKnownSectorCounts() {
        assertEquals(CardType.CLASSIC_MINI, CardType.fromSectorCount(5))
        assertEquals(CardType.CLASSIC_1K, CardType.fromSectorCount(16))
        assertEquals(CardType.CLASSIC_2K, CardType.fromSectorCount(32))
        assertEquals(CardType.CLASSIC_4K, CardType.fromSectorCount(40))
        assertEquals(CardType.UNKNOWN, CardType.fromSectorCount(17))
        assertEquals(CardType.UNKNOWN, CardType.fromSectorCount(null))
    }

    // ---------------- 查询 / 筛选 ----------------

    private fun card(
        id: String,
        name: String,
        notes: String = "",
        folderId: String? = null,
        favorite: Boolean = false,
        updatedAt: Long = 0,
        type: CardType = CardType.CLASSIC_1K,
        deletedAt: Long? = null
    ) = CardEntity(
        id = id,
        name = name,
        notes = notes,
        folderId = folderId,
        cardType = type.name,
        sectorCount = 16,
        isFavorite = favorite,
        createdAt = updatedAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private val items = listOf(
        CardListItem(card("1", "公司门禁", notes = "蓝色卡", folderId = "f1", favorite = true, updatedAt = 10), tags = listOf("work")),
        CardListItem(card("2", "家里门禁", notes = "白色", folderId = "f2", updatedAt = 20), tags = listOf("home")),
        CardListItem(card("3", "电梯卡", updatedAt = 30), tags = listOf("work", "home")),
        CardListItem(card("4", "已删卡", updatedAt = 40, deletedAt = 5))
    )

    @Test
    fun query_matchesNameAndNotes() {
        assertEquals(listOf("公司门禁"), LibraryQuery.apply(items, LibraryFilter(query = "公司")).map { it.card.name })
        assertEquals(listOf("公司门禁"), LibraryQuery.apply(items, LibraryFilter(query = "蓝色")).map { it.card.name })
        assertTrue(LibraryQuery.apply(items, LibraryFilter(query = "不存在")).isEmpty())
    }

    @Test
    fun query_filtersByTagFolderFavoriteAndType() {
        assertEquals(
            listOf("公司门禁", "电梯卡"),
            LibraryQuery.apply(items, LibraryFilter(tagIds = setOf("work"))).map { it.card.name }.sorted()
        )
        assertEquals(
            listOf("公司门禁"),
            LibraryQuery.apply(items, LibraryFilter(folder = FolderFilter.Only("f1"))).map { it.card.name }
        )
        assertEquals(
            listOf("电梯卡"),
            LibraryQuery.apply(items, LibraryFilter(folder = FolderFilter.Unfiled)).map { it.card.name }
        )
        assertEquals(
            listOf("公司门禁"),
            LibraryQuery.apply(items, LibraryFilter(favoritesOnly = true)).map { it.card.name }
        )
        assertEquals(
            listOf("公司门禁", "家里门禁", "电梯卡"),
            LibraryQuery.apply(items, LibraryFilter(cardType = CardType.CLASSIC_1K)).map { it.card.name }.sorted()
        )
        assertTrue(LibraryQuery.apply(items, LibraryFilter(cardType = CardType.CLASSIC_4K)).isEmpty())
    }

    @Test
    fun query_trashIsExcludedByDefault() {
        assertTrue(LibraryQuery.apply(items, LibraryFilter()).none { it.card.name == "已删卡" })
        assertEquals(
            listOf("已删卡"),
            LibraryQuery.apply(items, LibraryFilter(includeTrash = true)).map { it.card.name }
        )
    }

    @Test
    fun query_sortOrders() {
        assertEquals(
            listOf("电梯卡", "家里门禁", "公司门禁"),
            LibraryQuery.apply(items, LibraryFilter(sort = CardSort.UPDATED_DESC)).map { it.card.name }
        )
        assertEquals(
            listOf("电梯卡", "家里门禁", "公司门禁").sorted(),
            LibraryQuery.apply(items, LibraryFilter(sort = CardSort.NAME_ASC)).map { it.card.name }
        )
    }

    @Test
    fun filter_isActiveReflectsCriteria() {
        assertTrue(LibraryFilter(query = "x").isActive)
        assertTrue(!LibraryFilter().isActive)
        assertTrue(!LibraryFilter(sort = CardSort.NAME_ASC).isActive)
    }

    // ---------------- 原子写入 ----------------

    @Test
    fun atomicWrite_replacesContentAndLeavesNoTempFiles() {
        val dir = tempDir()
        val target = File(dir, "a.dump")
        assertTrue(AtomicFileStore.writeBytes(target, "one".toByteArray()).ok)
        assertTrue(AtomicFileStore.writeBytes(target, "two".toByteArray()).ok)
        assertEquals("two", target.readText())
        val leftovers = dir.listFiles()?.filter { it.name.startsWith(".tmp-") } ?: emptyList()
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun atomicWrite_createsMissingDirectories() {
        val dir = tempDir()
        val target = File(File(dir, "nested/deeper"), "b.dump")
        val result = AtomicFileStore.writeBytes(target, byteArrayOf(1, 2, 3))
        assertTrue(result.ok)
        assertEquals(3, target.length())
    }

    @Test
    fun hashing_isStableAndDetectsChange() {
        val dir = tempDir()
        val file = File(dir, "x.bin")
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        val first = Hashing.sha256(file)
        assertEquals(first, Hashing.sha256(file))
        file.writeBytes(byteArrayOf(1, 2, 3, 5))
        assertTrue(first != Hashing.sha256(file))
        assertEquals(64, first.length)
    }
}
