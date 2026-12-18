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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import de.syss.MifareClassicTool.ui.components.MctTopAppBar
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.library.domain.CardListItem
import de.syss.MifareClassicTool.library.domain.CardSort
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.FolderFilter
import de.syss.MifareClassicTool.library.domain.LibraryFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 每次按当前应用 Locale 创建，避免应用内切换语言后仍使用旧 Locale 的缓存 formatter。 */
internal fun Long.asReadableTime(): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(this))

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
    val ops: LibraryBatchViewModel = viewModel()
    val opState by ops.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showNewDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showTypeMenu by remember { mutableStateOf(false) }
    var showFolderMenu by remember { mutableStateOf(false) }
    var showIntegrity by remember { mutableStateOf(false) }
    var integrity by remember { mutableStateOf<LibraryViewModel.IntegrityReport?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    var confirmBatchTrash by remember { mutableStateOf(false) }
    var confirmDuplicateTrash by remember { mutableStateOf(false) }
    var confirmSingleTrash by remember { mutableStateOf<CardListItem?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) ops.reviewImportUris(uris)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) ops.exportSelectedTo(uri)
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
    LaunchedEffect(opState.message) {
        opState.message?.let {
            snackbar.showSnackbar(it)
            ops.showMessage(null)
        }
    }
    LaunchedEffect(opState.error) {
        opState.error?.let {
            snackbar.showSnackbar(it)
            ops.showError(null)
        }
    }
    LaunchedEffect(opState.operation?.running, opState.operation?.summary) {
        if (opState.operation?.running == false) vm.refreshStats()
    }
    val selectedCount = state.allItems.count { it.card.id in opState.selectedIds }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            MctTopAppBar(
                title = if (opState.selectionMode) tr(R.string.p22_selected_count, selectedCount) else tr(R.string.p22_library_title),
                onBackClick = {
                    if (opState.selectionMode) ops.exitSelectionMode() else onBack()
                },
                actions = {
                    if (opState.selectionMode) {
                        TextButton(onClick = { ops.selectAllVisible(state.visibleItems.map { it.card.id }) }) { Text(tr(R.string.p22_select_all)) }
                        TextButton(onClick = { ops.invertVisibleSelection(state.visibleItems.map { it.card.id }) }) { Text(tr(R.string.p22_invert_selection)) }
                        TextButton(onClick = { ops.exitSelectionMode() }) { Text(tr(R.string.p22_done)) }
                    } else {
                        TextButton(onClick = { vm.toggleGrid() }) {
                            Text(if (state.gridMode) tr(R.string.p22_list_view) else tr(R.string.p22_grid_view))
                        }
                        TextButton(onClick = { ops.enterSelectionMode() }) { Text(tr(R.string.p22_multi_select)) }
                        Box {
                            TextButton(onClick = { menuExpanded = true }) { Text(tr(R.string.p22_more)) }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(text = { Text(tr(R.string.p22_batch_import_menu)) }, onClick = {
                                    menuExpanded = false
                                    importLauncher.launch(arrayOf("*/*"))
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_find_duplicates_menu)) }, onClick = {
                                    menuExpanded = false
                                    ops.scanDuplicates()
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_analysis_center_menu)) }, onClick = {
                                    menuExpanded = false
                                    context.startActivity(AnalysisCenterIntents.open(context))
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_migrate_legacy_menu)) }, onClick = {
                                    menuExpanded = false
                                    LegacyImportActivity.start(context)
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_trash_menu)) }, onClick = {
                                    menuExpanded = false
                                    TrashActivity.start(context)
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_backup_restore_menu)) }, onClick = {
                                    menuExpanded = false
                                    BackupActivity.start(context)
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_integrity_check_menu)) }, onClick = {
                                    menuExpanded = false
                                    vm.checkIntegrity { report ->
                                        integrity = report
                                        showIntegrity = true
                                    }
                                })
                                DropdownMenuItem(text = { Text(tr(R.string.p22_new_card_menu)) }, onClick = {
                                    menuExpanded = false
                                    showNewDialog = true
                                })
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (!opState.selectionMode) {
                FloatingActionButton(onClick = { showNewDialog = true }) { Text("＋", fontSize = 24.sp) }
            }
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
                placeholder = { Text(tr(R.string.p22_search_placeholder)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (!opState.selectionMode) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(AnalysisCenterIntents.open(context))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .heightIn(min = 56.dp)
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            tr(R.string.p24_library_analysis_entry),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            tr(R.string.p24_library_analysis_entry_desc),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            FilterRow(
                filter = state.filter,
                onFavorites = { vm.setFavoritesOnly(it) },
                onSort = { showSortMenu = true },
                onType = { showTypeMenu = true },
                onFolder = { showFolderMenu = true },
                onClear = { vm.clearFilters() },
                onAdvanced = { showAdvanced = true },
                active = state.filter.isActive
            )
            if (opState.selectionMode) {
                BatchActionBar(
                    selectedCount = selectedCount,
                    onRename = { showRename = true },
                    onTags = { showTags = true },
                    onNotes = { showNotes = true },
                    onExport = {
                        exportLauncher.launch("mct-library-export-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.zip")
                    },
                    onTrash = { confirmBatchTrash = true },
                    onClear = { ops.clearSelection() }
                )
            }

            state.stats?.let { stats ->
                Text(
                    tr(R.string.p22_stats_line, stats.activeCards, stats.snapshots, stats.trashCards),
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
                        GridCard(
                            item = item,
                            selectionMode = opState.selectionMode,
                            selected = item.card.id in opState.selectedIds,
                            onOpen = { CardDetailActivity.start(context, item.card.id) },
                            onToggle = { ops.toggleSelection(item.card.id) }
                        )
                    }
                }
                else -> LazyColumn(contentPadding = PaddingValues(12.dp)) {
                    items(state.visibleItems, key = { it.card.id }) { item ->
                        CardRow(
                            item = item,
                            selectionMode = opState.selectionMode,
                            selected = item.card.id in opState.selectedIds,
                            onToggle = { ops.toggleSelection(item.card.id) },
                            onOpen = { CardDetailActivity.start(context, item.card.id) },
                            onFavorite = { vm.toggleFavorite(item.card.id, !item.card.isFavorite) },
                            onTrash = { confirmSingleTrash = item }
                        )
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        NewCardDialog(
            folders = state.folders.map { it.id to it.name },
            onDismiss = { showNewDialog = false },
            onConfirm = { name, notes, folderId ->
                vm.createCard(name, notes, folderId = folderId) { id ->
                    showNewDialog = false
                    CardDetailActivity.start(context, id)
                }
            }
        )
    }

    if (showSortMenu) {
        OptionDialog(
            title = tr(R.string.p22_filter_sort_title),
            options = CardSort.entries.map { cardSortLabel(it) to it },
            selected = state.filter.sort,
            onDismiss = { showSortMenu = false },
            onPick = { sort -> sort?.let { vm.setSort(it) }; showSortMenu = false }
        )
    }
    if (showTypeMenu) {
        OptionDialog(
            title = tr(R.string.p22_filter_type_title),
            options = listOf<Pair<String, CardType?>>(tr(R.string.p22_all) to null) +
                CardType.entries.filter { it != CardType.UNKNOWN }.map { it.label to it },
            selected = state.filter.cardType,
            onDismiss = { showTypeMenu = false },
            onPick = { type -> vm.setType(type); showTypeMenu = false }
        )
    }
    if (showFolderMenu) {
        OptionDialog(
            title = tr(R.string.p22_filter_folder_title),
            options = listOf<Pair<String, FolderFilter>>(tr(R.string.p22_all) to FolderFilter.All, tr(R.string.p22_unfiled) to FolderFilter.Unfiled) +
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
    if (showAdvanced) {
        AdvancedFilterDialog(
            current = state.filter,
            tags = state.tags,
            folders = state.folders,
            onDismiss = { showAdvanced = false },
            onApply = {
                vm.setFilter(it)
                showAdvanced = false
            }
        )
    }
    if (showRename) {
        val orderedSelection = state.allItems.filter { it.card.id in opState.selectedIds }
        val reservedNames = state.allItems.filter { it.card.id !in opState.selectedIds }.map { it.card.name }
        BatchRenameDialog(
            selectedNames = orderedSelection.map { it.card.name },
            reservedNames = reservedNames,
            onDismiss = { showRename = false },
            onConfirm = { pattern, start, padding ->
                showRename = false
                ops.renameSelected(pattern, start, padding, orderedSelection.map { it.card.id })
            }
        )
    }
    if (showTags) {
        BatchTagsDialog(
            existingTags = state.tags.map { it.name },
            onDismiss = { showTags = false },
            onConfirm = { names, mode ->
                showTags = false
                ops.applyTagsSelected(names, mode)
            }
        )
    }
    if (showNotes) {
        BatchNotesDialog(
            onDismiss = { showNotes = false },
            onConfirm = { text, mode ->
                showNotes = false
                ops.applyNotesSelected(text, mode)
            }
        )
    }
    if (confirmSingleTrash != null) {
        val target = confirmSingleTrash!!
        AlertDialog(
            onDismissRequest = { confirmSingleTrash = null },
            title = { Text(tr(R.string.p22_trash_single_title)) },
            text = { Text(tr(R.string.p22_trash_single_message, target.card.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSingleTrash = null
                    vm.moveToTrash(target.card.id)
                }) { Text(tr(R.string.p22_confirm_move)) }
            },
            dismissButton = { TextButton(onClick = { confirmSingleTrash = null }) { Text(tr(R.string.p22_cancel)) } }
        )
    }
    if (confirmBatchTrash) {
        ConfirmTrashDialog(
            title = tr(R.string.p22_trash_batch_title),
            message = tr(R.string.p22_trash_batch_message, selectedCount),
            confirmLabel = tr(R.string.p22_trash_batch_confirm, selectedCount),
            onDismiss = { confirmBatchTrash = false },
            onConfirm = {
                confirmBatchTrash = false
                ops.moveSelectedToTrash()
            }
        )
    }
    if (confirmDuplicateTrash) {
        val dup = opState.duplicateState
        val selectedSnapshots = dup?.selectedSnapshotIds.orEmpty()
        val cardsAffected = dup?.groups.orEmpty().flatMap { it.occurrences }
            .filter { it.snapshotId in selectedSnapshots }.map { it.cardId }.distinct().size
        ConfirmTrashDialog(
            title = tr(R.string.p22_trash_duplicates_title),
            message = tr(R.string.p22_trash_duplicates_message, selectedSnapshots.size, cardsAffected),
            confirmLabel = tr(R.string.p22_trash_duplicates_confirm, cardsAffected),
            onDismiss = { confirmDuplicateTrash = false },
            onConfirm = {
                confirmDuplicateTrash = false
                ops.moveSelectedDuplicatesToTrash()
            }
        )
    }
    opState.operation?.let { op ->
        OperationDialog(
            operation = op,
            onCancel = { ops.cancelActive() },
            onDismiss = { ops.dismissOperation() }
        )
    }
    opState.importState?.let { review ->
        ImportReviewDialog(
            state = review,
            onDismiss = { ops.dismissImportReview() },
            onCancel = { ops.cancelActive() },
            onConfirm = { selected -> ops.confirmImport(selected) }
        )
    }
    opState.duplicateState?.let { duplicates ->
        DuplicateDialog(
            state = duplicates,
            onToggle = { ops.toggleDuplicateSelection(it) },
            onClearSelection = { ops.clearDuplicateSelection() },
            onMoveSelected = { confirmDuplicateTrash = true },
            onDismiss = { ops.dismissDuplicates() },
            onCancelScan = { ops.cancelActive() }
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
    onAdvanced: () -> Unit,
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
            label = { Text(tr(R.string.p22_favorites)) }
        )
        AssistChip(onClick = onFolder, label = { Text(tr(R.string.p22_group)) })
        AssistChip(onClick = onType, label = { Text(tr(R.string.p22_card_type)) })
        AssistChip(onClick = onSort, label = { Text(cardSortLabel(filter.sort)) })
        AssistChip(onClick = onAdvanced, label = {
            Text(if (filter.activeConditionCount > 0) tr(R.string.p22_advanced_filter_count, filter.activeConditionCount) else tr(R.string.p22_advanced_filter))
        })
        if (active) {
            TextButton(onClick = onClear) { Text(tr(R.string.p22_clear_filters)) }
        }
    }
}

@Composable
private fun CardRow(
    item: CardListItem,
    selectionMode: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onTrash: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .then(if (selectionMode) Modifier.clickable(onClick = onToggle) else Modifier),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggle() })
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        item.card.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        cardCapacitySummary(item.card.cardType, item.card.sectorCount),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!selectionMode) {
                    TextButton(onClick = onFavorite) {
                        Text(if (item.card.isFavorite) "★" else "☆", fontSize = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item.folderName?.let { LibraryChip(it) }
                item.tags.take(3).forEach { LibraryChip("#$it") }
                Spacer(Modifier.weight(1f))
                Text(tr(R.string.p22_version_count, item.snapshotCount), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr(R.string.p22_updated_at, item.card.updatedAt.asReadableTime()),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                if (!selectionMode) {
                    TextButton(onClick = onOpen) { Text(tr(R.string.p22_open)) }
                    TextButton(onClick = onTrash) { Text(tr(R.string.p22_move_to_trash)) }
                }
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
private fun GridCard(
    item: CardListItem,
    selectionMode: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clickable(onClick = if (selectionMode) onToggle else onOpen),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggle() })
                }
                Text(
                    item.card.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                cardCapacitySummary(item.card.cardType, item.card.sectorCount),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.p22_version_count, item.snapshotCount), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (item.card.isFavorite && !selectionMode) Text("★", fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun BatchActionBar(
    selectedCount: Int,
    onRename: () -> Unit,
    onTags: () -> Unit,
    onNotes: () -> Unit,
    onExport: () -> Unit,
    onTrash: () -> Unit,
    onClear: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onRename, enabled = selectedCount > 0) { Text(tr(R.string.p22_batch_rename)) }
        TextButton(onClick = onTags, enabled = selectedCount > 0) { Text(tr(R.string.p22_tags)) }
        TextButton(onClick = onNotes, enabled = selectedCount > 0) { Text(tr(R.string.p22_notes)) }
        TextButton(onClick = onExport, enabled = selectedCount > 0) { Text(tr(R.string.p22_export_zip)) }
        TextButton(onClick = onTrash, enabled = selectedCount > 0) { Text(tr(R.string.p22_move_to_trash), color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = onClear, enabled = selectedCount > 0) { Text(tr(R.string.p22_clear_selection)) }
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
            if (filtered) tr(R.string.p22_empty_filtered_title) else tr(R.string.p22_empty_title),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (filtered) tr(R.string.p22_empty_filtered_desc) else tr(R.string.p22_empty_desc),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        if (filtered) TextButton(onClick = onClearFilter) { Text(tr(R.string.p22_clear_filters)) } else TextButton(onClick = onCreate) { Text(tr(R.string.p22_new_card)) }
    }
}

@Composable
private fun NewCardDialog(
    folders: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var folderIndex by remember { mutableStateOf(-1) }
    val unnamedCard = tr(R.string.p22_unnamed_card)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.p22_new_card_title)) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(tr(R.string.p22_name)) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text(tr(R.string.p22_notes)) }, minLines = 2)
                if (folders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(tr(R.string.p22_folder), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = folderIndex == -1, onClick = { folderIndex = -1 }, label = { Text(tr(R.string.p22_unfiled)) })
                        folders.forEachIndexed { index, folder ->
                            FilterChip(
                                selected = folderIndex == index,
                                onClick = { folderIndex = index },
                                label = { Text(folder.second) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(name.ifBlank { unnamedCard }, notes, folders.getOrNull(folderIndex)?.first)
                }
            ) { Text(tr(R.string.p22_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_close)) } }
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
        title = { Text(tr(R.string.p22_integrity_title)) },
        text = {
            Column {
                val missing = report?.missing?.size ?: 0
                val orphans = report?.orphans ?: emptyList()
                Text(tr(R.string.p22_integrity_missing_files, missing))
                Spacer(Modifier.height(6.dp))
                Text(tr(R.string.p22_integrity_orphans, orphans.size))
                if (missing > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr(R.string.p22_integrity_missing_note), fontSize = 11.sp)
                }
                if (orphans.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr(R.string.p22_integrity_orphan_note), fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            if ((report?.orphans?.size ?: 0) > 0) {
                TextButton(onClick = { onDeleteOrphans(report!!.orphans) }) { Text(tr(R.string.p22_clean_orphans)) }
            } else {
                TextButton(onClick = onDismiss) { Text(tr(R.string.p22_close)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
    )
}
