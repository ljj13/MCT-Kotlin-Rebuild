package de.syss.MifareClassicTool.editor.diff

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportDocument
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.ui.localizedAppContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 差异比较一侧的数据源。 */
data class DiffSource(
    val title: String,
    val subtitle: String?,
    val lines: Array<String>,
    /** 资料库快照 id；用于从 Diff 2.0 跳到分析中心/编辑器。 */
    val snapshotId: String? = null
)

/** 资料库快照选择项；覆盖所有快照，包括回收站卡片的快照。 */
data class DiffSnapshotChoice(
    val snapshotId: String,
    val cardName: String,
    val createdAt: Long,
    val sourceLabel: String,
    val sizeBytes: Long,
    val formatLabel: String? = null,
    val removedCard: Boolean = false
)

data class Diff2UiState(
    val sideA: DiffSource? = null,
    val sideB: DiffSource? = null,
    val diff: EditorDiff? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val onlyDifferences: Boolean = true,
    val sectorFilter: Int? = null,
    val showSensitive: Boolean = false,
    val showSemantic: Boolean = true,
    val changeIndex: Int = 0,
    val snapshotChoices: List<DiffSnapshotChoice> = emptyList(),
    val snapshotLoading: Boolean = false,
    val message: String? = null
) {
    val bothLoaded: Boolean get() = sideA != null && sideB != null

    /** P24.2: only confirmed CHANGED blocks in the active sector scope. */
    val navigationRows: List<DiffRowKey>
        get() = diff?.changedRowsFor(sectorFilter) ?: emptyList()

    /** UNKNOWN / ONE_SIDED are never counted as changed. */
    val changeCount: Int get() = navigationRows.size

    val rows: List<DiffDisplayRow>
        get() = diff?.displayRows(onlyDifferences, sectorFilter) ?: emptyList()

    val sectorOptions: List<Int>
        get() = diff?.sectors?.filter { it.hasDifferences }?.map { it.sectorNumber } ?: emptyList()
}

/**
 * P21.1 / P24.2 Diff 2.0 ViewModel：只读差异比较、统一来源加载与脱敏导出。
 *
 * 所有文件读取/差异计算在后台线程完成；界面只消费不可变状态。
 */
