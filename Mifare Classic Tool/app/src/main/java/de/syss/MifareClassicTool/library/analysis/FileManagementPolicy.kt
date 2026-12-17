package de.syss.MifareClassicTool.library.analysis

import java.util.Locale

/**
 * P22.1 文件管理纯逻辑：名称策略、批量重命名、标签/备注规划、重复检测与批量导出。
 *
 * 这里不访问 Android / Room，所有规则都能在 JVM 上直接验证。
 * 删除与覆盖永远不由这些规划器执行：只生成用户确认后才会提交的变更。
 */

object FileNamePolicy {
    const val MAX_NAME_LENGTH: Int = 120

    /** 返回 null 表示合法；否则返回可直接展示的原因。 */
    fun validate(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "文件名不能为空"
            trimmed != name -> "文件名首尾不能包含空白"
            name.any { it == '/' || it == '\\' || it == '\u0000' } -> "文件名不能包含路径分隔符或控制字符"
            name.any { it.code < 0x20 || it.code == 0x7F } -> "文件名不能包含控制字符"
            name == "." || name == ".." -> "文件名不能是 . 或 .."
            name.endsWith(".") || name.endsWith(" ") -> "文件名不能以句点或空格结尾"
            name.codePointCount(0, name.length) > MAX_NAME_LENGTH ->
                "文件名不能超过 $MAX_NAME_LENGTH 个字符"
            else -> null
        }
    }

    /** 把选择器返回的显示名规整为安全的单段名称，绝不保留目录层级。 */
    fun sanitize(raw: String?, fallback: String = "未命名文件"): String {
        val source = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString {
            source.forEach { ch ->
                val code = ch.code
                append(if (ch == '/' || ch == '\\' || code < 0x20 || code == 0x7F) '_' else ch)
            }
        }.trim().trimEnd('.', ' ').ifEmpty { fallback }
        val truncated = truncateCodePoints(cleaned, MAX_NAME_LENGTH).trim().trimEnd('.', ' ')
        return truncated.ifEmpty { fallback }
    }

    fun truncateCodePoints(value: String, max: Int): String {
        if (value.length <= max) return value
        val end = value.offsetByCodePoints(0, value.codePointCount(0, value.length).coerceAtMost(max))
        return value.substring(0, end)
    }

    /** 在已有名称（大小写不敏感）之间生成不冲突的名称。 */
    fun uniqueName(desired: String, existing: Collection<String>): String {
        val taken = existing.map { it.lowercase(Locale.ROOT) }.toSet()
        val safe = sanitize(desired)
        if (safe.lowercase(Locale.ROOT) !in taken) return safe
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var index = 2
        while (true) {
            val suffix = "_$index"
            val room = MAX_NAME_LENGTH -
                suffix.codePointCount(0, suffix.length) -
                ext.codePointCount(0, ext.length)
            // 常规情况保留完整扩展名并缩短基名；扩展名本身过长时，
            // 将序号插入扩展名之前后按上限整体截断，不能生成超过 120 字的名称。
            val candidate = if (room >= 1) {
                truncateCodePoints(base, room) + suffix + ext
            } else {
                truncateCodePoints(base + suffix + ext, MAX_NAME_LENGTH).trimEnd('.', ' ')
            }
            if (candidate.lowercase(Locale.ROOT) !in taken) return candidate
            index++
        }
    }

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) name.substring(dot) else ""
    }

    fun baseName(name: String): String = name.removeSuffix(extensionOf(name)).ifEmpty { name }

    /** ZIP 条目只允许单层安全名称；调用方对结果再做去重。 */
    fun archiveEntryName(raw: String): String = sanitize(raw, "file").replace('/', '_').replace('\\', '_')
}

data class RenameItem(val cardId: String, val name: String)

data class BatchRenamePlan(
    val updates: List<Pair<String, String>> = emptyList(),
    val errors: List<String> = emptyList()
) {
    val canApply: Boolean get() = updates.isNotEmpty() && errors.isEmpty()
}

