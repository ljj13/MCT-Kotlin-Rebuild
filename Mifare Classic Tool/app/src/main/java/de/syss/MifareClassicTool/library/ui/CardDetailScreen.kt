package de.syss.MifareClassicTool.library.ui

import de.syss.MifareClassicTool.editor.ui.EditorActivity
import de.syss.MifareClassicTool.editor.diff.Diff2Activity
import de.syss.MifareClassicTool.R
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.ui.components.MctActionButton
import de.syss.MifareClassicTool.ui.components.MctSectionCard
import de.syss.MifareClassicTool.ui.components.MctTopAppBar
import de.syss.MifareClassicTool.ui.m1diagnostics.EXTRA_M1_DIAG_DUMP
import de.syss.MifareClassicTool.ui.m1diagnostics.M1DiagnosticsActivity

class CardDetailActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cardId = intent?.getStringExtra(EXTRA_CARD_ID)
        if (cardId == null) {
            finish()
            return
        }
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: CardDetailViewModel = viewModel()
                LaunchedEffect(cardId) { vm.start(cardId) }
                CardDetailRoute(vm, onBack = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_CARD_ID = "de.syss.MifareClassicTool.library.CARD_ID"
        fun start(context: Context, cardId: String) {
            context.startActivity(
                Intent(context, CardDetailActivity::class.java).putExtra(EXTRA_CARD_ID, cardId)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardDetailRoute(vm: CardDetailViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showEdit by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showFolder by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SnapshotEntity?>(null) }
    var compareBase by remember { mutableStateOf<SnapshotEntity?>(null) }
    var showText by remember { mutableStateOf<List<String>?>(null) }
    var showTrashConfirm by remember { mutableStateOf(false) }

    val addVersionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addSnapshotFromUri(uri, queryDisplayName(context, uri), context.resources.getString(R.string.p23_manual_add_note))
    }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); vm.clearError() }
    }

    val card = state.card

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            MctTopAppBar(
                title = card?.name ?: tr(R.string.p23_detail_title),
                onBackClick = onBack,
                actions = {
                    TextButton(onClick = { vm.toggleFavorite() }) {
                        Text(if (card?.isFavorite == true) tr(R.string.p23_favorited) else tr(R.string.p23_favorite))
                    }
                    TextButton(onClick = { showEdit = true }) { Text(tr(R.string.p23_edit)) }
                }
            )
        }
    ) { padding ->
        if (state.loading) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(top = 48.dp))
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
        ) {
            item {
                val currentSnapshot = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                MctSectionCard(title = tr(R.string.p24_card_actions_title)) {
                    Text(
                        tr(R.string.p24_card_analyze_latest_desc),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    MctActionButton(
                        text = tr(R.string.p24_card_analyze_latest),
                        onClick = {
                            if (currentSnapshot == null) {
                                vm.showError(context.resources.getString(R.string.p24_card_no_snapshot))
                            } else {
                                context.startActivity(
                                    AnalysisCenterIntents.snapshot(context, currentSnapshot.id)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Diff2Activity.intentForSnapshots(
                                    context,
                                    aSnapshotId = currentSnapshot?.id,
                                    bSnapshotId = null
                                )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(tr(R.string.p24_card_compare_versions))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr(R.string.p24_card_compare_versions_desc),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            cardCapacitySummary(card?.cardType, card?.sectorCount),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(tr(R.string.p23_uid_value, state.maskedUid ?: tr(R.string.p23_uid_unknown)), fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tr(R.string.p23_folder_value, state.folders.firstOrNull { it.id == card?.folderId }?.name ?: tr(R.string.p23_ungrouped)),
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(tr(R.string.p23_created_updated, (card?.createdAt ?: 0L).asReadableTime(), (card?.updatedAt ?: 0L).asReadableTime()), fontSize = 11.sp)
                        card?.lastBackupAt?.let {
                            Text(tr(R.string.p23_last_backup, it.asReadableTime()), fontSize = 11.sp)
                        }
                        if (!card?.notes.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(card!!.notes, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.tags.forEach { LibraryChip("#${it.name}") }
                            TextButton(onClick = { showTags = true }) { Text(tr(R.string.p23_manage_tags)) }
                            TextButton(onClick = { showFolder = true }) { Text(tr(R.string.p23_group)) }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = { addVersionLauncher.launch(arrayOf("*/*")) }) { Text(tr(R.string.p23_add_version)) }
                    TextButton(onClick = {
                        val current = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                        if (current == null) {
                            vm.showError(context.resources.getString(R.string.p23_err_no_current))
                        } else {
                            vm.readSnapshotForDiagnostics(current) { lines ->
                                if (lines == null) {
                                    vm.showError(context.resources.getString(R.string.p23_err_snapshot_missing_diag))
                                } else {
                                    context.startActivity(
                                        Intent(context, M1DiagnosticsActivity::class.java)
                                            .putExtra(EXTRA_M1_DIAG_DUMP, lines)
                                    )
                                }
                            }
                        }
                    }) { Text(tr(R.string.p23_m1_diag)) }
                    TextButton(onClick = {
                        val current = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                        if (current == null) vm.showError(context.resources.getString(R.string.p23_err_no_current))
                        else vm.snapshotText(current) { lines ->
                            if (lines == null) vm.showError(context.resources.getString(R.string.p23_err_snapshot_missing)) else showText = lines
                        }
                    }) { Text(tr(R.string.p23_view_file)) }
                    TextButton(onClick = { showTrashConfirm = true }) { Text(tr(R.string.p23_move_to_trash)) }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(tr(R.string.p23_history_versions, state.snapshots.size), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
            }

            items(state.snapshots, key = { it.id }) { snapshot ->
                val isCurrent = snapshot.id == card?.currentSnapshotId
                val missing = snapshot.id in state.missingSnapshotFiles
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(snapshot.createdAt.asReadableTime(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.weight(1f))
                            if (isCurrent) LibraryChip(tr(R.string.p23_current))
                            if (missing) LibraryChip(tr(R.string.p23_file_missing))
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${snapshotSourceLabel(snapshot.source)} · " +
                                "${snapshot.sizeBytes / 1024} KB · ${snapshot.sha256.take(8)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (snapshot.note.isNotBlank()) {
                            Text(snapshot.note, fontSize = 11.sp)
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (!isCurrent) {
                                TextButton(onClick = { vm.setCurrent(snapshot.id) }) { Text(tr(R.string.p23_set_current)) }
                            }
                            TextButton(onClick = { vm.restoreSnapshot(snapshot.id) }) { Text(tr(R.string.p23_restore_new_version)) }
                            TextButton(onClick = {
                                context.startActivity(
                                    EditorActivity.intentForSnapshot(
                                        context = context,
                                        cardId = card!!.id,
                                        snapshotId = snapshot.id,
                                        title = "${card.name} · ${snapshot.createdAt.asReadableTime()}",
                                        readOnly = !isCurrent
                                    )
                                )
                            }) {
                                Text(
                                    if (isCurrent) tr(R.string.p24_card_edit_snapshot)
                                    else tr(R.string.p23_read_only_view)
                                )
                            }
                            TextButton(onClick = {
                                context.startActivity(
                                    AnalysisCenterIntents.snapshot(context, snapshot.id)
                                )
                            }) { Text(tr(R.string.p24_card_analyze_snapshot)) }
                            TextButton(onClick = {
                                compareBase?.let { base ->
                                    if (base.id == snapshot.id) {
                                        vm.showError(context.resources.getString(R.string.p23_err_pick_other_version))
                                    } else {
                                        context.startActivity(
                                            Diff2Activity.intentForSnapshots(context, base.id, snapshot.id)
                                        )
                                    }
                                } ?: run {
                                    compareBase = snapshot
                                }
                            }) { Text(if (compareBase == null) tr(R.string.p23_select_compare_base) else tr(R.string.p23_compare_with_base)) }
                            TextButton(onClick = { pendingDelete = snapshot }) { Text(tr(R.string.p23_delete)) }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(24.dp))
                Text(
                    tr(R.string.p23_detail_history_notice),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showEdit) {
        EditCardDialog(
            name = card?.name ?: "",
            notes = card?.notes ?: "",
            onDismiss = { showEdit = false },
            onConfirm = { name, notes ->
                vm.saveMetadata(name, notes, card?.folderId)
                showEdit = false
            }
        )
    }

    if (showTags) {
        TagDialog(
            allTags = state.allTags,
            selected = state.tags.map { it.id }.toSet(),
            onDismiss = { showTags = false },
            onConfirm = { ids -> vm.setTags(ids); showTags = false },
            onCreate = { name -> vm.createTag(name) }
        )
    }

    if (showFolder) {
        AlertDialog(
            onDismissRequest = { showFolder = false },
            title = { Text(tr(R.string.p23_select_group)) },
            text = {
                Column {
                    TextButton(onClick = { vm.saveMetadata(card?.name ?: "", card?.notes ?: "", null); showFolder = false }) {
                        Text(tr(R.string.p23_ungrouped))
                    }
                    state.folders.forEach { folder ->
                        TextButton(onClick = {
                            vm.saveMetadata(card?.name ?: "", card?.notes ?: "", folder.id)
                            showFolder = false
                        }) { Text(folder.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFolder = false }) { Text(tr(R.string.p23_close)) } }
        )
    }

    pendingDelete?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(tr(R.string.p23_delete_version_title)) },
            text = { Text(tr(R.string.p23_delete_version_text)) },
            confirmButton = {
                TextButton(onClick = { vm.deleteSnapshot(snapshot.id); pendingDelete = null }) { Text(tr(R.string.p23_delete)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(tr(R.string.p23_cancel)) } }
        )
    }

    if (showTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showTrashConfirm = false },
            title = { Text(tr(R.string.p23_move_trash_title)) },
            text = { Text(tr(R.string.p23_move_trash_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showTrashConfirm = false
                    vm.moveToTrash { onBack() }
                }) { Text(tr(R.string.p23_move_to_trash)) }
            },
            dismissButton = { TextButton(onClick = { showTrashConfirm = false }) { Text(tr(R.string.p23_cancel)) } }
        )
    }

    showText?.let { lines ->
        AlertDialog(
            onDismissRequest = { showText = null },
            title = { Text(tr(R.string.p23_raw_file_content)) },
            text = {
                SelectionContainer {
                    Column(Modifier.height(360.dp).horizontalScroll(rememberScrollState())) {
                        Text(
                            lines.take(80).joinToString("\n"),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showText = null }) { Text(tr(R.string.p23_close)) } }
        )
    }
}

@Composable
private fun EditCardDialog(
    name: String,
    notes: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var newName by remember { mutableStateOf(name) }
    var newNotes by remember { mutableStateOf(notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.p23_edit_card_title)) },
        text = {
            Column {
                OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text(tr(R.string.p23_name)) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = newNotes, onValueChange = { newNotes = it }, label = { Text(tr(R.string.p23_notes)) }, minLines = 3)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(newName, newNotes) }) { Text(tr(R.string.p23_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p23_cancel)) } }
    )
}

@Composable
private fun TagDialog(
    allTags: List<de.syss.MifareClassicTool.library.data.TagEntity>,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
    onCreate: (String) -> Unit
) {
    var current by remember { mutableStateOf(selected) }
    var newTag by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.p23_tags)) },
        text = {
            Column {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allTags.forEach { tag ->
                        FilterChip(
                            selected = tag.id in current,
                            onClick = {
                                current = if (tag.id in current) current - tag.id else current + tag.id
                            },
                            label = { Text(tag.name) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTag,
                        onValueChange = { newTag = it },
                        label = { Text(tr(R.string.p23_new_tag)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        if (newTag.isNotBlank()) {
                            onCreate(newTag.trim())
                            newTag = ""
                        }
                    }) { Text(tr(R.string.p23_add)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(current) }) { Text(tr(R.string.p23_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p23_cancel)) } }
    )
}
