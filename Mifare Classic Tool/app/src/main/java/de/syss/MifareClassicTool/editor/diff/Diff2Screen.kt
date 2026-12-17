package de.syss.MifareClassicTool.editor.diff

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.Activities.DiffTool
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.DiffStatus
import de.syss.MifareClassicTool.editor.ui.EditorActivity
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.ui.AnalysisCenterIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** P21.1 Diff 2.0 入口（只读差异比较）。 */
class Diff2Activity : BasicActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                Diff2Host(
                    intent = intent,
                    onClose = { finish() },
                    onOpenAnalysis = { aSnapshotId, bSnapshotId ->
                        startActivity(AnalysisCenterIntents.diff(this, aSnapshotId, bSnapshotId))
                    },
                    onOpenEditor = { snapshotId -> openSnapshotReadOnly(snapshotId) },
                    onOpenLegacy = { startActivity(Intent(this, DiffTool::class.java)) }
                )
            }
        }
    }

    /**
     * Opens a library snapshot read-only in the professional editor. The card
     * id is resolved from the snapshot, so this also works for historical
     * snapshots whose card is no longer active (the editor reports its own
     * missing/removed-card error without crashing this screen).
     */
    private fun openSnapshotReadOnly(snapshotId: String) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repository = LibraryRepository(this@Diff2Activity, LibraryDatabaseProvider.get(this@Diff2Activity))
                    val snapshot = repository.getSnapshot(snapshotId)
                        ?: error("snapshot not found")
                    val card = repository.getCard(snapshot.cardId)
                    val title = card?.name ?: getString(R.string.p24_diff_removed_card)
                    EditorActivity.intentForSnapshot(
                        context = this@Diff2Activity,
                        cardId = snapshot.cardId,
                        snapshotId = snapshot.id,
                        title = title,
                        readOnly = true
                    )
                }
            }
            result.fold(
                onSuccess = { startActivity(it) },
                onFailure = {
                    Toast.makeText(
                        this@Diff2Activity,
                        R.string.p24_diff_err_editor_open,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    companion object {
        const val EXTRA_A_TITLE = "diff2_a_title"
        const val EXTRA_A_LINES = "diff2_a_lines"
        const val EXTRA_B_TITLE = "diff2_b_title"
        const val EXTRA_B_LINES = "diff2_b_lines"
        const val EXTRA_A_SNAPSHOT_ID = "diff2_a_snapshot_id"
        const val EXTRA_B_SNAPSHOT_ID = "diff2_b_snapshot_id"
        const val EXTRA_A_EDITOR_BUFFER = "diff2_a_editor_buffer"

        /** 合成数据入口（instrumentation 测试与调试使用）。 */
        fun intentForLines(
            context: Context,
            aTitle: String,
            aLines: Array<String>,
            bTitle: String,
            bLines: Array<String>
        ): Intent = Intent(context, Diff2Activity::class.java)
            .putExtra(EXTRA_A_TITLE, aTitle)
            .putExtra(EXTRA_A_LINES, aLines)
            .putExtra(EXTRA_B_TITLE, bTitle)
            .putExtra(EXTRA_B_LINES, bLines)

        /**
         * P24.2: opens one or both library snapshots directly. A/B are each
         * optional; omitted sides can still be picked in the unified source
         * picker. Passing both null simply opens the picker.
         */
        fun intentForSnapshots(
            context: Context,
            aSnapshotId: String? = null,
            bSnapshotId: String? = null
        ): Intent = Intent(context, Diff2Activity::class.java).apply {
            aSnapshotId?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_A_SNAPSHOT_ID, it) }
            bSnapshotId?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_B_SNAPSHOT_ID, it) }
        }

        /**
         * P24.2: A is the editor's current in-memory buffer (never written
         * implicitly); the unified picker then asks for B. Used by the
         * professional editor menu.
         */
        fun intentForEditorBuffer(
            context: Context,
            aTitle: String,
            aLines: Array<String>
        ): Intent = Intent(context, Diff2Activity::class.java)
            .putExtra(EXTRA_A_TITLE, aTitle)
            .putExtra(EXTRA_A_LINES, aLines)
            .putExtra(EXTRA_A_EDITOR_BUFFER, true)
    }
}

