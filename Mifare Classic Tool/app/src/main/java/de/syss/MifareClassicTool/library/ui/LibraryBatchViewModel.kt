package de.syss.MifareClassicTool.library.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.syss.MifareClassicTool.library.analysis.BatchRenamePlanner
import de.syss.MifareClassicTool.library.analysis.BulkImportAdmission
import de.syss.MifareClassicTool.library.analysis.DuplicateGroup
import de.syss.MifareClassicTool.library.analysis.ImportAdmission
import de.syss.MifareClassicTool.library.analysis.ImportCandidateReview
import de.syss.MifareClassicTool.library.analysis.NotesBatchMode
import de.syss.MifareClassicTool.library.analysis.RenameItem
import de.syss.MifareClassicTool.library.analysis.TagBatchMode
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** P22.1 一次批量任务的可见状态；取消后保留已完成项的结果。 */
data class OperationUi(
    val title: String,
    val running: Boolean = true,
    val done: Int = 0,
    val total: Int = 0,
    val succeeded: Int = 0,
    val skipped: Int = 0,
    val failures: List<String> = emptyList(),
    val cancelled: Boolean = false,
    val summary: String = ""
)

data class ImportReviewEntry(
    val uri: Uri,
    val review: ImportCandidateReview
)

data class ImportReviewState(
    val loading: Boolean = true,
    val saving: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val entries: List<ImportReviewEntry> = emptyList()
)

data class DuplicateUiState(
    val scanning: Boolean = true,
    val groups: List<DuplicateGroup> = emptyList(),
    val cardNames: Map<String, String> = emptyMap(),
    /** 仅由用户逐项勾选；检测结果绝不预选任何副本。 */
    val selectedSnapshotIds: Set<String> = emptySet(),
    val error: String? = null
)

data class LibraryBatchUiState(
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val operation: OperationUi? = null,
    val importState: ImportReviewState? = null,
    val duplicateState: DuplicateUiState? = null,
    val message: String? = null,
    val error: String? = null
)

/**
 * 资料库 P22.1 的批量交互状态机。
 *
 * 所有写操作都由用户的显式按钮或确认触发；疑似重复内容只进入审阅列表，
 * 绝不自动保存或自动删除。取消通过协作标志 + 协程取消双击，已提交的逐项事务保留。
 */
class LibraryBatchViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = LibraryRepository(application, LibraryDatabaseProvider.get(application))
    private val _state = MutableStateFlow(LibraryBatchUiState())
    val state: StateFlow<LibraryBatchUiState> = _state.asStateFlow()
    private var activeJob: Job? = null
    @Volatile
    private var cancelRequested = false

    // ------------------------- 选择模式 -------------------------

    fun enterSelectionMode() = _state.update { it.copy(selectionMode = true, error = null) }

    fun exitSelectionMode() = _state.update { it.copy(selectionMode = false, selectedIds = emptySet()) }

    fun toggleSelection(cardId: String) = _state.update {
        val next = if (cardId in it.selectedIds) it.selectedIds - cardId else it.selectedIds + cardId
        it.copy(selectedIds = next, selectionMode = true)
    }

    fun selectAllVisible(visibleIds: List<String>) = _state.update {
        it.copy(selectedIds = it.selectedIds + visibleIds, selectionMode = true)
    }

    fun invertVisibleSelection(visibleIds: List<String>) = _state.update {
        val visible = visibleIds.toSet()
        val next = (it.selectedIds - visible) + visible.filterNot(it.selectedIds::contains)
        it.copy(selectedIds = next, selectionMode = true)
    }

    fun clearSelection() = _state.update { it.copy(selectedIds = emptySet()) }

    fun showMessage(message: String?) = _state.update { it.copy(message = message, error = null) }

    fun showError(message: String?) = _state.update { it.copy(error = message) }

    fun dismissOperation() {
        if (_state.value.operation?.running == true) return
        _state.update { it.copy(operation = null) }
    }

    fun dismissImportReview() {
        val review = _state.value.importState
        if (review?.loading == true || review?.saving == true) return
        _state.update { it.copy(importState = null) }
    }

    fun dismissDuplicates() = _state.update { it.copy(duplicateState = null) }

    fun cancelActive() {
        cancelRequested = true
    }

    // ------------------------- 通用任务壳 -------------------------

    private fun startOperation(
        title: String,
        total: Int,
        afterSuccess: () -> Unit = {},
        block: suspend (progress: (Int, Int) -> Unit) -> OperationUi
    ) {
        if (activeJob?.isActive == true) {
            showError("已有任务正在执行，请先等待或取消")
            return
        }
        cancelRequested = false
        _state.update { it.copy(operation = OperationUi(title = title, total = total, running = true), error = null) }
        lateinit var job: Job
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            try {
                val finished = block { done, all ->
                    _state.update { s ->
                        val op = s.operation
                        if (op != null && op.running) s.copy(operation = op.copy(done = done.coerceAtMost(all), total = all)) else s
                    }
                }
                if (activeJob !== myJob) return@launch
                _state.update { it.copy(operation = finished.copy(running = false)) }
                if (!finished.cancelled) afterSuccess()
            } catch (c: CancellationException) {
                if (activeJob !== myJob) return@launch
                _state.update { s ->
                    s.copy(
                        importState = if (s.importState?.loading == true) null else s.importState,
                        operation = s.operation?.let { op ->
                            if (!op.running) op else op.copy(
                                running = false, cancelled = true,
                                summary = "已取消。已完成并提交的项目已保留；未处理项目未写入。"
                            )
                        }
                    )
                }
            } catch (t: Throwable) {
                if (activeJob !== myJob) return@launch
                _state.update { s ->
                    s.copy(
                        importState = s.importState?.let { review ->
                            if (review.loading || review.saving) review.copy(loading = false, saving = false) else review
                        },
                        operation = s.operation?.let { op ->
                            if (!op.running) op else op.copy(
                                running = false,
                                summary = "任务异常终止：${t.message ?: "未知错误"}。已提交的项目保留，可重试未完成项。"
                            )
                        },
                        error = s.error ?: "任务失败：${t.message ?: "未知错误"}"
                    )
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    private fun bulkUi(title: String, total: Int, outcome: LibraryRepository.BulkOutcome): OperationUi {
        val failed = outcome.failed
        val summary = buildString {
            append("成功 ${outcome.succeeded} 项")
            if (outcome.skipped > 0) append("，跳过 ${outcome.skipped} 项")
            if (failed.isNotEmpty()) append("，失败 ${failed.size} 项")
            if (outcome.cancelled) append("，已取消（剩余项目未处理）")
        }
        return OperationUi(
            title = title, running = false, total = total,
            done = (outcome.succeeded + outcome.skipped + failed.size).coerceAtMost(maxOf(total, outcome.succeeded + outcome.skipped + failed.size)),
            succeeded = outcome.succeeded, skipped = outcome.skipped, failures = failed,
            cancelled = outcome.cancelled, summary = summary
        )
    }

    private suspend fun activeSelectedIds(): List<String> {
        val selected = _state.value.selectedIds
        if (selected.isEmpty()) return emptyList()
        val activeIds = repo.allCards().filter { it.deletedAt == null }.map { it.id }.toSet()
        return selected.filter { it in activeIds }
    }

    // ------------------------- 批量重命名 / 标签 / 备注 -------------------------

    fun renameSelected(pattern: String, startIndex: Int, padding: Int, orderedIds: List<String>) {
        viewModelScope.launch {
            // 使用界面列表的稳定顺序，保证预览与执行逐项对应。
            val cards = orderedIds.distinct().mapNotNull { id -> repo.getCard(id) }.filter { it.deletedAt == null }
            if (cards.isEmpty()) { showError("请先选择要重命名的资料"); return@launch }
            val chosen = cards.map { it.id }.toSet()
            val reserved = repo.allCards().filter { it.deletedAt == null && it.id !in chosen }.map { it.name }
            val plan = BatchRenamePlanner.plan(
                items = cards.map { RenameItem(it.id, it.name) },
                pattern = pattern, startIndex = startIndex, padding = padding, reservedNames = reserved
            )
            if (plan.errors.isNotEmpty()) {
                showError("重命名计划有 ${plan.errors.size} 个问题：${plan.errors.first()}")
                return@launch
            }
            if (plan.updates.isEmpty()) { showError("没有需要重命名的资料"); return@launch }
            startOperation("批量重命名", plan.updates.size) { progress ->
                val outcome = repo.renameCards(plan.updates, { cancelRequested || !coroutineContext.isActive }, progress)
                bulkUi("批量重命名", plan.updates.size, outcome)
            }
        }
    }

    fun applyTagsSelected(tagNames: Set<String>, mode: TagBatchMode) {
        viewModelScope.launch {
            val ids = activeSelectedIds()
            if (ids.isEmpty()) { showError("请先选择资料"); return@launch }
            startOperation("批量标签（${mode.name}）", ids.size) { progress ->
                val outcome = repo.applyTagBatch(ids, tagNames, mode, { cancelRequested || !coroutineContext.isActive }, progress)
                bulkUi("批量标签", ids.size, outcome)
            }
        }
    }

    fun applyNotesSelected(text: String, mode: NotesBatchMode) {
        viewModelScope.launch {
            val ids = activeSelectedIds()
            if (ids.isEmpty()) { showError("请先选择资料"); return@launch }
            if (mode == NotesBatchMode.REPLACE && text.isBlank()) {
                showError("替换备注时请输入内容；如需清空请使用“清空备注”")
                return@launch
            }
            startOperation("批量备注（${mode.name}）", ids.size) { progress ->
                val outcome = repo.applyNotesBatch(ids, text, mode, { cancelRequested || !coroutineContext.isActive }, progress)
                bulkUi("批量备注", ids.size, outcome)
            }
        }
    }

    // ------------------------- 删除 / 回收站（均需 UI 明确确认） -------------------------

    /** 调用前 UI 必须展示数量与后果的确认对话框。 */
    fun moveSelectedToTrash() {
        viewModelScope.launch {
            val ids = activeSelectedIds()
            if (ids.isEmpty()) { showError("没有可移入回收站的资料"); return@launch }
            startOperation("移入回收站", ids.size, afterSuccess = {}) { progress ->
                val outcome = repo.moveToTrashBatch(ids, { cancelRequested || !coroutineContext.isActive }, progress)
                if (outcome.succeededIds.isNotEmpty()) {
                    val committed = outcome.succeededIds.toSet()
                    _state.update { s -> s.copy(selectedIds = s.selectedIds - committed) }
                }
                bulkUi("移入回收站", ids.size, outcome)
            }
        }
    }

    // ------------------------- 基于 SHA-256 的重复检测 -------------------------

    fun scanDuplicates() {
        if (activeJob?.isActive == true) { showError("已有任务正在执行"); return }
        cancelRequested = false
        _state.update { it.copy(duplicateState = DuplicateUiState(scanning = true), error = null) }
        lateinit var job: Job
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            try {
                val groups = repo.findDuplicateGroups(includeTrash = false)
                val names = repo.allCards().filter { it.deletedAt == null }.associate { it.id to it.name }
                if (activeJob !== myJob) return@launch
                _state.update { it.copy(duplicateState = DuplicateUiState(scanning = false, groups = groups, cardNames = names)) }
            } catch (c: CancellationException) {
                if (activeJob !== myJob) return@launch
                _state.update { it.copy(duplicateState = null) }
            } catch (t: Throwable) {
                if (activeJob !== myJob) return@launch
                _state.update { it.copy(duplicateState = DuplicateUiState(scanning = false, error = t.message ?: "重复检测失败")) }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    fun toggleDuplicateSelection(snapshotId: String) = _state.update { s ->
        val d = s.duplicateState ?: return@update s
        val next = if (snapshotId in d.selectedSnapshotIds) d.selectedSnapshotIds - snapshotId else d.selectedSnapshotIds + snapshotId
        s.copy(duplicateState = d.copy(selectedSnapshotIds = next))
    }

    fun clearDuplicateSelection() = _state.update { s ->
        s.copy(duplicateState = s.duplicateState?.copy(selectedSnapshotIds = emptySet()))
    }

    /** 只能处理用户在重复检测界面显式勾选的副本；UI 还会再次确认。 */
    fun moveSelectedDuplicatesToTrash() {
        viewModelScope.launch {
            val d = _state.value.duplicateState ?: return@launch
            val chosen = d.selectedSnapshotIds
            if (chosen.isEmpty()) { showError("未勾选任何副本；疑似重复文件不会被自动删除"); return@launch }
            val groups = d.groups
            val cardIds = groups.flatMap { it.occurrences }.filter { it.snapshotId in chosen }.map { it.cardId }.distinct()
            if (cardIds.isEmpty()) { showError("所选副本已不存在"); return@launch }
            startOperation("将所选重复副本移入回收站", cardIds.size) { progress ->
                val outcome = repo.moveToTrashBatch(cardIds, { cancelRequested || !coroutineContext.isActive }, progress)
                _state.update { s ->
                    val cur = s.duplicateState ?: return@update s
                    val removedCards = outcome.succeededIds.toSet()
                    val removedSnapshots = cur.groups.flatMap { it.occurrences }
                        .filter { it.cardId in removedCards }
                        .map { it.snapshotId }.toSet()
                    cur.copy(
                        selectedSnapshotIds = cur.selectedSnapshotIds - removedSnapshots,
                        groups = cur.groups.mapNotNull { g ->
                            val left = g.occurrences.filterNot { it.cardId in removedCards }
                            if (left.size > 1) g.copy(occurrences = left) else null
                        }
                    ).let { s.copy(duplicateState = it) }
                }
                bulkUi("重复副本移入回收站", cardIds.size, outcome)
            }
        }
    }

    // ------------------------- 批量导入：只读校验 + 人工确认 -------------------------

    fun reviewImportUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (activeJob?.isActive == true || _state.value.importState?.loading == true) {
            showError("请等待当前任务结束或先取消")
            return
        }
        cancelRequested = false
        _state.update { it.copy(importState = ImportReviewState(loading = true, total = uris.size), error = null) }
        lateinit var job: Job
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            try {
                val context = getApplication<Application>()
                val cards = repo.allCards().filter { it.deletedAt == null }
                val cardNames = cards.associate { it.id to it.name }
                val activeIds = cardNames.keys
                val hashToNames = LinkedHashMap<String, MutableList<String>>()
                repo.allSnapshots().filter { it.cardId in activeIds && it.sha256.isNotBlank() }.forEach { snap ->
                    hashToNames.getOrPut(snap.sha256.lowercase(Locale.ROOT)) { ArrayList() }
                        .add(cardNames[snap.cardId] ?: "未命名资料")
                }
                val entries = ArrayList<ImportReviewEntry>(uris.size)
                var done = 0
                for (uri in uris) {
                    coroutineContext.ensureActive()
                    if (cancelRequested) break
                    val displayName = withContext(Dispatchers.IO) { queryDisplayName(context, uri) } ?: "未命名文件"
                    val declared = withContext(Dispatchers.IO) { queryDeclaredSize(context, uri) }
                    val review = if (declared != null && declared > BulkImportAdmission.MAX_FILE_BYTES) {
                        withContext(Dispatchers.Default) {
                            BulkImportAdmission.review(displayName, declared, null, hashToNames)
                        }
                    } else {
                        val read = withContext(Dispatchers.IO) {
                            readLimited(context, uri, BulkImportAdmission.MAX_FILE_BYTES)
                        }
                        when {
                            read.error != null -> withContext(Dispatchers.Default) {
                                BulkImportAdmission.review(displayName, declared ?: -1L, null, hashToNames, readError = read.error)
                            }
                            read.tooLarge -> withContext(Dispatchers.Default) {
                                BulkImportAdmission.review(displayName, BulkImportAdmission.MAX_FILE_BYTES + 1L, null, hashToNames)
                            }
                            else -> {
                                val bytes = read.bytes
                                withContext(Dispatchers.Default) {
                                    BulkImportAdmission.review(displayName, bytes?.size?.toLong() ?: 0L, bytes, hashToNames)
                                }.also { result ->
                                    if (result.canSave && result.sha256 != null) {
                                        hashToNames.getOrPut(result.sha256.lowercase(Locale.ROOT)) { ArrayList() }.add(result.displayName)
                                    }
                                }
                            }
                        }
                    }
                    entries += ImportReviewEntry(uri, review)
                    done++
                    _state.update { s ->
                        val cur = s.importState ?: return@update s
                        s.copy(importState = cur.copy(done = done, entries = entries.toList()))
                    }
                }
                if (activeJob !== myJob) return@launch
                _state.update { s ->
                    val cur = s.importState ?: return@update s
                    s.copy(importState = cur.copy(loading = false, done = done, entries = entries.toList()))
                }
            } catch (c: CancellationException) {
                if (activeJob !== myJob) return@launch
                _state.update { it.copy(importState = null) }
            } catch (t: Throwable) {
                if (activeJob !== myJob) return@launch
                _state.update { s ->
                    s.copy(importState = s.importState?.copy(loading = false), error = "读取导入文件失败：${t.message ?: "未知错误"}")
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    /**
     * 用户明确确认后才保存被选中的 READY 项目。保存前重新读取并校验摘要，
     * 防止在审阅与确认之间文件被替换或已有相同内容被导入。
     */
    fun confirmImport(selectedIndices: Set<Int>) {
        val importState = _state.value.importState ?: return
        if (importState.loading || importState.saving) return
        if (activeJob?.isActive == true) { showError("已有任务正在执行"); return }
        val chosen = importState.entries.filterIndexed { i, e -> i in selectedIndices && e.review.canSave }
        if (chosen.isEmpty()) { showError("未勾选任何通过校验的文件；请至少选择一项"); return }
        _state.update { s -> s.copy(importState = s.importState?.copy(saving = true)) }
        val context = getApplication<Application>()
        startOperation("批量导入保存", chosen.size) { progress ->
            val failures = ArrayList<String>()
            var succeeded = 0
            var done = 0
            for (entry in chosen) {
                if (cancelRequested) break
                coroutineContext.ensureActive()
                val name = entry.review.displayName
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        val read = readLimited(context, entry.uri, BulkImportAdmission.MAX_FILE_BYTES)
                        when {
                            read.error != null -> throw IllegalStateException(read.error)
                            read.tooLarge -> throw IllegalStateException("文件超过导入上限")
                            else -> read.bytes ?: throw IllegalStateException("读取结果为空")
                        }
                    }
                    // 复核当前数据库：防止其他界面刚刚导入同一内容。
                    val allCards = repo.allCards().filter { it.deletedAt == null }
                    val cardNames = allCards.associate { it.id to it.name }
                    val hashToNames = LinkedHashMap<String, MutableList<String>>()
                    repo.allSnapshots().filter { it.cardId in cardNames && it.sha256.isNotBlank() }.forEach { snap ->
                        hashToNames.getOrPut(snap.sha256.lowercase(Locale.ROOT)) { ArrayList() }
                            .add(cardNames[snap.cardId] ?: "未命名资料")
                    }
                    val again = withContext(Dispatchers.Default) {
                        BulkImportAdmission.review(name, bytes.size.toLong(), bytes, hashToNames)
                    }
                    if (!again.canSave) {
                        failures += "$name：${again.message}"
                    } else {
                        val cardName = name.substringBeforeLast('.').ifBlank { name }.take(80)
                        val created = repo.createCard(name = cardName, notes = "批量导入：$name", folderId = null)
                        var committed = false
                        try {
                            when (val write = repo.addSnapshotFromBytes(
                                cardId = created.id, bytes = bytes, source = SnapshotSource.IMPORT_FILE,
                                note = "批量导入 $name", originalName = name
                            )) {
                                is SnapshotWriteResult.Created -> { committed = true; succeeded++ }
                                is SnapshotWriteResult.Duplicate -> failures += "$name：相同内容已存在，未重复保存"
                                is SnapshotWriteResult.Failed -> failures += "$name：${write.reason}"
                            }
                        } finally {
                            if (!committed) {
                                // 回滚本次刚创建且未成功写入快照的空资料，不触碰任何既有资料。
                                runCatching { repo.purgeCard(created.id) }
                            }
                        }
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    failures += "$name：${t.message ?: "保存失败"}"
                }
                done++
                progress(done, chosen.size)
            }
            val cancelled = cancelRequested || done < chosen.size
            val summary = buildString {
                append("成功保存 $succeeded 项")
                if (failures.isNotEmpty()) append("，失败 ${failures.size} 项")
                if (cancelled) append("，已取消（未处理项目未保存）")
            }
            // 取消或存在失败时保留原审阅列表与计数，供用户检查后重试；仅全部成功才关闭审阅。
            if (cancelled || failures.isNotEmpty()) {
                _state.update { s -> s.copy(importState = s.importState?.copy(saving = false)) }
            } else {
                _state.update { it.copy(importState = null) }
            }
            OperationUi(
                title = "批量导入保存", running = false, total = chosen.size, done = done,
                succeeded = succeeded, failures = failures, cancelled = cancelled, summary = summary
            )
        }
    }

    // ------------------------- 批量导出 ZIP -------------------------

    /** 使用系统文件选择器返回的目标 URI 写出选中资料的快照。 */
    fun exportSelectedTo(uri: Uri) {
        viewModelScope.launch {
            val ids = activeSelectedIds()
            if (ids.isEmpty()) { showError("请先选择要导出的资料"); return@launch }
            val snaps = ids.flatMap { repo.snapshotsOf(it) }
            if (snaps.isEmpty()) { showError("所选资料没有可导出的快照"); return@launch }
            startOperation("批量导出 ZIP", snaps.size) { progress ->
                val context = getApplication<Application>()
                val outcome = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    try {
                        val out = resolver.openOutputStream(uri, "w") ?: throw IllegalStateException("无法打开目标文件")
                        out.use { stream ->
                            repo.exportSnapshotsZip(snaps, stream, { cancelRequested || !coroutineContext.isActive }, progress)
                        }
                    } catch (t: Throwable) {
                        // 写入中断/异常同样清理半成品 ZIP，避免遗留看似完整的导出文件。
                        runCatching { resolver.delete(uri, null, null) }
                        throw t
                    }
                }
                if (outcome.cancelled) {
                    // 取消后尽力删除半成品；若提供方不允许删除，明确提示用户手工移除空文件。
                    val deleted = runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
                    OperationUi(
                        title = "批量导出 ZIP", running = false, total = snaps.size, done = outcome.exported + outcome.failed.size,
                        succeeded = outcome.exported, failures = outcome.failed, cancelled = true,
                        summary = "已取消导出。" + if (deleted) "不完整的 ZIP 已删除。" else "系统未删除目标文件，请手动移除不完整文件。"
                    )
                } else {
                    OperationUi(
                        title = "批量导出 ZIP", running = false, total = snaps.size, done = outcome.exported + outcome.failed.size,
                        succeeded = outcome.exported, failures = outcome.failed, cancelled = false,
                        summary = "已导出 ${outcome.exported} 个快照（${outcome.bytesWritten} 字节）" + if (outcome.failed.isNotEmpty()) "，${outcome.failed.size} 项失败" else ""
                    )
                }
            }
        }
    }

    // ------------------------- 只读 SAF 辅助 -------------------------

    private data class LimitedRead(val bytes: ByteArray? = null, val tooLarge: Boolean = false, val error: String? = null)

    private fun readLimited(context: Application, uri: Uri, maxBytes: Int): LimitedRead {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return LimitedRead(error = "无法打开输入流")
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    total += read
                    if (total > maxBytes) return LimitedRead(tooLarge = true)
                    out.write(buffer, 0, read)
                }
                LimitedRead(bytes = out.toByteArray())
            }
        } catch (t: Throwable) {
            LimitedRead(error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun queryDeclaredSize(context: Application, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it >= 0 } else null
        }
    }.getOrNull()
}
