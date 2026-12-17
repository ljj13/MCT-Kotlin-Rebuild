package de.syss.MifareClassicTool.editor.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.domain.DataInspector
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditResult
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import de.syss.MifareClassicTool.editor.domain.EditorSearch
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSession
import de.syss.MifareClassicTool.editor.domain.EditorStructure
import de.syss.MifareClassicTool.editor.domain.EditorStructureBuilder
import de.syss.MifareClassicTool.editor.domain.SearchMode
import de.syss.MifareClassicTool.editor.domain.SearchResult
import de.syss.MifareClassicTool.editor.draft.EditorDraft
import de.syss.MifareClassicTool.editor.draft.EditorDraftMeta
import de.syss.MifareClassicTool.editor.draft.EditorDraftStore
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.files.Hashing
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** 编辑器面板（底部 sheet）。 */
enum class EditorPanel { NONE, SEARCH, STRUCTURE, JUMP, HISTORY, INSPECTOR }

/** 保存目标。 */
sealed class EditorSaveTarget {
    data object NewLibrarySnapshot : EditorSaveTarget()
    data object NewFile : EditorSaveTarget()
    data class OverwriteSource(val path: String) : EditorSaveTarget()
}

data class EditorUiState(
    val session: EditorSession? = null,
    val title: String = "",
    val sourcePath: String? = null,
    val draftId: String? = null,
    val revision: Int = 0,
    val selection: EditorSelection? = null,
    val rangeAnchor: Int? = null,
    val panel: EditorPanel = EditorPanel.NONE,
    val searchQuery: String = "",
    val searchMode: SearchMode = SearchMode.HEX,
    val searchResult: SearchResult? = null,
    val searchIndex: Int = -1,
    val inspection: DataInspector.Inspection? = null,
    val revealSensitive: Boolean = false,
    val sourceSha256: String? = null,
    val sourceConflict: Boolean = false,
    val structure: EditorStructure? = null,
    val message: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
    val libraryCardId: String? = null,
    val librarySnapshotId: String? = null,
    val librarySnapshotLocked: Boolean = false,
    val drafts: List<EditorDraftMeta> = emptyList(),
    val showDraftPicker: Boolean = false,
    val showExitConfirm: Boolean = false,
    val showTrailerConfirm: Boolean = false
) {
    val document: EditorDocument? get() = session?.document
    val dirty: Boolean get() = session?.isDirty == true
    val readOnly: Boolean get() = session?.readOnly ?: true
    val canUndo: Boolean get() = session?.canUndo == true
    val canRedo: Boolean get() = session?.canRedo == true
    val allowTrailerEdit: Boolean get() = session?.allowTrailerEdit == true
    val canEdit: Boolean get() = !readOnly
}

