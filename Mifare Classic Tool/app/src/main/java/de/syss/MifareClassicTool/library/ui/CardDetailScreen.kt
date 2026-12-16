package de.syss.MifareClassicTool.library.ui

import de.syss.MifareClassicTool.editor.ui.EditorActivity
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
        if (uri != null) vm.addSnapshotFromUri(uri, queryDisplayName(context, uri), "手动添加")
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
            TopAppBar(
                title = { Text(card?.name ?: "资料详情", maxLines = 1) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    TextButton(onClick = { vm.toggleFavorite() }) {
                        Text(if (card?.isFavorite == true) "★ 已收藏" else "☆ 收藏")
                    }
                    TextButton(onClick = { showEdit = true }) { Text("编辑") }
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
                Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            CardType.fromName(card?.cardType).capacitySummary(card?.sectorCount),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("UID：${state.maskedUid ?: "未知（无可靠证据）"}", fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "分组：${state.folders.firstOrNull { it.id == card?.folderId }?.name ?: "未分组"}",
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("创建：${(card?.createdAt ?: 0L).asReadableTime()} · 更新：${(card?.updatedAt ?: 0L).asReadableTime()}", fontSize = 11.sp)
                        card?.lastBackupAt?.let {
                            Text("上次备份：${it.asReadableTime()}", fontSize = 11.sp)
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
                            TextButton(onClick = { showTags = true }) { Text("管理标签") }
                            TextButton(onClick = { showFolder = true }) { Text("分组") }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = { addVersionLauncher.launch(arrayOf("*/*")) }) { Text("添加版本") }
                    TextButton(onClick = {
                        val current = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                        if (current == null) {
                            vm.showError("还没有当前版本")
                        } else {
                            compareBase = current
                        }
                    }) { Text("对比版本") }
                    TextButton(onClick = {
                        val current = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                        if (current == null) {
                            vm.showError("还没有当前版本")
                        } else {
                            vm.readSnapshotForDiagnostics(current) { lines ->
                                if (lines == null) {
                                    vm.showError("快照文件缺失，无法诊断")
                                } else {
                                    context.startActivity(
                                        Intent(context, M1DiagnosticsActivity::class.java)
                                            .putExtra(EXTRA_M1_DIAG_DUMP, lines)
                                    )
                                }
                            }
                        }
                    }) { Text("M1 诊断") }
                    TextButton(onClick = {
                        val current = state.snapshots.firstOrNull { it.id == card?.currentSnapshotId }
                        if (current == null) vm.showError("还没有当前版本")
                        else vm.snapshotText(current) { lines ->
                            if (lines == null) vm.showError("快照文件缺失") else showText = lines
                        }
                    }) { Text("查看文件") }
                    TextButton(onClick = { showTrashConfirm = true }) { Text("移入回收站") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("历史版本（${state.snapshots.size}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                            if (isCurrent) LibraryChip("当前")
                            if (missing) LibraryChip("文件缺失")
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${SnapshotSource.entries.firstOrNull { it.name == snapshot.source }?.label ?: snapshot.source} · " +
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
                                TextButton(onClick = { vm.setCurrent(snapshot.id) }) { Text("设为当前") }
                            }
                            TextButton(onClick = { vm.restoreSnapshot(snapshot.id) }) { Text("恢复为新版本") }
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
                            }) { Text(if (isCurrent) "在编辑器中打开" else "只读查看") }
                            TextButton(onClick = {
                                compareBase?.let { base ->
                                    if (base.id == snapshot.id) {
                                        vm.showError("请选择另一个版本进行对比")
                                    } else {
                                        SnapshotCompareActivity.start(context, base.id, snapshot.id)
                                    }
                                } ?: run {
                                    compareBase = snapshot
                                }
                            }) { Text(if (compareBase == null) "选为对比基准" else "与基准对比") }
                            TextButton(onClick = { pendingDelete = snapshot }) { Text("删除") }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(24.dp))
                Text(
                    "提示：历史版本不可变。恢复旧版本会生成一个新版本，不会改写历史文件；" +
                        "所有操作只作用于本地文件与资料库，不会触发任何 NFC 操作。",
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
            title = { Text("选择分组") },
            text = {
                Column {
                    TextButton(onClick = { vm.saveMetadata(card?.name ?: "", card?.notes ?: "", null); showFolder = false }) {
                        Text("未分组")
                    }
                    state.folders.forEach { folder ->
                        TextButton(onClick = {
                            vm.saveMetadata(card?.name ?: "", card?.notes ?: "", folder.id)
                            showFolder = false
                        }) { Text(folder.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFolder = false }) { Text("关闭") } }
        )
    }

    pendingDelete?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这个版本？") },
            text = { Text("将从资料库与磁盘移除该快照文件，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteSnapshot(snapshot.id); pendingDelete = null }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    if (showTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showTrashConfirm = false },
            title = { Text("移入回收站？") },
            text = { Text("资料会移入回收站，可随时恢复；文件不会被立即删除。") },
            confirmButton = {
                TextButton(onClick = {
                    showTrashConfirm = false
                    vm.moveToTrash { onBack() }
                }) { Text("移入回收站") }
            },
            dismissButton = { TextButton(onClick = { showTrashConfirm = false }) { Text("取消") } }
        )
    }

    showText?.let { lines ->
        AlertDialog(
            onDismissRequest = { showText = null },
            title = { Text("原始文件内容") },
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
            confirmButton = { TextButton(onClick = { showText = null }) { Text("关闭") } }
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
        title = { Text("编辑资料") },
        text = {
            Column {
                OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("名称") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = newNotes, onValueChange = { newNotes = it }, label = { Text("备注") }, minLines = 3)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(newName, newNotes) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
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
        title = { Text("标签") },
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
                        label = { Text("新建标签") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        if (newTag.isNotBlank()) {
                            onCreate(newTag.trim())
                            newTag = ""
                        }
                    }) { Text("添加") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(current) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}