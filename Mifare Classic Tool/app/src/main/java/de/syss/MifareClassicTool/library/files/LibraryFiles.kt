package de.syss.MifareClassicTool.library.files

import android.content.Context
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.M1Semantics
import de.syss.MifareClassicTool.library.domain.DumpInspector
import de.syss.MifareClassicTool.library.domain.SnapshotSummary
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/** 资料库私有目录布局。所有路径都相对 [LibraryPaths.root]，便于整体搬移与校验。 */
object LibraryPaths {

    const val LIBRARY_DIR = "library"
    const val SNAPSHOTS_DIR = "snapshots"
    const val TMP_DIR = "tmp"

    fun root(context: Context): File = File(context.filesDir, LIBRARY_DIR)

    fun snapshotsRoot(context: Context): File = File(root(context), SNAPSHOTS_DIR)

    fun cardDir(context: Context, cardId: String): File = File(snapshotsRoot(context), cardId)

    fun tmpRoot(context: Context): File = File(root(context), TMP_DIR)

    /** 旧体系的 Dump 目录（Common.getFile 的 base + dump-files）。 */
    fun legacyDumpDir(): File = Common.getFile(Common.DUMPS_DIR)

    /** 旧体系的密钥目录；迁移扫描只读，不参与资料库快照。 */
    fun legacyKeyDir(): File = Common.getFile(Common.KEYS_DIR)

    fun relativeOf(context: Context, file: File): String =
        file.absolutePath.removePrefix(root(context).absolutePath).trimStart(File.separatorChar)

    /**
     * 把相对路径还原成 File，并强制它必须落在资料库根目录内。
     * 任何 `..`、绝对路径、符号链接逃逸都会返回 null（备份恢复的路径安全依赖它）。
     */
    fun resolveInside(context: Context, relative: String): File? {
        if (relative.isBlank()) return null
        if (relative.contains("..")) return null
        if (relative.startsWith("/") || relative.startsWith("\\")) return null
        if (Regex("^[A-Za-z]:").containsMatchIn(relative)) return null
        val root = root(context).canonicalFile
        val target = File(root, relative).canonicalFile
        val rootPath = root.absolutePath + File.separator
        return if (target.absolutePath.startsWith(rootPath)) target else null
    }

    fun ensureDirs(context: Context) {
        root(context).mkdirs()
        snapshotsRoot(context).mkdirs()
        tmpRoot(context).mkdirs()
    }
}

/** SHA-256 工具。仅用于完整性校验，**不是**身份认证或防篡改签名。 */
object Hashing {

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun shortHash(hash: String, length: Int = 8): String =
        if (hash.length <= length) hash else hash.substring(0, length)
}

/**
 * 原子文件写入。
 *
 * 策略：先写同目录下的 `.tmp-<uuid>`，`flush + fd.sync` 后再 rename 覆盖目标。
 * 同目录 rename 在 Linux/Android 上是原子的，断电最多丢失临时文件，不会留下半截正式文件。
 * 启动时由 [cleanupTemps] 清理残留临时文件。
 */
object AtomicFileStore {

    class Result(val ok: Boolean, val file: File? = null, val error: String? = null)

    fun writeBytes(target: File, bytes: ByteArray): Result {
        val parent = target.parentFile ?: return Result(false, error = "目标目录不存在")
        if (!parent.exists() && !parent.mkdirs()) return Result(false, error = "无法创建目录")
        val tmp = File(parent, ".tmp-${UUID.randomUUID()}")
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (target.exists() && !target.delete()) {
                tmp.delete()
                return Result(false, error = "无法替换旧文件")
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return Result(false, error = "重命名失败")
            }
            Result(true, target)
        } catch (e: IOException) {
            tmp.delete()
            Result(false, error = e.message ?: "写入失败")
        } catch (e: SecurityException) {
            tmp.delete()
            Result(false, error = e.message ?: "没有写入权限")
        }
    }

    fun copyInto(source: File, target: File): Result {
        if (!source.exists()) return Result(false, error = "源文件不存在")
        return try {
            writeBytes(target, source.readBytes())
        } catch (e: IOException) {
            Result(false, error = e.message ?: "读取源文件失败")
        } catch (e: OutOfMemoryError) {
            Result(false, error = "文件过大，无法一次性载入内存")
        }
    }

    /** 删除文件；返回 true 表示目标已不存在（删除成功或本来就不存在）。 */
    fun deleteQuietly(file: File?): Boolean {
        if (file == null) return true
        return try {
            if (!file.exists()) true else file.delete() || !file.exists()
        } catch (_: Exception) {
            !file.exists()
        }
    }

    /** 清理资料库 tmp 目录里的残留文件（进程被杀后留下的半成品）。 */
    fun cleanupTemps(context: Context): Int {
        val dir = LibraryPaths.tmpRoot(context)
        if (!dir.exists()) return 0
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.startsWith(".tmp-") || file.name.endsWith(".part"))) {
                if (file.delete()) removed++
            }
        }
        return removed
    }
}

/** Dump 文本读取：兼容 BOM、CRLF，返回逐行内容。 */
object DumpText {

    fun readLines(file: File): List<String>? = runCatching {
        file.readText(Charsets.UTF_8).removePrefix("\uFEFF").lines()
    }.getOrNull()

    fun readLines(bytes: ByteArray): List<String>? = runCatching {
        String(bytes, Charsets.UTF_8).removePrefix("\uFEFF").lines()
    }.getOrNull()

    fun isProbablyBinary(bytes: ByteArray): Boolean {
        val probe = bytes.take(minOf(bytes.size, 512))
        if (probe.isEmpty()) return false
        val control = probe.count { b -> val v = b.toInt() and 0xFF; v < 9 || (v in 14..31) }
        return control > probe.size / 10
    }
}

/** 由 Dump 文本生成诊断摘要（复用 M1 语义层，纯离线，不触碰 NFC）。 */
object SnapshotAnalyzer {

    fun summarize(lines: List<String>?): SnapshotSummary? {
        if (lines == null || lines.isEmpty()) return null
        val diagnosis = M1Semantics.analyze(lines.toTypedArray()) ?: return null
        return SnapshotSummary(
            totalBlocks = diagnosis.totalBlocks,
            readBlocks = diagnosis.readBlocks,
            notReadBlocks = diagnosis.notReadBlocks,
            noKeySectors = diagnosis.noKeySectors,
            accessRestrictedSectors = diagnosis.accessRestrictedSectors,
            invalidAcSectors = diagnosis.invalidAcSectors,
            valueBlocks = diagnosis.valueBlocks,
            sectors = diagnosis.sectors.size
        )
    }

    fun sectorCount(lines: List<String>?): Int? = lines?.let { DumpInspector.sectorCount(it) }
}
