package de.syss.MifareClassicTool.editor.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.diff.Diff2Activity
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorBlock
import de.syss.MifareClassicTool.editor.domain.EditorCardKind
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorOpenPolicy
import de.syss.MifareClassicTool.editor.domain.EditorPosition
import de.syss.MifareClassicTool.editor.domain.DataInspector
import de.syss.MifareClassicTool.editor.domain.EditorSectorStatus
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSourceKind
import de.syss.MifareClassicTool.editor.domain.StructureRole
import de.syss.MifareClassicTool.editor.domain.StructureSector
import de.syss.MifareClassicTool.editor.draft.EditorDraftStore
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.ui.AnalysisCenterIntents
import de.syss.MifareClassicTool.library.ui.CardDetailActivity
import de.syss.MifareClassicTool.ui.m1diagnostics.EXTRA_M1_DIAG_DUMP
import de.syss.MifareClassicTool.ui.m1diagnostics.M1DiagnosticsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** P21 专业编辑器入口。 */
class EditorActivity : BasicActivity() {

    private val editorViewModel: EditorViewModel by lazy {
        ViewModelProvider(this)[EditorViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm = editorViewModel
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                EditorHost(intent = intent, vm = vm, onClose = { finish() })
            }
        }
    }

    override fun onStop() {
        // 切后台/跳转诊断或 Diff 时强制落盘未保存草稿，不能只依赖 8 秒节流与 onCleared。
        editorViewModel.autosaveNow()
        super.onStop()
    }

    companion object {
        const val EXTRA_PATH = "editor_path"
        const val EXTRA_TITLE = "editor_title"
        const val EXTRA_LINES = "editor_lines"
        const val EXTRA_CARD_ID = "editor_card_id"
        const val EXTRA_SNAPSHOT_ID = "editor_snapshot_id"
        const val EXTRA_DRAFT_ID = "editor_draft_id"
        const val EXTRA_READ_ONLY = "editor_read_only"
        const val EXTRA_LIBRARY_SNAPSHOT_LOCKED = "editor_library_snapshot_locked"

        fun intentForFile(context: Context, file: File, title: String? = null): Intent =
            Intent(context, EditorActivity::class.java)
                .putExtra(EXTRA_PATH, file.absolutePath)
                .putExtra(EXTRA_TITLE, title ?: file.name)

        fun intentForLines(context: Context, lines: Array<String>, title: String): Intent =
            Intent(context, EditorActivity::class.java)
                .putExtra(EXTRA_LINES, lines)
                .putExtra(EXTRA_TITLE, title)

        fun intentForSnapshot(
            context: Context,
            cardId: String,
            snapshotId: String,
            title: String,
            // 当前版默认按仓库归属判定为可编辑；历史版由 loadContent 强制只读并加锁。
            readOnly: Boolean = false,
            librarySnapshotLocked: Boolean = readOnly
        ): Intent {
            val effectiveReadOnly = readOnly || librarySnapshotLocked
            return Intent(context, EditorActivity::class.java)
                .putExtra(EXTRA_CARD_ID, cardId)
                .putExtra(EXTRA_SNAPSHOT_ID, snapshotId)
                .putExtra(EXTRA_READ_ONLY, effectiveReadOnly)
                .putExtra(EXTRA_LIBRARY_SNAPSHOT_LOCKED, librarySnapshotLocked)
                .putExtra(EXTRA_TITLE, title)
        }

        fun intentForDraft(context: Context, draftId: String): Intent =
            Intent(context, EditorActivity::class.java)
                .putExtra(EXTRA_DRAFT_ID, draftId)
    }
}

private data class LoadedContent(
    val lines: Array<String>,
    val title: String,
    val sourcePath: String?,
    val readOnly: Boolean,
    val readOnlyRequested: Boolean,
    val librarySnapshotLocked: Boolean,
    val cardId: String?,
    val snapshotId: String?,
    val draftId: String?,
    val sourceKind: EditorSourceKind?,
    val detachLibrarySource: Boolean = false
)

@Composable
private fun EditorHost(intent: Intent, vm: EditorViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        // 配置变更后 ViewModel 仍持有当前会话与未保存修改，不能按原始 Intent 重新加载覆盖。
        if (vm.state.session != null) {
            loading = false
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) { loadContent(context, intent) }
        if (loaded == null) {
            failure = context.resources.getString(R.string.p23_ed_open_failed)
            loading = false
            return@LaunchedEffect
        }
        val store = EditorDraftStore(context)
        val storedDraft = loaded.draftId?.let { store.load(it) }
        val draft = if (loaded.detachLibrarySource && storedDraft != null) {
            // 不得让 old draft 字段重新带回已失效的资料库关联。
            storedDraft.copy(
                cardId = null,
                snapshotId = null,
                librarySnapshotLocked = false,
                readOnly = true
            )
        } else {
            storedDraft
        }
        vm.openFromLines(
            lines = loaded.lines,
            title = loaded.title,
            sourcePath = loaded.sourcePath,
            readOnly = loaded.readOnly,
            libraryCardId = loaded.cardId,
            librarySnapshotId = loaded.snapshotId,
            existingDraft = draft,
            librarySnapshotLocked = loaded.librarySnapshotLocked,
            readOnlyRequested = loaded.readOnlyRequested,
            sourceKind = loaded.sourceKind
        )
        loading = false
    }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(str(R.string.p23_ed_opening_document))
        }
        failure != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(failure ?: "", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onClose) { Text(str(R.string.p23_ed_back)) }
            }
        }
        else -> ProfessionalEditorScreen(vm = vm, onClose = onClose)
    }
}

