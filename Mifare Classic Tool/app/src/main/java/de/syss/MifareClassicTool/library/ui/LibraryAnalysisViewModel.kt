package de.syss.MifareClassicTool.library.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.syss.MifareClassicTool.editor.diff.EditorDiffer
import de.syss.MifareClassicTool.library.analysis.BatchHealthItem
import de.syss.MifareClassicTool.library.analysis.BatchHealthSummary
import de.syss.MifareClassicTool.library.analysis.FileAnalysis
import de.syss.MifareClassicTool.library.analysis.FileHealth
import de.syss.MifareClassicTool.library.analysis.HistoryTrend
import de.syss.MifareClassicTool.library.analysis.LibraryStatsSnapshot
import de.syss.MifareClassicTool.library.analysis.LocalFileAnalyzer
import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportDocument
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import de.syss.MifareClassicTool.library.analysis.SnapshotIntegrity
import de.syss.MifareClassicTool.library.data.FolderEntity
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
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
    val healthSummary: BatchHealthSummary? = null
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
    val message: String? = null,
    val error: String? = null
) {
    val focusedTask: AnalysisTaskRecord?
        get() = focusTaskId?.let { id -> tasks.firstOrNull { it.id == id } }
    val focusedReport: ReportDocument? get() = focusedTask?.report
    val runningTask: AnalysisTaskRecord? get() = tasks.firstOrNull { it.status == AnalysisTaskStatus.RUNNING }
}

/**
 * P22.2–P22.4 的统一只读入口。
 *
 * 所有工作流均由用户显式触发；只读取本地 URI / 应用私有资料库文件。
 * 这里没有任何网络客户端或上传路径，错误只进入任务状态，不会修改或删除源文件。
 */
class LibraryAnalysisViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val repo = LibraryRepository(context, LibraryDatabaseProvider.get(context))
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
        val healthSummary: BatchHealthSummary? = null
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
                        cardName = cards[snap.cardId]?.name ?: "已移除资料",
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
                _state.update { it.copy(error = "读取资料库索引失败：${t.message ?: "未知错误"}") }
            }
        }
    }

    private fun updateTask(id: String, transform: (AnalysisTaskRecord) -> AnalysisTaskRecord) {
        _state.update { s -> s.copy(tasks = s.tasks.map { if (it.id == id) transform(it) else it }) }
    }

    private fun startTask(title: String, block: suspend (progress: (Int, Int) -> Unit) -> TaskResult) {
        if (activeJob?.isActive == true) {
            _state.update { it.copy(error = "已有分析任务正在运行，请等待完成或先取消") }
            return
        }
        cancelRequested = false
        val id = UUID.randomUUID().toString()
        val record = AnalysisTaskRecord(id = id, title = title, startedAt = System.currentTimeMillis())
        _state.update {
            it.copy(
                tasks = listOf(record) + it.tasks.take(49),
                focusTaskId = id, running = true, progressDone = 0, progressTotal = 0, error = null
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
                        healthSummary = result.healthSummary
                    )
                }
                _state.update {
                    it.copy(
                        running = false, focusTaskId = id, tab = result.targetTab,
                        progressDone = if (it.progressTotal > 0) it.progressTotal else it.progressDone
                    )
                }
            } catch (c: CancellationException) {
                if (activeJob !== myJob) return@launch
                updateTask(id) {
                    it.copy(
                        status = AnalysisTaskStatus.CANCELLED,
                        finishedAt = System.currentTimeMillis(),
                        detail = "已取消。已完成的分析结果保留；未读取到完整内容的文件不会被推断为损坏。"
                    )
                }
                _state.update { it.copy(running = false) }
            } catch (t: Throwable) {
                if (activeJob !== myJob) return@launch
                updateTask(id) {
                    it.copy(
                        status = AnalysisTaskStatus.FAILED,
                        finishedAt = System.currentTimeMillis(),
                        detail = t.message ?: "分析失败"
                    )
                }
                _state.update { s ->
                    s.copy(running = false, error = "${t.message ?: "分析失败"}。未修改任何源文件，可修正后重试。")
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
        activeJob = job
        job.start()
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
        return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "本地文件"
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
                throw IllegalArgumentException("文件超过单文件分析内存上限（${maxBytes / (1024 * 1024)} MB），未载入内容")
            }
            val input: InputStream = resolver.openInputStream(uri) ?: throw IllegalArgumentException("无法打开所选文件")
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    if (cancelRequested) throw CancellationException("用户取消")
                    coroutineContext.ensureActive()
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (total + n > maxBytes) {
                        throw IllegalArgumentException("文件超过单文件分析内存上限（${maxBytes / (1024 * 1024)} MB），未载入完整内容")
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
        startTask("单文件只读分析") { progress ->
            progress(0, 1)
            val name = withContext(Dispatchers.IO) { displayName(uri) }
            val bytes = readLocal(uri)
            progress(0, 2)
            if (cancelRequested) throw CancellationException("用户取消")
            val analysis = withContext(Dispatchers.Default) { LocalFileAnalyzer.analyze(name, bytes) }
            if (cancelRequested) throw CancellationException("用户取消")
            val report = ReportCenter.singleFileAnalysis(analysis)
            progress(2, 2)
            TaskResult(
                detail = "${analysis.fileName} · ${analysis.formatCheck.message}",
                targetTab = 0, report = report, analysis = analysis
            )
        }
    }

    fun analyzeLocalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        startTask("本地文件批量健康检查（${uris.size} 项）") { progress ->
            val items = ArrayList<BatchHealthItem>()
            var done = 0
            uris.forEachIndexed { index, uri ->
                if (cancelRequested) throw CancellationException("用户取消")
                coroutineContext.ensureActive()
                val name = withContext(Dispatchers.IO) { runCatching { displayName(uri) }.getOrNull() }
                    ?: "本地文件 ${index + 1}"
                val item = try {
                    val bytes = readLocal(uri)
                    val analysis = withContext(Dispatchers.Default) { LocalFileAnalyzer.analyze(name, bytes) }
                    BatchHealthItem("local", "本地文件", "local-${index + 1}", name, analysis = analysis)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    BatchHealthItem(
                        "local", "本地文件", "local-${index + 1}", name,
                        error = "无法读取或分析：${t.message ?: "未知错误"}"
                    )
                }
                items += item
                done++
                progress(done, uris.size)
            }
            val summary = LocalFileAnalyzer.aggregate(items)
            val report = ReportCenter.batchHealth(summary)
            TaskResult(
                detail = "共 ${summary.total} 项：结构完好 ${summary.healthy}，证据不完整 ${summary.partialEvidence}，结构异常 ${summary.attention}，无法读取 ${summary.unreadable}",
                targetTab = 1, report = report, analysis = items.firstOrNull()?.analysis, healthSummary = summary
            )
        }
    }

    // ------------------------------ 工作流 4 / 资料库检查 ------------------------------

    /** 全库完整性检查：只读重算 SHA-256，无自动修复或清除。 */
    fun checkAllIntegrity() {
        startTask("资料库快照完整性检查") { progress ->
            val jobContext = currentCoroutineContext()
            val cards = repo.allCards().associateBy { it.id }
            val snaps = repo.allSnapshots().associateBy { it.id }
            val (records, cancelled) = repo.checkIntegrity(
                isCancelled = { cancelRequested || !jobContext.isActive },
                onProgress = progress
            )
            if (cancelled) throw CancellationException("用户取消")
            val displays = records.map { record ->
                val snap = snaps[record.snapshotId]
                val card = snap?.let { cards[it.cardId] }
                val name = snap?.originalFileName?.takeIf { it.isNotBlank() }
                    ?: snap?.let { s -> cards[s.cardId]?.name?.let { "$it-${s.id.take(8)}.${s.format.lowercase(Locale.ROOT)}" } }
                    ?: record.snapshotId.take(8)
                IntegrityDisplay(record, card?.name ?: "已移除资料", name)
            }
            val labels = displays.associate { it.record.snapshotId to "${it.cardName} / ${it.fileName}" }
            val report = ReportCenter.fileIntegrity(records, labels)
            val ok = records.count { it.status == de.syss.MifareClassicTool.library.analysis.IntegrityStatus.OK }
            val issues = records.count { it.isIssue }
            TaskResult(
                detail = "检查 ${records.size} 个快照：摘要一致 $ok 项，需关注 $issues 项。缺失或摘要不一致均如实记录，源文件未被改动。",
                targetTab = 1, report = report, integrity = displays
            )
        }
    }

    /** 工作流 4：按资料库分组（或全库）做健康检查并生成脱敏汇总报告。 */
    fun runGroupHealthCheck() {
        startTask("资料库分组健康检查") { progress ->
            val jobContext = currentCoroutineContext()
            val groupId = _state.value.selectedGroupId
            val folders = repo.allFolders()
            val groupName = if (groupId == null) "全部有效资料" else folders.firstOrNull { it.id == groupId }?.name
                ?: throw IllegalArgumentException("所选分组已不存在，请刷新后重试")
            val cards = repo.allCards().filter { it.deletedAt == null && (groupId == null || it.folderId == groupId) }
            val snapshots = repo.allSnapshots().groupBy { it.cardId }
            val items = cards.flatMap { card -> snapshots[card.id].orEmpty().sortedBy { it.createdAt }.map { card to it } }
            if (items.isEmpty()) {
                throw IllegalStateException("分组“$groupName”中没有可检查的历史快照")
            }
            val (results, cancelled) = repo.analyzeSnapshots(
                items, isCancelled = { cancelRequested || !jobContext.isActive }, onProgress = progress
            )
            if (cancelled) throw CancellationException("用户取消")
            val summary = LocalFileAnalyzer.aggregate(results)
            val report = ReportCenter.batchHealth(summary, groupName = groupName)
            TaskResult(
                detail = "分组“$groupName”：${summary.total} 个快照；完好 ${summary.healthy}，证据不完整 ${summary.partialEvidence}，结构异常 ${summary.attention}，无法读取 ${summary.unreadable}",
                targetTab = 1, report = report, healthSummary = summary
            )
        }
    }

    fun generateLibraryStatisticsReport() {
        startTask("生成资料库批量统计报告") { progress ->
            progress(0, 1)
            val allCards = repo.allCards()
            val active = allCards.count { it.deletedAt == null }
            val trash = allCards.size - active
            val snaps = repo.allSnapshots()
            val missing = repo.findMissingFiles().size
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
                detail = "资料 ${stats.activeCards} 项（回收站 ${stats.trashCards}）、快照 ${stats.totalSnapshots} 个、逻辑容量 ${formatByteCount(stats.totalBytes)}；缺失文件提示 ${stats.missingFiles} 条。",
                targetTab = 2, report = report
            )
        }
    }

    // ------------------------------ 工作流 3 / 历史快照差异 ------------------------------

    fun analyzeSnapshotDiff() {
        val a = _state.value.snapshotAId
        val b = _state.value.snapshotBId
        if (a == null || b == null) {
            _state.update { it.copy(error = "请先分别选择快照 A 与快照 B") }
            return
        }
        if (a == b) {
            _state.update { it.copy(error = "快照 A 与快照 B 不能是同一个快照") }
            return
        }
        startTask("历史快照差异分析（Diff 2.0）") { progress ->
            progress(0, 3)
            val snapA = repo.getSnapshot(a) ?: throw IllegalArgumentException("快照 A 不存在或已被彻底删除")
            val snapB = repo.getSnapshot(b) ?: throw IllegalArgumentException("快照 B 不存在或已被彻底删除")
            val cardA = repo.getCard(snapA.cardId)
            val cardB = repo.getCard(snapB.cardId)
            val nameA = cardA?.name ?: "已移除资料"
            val nameB = cardB?.name ?: "已移除资料"
            val bytesA = repo.readSnapshotBytes(snapA) ?: throw IllegalArgumentException("快照 A 文件缺失或无法读取")
            val bytesB = repo.readSnapshotBytes(snapB) ?: throw IllegalArgumentException("快照 B 文件缺失或无法读取")
            val linesA = diffLines(bytesA, snapA, "快照 A")
            val linesB = diffLines(bytesB, snapB, "快照 B")
            if (cancelRequested) throw CancellationException("用户取消")
            progress(1, 3)
            val titleA = "$nameA · ${snapA.id.take(8)}"
            val titleB = "$nameB · ${snapB.id.take(8)}"
            val diff = withContext(Dispatchers.Default) {
                EditorDiffer.diff(titleA, linesA, titleB, linesB)
            }
            if (cancelRequested) throw CancellationException("用户取消")
            progress(2, 3)
            val report = ReportCenter.diffSummary(diff, subjectLabel = "$titleA ↔ $titleB")
            progress(3, 3)
            val summary = diff.summary
            TaskResult(
                detail = "变化块 ${summary.changedBlocks}，未知块 ${summary.unknownBlocks}，单侧块 ${summary.oneSidedBlocks}，变化扇区 ${summary.changedSectors}。未知证据不作为损坏或已变化。",
                targetTab = 2, report = report
            )
        }
    }

    /**
     * Diff 2.0 的输入适配：文本快照按 UTF-8 解析；MFD 二进制仅在容量属于标准
     * 320 / 1024 / 2048 / 4096 字节时按原始扇区/块布局无损展开。其他容量明确拒绝，
     * 不把二进制字节误当文本，也不补零或截断。
     */
    private fun diffLines(bytes: ByteArray, snapshot: SnapshotEntity, label: String): Array<String> {
        val format = SnapshotFormat.fromName(snapshot.format).takeIf { it != SnapshotFormat.UNKNOWN }
            ?: SnapshotFormat.fromFileName(snapshot.originalFileName)
        if (format == SnapshotFormat.DUMP_BINARY) {
            return LocalFileAnalyzer.binaryDumpLines(bytes)
                ?: throw IllegalArgumentException(
                    "$label 为二进制镜像，但容量 ${bytes.size} 字节不在支持范围（320 / 1024 / 2048 / 4096 字节）；未进行差异比较"
                )
        }
        return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF").lines().toTypedArray()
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
        _state.update { it.copy(focusTaskId = taskId, tab = tab) }
    }

    fun previewReport(taskId: String) {
        if (_state.value.tasks.firstOrNull { it.id == taskId }?.report == null) return
        _state.update { it.copy(focusTaskId = taskId, tab = 2) }
    }

    /** 用户明确点击导出按钮后才渲染；bytes 暂存在内存，由系统 CreateDocument 选择器决定保存位置。 */
    fun requestExport(format: ReportFormat) {
        val doc = _state.value.focusedReport ?: run {
            _state.update { it.copy(error = "当前没有可导出的报告，请先生成分析报告") }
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
                _state.update { it.copy(error = "报告渲染失败：${t.message ?: "未知错误"}") }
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
            _state.update { it.copy(message = "已取消导出；没有写入任何文件") }
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "w") ?: error("无法打开输出位置")
                    out.use { it.write(request.bytes); it.flush() }
                    true
                }.getOrDefault(false)
            }
            _state.update {
                if (ok) it.copy(message = "报告已导出：${request.fileName}（仅保存到你选择的位置）", error = null)
                else it.copy(error = "报告写入所选位置失败；请重新选择保存位置后重试", message = null)
            }
        }
    }

    /** 分享时仅在 cacheDir/report-exports 写入一份脱敏报告；下一次分享与 ViewModel 清理时回收。 */
    fun requestShare(format: ReportFormat) {
        val doc = _state.value.focusedReport ?: run {
            _state.update { it.copy(error = "当前没有可分享的报告，请先生成分析报告") }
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
                _state.update { it.copy(error = "准备分享文件失败：${t.message ?: "未知错误"}") }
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
        return Intent.createChooser(send, "分享脱敏报告").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { File(context.cacheDir, "report-exports").listFiles()?.forEach { it.delete() } }
    }
}