class Diff2ViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context get() = getApplication<Application>().localizedAppContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var state by mutableStateOf(Diff2UiState())
        private set

    /** Invalidates stale background diff results after clear/swap/new input. */
    private var computeGeneration = 0

    // ------------------------------------------------------------------
    // 数据源加载
    // ------------------------------------------------------------------

    fun loadLocalFile(side: Int, uri: Uri, displayName: String?) {
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error(context.resources.getString(R.string.p24_diff_err_open_local))
                    if (bytes.size > MAX_FILE_BYTES) {
                        error(context.resources.getString(R.string.p24_diff_err_file_too_large))
                    }
                    val lines = try {
                        DiffSourceLoader.decodeLocalBytes(bytes, displayName)
                    } catch (e: DiffSourceLoader.UnsupportedBinaryCapacityException) {
                        throw IllegalArgumentException(
                            context.resources.getString(R.string.p24_diff_err_binary_capacity, e.actualBytes.toString())
                        )
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException(
                            e.message ?: context.resources.getString(R.string.p24_diff_err_decode_local)
                        )
                    }
                    LocalFilePayload(bytes.size, lines)
                }
            }
            val payload = result.getOrNull()
            if (payload == null) {
                state = state.copy(
                    loading = false,
                    error = context.resources.getString(
                        R.string.p24_diff_err_read,
                        result.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                    )
                )
                return@launch
            }
            val title = displayName?.takeIf { it.isNotBlank() }
                ?: context.resources.getString(R.string.p24_diff_local_default)
            applySide(
                side,
                DiffSource(
                    title = title,
                    subtitle = context.resources.getString(
                        R.string.p24_diff_local_meta,
                        payload.sizeBytes.toString(),
                        payload.lines.size.toString()
                    ),
                    lines = payload.lines
                )
            )
        }
    }

    /** Loads one snapshot into the requested side through [DiffSourceLoader]. */
    fun loadSnapshot(side: Int, snapshotId: String) {
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    readSnapshotSource(repository, snapshotId)
                }
            }
            val source = result.getOrNull()
            if (source == null) {
                state = state.copy(
                    loading = false,
                    error = context.resources.getString(
                        R.string.p24_diff_err_read,
                        result.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                    )
                )
                return@launch
            }
            applySide(side, source)
        }
    }

    /**
     * P24.2: opens preselected library snapshot(s) into A/B. Either id may be
     * null: the supplied side is loaded and the other can still be chosen.
     * Both null only opens the picker. Removed cards and missing/corrupt
     * snapshots produce a localised error and never crash the activity.
     */
    fun openSnapshots(aSnapshotId: String? = null, bSnapshotId: String? = null) {
        val aId = aSnapshotId?.trim()?.takeIf { it.isNotEmpty() }
        val bId = bSnapshotId?.trim()?.takeIf { it.isNotEmpty() }
        if (aId == null && bId == null) {
            if (!state.loading) openSnapshotChoices()
            return
        }
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    val aResult = aId?.let { id -> runCatching { readSnapshotSource(repository, id) } }
                    val bResult = bId?.let { id -> runCatching { readSnapshotSource(repository, id) } }
                    Pair(aResult, bResult)
                }
            }
            val pair = loaded.getOrNull()
            if (pair == null) {
                state = state.copy(
                    loading = false,
                    error = context.resources.getString(
                        R.string.p24_diff_err_read,
                        loaded.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                    )
                )
                return@launch
            }
            val aSource = pair.first?.getOrNull()
            val bSource = pair.second?.getOrNull()
            val errors = ArrayList<String>()
            pair.first?.exceptionOrNull()?.let {
                errors += context.resources.getString(
                    R.string.p24_diff_err_side_a,
                    it.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                )
            }
            pair.second?.exceptionOrNull()?.let {
                errors += context.resources.getString(
                    R.string.p24_diff_err_side_b,
                    it.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                )
            }
            val newSideA = aSource ?: state.sideA
            val newSideB = bSource ?: state.sideB
            val changed = aSource != null || bSource != null
            state = state.copy(
                sideA = newSideA,
                sideB = newSideB,
                loading = false,
                error = errors.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                // Never show a diff/report built from a stale or mismatched pair.
                diff = if (newSideA == null || newSideB == null || errors.isNotEmpty()) null else state.diff,
                changeIndex = 0,
                sectorFilter = null
            )
            if (changed && errors.isEmpty() && newSideA != null && newSideB != null) {
                recompute()
            }
        }
    }

    /** A = the editor's current in-memory buffer; the user can then choose B. */
    fun openEditorBuffer(aTitle: String, aLines: Array<String>) {
        if (state.loading) return
        val title = aTitle.ifBlank { context.resources.getString(R.string.p24_diff_editor_default_title) }
        state = state.copy(
            sideA = DiffSource(
                title = title,
                subtitle = context.resources.getString(R.string.p24_diff_editor_meta, aLines.size.toString()),
                lines = aLines
            ),
            error = null,
            message = null,
            changeIndex = 0,
            sectorFilter = null
        )
        recompute()
    }

    private suspend fun readSnapshotSource(repository: LibraryRepository, snapshotId: String): DiffSource {
        val snapshot = repository.getSnapshot(snapshotId)
            ?: throw IllegalArgumentException(
                context.resources.getString(R.string.p24_diff_err_snapshot_missing, snapshotId.take(8))
            )
        val card = repository.getCard(snapshot.cardId)
        val removedLabel = context.resources.getString(R.string.p24_diff_removed_card)
        val removed = card == null || card.deletedAt != null
        val cardName = when {
            card == null -> removedLabel
            removed -> "${card.name} · $removedLabel"
            else -> card.name
        }
        val bytes = repository.readSnapshotBytes(snapshot)
            ?: throw IllegalArgumentException(
                context.resources.getString(R.string.p24_diff_err_snapshot_unreadable, snapshot.id.take(8))
            )
        val lines = try {
            DiffSourceLoader.decodeSnapshot(bytes, snapshot.format, snapshot.originalFileName)
        } catch (e: DiffSourceLoader.UnsupportedBinaryCapacityException) {
            throw IllegalArgumentException(
                context.resources.getString(R.string.p24_diff_err_binary_capacity, e.actualBytes.toString())
            )
        }
        return DiffSource(
            title = "$cardName · ${snapshot.id.take(8)}",
            subtitle = snapshotMeta(snapshot),
            lines = lines,
            snapshotId = snapshot.id
        )
    }

    private fun snapshotMeta(snapshot: SnapshotEntity): String {
        val format = DiffSourceLoader.resolveSnapshotFormat(snapshot.format, snapshot.originalFileName)
        return context.resources.getString(
            R.string.p24_diff_snapshot_meta,
            sourceLabel(snapshot.source),
            formatLabel(format),
            snapshot.sizeBytes,
            snapshot.sha256.take(12)
        )
    }

    private fun formatLabel(format: SnapshotFormat): String = when (format) {
        SnapshotFormat.DUMP_BINARY -> context.resources.getString(R.string.p24_diff_format_binary)
        SnapshotFormat.DUMP_TEXT -> context.resources.getString(R.string.p24_diff_format_text)
        SnapshotFormat.UNKNOWN -> context.resources.getString(R.string.p24_diff_format_unknown)
    }

    private fun sourceLabel(raw: String): String = when (
        SnapshotSource.entries.firstOrNull { it.name == raw }
    ) {
        SnapshotSource.LIBRARY_CREATE -> context.resources.getString(R.string.p24_snapshot_source_library_create)
        SnapshotSource.IMPORT_FILE -> context.resources.getString(R.string.p24_snapshot_source_import_file)
        SnapshotSource.MIGRATION -> context.resources.getString(R.string.p24_snapshot_source_migration)
        SnapshotSource.MANUAL_SNAPSHOT -> context.resources.getString(R.string.p24_snapshot_source_manual_snapshot)
        SnapshotSource.SAVE_VERSION -> context.resources.getString(R.string.p24_snapshot_source_save_version)
        SnapshotSource.RESTORE -> context.resources.getString(R.string.p24_snapshot_source_restore)
        null -> raw
    }

    private fun applySide(side: Int, source: DiffSource) {
        state = if (side == SIDE_A) {
            state.copy(sideA = source, changeIndex = 0, sectorFilter = null)
        } else {
            state.copy(sideB = source, changeIndex = 0, sectorFilter = null)
        }
        recompute()
    }

    private fun recompute() {
        val a = state.sideA
        val b = state.sideB
        if (a == null || b == null) {
            computeGeneration++
            state = state.copy(diff = null, loading = false, changeIndex = 0)
            return
        }
        state = state.copy(loading = true, error = null)
        val generation = ++computeGeneration
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching { EditorDiffer.diff(a.title, a.lines, b.title, b.lines) }
            }
            if (generation != computeGeneration) return@launch
            val diff = result.getOrNull()
            if (diff == null) {
                state = state.copy(
                    diff = null,
                    loading = false,
                    error = context.resources.getString(
                        R.string.p24_diff_err_read,
                        result.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                    )
                )
            } else {
                state = state.copy(
                    diff = diff,
                    loading = false,
                    error = null,
                    changeIndex = 0,
                    sectorFilter = null
                )
            }
        }
    }

    fun swapSides() {
        if (state.loading) return
        val a = state.sideA
        state = state.copy(sideA = state.sideB, sideB = a, changeIndex = 0, sectorFilter = null)
        recompute()
    }

    fun clearSide(side: Int) {
        state = if (side == SIDE_A) state.copy(sideA = null) else state.copy(sideB = null)
        recompute()
    }

    // ------------------------------------------------------------------
    // 视图选项
    // ------------------------------------------------------------------

    fun toggleOnlyDifferences() {
        state = state.copy(onlyDifferences = !state.onlyDifferences)
    }

    fun setSectorFilter(sector: Int?) {
        state = state.copy(sectorFilter = sector, changeIndex = 0)
    }

    /** Legacy no-arg toggle kept for existing UI/tests. */
    fun toggleShowSensitive() {
        setSensitiveRevealed(!state.showSensitive)
    }

    /**
     * Reveals masked bytes only in the interactive diff rows. Reports always
     * come from buildReportDocument/buildReport and never consult this flag.
     * Jump index, sector filter and list state stay untouched.
     */
    fun setSensitiveRevealed(reveal: Boolean) {
        state = state.copy(
            showSensitive = reveal,
            message = if (reveal) context.resources.getString(R.string.p24_diff_sensitive_on)
            else context.resources.getString(R.string.p24_diff_sensitive_off)
        )
    }

    fun toggleShowSemantic() {
        state = state.copy(showSemantic = !state.showSemantic)
    }

    /**
     * Moves to the next/previous confirmed CHANGED block in the active sector
     * scope and returns its key for scrolling. UNKNOWN/ONE_SIDED rows are never
     * returned. Traversal order is the pre-P24.2 one.
     */
    fun stepChange(delta: Int): DiffRowKey? {
        val rows = state.navigationRows
        if (rows.isEmpty()) return null
        val current = state.changeIndex.coerceIn(0, rows.lastIndex)
        val next = ((current + delta) % rows.size + rows.size) % rows.size
        state = state.copy(changeIndex = next)
        return rows[next]
    }

    fun displayIndexOf(key: DiffRowKey): Int {
        val diff = state.diff ?: return -1
        return diff.displayIndexOf(state.rows, key)
    }

    // ------------------------------------------------------------------
    // 资料库快照选择
    // ------------------------------------------------------------------

    /** Inventory covers all snapshots, including those of soft-deleted cards. */
    fun openSnapshotChoices() {
        state = state.copy(snapshotLoading = true, snapshotChoices = emptyList(), error = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    val cardsById = repository.allCards().associateBy { it.id }
                    val removedLabel = context.resources.getString(R.string.p24_diff_removed_card)
                    repository.allSnapshots().map { snapshot ->
                        val card = cardsById[snapshot.cardId]
                        val removed = card == null || card.deletedAt != null
                        val cardName = when {
                            card == null -> removedLabel
                            removed -> "${card.name} · $removedLabel"
                            else -> card.name
                        }
                        DiffSnapshotChoice(
                            snapshotId = snapshot.id,
                            cardName = cardName,
                            createdAt = snapshot.createdAt,
                            sourceLabel = sourceLabel(snapshot.source),
                            sizeBytes = snapshot.sizeBytes,
                            formatLabel = formatLabel(
                                DiffSourceLoader.resolveSnapshotFormat(
                                    snapshot.format,
                                    snapshot.originalFileName
                                )
                            ),
                            removedCard = removed
                        )
                    }.sortedByDescending { it.createdAt }
                }
            }
            val choices = result.getOrNull()
            if (choices == null) {
                state = state.copy(
                    snapshotLoading = false,
                    error = context.resources.getString(
                        R.string.p24_diff_err_snapshot_choices,
                        result.exceptionOrNull()?.message ?: context.resources.getString(R.string.p24_diff_err_unknown)
                    )
                )
            } else {
                state = state.copy(snapshotLoading = false, snapshotChoices = choices)
            }
        }
    }

    // ------------------------------------------------------------------
    // 报告 / 消息
    // ------------------------------------------------------------------

    /** Legacy redacted text report; default txt export and existing callers. */
    fun buildReport(): String = state.diff?.exportReport() ?: ""

    /**
     * P24.2 structured redacted report shared with HTML/PDF/Markdown/JSON.
     * Never consults showSensitive.
     */
    fun buildReportDocument(subjectLabel: String? = null): ReportDocument? =
        state.diff?.let { ReportCenter.diffSummary(it, subjectLabel = subjectLabel) }

    fun buildReportBytes(format: ReportFormat, subjectLabel: String? = null): ByteArray? =
        buildReportDocument(subjectLabel)?.let { ReportRenderer.render(it, format) }

    fun buildReportFileName(format: ReportFormat, subjectLabel: String? = null): String? =
        buildReportDocument(subjectLabel)?.let { ReportRenderer.safeFileName(it, format) }

    fun setMessage(message: String?) {
        state = state.copy(message = message)
    }

    fun setError(error: String?) {
        state = state.copy(error = error)
    }

    fun consumeMessage() {
        state = state.copy(message = null)
    }

    /** 供 instrumentation 测试直接注入合成数据，避免依赖 SAF/资料库。 */
    fun openSynthetic(
        aTitle: String,
        aLines: Array<String>,
        bTitle: String,
        bLines: Array<String>,
        onlyDifferences: Boolean = true
    ) {
        state = state.copy(
            sideA = DiffSource(aTitle, context.resources.getString(R.string.p24_diff_synthetic_meta), aLines),
            sideB = DiffSource(bTitle, context.resources.getString(R.string.p24_diff_synthetic_meta), bLines),
            onlyDifferences = onlyDifferences,
            error = null,
            message = null,
            changeIndex = 0,
            sectorFilter = null
        )
        recompute()
    }

    override fun onCleared() {
        computeGeneration++
        scope.cancel()
        super.onCleared()
    }

    private data class LocalFilePayload(val sizeBytes: Int, val lines: Array<String>)

    companion object {
        const val SIDE_A = 0
        const val SIDE_B = 1
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
    }
}