private fun loadContent(context: Context, intent: Intent): LoadedContent? {
    val untitled = context.resources.getString(R.string.p23_ed_untitled)
    val title = intent.getStringExtra(EditorActivity.EXTRA_TITLE) ?: untitled
    val explicitReadOnly = intent.getBooleanExtra(EditorActivity.EXTRA_READ_ONLY, false)
    val explicitLocked = intent.getBooleanExtra(EditorActivity.EXTRA_LIBRARY_SNAPSHOT_LOCKED, false)
    val cardId = intent.getStringExtra(EditorActivity.EXTRA_CARD_ID)
    val snapshotId = intent.getStringExtra(EditorActivity.EXTRA_SNAPSHOT_ID)
    val draftId = intent.getStringExtra(EditorActivity.EXTRA_DRAFT_ID)

    if (draftId != null) {
        val draft = EditorDraftStore(context).load(draftId) ?: return null
        val draftCardId = draft.cardId
        val draftSnapshotId = draft.snapshotId
        val requested = draft.readOnly || explicitReadOnly
        val savedLock = draft.librarySnapshotLocked || explicitLocked
        if (draftCardId != null && draftSnapshotId != null) {
            val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
            val snapshot = kotlinx.coroutines.runBlocking { repository.getSnapshot(draftSnapshotId) }
            val card = kotlinx.coroutines.runBlocking { repository.getCard(draftCardId) }
            val access = EditorOpenPolicy.resolveSnapshotAccess(
                requestedCardId = draftCardId,
                requestedSnapshotId = draftSnapshotId,
                snapshotCardId = snapshot?.cardId,
                currentSnapshotId = card?.currentSnapshotId,
                cardExists = card != null,
                explicitReadOnly = requested,
                explicitLocked = savedLock
            )
            if (access.allowed) {
                return LoadedContent(
                    lines = draft.lines.toTypedArray(),
                    title = draft.title,
                    sourcePath = draft.sourcePath,
                    readOnly = access.readOnly,
                    readOnlyRequested = requested && access.isCurrent,
                    librarySnapshotLocked = access.librarySnapshotLocked,
                    cardId = draftCardId,
                    snapshotId = draftSnapshotId,
                    draftId = draft.id,
                    sourceKind = EditorSourceKind.SNAPSHOT
                )
            }
            // 来源快照已被删除/归属不符：保留正文只读打开，断开不可信的资料库关联。
            return LoadedContent(
                lines = draft.lines.toTypedArray(),
                title = draft.title,
                sourcePath = draft.sourcePath,
                readOnly = true,
                readOnlyRequested = true,
                librarySnapshotLocked = false,
                cardId = null,
                snapshotId = null,
                draftId = draft.id,
                sourceKind = EditorSourceKind.UNKNOWN,
                detachLibrarySource = true
            )
        }
        val fallbackKind = draft.sourceKind ?: when {
            draft.sourcePath != null -> EditorSourceKind.FILE
            else -> EditorSourceKind.LINES
        }
        return LoadedContent(
            lines = draft.lines.toTypedArray(),
            title = draft.title,
            sourcePath = draft.sourcePath,
            readOnly = EditorOpenPolicy.effectiveReadOnly(requested, savedLock),
            readOnlyRequested = requested,
            librarySnapshotLocked = savedLock,
            cardId = draftCardId ?: cardId,
            snapshotId = draftSnapshotId ?: snapshotId,
            draftId = draft.id,
            sourceKind = fallbackKind
        )
    }

    if (cardId != null && snapshotId != null) {
        val repository = LibraryRepository(context, LibraryDatabaseProvider.get(context))
        val snapshot = kotlinx.coroutines.runBlocking { repository.getSnapshot(snapshotId) }
        val card = kotlinx.coroutines.runBlocking { repository.getCard(cardId) }
        val access = EditorOpenPolicy.resolveSnapshotAccess(
            requestedCardId = cardId,
            requestedSnapshotId = snapshotId,
            snapshotCardId = snapshot?.cardId,
            currentSnapshotId = card?.currentSnapshotId,
            cardExists = card != null,
            explicitReadOnly = explicitReadOnly,
            explicitLocked = explicitLocked
        )
        if (!access.allowed || snapshot == null) return null
        val text = kotlinx.coroutines.runBlocking { repository.readSnapshotText(snapshot) } ?: return null
        return LoadedContent(
            lines = text.toTypedArray(),
            title = title,
            sourcePath = null,
            readOnly = access.readOnly,
            readOnlyRequested = explicitReadOnly && access.isCurrent,
            librarySnapshotLocked = access.librarySnapshotLocked,
            cardId = cardId,
            snapshotId = snapshotId,
            draftId = null,
            sourceKind = EditorSourceKind.SNAPSHOT
        )
    }

    val requested = explicitReadOnly
    val locked = explicitLocked
    val effectiveReadOnly = EditorOpenPolicy.effectiveReadOnly(requested, locked)
    intent.getStringArrayExtra(EditorActivity.EXTRA_LINES)?.let { lines ->
        return LoadedContent(
            lines = lines,
            title = title,
            sourcePath = null,
            readOnly = effectiveReadOnly,
            readOnlyRequested = requested,
            librarySnapshotLocked = locked,
            cardId = cardId,
            snapshotId = snapshotId,
            draftId = null,
            sourceKind = EditorSourceKind.LINES
        )
    }

    intent.getStringExtra(EditorActivity.EXTRA_PATH)?.let { path ->
        val file = File(path)
        if (!file.isFile) return null
        val lines = file.readLines(Charsets.UTF_8)
        return LoadedContent(
            lines = lines.toTypedArray(),
            title = if (title == untitled) file.name else title,
            sourcePath = path,
            readOnly = effectiveReadOnly,
            readOnlyRequested = requested,
            librarySnapshotLocked = locked,
            cardId = cardId,
            snapshotId = snapshotId,
            draftId = null,
            sourceKind = EditorSourceKind.FILE
        )
    }
    return null
}