/**
 * P21 专业编辑器 ViewModel。
 *
 * 单向数据流：UI 只发意图，状态由本类产生；所有文件 IO 在 [Dispatchers.IO]。
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    // 计算属性不形成 Context 字段；AndroidViewModel 本身已持有 Application。
    private val context: Context get() = getApplication<Application>().applicationContext
    private val draftStore = EditorDraftStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var draftId: String? = null
    private var lastAutosave = 0L
    private var searchJob: Job? = null

    var state by mutableStateOf(EditorUiState())
        private set

    // ------------------------------------------------------------------
    // 打开 / 草稿
    // ------------------------------------------------------------------

    fun openFromLines(
        lines: Array<String>,
        title: String,
        sourcePath: String? = null,
        readOnly: Boolean = false,
        libraryCardId: String? = null,
        librarySnapshotId: String? = null,
        existingDraft: EditorDraft? = null
    ) {
        scope.launch {
            state = state.copy(busy = true, error = null)
            val loaded = withContext(Dispatchers.IO) {
                if (existingDraft != null) {
                    runCatching { DumpDocumentCodec.parse(existingDraft.lines.toTypedArray()) }
                        .getOrElse { DumpDocumentCodec.parse(lines) }
                } else {
                    DumpDocumentCodec.parse(lines)
                }
            }
            val effectiveSourcePath = existingDraft?.sourcePath ?: sourcePath
            val currentSourceSha = withContext(Dispatchers.IO) {
                effectiveSourcePath?.let { path ->
                    runCatching { Hashing.sha256(File(path)) }.getOrNull()
                }
            }
            val conflict = existingDraft?.sourceSha256 != null &&
                currentSourceSha != null &&
                existingDraft.sourceSha256 != currentSourceSha
            draftId = existingDraft?.id ?: UUID.randomUUID().toString()
            val session = EditorSession(
                initial = loaded,
                readOnly = readOnly,
                allowTrailerEdit = false
            )
            val selection = existingDraft?.selection ?: firstEditableSelection(loaded)
            state = state.copy(
                session = session,
                title = existingDraft?.title ?: title,
                sourcePath = existingDraft?.sourcePath ?: sourcePath,
                draftId = draftId,
                selection = selection,
                inspection = inspectionOf(session, selection),
                libraryCardId = libraryCardId,
                librarySnapshotId = librarySnapshotId,
                librarySnapshotLocked = readOnly && librarySnapshotId != null,
                sourceSha256 = currentSourceSha,
                sourceConflict = conflict,
                revealSensitive = false,
                revision = state.revision + 1,
                busy = false,
                panel = EditorPanel.NONE,
                message = when {
                    conflict -> "源文件在草稿创建后已被外部修改：请核对内容后再决定是否保存"
                    session.readOnly -> "历史快照以只读模式打开，可另存为新版本"
                    else -> null
                }
            )
        }
    }

    fun openDraftList() {
        scope.launch {
            val drafts = withContext(Dispatchers.IO) { draftStore.list() }
            state = state.copy(drafts = drafts, showDraftPicker = true)
        }
    }

    fun dismissDraftList() {
        state = state.copy(showDraftPicker = false)
    }

    fun discardDraft(id: String) {
        scope.launch {
            withContext(Dispatchers.IO) { draftStore.delete(id) }
            val drafts = withContext(Dispatchers.IO) { draftStore.list() }
            state = state.copy(drafts = drafts, message = "草稿已删除")
        }
    }

    fun setMessage(message: String?) {
        state = state.copy(message = message, error = null)
    }

    fun setError(error: String?) {
        state = state.copy(error = error)
    }

    // ------------------------------------------------------------------
    // 选区
    // ------------------------------------------------------------------

    fun select(position: Int, extend: Boolean = false) {
        val session = state.session ?: return
        val document = session.document
        if (position !in 0 until document.blocks.size * 16) return
        val current = state.selection
        val anchor = state.rangeAnchor
        val selection = if (extend && current != null && anchor == null) {
            EditorSelection(current.first, position)
        } else if (extend && anchor != null) {
            EditorSelection(anchor, position)
        } else {
            EditorSelection(position, position)
        }
        state = state.copy(
            selection = selection,
            inspection = inspectionOf(session, selection),
            revision = state.revision + 1
        )
    }

    fun toggleRangeAnchor() {
        val selection = state.selection ?: return
        state = state.copy(
            rangeAnchor = if (state.rangeAnchor == null) selection.first else null,
            message = if (state.rangeAnchor == null) "范围选择已开启：再次点击字节选定终点" else null
        )
    }

    fun setSelection(selection: EditorSelection) {
        val session = state.session ?: return
        state = state.copy(
            selection = selection,
            inspection = inspectionOf(session, selection),
            revision = state.revision + 1
        )
    }

    fun selectAllEditable() {
        val session = state.session ?: return
        val doc = session.document
        val first = doc.blocks.indexOfFirst { session.editable(it.ordinal, 0) }
        if (first < 0) {
            state = state.copy(error = "当前没有可编辑的字节")
            return
        }
        val start = EditorPosition.pack(first, 0)
        var last = doc.blocks.lastIndex
        while (last >= first && !session.editable(last, 15)) last--
        if (last < first) last = first
        setSelection(EditorSelection(start, EditorPosition.pack(last, 15)))
    }

    fun moveSelection(delta: Int) {
        val session = state.session ?: return
        val selection = state.selection ?: return
        val max = session.document.blocks.size * 16 - 1
        val target = (selection.last + delta).coerceIn(0, max)
        select(target)
    }

    // ------------------------------------------------------------------
    // 编辑
    // ------------------------------------------------------------------

    fun applyHexInput(text: String): Boolean {
        val session = state.session ?: return false
        val selection = state.selection ?: return false
        val bytes = DumpDocumentCodec.parseHexOrNull(text)
        if (bytes == null || bytes.isEmpty()) {
            state = state.copy(error = "请输入合法的十六进制（偶数位，如 0AFF）")
            return false
        }
        val result = session.applyBytes(selection, bytes, "十六进制输入")
        return handleEditResult(result)
    }

    fun applyFill(value: String): Boolean {
        val session = state.session ?: return false
        val selection = state.selection ?: return false
        val bytes = DumpDocumentCodec.parseHexOrNull(value)
        if (bytes == null || bytes.size != 1) {
            state = state.copy(error = "填充值必须是 1 个字节（2 位十六进制）")
            return false
        }
        val filled = ByteArray(selection.length) { bytes[0] }
        return handleEditResult(session.applyBytes(selection, filled, "填充选区"))
    }

    fun applyBytesDirect(bytes: ByteArray, label: String): Boolean {
        val session = state.session ?: return false
        val selection = state.selection ?: return false
        return handleEditResult(session.applyBytes(selection, bytes, label))
    }

    private fun handleEditResult(result: EditResult): Boolean {
        return when (result) {
            is EditResult.Rejected -> {
                state = state.copy(error = result.reason)
                false
            }
            is EditResult.Applied -> {
                val session = state.session ?: return false
                state = state.copy(
                    inspection = inspectionOf(session, state.selection),
                    structure = null,
                    revision = state.revision + 1,
                    error = null
                )
                true
            }
        }
    }

    fun undo() {
        val session = state.session ?: return
        if (session.undo()) {
            state = state.copy(
                inspection = inspectionOf(session, state.selection),
                structure = null,
                revision = state.revision + 1
            )
        }
    }

    fun redo() {
        val session = state.session ?: return
        if (session.redo()) {
            state = state.copy(
                inspection = inspectionOf(session, state.selection),
                structure = null,
                revision = state.revision + 1
            )
        }
    }

    fun revertToOpening() {
        val session = state.session ?: return
        if (session.revertToBaseline()) {
            state = state.copy(
                inspection = inspectionOf(session, state.selection),
                structure = null,
                revision = state.revision + 1,
                message = "已恢复到上次保存的状态（可撤销）"
            )
        } else {
            state = state.copy(message = "内容与初始状态一致")
        }
    }

    fun toggleReadOnly() {
        val session = state.session ?: return
        if (state.librarySnapshotLocked && !session.readOnly) {
            state = state.copy(error = "历史快照必须保持只读")
            return
        }
        session.readOnly = !session.readOnly
        state = state.copy(
            revision = state.revision + 1,
            message = if (session.readOnly) "已切换为只读" else "已切换为可编辑"
        )
    }

    fun requestTrailerEdit() {
        val session = state.session ?: return
        if (!session.allowTrailerEdit) {
            state = state.copy(showTrailerConfirm = true)
            return
        }
        session.allowTrailerEdit = false
        state = state.copy(revision = state.revision + 1, message = "扇区 trailer 已恢复只读")
    }

    fun confirmTrailerEdit() {
        val session = state.session ?: return
        session.allowTrailerEdit = true
        state = state.copy(
            showTrailerConfirm = false,
            revision = state.revision + 1,
            message = "扇区 trailer 已解锁：修改密钥/访问条件可能破坏文件语义"
        )
    }

    fun dismissTrailerConfirm() {
        state = state.copy(showTrailerConfirm = false)
    }

    // ------------------------------------------------------------------
    // 搜索 / 定位 / 面板
    // ------------------------------------------------------------------

    fun openPanel(panel: EditorPanel) {
        val session = state.session ?: return
        state = state.copy(
            panel = panel,
            structure = if (panel == EditorPanel.STRUCTURE) {
                state.structure ?: EditorStructureBuilder.build(session.document)
            } else state.structure
        )
    }

    fun closePanel() {
        state = state.copy(panel = EditorPanel.NONE)
    }

    fun toggleRevealSensitive() {
        val session = state.session ?: return
        val reveal = !state.revealSensitive
        state = state.copy(revealSensitive = reveal)
        state = state.copy(
            inspection = inspectionOf(session, state.selection),
            message = if (reveal) "敏感字段已显示（仅本机界面，不写入日志）" else "敏感字段已遮蔽"
        )
    }

    fun inspectionText(): String = state.inspection?.toText() ?: ""

    /**
     * 搜索输入防抖：输入变化时立即刷新查询文本，250ms 静止后执行搜索并选中首个命中。
     */
    fun scheduleSearch(query: String, mode: SearchMode = state.searchMode) {
        searchJob?.cancel()
        state = state.copy(searchQuery = query, searchMode = mode)
        if (query.isBlank()) {
            state = state.copy(searchResult = null, searchIndex = -1)
            return
        }
        searchJob = scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val session = state.session ?: return@launch
            if (state.searchQuery != query) return@launch
            val result = EditorSearch.search(session.document, query, mode)
            state = state.copy(
                searchResult = result,
                searchIndex = if (result.hits.isNotEmpty()) 0 else -1
            )
            if (result.hits.isNotEmpty()) select(result.hits[0].position)
        }
    }

    fun setSearchQuery(query: String, mode: SearchMode = state.searchMode) {
        searchJob?.cancel()
        val session = state.session ?: return
        val result = if (query.isBlank()) null else EditorSearch.search(session.document, query, mode)
        state = state.copy(
            searchQuery = query,
            searchMode = mode,
            searchResult = result,
            searchIndex = if (result?.hits?.isNotEmpty() == true) 0 else -1
        )
        if (result?.hits?.isNotEmpty() == true) {
            val hit = result.hits[0]
            select(hit.position)
        }
    }

    fun nextHit(delta: Int) {
        val result = state.searchResult ?: return
        if (result.hits.isEmpty()) return
        val index = ((state.searchIndex + delta) % result.hits.size + result.hits.size) % result.hits.size
        val hit = result.hits[index]
        state = state.copy(searchIndex = index)
        val session = state.session
        val selection = EditorSelection(hit.position, hit.position + hit.length - 1)
        state = state.copy(
            selection = selection,
            inspection = if (session != null) inspectionOf(session, selection) else null,
            revision = state.revision + 1
        )
    }

    fun jumpToOffset(offset: Int): Boolean {
        val session = state.session ?: return false
        val max = session.document.blocks.size * 16 - 1
        if (offset !in 0..max) {
            state = state.copy(error = "偏移超出范围（0 – $max）")
            return false
        }
        select(offset)
        state = state.copy(panel = EditorPanel.NONE)
        return true
    }

    fun jumpToBlock(blockNumber: Int): Boolean {
        val session = state.session ?: return false
        val block = session.document.blocks.getOrNull(blockNumber)
        if (block == null) {
            state = state.copy(error = "块号超出范围")
            return false
        }
        select(EditorPosition.pack(blockNumber, 0))
        state = state.copy(panel = EditorPanel.NONE)
        return true
    }

    fun jumpToSector(sectorNumber: Int): Boolean {
        val session = state.session ?: return false
        val sector = session.document.sectorOf(sectorNumber)
        if (sector == null) {
            state = state.copy(error = "扇区不存在")
            return false
        }
        val ordinal = sector.blocks.first().ordinal
        select(EditorPosition.pack(ordinal, 0))
        state = state.copy(panel = EditorPanel.NONE)
        return true
    }

    // ------------------------------------------------------------------
    // 保存
    // ------------------------------------------------------------------

    fun autosaveIfNeeded() {
        val session = state.session ?: return
        val id = draftId ?: return
        if (!session.isDirty) return
        val now = System.currentTimeMillis()
        if (now - lastAutosave < AUTOSAVE_INTERVAL_MS) return
        lastAutosave = now
        val draft = EditorDraft(
            id = id,
            title = state.title,
            sourcePath = state.sourcePath,
            sourceSha256 = state.sourceSha256,
            updatedAt = now,
            readOnly = session.readOnly,
            selection = state.selection,
            lines = session.document.toLines().toList(),
            dirty = session.isDirty
        )
        persistenceScope.launch {
            val saved = runCatching { draftStore.save(draft) }.getOrDefault(false)
            if (!saved) {
                scope.launch {
                    state = state.copy(error = context.getString(R.string.p23_ed_draft_save_failed))
                }
            }
        }
    }

    fun requestExit() {
        val session = state.session ?: return
        if (session.isDirty) {
            state = state.copy(showExitConfirm = true)
            return
        }
        cleanupDraft()
    }

    fun dismissExit() {
        state = state.copy(showExitConfirm = false)
    }

    fun confirmExitDiscard() {
        val id = draftId
        state = state.copy(showExitConfirm = false)
        if (id != null) {
            persistenceScope.launch { draftStore.delete(id) }
        }
    }

    private fun cleanupDraft() {
        val id = draftId ?: return
        persistenceScope.launch { draftStore.delete(id) }
    }

    fun exportTo(uri: Uri) {
        if (state.busy) return
        val session = state.session ?: return
        state = state.copy(busy = true, error = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = session.document.toLines().joinToString("\n") + "\n"
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开目标文件")
                }
            }
            if (result.isSuccess) {
                session.markSaved()
                markSavedState("已保存到所选文件")
            } else {
                state = state.copy(busy = false, error = "保存失败：${result.exceptionOrNull()?.message}")
            }
        }
    }

    fun saveToLibrary(note: String) {
        if (state.busy) return
        val session = state.session ?: return
        val cardId = state.libraryCardId
        if (cardId == null) {
            state = state.copy(error = "该文档不在资料库中，无法创建版本")
            return
        }
        state = state.copy(busy = true, error = null)
        scope.launch {
            val text = session.document.toLines().joinToString("\n") + "\n"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val db = LibraryDatabaseProvider.get(context)
                    val repository = LibraryRepository(context, db)
                    repository.addSnapshotFromText(cardId, text, SnapshotSource.SAVE_VERSION, note)
                }
            }
            val write = result.getOrNull()
            when (write) {
                is SnapshotWriteResult.Created -> {
                    session.markSaved()
                    markSavedState("已保存为新版本（${write.snapshot.id.take(8)}）")
                }
                is SnapshotWriteResult.Duplicate -> {
                    session.markSaved()
                    state = state.copy(
                        busy = false,
                        message = "内容与历史版本完全相同，未创建重复版本"
                    )
                    state = state.copy(revision = state.revision + 1)
                }
                is SnapshotWriteResult.Failed -> {
                    state = state.copy(busy = false, error = "保存失败：${write.reason}")
                }
                null -> {
                    state = state.copy(
                        busy = false,
                        error = "保存失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    private fun markSavedState(message: String) {
        state = state.copy(
            busy = false,
            message = message,
            structure = null,
            revision = state.revision + 1,
            librarySnapshotLocked = false
        )
        cleanupDraft()
    }

    fun saveSourceFile(path: String) {
        if (state.busy) return
        val session = state.session ?: return
        state = state.copy(busy = true, error = null)
        scope.launch {
            val text = session.document.toLines().joinToString("\n") + "\n"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path)
                    de.syss.MifareClassicTool.library.files.AtomicFileStore.write(file) { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    }.let { if (!it.ok) error(it.error ?: "写入失败") }
                }
            }
            if (result.isSuccess) {
                session.markSaved()
                state = state.copy(
                    sourceSha256 = Hashing.sha256(text.toByteArray(Charsets.UTF_8)),
                    sourceConflict = false
                )
                markSavedState("已保存到原文件")
            } else {
                state = state.copy(busy = false, error = "保存失败：${result.exceptionOrNull()?.message}")
            }
        }
    }

    // ------------------------------------------------------------------

    private fun inspectionOf(session: EditorSession, selection: EditorSelection?): DataInspector.Inspection? {
        if (selection == null) return null
        val cap = DataInspector.MAX_INSPECT_BYTES
        val capped = if (selection.length > cap) {
            EditorSelection(selection.first, selection.first + cap - 1)
        } else {
            selection
        }
        val bytes = session.bytesOf(capped) ?: return null
        val mask = if (state.revealSensitive) {
            null
        } else {
            DataInspector.sensitiveMask(session.document, capped.first, capped.last)
        }
        return DataInspector.inspect(bytes, mask)
    }

    private fun firstEditableSelection(document: EditorDocument): EditorSelection {
        val ordinal = document.blocks.indexOfFirst { it.isRead && !it.isManufacturer && !it.isTrailer }
        val safe = if (ordinal >= 0) ordinal else document.blocks.indexOfFirst { it.isRead }
        if (safe < 0) return EditorSelection(0, 0)
        return EditorSelection(EditorPosition.pack(safe, 0), EditorPosition.pack(safe, 0))
    }

    override fun onCleared() {
        val session = state.session
        val id = draftId
        if (session != null && id != null && session.isDirty) {
            val draft = EditorDraft(
                id = id,
                title = state.title,
                sourcePath = state.sourcePath,
                sourceSha256 = state.sourceSha256,
                updatedAt = System.currentTimeMillis(),
                readOnly = session.readOnly,
                selection = state.selection,
                lines = session.document.toLines().toList(),
                dirty = true
            )
            // 不在主线程 onCleared() 同步写盘；交给进程级 IO 作用域收尾。
            // 单并发调度保证最后一次草稿保存按启动顺序落盘。
            scope.cancel()
            persistenceScope.launch {
                runCatching { draftStore.save(draft) }
            }
        } else {
            scope.cancel()
        }
        super.onCleared()
    }

    companion object {
        private const val AUTOSAVE_INTERVAL_MS = 8_000L
        private const val SEARCH_DEBOUNCE_MS = 250L

        /** 仅用于退出后收尾的轻量草稿写入/清理，不持有 Activity 或 ViewModel。 */
        @OptIn(ExperimentalCoroutinesApi::class)
        private val persistenceScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO.limitedParallelism(1)
        )
    }
}
