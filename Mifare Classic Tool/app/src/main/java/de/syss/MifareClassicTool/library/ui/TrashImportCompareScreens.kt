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
import de.syss.MifareClassicTool.R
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
                        title = { Text(tr(R.string.p23_trash_title)) },
                        navigationIcon = { TextButton(onClick = { finish() }) { Text(tr(R.string.p23_back)) } }
                    )
                }) { padding ->
                    if (items.isEmpty()) {
                        Column(
                            Modifier.padding(padding).fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(tr(R.string.p23_trash_empty_title), fontWeight = FontWeight.SemiBold)
                            Text(tr(R.string.p23_trash_empty_desc), fontSize = 12.sp)
                        }
                    } else {
                        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                            items(items, key = { it.card.id }) { item ->
                                Card(Modifier.fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(item.card.name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            tr(R.string.p23_trash_deleted_at, (item.card.deletedAt ?: 0L).asReadableTime(), item.snapshotCount),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row {
                                            TextButton(onClick = { vm.restore(item.card.id) }) { Text(tr(R.string.p23_trash_restore)) }
                                            TextButton(onClick = { pendingPurge = item }) { Text(tr(R.string.p23_trash_purge)) }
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
                        title = { Text(tr(R.string.p23_trash_purge_title, item.card.name)) },
                        text = { Text(tr(R.string.p23_trash_purge_desc)) },
                        confirmButton = {
                            TextButton(onClick = { vm.purge(item.card.id); pendingPurge = null }) { Text(tr(R.string.p23_trash_purge)) }
                        },
                        dismissButton = { TextButton(onClick = { pendingPurge = null }) { Text(tr(R.string.p23_cancel)) } }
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
            title = { Text(tr(R.string.p23_migrate_title)) },
            navigationIcon = { TextButton(onClick = onBack) { Text(tr(R.string.p23_back)) } }
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                tr(R.string.p23_migrate_notice),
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
                    Text(tr(R.string.p23_migrate_empty_title), fontWeight = FontWeight.SemiBold)
                    Text(tr(R.string.p23_migrate_empty_desc), fontSize = 12.sp)
                }
                else -> {
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(onClick = { selected = files.map { it.file.absolutePath }.toSet() }) { Text(tr(R.string.p23_migrate_select_all)) }
                        TextButton(onClick = { selected = emptySet() }) { Text(tr(R.string.p23_migrate_select_none)) }
                        TextButton(
                            onClick = {
                                importing = true
                                vm.importLegacy(files.filter { it.file.absolutePath in selected }) { result ->
                                    importing = false
                                    outcome = result
                                }
                            }
                        ) { Text(tr(R.string.p23_migrate_import_selected, selected.size)) }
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
                                        tr(
                                            R.string.p23_migrate_item_meta,
                                            file.sizeBytes / 1024,
                                            (file.sectorCount ?: "?").toString(),
                                            if (file.alreadyImported) tr(R.string.p23_migrate_imported_suffix) else ""
                                        ),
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
            title = { Text(tr(R.string.p23_migrate_done_title)) },
            text = {
                Column {
                    Text(tr(R.string.p23_migrate_imported, result.imported))
                    Text(tr(R.string.p23_migrate_duplicates, result.duplicates))
                    Text(tr(R.string.p23_migrate_failed, result.failed))
                    result.errors.take(3).forEach { Text(it, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = { outcome = null; onBack() }) { Text(tr(R.string.p23_migrate_done)) }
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
    val oldLabel: String? = null,
    val newLabel: String? = null,
    val errorRes: Int? = null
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
                _state.value = CompareUiState(loading = false, errorRes = R.string.p23_compare_err_not_found)
                return@launch
            }
            val oldLines = repo.readSnapshotText(old)
            val newLines = repo.readSnapshotText(new)
            if (oldLines == null || newLines == null) {
                _state.value = CompareUiState(loading = false, errorRes = R.string.p23_compare_err_file_missing)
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
            title = { Text(tr(R.string.p23_compare_title)) },
            navigationIcon = { TextButton(onClick = onBack) { Text(tr(R.string.p23_back)) } }
        )
    }) { padding ->
        when {
            state.loading -> Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(top = 32.dp))
            }
            state.errorRes != null -> Column(Modifier.padding(padding).fillMaxSize().padding(32.dp)) {
                Text(tr(state.errorRes), color = MaterialTheme.colorScheme.error)
            }
            else -> {
                val diff = state.diff
                LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                "${state.oldLabel ?: tr(R.string.p23_compare_old_version)}  →  ${state.newLabel ?: tr(R.string.p23_compare_new_version)}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                tr(
                                    R.string.p23_compare_summary_blocks,
                                    diff?.sameBlocks ?: 0,
                                    diff?.changedBlocks ?: 0,
                                    diff?.unknownBlocks ?: 0,
                                    diff?.oneSidedSectors ?: 0
                                ),
                                fontSize = 12.sp
                            )
                            Text(
                                tr(R.string.p23_compare_summary_ac, diff?.changedAcSectors ?: 0, diff?.changedValueBlocks ?: 0),
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                tr(R.string.p23_compare_unknown_notice),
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
                                    tr(R.string.p23_compare_sector_line, sector.sectorIndex, changed, unknown, sector.trailerStatus.toString()),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                sector.blocks.filter { it.status != DiffStatus.SAME }.take(4).forEach { block ->
                                    Text(
                                        "Block ${block.blockIndex}: ${block.status}  ${block.oldHex ?: "--"} → ${block.newHex ?: "--"}",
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
