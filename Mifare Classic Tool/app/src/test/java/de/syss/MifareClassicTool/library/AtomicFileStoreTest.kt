package de.syss.MifareClassicTool.library

import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.Hashing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/**
 * 原子写入与故障注入测试。
 *
 * 关键回归：旧实现"先删旧文件再 rename"，rename 失败时原文件会被弄丢。
 * 这里注入一个必定失败的 rename，断言原文件内容仍然完整。
 */
class AtomicFileStoreTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("mct-atomic-test").toFile()
    }

    @After
    fun tearDown() {
        AtomicFileStore.resetRenameForTest()
        dir.deleteRecursively()
    }

    @Test
    fun writeBytes_replacesExistingContent() {
        val target = File(dir, "snapshot.dump")
        target.writeText("旧内容", Charsets.UTF_8)

        val result = AtomicFileStore.writeBytes(target, "新内容".toByteArray(Charsets.UTF_8))

        assertTrue(result.ok)
        assertEquals("新内容", target.readText(Charsets.UTF_8))
        assertTrue(noTempLeftovers())
    }

    @Test
    fun renameFailure_keepsOriginalFileIntact() {
        val target = File(dir, "snapshot.dump")
        target.writeText("原始内容", Charsets.UTF_8)

        AtomicFileStore.renameForTest = { _, _ -> false }
        val result = AtomicFileStore.writeBytes(target, "新内容".toByteArray(Charsets.UTF_8))

        assertFalse("rename 失败时写入必须报错", result.ok)
        assertEquals("rename 失败不得破坏原文件", "原始内容", target.readText(Charsets.UTF_8))
        assertTrue("失败后不得残留临时文件", noTempLeftovers())
    }

    @Test
    fun replace_neverDeletesTargetBeforeRename() {
        val target = File(dir, "card.bin")
        target.writeText("旧内容", Charsets.UTF_8)
        var targetIntactAtRename = false

        AtomicFileStore.renameForTest = { tmp, dst ->
            targetIntactAtRename = dst.exists() && dst.readText(Charsets.UTF_8) == "旧内容"
            // Windows 的 File.renameTo 在目标存在时会失败，这里用 ATOMIC_MOVE+REPLACE_EXISTING
            // 模拟 Android(Linux) 上 rename 覆盖已存在文件的真实语义。
            runCatching {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            }.isSuccess
        }

        val result = AtomicFileStore.writeBytes(target, "新内容".toByteArray(Charsets.UTF_8))

        assertTrue(result.ok)
        assertTrue("替换前不得删除目标文件（否则失败即丢数据）", targetIntactAtRename)
        assertEquals("新内容", target.readText(Charsets.UTF_8))
    }

    @Test
    fun writeBytes_createsMissingParentDirectories() {
        val target = File(File(dir, "a/b/c"), "deep.dump")

        val result = AtomicFileStore.writeBytes(target, "x".toByteArray())

        assertTrue(result.ok)
        assertTrue(target.exists())
    }

    @Test
    fun copyInto_streamsLargeFileWithoutCorruption() {
        val source = File(dir, "big.dump")
        val payload = Random(42).nextBytes(3 * 1024 * 1024)
        source.writeBytes(payload)
        val target = File(dir, "big-copy.dump")

        val result = AtomicFileStore.copyInto(source, target)

        assertTrue(result.ok)
        assertEquals(payload.size.toLong(), target.length())
        assertEquals(Hashing.sha256(source), Hashing.sha256(target))
    }

    @Test
    fun copyInto_missingSourceFailsWithoutTouchingTarget() {
        val target = File(dir, "keep.dump")
        target.writeText("保持原样", Charsets.UTF_8)

        val result = AtomicFileStore.copyInto(File(dir, "missing.dump"), target)

        assertFalse(result.ok)
        assertEquals("保持原样", target.readText(Charsets.UTF_8))
    }

    private fun noTempLeftovers(): Boolean =
        dir.listFiles().orEmpty().none { it.name.startsWith(".tmp-") || it.name.startsWith(".bak-") }
}