/**
 * 批量重命名模板：
 *  - `{name}` 原名称（不含扩展名）
 *  - `{ext}` 原扩展名（含点；没有扩展名时为空）
 *  - `{n}` 递增序号（`padding` 指定最小位数）
 */
object BatchRenamePlanner {
    const val MAX_PATTERN_LENGTH = 100
    const val MAX_PADDING = 6
    private val placeholders = Regex("\\{(name|ext|n)\\}")

    fun plan(
        items: List<RenameItem>,
        pattern: String,
        startIndex: Int = 1,
        padding: Int = 1,
        reservedNames: Collection<String> = emptyList()
    ): BatchRenamePlan {
        if (items.isEmpty()) return BatchRenamePlan(errors = listOf("没有选中的文件"))
        val template = pattern.trim()
        if (template.isEmpty()) return BatchRenamePlan(errors = listOf("重命名模板不能为空"))
        if (template.length > MAX_PATTERN_LENGTH) return BatchRenamePlan(errors = listOf("模板不能超过 $MAX_PATTERN_LENGTH 个字符"))
        if (startIndex < 0) return BatchRenamePlan(errors = listOf("起始序号不能为负数"))
        if (padding !in 1..MAX_PADDING) return BatchRenamePlan(errors = listOf("序号位数必须在 1–$MAX_PADDING 之间"))
        if (items.size > 100_000) return BatchRenamePlan(errors = listOf("单个批次过大"))

        val reserved = reservedNames.map { it.lowercase(Locale.ROOT) }.toMutableSet()
        val seen = HashSet<String>()
        val updates = ArrayList<Pair<String, String>>(items.size)
        val errors = ArrayList<String>()
        items.forEachIndexed { index, item ->
            val n = (startIndex.toLong() + index).toString().padStart(padding, '0')
            // 单次扫描模板：原名称或扩展名里即使含有 "{n}" / "{ext}" 字面量，
            // 也不能被后续替换再次展开。
            val raw = placeholders.replace(template) { match ->
                when (match.groupValues[1]) {
                    "name" -> FileNamePolicy.baseName(item.name)
                    "ext" -> FileNamePolicy.extensionOf(item.name)
                    else -> n
                }
            }
            var candidate = FileNamePolicy.sanitize(raw, fallback = "")
            if (candidate.isEmpty()) {
                errors += "第 ${index + 1} 项：生成的名称为空"
                return@forEachIndexed
            }
            val problem = FileNamePolicy.validate(candidate)
            if (problem != null) {
                errors += "第 ${index + 1} 项：$problem"
                return@forEachIndexed
            }
            val lower = candidate.lowercase(Locale.ROOT)
            if (lower in reserved || lower in seen) {
                errors += "第 ${index + 1} 项：生成的文件名“$candidate”与已有资料或其他选中项重复"
                return@forEachIndexed
            }
            seen += lower
            updates += item.cardId to candidate
        }
        return BatchRenamePlan(updates, errors)
    }
}

enum class TagBatchMode { ADD, REMOVE, REPLACE }

object TagBatchPlanner {
    /** 当前标签 ID 集合 → 批量操作后的标签 ID 集合（去重，不修改调用方集合）。 */
    fun apply(current: Set<String>, selected: Set<String>, mode: TagBatchMode): Set<String> = when (mode) {
        TagBatchMode.ADD -> current + selected
        TagBatchMode.REMOVE -> current - selected
        TagBatchMode.REPLACE -> selected
    }
}

enum class NotesBatchMode { REPLACE, APPEND, CLEAR }

object NotesBatchPlanner {
    fun apply(current: String, text: String, mode: NotesBatchMode): String {
        val addition = text.trim()
        return when (mode) {
            NotesBatchMode.CLEAR -> ""
            NotesBatchMode.REPLACE -> addition
            NotesBatchMode.APPEND -> when {
                addition.isEmpty() -> current
                current.isBlank() -> addition
                else -> current.trimEnd() + "\n" + addition
            }
        }
    }
}

data class HashOccurrence(val snapshotId: String, val cardId: String, val sha256: String)

