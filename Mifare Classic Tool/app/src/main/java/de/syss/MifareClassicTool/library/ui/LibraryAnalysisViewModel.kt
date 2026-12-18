package de.syss.MifareClassicTool.library.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.diff.EditorDiffer
import de.syss.MifareClassicTool.editor.diff.DiffSourceLoader
import de.syss.MifareClassicTool.library.analysis.BatchHealthItem
import de.syss.MifareClassicTool.library.analysis.BatchHealthSummary
import de.syss.MifareClassicTool.library.analysis.AnalysisCenter
import de.syss.MifareClassicTool.library.analysis.AnalysisContext
import de.syss.MifareClassicTool.library.analysis.AnalysisSourceKind
import de.syss.MifareClassicTool.library.analysis.EvidenceFilter
import de.syss.MifareClassicTool.library.analysis.FileAnalysis
import de.syss.MifareClassicTool.library.analysis.FileHealth
import de.syss.MifareClassicTool.library.analysis.HistoryTrend
import de.syss.MifareClassicTool.library.analysis.LocalFileFormat
import de.syss.MifareClassicTool.library.analysis.LibraryStatsSnapshot
import de.syss.MifareClassicTool.library.analysis.LocalFileAnalyzer
import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportDocument
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import de.syss.MifareClassicTool.library.analysis.SnapshotIntegrity
import de.syss.MifareClassicTool.library.analysis.SnapshotHistoryPoint
import de.syss.MifareClassicTool.library.data.FolderEntity
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
import de.syss.MifareClassicTool.ui.localizedAppContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class AnalysisTaskStatus { RUNNING, COMPLETED, CANCELLED, FAILED }

data class IntegrityDisplay(
    val record: SnapshotIntegrity,
    val cardName: String,
    val fileName: String
)

data class AnalysisTaskRecord(
    val id: String,
    val title: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: AnalysisTaskStatus = AnalysisTaskStatus.RUNNING,
    val detail: String = "",
    val report: ReportDocument? = null,
    val analysis: FileAnalysis? = null,
    val integrity: List<IntegrityDisplay> = emptyList(),
    val healthSummary: BatchHealthSummary? = null,
    val context: AnalysisContext? = null,
    /** 只用于 M1 诊断入口的内存副本，不持久化、不写回来源。 */
    val sourceLines: List<String>? = null
)

data class SnapshotOption(
    val id: String,
    val cardId: String,
    val cardName: String,
    val createdAt: Long,
    val format: String
)

