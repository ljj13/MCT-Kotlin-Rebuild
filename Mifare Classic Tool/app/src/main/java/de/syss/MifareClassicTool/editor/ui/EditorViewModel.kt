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
import de.syss.MifareClassicTool.editor.domain.EditorLibrarySaveOutcome
import de.syss.MifareClassicTool.editor.domain.EditorOpenPolicy
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import de.syss.MifareClassicTool.editor.domain.EditorSearch
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSession
import de.syss.MifareClassicTool.editor.domain.EditorSavePolicy
import de.syss.MifareClassicTool.editor.domain.EditorSourceKind
import de.syss.MifareClassicTool.editor.domain.EditorSourceWriteCheck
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
import de.syss.MifareClassicTool.ui.localizedAppContext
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
    /** P24：显式只读请求（区别于仅因历史快照而只读）；保存新版本时据此决定是否保留只读。 */
    val readOnlyRequested: Boolean = false,
    val sourceKind: EditorSourceKind? = null,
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

private sealed interface SourceSaveOutcome {
    data class Saved(val sha256: String) : SourceSaveOutcome
    data object Conflict : SourceSaveOutcome
    data class Failed(val reason: String) : SourceSaveOutcome
}

private data class DraftRestorePlan(
    val draft: EditorDraft,
    val cardId: String?,
    val snapshotId: String?,
    val readOnly: Boolean,
    val readOnlyRequested: Boolean,
    val librarySnapshotLocked: Boolean,
    val sourceKind: EditorSourceKind
)