data class DuplicateGroup(val sha256: String, val occurrences: List<HashOccurrence>)

/** 基于已持久化的 SHA-256 分组；只报告，不选择保留项，也不删除任何文件。 */
object DuplicateDetector {
    fun detect(occurrences: List<HashOccurrence>): List<DuplicateGroup> =
        occurrences
            .filter { it.sha256.isNotBlank() }
            .groupBy { it.sha256.lowercase(Locale.ROOT) }
            .filterValues { it.size > 1 }
            .map { (sha, list) -> DuplicateGroup(sha, list.sortedBy { it.snapshotId }) }
            .sortedByDescending { it.occurrences.size }
}

/** 完整性判定：只基于“文件是否存在 + 实际字节摘要”的证据。 */
enum class IntegrityStatus { OK, MISSING, HASH_MISMATCH, UNREADABLE }

data class SnapshotIntegrity(
    val snapshotId: String,
    val cardId: String,
    val expectedSha256: String,
    val actualSha256: String?,
    val status: IntegrityStatus
) {
    val isIssue: Boolean get() = status != IntegrityStatus.OK
}

object FileIntegrityEvaluator {
    fun evaluate(
        snapshotId: String,
        cardId: String,
        expectedSha256: String,
        actualSha256: String?,
        readFailed: Boolean = false
    ): SnapshotIntegrity {
        val status = when {
            actualSha256 == null && readFailed -> IntegrityStatus.UNREADABLE
            actualSha256 == null -> IntegrityStatus.MISSING
            expectedSha256.isBlank() -> IntegrityStatus.UNREADABLE
            !actualSha256.equals(expectedSha256, ignoreCase = true) -> IntegrityStatus.HASH_MISMATCH
            else -> IntegrityStatus.OK
        }
        return SnapshotIntegrity(snapshotId, cardId, expectedSha256, actualSha256, status)
    }
}

/** 导出条目在真正写入前才读取内容，避免大批量导出把全部字节留在内存。 */
data class ZipExportEntry(val name: String, val open: () -> ByteArray?)

data class ZipExportOutcome(
    val exported: Int,
    val failed: List<String>,
    val cancelled: Boolean,
    val bytesWritten: Long
) {
    val success: Boolean get() = !cancelled && failed.isEmpty()
}

object ZipBatchExporter {
    /**
     * 把选中资料写入 ZIP（每条目单独读取、流式写出）。取消时立即停止并返回
     * `cancelled=true`，由调用方删除不完整的目标文件，绝不把半成品交给用户。
     */
    fun write(
        out: java.io.OutputStream,
        entries: List<ZipExportEntry>,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ZipExportOutcome {
        if (isCancelled()) return ZipExportOutcome(0, emptyList(), true, 0)
        val failed = ArrayList<String>()
        var exported = 0
        var completed = 0
        val used = HashSet<String>()
        val counter = CountingOutputStream(out)
        val zip = java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(counter))
        for (entry in entries) {
            if (isCancelled()) {
                runCatching { zip.close() }
                return ZipExportOutcome(exported, failed, true, counter.count)
            }
            val bytes = runCatching { entry.open() }.getOrNull()
            if (bytes == null) {
                failed += FileNamePolicy.archiveEntryName(entry.name)
                completed++
                onProgress(completed, entries.size)
                continue
            }
            val safe = FileNamePolicy.uniqueName(FileNamePolicy.archiveEntryName(entry.name), used)
            used += safe.lowercase(Locale.ROOT)
            try {
                val ze = java.util.zip.ZipEntry(safe)
                ze.time = 0L
                zip.putNextEntry(ze)
                zip.write(bytes)
                zip.closeEntry()
                exported++
            } catch (t: Throwable) {
                failed += safe
            }
            completed++
            onProgress(completed, entries.size)
        }
        if (isCancelled()) {
            runCatching { zip.close() }
            return ZipExportOutcome(exported, failed, true, counter.count)
        }
        zip.finish()
        zip.flush()
        return ZipExportOutcome(exported, failed, false, counter.count)
    }

