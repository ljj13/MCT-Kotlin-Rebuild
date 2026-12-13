package de.syss.MifareClassicTool.library.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.M1Differ
import de.syss.MifareClassicTool.M1Diff
import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.domain.CardListItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// 回收站
// ---------------------------------------------------------------------------

class TrashViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = LibraryRepository(application, LibraryDatabaseProvider.get(application))

    private val _items = MutableStateFlow<List<CardListItem>>(emptyList())
    val items: StateFlow<List<CardListItem>> = _items.asStateFlow()

    init {
        viewModelScope.launch {
            repo.observeTrash().collect { _items.value = it }
        }
    }

    fun restore(cardId: String) {
        viewModelScope.launch { runCatching { repo.restoreFromTrash(cardId) } }
    }

    fun purge(cardId: String) {
        viewModelScope.launch { runCatching { repo.purgeCard(cardId) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class TrashActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: TrashViewModel = viewModel()
                val items by vm.items.collectAsStateWithLifecycle()
                var pendingPurge by remember { mutableStateOf<CardListItem?>(null) }

                Scaffold(topBar = {
                    TopAppBar(
                        title = { Text("回收站") },
                        navigationIcon = { TextButton(onClick = { finish() }) { Text("返回") } }
                    )
                }) { padding ->
                    if (items.isEmpty()) {
                        Column(
                            Modifier.padding(padding).fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("回收站是空的", fontWeight = FontWeight.SemiBold)
                            Text("移入回收站的资料会保留在这里，可随时恢复", fontSize = 12.sp)
                        }
                    } else {
                        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                            items(items, key = { it.card.id }) { item ->
                                Card(Modifier.fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(item.card.name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "删除于 ${(item.card.deletedAt ?: 0L).asReadableTime()} · ${item.snapshotCount} 个版本",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row {
                                            TextButton(onClick = { vm.restore(item.card.id) }) { Text("恢复") }
                                            TextButton(onClick = { pendingPurge = item }) { Text("彻底删除") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                pendingPurge?.let { item ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pendingPurge = null },
                        title = { Text("彻底删除「${item.card.name}」？") },
                        text = { Text("将删除资料、全部快照记录与磁盘文件，不可撤销。") },
                        confirmButton = {
                            TextButton(onClick = { vm.purge(item.card.id); pendingPurge = null }) { Text("彻底删除") }
                        },
                        dismissButton = { TextButton(onClick = { pendingPurge = null }) { Text("取消") } }
                    )
                }
            }
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, TrashActivity::class.java))
        }
    }
}

// ---------------------------------------------------------------------------
// 旧文件迁移
// ---------------------------------------------------------------------------

class LegacyImportActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: LibraryViewModel = viewModel()
                LegacyImportRoute(vm, onBack = { finish() })
            }
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, LegacyImportActivity::class.java))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegacyImportRoute(vm: LibraryViewModel, onBack: () -> Unit) {
    var files by remember { mutableStateOf<List<LibraryRepository.LegacyDumpFile>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var outcome by remember { mutableStateOf<LibraryRepository.ImportOutcome?>(null) }
    var importing by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        vm.loadLegacyFiles { loaded ->
            files = loaded
            selected = loaded.filter { !it.alreadyImported }.map { it.file.absolutePath }.toSet()
            scanning = false
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("迁入旧 Dump 文件") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "只读取旧文件，不会删除、改名或覆盖任何原始文件。已导入过的内容会自动识别。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            when {
                scanning -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.padding(top = 32.dp))
                }
                files.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("没有找到旧 Dump 文件", fontWeight = FontWeight.SemiBold)
                    Text("旧文件目录为空时，可直接在资料库里用「从文件导入」", fontSize = 12.sp)
                }
                else -> {
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(onClick = { selected = files.map { it.file.absolutePath }.toSet() }) { Text("全选") }
                        TextButton(onClick = { selected = emptySet() }) { Text("全不选") }
                        TextButton(
                            onClick = {
                                importing = true
                                vm.importLegacy(files.filter { it.file.absolutePath in selected }) { result ->
                                    importing = false
                                    outcome = result
                                }
                            }
                        ) { Text("导入选中（${selected.size}）") }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(files, key = { it.file.absolutePath }) { file ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selected = if (file.file.absolutePath in selected) {
                                            selected - file.file.absolutePath
                                        } else {
                                            selected + file.file.absolutePath
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = file.file.absolutePath in selected,
                                    onCheckedChange = {
                                        selected = if (it) selected + file.file.absolutePath else selected - file.file.absolutePath
                                    }
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${file.sizeBytes / 1024} KB · ${file.sectorCount ?: "?"} 扇区" +
                                            if (file.alreadyImported) " · 已导入" else "",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (importing) {
                        CircularProgressIndicator(Modifier.padding(8.dp))
                    }
                }
            }
        }
    }

    outcome?.let { result ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { outcome = null },
            title = { Text("迁移完成") },
            text = {
                Column {
                    Text("成功导入：${result.imported}")
                    Text("跳过重复：${result.duplicates}")
                    Text("失败：${result.failed}")
                    result.errors.take(3).forEach { Text(it, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = { outcome = null; onBack() }) { Text("完成") }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// 快照对比
// ---------------------------------------------------------------------------

data class CompareUiState(
    val loading: Boolean = true,
    val diff: M1Diff? = null,
    val oldLabel: String = "旧版本",
    val newLabel: String = "新版本",
    val error: String? = null
)

class SnapshotCompareViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = LibraryRepository(application, LibraryDatabaseProvider.get(application))
    private val _state = MutableStateFlow(CompareUiState())
    val state: StateFlow<CompareUiState> = _state.asStateFlow()

    fun load(oldId: String, newId: String) {
        viewModelScope.launch {
            val old = repo.getSnapshot(oldId)
            val new = repo.getSnapshot(newId)
            if (old == null || new == null) {
                _state.value = CompareUiState(loading = false, error = "快照不存在")
                return@launch
            }
            val oldLines = repo.readSnapshotText(old)
            val newLines = repo.readSnapshotText(new)
            if (oldLines == null || newLines == null) {
                _state.value = CompareUiState(loading = false, error = "快照文件缺失，无法对比")
                return@launch
            }
            val diff = M1Differ.diff(oldLines.toTypedArray(), newLines.toTypedArray())
            _state.value = CompareUiState(
                loading = false,
                diff = diff,
                oldLabel = old.createdAt.asReadableTime(),
                newLabel = new.createdAt.asReadableTime()
            )
        }
    }
}

class SnapshotCompareActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val oldId = intent?.getStringExtra(EXTRA_OLD)
        val newId = intent?.getStringExtra(EXTRA_NEW)
        if (oldId == null || newId == null) {
            finish()
            return
        }
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: SnapshotCompareViewModel = viewModel()
                androidx.compose.runtime.LaunchedEffect(oldId, newId) { vm.load(oldId, newId) }
                val state by vm.state.collectAsStateWithLifecycle()
                CompareScreen(state, onBack = { finish() })
            }
        }
    }

    companion object {
        private const val EXTRA_OLD = "de.syss.MifareClassicTool.library.OLD_SNAPSHOT"
        private const val EXTRA_NEW = "de.syss.MifareClassicTool.library.NEW_SNAPSHOT"

        fun start(context: Context, oldId: String, newId: String) {
            context.startActivity(
                Intent(context, SnapshotCompareActivity::class.java)
                    .putExtra(EXTRA_OLD, oldId)
                    .putExtra(EXTRA_NEW, newId)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompareScreen(state: CompareUiState, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("版本对比") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
        )
    }) { padding ->
        when {
            state.loading -> Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(top = 32.dp))
            }
            state.error != null -> Column(Modifier.padding(padding).fillMaxSize().padding(32.dp)) {
                Text(state.error, color = MaterialTheme.colorScheme.error)
            }
            else -> {
                val diff = state.diff
                LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Text("${state.oldLabel}  →  ${state.newLabel}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "相同 ${diff?.sameBlocks ?: 0} 块 · 变化 ${diff?.changedBlocks ?: 0} 块 · " +
                                    "未知 ${diff?.unknownBlocks ?: 0} 块 · 单侧扇区 ${diff?.oneSidedSectors ?: 0}",
                                fontSize = 12.sp
                            )
                            Text(
                                "AC 变化扇区 ${diff?.changedAcSectors ?: 0} · 值块数值变化 ${diff?.changedValueBlocks ?: 0}",
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "未知字段不会被当作变化，缺失字段不会被当作零值。",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(diff?.sectors ?: emptyList(), key = { it.sectorIndex }) { sector ->
                        val changed = sector.blocks.count { it.status == DiffStatus.CHANGED }
                        val unknown = sector.blocks.count { it.status == DiffStatus.UNKNOWN }
                        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(10.dp)) {
                                Text(
                                    "扇区 ${sector.sectorIndex} · 变化 $changed · 未知 $unknown · 尾部 ${sector.trailerStatus}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                sector.blocks.filter { it.status != DiffStatus.SAME }.take(4).forEach { block ->
                                    Text(
                                        "块 ${block.blockIndex}: ${block.status}  ${block.oldHex ?: "--"} → ${block.newHex ?: "--"}",
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