/**
 * P21 专业编辑器 ViewModel。
 *
 * 单向数据流：UI 只发意图，状态由本类产生；所有文件 IO 在 [Dispatchers.IO]。
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    // 计算属性不形成 Context 字段；AndroidViewModel 本身已持有 Application。
    private val context: Context get() = getApplication<Application>().localizedAppContext()
    private val draftStore = EditorDraftStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var draftId: String? = null
    private var lastAutosave = 0L
    private var searchJob: Job? = null
    /** 用户确认「放弃并退出」后禁止 onStop/onCleared 把已删除的草稿重新写回。 */
    private var suppressDraftSave = false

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
        existingDraft: EditorDraft? = null,
        librarySnapshotLocked: Boolean = false,
        readOnlyRequested: Boolean = readOnly,
        sourceKind: EditorSourceKind? = null
    ) {
        scope.launch {
            searchJob?.cancel()
            suppressDraftSave = false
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
            val effectiveCardId = existingDraft?.cardId ?: libraryCardId
            val effectiveSnapshotId = existingDraft?.snapshotId ?: librarySnapshotId
            val lock = librarySnapshotLocked || existingDraft?.librarySnapshotLocked == true
            val effectiveReadOnly = EditorOpenPolicy.effectiveReadOnly(readOnly, lock)
            val currentSourceSha = withContext(Dispatchers.IO) {
                effectiveSourcePath?.let { path ->
                    val file = File(path)
                    if (file.isFile) runCatching { Hashing.sha256(file) }.getOrNull() else null
                }
            }
            // 有旧哈希时保留旧基线用于冲突检测；文件丢失（currentSourceSha == null）也算冲突。
            val baselineSha = existingDraft?.sourceSha256 ?: currentSourceSha
            val conflict = baselineSha != null && baselineSha != currentSourceSha
            draftId = existingDraft?.id ?: UUID.randomUUID().toString()
            lastAutosave = 0L
            val session = EditorSession(
                initial = loaded,
                readOnly = effectiveReadOnly,
                allowTrailerEdit = false,
                librarySnapshotLocked = lock
            )
            if (existingDraft?.dirty == true) {
                // 草稿内容尚未落回原文件/新快照：恢复后必须继续视为未保存更改。
                session.markRestoredDraftDirty()
            }
            val selection = existingDraft?.selection ?: firstEditableSelection(loaded)
            val effectiveSourceKind = sourceKind ?: existingDraft?.sourceKind ?: when {
                effectiveSnapshotId != null -> EditorSourceKind.SNAPSHOT
                effectiveSourcePath != null -> EditorSourceKind.FILE
                else -> EditorSourceKind.LINES
            }
            state = state.copy(revealSensitive = false)
            state = state.copy(
                session = session,
                title = existingDraft?.title?.takeIf { it.isNotBlank() } ?: title,
                sourcePath = effectiveSourcePath,
                sourceKind = effectiveSourceKind,
                draftId = draftId,
                selection = selection,
                rangeAnchor = null,
                inspection = inspectionOf(session, selection),
                libraryCardId = effectiveCardId,
                librarySnapshotId = effectiveSnapshotId,
                librarySnapshotLocked = lock,
                readOnlyRequested = readOnlyRequested,
                sourceSha256 = baselineSha,
                sourceConflict = conflict,
                searchQuery = "",
                searchResult = null,
                searchIndex = -1,
                structure = null,
                revision = state.revision + 1,
                busy = false,
                panel = EditorPanel.NONE,
                showDraftPicker = false,
                showExitConfirm = false,
                showTrailerConfirm = false,
                error = null,
                message = when {
                    conflict -> context.resources.getString(R.string.p24_ed_source_conflict_message)
                    session.readOnly && session.librarySnapshotLocked ->
                        context.resources.getString(R.string.p24_ed_history_snapshot_readonly)
                    session.readOnly -> context.resources.getString(R.string.p24_ed_read_only_opened)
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
            if (id == draftId && state.session?.isDirty == true) {
                state = state.copy(
                    message = context.resources.getString(R.string.p24_ed_error_active_draft_delete_blocked)
                )
                return@launch
            }
            withContext(Dispatchers.IO) { draftStore.delete(id) }
            val drafts = withContext(Dispatchers.IO) { draftStore.list() }
            state = state.copy(drafts = drafts, message = context.resources.getString(R.string.p24_ed_msg_draft_deleted))
        }
    }

    /**
     * P24：在当前 ViewModel 内恢复选中的草稿（不新开 Activity）。
     *
     * 先落盘当前未保存草稿，再载入目标草稿；若草稿记录来自资料库快照，则重新向仓库校验
     * 归属与当前版本，只有合法且非锁定的来源才允许继续编辑。
     */
    fun restoreDraft(targetDraftId: String) {
        if (state.busy) return
        scope.launch {
            state = state.copy(busy = true, error = null, showDraftPicker = false)
            val previousSession = state.session
            val previousId = draftId
            if (previousSession != null && previousId != null &&
                previousSession.isDirty && !suppressDraftSave
            ) {
                val currentDraft = buildDraft(previousId, System.currentTimeMillis(), previousSession)
                // 与后台 autosave 共用单并发持久化队列：先等待已经排队的旧版本落盘，
                // 再由最新的 currentDraft 覆盖，避免恢复草稿时被迟到的 autosave 回写旧内容。
                persistenceScope.launch {
                    runCatching { draftStore.save(currentDraft) }
                }.join()
            }
            val plan = withContext(Dispatchers.IO) {
                val target = draftStore.load(targetDraftId) ?: return@withContext null
                val kind = target.sourceKind ?: when {
                    target.snapshotId != null -> EditorSourceKind.SNAPSHOT
                    target.sourcePath != null -> EditorSourceKind.FILE
                    else -> EditorSourceKind.LINES
                }
                if (target.cardId != null && target.snapshotId != null) {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    val snapshot = repository.getSnapshot(target.snapshotId)
                    val card = repository.getCard(target.cardId)
                    val access = EditorOpenPolicy.resolveSnapshotAccess(
                        requestedCardId = target.cardId,
                        requestedSnapshotId = target.snapshotId,
                        snapshotCardId = snapshot?.cardId,
                        currentSnapshotId = card?.currentSnapshotId,
                        cardExists = card != null,
                        explicitReadOnly = target.readOnly,
                        explicitLocked = target.librarySnapshotLocked
                    )
                    if (access.allowed) {
                        DraftRestorePlan(
                            draft = target,
                            cardId = target.cardId,
                            snapshotId = target.snapshotId,
                            readOnly = access.readOnly,
                            readOnlyRequested = target.readOnly && access.isCurrent,
                            librarySnapshotLocked = access.librarySnapshotLocked,
                            sourceKind = EditorSourceKind.SNAPSHOT
                        )
                    } else {
                        // 关联快照已被删除或归属失效：保留正文，但断开资料库关联并只读打开。
                        DraftRestorePlan(
                            draft = target.copy(
                                cardId = null,
                                snapshotId = null,
                                librarySnapshotLocked = false
                            ),
                            cardId = null,
                            snapshotId = null,
                            readOnly = true,
                            readOnlyRequested = true,
                            librarySnapshotLocked = false,
                            sourceKind = EditorSourceKind.UNKNOWN
                        )
                    }
                } else {
                    val locked = target.librarySnapshotLocked
                    DraftRestorePlan(
                        draft = target,
                        cardId = target.cardId,
                        snapshotId = target.snapshotId,
                        readOnly = EditorOpenPolicy.effectiveReadOnly(target.readOnly, locked),
                        readOnlyRequested = target.readOnly,
                        librarySnapshotLocked = locked,
                        sourceKind = kind
                    )
                }
            }
            if (plan == null) {
                state = state.copy(
                    busy = false,
                    error = context.resources.getString(R.string.p24_ed_draft_not_found)
                )
                return@launch
            }
            openFromLines(
                lines = plan.draft.lines.toTypedArray(),
                title = plan.draft.title,
                sourcePath = plan.draft.sourcePath,
                readOnly = plan.readOnly,
                libraryCardId = plan.cardId,
                librarySnapshotId = plan.snapshotId,
                existingDraft = plan.draft,
                librarySnapshotLocked = plan.librarySnapshotLocked,
                readOnlyRequested = plan.readOnlyRequested,
                sourceKind = plan.sourceKind
            )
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
            message = if (state.rangeAnchor == null) context.resources.getString(R.string.p24_ed_msg_range_started) else null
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
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_no_editable_bytes))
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
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_invalid_hex))
            return false
        }
        val result = session.applyBytes(selection, bytes, context.resources.getString(R.string.p24_ed_edit_label_hex_input))
        return handleEditResult(result)
    }

    fun applyFill(value: String): Boolean {
        val session = state.session ?: return false
        val selection = state.selection ?: return false
        val bytes = DumpDocumentCodec.parseHexOrNull(value)
        if (bytes == null || bytes.size != 1) {
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_fill_one_byte))
            return false
        }
        val filled = ByteArray(selection.length) { bytes[0] }
        return handleEditResult(
            session.applyBytes(selection, filled, context.resources.getString(R.string.p24_ed_edit_label_fill_selection))
        )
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
                message = context.resources.getString(R.string.p24_ed_msg_reverted)
            )
        } else {
            state = state.copy(message = context.resources.getString(R.string.p24_ed_msg_unchanged))
        }
    }

    fun toggleReadOnly() {
        val session = state.session ?: return
        val target = !session.readOnly
        if (!session.setReadOnly(target)) {
            state = state.copy(
                revision = state.revision + 1,
                error = context.resources.getString(R.string.p24_ed_error_locked_read_only)
            )
            return
        }
        state = state.copy(
            revision = state.revision + 1,
            readOnlyRequested = session.readOnly,
            message = context.resources.getString(
                if (session.readOnly) R.string.p24_ed_msg_switched_read_only
                else R.string.p24_ed_msg_switched_editable
            )
        )
    }

    fun requestTrailerEdit() {
        val session = state.session ?: return
        if (!session.allowTrailerEdit) {
            state = state.copy(showTrailerConfirm = true)
            return
        }
        session.allowTrailerEdit = false
        state = state.copy(
            revision = state.revision + 1,
            message = context.resources.getString(R.string.p24_ed_msg_trailer_read_only)
        )
    }

    fun confirmTrailerEdit() {
        val session = state.session ?: return
        session.allowTrailerEdit = true
        state = state.copy(
            showTrailerConfirm = false,
            revision = state.revision + 1,
            message = context.resources.getString(R.string.p24_ed_msg_trailer_unlocked)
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
            message = context.resources.getString(
                if (reveal) R.string.p24_ed_msg_sensitive_revealed else R.string.p24_ed_msg_sensitive_masked
            )
        )
    }

    fun inspectionText(): String {
        val inspection = state.inspection ?: return ""
        val truncated = if (inspection.truncated) {
            context.resources.getString(R.string.p24_ed_inspect_truncated, DataInspector.MAX_INSPECT_BYTES)
        } else {
            ""
        }
        val sb = StringBuilder()
        sb.appendLine(context.resources.getString(R.string.p24_ed_inspect_length, inspection.byteLength, truncated))
        sb.appendLine("HEX: ${inspection.spacedHex}")
        sb.appendLine("ASCII: ${inspection.ascii}")
        sb.appendLine("Binary: ${inspection.binary}")
        for (field in inspection.fields) {
            val value = field.value ?: context.resources.getString(
                R.string.p24_ed_inspect_unavailable,
                localizedInspectionReason(field)
            )
            sb.appendLine("${field.label}: $value")
        }
        return sb.toString().trimEnd()
    }

    private fun localizedInspectionReason(field: DataInspector.Field): String =
        when (field.unavailableReasonCode) {
            DataInspector.UnavailableReason.INSUFFICIENT_BYTES ->
                context.resources.getString(R.string.p24_ed_reason_insufficient)
            DataInspector.UnavailableReason.MASKED ->
                context.resources.getString(R.string.p24_ed_reason_masked)
            DataInspector.UnavailableReason.NO_DATA ->
                context.resources.getString(R.string.p24_ed_reason_no_data)
            DataInspector.UnavailableReason.INVALID_UTF8 ->
                context.resources.getString(R.string.p24_ed_reason_invalid_utf8)
            null -> field.unavailableReason ?: context.resources.getString(R.string.p24_ed_reason_insufficient)
        }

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
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_offset_out_of_range, max))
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
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_block_out_of_range))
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
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_sector_not_found))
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

    /**
     * @param force 忽略 8 秒节流。Activity onStop 与退出确认会强制落盘，避免短时间内切后台丢草稿。
     */
    fun autosaveIfNeeded(force: Boolean = false) {
        val session = state.session ?: return
        val id = draftId ?: return
        if (!session.isDirty || suppressDraftSave) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAutosave < AUTOSAVE_INTERVAL_MS) return
        lastAutosave = now
        val draft = buildDraft(id, now, session)
        persistenceScope.launch {
            val saved = runCatching { draftStore.save(draft) }.getOrDefault(false)
            if (!saved) {
                scope.launch {
                    state = state.copy(error = context.resources.getString(R.string.p23_ed_draft_save_failed))
                }
            }
        }
    }

    /** 立即保存当前脏草稿（onStop / 即将跳转诊断、Diff2、资料库详情时调用）。 */
    fun autosaveNow() {
        autosaveIfNeeded(force = true)
    }

    fun requestExit() {
        val session = state.session ?: return
        if (session.isDirty) {
            autosaveIfNeeded(force = true)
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
        suppressDraftSave = true
        state = state.copy(showExitConfirm = false)
        if (id != null) {
            persistenceScope.launch { draftStore.delete(id) }
        }
    }

    private fun cleanupDraft() {
        val id = draftId ?: return
        persistenceScope.launch { draftStore.delete(id) }
    }

    private fun buildDraft(id: String, now: Long, session: EditorSession): EditorDraft = EditorDraft(
        id = id,
        title = state.title,
        sourcePath = state.sourcePath,
        sourceSha256 = state.sourceSha256,
        updatedAt = now,
        readOnly = session.readOnly,
        selection = state.selection,
        lines = session.document.toLines().toList(),
        dirty = session.isDirty,
        cardId = state.libraryCardId,
        snapshotId = state.librarySnapshotId,
        sourceKind = state.sourceKind,
        librarySnapshotLocked = session.librarySnapshotLocked || state.librarySnapshotLocked
    )

    private fun ensureSavable(session: EditorSession): Boolean {
        val gate = EditorSavePolicy.checkValidation(session.validation())
        if (gate.allowed) return true
        val detail = gate.blockingIssues.joinToString("; ") { it.message }.take(240)
        state = state.copy(
            error = context.resources.getString(R.string.p24_ed_error_validation_blocked, detail)
        )
        return false
    }

    private fun markSavedState(message: String) {
        state = state.copy(
            busy = false,
            message = message,
            error = null,
            structure = null,
            revision = state.revision + 1
        )
        cleanupDraft()
    }

    fun exportTo(uri: Uri) {
        if (state.busy) return
        val session = state.session ?: return
        if (!ensureSavable(session)) return
        state = state.copy(busy = true, error = null, message = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = session.document.toLines().joinToString("\n") + "\n"
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error(context.resources.getString(R.string.p24_ed_err_open_target_file))
                }
            }
            if (result.isSuccess) {
                session.markSaved()
                markSavedState(context.resources.getString(R.string.p24_ed_msg_saved_to_selected_file))
            } else {
                state = state.copy(
                    busy = false,
                    error = context.resources.getString(
                        R.string.p24_ed_err_save_failed,
                        result.exceptionOrNull()?.message.orEmpty()
                    )
                )
            }
        }
    }

    fun saveToLibrary(note: String) {
        if (state.busy) return
        val session = state.session ?: return
        val cardId = state.libraryCardId
        if (cardId == null) {
            state = state.copy(error = context.resources.getString(R.string.p24_ed_err_not_in_library))
            return
        }
        if (!ensureSavable(session)) return
        state = state.copy(busy = true, error = null, message = null)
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
                    val decision = EditorSavePolicy.decideLibrarySave(
                        EditorLibrarySaveOutcome.CREATED,
                        createdSnapshotId = write.snapshot.id
                    )
                    val wasLocked = session.librarySnapshotLocked || state.librarySnapshotLocked
                    val requestedReadOnly = state.readOnlyRequested
                    if (decision.markSaved) session.markSaved()
                    // 新快照已成为 current：从历史只读会话切换到新快照；显式只读请求仍保持只读但不再锁死。
                    val nextSession = if (decision.unlockLibrarySnapshot && wasLocked) {
                        EditorSession(
                            initial = session.document,
                            readOnly = requestedReadOnly,
                            allowTrailerEdit = session.allowTrailerEdit,
                            librarySnapshotLocked = false
                        )
                    } else {
                        session
                    }
                    state = state.copy(
                        session = nextSession,
                        busy = false,
                        error = null,
                        structure = null,
                        revision = state.revision + 1,
                        librarySnapshotId = decision.newLibrarySnapshotId ?: state.librarySnapshotId,
                        librarySnapshotLocked = nextSession.librarySnapshotLocked,
                        inspection = inspectionOf(nextSession, state.selection),
                        message = context.resources.getString(
                            R.string.p24_ed_saved_new_version,
                            write.snapshot.id.take(8)
                        )
                    )
                    if (decision.clearDraft) cleanupDraft()
                }
                is SnapshotWriteResult.Duplicate -> {
                    val decision = EditorSavePolicy.decideLibrarySave(
                        EditorLibrarySaveOutcome.DUPLICATE,
                        existingSnapshotId = write.existing.id
                    )
                    if (decision.markSaved) session.markSaved()
                    state = state.copy(
                        busy = false,
                        error = null,
                        structure = null,
                        revision = state.revision + 1,
                        inspection = inspectionOf(session, state.selection),
                        message = context.resources.getString(
                            R.string.p24_ed_duplicate_existing,
                            write.existing.id.take(8)
                        )
                    )
                    if (decision.clearDraft) cleanupDraft()
                }
                is SnapshotWriteResult.Failed -> {
                    state = state.copy(
                        busy = false,
                        error = context.resources.getString(R.string.p24_ed_error_save_failed, write.reason)
                    )
                }
                null -> {
                    state = state.copy(
                        busy = false,
                        error = context.resources.getString(
                            R.string.p24_ed_error_save_failed,
                            result.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_ed_error_unknown)
                        )
                    )
                }
            }
        }
    }

    /**
     * 保存回原文件。任何写出前重新核对磁盘哈希；外部修改/文件丢失会置 sourceConflict 并阻断。
     * [onSuccess] 供「保存后退出」在真正落盘并标记清洁后关闭 Activity。
     */
    fun saveSourceFile(path: String, onSuccess: (() -> Unit)? = null) {
        if (state.busy) return
        val session = state.session ?: return
        if (!ensureSavable(session)) return
        val expectedSha = state.sourceSha256
        val hadConflict = state.sourceConflict
        state = state.copy(busy = true, error = null, message = null)
        scope.launch {
            val text = session.document.toLines().joinToString("\n") + "\n"
            val result = withContext(Dispatchers.IO) {
                val file = File(path)
                val actualSha = if (file.isFile) {
                    runCatching { Hashing.sha256(file) }.getOrNull()
                } else {
                    null
                }
                when (EditorSavePolicy.checkSourceWrite(expectedSha, actualSha, hadConflict)) {
                    is EditorSourceWriteCheck.Conflict -> SourceSaveOutcome.Conflict
                    EditorSourceWriteCheck.Allowed -> runCatching {
                        de.syss.MifareClassicTool.library.files.AtomicFileStore.write(file) { out ->
                            out.write(text.toByteArray(Charsets.UTF_8))
                        }.let { if (!it.ok) error(it.error ?: context.resources.getString(R.string.p24_ed_err_write_failed)) }
                        Hashing.sha256(text.toByteArray(Charsets.UTF_8))
                    }.fold(
                        onSuccess = { SourceSaveOutcome.Saved(it) },
                        onFailure = {
                            SourceSaveOutcome.Failed(
                                it.message ?: context.resources.getString(R.string.p24_ed_err_write_failed)
                            )
                        }
                    )
                }
            }
            when (result) {
                is SourceSaveOutcome.Saved -> {
                    session.markSaved()
                    state = state.copy(
                        sourceSha256 = result.sha256,
                        sourceConflict = false,
                        error = null
                    )
                    markSavedState(context.resources.getString(R.string.p24_ed_msg_saved_to_original_file))
                    onSuccess?.invoke()
                }
                SourceSaveOutcome.Conflict -> {
                    state = state.copy(
                        busy = false,
                        sourceConflict = true,
                        error = context.resources.getString(R.string.p24_ed_error_source_conflict)
                    )
                }
                is SourceSaveOutcome.Failed -> {
                    state = state.copy(
                        busy = false,
                        error = context.resources.getString(R.string.p24_ed_err_save_failed, result.reason)
                    )
                }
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
        if (session != null && id != null && session.isDirty && !suppressDraftSave) {
            val draft = buildDraft(id, System.currentTimeMillis(), session).copy(dirty = true)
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
