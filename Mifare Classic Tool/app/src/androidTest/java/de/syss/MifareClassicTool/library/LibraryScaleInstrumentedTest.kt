package de.syss.MifareClassicTool.library

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import de.syss.MifareClassicTool.library.data.LibraryDatabase
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * P22 规模基准（真机 / 模拟器 instrumentation）：
 * 100、500、1000 张资料逐一创建卡片并写入真实 dump 文件与 Room 记录，
 * 随后测量列表读取、批量重命名和完整性扫描。结果写入 logcat 标签 P22_PERF。
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class LibraryScaleInstrumentedTest {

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

    @Test
    fun libraryScale_100_500_1000() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (size in intArrayOf(100, 500, 1000)) {
            File(context.filesDir, "library").deleteRecursively()
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val repo = LibraryRepository(context, db)
            try {
                val started = SystemClock.elapsedRealtime()
                repeat(size) { index ->
                    val card = repo.createCard("基准-$index")
                    val dump = sampleDump.replaceFirst(
                        "00010203",
                        String.format(Locale.US, "%08X", index)
                    )
                    val result = repo.addSnapshotFromText(
                        card.id,
                        dump,
                        SnapshotSource.LIBRARY_CREATE,
                        "初始版本"
                    )
                    assertTrue(result is SnapshotWriteResult.Created)
                }
                val createMs = SystemClock.elapsedRealtime() - started

                Runtime.getRuntime().gc()
                val pssBeforeListKb = Debug.getPss()
                val javaHeapBeforeListKb =
                    (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024
                val readStarted = SystemClock.elapsedRealtime()
                val items = repo.observeItems().first()
                val readMs = SystemClock.elapsedRealtime() - readStarted
                val pssAfterListKb = Debug.getPss()
                val javaHeapAfterListKb =
                    (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024
                assertEquals(size, items.size)

                val renameStarted = SystemClock.elapsedRealtime()
                val renamed = repo.renameCards(
                    updates = items.map { it.card.id to "重命名-${it.card.name}" },
                    isCancelled = { false }
                )
                val renameMs = SystemClock.elapsedRealtime() - renameStarted
                assertEquals(size, renamed.succeeded)

                val integrityStarted = SystemClock.elapsedRealtime()
                val missing = repo.findMissingFiles()
                val integrityMs = SystemClock.elapsedRealtime() - integrityStarted
                assertTrue(missing.isEmpty())

                val totalMs = SystemClock.elapsedRealtime() - started
                Log.i(
                    "P22_PERF",
                    "n=$size create_file_sha_db_ms=$createMs list_read_ms=$readMs " +
                        "batch_rename_ms=$renameMs missing_scan_ms=$integrityMs total_ms=$totalMs " +
                        "pss_before_list_kb=$pssBeforeListKb pss_after_list_kb=$pssAfterListKb " +
                        "java_heap_before_list_kb=$javaHeapBeforeListKb " +
                        "java_heap_after_list_kb=$javaHeapAfterListKb"
                )
            } finally {
                db.close()
                File(context.filesDir, "library").deleteRecursively()
            }
        }
    }
}