private sealed interface EditorRow {
    data class SectorHeader(
        val number: Int,
        val status: EditorSectorStatus,
        val readBlocks: Int,
        val totalBlocks: Int,
        val modifiedBlocks: Int
    ) : EditorRow

    data class BlockLine(val block: EditorBlock) : EditorRow
}

private fun buildRows(document: EditorDocument): List<EditorRow> {
    val rows = ArrayList<EditorRow>(document.blocks.size + document.sectors.size)
    for (sector in document.sectors) {
        rows += EditorRow.SectorHeader(
            number = sector.number,
            status = sector.status,
            readBlocks = sector.readBlockCount,
            totalBlocks = sector.blockCount,
            modifiedBlocks = sector.modifiedBlockCount
        )
        for (block in sector.blocks) rows += EditorRow.BlockLine(block)
    }
    return rows
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfessionalEditorScreen(vm: EditorViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val state = vm.state
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val session = state.session
    val document = state.document

    var saveMenu by remember { mutableStateOf(false) }
    var editDialog by remember { mutableStateOf(false) }
    var libraryDialog by remember { mutableStateOf(false) }

    // 自动保存草稿：编辑停顿后再落盘，避免每个按键都重写 JSON。
    LaunchedEffect(state.revision) {
        if (!state.dirty || !state.canEdit) return@LaunchedEffect
        delay(800L)
        vm.autosaveIfNeeded()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 16.sp
                        )
                        Text(
                            text = buildString {
                                append(document?.cardKind?.label ?: context.resources.getString(R.string.p23_ed_unknown))
                                append(" · ")
                                append(context.resources.getString(R.string.p23_ed_block_count, document?.blocks?.size ?: 0))
                                if (state.dirty) {
                                    append(" · ")
                                    append(context.resources.getString(R.string.p23_ed_unsaved))
                                }
                                if (state.readOnly) {
                                    append(" · ")
                                    append(context.resources.getString(R.string.p23_ed_read_only))
                                }
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = {
                        vm.requestExit()
                        if (!vm.state.showExitConfirm && !vm.state.dirty) onClose()
                    }) { Text(str(R.string.p23_ed_back)) }
                },
                actions = {
                    TextButton(onClick = { saveMenu = true }, enabled = !state.busy) {
                        Text(context.resources.getString(if (state.busy) R.string.p23_ed_saving else R.string.p23_ed_save))
                    }
                    DropdownMenu(expanded = saveMenu, onDismissRequest = { saveMenu = false }) {
                        val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
                        ) { uri ->
                            if (uri != null) vm.exportTo(uri)
                        }
                        DropdownMenuItem(
                            text = { Text(str(R.string.editor_save_new_file_btn)) },
                            onClick = {
                                saveMenu = false
                                launcher.launch("${state.title}.dump")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.editor_save_snapshot_btn)) },
                            onClick = {
                                saveMenu = false
                                libraryDialog = true
                            },
                            enabled = state.libraryCardId != null
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.editor_save_source_btn)) },
                            onClick = {
                                saveMenu = false
                                val path = state.sourcePath
                                if (path != null) vm.saveSourceFile(path) else vm.setError(context.resources.getString(R.string.p23_ed_error_no_source_file))
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(str(R.string.p24_ed_menu_compare)) },
                            onClick = {
                                saveMenu = false
                                val doc = state.document ?: return@DropdownMenuItem
                                vm.autosaveNow()
                                context.startActivity(
                                    Diff2Activity.intentForEditorBuffer(
                                        context,
                                        state.title,
                                        doc.toLines()
                                    )
                                )
                            },
                            enabled = state.document != null && !state.busy
                        )
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(str(R.string.p24_editor_analyze_buffer))
                                    Text(
                                        str(R.string.p24_editor_analyze_buffer_desc),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            onClick = {
                                saveMenu = false
                                val doc = state.document ?: return@DropdownMenuItem
                                vm.autosaveNow()
                                context.startActivity(
                                    AnalysisCenterIntents.editorBuffer(
                                        context,
                                        state.title,
                                        doc.toLines()
                                    )
                                )
                            },
                            enabled = state.document != null && !state.busy
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.p24_ed_menu_m1)) },
                            onClick = {
                                saveMenu = false
                                val doc = state.document ?: return@DropdownMenuItem
                                vm.autosaveNow()
                                context.startActivity(
                                    Intent(context, M1DiagnosticsActivity::class.java)
                                        .putExtra(EXTRA_M1_DIAG_DUMP, doc.toLines())
                                )
                            },
                            enabled = state.document != null && !state.busy
                        )
                        DropdownMenuItem(
                            text = { Text(str(R.string.p24_ed_menu_card_details)) },
                            onClick = {
                                saveMenu = false
                                val cardId = state.libraryCardId ?: return@DropdownMenuItem
                                vm.autosaveNow()
                                CardDetailActivity.start(context, cardId)
                            },
                            enabled = state.libraryCardId != null && !state.busy
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            EditorToolbar(
                state = state,
                onUndo = vm::undo,
                onRedo = vm::redo,
                onSearch = { vm.openPanel(EditorPanel.SEARCH) },
                onStructure = { vm.openPanel(EditorPanel.STRUCTURE) },
                onJump = { vm.openPanel(EditorPanel.JUMP) },
                onHistory = { vm.openPanel(EditorPanel.HISTORY) },
                onDrafts = { vm.openDraftList() }
            )
            HorizontalDivider()
            if (state.sourceConflict) {
                Text(
                    str(R.string.p23_ed_source_conflict_notice),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            if (document == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(str(R.string.p23_ed_no_content))
                }
                return@Column
            }
            HexView(
                document = document,
                selection = state.selection,
                modifier = Modifier.weight(1f),
                onSelect = { position, extend -> vm.select(position, extend) }
            )
            SelectionBar(
                state = state,
                onEdit = {
                    if (state.canEdit) editDialog = true else vm.setError(context.resources.getString(R.string.p23_ed_error_read_only))
                },
                onCopy = {
                    val selection = state.selection
                    if (selection == null) {
                        vm.setError(context.resources.getString(R.string.p23_ed_error_select_bytes))
                    } else {
                        val bytes = session?.bytesOf(selection)
                        if (bytes == null) {
                            vm.setError(context.resources.getString(R.string.p23_ed_error_unread_data))
                        } else {
                            clipboard.setText(AnnotatedString(DumpDocumentCodec.bytesToHex(bytes)))
                            vm.setMessage(context.resources.getString(R.string.p23_ed_copied_bytes, bytes.size))
                        }
                    }
                },
                onPaste = {
                    val text = clipboard.getText()?.text
                    if (text.isNullOrBlank()) {
                        vm.setError(context.resources.getString(R.string.p23_ed_error_clipboard_empty))
                    } else if (!vm.applyHexInput(text)) {
                        // 错误信息由 ViewModel 提供
                    }
                },
                onFill = { editDialog = true }
                ,
                onInspect = { vm.openPanel(EditorPanel.INSPECTOR) }
            )
        }
    }

    // ---------------- 对话框 ----------------
    if (editDialog && session != null) {
        HexEditDialog(
            initial = selectionHex(session, state.selection),
            onDismiss = { editDialog = false },
            onApplyHex = { text ->
                editDialog = false
                vm.applyHexInput(text)
            },
            onApplyFill = { byteText ->
                editDialog = false
                vm.applyFill(byteText)
            }
        )
    }

    if (state.showExitConfirm) {
        AlertDialog(
            onDismissRequest = { vm.dismissExit() },
            title = { Text(str(R.string.editor_exit_title)) },
            text = { Text(str(R.string.editor_exit_message)) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val sourcePath = state.sourcePath
                    if (sourcePath != null && state.canEdit && !state.sourceConflict) {
                        TextButton(
                            onClick = { vm.saveSourceFile(sourcePath) { onClose() } },
                            enabled = !state.busy
                        ) { Text(str(R.string.p24_ed_exit_save_and_close)) }
                    }
                    TextButton(onClick = {
                        vm.confirmExitDiscard()
                        onClose()
                    }) { Text(str(R.string.editor_exit_discard)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissExit() }) { Text(str(R.string.editor_cancel)) }
            }
        )
    }

    if (state.showTrailerConfirm) {
        AlertDialog(
            onDismissRequest = { vm.dismissTrailerConfirm() },
            title = { Text(str(R.string.editor_trailer_title)) },
            text = { Text(str(R.string.editor_trailer_message)) },
            confirmButton = {
                TextButton(onClick = { vm.confirmTrailerEdit() }) { Text(str(R.string.editor_trailer_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissTrailerConfirm() }) { Text(str(R.string.editor_cancel)) }
            }
        )
    }

    if (libraryDialog) {
        LibrarySaveDialog(
            onDismiss = { libraryDialog = false },
            onConfirm = { note ->
                libraryDialog = false
                vm.saveToLibrary(note)
            }
        )
    }

    if (state.showDraftPicker) {
        DraftPickerDialog(
            vm = vm,
            onDraftSelected = vm::restoreDraft,
            onDismiss = { vm.dismissDraftList() }
        )
    }

    PanelHost(vm = vm)

    state.message?.let { message ->
        LaunchedEffect(message) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            vm.setMessage(null)
        }
    }
    state.error?.let { error ->
        LaunchedEffect(error) {
            Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            vm.setError(null)
        }
    }
}

