package de.syss.MifareClassicTool.library.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.library.domain.CardListItem
import de.syss.MifareClassicTool.library.domain.CardSort
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.FolderFilter
import de.syss.MifareClassicTool.library.domain.LibraryFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val libraryTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

internal fun Long.asReadableTime(): String = libraryTimeFormat.format(Date(this))

internal fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

class LibraryActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: LibraryViewModel = viewModel()
                LibraryRoute(vm, onBack = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryRoute(vm: LibraryViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showNewDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showTypeMenu by remember { mutableStateOf(false) }
    var showFolderMenu by remember { mutableStateOf(false) }
    var showIntegrity by remember { mutableStateOf(false) }
    var integrity by remember { mutableStateOf<LibraryViewModel.IntegrityReport?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFromUri(uri, queryDisplayName(context, uri))
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.showMessage(null)
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.showError(null)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("卡片资料库") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = { vm.toggleGrid() }) {
                        Text(if (state.gridMode) "列表" else "网格")
                    }
                    Box {
                        TextButton(onClick = { menuExpanded = true }) { Text("更多") }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("从文件导入") }, onClick = {
                                menuExpanded = false
                                importLauncher.launch(arrayOf("*/*"))
                            })
                            DropdownMenuItem(text = { Text("迁入旧 Dump 文件") }, onClick = {
                                menuExpanded = false
                                LegacyImportActivity.start(context)
                            })
                            DropdownMenuItem(text = { Text("回收站") }, onClick = {
                                menuExpanded = false
                                TrashActivity.start(context)
                            })
                            DropdownMenuItem(text = { Text("备份与恢复") }, onClick = {
                                menuExpanded = false
                                BackupActivity.start(context)
                            })
                            DropdownMenuItem(text = { Text("完整性检查") }, onClick = {
                                menuExpanded = false
                                vm.checkIntegrity { report ->
                                    integrity = report
                                    showIntegrity = true
                                }
                            })
                            DropdownMenuItem(text = { Text("新建卡片") }, onClick = {
                                menuExpanded = false
                                showNewDialog = true
                            })
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNewDialog = true }) { Text("＋", fontSize = 24.sp) }
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            OutlinedTextField(
                value = state.filter.query,
                onValueChange = vm::updateQuery,
                singleLine = true,
                placeholder = { Text("搜索名称、备注、标签") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            FilterRow(
                filter = state.filter,
                onFavorites = { vm.setFavoritesOnly(it) },
                onSort = { showSortMenu = true },
                onType = { showTypeMenu = true },
                onFolder = { showFolderMenu = true },
                onClear = { vm.clearFilters() },
                active = state.filter.isActive
            )

            state.stats?.let { stats ->
                Text(
                    "共 ${stats.activeCards} 条资料 · ${stats.snapshots} 个快照 · 回收站 ${stats.trashCards}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.visibleItems.isEmpty() -> EmptyLibrary(
                    filtered = state.isFiltered,
                    onCreate = { showNewDialog = true },
                    onClearFilter = { vm.clearFilters() }
                )
                state.gridMode -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    gridItems(state.visibleItems, key = { it.card.id }) { item ->
                        GridCard(item, onOpen = { CardDetailActivity.start(context, item.card.id) })
                    }
                }
                else -> LazyColumn(contentPadding = PaddingValues(12.dp)) {
                    items(state.visibleItems, key = { it.card.id }) { item ->
                        CardRow(
                            item = item,
                            onOpen = { CardDetailActivity.start(context, item.card.id) },
                            onFavorite = { vm.toggleFavorite(item.card.id, !item.card.isFavorite) },
                            onTrash = { vm.moveToTrash(item.card.id) }
                        )
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        NewCardDialog(
            folders = state.folders.map { it.name },
            onDismiss = { showNewDialog = false },
            onConfirm = { name, notes, folderName ->
                vm.createCard(name, notes, folderId = null) { id ->
                    showNewDialog = false
                    CardDetailActivity.start(context, id)
                }
                if (folderName != null) {
                    // 分组名 → id 的解析由详情页的"分组"操作完成，避免在此处额外往返。
                }
            }
        )
    }

    if (showSortMenu) {
        OptionDialog(
            title = "排序方式",
            options = CardSort.entries.map { it.label to it },
            selected = state.filter.sort,
            onDismiss = { showSortMenu = false },
            onPick = { sort -> sort?.let { vm.setSort(it) }; showSortMenu = false }
        )
    }
    if (showTypeMenu) {
        OptionDialog(
            title = "按卡型筛选",
            options = listOf<Pair<String, CardType?>>("全部" to null) +
                CardType.entries.filter { it != CardType.UNKNOWN }.map { it.label to it },
            selected = state.filter.cardType,
            onDismiss = { showTypeMenu = false },
            onPick = { type -> vm.setType(type); showTypeMenu = false }
        )
    }
    if (showFolderMenu) {
        OptionDialog(
            title = "按分组筛选",
            options = listOf<Pair<String, FolderFilter>>("全部" to FolderFilter.All, "未分组" to FolderFilter.Unfiled) +
                state.folders.map { it.name to FolderFilter.Only(it.id) },
            selected = state.filter.folder,
            onDismiss = { showFolderMenu = false },
            onPick = { folder -> folder?.let { vm.setFolderFilter(it) }; showFolderMenu = false }
        )
    }
    if (showIntegrity) {
        IntegrityDialog(
            report = integrity,
            onDismiss = { showIntegrity = false },
            onDeleteOrphans = { files ->
                vm.deleteOrphans(files) { showIntegrity = false }
            }
        )
    }
}

@Composable
private fun FilterRow(
    filter: LibraryFilter,
    onFavorites: (Boolean) -> Unit,
    onSort: () -> Unit,
    onType: () -> Unit,
    onFolder: () -> Unit,
    onClear: () -> Unit,
    active: Boolean
) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = filter.favoritesOnly,
            onClick = { onFavorites(!filter.favoritesOnly) },
            label = { Text("收藏") }
        )
        AssistChip(onClick = onFolder, label = { Text("分组") })
        AssistChip(onClick = onType, label = { Text("卡型") })
        AssistChip(onClick = onSort, label = { Text(filter.sort.label) })
        if (active) {
            TextButton(onClick = onClear) { Text("清除筛选") }
        }
    }
}

