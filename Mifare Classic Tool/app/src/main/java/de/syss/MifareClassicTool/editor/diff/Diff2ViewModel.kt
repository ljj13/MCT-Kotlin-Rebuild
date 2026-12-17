package de.syss.MifareClassicTool.editor.diff

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.data.LibraryRepository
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
    val lines: Array<String>
)

/** 资料库快照选择项。 */
data class DiffSnapshotChoice(
    val snapshotId: String,
    val cardName: String,
    val createdAt: Long,
    val sourceLabel: String,
    val sizeBytes: Long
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
    val changeCount: Int get() = diff?.changeRows?.size ?: 0
    val rows: List<DiffDisplayRow>
        get() = diff?.displayRows(onlyDifferences, sectorFilter) ?: emptyList()
    val sectorOptions: List<Int>
        get() = diff?.sectors?.filter { it.hasDifferences }?.map { it.sectorNumber } ?: emptyList()
}

/**
 * P21.1 Diff 2.0 ViewModel：只读差异比较。
 *
 * 所有文件读取/差异计算在后台线程完成；界面只消费不可变状态。
 */
class Diff2ViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context get() = getApplication<Application>().applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var state by mutableStateOf(Diff2UiState())
        private set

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
                        ?: error("无法打开所选文件")
                    if (bytes.size > MAX_FILE_BYTES) error("文件过大（上限 2 MB）")
                    val text = String(bytes, Charsets.UTF_8)
                    val lines = text.replace("\r\n", "\n").replace('\r', '\n')
                        .split('\n').toMutableList()
                    while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
                    lines.toTypedArray()
                }
            }
            val lines = result.getOrNull()
            if (lines == null) {
                state = state.copy(
                    loading = false,
                    error = "读取失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                )
                return@launch
            }
            applySide(side, DiffSource(displayName ?: "本地文件", "本地文件", lines))
        }
    }

    fun loadSnapshot(side: Int, snapshotId: String) {
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    val snapshot = repository.getSnapshot(snapshotId) ?: error("快照不存在")
                    val card = repository.getCard(snapshot.cardId)
                    val lines = repository.readSnapshotText(snapshot) ?: error("快照文件缺失或无法读取")
                    Triple(snapshot, card?.name ?: "已删除卡片", lines.toTypedArray())
                }
            }
            val loaded = result.getOrNull()
            if (loaded == null) {
                state = state.copy(
                    loading = false,
                    error = "读取失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                )
                return@launch
            }
            val (snapshot, cardName, lines) = loaded
            applySide(
                side,
                DiffSource(
                    title = "$cardName · ${snapshot.id.take(8)}",
                    subtitle = "资料库快照 ${sourceLabel(snapshot.source)}",
                    lines = lines
                )
            )
        }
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
            state = state.copy(diff = null, loading = false, changeIndex = 0)
            return
        }
        state = state.copy(loading = true, error = null)
        scope.launch {
            val diff = withContext(Dispatchers.Default) {
                EditorDiffer.diff(a.title, a.lines, b.title, b.lines)
            }
            state = state.copy(
                diff = diff,
                loading = false,
                changeIndex = 0,
                sectorFilter = null
            )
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
        state = state.copy(sectorFilter = sector)
    }

    fun toggleShowSensitive() {
        val reveal = !state.showSensitive
        state = state.copy(
            showSensitive = reveal,
            message = if (reveal) "敏感字段已显示（仅本机界面，导出报告始终脱敏）" else "敏感字段已遮蔽"
        )
    }

    fun toggleShowSemantic() {
        state = state.copy(showSemantic = !state.showSemantic)
    }

    /** 跳到上一/下一处差异块，返回其 key（供界面滚动定位）。 */
    fun stepChange(delta: Int): DiffRowKey? {
        val rows = state.diff?.changeRows ?: return null
        if (rows.isEmpty()) return null
        val next = ((state.changeIndex + delta) % rows.size + rows.size) % rows.size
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

    fun openSnapshotChoices() {
        state = state.copy(snapshotLoading = true, snapshotChoices = emptyList(), error = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
                    val cards = repository.allCards().filter { it.deletedAt == null }
                    val choices = ArrayList<DiffSnapshotChoice>()
                    for (card in cards) {
                        val snapshots = repository.snapshotsOf(card.id)
                        for (snapshot in snapshots) {
                            choices += DiffSnapshotChoice(
                                snapshotId = snapshot.id,
                                cardName = card.name,
                                createdAt = snapshot.createdAt,
                                sourceLabel = sourceLabel(snapshot.source),
                                sizeBytes = snapshot.sizeBytes
                            )
                        }
                    }
                    choices.sortedByDescending { it.createdAt }
                }
            }
            val choices = result.getOrNull()
            if (choices == null) {
                state = state.copy(
                    snapshotLoading = false,
                    error = "加载资料库快照失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                )
            } else {
                state = state.copy(snapshotLoading = false, snapshotChoices = choices)
            }
        }
    }

    // ------------------------------------------------------------------
    // 报告 / 消息
    // ------------------------------------------------------------------

    fun buildReport(): String = state.diff?.exportReport() ?: ""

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
            sideA = DiffSource(aTitle, "合成测试数据", aLines),
            sideB = DiffSource(bTitle, "合成测试数据", bLines),
            onlyDifferences = onlyDifferences,
            changeIndex = 0,
            sectorFilter = null
        )
        recompute()
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }

    companion object {
        const val SIDE_A = 0
        const val SIDE_B = 1
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
    }
}

private fun sourceLabel(raw: String): String =
    SnapshotSource.entries.firstOrNull { it.name == raw }?.label ?: raw