private fun selectionHex(
    session: de.syss.MifareClassicTool.editor.domain.EditorSession,
    selection: EditorSelection?
): String {
    if (selection == null) return ""
    val bytes = session.bytesOf(selection) ?: return ""
    return DumpDocumentCodec.bytesToHex(bytes)
}

@Composable
private fun EditorToolbar(
    state: EditorUiState,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSearch: () -> Unit,
    onStructure: () -> Unit,
    onJump: () -> Unit,
    onHistory: () -> Unit,
    onDrafts: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolChip(R.string.editor_undo, enabled = state.canUndo, onClick = onUndo)
        ToolChip(R.string.editor_redo, enabled = state.canRedo, onClick = onRedo)
        ToolChip(R.string.editor_search, onClick = onSearch)
        ToolChip(R.string.editor_jump, onClick = onJump)
        ToolChip(R.string.editor_structure, onClick = onStructure)
        ToolChip(R.string.editor_history, onClick = onHistory)
        ToolChip(R.string.editor_drafts, onClick = onDrafts)
    }
}

@Composable
private fun ToolChip(labelRes: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (enabled) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(labelRes),
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun HexView(
    document: EditorDocument,
    selection: EditorSelection?,
    modifier: Modifier = Modifier,
    onSelect: (Int, Boolean) -> Unit
) {
    val rows = remember(document, document.modifiedBlockCount) { buildRows(document) }
    val listState = rememberLazyListState()
    val hScroll = rememberScrollState()
    val mono = FontFamily.Monospace

    LaunchedEffect(selection?.first) {
        val position = selection?.first ?: return@LaunchedEffect
        val ordinal = EditorPosition.ordinalOf(position)
        val index = rows.indexOfFirst { it is EditorRow.BlockLine && it.block.ordinal == ordinal }
        if (index >= 0) listState.animateScrollToItem(index)
    }

    Column(modifier) {
        // 表头
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Text(str(R.string.p23_ed_column_offset), fontSize = 10.sp, fontFamily = mono, modifier = Modifier.width(64.dp))
            Row(Modifier.horizontalScroll(hScroll)) {
                for (i in 0 until 16) {
                    Text(
                        text = i.toString(16).uppercase().padStart(2, '0'),
                        fontSize = 10.sp,
                        fontFamily = mono,
                        modifier = Modifier.width(CELL_WIDTH),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("  ASCII", fontSize = 10.sp, fontFamily = mono)
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            itemsIndexed(rows, key = { _, row ->
                when (row) {
                    is EditorRow.SectorHeader -> "sector_${row.number}"
                    is EditorRow.BlockLine -> "block_${row.block.ordinal}"
                }
            }) { _, row ->
                when (row) {
                    is EditorRow.SectorHeader -> SectorHeaderRow(row)
                    is EditorRow.BlockLine -> BlockRow(
                        block = row.block,
                        selection = selection,
                        hScroll = hScroll,
                        onSelect = onSelect
                    )
                }
            }
        }
    }
}

private val CELL_WIDTH = 22.dp

@Composable
private fun SectorHeaderRow(row: EditorRow.SectorHeader) {
    val labelRes = when (row.status) {
        EditorSectorStatus.READ -> R.string.p23_ed_status_read
        EditorSectorStatus.PARTIAL -> R.string.p23_ed_status_partially_read
        EditorSectorStatus.UNREAD -> R.string.p23_ed_status_unread
    }
    val label = str(labelRes)
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = str(R.string.p23_ed_sector_number, row.number),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = str(R.string.p23_ed_sector_read_summary, label, row.readBlocks, row.totalBlocks),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (row.modifiedBlocks > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = str(R.string.p23_ed_modified_count, row.modifiedBlocks),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun BlockRow(
    block: EditorBlock,
    selection: EditorSelection?,
    hScroll: androidx.compose.foundation.ScrollState,
    onSelect: (Int, Boolean) -> Unit
) {
    val mono = FontFamily.Monospace
    val rowBackground = when {
        block.isModified -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        !block.isRead -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .padding(vertical = 1.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(64.dp)) {
            Text(
                text = "S${block.sectorNumber}B${block.blockInSector}",
                fontSize = 9.sp,
                fontFamily = mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = block.cardBlockIndex.toString().padStart(3, '0'),
                fontSize = 9.sp,
                fontFamily = mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(Modifier.horizontalScroll(hScroll)) {
            for (index in 0 until 16) {
                ByteCell(
                    block = block,
                    index = index,
                    selection = selection,
                    onSelect = onSelect
                )
            }
            Text(
                text = " " + asciiOf(block),
                fontSize = 10.sp,
                fontFamily = mono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ByteCell(
    block: EditorBlock,
    index: Int,
    selection: EditorSelection?,
    onSelect: (Int, Boolean) -> Unit
) {
    val position = EditorPosition.pack(block.ordinal, index)
    val current = block.currentByteOrNull(index)
    val original = block.originalByteOrNull(index)
    val selected = selection?.contains(position) == true
    val changed = current != null && original != null && current != original
    val background = when {
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        changed -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    val text = current?.let { byteText(it) } ?: "··"
    Box(
        modifier = Modifier
            .width(CELL_WIDTH)
            .background(background)
            .clickable { onSelect(position, false) },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = when {
                current == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                changed -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
    }
}

private fun byteText(value: Byte): String =
    ((value.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))

private fun asciiOf(block: EditorBlock): String {
    val builder = StringBuilder(16)
    for (index in 0 until 16) {
        val byte = block.currentByteOrNull(index) ?: run { builder.append('.'); continue }
        val code = byte.toInt() and 0xFF
        builder.append(if (code in 32..126) code.toChar() else '.')
    }
    return builder.toString()
}

@Composable
private fun SelectionBar(
    state: EditorUiState,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onFill: () -> Unit,
    onInspect: () -> Unit
) {
    val selection = state.selection
    val document = state.document
    val position = selection?.first ?: 0
    val ordinal = EditorPosition.ordinalOf(position)
    val byteIndex = EditorPosition.byteOf(position)
    val blockIndex = document?.blocks?.getOrNull(ordinal)?.cardBlockIndex ?: 0
    val offsetHex = (document?.exportOffsetOf(ordinal, byteIndex) ?: 0).toString(16).uppercase()
    val positionText = str(R.string.p23_ed_block_byte_offset, blockIndex, byteIndex, offsetHex)
    val selectionText = if (selection != null) {
        str(R.string.p23_ed_selected_bytes, selection.length)
    } else {
        str(R.string.p23_ed_no_selection)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = positionText,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = selectionText,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = onEdit) { Text(str(R.string.editor_edit), fontSize = 12.sp) }
            TextButton(onClick = onCopy) { Text(str(R.string.editor_copy), fontSize = 12.sp) }
            TextButton(onClick = onPaste) { Text(str(R.string.editor_paste), fontSize = 12.sp) }
            TextButton(onClick = onFill) { Text(str(R.string.editor_fill), fontSize = 12.sp) }
            TextButton(onClick = onInspect) { Text(str(R.string.p23_ed_inspect), fontSize = 12.sp) }
        }
    }
}

@Composable
private fun HexEditDialog(
    initial: String,
    onDismiss: () -> Unit,
    onApplyHex: (String) -> Unit,
    onApplyFill: (String) -> Unit
) {
    var hex by remember { mutableStateOf(initial) }
    var fill by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.editor_edit_dialog_title)) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip(R.string.editor_edit_mode_hex, enabled = mode == 0) { mode = 0 }
                    ToolChip(R.string.editor_edit_mode_fill, enabled = mode == 1) { mode = 1 }
                }
                Spacer(Modifier.height(8.dp))
                if (mode == 0) {
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { hex = it.filter { ch -> ch.isLetterOrDigit() } },
                        label = { Text(str(R.string.editor_edit_hex_label)) },
                        singleLine = true
                    )
                } else {
                    OutlinedTextField(
                        value = fill,
                        onValueChange = { fill = it.filter { ch -> ch.isLetterOrDigit() }.take(2) },
                        label = { Text(str(R.string.editor_edit_fill_label)) },
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (mode == 0) onApplyHex(hex) else onApplyFill(fill)
            }) { Text(str(R.string.editor_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.editor_cancel)) } }
    )
}

@Composable
private fun LibrarySaveDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.editor_save_snapshot_btn)) },
        text = {
            Column {
                Text(
                    str(R.string.editor_save_snapshot_desc),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text(str(R.string.editor_version_note)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(note) }) { Text(str(R.string.editor_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.editor_cancel)) } }
    )
}

@Composable
private fun DraftPickerDialog(
    vm: EditorViewModel,
    onDraftSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.editor_drafts)) },
        text = {
            val drafts = vm.state.drafts
            if (drafts.isEmpty()) {
                Text(str(R.string.editor_no_drafts))
            } else {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    drafts.forEach { meta ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(meta.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = str(R.string.p23_ed_draft_meta, meta.blockCount, meta.updatedAt.toString()),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = { onDraftSelected(meta.id) },
                                enabled = !vm.state.busy
                            ) {
                                Text(str(R.string.p24_ed_draft_open), fontSize = 11.sp)
                            }
                            TextButton(onClick = { vm.discardDraft(meta.id) }) {
                                Text(str(R.string.editor_draft_delete), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str(R.string.editor_close)) } }
    )
}