@Composable
private fun Diff2Host(
    intent: Intent,
    onClose: () -> Unit,
    onOpenAnalysis: ((String?, String?) -> Unit)? = null,
    onOpenEditor: ((String) -> Unit)? = null,
    onOpenLegacy: (() -> Unit)? = null
) {
    val vm: Diff2ViewModel = viewModel()
    var seeded by remember { mutableStateOf(false) }
    // Compute the initial side synchronously so Diff2Screen's initial state
    // (dialog visibility and pending side) is correct on the very first frame.
    val launchALines = remember { intent.getStringArrayExtra(Diff2Activity.EXTRA_A_LINES) }
    val launchBLines = remember { intent.getStringArrayExtra(Diff2Activity.EXTRA_B_LINES) }
    val launchASnapshot = remember {
        intent.getStringExtra(Diff2Activity.EXTRA_A_SNAPSHOT_ID)?.takeIf { it.isNotBlank() }
    }
    val launchBSnapshot = remember {
        intent.getStringExtra(Diff2Activity.EXTRA_B_SNAPSHOT_ID)?.takeIf { it.isNotBlank() }
    }
    val pickerSide: Int? = when {
        launchALines != null && launchBLines != null -> null
        launchALines != null -> Diff2ViewModel.SIDE_B
        launchASnapshot != null && launchBSnapshot != null -> null
        launchASnapshot != null -> Diff2ViewModel.SIDE_B
        else -> Diff2ViewModel.SIDE_A
    }
    LaunchedEffect(Unit) {
        if (!seeded) {
            seeded = true
            if (launchALines != null && launchBLines != null) {
                vm.openSynthetic(
                    aTitle = intent.getStringExtra(Diff2Activity.EXTRA_A_TITLE) ?: "A",
                    aLines = launchALines,
                    bTitle = intent.getStringExtra(Diff2Activity.EXTRA_B_TITLE) ?: "B",
                    bLines = launchBLines
                )
            } else if (launchALines != null) {
                // A = editor buffer; B is intentionally left for the picker.
                vm.openEditorBuffer(
                    aTitle = intent.getStringExtra(Diff2Activity.EXTRA_A_TITLE) ?: "A",
                    aLines = launchALines
                )
            } else if (launchASnapshot != null || launchBSnapshot != null) {
                vm.openSnapshots(launchASnapshot, launchBSnapshot)
            }
            // No preselected snapshot: the source picker's LaunchedEffect loads
            // the inventory itself (avoid issuing the same database query twice).
        }
    }
    Diff2Screen(
        vm = vm,
        onClose = onClose,
        onOpenAnalysis = onOpenAnalysis,
        onOpenEditor = onOpenEditor,
        onOpenLegacy = onOpenLegacy,
        initialSourcePickerSide = pickerSide
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Diff2Screen(
    vm: Diff2ViewModel,
    onClose: () -> Unit,
    onOpenAnalysis: ((aSnapId: String?, bSnapId: String?) -> Unit)? = null,
    onOpenEditor: ((snapshotId: String) -> Unit)? = null,
    onOpenLegacy: (() -> Unit)? = null,
    initialSourcePickerSide: Int? = null
) {
    val context = LocalContext.current
    val state = vm.state
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val openAnalysis = onOpenAnalysis
    val openEditor = onOpenEditor
    val openLegacy = onOpenLegacy

    var pendingSide by remember { mutableStateOf(initialSourcePickerSide ?: Diff2ViewModel.SIDE_A) }
    var showSourceDialog by remember { mutableStateOf(initialSourcePickerSide != null) }
    var sectorMenu by remember { mutableStateOf(false) }
    var lastScrolledKey by remember { mutableStateOf<DiffRowKey?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingReportFormat by remember { mutableStateOf(ReportFormat.HTML) }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryDisplayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/')
            vm.loadLocalFile(pendingSide, uri, name)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val report = vm.buildReport()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(report.toByteArray(Charsets.UTF_8))
                    } ?: error(context.resources.getString(R.string.p23_diff_err_open_target))
                }.isSuccess
            }
            vm.setMessage(
                if (ok) context.resources.getString(R.string.p23_diff_msg_exported)
                else context.resources.getString(R.string.p23_diff_msg_export_failed)
            )
        }
    }

    val formatExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val format = pendingReportFormat
        val bytes = vm.buildReportBytes(format)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = bytes ?: error(context.resources.getString(R.string.p23_diff_err_open_target))
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(payload)
                    } ?: error(context.resources.getString(R.string.p23_diff_err_open_target))
                }.isSuccess
            }
            vm.setMessage(
                if (ok) context.resources.getString(R.string.p23_diff_msg_exported)
                else context.resources.getString(R.string.p23_diff_msg_export_failed)
            )
        }
    }

    fun jump(delta: Int) {
        val key = vm.stepChange(delta) ?: return
        lastScrolledKey = key
        val index = vm.displayIndexOf(key)
        if (index >= 0) {
            // The unified LazyColumn keeps one header item before the rows.
            scope.launch { listState.animateScrollToItem(index + 1) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.p23_diff_title), fontSize = 16.sp)
                        Text(
                            stringResource(R.string.p23_diff_subtitle),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.p23_diff_back)) }
                },
                actions = {
                    TextButton(
                        onClick = { vm.swapSides() },
                        enabled = state.bothLoaded && !state.loading
                    ) { Text(stringResource(R.string.p23_diff_swap)) }
                    TextButton(
                        onClick = { exportLauncher.launch("diff-report.txt") },
                        enabled = state.diff != null && !state.loading
                    ) { Text(stringResource(R.string.p23_diff_export_report)) }
                }
            )
        }
    ) { padding ->
        val diff = state.diff
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .testTag("diff2_list")
        ) {
            // Keep controls and comparison rows in the same scroll container:
            // on compact 360x640dp displays fixed chrome left almost no room.
            item(key = "diff2_header") {
                Column(Modifier.fillMaxWidth()) {
                    if (state.message != null) {
                        Text(
                            state.message ?: "",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (state.error != null) {
                        Text(
                            state.error ?: "",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    SourceRow(
                        label = "A",
                        source = state.sideA,
                        enabled = !state.loading,
                        onPick = {
                            pendingSide = Diff2ViewModel.SIDE_A
                            showSourceDialog = true
                        },
                        onClear = { vm.clearSide(Diff2ViewModel.SIDE_A) }
                    )
                    SourceRow(
                        label = "B",
                        source = state.sideB,
                        enabled = !state.loading,
                        onPick = {
                            pendingSide = Diff2ViewModel.SIDE_B
                            showSourceDialog = true
                        },
                        onClear = { vm.clearSide(Diff2ViewModel.SIDE_B) }
                    )

                    // P24.2 unified navigation: analysis center, read-only editor for
                    // snapshot-backed sides, explicit legacy fallback, and reports in
                    // the shared renderer's formats. The original default txt export
                    // button above remains the primary export action.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (openAnalysis != null) {
                            TextButton(
                                onClick = {
                                    openAnalysis(state.sideA?.snapshotId, state.sideB?.snapshotId)
                                }
                            ) { Text(stringResource(R.string.p24_diff_open_analysis), fontSize = 11.sp) }
                        }
                        if (openEditor != null) {
                            listOf(
                                "A" to state.sideA?.snapshotId,
                                "B" to state.sideB?.snapshotId
                            ).forEach { (label, snapshotId) ->
                                if (!snapshotId.isNullOrBlank()) {
                                    TextButton(onClick = { openEditor(snapshotId) }) {
                                        Text(
                                            "$label · ${stringResource(R.string.p24_diff_open_editor)}",
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                        if (openLegacy != null) {
                            TextButton(onClick = openLegacy) {
                                Text(stringResource(R.string.p24_diff_open_legacy), fontSize = 11.sp)
                            }
                        }
                        TextButton(
                            onClick = { showExportDialog = true },
                            enabled = state.diff != null && !state.loading
                        ) { Text(stringResource(R.string.p24_diff_more_export), fontSize = 11.sp) }
                    }

                    HorizontalDivider()
                    if (!state.loading && diff != null) {
                        DiffSummaryCard(diff)
                        FilterRow(
                            state = state,
                            onToggleOnlyDiff = { vm.toggleOnlyDifferences() },
                            onSectorMenu = { sectorMenu = true },
                            sectorMenu = sectorMenu,
                            onDismissSectorMenu = { sectorMenu = false },
                            onSectorSelected = { sector ->
                                vm.setSectorFilter(sector)
                                sectorMenu = false
                            },
                            onPrev = { jump(-1) },
                            onNext = { jump(1) }
                        )
                        HorizontalDivider()
                        // 过滤条件变化后回到列表顶部，避免沿用旧锚点导致用户看不到筛选结果
                        LaunchedEffect(state.onlyDifferences, state.sectorFilter) {
                            listState.scrollToItem(0)
                        }
                    }
                }
            }

            if (state.loading) {
                item(key = "diff2_loading") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(stringResource(R.string.p23_diff_calculating), fontSize = 13.sp)
                    }
                }
            } else if (diff == null) {
                item(key = "diff2_pick_sources") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(stringResource(R.string.p23_diff_pick_sources), fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.p23_diff_sources_hint),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val rows = state.rows
                if (rows.isEmpty()) {
                    item(key = "diff2_empty") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (state.onlyDifferences) stringResource(R.string.p23_diff_no_proven_differences)
                                else stringResource(R.string.p23_diff_no_rows),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        rows,
                        key = { _, row ->
                            when (row) {
                                is DiffDisplayRow.SectorHeader -> "sec_${row.sector.sectorNumber}"
                                is DiffDisplayRow.Block -> "blk_${row.block.sectorNumber}_${row.block.blockInSector}"
                            }
                        }
                    ) { _, row ->
                        when (row) {
                            is DiffDisplayRow.SectorHeader -> DiffSectorHeader(row.sector, state.showSemantic)
                            is DiffDisplayRow.Block -> DiffBlockCard(
                                block = row.block,
                                sector = row.sector,
                                showSensitive = state.showSensitive,
                                showSemantic = state.showSemantic
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSourceDialog) {
        SourcePickerDialog(
            vm = vm,
            side = pendingSide,
            onPickLocal = {
                showSourceDialog = false
                openDocument.launch(arrayOf("*/*"))
            },
            onPickSnapshot = { snapshotId ->
                showSourceDialog = false
                vm.loadSnapshot(pendingSide, snapshotId)
            },
            onDismiss = { showSourceDialog = false }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.p24_diff_export_dialog_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.p24_diff_export_note),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    for (format in listOf(
                        ReportFormat.HTML,
                        ReportFormat.PDF,
                        ReportFormat.MARKDOWN,
                        ReportFormat.JSON
                    )) {
                        TextButton(
                            onClick = {
                                showExportDialog = false
                                pendingReportFormat = format
                                val suggested = vm.buildReportFileName(format)
                                    ?: "diff-report.${format.extension}"
                                formatExportLauncher.launch(suggested)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(reportFormatLabel(format), fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(stringResource(R.string.p23_diff_cancel))
                }
            }
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

@Composable
private fun SourceRow(
    label: String,
    source: DiffSource?,
    enabled: Boolean = true,
    onPick: () -> Unit,
    onClear: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier.width(20.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = source?.title ?: stringResource(R.string.p23_diff_unselected),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (source == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            if (source?.subtitle != null) {
                Text(
                    text = source.subtitle ?: "",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (source != null) {
            TextButton(onClick = onClear, enabled = enabled) {
                Text(stringResource(R.string.p23_diff_clear), fontSize = 12.sp)
            }
        }
        TextButton(onClick = onPick, enabled = enabled) {
            Text(
                if (source == null) stringResource(R.string.p23_diff_select)
                else stringResource(R.string.p23_diff_change),
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun DiffSummaryCard(diff: EditorDiff) {
    val s = diff.summary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(
                text = "${diff.oldTitle}  ↔  ${diff.newTitle}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.p23_diff_card_kinds,
                    diff.oldCardKind.label,
                    diff.oldSectorCount,
                    diff.newCardKind.label,
                    diff.newSectorCount
                ),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCell(stringResource(R.string.p23_diff_stat_blocks), s.totalBlocks.toString())
                StatCell(stringResource(R.string.p23_diff_stat_same), s.sameBlocks.toString())
                StatCell(stringResource(R.string.p23_diff_stat_changed), s.changedBlocks.toString())
                StatCell(stringResource(R.string.p23_diff_stat_unknown), s.unknownBlocks.toString())
                StatCell(stringResource(R.string.p23_diff_stat_one_sided), s.oneSidedBlocks.toString())
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.p23_diff_sector_summary,
                    s.changedSectors,
                    s.sameSectors,
                    s.unknownSectors,
                    s.oneSidedSectors,
                    s.changedBytes,
                    s.changedValueBlocks,
                    s.changedAcSectors
                ),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (diff.structuralNote != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = diff.structuralNote ?: "",
                    fontSize = 11.sp,
                    color = StatusColors.unknown
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.p24_diff_evidence_note),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            LegendRow()
        }
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column {
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LegendRow() {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LegendItem(stringResource(R.string.p23_diff_stat_same), MaterialTheme.colorScheme.surfaceVariant)
        LegendItem(stringResource(R.string.p23_diff_stat_changed), MaterialTheme.colorScheme.errorContainer)
        LegendItem(stringResource(R.string.p23_diff_stat_unknown), StatusColors.unknownContainer)
        LegendItem(stringResource(R.string.p23_diff_stat_one_sided), StatusColors.oneSidedContainer)
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(10.dp)
                .height(10.dp)
                .background(color, RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FilterRow(
    state: Diff2UiState,
    onToggleOnlyDiff: () -> Unit,
    onSectorMenu: () -> Unit,
    sectorMenu: Boolean,
    onDismissSectorMenu: () -> Unit,
    onSectorSelected: (Int?) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = state.onlyDifferences,
                onClick = onToggleOnlyDiff,
                label = { Text(stringResource(R.string.p23_diff_only_changes), fontSize = 11.sp) }
            )
            Spacer(Modifier.width(8.dp))
            Box {
                TextButton(onClick = onSectorMenu) {
                    val sectorLabel = state.sectorFilter?.let { "S%02d".format(it) }
                        ?: stringResource(R.string.p23_diff_all)
                    Text(
                        stringResource(R.string.p23_diff_sector_filter, sectorLabel),
                        fontSize = 11.sp
                    )
                }
                DropdownMenu(expanded = sectorMenu, onDismissRequest = onDismissSectorMenu) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.p23_diff_all_sectors), fontSize = 12.sp) },
                        onClick = { onSectorSelected(null) }
                    )
                    for (sector in state.sectorOptions) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.p23_diff_sector_n, sector), fontSize = 12.sp) },
                            onClick = { onSectorSelected(sector) }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (state.changeCount == 0) {
                    stringResource(R.string.p23_diff_no_changed_blocks)
                } else {
                    stringResource(
                        R.string.p23_diff_change_position,
                        state.changeIndex + 1,
                        state.changeCount
                    )
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onPrev, enabled = state.changeCount > 0) {
                Text(stringResource(R.string.p23_diff_prev), fontSize = 11.sp)
            }
            TextButton(onClick = onNext, enabled = state.changeCount > 0) {
                Text(stringResource(R.string.p23_diff_next), fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

private object StatusColors {
    val unknown = Color(0xFF8A5A00)
    val unknownContainer = Color(0xFFFFE0B2)
    val oneSided = Color(0xFF5E35B1)
    val oneSidedContainer = Color(0xFFE1D5F5)
}

@Composable
private fun statusLabel(status: DiffStatus): String = when (status) {
    DiffStatus.SAME -> stringResource(R.string.p23_diff_stat_same)
    DiffStatus.CHANGED -> stringResource(R.string.p23_diff_stat_changed)
    DiffStatus.UNKNOWN -> stringResource(R.string.p23_diff_status_unknown)
    DiffStatus.ONE_SIDED -> stringResource(R.string.p23_diff_stat_one_sided)
}

private fun statusColor(status: DiffStatus): Color = when (status) {
    DiffStatus.SAME -> Color(0xFF607D8B)
    DiffStatus.CHANGED -> Color(0xFFB3261E)
    DiffStatus.UNKNOWN -> StatusColors.unknown
    DiffStatus.ONE_SIDED -> StatusColors.oneSided
}

@Composable
private fun StatusBadge(status: DiffStatus) {
    val label = statusLabel(status)
    Text(
        text = label,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier
            .background(statusColor(status), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

@Composable
private fun DiffSectorHeader(sector: DiffSectorRow, showSemantic: Boolean) {
    val bg = when {
        sector.oneSided -> StatusColors.oneSidedContainer.copy(alpha = 0.4f)
        sector.unknownBlocks > 0 -> StatusColors.unknownContainer.copy(alpha = 0.4f)
        sector.hasDifferences -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.p23_diff_sector_n, sector.sectorNumber),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(6.dp))
            Text("trailer: ${statusLabel(sector.trailerStatus)}", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            if (sector.oneSided) {
                Text(stringResource(R.string.p23_diff_sector_only_one_side), fontSize = 9.sp, color = StatusColors.oneSided)
            } else if (sector.hasDifferences) {
                val parts = ArrayList<String>()
                if (sector.changedBlocks > 0) parts += stringResource(R.string.p23_diff_sector_changed_blocks, sector.changedBlocks)
                if (sector.unknownBlocks > 0) parts += stringResource(R.string.p23_diff_sector_unknown_blocks, sector.unknownBlocks)
                if (sector.acChanged) parts += stringResource(R.string.p23_diff_sector_ac_changed)
                if (sector.keyChanged) parts += stringResource(R.string.p23_diff_sector_key_changed)
                Text(parts.joinToString(" · "), fontSize = 9.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        if (showSemantic && !sector.oneSided) {
            val sem = ArrayList<String>()
            if (sector.acChanged && (sector.oldAc != null || sector.newAc != null)) {
                sem += "AC ${sector.oldAc ?: "??"} → ${sector.newAc ?: "??"}"
            }
            if (sector.acVerdictChanged == true) sem += stringResource(R.string.p23_diff_ac_verdict_flipped)
            if (sector.keyChanged) sem += stringResource(R.string.p23_diff_key_ab_changed)
            if (sem.isNotEmpty()) {
                Text(
                    sem.joinToString(" · "),
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun DiffBlockCard(
    block: DiffBlockRow,
    sector: DiffSectorRow,
    showSensitive: Boolean,
    showSemantic: Boolean
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    R.string.p23_diff_block_coord,
                    block.sectorNumber,
                    block.blockInSector,
                    block.cardBlockIndex
                ),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            StatusBadge(block.status)
            if (block.isTrailer) {
                Spacer(Modifier.width(4.dp))
                Text("trailer", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showSemantic && block.semanticNote != null) {
            Text(
                block.semanticNote ?: "",
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val changed: Set<Int> = block.changedOffsets?.toSet() ?: emptySet()
            val masked: Set<Int> = block.maskedOffsets.toSet()
            if (maxWidth >= 600.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SidePanel(
                        label = "A",
                        bytes = block.oldBytes,
                        changed = changed,
                        masked = masked,
                        showSensitive = showSensitive,
                        oneSided = block.status == DiffStatus.ONE_SIDED && block.oldBytes == null,
                        modifier = Modifier.weight(1f)
                    )
                    SidePanel(
                        label = "B",
                        bytes = block.newBytes,
                        changed = changed,
                        masked = masked,
                        showSensitive = showSensitive,
                        oneSided = block.status == DiffStatus.ONE_SIDED && block.newBytes == null,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column {
                    SidePanel(
                        label = "A",
                        bytes = block.oldBytes,
                        changed = changed,
                        masked = masked,
                        showSensitive = showSensitive,
                        oneSided = block.status == DiffStatus.ONE_SIDED && block.oldBytes == null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SidePanel(
                        label = "B",
                        bytes = block.newBytes,
                        changed = changed,
                        masked = masked,
                        showSensitive = showSensitive,
                        oneSided = block.status == DiffStatus.ONE_SIDED && block.newBytes == null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        if (block.status == DiffStatus.UNKNOWN) {
            Text(
                stringResource(R.string.p23_diff_unknown_explanation),
                fontSize = 9.sp,
                color = StatusColors.unknown
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
}

@Composable
private fun SidePanel(
    label: String,
    bytes: ByteArray?,
    changed: Set<Int>,
    masked: Set<Int>,
    showSensitive: Boolean,
    oneSided: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        if (bytes == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(14.dp)
                )
                Text(
                    text = if (oneSided) stringResource(R.string.p23_diff_side_only_other)
                    else stringResource(R.string.p23_diff_side_unread),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(14.dp)
            )
            Text(
                text = hexAnnotated(bytes, changed, masked, showSensitive),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Text(
                text = " ",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.width(14.dp)
            )
            Text(
                text = asciiAnnotated(bytes, changed, masked, showSensitive),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun hexAnnotated(
    bytes: ByteArray,
    changed: Set<Int>,
    masked: Set<Int>,
    showSensitive: Boolean
): AnnotatedString {
    val changedBg = MaterialTheme.colorScheme.errorContainer
    val maskedBg = MaterialTheme.colorScheme.surfaceVariant
    val changedText = MaterialTheme.colorScheme.error
    return buildAnnotatedString {
        for (i in bytes.indices) {
            if (i > 0) append(" ")
            val value = bytes[i].toInt() and 0xFF
            val isMasked = masked.contains(i) && !showSensitive
            val text = if (isMasked) "**" else value.toString(16).uppercase().padStart(2, '0')
            val style = when {
                isMasked -> SpanStyle(background = maskedBg)
                changed.contains(i) -> SpanStyle(background = changedBg, color = changedText, fontWeight = FontWeight.Bold)
                else -> SpanStyle()
            }
            withStyle(style) { append(text) }
        }
    }
}

@Composable
private fun asciiAnnotated(
    bytes: ByteArray,
    changed: Set<Int>,
    masked: Set<Int>,
    showSensitive: Boolean
): AnnotatedString {
    val changedBg = MaterialTheme.colorScheme.errorContainer
    val changedText = MaterialTheme.colorScheme.error
    return buildAnnotatedString {
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            val isMasked = masked.contains(i) && !showSensitive
            val ch = when {
                isMasked -> '*'
                value in 0x20..0x7E -> value.toChar()
                else -> '.'
            }
            val style = if (!isMasked && changed.contains(i)) {
                SpanStyle(background = changedBg, color = changedText, fontWeight = FontWeight.Bold)
            } else {
                SpanStyle()
            }
            withStyle(style) { append(ch) }
        }
    }
}

@Composable
private fun SourcePickerDialog(
    vm: Diff2ViewModel,
    side: Int,
    onPickLocal: () -> Unit,
    onPickSnapshot: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val state = vm.state
    LaunchedEffect(Unit) { vm.openSnapshotChoices() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (side == Diff2ViewModel.SIDE_A) stringResource(R.string.p23_diff_pick_source_a)
                else stringResource(R.string.p23_diff_pick_source_b)
            )
        },
        text = {
            Column(Modifier.heightIn(max = 420.dp)) {
                TextButton(onClick = onPickLocal, enabled = !state.loading) {
                    Text(stringResource(R.string.p23_diff_pick_local))
                }
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.p23_diff_library_snapshots),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                if (state.loading) {
                    Text(stringResource(R.string.p23_diff_calculating), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (state.snapshotLoading) {
                    Text(stringResource(R.string.p23_diff_loading_snapshots), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (state.snapshotChoices.isEmpty()) {
                    Text(
                        stringResource(R.string.p23_diff_no_snapshots),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        for (choice in state.snapshotChoices) {
                            TextButton(
                                onClick = { onPickSnapshot(choice.snapshotId) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        "${choice.cardName} · ${choice.snapshotId.take(8)}",
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        buildString {
                                            append(choice.sourceLabel)
                                            append(" · ")
                                            append(formatTime(choice.createdAt))
                                            append(" · ")
                                            append(choice.sizeBytes)
                                            append(" B")
                                            choice.formatLabel?.let {
                                                append(" · ")
                                                append(it)
                                            }
                                        },
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.p23_diff_cancel)) } }
    )
}

@Composable
private fun reportFormatLabel(format: ReportFormat): String = stringResource(
    when (format) {
        ReportFormat.HTML -> R.string.p24_diff_format_html
        ReportFormat.PDF -> R.string.p24_diff_format_pdf
        ReportFormat.MARKDOWN -> R.string.p24_diff_format_markdown
        ReportFormat.JSON -> R.string.p24_diff_format_json
    }
)

private fun formatTime(millis: Long): String {
    val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    return format.format(java.util.Date(millis))
}
