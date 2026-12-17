package de.syss.MifareClassicTool.library.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.library.analysis.BatchHealthItem
import de.syss.MifareClassicTool.library.analysis.BatchHealthSummary
import de.syss.MifareClassicTool.library.analysis.EvidenceKind
import de.syss.MifareClassicTool.library.analysis.FileAnalysis
import de.syss.MifareClassicTool.library.analysis.FileHealth
import de.syss.MifareClassicTool.library.analysis.IntegrityStatus
import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LibraryAnalysisActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: LibraryAnalysisViewModel = viewModel()
                LibraryAnalysisRoute(vm, onBack = { finish() })
            }
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, LibraryAnalysisActivity::class.java))
        }
    }
}

private val ReadColor = Color(0xFF2E7D32)
private val UnreadColor = Color(0xFF1565C0)
private val UnknownColor = Color(0xFF757575)

private fun friendlyHealth(health: FileHealth): String = health.label

private fun statusColor(status: AnalysisTaskStatus): Color = when (status) {
    AnalysisTaskStatus.RUNNING -> Color(0xFF1565C0)
    AnalysisTaskStatus.COMPLETED -> Color(0xFF2E7D32)
    AnalysisTaskStatus.CANCELLED -> Color(0xFFB26A00)
    AnalysisTaskStatus.FAILED -> Color(0xFFC62828)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryAnalysisRoute(vm: LibraryAnalysisViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val singleFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.analyzeLocalFile(uri)
    }
    val batchFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.analyzeLocalFiles(uris)
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.clearMessage()
    }
    LaunchedEffect(state.error) {
        val err = state.error ?: return@LaunchedEffect
        snackbar.showSnackbar(err)
        vm.clearError()
    }
    LaunchedEffect(state.shareRequest?.nonce) {
        val request = state.shareRequest ?: return@LaunchedEffect
        val launched = runCatching { context.startActivity(vm.shareIntentFor(request)) }.isSuccess
        vm.consumeShareRequest()
        if (!launched) snackbar.showSnackbar("没有可用于分享的应用")
    }

    // CreateDocument 的 MIME 类型随请求创建，保证系统选择器显示正确的文件类型。
    val export = state.exportRequest
    if (export != null) {
        key(export.nonce) {
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument(export.mimeType)
            ) { uri -> vm.completeExport(uri) }
            LaunchedEffect(export.nonce) {
                val request = vm.consumeExportForLaunch(export.nonce) ?: return@LaunchedEffect
                runCatching { exportLauncher.launch(request.fileName) }.onFailure { vm.completeExport(null) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("专业分析与报告中心", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    if (state.running) {
                        TextButton(onClick = { vm.cancelActive() }) {
                            Text("取消任务", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = state.tab) {
                listOf("本地分析", "资料库检查", "报告中心", "任务列表").forEachIndexed { index, title ->
                    Tab(
                        selected = state.tab == index,
                        onClick = { vm.setTab(index) },
                        text = { Text(title, maxLines = 1, fontSize = 13.sp) }
                    )
                }
            }
            if (state.running) {
                val total = state.progressTotal
                if (total > 0) {
                    LinearProgressIndicator(
                        progress = { state.progressDone.toFloat() / total },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                val task = state.runningTask
                Text(
                    "${task?.title ?: "正在分析"} · ${state.progressDone} / $total（可取消，已生成的报告会保留）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            when (state.tab) {
                0 -> LocalAnalysisTab(state, vm, onPickSingle = { singleFileLauncher.launch(arrayOf("*/*")) })
                1 -> LibraryChecksTab(
                    state, vm,
                    onPickBatch = { batchFileLauncher.launch(arrayOf("*/*")) }
                )
                2 -> ReportPreviewTab(state, vm)
                else -> TaskListTab(state, vm)
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun LocalAnalysisTab(state: LibraryAnalysisUiState, vm: LibraryAnalysisViewModel, onPickSingle: () -> Unit) {
    val task = state.focusedTask
    val analysis = task?.analysis
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard("单文件只读分析（工作流 2）") {
            Text(
                "选择本地 Dump 文本或镜像文件，复用 M1Semantics、EditorStructure 与 Dump 解析器进行离线校验。只读取所选 URI，不写入资料库、不修改源文件、不访问网络。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPickSingle, enabled = !state.running) { Text("选择本地文件分析") }
            }
            Text("单文件上限 8 MB，避免一次性载入过大的文件。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (analysis == null) {
            Text(
                "尚未选择文件。选择后将显示格式校验、容量与扇区、已读/未读/未知/异常证据统计、历史快照趋势，并自动准备单文件脱敏分析报告。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)
            )
        } else {
            AnalysisSummaryCard(analysis)
            task?.report?.let {
                Button(onClick = { vm.previewReport(task.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("预览单文件脱敏分析报告")
                }
            }
            HistoryCard(analysis)
            AnomaliesCard(analysis)
            EvidenceCard(analysis)
        }
    }
}

@Composable
private fun AnalysisSummaryCard(a: FileAnalysis) {
    val healthColor = when (a.health) {
        FileHealth.HEALTHY -> ReadColor
        FileHealth.PARTIAL_EVIDENCE, FileHealth.UNVERIFIED_FORMAT -> UnknownColor
        FileHealth.ATTENTION, FileHealth.INVALID_FORMAT -> MaterialTheme.colorScheme.error
    }
    SectionCard("分析结果 · ${a.fileName}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(healthColor, RoundedCornerShape(5.dp)))
            Text(friendlyHealth(a.health), fontWeight = FontWeight.SemiBold, color = healthColor)
        }
        Text("格式校验：${a.formatCheck.message}", fontSize = 13.sp)
        Text("格式：${a.format.label} · 卡型/结构：${a.cardKindLabel}", fontSize = 12.sp)
        Text("文件容量：${formatByteCount(a.fileSizeBytes)}（${a.fileSizeBytes} 字节）", fontSize = 12.sp)
        Text("逻辑容量：${formatByteCount(a.capacityBytes)}（${a.capacityBytes} 字节）· ${a.capacityBlocks} 块 · ${a.sectorCount} 个扇区", fontSize = 12.sp)
        Text("内容 SHA-256：${a.contentSha256.take(16)}…${if (a.contentSha256.length > 16) "（仅显示前缀）" else ""}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        HorizontalDivider()
        EvidenceBar(
            read = a.readBlocks, unread = a.unreadBlocks, unknown = a.unknownBlocks, anomaly = a.anomalyBlocks,
            modifier = Modifier.fillMaxWidth().height(14.dp)
        )
        LegendLine(ReadColor, "已读取", a.readBlocks, a.readBytes, a.capacityBlocks)
        LegendLine(UnreadColor, "未读取", a.unreadBlocks, a.unreadBytes, a.capacityBlocks)
        LegendLine(UnknownColor, "未知", a.unknownBlocks, a.unknownBytes, a.capacityBlocks)
        LegendLine(MaterialTheme.colorScheme.error, "结构异常", a.anomalyBlocks, a.anomalyBytes, a.capacityBlocks)
        Text(
            "原则：未读取与未知只表示缺少证据，不会被判定为损坏或“已发生变化”；只有已证实的结构问题才标为异常。",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (a.noKeySectors > 0 || a.accessRestrictedSectors > 0 || a.invalidAcSectors > 0) {
            Text(
                "无数钥/未知鉴权扇区 ${a.noKeySectors} · 访问条件限制扇区 ${a.accessRestrictedSectors} · AC 无法解码扇区 ${a.invalidAcSectors}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EvidenceBar(read: Int, unread: Int, unknown: Int, anomaly: Int, modifier: Modifier = Modifier) {
    val total = (read + unread + unknown + anomaly).coerceAtLeast(1)
    val err = MaterialTheme.colorScheme.error
    Row(modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))) {
        if (read > 0) Box(Modifier.weight(read.toFloat() / total).fillMaxSize().background(ReadColor))
        if (unread > 0) Box(Modifier.weight(unread.toFloat() / total).fillMaxSize().background(UnreadColor))
        if (unknown > 0) Box(Modifier.weight(unknown.toFloat() / total).fillMaxSize().background(UnknownColor))
        if (anomaly > 0) Box(Modifier.weight(anomaly.toFloat() / total).fillMaxSize().background(err))
    }
}

@Composable
private fun LegendLine(color: Color, label: String, blocks: Int, bytes: Long, capacityBlocks: Int) {
    val pct = if (capacityBlocks <= 0) 0.0 else blocks * 100.0 / capacityBlocks
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Text("$label：$blocks 块 · ${formatByteCount(bytes)} · ${"%.1f".format(Locale.ROOT, pct)}%", fontSize = 12.sp)
    }
}

@Composable
private fun HistoryCard(a: FileAnalysis) {
    SectionCard("历史快照数量与变化趋势") {
        if (a.history.count == 0) {
            Text("单文件分析未关联历史快照。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("观察点数量：${a.history.count}", fontSize = 13.sp)
            val delta = a.history.firstToLastDeltaBytes
            Text(
                "容量：最小 ${a.history.minBytes?.let { formatByteCount(it) } ?: "—"}，最大 ${a.history.maxBytes?.let { formatByteCount(it) } ?: "—"}" +
                    (delta?.let { "；首末观察差 ${if (it >= 0) "+" else ""}${formatByteCount(kotlin.math.abs(it))}" } ?: ""),
                fontSize = 12.sp
            )
            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
            a.history.points.forEach { p ->
                Text("• ${fmt.format(Date(p.timestamp))} · ${formatByteCount(p.sizeBytes)} · ${p.source} · ${p.shortSha256.take(12)}…", fontSize = 11.sp)
            }
            Text("趋势仅描述已观察到的历史记录，不推断未读取数据是否变化。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AnomaliesCard(a: FileAnalysis) {
    SectionCard("格式结构与异常提示（${a.anomalies.size}）") {
        if (a.anomalies.isEmpty()) {
            Text("未发现可定位的结构异常或提示。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            a.anomalies.forEach { issue ->
                val pos = if (issue.sector != null) "S%02d".format(issue.sector) + (issue.blockInSector?.let { " B$it" } ?: "") else "全局"
                Text(
                    "• [$pos · ${if (issue.confirmed) "已证实异常" else "仅提示/证据未知"}] ${issue.message}",
                    fontSize = 12.sp,
                    color = if (issue.confirmed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        a.structure?.let { s ->
            Text(
                "EditorStructure：${s.cardKind} · ${s.totalBlocks} 块（已读 ${s.readBlocks} / 未读 ${s.unreadBlocks} / 已修改 ${s.modifiedBlocks}）· ${s.sectors.size} 个扇区",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            s.report?.takeIf { it.isNotBlank() }?.let { report ->
                Text("M1 诊断（结构依据）：$report", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (s.notes.isNotEmpty()) {
                Text("结构提示：${s.notes.joinToString("；")}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EvidenceCard(a: FileAnalysis) {
    SectionCard("扇区证据可视化（${a.sectors.size} 个扇区）") {
        if (a.sectors.isEmpty()) {
            Text("没有可统计的标准扇区；容量与摘要已如实记录，不推断扇区结构。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(ReadColor, "已读")
                LegendDot(UnreadColor, "未读")
                LegendDot(UnknownColor, "未知")
                LegendDot(MaterialTheme.colorScheme.error, "异常")
            }
            a.sectors.forEach { s ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "S%02d · $%s 已读 · ${s.expectedBlocks} 块容量 · 异常 ${s.anomalyBlocks}".let { _ ->
                            val readPct = if (s.expectedBlocks == 0) 0 else s.readBlocks * 100 / s.expectedBlocks
                            "S%02d · %d%% 已读 · %d 块容量 · 异常 %d".format(s.sectorNumber, readPct, s.expectedBlocks, s.anomalyBlocks)
                        },
                        fontSize = 11.sp
                    )
                    EvidenceBar(
                        read = s.readBlocks, unread = s.unreadBlocks, unknown = s.unknownBlocks, anomaly = s.anomalyBlocks,
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun LibraryChecksTab(state: LibraryAnalysisUiState, vm: LibraryAnalysisViewModel, onPickBatch: () -> Unit) {
    val task = state.focusedTask
    var pickerTarget by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard("本地文件批量健康检查") {
            Text(
                "一次选择多个本地文件，逐个校验格式与证据并汇总结构健康、读取/未知/异常块。超限或读取失败只记入该条目，不中断其他文件。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onPickBatch, enabled = !state.running) { Text("选择多个本地文件检查") }
        }
        SectionCard("资料库分组健康检查（工作流 4）") {
            Text("选择资料库分组 → 只读分析该组内已有历史快照 → 生成脱敏汇总统计。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = state.selectedGroupId == null, onClick = { vm.selectGroup(null) }, label = { Text("全部有效资料") })
                state.folders.forEach { folder ->
                    FilterChip(
                        selected = state.selectedGroupId == folder.id,
                        onClick = { vm.selectGroup(folder.id) },
                        label = { Text(folder.name) }
                    )
                }
            }
            Button(onClick = { vm.runGroupHealthCheck() }, enabled = !state.running) { Text("开始分组健康检查") }
        }
        SectionCard("资料库批量统计与快照完整性") {
            Text("统计资料、快照、逻辑容量、格式分布和缺失文件提示；完整性检查重新读取本地快照并计算 SHA-256，与保存摘要比较，只报告事实。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.checkAllIntegrity() }, enabled = !state.running) { Text("检查全部快照完整性") }
                OutlinedButton(onClick = { vm.generateLibraryStatisticsReport() }, enabled = !state.running) { Text("生成批量统计报告") }
            }
        }
        SectionCard("历史快照差异分析（工作流 3 · Diff 2.0）") {
            val a = state.snapshotOptions.firstOrNull { it.id == state.snapshotAId }
            val b = state.snapshotOptions.firstOrNull { it.id == state.snapshotBId }
            Text("快照 A：${a?.let { snapshotLabel(it) } ?: "未选择"}", fontSize = 13.sp)
            OutlinedButton(onClick = { pickerTarget = "A" }, enabled = !state.running && state.snapshotOptions.isNotEmpty()) { Text("选择快照 A") }
            Text("快照 B：${b?.let { snapshotLabel(it) } ?: "未选择"}", fontSize = 13.sp)
            OutlinedButton(onClick = { pickerTarget = "B" }, enabled = !state.running && state.snapshotOptions.isNotEmpty()) { Text("选择快照 B") }
            Button(onClick = { vm.analyzeSnapshotDiff() }, enabled = !state.running && a != null && b != null && a.id != b.id) {
                Text("开始差异分析并生成脱敏报告")
            }
            Text("复用 Diff 2.0 的语义结论；只报告已证实的差异，未知/未读取证据不参与“已变化”判断，也不被视为损坏。报告不含原始块字节、Key 或完整 UID。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.snapshotOptions.isEmpty()) Text("资料库暂无历史快照。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { vm.refreshLibraryContext() }) { Text("刷新分组与快照列表") }
        }

        val summary = task?.healthSummary
        if (summary != null) HealthSummaryCard(summary, task.detail)
        if (task?.integrity?.isNotEmpty() == true) IntegrityResultCard(task.integrity, task.detail)
        if (task?.report != null && (summary != null || task.integrity.isNotEmpty())) {
            Button(onClick = { vm.previewReport(task.id) }, modifier = Modifier.fillMaxWidth()) { Text("预览脱敏报告") }
        }
    }

    if (pickerTarget != null) {
        val target = pickerTarget
        AlertDialog(
            onDismissRequest = { pickerTarget = null },
            title = { Text("选择快照 $target") },
            text = {
                Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                    state.snapshotOptions.forEach { option ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                if (target == "A") vm.selectSnapshotA(option.id) else vm.selectSnapshotB(option.id)
                                pickerTarget = null
                            }.padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            Text(snapshotLabel(option), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("${option.format} · ${option.id.take(8)} · ${formatByteCount(0)}".replace(" · 0 B", ""), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickerTarget = null }) { Text("取消") } }
        )
    }
}

private val snapshotDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
private fun snapshotLabel(o: SnapshotOption): String =
    "${o.cardName} · ${snapshotDateFormat.format(Date(o.createdAt))} · ${o.id.take(8)}"

@Composable
private fun HealthSummaryCard(summary: BatchHealthSummary, detail: String) {
    SectionCard("健康检查汇总") {
        Text("共 ${summary.total} 项 · 结构完好 ${summary.healthy} · 证据不完整 ${summary.partialEvidence} · 结构异常 ${summary.attention} · 格式无效 ${summary.invalidFormat} · 格式未验证 ${summary.unverifiedFormat} · 无法读取 ${summary.unreadable}", fontSize = 13.sp)
        EvidenceBar(summary.readBlocks, summary.unreadBlocks, summary.unknownBlocks, summary.anomalyBlocks, Modifier.fillMaxWidth().height(12.dp))
        Text("已读 ${summary.readBlocks} / 未读 ${summary.unreadBlocks} / 未知 ${summary.unknownBlocks} / 异常 ${summary.anomalyBlocks} 块 · 逻辑容量 ${formatByteCount(summary.capacityBlocks * 16L)} · 文件容量 ${formatByteCount(summary.totalFileBytes)}", fontSize = 12.sp)
        if (detail.isNotBlank()) Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        summary.items.take(50).forEach { item -> HealthItemRow(item) }
        if (summary.items.size > 50) Text("… 其余 ${summary.items.size - 50} 项请查看完整脱敏报告。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HealthItemRow(item: BatchHealthItem) {
    val a = item.analysis
    Column(Modifier.fillMaxWidth()) {
        Text(item.fileName, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (a == null) "无法读取：${item.error ?: "未知错误"}"
            else "${a.health.label} · 已读 ${a.readBlocks} / 未读 ${a.unreadBlocks} / 未知 ${a.unknownBlocks} / 异常 ${a.anomalyBlocks} · ${a.formatCheck.message}",
            fontSize = 11.sp,
            color = if (a == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun IntegrityResultCard(displays: List<IntegrityDisplay>, detail: String) {
    SectionCard("快照完整性检查结果") {
        Text(detail, fontSize = 13.sp)
        val counts = displays.groupingBy { it.record.status }.eachCount()
        Text(
            "摘要一致 ${counts[IntegrityStatus.OK] ?: 0} · 文件缺失 ${counts[IntegrityStatus.MISSING] ?: 0} · 摘要不一致 ${counts[IntegrityStatus.HASH_MISMATCH] ?: 0} · 无法读取 ${counts[IntegrityStatus.UNREADABLE] ?: 0}",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val ordered = displays.sortedBy { if (it.record.isIssue) 0 else 1 }
        ordered.take(80).forEach { d ->
            val color = if (d.record.status == IntegrityStatus.OK) ReadColor else MaterialTheme.colorScheme.error
            Column(Modifier.fillMaxWidth()) {
                Text("${d.cardName} · ${d.fileName}", fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${ReportCenter.integrityLabel(d.record.status)} · 快照 ${d.record.snapshotId.take(8)} · 预期 ${d.record.expectedSha256.take(12)}…" +
                        (d.record.actualSha256?.let { " · 实际 ${it.take(12)}…" } ?: ""),
                    fontSize = 11.sp, color = color
                )
            }
        }
        if (displays.size > 80) Text("… 其余 ${displays.size - 80} 项请查看完整脱敏报告。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("缺失仅表示磁盘文件不可用；摘要不一致仅表示当前内容与保存摘要不同。两者都不会被自动修复、覆盖或删除。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReportPreviewTab(state: LibraryAnalysisUiState, vm: LibraryAnalysisViewModel) {
    val doc = state.focusedReport
    if (doc == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("尚无报告可预览", fontWeight = FontWeight.SemiBold)
            Text("完成本地文件、完整性、分组健康或历史快照差异分析后，脱敏报告会出现在这里。也可以从任务列表打开历史结果。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { vm.setTab(3) }) { Text("查看任务列表") }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard(doc.title) {
            Text("对象：${doc.subject}", fontSize = 13.sp)
            Text("生成时间：${ReportCenter.displayTimestamp(doc.generatedAt)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(doc.confidentialityNotice, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            Text("导出到文件（系统文件选择器）", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportFormat.entries.forEach { format ->
                    OutlinedButton(onClick = { vm.requestExport(format) }) {
                        Text(when (format) { ReportFormat.HTML -> "HTML"; ReportFormat.PDF -> "PDF"; ReportFormat.MARKDOWN -> "Markdown"; ReportFormat.JSON -> "JSON" })
                    }
                }
            }
            Text("通过系统分享发送（仅分享当前脱敏报告）", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportFormat.entries.forEach { format ->
                    TextButton(onClick = { vm.requestShare(format) }) {
                        Text("分享 " + when (format) { ReportFormat.HTML -> "HTML"; ReportFormat.PDF -> "PDF"; ReportFormat.MARKDOWN -> "Markdown"; ReportFormat.JSON -> "JSON" })
                    }
                }
            }
            Text("所有格式由同一份已脱敏 ReportDocument 本地渲染，不调用外部转换服务。分享时临时副本位于应用私有缓存，下一次分享或关闭页面时回收。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("报告预览（脱敏）") {
            SelectionContainer {
                Text(
                    ReportRenderer.previewText(doc),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun TaskListTab(state: LibraryAnalysisUiState, vm: LibraryAnalysisViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("分析任务列表与结果汇总（本次会话最近 ${state.tasks.size} 项）", fontWeight = FontWeight.SemiBold)
        Text("任务按开始时间倒序展示。取消或失败不会影响已提交的报告；分析结果保留在内存中，应用进程被系统回收后不保留任务历史。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.runningTask != null) {
            OutlinedButton(onClick = { vm.cancelActive() }) { Text("取消正在运行的任务", color = MaterialTheme.colorScheme.error) }
        }
        if (state.tasks.isEmpty()) Text("暂无分析任务。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.tasks.forEach { task ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(task.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Text(
                            when (task.status) {
                                AnalysisTaskStatus.RUNNING -> "运行中"
                                AnalysisTaskStatus.COMPLETED -> "已完成"
                                AnalysisTaskStatus.CANCELLED -> "已取消"
                                AnalysisTaskStatus.FAILED -> "失败"
                            },
                            color = statusColor(task.status), fontSize = 12.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    Text("开始：${snapshotDateFormat.format(Date(task.startedAt))}" + (task.finishedAt?.let { " · 结束：${snapshotDateFormat.format(Date(it))}" } ?: ""), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (task.detail.isNotBlank()) Text(task.detail, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (task.analysis != null || task.integrity.isNotEmpty() || task.healthSummary != null) {
                            TextButton(onClick = { vm.openTaskResult(task.id) }) { Text("查看结果") }
                        }
                        if (task.report != null) {
                            TextButton(onClick = { vm.previewReport(task.id) }) { Text("预览报告") }
                        }
                    }
                }
            }
        }
    }
}