@Composable
private fun CardRow(
    item: CardListItem,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onTrash: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.card.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        CardType.fromName(item.card.cardType).capacitySummary(item.card.sectorCount),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onFavorite) {
                    Text(if (item.card.isFavorite) "★" else "☆", fontSize = 18.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item.folderName?.let { LibraryChip(it) }
                item.tags.take(3).forEach { LibraryChip("#$it") }
                Spacer(Modifier.weight(1f))
                Text("${item.snapshotCount} 版本", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "更新于 ${item.card.updatedAt.asReadableTime()}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpen) { Text("打开") }
                TextButton(onClick = onTrash) { Text("移入回收站") }
            }
        }
    }
}

@Composable
internal fun LibraryChip(text: String) {
    Box(
        Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun GridCard(item: CardListItem, onOpen: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                item.card.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                CardType.fromName(item.card.cardType).capacitySummary(item.card.sectorCount),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${item.snapshotCount} 版本", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (item.card.isFavorite) Text("★", fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun EmptyLibrary(filtered: Boolean, onCreate: () -> Unit, onClearFilter: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (filtered) "没有符合条件的资料" else "资料库还是空的",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (filtered) "试试清除筛选，或换个关键词" else "把已有 Dump 文件迁入，或新建一条资料开始记录版本",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        if (filtered) TextButton(onClick = onClearFilter) { Text("清除筛选") } else TextButton(onClick = onCreate) { Text("新建资料") }
    }
}

@Composable
private fun NewCardDialog(
    folders: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var folderIndex by remember { mutableStateOf(-1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建卡片资料") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("备注") }, minLines = 2)
                if (folders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("分组", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = folderIndex == -1, onClick = { folderIndex = -1 }, label = { Text("未分组") })
                        folders.forEachIndexed { index, folder ->
                            FilterChip(
                                selected = folderIndex == index,
                                onClick = { folderIndex = index },
                                label = { Text(folder) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(name.ifBlank { "未命名卡片" }, notes, folders.getOrNull(folderIndex))
                }
            ) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun <T> OptionDialog(
    title: String,
    options: List<Pair<String, T?>>,
    selected: T?,
    onDismiss: () -> Unit,
    onPick: (T?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (label, value) ->
                    TextButton(onClick = { onPick(value) }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            label + if (value == selected) "  ✓" else "",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun IntegrityDialog(
    report: LibraryViewModel.IntegrityReport?,
    onDismiss: () -> Unit,
    onDeleteOrphans: (List<java.io.File>) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("完整性检查") },
        text = {
            Column {
                val missing = report?.missing?.size ?: 0
                val orphans = report?.orphans ?: emptyList()
                Text("数据库记录缺失文件：$missing 个")
                Spacer(Modifier.height(6.dp))
                Text("未被引用的孤立文件：${orphans.size} 个")
                if (missing > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text("缺失文件的快照会在详情页标记为「文件缺失」，不会自动删除记录。", fontSize = 11.sp)
                }
                if (orphans.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("清理孤立文件前请确认不再需要它们；此操作不可撤销。", fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            if ((report?.orphans?.size ?: 0) > 0) {
                TextButton(onClick = { onDeleteOrphans(report!!.orphans) }) { Text("清理孤立文件") }
            } else {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
