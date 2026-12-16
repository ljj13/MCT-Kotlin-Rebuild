package de.syss.MifareClassicTool.editor.diff

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.DiffStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** P21.1 Diff 2.0 入口（只读差异比较）。 */
class Diff2Activity : BasicActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                Diff2Host(intent = intent, onClose = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_A_TITLE = "diff2_a_title"
        const val EXTRA_A_LINES = "diff2_a_lines"
        const val EXTRA_B_TITLE = "diff2_b_title"
        const val EXTRA_B_LINES = "diff2_b_lines"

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
    }
}

@Composable
private fun Diff2Host(intent: Intent, onClose: () -> Unit) {
    val vm: Diff2ViewModel = viewModel()
    var seeded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!seeded) {
            seeded = true
            val aLines = intent.getStringArrayExtra(Diff2Activity.EXTRA_A_LINES)
            val bLines = intent.getStringArrayExtra(Diff2Activity.EXTRA_B_LINES)
            if (aLines != null && bLines != null) {
                vm.openSynthetic(
                    aTitle = intent.getStringExtra(Diff2Activity.EXTRA_A_TITLE) ?: "A",
                    aLines = aLines,
                    bTitle = intent.getStringExtra(Diff2Activity.EXTRA_B_TITLE) ?: "B",
                    bLines = bLines
                )
            }
        }
    }
    Diff2Screen(vm = vm, onClose = onClose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Diff2Screen(vm: Diff2ViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val state = vm.state
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var pendingSide by remember { mutableStateOf(Diff2ViewModel.SIDE_A) }
    var showSourceDialog by remember { mutableStateOf(false) }
    var sectorMenu by remember { mutableStateOf(false) }
    var lastScrolledKey by remember { mutableStateOf<DiffRowKey?>(null) }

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
                    } ?: error("无法打开目标文件")
                }.isSuccess
            }
            vm.setMessage(if (ok) "差异报告已导出（已脱敏）" else "导出失败")
        }
    }

    fun jump(delta: Int) {
        val key = vm.stepChange(delta) ?: return
        lastScrolledKey = key
        val index = vm.displayIndexOf(key)
        if (index >= 0) {
            scope.launch { listState.animateScrollToItem(index) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("专业差异比较", fontSize = 16.sp)
                        Text(
                            "只读 · 默认遮蔽敏感字段 · 报告始终脱敏",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onClose) { Text("返回") }
                },
                actions = {
                    TextButton(
                        onClick = { vm.swapSides() },
                        enabled = state.bothLoaded && !state.loading
                    ) { Text("交换") }
                    TextButton(
                        onClick = { exportLauncher.launch("diff-report.txt") },
                        enabled = state.diff != null && !state.loading
                    ) { Text("导出报告") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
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
                onPick = {
                    pendingSide = Diff2ViewModel.SIDE_A
                    showSourceDialog = true
                },
                onClear = { vm.clearSide(Diff2ViewModel.SIDE_A) }
            )
            SourceRow(
                label = "B",
                source = state.sideB,
                onPick = {
                    pendingSide = Diff2ViewModel.SIDE_B
                    showSourceDialog = true
                },
                onClear = { vm.clearSide(Diff2ViewModel.SIDE_B) }
            )

            HorizontalDivider()

            val diff = state.diff
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在计算差异…", fontSize = 13.sp)
                }
            } else if (diff == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("请选择左侧 A 与右侧 B 两个数据源", fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "支持本地文件或资料库历史快照",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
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
                val rows = state.rows
                // 过滤条件变化后回到列表顶部，避免沿用旧锚点导致用户看不到筛选结果
                LaunchedEffect(state.onlyDifferences, state.sectorFilter) {
                    listState.scrollToItem(0)
                }
                if (rows.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (state.onlyDifferences) "未发现可证实的差异" else "没有可显示的行",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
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
                text = source?.title ?: "未选择",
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
            TextButton(onClick = onClear) { Text("清除", fontSize = 12.sp) }
        }
        TextButton(onClick = onPick) { Text(if (source == null) "选择" else "更换", fontSize = 12.sp) }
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
                text = "${diff.oldCardKind.label} ${diff.oldSectorCount} 扇区  ↔  ${diff.newCardKind.label} ${diff.newSectorCount} 扇区",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCell("块", s.totalBlocks.toString())
                StatCell("相同", s.sameBlocks.toString())
                StatCell("变化", s.changedBlocks.toString())
                StatCell("未知", s.unknownBlocks.toString())
                StatCell("单侧", s.oneSidedBlocks.toString())
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "扇区: 变化 ${s.changedSectors} · 相同 ${s.sameSectors} · 未知 ${s.unknownSectors} · 单侧 ${s.oneSidedSectors} · 变化字节 ${s.changedBytes} · 值块变化 ${s.changedValueBlocks} · AC 变化 ${s.changedAcSectors}",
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
        LegendItem("相同", MaterialTheme.colorScheme.surfaceVariant)
        LegendItem("变化", MaterialTheme.colorScheme.errorContainer)
        LegendItem("未知", StatusColors.unknownContainer)
        LegendItem("单侧", StatusColors.oneSidedContainer)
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
                label = { Text("仅显示差异", fontSize = 11.sp) }
            )
            Spacer(Modifier.width(8.dp))
            Box {
                TextButton(onClick = onSectorMenu) {
                    Text(
                        "扇区: ${state.sectorFilter?.let { "S%02d".format(it) } ?: "全部"}",
                        fontSize = 11.sp
                    )
                }
                DropdownMenu(expanded = sectorMenu, onDismissRequest = onDismissSectorMenu) {
                    DropdownMenuItem(
                        text = { Text("全部扇区", fontSize = 12.sp) },
                        onClick = { onSectorSelected(null) }
                    )
                    for (sector in state.sectorOptions) {
                        DropdownMenuItem(
                            text = { Text("扇区 $sector", fontSize = 12.sp) },
                            onClick = { onSectorSelected(sector) }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (state.changeCount == 0) "无变化块" else "第 ${state.changeIndex + 1}/${state.changeCount} 处",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onPrev, enabled = state.changeCount > 0) { Text("上一处", fontSize = 11.sp) }
            TextButton(onClick = onNext, enabled = state.changeCount > 0) { Text("下一处", fontSize = 11.sp) }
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

private fun statusLabel(status: DiffStatus): String = when (status) {
    DiffStatus.SAME -> "相同"
    DiffStatus.CHANGED -> "变化"
    DiffStatus.UNKNOWN -> "未知（不可比较）"
    DiffStatus.ONE_SIDED -> "单侧"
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
            Text("扇区 ${sector.sectorNumber}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("trailer: ${statusLabel(sector.trailerStatus)}", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            if (sector.oneSided) {
                Text("仅一侧存在", fontSize = 9.sp, color = StatusColors.oneSided)
            } else if (sector.hasDifferences) {
                val parts = ArrayList<String>()
                if (sector.changedBlocks > 0) parts += "变化 ${sector.changedBlocks}"
                if (sector.unknownBlocks > 0) parts += "未知 ${sector.unknownBlocks}"
                if (sector.acChanged) parts += "AC 变化"
                if (sector.keyChanged) parts += "Key 变化(已遮蔽)"
                Text(parts.joinToString(" · "), fontSize = 9.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        if (showSemantic && !sector.oneSided) {
            val sem = ArrayList<String>()
            if (sector.acChanged && (sector.oldAc != null || sector.newAc != null)) {
                sem += "AC ${sector.oldAc ?: "??"} → ${sector.newAc ?: "??"}"
            }
            if (sector.acVerdictChanged == true) sem += "AC 语义判定翻转（keyB 可读性）"
            if (sector.keyChanged) sem += "Key A/B 已变化（已遮蔽）"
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
                "S%02dB%d · 卡块 %03d".format(block.sectorNumber, block.blockInSector, block.cardBlockIndex),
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
                "至少一侧未读取/无数据：按未知处理，不视为零值，也不判定为变化",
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
                    text = if (oneSided) "（仅另一侧存在）" else "（未读取 / 无数据）",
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
        title = { Text(if (side == Diff2ViewModel.SIDE_A) "选择 A 侧数据源" else "选择 B 侧数据源") },
        text = {
            Column(Modifier.heightIn(max = 420.dp)) {
                TextButton(onClick = onPickLocal) { Text("选择本地文件（.dump / .txt）") }
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
                Text(
                    "资料库历史快照",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                if (state.snapshotLoading) {
                    Text("正在加载快照…", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (state.snapshotChoices.isEmpty()) {
                    Text(
                        "资料库暂无快照，或快照文件缺失",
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
                                        "${choice.sourceLabel} · ${formatTime(choice.createdAt)} · ${choice.sizeBytes} B",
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
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun formatTime(millis: Long): String {
    val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    return format.format(java.util.Date(millis))
}