@Composable
private fun PanelHost(vm: EditorViewModel) {
    val state = vm.state
    when (state.panel) {
        EditorPanel.NONE -> Unit
        EditorPanel.SEARCH -> SearchPanel(vm)
        EditorPanel.STRUCTURE -> StructurePanel(vm)
        EditorPanel.JUMP -> JumpPanel(vm)
        EditorPanel.HISTORY -> HistoryPanel(vm)
        EditorPanel.INSPECTOR -> InspectorPanel(vm)
    }
}

@Composable
private fun SearchPanel(vm: EditorViewModel) {
    val state = vm.state
    var query by remember { mutableStateOf(state.searchQuery) }
    AlertDialog(
        onDismissRequest = { vm.closePanel() },
        title = { Text(str(R.string.editor_search)) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip(R.string.editor_search_hex, enabled = state.searchMode.name == "HEX") {
                        vm.setSearchQuery(query, de.syss.MifareClassicTool.editor.domain.SearchMode.HEX)
                    }
                    ToolChip(R.string.editor_search_ascii, enabled = state.searchMode.name == "ASCII") {
                        vm.setSearchQuery(query, de.syss.MifareClassicTool.editor.domain.SearchMode.ASCII)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        vm.scheduleSearch(it, state.searchMode)
                    },
                    label = { Text(str(R.string.editor_search_query)) },
                    singleLine = true
                )
                Spacer(Modifier.height(6.dp))
                val result = state.searchResult
                Text(
                    text = when {
                        result == null -> ""
                        result.error != null -> result.error ?: ""
                        result.hits.isEmpty() -> str(R.string.p23_ed_search_no_matches)
                        else -> str(R.string.p23_ed_search_match_summary, result.hits.size, state.searchIndex + 1)
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.setSearchQuery(query, state.searchMode) }) {
                        Text(str(R.string.editor_search_run))
                    }
                    TextButton(onClick = { vm.nextHit(-1) }) { Text(str(R.string.p23_ed_previous)) }
                    TextButton(onClick = { vm.nextHit(1) }) { Text(str(R.string.p23_ed_next)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.closePanel() }) { Text(str(R.string.editor_close)) } }
    )
}