data class ReportExportRequest(
    val nonce: Long,
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

data class ReportShareRequest(
    val nonce: Long,
    val uri: Uri,
    val mimeType: String,
    val title: String
)

data class LibraryAnalysisUiState(
    val tab: Int = 0,
    val tasks: List<AnalysisTaskRecord> = emptyList(),
    val focusTaskId: String? = null,
    val running: Boolean = false,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val folders: List<FolderEntity> = emptyList(),
    val selectedGroupId: String? = null,
    val snapshotOptions: List<SnapshotOption> = emptyList(),
    val snapshotAId: String? = null,
    val snapshotBId: String? = null,
    val exportRequest: ReportExportRequest? = null,
    val shareRequest: ReportShareRequest? = null,
    val analysisContext: AnalysisContext? = null,
    val evidenceFilter: EvidenceFilter = EvidenceFilter.ALL,
    val message: String? = null,
    val error: String? = null
) {
    val focusedTask: AnalysisTaskRecord?
        get() = focusTaskId?.let { id -> tasks.firstOrNull { it.id == id } }
    val focusedReport: ReportDocument? get() = focusedTask?.report
    val runningTask: AnalysisTaskRecord? get() = tasks.firstOrNull { it.status == AnalysisTaskStatus.RUNNING }
    val focusedSourceLines: List<String>? get() = focusedTask?.sourceLines
    val focusedInsights get() = focusedTask?.analysis?.let { AnalysisCenter.insights(it) }.orEmpty()
}

/**
 * P22.2–P22.4 的统一只读入口。
 *
 * 所有工作流均由用户显式触发；只读取本地 URI / 应用私有资料库文件。
 * 这里没有任何网络客户端或上传路径，错误只进入任务状态，不会修改或删除源文件。
 */
class LibraryAnalysisViewModel(application: Application) : AndroidViewModel(application) {

    private fun s(id: Int, vararg args: Any): String {
        val c = getApplication<Application>().localizedAppContext()
        val value = c.getString(id, *args)
        return value
    }

    private val context: Context get() = getApplication<Application>().localizedAppContext()
    private val repo by lazy {
        val app = getApplication<Application>().applicationContext
        LibraryRepository(app, LibraryDatabaseProvider.get(app))
    }
    private val _state = MutableStateFlow(LibraryAnalysisUiState())
    val state: StateFlow<LibraryAnalysisUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    @Volatile
    private var cancelRequested = false
    private var nonce = 0L
    /** CreateDocument 已发起但结果尚未回调的一次性内容；不放进 UI 状态，避免配置变更重复拉起选择器。 */
    private var pendingExport: ReportExportRequest? = null

    private data class TaskResult(
        val detail: String,
        val targetTab: Int,
        val report: ReportDocument? = null,
        val analysis: FileAnalysis? = null,
        val integrity: List<IntegrityDisplay> = emptyList(),
        val healthSummary: BatchHealthSummary? = null,
        val context: AnalysisContext? = null,
        val sourceLines: List<String>? = null
    )

    init {
        refreshLibraryContext()
    }

    fun setTab(tab: Int) = _state.update { it.copy(tab = tab.coerceIn(0, 3)) }
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun clearError() = _state.update { it.copy(error = null) }
    fun selectGroup(folderId: String?) = _state.update { it.copy(selectedGroupId = folderId) }
    fun selectSnapshotA(id: String?) = _state.update { it.copy(snapshotAId = id) }
    fun selectSnapshotB(id: String?) = _state.update { it.copy(snapshotBId = id) }
    fun setEvidenceFilter(filter: EvidenceFilter) = _state.update { it.copy(evidenceFilter = filter) }
    fun completeExportRequest() = _state.update { it.copy(exportRequest = null) }
    fun consumeShareRequest() = _state.update { it.copy(shareRequest = null) }

    fun cancelActive() {
        cancelRequested = true
    }

    fun refreshLibraryContext() {
        viewModelScope.launch {
            try {
                val folders = repo.allFolders()
                val cards = repo.allCards().associateBy { it.id }
                val options = repo.allSnapshots().sortedByDescending { it.createdAt }.map { snap ->
                    SnapshotOption(
                        id = snap.id,
                        cardId = snap.cardId,
                        cardName = cards[snap.cardId]?.name ?: s(R.string.p22_removed_card),
                        createdAt = snap.createdAt,
                        format = snap.format
                    )
                }
                _state.update { s ->
                    s.copy(
                        folders = folders,
                        snapshotOptions = options,
                        selectedGroupId = s.selectedGroupId?.takeIf { id -> folders.any { it.id == id } },
                        snapshotAId = s.snapshotAId?.takeIf { id -> options.any { it.id == id } },
                        snapshotBId = s.snapshotBId?.takeIf { id -> options.any { it.id == id } }
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _state.update { it.copy(error = s(R.string.p22_err_index_load, t.message ?: s(R.string.p22_err_unknown))) }
            }
        }
    }

    private fun updateTask(id: String, transform: (AnalysisTaskRecord) -> AnalysisTaskRecord) {
        _state.update { s -> s.copy(tasks = s.tasks.map { if (it.id == id) transform(it) else it }) }
    }

    private fun startTask(
        title: String,
        initialContext: AnalysisContext? = null,
        block: suspend (progress: (Int, Int) -> Unit) -> TaskResult
    ) {
        if (activeJob?.isActive == true) {
            _state.update { it.copy(error = s(R.string.p22_err_analysis_running)) }
            return
        }
        cancelRequested = false
        val id = UUID.randomUUID().toString()
        val record = AnalysisTaskRecord(
            id = id,
            title = title,
            startedAt = System.currentTimeMillis(),
            context = initialContext
        )
        _state.update {
            it.copy(
                tasks = listOf(record) + it.tasks.take(49),
                focusTaskId = id, running = true, progressDone = 0, progressTotal = 0, error = null,
                analysisContext = initialContext, evidenceFilter = EvidenceFilter.ALL
            )
        }
        lateinit var job: Job
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            try {
                val result = block { done, total ->
                    _state.update { s ->
                        s.copy(
                            progressDone = if (total > 0) done.coerceAtMost(total) else 0,
                            progressTotal = total.coerceAtLeast(0)
                        )
                    }
                }
                if (activeJob !== myJob) return@launch
                updateTask(id) {
                    it.copy(
                        status = AnalysisTaskStatus.COMPLETED,
                        finishedAt = System.currentTimeMillis(),
                        detail = result.detail,
                        report = result.report,
                        analysis = result.analysis,
                        integrity = result.integrity,
                        healthSummary = result.healthSummary,
                        context = result.context ?: it.context,
                        sourceLines = result.sourceLines
                    )
                }
                _state.update {
                    it.copy(
                        running = false, focusTaskId = id, tab = result.targetTab,
                        analysisContext = result.context ?: initialContext ?: it.analysisContext,
                        progressDone = if (it.progressTotal > 0) it.progressTotal else it.progressDone
                    )
                }
            } catch (c: CancellationException) {
                if (activeJob !== myJob) return@launch
                updateTask(id) {
                    it.copy(
                        status = AnalysisTaskStatus.CANCELLED,
                        finishedAt = System.currentTimeMillis(),
                        detail = s(R.string.p22_analysis_cancel_detail)
                    )
                }
                _state.update { it.copy(running = false) }
            } catch (t: Throwable) {
                if (activeJob !== myJob) return@launch
                updateTask(id) {
                    it.copy(
                        status = AnalysisTaskStatus.FAILED,
                        finishedAt = System.currentTimeMillis(),
                        detail = t.message ?: s(R.string.p22_err_analysis_failed)
                    )
                }
                _state.update { s ->
                    s.copy(running = false, error = s(R.string.p22_err_analysis_failed_retry, t.message ?: s(R.string.p22_err_analysis_failed)))
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
        activeJob = job
        job.start()
    }

    /**
     * 处理来自资料库、卡片详情或编辑器的显式只读分析入口。
     * 只在 Activity 首次创建时调用；配置变更由 ViewModel 保留任务与结果，不会重复触发。
     */
    fun handleLaunchIntent(
        snapshotId: String? = null,
        editorName: String? = null,
        editorLines: ArrayList<String>? = null,
        diffA: String? = null,
        diffB: String? = null,
        targetTab: Int? = null
    ) {
        if (snapshotId != null) {
            analyzeSnapshot(snapshotId)
            return
        }
        if (editorLines != null) {
            analyzeEditorBuffer(editorName ?: s(R.string.p24_editor_buffer_fallback), editorLines)
            return
        }
        if (diffA != null || diffB != null) {
            _state.update {
                it.copy(
                    snapshotAId = diffA ?: it.snapshotAId,
                    snapshotBId = diffB ?: it.snapshotBId,
                    tab = 1
                )
            }
            refreshLibraryContext()
            return
        }
        targetTab?.let { setTab(it) }
    }

    /** 资料库快照的只读分析：与本地文件走同一引擎、同一证据模型与同一报告中心。 */
    fun analyzeSnapshot(snapshotId: String) {
        startTask(s(R.string.p24_title_snapshot_analysis)) { progress ->
            progress(0, 4)
            val snap = repo.getSnapshot(snapshotId)
                ?: throw IllegalArgumentException(s(R.string.p24_err_snapshot_gone))
            val card = repo.getCard(snap.cardId)
            val cardName = AnalysisCenter.safeTitle(card?.name ?: s(R.string.p22_removed_card))
            val ext = SnapshotFormat.fromName(snap.format).extension
            val fileName = snap.originalFileName?.takeIf { it.isNotBlank() }
                ?: "$cardName-${snap.id.take(8)}.$ext"
            val ordered = repo.snapshotsOf(snap.cardId).sortedWith(
                compareBy<SnapshotEntity> { it.createdAt }.thenBy { it.id }
            )
            val endIndex = ordered.indexOfFirst { it.id == snap.id }
            val observed = if (endIndex >= 0) ordered.take(endIndex + 1) else ordered + snap
            val history = HistoryTrend(
                count = observed.size,
                points = observed.map { item ->
                    SnapshotHistoryPoint(
                        timestamp = item.createdAt,
                        sizeBytes = item.sizeBytes,
                        shortSha256 = item.sha256,
                        source = runCatching {
                            localizedSnapshotSource(item.source)
                        }.getOrDefault(item.source)
                    )
                }
            )
            progress(1, 4)
            val bytes = withContext(Dispatchers.IO) {
                repo.readSnapshotBytes(snap) ?: throw IllegalArgumentException(s(R.string.p24_err_snapshot_unreadable))
            }
            progress(2, 4)
            val analysis = withContext(Dispatchers.Default) {
                LocalFileAnalyzer.analyze(fileName, bytes, history)
            }
            val report = withContext(Dispatchers.Default) { ReportCenter.singleFileAnalysis(analysis) }
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            progress(4, 4)
            TaskResult(
                detail = s(R.string.p24_detail_snapshot, cardName, formatMessage(analysis)),
                targetTab = 0,
                report = report,
                analysis = analysis,
                context = AnalysisCenter.contextForSnapshot(cardName, snap.id, fileName, snap.createdAt).copy(
                    subtitle = s(R.string.p24_context_snapshot_subtitle, fileName, snap.id.take(8)),
                    sourceLabel = s(R.string.p24_source_snapshot)
                ),
                sourceLines = diagnosticLines(analysis, bytes)
            )
        }
    }

    /**
     * 编辑器缓冲区的只读诊断：仅在内存中分析，不自动保存、不覆盖草稿或资料库快照。
     */
    fun analyzeEditorBuffer(fileName: String, lines: List<String>) {
        val safeName = AnalysisCenter.safeTitle(fileName, s(R.string.p24_source_untitled))
        val snapshot = lines.toList()
        startTask(
            s(R.string.p24_title_editor_buffer),
            AnalysisCenter.contextForEditorBuffer(safeName).copy(
                subtitle = s(R.string.p24_context_editor_subtitle),
                sourceLabel = s(R.string.p24_source_editor_buffer)
            )
        ) { progress ->
            progress(0, 2)
            if (snapshot.isEmpty()) throw IllegalArgumentException(s(R.string.p24_err_editor_empty))
            val bytes = snapshot.joinToString("\n").toByteArray(Charsets.UTF_8)
            val analysis = withContext(Dispatchers.Default) { LocalFileAnalyzer.analyze(safeName, bytes) }
            val report = withContext(Dispatchers.Default) { ReportCenter.singleFileAnalysis(analysis) }
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            progress(2, 2)
            TaskResult(
                detail = s(R.string.p24_detail_editor_buffer, formatMessage(analysis)),
                targetTab = 0,
                report = report,
                analysis = analysis,
                context = AnalysisCenter.contextForEditorBuffer(safeName).copy(
                    subtitle = s(R.string.p24_context_editor_subtitle),
                    sourceLabel = s(R.string.p24_source_editor_buffer)
                ),
                sourceLines = snapshot.takeIf { diagnosticLines(analysis, bytes) != null }
            )
        }
    }

    private fun diagnosticLines(analysis: FileAnalysis, bytes: ByteArray): List<String>? = when (analysis.format) {
        LocalFileFormat.MFD_BINARY -> LocalFileAnalyzer.binaryDumpLines(bytes)?.toList()
        LocalFileFormat.MCT_DUMP_TEXT -> runCatching {
            String(bytes, Charsets.UTF_8).removePrefix("\uFEFF").lines()
        }.getOrNull()
        LocalFileFormat.UNKNOWN -> null
    }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = c.getString(idx)
                }
            }
        }
        return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: s(R.string.p22_local_file)
    }

    private suspend fun readLocal(uri: Uri, maxBytes: Int = LocalFileAnalyzer.MAX_IN_MEMORY_BYTES): ByteArray {
        val bytes = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            var size: Long? = null
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !c.isNull(idx)) size = c.getLong(idx)
                    }
                }
            }
            if (size != null && size!! > maxBytes.toLong()) {
                throw IllegalArgumentException(s(R.string.p22_err_file_too_large_analysis, maxBytes / (1024 * 1024)))
            }
            val input: InputStream = resolver.openInputStream(uri) ?: throw IllegalArgumentException(s(R.string.p22_err_open_selected))
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
                    coroutineContext.ensureActive()
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (total + n > maxBytes) {
                        throw IllegalArgumentException(s(R.string.p22_err_file_too_large_analysis_partial, maxBytes / (1024 * 1024)))
                    }
                    out.write(buffer, 0, n)
                    total += n
                }
                out.toByteArray()
            }
        }
        return bytes
    }

    // ------------------------------ 工作流 2 / 单文件分析 ------------------------------

    fun analyzeLocalFile(uri: Uri) {
        startTask(s(R.string.p22_title_single_analysis)) { progress ->
            progress(0, 1)
            val name = withContext(Dispatchers.IO) { displayName(uri) }
            val bytes = readLocal(uri)
            progress(0, 2)
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            val analysis = withContext(Dispatchers.Default) { LocalFileAnalyzer.analyze(name, bytes) }
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            val report = ReportCenter.singleFileAnalysis(analysis)
            progress(2, 2)
            TaskResult(
                detail = "${analysis.fileName} · ${formatMessage(analysis)}",
                targetTab = 0, report = report, analysis = analysis,
                context = AnalysisCenter.contextForLocalFile(
                    AnalysisCenter.safeTitle(name, s(R.string.p24_source_untitled))
                ).copy(
                    subtitle = s(R.string.p24_context_local_subtitle),
                    sourceLabel = s(R.string.p24_source_local_file)
                ),
                sourceLines = diagnosticLines(analysis, bytes)
            )
        }
    }

    fun analyzeLocalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        startTask(s(R.string.p22_title_batch_check_count, uris.size)) { progress ->
            val items = ArrayList<BatchHealthItem>()
            var done = 0
            uris.forEachIndexed { index, uri ->
                if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
                coroutineContext.ensureActive()
                val name = withContext(Dispatchers.IO) { runCatching { displayName(uri) }.getOrNull() }
                    ?: s(R.string.p22_local_file_numbered, index + 1)
                val item = try {
                    val bytes = readLocal(uri)
                    val analysis = withContext(Dispatchers.Default) { LocalFileAnalyzer.analyze(name, bytes) }
                    BatchHealthItem("local", s(R.string.p22_local_file), "local-${index + 1}", name, analysis = analysis)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    BatchHealthItem(
                        "local", s(R.string.p22_local_file), "local-${index + 1}", name,
                        error = s(R.string.p22_err_read_or_analyze, t.message ?: s(R.string.p22_err_unknown))
                    )
                }
                items += item
                done++
                progress(done, uris.size)
            }
            val summary = LocalFileAnalyzer.aggregate(items)
            val report = ReportCenter.batchHealth(summary)
            TaskResult(
                detail = s(R.string.p22_detail_batch_health, summary.total, summary.healthy, summary.partialEvidence, summary.attention, summary.unreadable),
                targetTab = 1, report = report, analysis = items.firstOrNull()?.analysis, healthSummary = summary,
                context = AnalysisContext(
                    kind = AnalysisSourceKind.LIBRARY_BATCH,
                    title = s(R.string.p24_context_batch_title, uris.size.toString()),
                    subtitle = s(R.string.p24_context_readonly),
                    sourceLabel = s(R.string.p24_source_batch)
                )
            )
        }
    }

    // ------------------------------ 工作流 4 / 资料库检查 ------------------------------

    /** 全库完整性检查：只读重算 SHA-256，无自动修复或清除。 */
    fun checkAllIntegrity() {
        startTask(s(R.string.p22_title_integrity_check)) { progress ->
            val jobContext = currentCoroutineContext()
            val cards = repo.allCards().associateBy { it.id }
            val snaps = repo.allSnapshots().associateBy { it.id }
            val (records, cancelled) = repo.checkIntegrity(
                isCancelled = { cancelRequested || !jobContext.isActive },
                onProgress = progress
            )
            if (cancelled) throw CancellationException(s(R.string.p22_err_user_cancel))
            val displays = records.map { record ->
                val snap = snaps[record.snapshotId]
                val card = snap?.let { cards[it.cardId] }
                val name = snap?.originalFileName?.takeIf { it.isNotBlank() }
                    ?: snap?.let { s -> cards[s.cardId]?.name?.let { "$it-${s.id.take(8)}.${s.format.lowercase(Locale.ROOT)}" } }
                    ?: record.snapshotId.take(8)
                IntegrityDisplay(record, card?.name ?: s(R.string.p22_removed_card), name)
            }
            val labels = displays.associate { it.record.snapshotId to "${it.cardName} / ${it.fileName}" }
            val report = ReportCenter.fileIntegrity(records, labels)
            val ok = records.count { it.status == de.syss.MifareClassicTool.library.analysis.IntegrityStatus.OK }
            val issues = records.count { it.isIssue }
            TaskResult(
                detail = s(R.string.p22_detail_integrity, records.size, ok, issues),
                targetTab = 1, report = report, integrity = displays,
                context = AnalysisContext(
                    kind = AnalysisSourceKind.LIBRARY_INTEGRITY,
                    title = s(R.string.p24_context_integrity_title),
                    subtitle = s(R.string.p24_context_readonly),
                    sourceLabel = s(R.string.p24_source_integrity)
                )
            )
        }
    }

    /** 工作流 4：按资料库分组（或全库）做健康检查并生成脱敏汇总报告。 */
    fun runGroupHealthCheck() {
        startTask(s(R.string.p22_title_group_health)) { progress ->
            val jobContext = currentCoroutineContext()
            val groupId = _state.value.selectedGroupId
            val folders = repo.allFolders()
            val groupName = if (groupId == null) s(R.string.p22_all_active_cards_label) else folders.firstOrNull { it.id == groupId }?.name
                ?: throw IllegalArgumentException(s(R.string.p22_err_group_gone))
            val cards = repo.allCards().filter { it.deletedAt == null && (groupId == null || it.folderId == groupId) }
            val snapshots = repo.allSnapshots().groupBy { it.cardId }
            val items = cards.flatMap { card -> snapshots[card.id].orEmpty().sortedBy { it.createdAt }.map { card to it } }
            if (items.isEmpty()) {
                throw IllegalStateException(s(R.string.p22_err_group_empty, groupName))
            }
            val (results, cancelled) = repo.analyzeSnapshots(
                items, isCancelled = { cancelRequested || !jobContext.isActive }, onProgress = progress
            )
            if (cancelled) throw CancellationException(s(R.string.p22_err_user_cancel))
            val summary = LocalFileAnalyzer.aggregate(results)
            val report = ReportCenter.batchHealth(summary, groupName = groupName)
            TaskResult(
                detail = s(R.string.p22_detail_group_health, groupName, summary.total, summary.healthy, summary.partialEvidence, summary.attention, summary.unreadable),
                targetTab = 1, report = report, healthSummary = summary,
                context = AnalysisContext(
                    kind = AnalysisSourceKind.LIBRARY_BATCH,
                    title = groupName,
                    subtitle = s(R.string.p24_context_readonly),
                    sourceLabel = s(R.string.p24_source_group)
                )
            )
        }
    }

    fun generateLibraryStatisticsReport() {
        startTask(s(R.string.p22_title_stats_report)) { progress ->
            progress(0, 1)
            val allCards = repo.allCards()
            val active = allCards.count { it.deletedAt == null }
            val trash = allCards.size - active
            val snaps = repo.allSnapshots()
            val missing = withContext(Dispatchers.IO) { repo.findMissingFiles().size }
            val stats = LibraryStatsSnapshot(
                totalCards = allCards.size,
                activeCards = active,
                trashCards = trash,
                totalSnapshots = snaps.size,
                totalBytes = snaps.sumOf { it.sizeBytes },
                favorites = allCards.count { it.deletedAt == null && it.isFavorite },
                folders = repo.allFolders().size,
                tags = repo.allTags().size,
                missingFiles = missing,
                snapshotsByFormat = snaps.groupingBy { it.format }.eachCount()
            )
            val report = ReportCenter.batchLibraryStatistics(stats)
            progress(1, 1)
            TaskResult(
                detail = s(R.string.p22_detail_stats, stats.activeCards, stats.trashCards, stats.totalSnapshots, formatByteCount(stats.totalBytes), stats.missingFiles),
                targetTab = 2, report = report,
                context = AnalysisContext(
                    kind = AnalysisSourceKind.LIBRARY_STATS,
                    title = s(R.string.p24_context_stats_title),
                    subtitle = s(R.string.p24_context_readonly),
                    sourceLabel = s(R.string.p24_source_stats)
                )
            )
        }
    }

    // ------------------------------ 工作流 3 / 历史快照差异 ------------------------------

    fun analyzeSnapshotDiff() {
        val a = _state.value.snapshotAId
        val b = _state.value.snapshotBId
        if (a == null || b == null) {
            _state.update { it.copy(error = s(R.string.p22_err_select_a_b)) }
            return
        }
        if (a == b) {
            _state.update { it.copy(error = s(R.string.p22_err_same_snapshot)) }
            return
        }
        startTask(s(R.string.p22_title_diff)) { progress ->
            progress(0, 3)
            val snapA = repo.getSnapshot(a) ?: throw IllegalArgumentException(s(R.string.p22_err_snap_a_gone))
            val snapB = repo.getSnapshot(b) ?: throw IllegalArgumentException(s(R.string.p22_err_snap_b_gone))
            val cardA = repo.getCard(snapA.cardId)
            val cardB = repo.getCard(snapB.cardId)
            val nameA = cardA?.name ?: s(R.string.p22_removed_card)
            val nameB = cardB?.name ?: s(R.string.p22_removed_card)
            val (bytesA, bytesB) = withContext(Dispatchers.IO) {
                val aBytes = repo.readSnapshotBytes(snapA) ?: throw IllegalArgumentException(s(R.string.p22_err_snap_a_unreadable))
                val bBytes = repo.readSnapshotBytes(snapB) ?: throw IllegalArgumentException(s(R.string.p22_err_snap_b_unreadable))
                aBytes to bBytes
            }
            val linesA = diffLines(bytesA, snapA, s(R.string.p22_snapshot_a_short))
            val linesB = diffLines(bytesB, snapB, s(R.string.p22_snapshot_b_short))
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            progress(1, 3)
            val titleA = "$nameA · ${snapA.id.take(8)}"
            val titleB = "$nameB · ${snapB.id.take(8)}"
            val diff = withContext(Dispatchers.Default) {
                EditorDiffer.diff(titleA, linesA, titleB, linesB)
            }
            if (cancelRequested) throw CancellationException(s(R.string.p22_err_user_cancel))
            progress(2, 3)
            val report = ReportCenter.diffSummary(diff, subjectLabel = "$titleA ↔ $titleB")
            progress(3, 3)
            val summary = diff.summary
            TaskResult(
                detail = s(R.string.p22_detail_diff, summary.changedBlocks, summary.unknownBlocks, summary.oneSidedBlocks, summary.changedSectors),
                targetTab = 2, report = report,
                context = AnalysisCenter.contextForDiff("$titleA ↔ $titleB").copy(
                    subtitle = s(R.string.p24_context_diff_subtitle),
                    sourceLabel = s(R.string.p24_source_diff_analysis)
                )
            )
        }
    }

    /**
     * Diff 2.0 的输入适配：文本快照按 UTF-8 解析；MFD 二进制仅在容量属于标准
     * 320 / 1024 / 2048 / 4096 字节时按原始扇区/块布局无损展开。其他容量明确拒绝，
     * 不把二进制字节误当文本，也不补零或截断。
     */
    private fun diffLines(bytes: ByteArray, snapshot: SnapshotEntity, label: String): Array<String> {
        return try {
            DiffSourceLoader.decodeSnapshot(bytes, snapshot.format, snapshot.originalFileName)
        } catch (e: DiffSourceLoader.UnsupportedBinaryCapacityException) {
            throw IllegalArgumentException(s(R.string.p22_err_binary_size, label, e.actualBytes))
        }
    }

    // ------------------------------ 报告预览 / 导出 / 分享 ------------------------------

    fun openTaskResult(taskId: String) {
        val task = _state.value.tasks.firstOrNull { it.id == taskId } ?: return
        val tab = when {
            task.report?.type == de.syss.MifareClassicTool.library.analysis.ReportType.SINGLE_FILE_ANALYSIS && task.analysis != null -> 0
            task.analysis != null || task.integrity.isNotEmpty() || task.healthSummary != null -> 1
            task.report != null -> 2
            else -> 3
        }
        _state.update {
            it.copy(
                focusTaskId = taskId,
                tab = tab,
                analysisContext = task.context ?: it.analysisContext,
                evidenceFilter = EvidenceFilter.ALL
            )
        }
    }

    fun previewReport(taskId: String) {
        if (_state.value.tasks.firstOrNull { it.id == taskId }?.report == null) return
        _state.update { it.copy(focusTaskId = taskId, tab = 2) }
    }

    /** 用户明确点击导出按钮后才渲染；bytes 暂存在内存，由系统 CreateDocument 选择器决定保存位置。 */
    fun requestExport(format: ReportFormat) {
        val doc = _state.value.focusedReport ?: run {
            _state.update { it.copy(error = s(R.string.p22_err_no_export_report)) }
            return
        }
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) { ReportRenderer.render(doc, format) }
                nonce++
                _state.update {
                    it.copy(
                        exportRequest = ReportExportRequest(
                            nonce = nonce,
                            fileName = ReportRenderer.safeFileName(doc, format),
                            mimeType = ReportRenderer.mimeType(format),
                            bytes = bytes
                        ),
                        error = null
                    )
                }
            } catch (t: Throwable) {
                _state.update { it.copy(error = s(R.string.p22_err_render_report, t.message ?: s(R.string.p22_err_unknown))) }
            }
        }
    }

    /**
     * 首次拉起 CreateDocument 时把请求内容移入 pendingExport；同一 nonce 再次调用返回 null，
     * 因此旋转/重组/LaunchedEffect 重放都不会重复拉起选择器。exportRequest 保留到回调，
     * 让 ActivityResultLauncher 在等待结果期间保持注册。
     */
    fun consumeExportForLaunch(nonce: Long): ReportExportRequest? {
        val request = _state.value.exportRequest ?: return null
        if (request.nonce != nonce) return null
        if (pendingExport?.nonce == nonce) return null
        pendingExport = request
        return request
    }

    /** 将用户确认导出的字节写入系统选择器返回的 URI；不创建后台临时文件。 */
    fun completeExport(uri: Uri?) {
        val request = pendingExport ?: return
        pendingExport = null
        _state.update { it.copy(exportRequest = null) }
        if (uri == null) {
            _state.update { it.copy(message = s(R.string.p22_export_cancelled_no_write)) }
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "w") ?: error(s(R.string.p22_err_open_output))
                    out.use { it.write(request.bytes); it.flush() }
                    true
                }.getOrDefault(false)
            }
            _state.update {
                if (ok) it.copy(message = s(R.string.p22_export_report_success, request.fileName), error = null)
                else it.copy(error = s(R.string.p22_err_export_write), message = null)
            }
        }
    }

    /** 分享时仅在 cacheDir/report-exports 写入一份脱敏报告；下一次分享与 ViewModel 清理时回收。 */
    fun requestShare(format: ReportFormat) {
        val doc = _state.value.focusedReport ?: run {
            _state.update { it.copy(error = s(R.string.p22_err_no_share_report)) }
            return
        }
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    val bytes = ReportRenderer.render(doc, format)
                    val dir = File(context.cacheDir, "report-exports")
                    if (dir.exists()) dir.listFiles()?.forEach { it.delete() } else dir.mkdirs()
                    val file = File(dir, ReportRenderer.safeFileName(doc, format))
                    file.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    ReportShareRequest(nonce = ++nonce, uri = uri, mimeType = ReportRenderer.mimeType(format), title = doc.title)
                }
                _state.update { it.copy(shareRequest = prepared, error = null) }
            } catch (t: Throwable) {
                _state.update { it.copy(error = s(R.string.p22_err_prepare_share, t.message ?: s(R.string.p22_err_unknown))) }
            }
        }
    }

    fun shareIntentFor(request: ReportShareRequest): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = request.mimeType
            putExtra(Intent.EXTRA_STREAM, request.uri)
            putExtra(Intent.EXTRA_SUBJECT, request.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, s(R.string.p22_share_chooser_title)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun formatMessage(analysis: FileAnalysis): String =
        context.analysisFormatMessage(analysis)

    private fun localizedSnapshotSource(raw: String): String {
        val source = de.syss.MifareClassicTool.library.domain.SnapshotSource.entries
            .firstOrNull { it.name.equals(raw, ignoreCase = true) }
        return when (source) {
            de.syss.MifareClassicTool.library.domain.SnapshotSource.LIBRARY_CREATE ->
                s(R.string.p24_snapshot_source_library_create)
            de.syss.MifareClassicTool.library.domain.SnapshotSource.IMPORT_FILE ->
                s(R.string.p24_snapshot_source_import_file)
            de.syss.MifareClassicTool.library.domain.SnapshotSource.MIGRATION ->
                s(R.string.p24_snapshot_source_migration)
            de.syss.MifareClassicTool.library.domain.SnapshotSource.MANUAL_SNAPSHOT ->
                s(R.string.p24_snapshot_source_manual_snapshot)
            de.syss.MifareClassicTool.library.domain.SnapshotSource.SAVE_VERSION ->
                s(R.string.p24_snapshot_source_save_version)
            de.syss.MifareClassicTool.library.domain.SnapshotSource.RESTORE ->
                s(R.string.p24_snapshot_source_restore)
            null -> raw
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { File(context.cacheDir, "report-exports").listFiles()?.forEach { it.delete() } }
    }
}