    private class CountingOutputStream(private val target: java.io.OutputStream) : java.io.FilterOutputStream(target) {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            target.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            target.write(b, off, len)
            count += len
        }

        override fun close() {
            target.close()
        }
    }
}

/**
 * P22.4 固定工作流 1 的准入策略（纯 JVM）：批量导入 → 格式校验 → 重复检测 → 用户确认保存。
 * 规划阶段不落库、不移动或删除任何文件。
 */
enum class ImportAdmission { READY, DUPLICATE, INVALID, UNREADABLE, TOO_LARGE }

data class ImportCandidateReview(
    val displayName: String,
    val sizeBytes: Long,
    val sha256: String?,
    val formatLabel: String,
    val admission: ImportAdmission,
    val message: String,
    val duplicateOfCardNames: List<String> = emptyList()
) {
    val canSave: Boolean get() = admission == ImportAdmission.READY
}

object BulkImportAdmission {
    const val MAX_FILE_BYTES: Int = LocalFileAnalyzer.MAX_IN_MEMORY_BYTES

    fun review(
        displayName: String,
        sizeBytes: Long,
        bytes: ByteArray?,
        existingHashToCardNames: Map<String, List<String>>,
        readError: String? = null,
        maxBytes: Int = MAX_FILE_BYTES
    ): ImportCandidateReview {
        val safeName = FileNamePolicy.sanitize(displayName)
        // 声明大小已经超过上限时无需读入内容，仍应准确归类为 TOO_LARGE 而不是读取失败。
        if (readError == null && sizeBytes > maxBytes) {
            return ImportCandidateReview(
                safeName, sizeBytes, null, "未载入", ImportAdmission.TOO_LARGE,
                "文件超过单文件导入上限（${maxBytes / (1024 * 1024)} MB）；未载入、未修改"
            )
        }
        if (readError != null || bytes == null) {
            return ImportCandidateReview(
                safeName, sizeBytes, null, "未读取", ImportAdmission.UNREADABLE,
                "无法读取文件：${readError ?: "没有返回内容"}；未加入待保存列表"
            )
        }
        if (sizeBytes > maxBytes || bytes.size > maxBytes) {
            return ImportCandidateReview(
                safeName, sizeBytes, null, "未载入", ImportAdmission.TOO_LARGE,
                "文件超过单文件导入上限（${maxBytes / (1024 * 1024)} MB）；未载入、未修改"
            )
        }
        if (bytes.isEmpty()) {
            return ImportCandidateReview(
                safeName, 0, null, "未知格式", ImportAdmission.INVALID,
                "文件为空，无法识别结构"
            )
        }
        val analysis = LocalFileAnalyzer.analyze(safeName, bytes)
        if (!analysis.formatCheck.canImport) {
            return ImportCandidateReview(
                safeName, bytes.size.toLong(), analysis.contentSha256, analysis.format.label,
                ImportAdmission.INVALID, analysis.formatCheck.message
            )
        }
        val contentHash = analysis.contentSha256.lowercase(Locale.ROOT)
        val duplicateNames = existingHashToCardNames.asSequence()
            .filter { it.key.lowercase(Locale.ROOT) == contentHash }
            .flatMap { it.value.asSequence() }
            .distinct()
            .toList()
        if (duplicateNames.isNotEmpty()) {
            return ImportCandidateReview(
                safeName, bytes.size.toLong(), analysis.contentSha256, analysis.format.label,
                ImportAdmission.DUPLICATE,
                "内容与已有资料相同（${duplicateNames.joinToString("、") { FileNamePolicy.truncateCodePoints(it, 24) }}）；默认跳过，不会自动删除或覆盖",
                duplicateNames
            )
        }
        return ImportCandidateReview(
            safeName, bytes.size.toLong(), analysis.contentSha256, analysis.format.label,
            ImportAdmission.READY,
            if (analysis.formatCheck.status == FormatCheckStatus.WARNINGS) "格式可用，存在提示：${analysis.formatCheck.message}" else "格式校验通过，等待用户确认保存"
        )
    }
}