@Composable
private fun MonoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 1.dp)) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        Text(text = value, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun InspectorPanel(vm: EditorViewModel) {
    val state = vm.state
    val inspection = state.inspection
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val notInterpretable = str(R.string.p23_ed_not_interpretable)
    AlertDialog(
        onDismissRequest = { vm.closePanel() },
        title = { Text(str(R.string.p23_ed_inspect_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                val selection = state.selection
                Text(
                    text = when {
                        selection == null -> str(R.string.p23_ed_no_bytes_selected)
                        inspection == null -> str(R.string.p23_ed_cannot_interpret_unread)
                        else -> str(R.string.p23_ed_selection_interpret_summary, selection.length, inspection.byteLength)
                    },
                    fontSize = 12.sp
                )
                if (inspection != null) {
                    Spacer(Modifier.height(6.dp))
                    MonoLine("HEX", inspection.hex)
                    MonoLine("ASCII", inspection.ascii)
                    MonoLine("BIN", inspection.binary.take(192))
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    for (field in inspection.fields) {
                        Row(Modifier.padding(vertical = 1.dp)) {
                            Text(
                                text = field.label,
                                fontSize = 11.sp,
                                modifier = Modifier.width(84.dp)
                            )
                            Text(
                                text = field.value ?: when (field.unavailableReasonCode) {
                                    de.syss.MifareClassicTool.editor.domain.DataInspector.UnavailableReason.INSUFFICIENT_BYTES ->
                                        str(R.string.p24_ed_reason_insufficient)
                                    de.syss.MifareClassicTool.editor.domain.DataInspector.UnavailableReason.MASKED ->
                                        str(R.string.p24_ed_reason_masked)
                                    de.syss.MifareClassicTool.editor.domain.DataInspector.UnavailableReason.NO_DATA ->
                                        str(R.string.p24_ed_reason_no_data)
                                    de.syss.MifareClassicTool.editor.domain.DataInspector.UnavailableReason.INVALID_UTF8 ->
                                        str(R.string.p24_ed_reason_invalid_utf8)
                                    null -> field.unavailableReason ?: notInterpretable
                                },
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (field.value != null) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    if (inspection.maskedIndices.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            str(R.string.p23_ed_masked_sensitive_notice),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { vm.toggleRevealSensitive() }) {
                    Text(str(if (state.revealSensitive) R.string.p23_ed_hide_sensitive else R.string.p23_ed_show_sensitive))
                }
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(vm.inspectionText()))
                    vm.setMessage(context.resources.getString(R.string.p23_ed_copied_interpretation))
                }) { Text(str(R.string.p23_ed_copy)) }
                TextButton(onClick = { vm.closePanel() }) { Text(str(R.string.editor_close)) }
            }
        }
    )
}

@Composable
private fun StructurePanel(vm: EditorViewModel) {
    val state = vm.state
    val structure = state.structure
    AlertDialog(
        onDismissRequest = { vm.closePanel() },
        title = { Text(str(R.string.editor_structure)) },
        text = {
            if (structure == null) {
                Text(str(R.string.p23_ed_no_structure_view))
            } else {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    val summary = str(
                        R.string.p23_ed_structure_summary,
                        structure.cardKind.label,
                        structure.totalBlocks,
                        structure.readBlocks,
                        structure.unreadBlocks
                    )
                    val modifiedSummary = if (structure.modifiedBlocks > 0) {
                        " · " + str(R.string.p23_ed_modified_count, structure.modifiedBlocks)
                    } else {
                        ""
                    }
                    Text(
                        text = summary + modifiedSummary,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    structure.sectors.forEach { sector ->
                        StructureSectorRow(sector, onClick = { vm.jumpToSector(sector.number) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.closePanel() }) { Text(str(R.string.editor_close)) } }
    )
}

@Composable
private fun StructureSectorRow(sector: StructureSector, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val statusLabelRes = when (sector.status) {
            EditorSectorStatus.READ -> R.string.p23_ed_status_read
            EditorSectorStatus.PARTIAL -> R.string.p23_ed_status_partial_short
            EditorSectorStatus.UNREAD -> R.string.p23_ed_status_unread_short
        }
        val statusLabel = str(statusLabelRes)
        Text(
            text = "S${sector.number.toString().padStart(2, '0')}",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(34.dp)
        )
        Text(
            text = statusLabel,
            fontSize = 11.sp,
            modifier = Modifier.width(40.dp),
            color = when (sector.status) {
                EditorSectorStatus.READ -> MaterialTheme.colorScheme.primary
                EditorSectorStatus.PARTIAL -> MaterialTheme.colorScheme.tertiary
                EditorSectorStatus.UNREAD -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Row(Modifier.weight(1f)) {
            for (block in sector.blocks) {
                val color = when {
                    !block.read -> MaterialTheme.colorScheme.surfaceVariant
                    block.modified -> MaterialTheme.colorScheme.error
                    block.role == StructureRole.TRAILER -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                Box(
                    Modifier
                        .padding(end = 2.dp)
                        .width(9.dp)
                        .height(14.dp)
                        .background(color, RoundedCornerShape(2.dp))
                )
            }
        }
        if (sector.valueBlockCount > 0) {
            Text(str(R.string.p23_ed_value_block_count, sector.valueBlockCount), fontSize = 10.sp)
        }
    }
}

@Composable
private fun JumpPanel(vm: EditorViewModel) {
    val context = LocalContext.current
    var offset by remember { mutableStateOf("") }
    var block by remember { mutableStateOf("") }
    var sector by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { vm.closePanel() },
        title = { Text(str(R.string.editor_jump)) },
        text = {
            Column {
                OutlinedTextField(
                    value = offset,
                    onValueChange = { offset = it.filter { ch -> ch.isDigit() || ch.equals('x', true) || ch.lowercaseChar() in 'a'..'f' } },
                    label = { Text(str(R.string.editor_jump_offset)) },
                    singleLine = true
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = block,
                    onValueChange = { block = it.filter { ch -> ch.isDigit() } },
                    label = { Text(str(R.string.editor_jump_block)) },
                    singleLine = true
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = sector,
                    onValueChange = { sector = it.filter { ch -> ch.isDigit() } },
                    label = { Text(str(R.string.editor_jump_sector)) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Text(str(R.string.editor_jump_hint), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    val value = offset.trim().let {
                        if (it.startsWith("0x", true)) it.substring(2).toIntOrNull(16) else it.toIntOrNull()
                    }
                    if (value == null) vm.setError(context.resources.getString(R.string.p23_ed_error_invalid_offset)) else vm.jumpToOffset(value)
                }) { Text(str(R.string.editor_jump_offset_short)) }
                TextButton(onClick = {
                    val value = block.toIntOrNull()
                    if (value == null) vm.setError(context.resources.getString(R.string.p23_ed_error_invalid_block)) else vm.jumpToBlock(value)
                }) { Text(str(R.string.editor_jump_block_short)) }
                TextButton(onClick = {
                    val value = sector.toIntOrNull()
                    if (value == null) vm.setError(context.resources.getString(R.string.p23_ed_error_invalid_sector)) else vm.jumpToSector(value)
                }) { Text(str(R.string.editor_jump_sector_short)) }
            }
        },
        dismissButton = { TextButton(onClick = { vm.closePanel() }) { Text(str(R.string.editor_close)) } }
    )
}

@Composable
private fun HistoryPanel(vm: EditorViewModel) {
    val state = vm.state
    val session = state.session
    val readOnlyLabel = str(if (state.readOnly) R.string.p23_ed_yes else R.string.p23_ed_no)
    val trailerEditableLabel = str(if (state.allowTrailerEdit) R.string.p23_ed_yes else R.string.p23_ed_no)
    AlertDialog(
        onDismissRequest = { vm.closePanel() },
        title = { Text(str(R.string.editor_history)) },
        text = {
            Column {
                Text(
                    text = str(
                        R.string.p23_ed_history_counts,
                        session?.history?.undoCount ?: 0,
                        session?.history?.redoCount ?: 0
                    ),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = str(R.string.p23_ed_history_permissions, readOnlyLabel, trailerEditableLabel),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip(R.string.editor_undo, enabled = state.canUndo, onClick = vm::undo)
                    ToolChip(R.string.editor_redo, enabled = state.canRedo, onClick = vm::redo)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip(R.string.editor_revert, onClick = vm::revertToOpening)
                    ToolChip(
                        R.string.editor_toggle_readonly,
                        onClick = vm::toggleReadOnly
                    )
                    ToolChip(R.string.editor_trailer_toggle, onClick = vm::requestTrailerEdit)
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.closePanel() }) { Text(str(R.string.editor_close)) } }
    )
}

@Composable
private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
    androidx.compose.ui.res.stringResource(id, *args)
