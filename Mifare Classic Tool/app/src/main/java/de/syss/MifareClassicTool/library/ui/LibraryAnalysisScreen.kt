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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.domain.EditorCardKind
import de.syss.MifareClassicTool.library.analysis.AnalysisCenter
import de.syss.MifareClassicTool.library.analysis.AnalysisContext
import de.syss.MifareClassicTool.library.analysis.AnalysisInsight
import de.syss.MifareClassicTool.library.analysis.BatchHealthItem
import de.syss.MifareClassicTool.library.analysis.BatchHealthSummary
import de.syss.MifareClassicTool.library.analysis.BlockEvidence
import de.syss.MifareClassicTool.library.analysis.EvidenceFilter
import de.syss.MifareClassicTool.library.analysis.EvidenceKind
import de.syss.MifareClassicTool.library.analysis.FileAnalysis
import de.syss.MifareClassicTool.library.analysis.FileHealth
import de.syss.MifareClassicTool.library.analysis.InsightCode
import de.syss.MifareClassicTool.library.analysis.InsightSeverity
import de.syss.MifareClassicTool.library.analysis.IntegrityStatus
import de.syss.MifareClassicTool.library.analysis.ReportCenter
import de.syss.MifareClassicTool.library.analysis.ReportFormat
import de.syss.MifareClassicTool.library.analysis.ReportRenderer
import de.syss.MifareClassicTool.library.analysis.SectorEvidence
import de.syss.MifareClassicTool.ui.components.MctSectionCard
import de.syss.MifareClassicTool.ui.components.MctSectionHeader
import de.syss.MifareClassicTool.ui.components.MctTopAppBar
import de.syss.MifareClassicTool.ui.m1diagnostics.EXTRA_M1_DIAG_DUMP
import de.syss.MifareClassicTool.ui.m1diagnostics.M1DiagnosticsActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LibraryAnalysisActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm: LibraryAnalysisViewModel =
            ViewModelProvider(this)[LibraryAnalysisViewModel::class.java]
        // 只读深链只在首次创建时消费一次；旋转或进程内重建沿用 ViewModel 中的上下文与结果。
        if (savedInstanceState == null) {
            val launch = intent
            vm.handleLaunchIntent(
                snapshotId = launch.getStringExtra(AnalysisCenterIntents.EXTRA_SNAPSHOT_ID),
                editorName = launch.getStringExtra(AnalysisCenterIntents.EXTRA_EDITOR_NAME),
                editorLines = launch.getStringArrayListExtra(AnalysisCenterIntents.EXTRA_EDITOR_LINES),
                diffA = launch.getStringExtra(AnalysisCenterIntents.EXTRA_DIFF_A),
                diffB = launch.getStringExtra(AnalysisCenterIntents.EXTRA_DIFF_B),
                targetTab = if (launch.hasExtra(AnalysisCenterIntents.EXTRA_TARGET_TAB)) {
                    launch.getIntExtra(AnalysisCenterIntents.EXTRA_TARGET_TAB, 0)
                } else {
                    null
                }
            )
        }
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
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

@Composable
private fun readColor(): Color = if (isSystemInDarkTheme()) Color(0xFF81C784) else Color(0xFF2E7D32)
@Composable
private fun unreadColor(): Color = if (isSystemInDarkTheme()) Color(0xFF90CAF9) else Color(0xFF1565C0)
@Composable
private fun unknownColor(): Color = if (isSystemInDarkTheme()) Color(0xFFBDBDBD) else Color(0xFF757575)

@Composable
private fun statusColor(status: AnalysisTaskStatus): Color = when (status) {
    AnalysisTaskStatus.RUNNING -> unreadColor()
    AnalysisTaskStatus.COMPLETED -> readColor()
    AnalysisTaskStatus.CANCELLED -> if (isSystemInDarkTheme()) Color(0xFFFFCC80) else Color(0xFFB26A00)
    AnalysisTaskStatus.FAILED -> MaterialTheme.colorScheme.error
}

@Composable
private fun LibraryAnalysisRoute(vm: LibraryAnalysisViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val shareNoApp = tr(R.string.p22_share_no_app)
    val snackbar = remember { SnackbarHostState() }
    val openM1: (List<String>) -> Unit = { lines ->
        runCatching {
            context.startActivity(
                Intent(context, M1DiagnosticsActivity::class.java)
                    .putExtra(EXTRA_M1_DIAG_DUMP, lines.toTypedArray())
            )
        }
    }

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
        if (!launched) snackbar.showSnackbar(shareNoApp)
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
            MctTopAppBar(
                title = tr(R.string.library_analysis_title),
                onBackClick = onBack,
                actions = {
                    if (state.running) {
                        TextButton(onClick = { vm.cancelActive() }) {
                            Text(tr(R.string.p22_cancel_task), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(
                selectedTabIndex = state.tab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                listOf(
                    tr(R.string.p22_tab_local), tr(R.string.p22_tab_checks),
                    tr(R.string.p22_tab_reports), tr(R.string.p22_tab_tasks)
                ).forEachIndexed { index, title ->
                    Tab(
                        selected = state.tab == index,
                        onClick = { vm.setTab(index) },
                        modifier = Modifier.testTag("analysis_tab_$index"),
                        text = {
                            Text(
                                title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp,
                                fontWeight = if (state.tab == index) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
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
                    tr(R.string.p22_task_progress, task?.title ?: tr(R.string.p22_analyzing), state.progressDone, total),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            when (state.tab) {
                0 -> LocalAnalysisTab(
                    state, vm,
                    onPickSingle = { singleFileLauncher.launch(arrayOf("*/*")) },
                    onOpenM1 = openM1
                )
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
    MctSectionCard(title = title, modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun LocalAnalysisTab(
    state: LibraryAnalysisUiState,
    vm: LibraryAnalysisViewModel,
    onPickSingle: () -> Unit,
    onOpenM1: (List<String>) -> Unit
) {
    val task = state.focusedTask
    val analysis = task?.analysis
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AnalysisContextCard(state.analysisContext)
        AnalysisSourceCard(
            state = state,
            onPickSingle = onPickSingle
        )
        if (analysis == null) {
            Text(
                tr(R.string.p22_local_empty),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)
            )
            return@Column
        }
        AnalysisSummaryCard(analysis)
        InsightCard(state.focusedInsights)
        ObservationsCard(
            analysis = analysis,
            filter = state.evidenceFilter,
            onFilterChange = vm::setEvidenceFilter
        )
        M1DiagnosisCard(
            lines = state.focusedSourceLines,
            onOpenM1 = onOpenM1
        )
        HistoryCard(analysis)
        AnomaliesCard(analysis)
        task?.report?.let {
            Button(onClick = { vm.previewReport(task.id) }, modifier = Modifier.fillMaxWidth()) {
                Text(tr(R.string.p22_preview_single_report))
            }
        }
    }
}

@Composable
private fun AnalysisContextCard(context: AnalysisContext?) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("analysis_context_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    tr(R.string.p24_context_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("analysis_readonly_chip")
                ) {
                    Text(
                        tr(R.string.p24_readonly_chip),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            if (context == null) {
                Text(
                    tr(R.string.p24_no_context),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    AnalysisCenter.safeTitle(context.title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (context.subtitle.isNotBlank()) {
                    Text(
                        context.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                context.sourceLabel?.takeIf { it.isNotBlank() }?.let { label ->
                    Text(
                        tr(R.string.p24_source_prefix, label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalysisSourceCard(state: LibraryAnalysisUiState, onPickSingle: () -> Unit) {
    SectionCard(
        title = tr(R.string.p22_local_title),
        modifier = Modifier.testTag("analysis_source_picker")
    ) {
        Text(
            tr(R.string.p22_local_desc),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onPickSingle, enabled = !state.running) {
            Text(tr(R.string.p22_choose_local_file))
        }
        Text(tr(R.string.p22_single_limit), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InsightCard(insights: List<AnalysisInsight>) {
    if (insights.isEmpty()) return
    SectionCard(
        title = tr(R.string.p24_section_insights),
        modifier = Modifier.testTag("analysis_insights")
    ) {
        insights.forEach { insight ->
            InsightRow(insight)
        }
    }
}

@Composable
private fun InsightRow(insight: AnalysisInsight) {
    val titleRes: Int
    val detailRes: Int
    when (insight.code) {
        InsightCode.FORMAT_VALID -> { titleRes = R.string.p24_insight_format_valid; detailRes = R.string.p24_insight_format_valid_detail }
        InsightCode.FORMAT_WARNING -> { titleRes = R.string.p24_insight_format_warning; detailRes = R.string.p24_insight_format_warning_detail }
        InsightCode.FORMAT_INVALID -> { titleRes = R.string.p24_insight_format_invalid; detailRes = R.string.p24_insight_format_invalid_detail }
        InsightCode.FORMAT_UNVERIFIED -> { titleRes = R.string.p24_insight_format_unverified; detailRes = R.string.p24_insight_format_unverified_detail }
        InsightCode.EVIDENCE_COMPLETE -> { titleRes = R.string.p24_insight_evidence_complete; detailRes = R.string.p24_insight_evidence_complete_detail }
        InsightCode.EVIDENCE_PARTIAL -> { titleRes = R.string.p24_insight_evidence_partial; detailRes = R.string.p24_insight_evidence_partial_detail }
        InsightCode.ANOMALY_CONFIRMED -> { titleRes = R.string.p24_insight_anomaly_confirmed; detailRes = R.string.p24_insight_anomaly_confirmed_detail }
        InsightCode.ANOMALY_HINT -> { titleRes = R.string.p24_insight_anomaly_hint; detailRes = R.string.p24_insight_anomaly_hint_detail }
        InsightCode.AUTH_NO_KEY -> { titleRes = R.string.p24_insight_auth_no_key; detailRes = R.string.p24_insight_auth_no_key_detail }
        InsightCode.AUTH_ACCESS_RESTRICTED -> { titleRes = R.string.p24_insight_auth_access; detailRes = R.string.p24_insight_auth_access_detail }
        InsightCode.AUTH_INVALID_AC -> { titleRes = R.string.p24_insight_auth_invalid_ac; detailRes = R.string.p24_insight_auth_invalid_ac_detail }
        InsightCode.VALUE_BLOCKS_FOUND -> { titleRes = R.string.p24_insight_value_blocks; detailRes = R.string.p24_insight_value_blocks_detail }
        InsightCode.HISTORY_OBSERVED -> { titleRes = R.string.p24_insight_history; detailRes = R.string.p24_insight_history_detail }
    }
    val accent = when (insight.severity) {
        InsightSeverity.POSITIVE -> readColor()
        InsightSeverity.WARNING -> if (isSystemInDarkTheme()) Color(0xFFFFCC80) else Color(0xFFB26A00)
        InsightSeverity.ERROR -> MaterialTheme.colorScheme.error
        InsightSeverity.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier.padding(top = 6.dp).size(8.dp)
                .background(accent, MaterialTheme.shapes.extraSmall)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                tr(titleRes, insight.count.toString()),
                style = MaterialTheme.typography.titleSmall,
                color = accent
            )
            Text(
                tr(detailRes, insight.count.toString()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ObservationsCard(
    analysis: FileAnalysis,
    filter: EvidenceFilter,
    onFilterChange: (EvidenceFilter) -> Unit
) {
    SectionCard(
        title = tr(R.string.p22_evidence_title, analysis.sectors.size),
        modifier = Modifier.testTag("analysis_evidence")
    ) {
        if (analysis.sectors.isEmpty()) {
            Text(
                tr(R.string.p22_evidence_none),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@SectionCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LegendDot(readColor(), tr(R.string.p22_read))
            LegendDot(unreadColor(), tr(R.string.p22_unread))
            LegendDot(unknownColor(), tr(R.string.p22_unknown))
            LegendDot(MaterialTheme.colorScheme.error, tr(R.string.p22_anomaly))
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            EvidenceFilter.entries.forEach { option ->
                val label = when (option) {
                    EvidenceFilter.ALL -> tr(R.string.p24_filter_all)
                    EvidenceFilter.READ -> tr(R.string.p24_filter_read)
                    EvidenceFilter.UNREAD -> tr(R.string.p24_filter_unread)
                    EvidenceFilter.UNKNOWN -> tr(R.string.p24_filter_unknown)
                    EvidenceFilter.ANOMALY -> tr(R.string.p24_filter_anomaly)
                }
                FilterChip(
                    selected = filter == option,
                    onClick = { onFilterChange(option) },
                    modifier = Modifier.testTag("analysis_filter_${option.name.lowercase()}"),
                    label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                )
            }
        }
        val sectors = AnalysisCenter.filterSectors(analysis.sectors, filter)
        if (sectors.isEmpty()) {
            Text(
                tr(R.string.p24_sector_empty),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        sectors.forEach { sector ->
            SectorEvidenceRow(sector, filter)
        }
    }
}

@Composable
private fun SectorEvidenceRow(sector: SectorEvidence, filter: EvidenceFilter) {
    var expanded by remember(sector.sectorNumber, filter) { mutableStateOf(false) }
    val blocks = AnalysisCenter.blocksFor(sector, filter)
    Column(
        modifier = Modifier.fillMaxWidth()
            .then(Modifier.testTag("analysis_sector_${sector.sectorNumber}"))
            .clickable(enabled = blocks.isNotEmpty()) { expanded = !expanded }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            tr(R.string.p24_filter_sector_row, sector.sectorNumber.toString(), sector.readPercent.toString()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        EvidenceBar(
            read = sector.readBlocks,
            unread = sector.unreadBlocks,
            unknown = sector.unknownBlocks,
            anomaly = sector.anomalyBlocks,
            modifier = Modifier.fillMaxWidth().height(8.dp)
        )
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().testTag("analysis_sector_blocks_${sector.sectorNumber}")
                    .padding(start = 12.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                blocks.forEach { block -> BlockEvidenceLine(block) }
            }
        } else if (blocks.isNotEmpty()) {
            Text(
                tr(R.string.p22_sector_row, sector.sectorNumber, sector.readPercent, sector.expectedBlocks, sector.anomalyBlocks),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BlockEvidenceLine(block: BlockEvidence) {
    val context = LocalContext.current
    val color = when (block.evidence) {
        EvidenceKind.READ -> readColor()
        EvidenceKind.UNREAD -> unreadColor()
        EvidenceKind.UNKNOWN -> unknownColor()
        EvidenceKind.ANOMALY -> MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(6.dp).background(color, MaterialTheme.shapes.extraSmall))
        Text(
            tr(
                R.string.p24_block_row,
                block.blockInSector.toString(),
                block.cardBlockIndex.toString(),
                block.role,
                context.analysisEvidenceLabel(block.evidence)
            ),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = color
        )
    }
}

@Composable
private fun M1DiagnosisCard(lines: List<String>?, onOpenM1: (List<String>) -> Unit) {
    val available = !lines.isNullOrEmpty()
    SectionCard(title = tr(R.string.m1_diagnostics_title), modifier = Modifier.testTag("analysis_m1_card")) {
        if (!available) {
            Text(
                tr(R.string.p24_m1_unavailable),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = { lines?.let(onOpenM1) },
            enabled = available && !lines.isNullOrEmpty(),
            modifier = Modifier.testTag("analysis_open_m1")
        ) {
            Text(tr(R.string.p24_open_m1))
        }
    }
}

@Composable
private fun AnalysisSummaryCard(a: FileAnalysis) {
    val context = LocalContext.current
    val healthColor = when (a.health) {
        FileHealth.HEALTHY -> readColor()
        FileHealth.PARTIAL_EVIDENCE, FileHealth.UNVERIFIED_FORMAT -> unknownColor()
        FileHealth.ATTENTION, FileHealth.INVALID_FORMAT -> MaterialTheme.colorScheme.error
    }
    SectionCard(tr(R.string.p22_analysis_result_title, a.fileName)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(healthColor, RoundedCornerShape(5.dp)))
            Text(context.analysisHealthLabel(a.health), fontWeight = FontWeight.SemiBold, color = healthColor)
        }
        Text(tr(R.string.p22_format_check_line, context.analysisFormatMessage(a)), fontSize = 13.sp)
        Text(
            tr(
                R.string.p22_format_structure_line,
                context.analysisFormatLabel(a.format),
                context.analysisCardKindLabel(a)
            ),
            fontSize = 12.sp
        )
        Text(tr(R.string.p22_file_capacity_line, formatByteCount(a.fileSizeBytes), a.fileSizeBytes), fontSize = 12.sp)
        Text(tr(R.string.p22_logical_capacity_line, formatByteCount(a.capacityBytes), a.capacityBytes, a.capacityBlocks, a.sectorCount), fontSize = 12.sp)
        Text(
            tr(R.string.p22_content_sha_line, a.contentSha256.take(16), if (a.contentSha256.length > 16) tr(R.string.p22_sha_prefix_only) else ""),
            fontSize = 11.sp, fontFamily = FontFamily.Monospace
        )
        HorizontalDivider()
        EvidenceBar(
            read = a.readBlocks, unread = a.unreadBlocks, unknown = a.unknownBlocks, anomaly = a.anomalyBlocks,
            modifier = Modifier.fillMaxWidth().height(14.dp)
        )
        LegendLine(readColor(), tr(R.string.p22_read), a.readBlocks, a.readBytes, a.capacityBlocks)
        LegendLine(unreadColor(), tr(R.string.p22_unread), a.unreadBlocks, a.unreadBytes, a.capacityBlocks)
        LegendLine(unknownColor(), tr(R.string.p22_unknown), a.unknownBlocks, a.unknownBytes, a.capacityBlocks)
        LegendLine(MaterialTheme.colorScheme.error, tr(R.string.p22_anomaly), a.anomalyBlocks, a.anomalyBytes, a.capacityBlocks)
        Text(
            tr(R.string.p22_evidence_principle),
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (a.noKeySectors > 0 || a.accessRestrictedSectors > 0 || a.invalidAcSectors > 0) {
            Text(
                tr(R.string.p22_auth_limits, a.noKeySectors, a.accessRestrictedSectors, a.invalidAcSectors),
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
        if (read > 0) Box(Modifier.weight(read.toFloat() / total).fillMaxSize().background(readColor()))
        if (unread > 0) Box(Modifier.weight(unread.toFloat() / total).fillMaxSize().background(unreadColor()))
        if (unknown > 0) Box(Modifier.weight(unknown.toFloat() / total).fillMaxSize().background(unknownColor()))
        if (anomaly > 0) Box(Modifier.weight(anomaly.toFloat() / total).fillMaxSize().background(err))
    }
}

@Composable
private fun LegendLine(color: Color, label: String, blocks: Int, bytes: Long, capacityBlocks: Int) {
    val pct = if (capacityBlocks <= 0) 0.0 else blocks * 100.0 / capacityBlocks
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Text(tr(R.string.p22_legend_line, label, blocks, formatByteCount(bytes), "%.1f".format(Locale.ROOT, pct)), fontSize = 12.sp)
    }
}

@Composable
private fun HistoryCard(a: FileAnalysis) {
    SectionCard(tr(R.string.p22_history_title)) {
        if (a.history.count == 0) {
            Text(tr(R.string.p22_history_none), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(tr(R.string.p22_history_points, a.history.count), fontSize = 13.sp)
            val delta = a.history.firstToLastDeltaBytes
            Text(
                tr(
                    R.string.p22_history_capacity,
                    a.history.minBytes?.let { formatByteCount(it) } ?: "—",
                    a.history.maxBytes?.let { formatByteCount(it) } ?: "—"
                ) + (delta?.let {
                    tr(R.string.p22_history_delta, (if (it >= 0) "+" else "") + formatByteCount(kotlin.math.abs(it)))
                } ?: ""),
                fontSize = 12.sp
            )
            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
            a.history.points.forEach { p ->
                Text("• ${fmt.format(Date(p.timestamp))} · ${formatByteCount(p.sizeBytes)} · ${p.source} · ${p.shortSha256.take(12)}…", fontSize = 11.sp)
            }
            Text(tr(R.string.p22_history_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AnomaliesCard(a: FileAnalysis) {
    val context = LocalContext.current
    SectionCard(tr(R.string.p22_anomalies_title, a.anomalies.size)) {
        if (a.anomalies.isEmpty()) {
            Text(tr(R.string.p22_anomalies_none), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            a.anomalies.forEach { issue ->
                val pos = if (issue.sector != null) "S%02d".format(issue.sector) + (issue.blockInSector?.let { " B$it" } ?: "") else tr(R.string.p22_global)
                Text(
                    tr(
                        R.string.p22_anomaly_item,
                        pos,
                        if (issue.confirmed) tr(R.string.p22_confirmed_anomaly) else tr(R.string.p22_unknown_hint),
                        context.analysisAnomalyLabel(issue)
                    ),
                    fontSize = 12.sp,
                    color = if (issue.confirmed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        a.structure?.let { s ->
            val cardKind = if (s.cardKind == EditorCardKind.UNKNOWN) {
                tr(R.string.p24_card_kind_unknown)
            } else {
                s.cardKind.label
            }
            Text(
                tr(R.string.p22_structure_line, cardKind, s.totalBlocks, s.readBlocks, s.unreadBlocks, s.modifiedBlocks, s.sectors.size),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            s.report?.takeIf { it.isNotBlank() }?.let {
                Text(tr(R.string.p24_structure_report_hint), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val notes = context.analysisStructureNotes(s.notes)
            if (notes.isNotEmpty()) {
                Text(tr(R.string.p22_structure_notes, notes.joinToString(tr(R.string.p22_notes_separator))), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EvidenceCard(a: FileAnalysis) {
    SectionCard(tr(R.string.p22_evidence_title, a.sectors.size)) {
        if (a.sectors.isEmpty()) {
            Text(tr(R.string.p22_evidence_none), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(readColor(), tr(R.string.p22_read))
                LegendDot(unreadColor(), tr(R.string.p22_unread))
                LegendDot(unknownColor(), tr(R.string.p22_unknown))
                LegendDot(MaterialTheme.colorScheme.error, tr(R.string.p22_anomaly))
            }
            a.sectors.forEach { s ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val readPct = if (s.expectedBlocks == 0) 0 else s.readBlocks * 100 / s.expectedBlocks
                    Text(tr(R.string.p22_sector_row, s.sectorNumber, readPct, s.expectedBlocks, s.anomalyBlocks), fontSize = 11.sp)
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
        SectionCard(tr(R.string.p22_batch_health_title)) {
            Text(
                tr(R.string.p22_batch_health_desc),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onPickBatch, enabled = !state.running) { Text(tr(R.string.p22_choose_batch_files)) }
        }
        SectionCard(tr(R.string.p22_group_health_title)) {
            Text(tr(R.string.p22_group_health_desc), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = state.selectedGroupId == null, onClick = { vm.selectGroup(null) }, label = { Text(tr(R.string.p22_all_active_cards)) })
                state.folders.forEach { folder ->
                    FilterChip(
                        selected = state.selectedGroupId == folder.id,
                        onClick = { vm.selectGroup(folder.id) },
                        label = { Text(folder.name) }
                    )
                }
            }
            Button(onClick = { vm.runGroupHealthCheck() }, enabled = !state.running) { Text(tr(R.string.p22_start_group_health)) }
        }
        SectionCard(tr(R.string.p22_stats_title)) {
            Text(tr(R.string.p22_stats_desc), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.checkAllIntegrity() }, enabled = !state.running) { Text(tr(R.string.p22_check_all_integrity)) }
                OutlinedButton(onClick = { vm.generateLibraryStatisticsReport() }, enabled = !state.running) { Text(tr(R.string.p22_generate_stats_report)) }
            }
        }
        SectionCard(tr(R.string.p22_diff_title)) {
            val a = state.snapshotOptions.firstOrNull { it.id == state.snapshotAId }
            val b = state.snapshotOptions.firstOrNull { it.id == state.snapshotBId }
            Text(tr(R.string.p22_snapshot_a, a?.let { snapshotLabel(it) } ?: tr(R.string.p22_not_selected)), fontSize = 13.sp)
            OutlinedButton(onClick = { pickerTarget = "A" }, enabled = !state.running && state.snapshotOptions.isNotEmpty()) { Text(tr(R.string.p22_select_snapshot_a)) }
            Text(tr(R.string.p22_snapshot_b, b?.let { snapshotLabel(it) } ?: tr(R.string.p22_not_selected)), fontSize = 13.sp)
            OutlinedButton(onClick = { pickerTarget = "B" }, enabled = !state.running && state.snapshotOptions.isNotEmpty()) { Text(tr(R.string.p22_select_snapshot_b)) }
            Button(onClick = { vm.analyzeSnapshotDiff() }, enabled = !state.running && a != null && b != null && a.id != b.id) {
                Text(tr(R.string.p22_start_diff_report))
            }
            Text(tr(R.string.p22_diff_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.snapshotOptions.isEmpty()) Text(tr(R.string.p22_no_snapshots), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { vm.refreshLibraryContext() }) { Text(tr(R.string.p22_refresh_context)) }
        }

        val summary = task?.healthSummary
        if (summary != null) HealthSummaryCard(summary, task.detail)
        if (task?.integrity?.isNotEmpty() == true) IntegrityResultCard(task.integrity, task.detail)
        if (task?.report != null && (summary != null || task.integrity.isNotEmpty())) {
            Button(onClick = { vm.previewReport(task.id) }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.p22_preview_report)) }
        }
    }

    if (pickerTarget != null) {
        val target = pickerTarget ?: "A"
        AlertDialog(
            onDismissRequest = { pickerTarget = null },
            title = { Text(tr(R.string.p22_pick_snapshot_title, target)) },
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
            confirmButton = { TextButton(onClick = { pickerTarget = null }) { Text(tr(R.string.p22_cancel)) } }
        )
    }
}

private fun snapshotLabel(o: SnapshotOption): String =
    "${o.cardName} · ${o.createdAt.asReadableTime()} · ${o.id.take(8)}"

@Composable
private fun HealthSummaryCard(summary: BatchHealthSummary, detail: String) {
    SectionCard(tr(R.string.p22_health_summary_title)) {
        Text(tr(R.string.p22_health_summary_total, summary.total, summary.healthy, summary.partialEvidence, summary.attention, summary.invalidFormat, summary.unverifiedFormat, summary.unreadable), fontSize = 13.sp)
        EvidenceBar(summary.readBlocks, summary.unreadBlocks, summary.unknownBlocks, summary.anomalyBlocks, Modifier.fillMaxWidth().height(12.dp))
        Text(tr(R.string.p22_health_summary_blocks, summary.readBlocks, summary.unreadBlocks, summary.unknownBlocks, summary.anomalyBlocks, formatByteCount(summary.capacityBlocks * 16L), formatByteCount(summary.totalFileBytes)), fontSize = 12.sp)
        if (detail.isNotBlank()) Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        summary.items.take(50).forEach { item -> HealthItemRow(item) }
        if (summary.items.size > 50) Text(tr(R.string.p22_health_more, summary.items.size - 50), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HealthItemRow(item: BatchHealthItem) {
    val context = LocalContext.current
    val a = item.analysis
    Column(Modifier.fillMaxWidth()) {
        Text(item.fileName, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (a == null) tr(R.string.p22_unreadable_with_reason, item.error ?: tr(R.string.p22_err_unknown))
            else tr(
                R.string.p22_health_item_line,
                context.analysisHealthLabel(a.health),
                a.readBlocks,
                a.unreadBlocks,
                a.unknownBlocks,
                a.anomalyBlocks,
                context.analysisFormatMessage(a)
            ),
            fontSize = 11.sp,
            color = if (a == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun IntegrityResultCard(displays: List<IntegrityDisplay>, detail: String) {
    SectionCard(tr(R.string.p22_integrity_result_title)) {
        Text(detail, fontSize = 13.sp)
        val counts = displays.groupingBy { it.record.status }.eachCount()
        Text(
            tr(R.string.p22_integrity_counts, counts[IntegrityStatus.OK] ?: 0, counts[IntegrityStatus.MISSING] ?: 0, counts[IntegrityStatus.HASH_MISMATCH] ?: 0, counts[IntegrityStatus.UNREADABLE] ?: 0),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val ordered = displays.sortedBy { if (it.record.isIssue) 0 else 1 }
        ordered.take(80).forEach { d ->
            val color = if (d.record.status == IntegrityStatus.OK) readColor() else MaterialTheme.colorScheme.error
            Column(Modifier.fillMaxWidth()) {
                Text("${d.cardName} · ${d.fileName}", fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    tr(R.string.p22_integrity_item_meta, ReportCenter.integrityLabel(d.record.status), d.record.snapshotId.take(8), d.record.expectedSha256.take(12)) +
                        (d.record.actualSha256?.let { tr(R.string.p22_integrity_actual, it.take(12)) } ?: ""),
                    fontSize = 11.sp, color = color
                )
            }
        }
        if (displays.size > 80) Text(tr(R.string.p22_integrity_more, displays.size - 80), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tr(R.string.p22_integrity_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReportPreviewTab(state: LibraryAnalysisUiState, vm: LibraryAnalysisViewModel) {
    val doc = state.focusedReport
    if (doc == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr(R.string.p22_report_none_title), fontWeight = FontWeight.SemiBold)
            Text(tr(R.string.p22_report_none_desc), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { vm.setTab(3) }) { Text(tr(R.string.p22_view_tasks)) }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard(doc.title) {
            Text(tr(R.string.p22_report_subject, doc.subject), fontSize = 13.sp)
            Text(tr(R.string.p22_report_generated, ReportCenter.displayTimestamp(doc.generatedAt)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(doc.confidentialityNotice, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            Text(tr(R.string.p22_export_via_picker), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportFormat.entries.forEach { format ->
                    OutlinedButton(onClick = { vm.requestExport(format) }) {
                        Text(when (format) { ReportFormat.HTML -> "HTML"; ReportFormat.PDF -> "PDF"; ReportFormat.MARKDOWN -> "Markdown"; ReportFormat.JSON -> "JSON" })
                    }
                }
            }
            Text(tr(R.string.p22_share_via_system), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportFormat.entries.forEach { format ->
                    TextButton(onClick = { vm.requestShare(format) }) {
                        Text(tr(R.string.p22_share_format, when (format) { ReportFormat.HTML -> "HTML"; ReportFormat.PDF -> "PDF"; ReportFormat.MARKDOWN -> "Markdown"; ReportFormat.JSON -> "JSON" }))
                    }
                }
            }
            Text(tr(R.string.p22_report_export_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard(tr(R.string.p22_report_preview_secure)) {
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
        Text(tr(R.string.p22_tasklist_title, state.tasks.size), fontWeight = FontWeight.SemiBold)
        Text(tr(R.string.p22_tasklist_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.runningTask != null) {
            OutlinedButton(onClick = { vm.cancelActive() }) { Text(tr(R.string.p22_cancel_running), color = MaterialTheme.colorScheme.error) }
        }
        if (state.tasks.isEmpty()) Text(tr(R.string.p22_no_tasks), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.tasks.forEach { task ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(task.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Text(
                            when (task.status) {
                                AnalysisTaskStatus.RUNNING -> tr(R.string.p22_status_running)
                                AnalysisTaskStatus.COMPLETED -> tr(R.string.p22_status_completed)
                                AnalysisTaskStatus.CANCELLED -> tr(R.string.p22_status_cancelled)
                                AnalysisTaskStatus.FAILED -> tr(R.string.p22_status_failed)
                            },
                            color = statusColor(task.status), fontSize = 12.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    Text(tr(R.string.p22_task_time_start, task.startedAt.asReadableTime()) + (task.finishedAt?.let { tr(R.string.p22_task_time_end, it.asReadableTime()) } ?: ""), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (task.detail.isNotBlank()) Text(task.detail, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (task.analysis != null || task.integrity.isNotEmpty() || task.healthSummary != null) {
                            TextButton(onClick = { vm.openTaskResult(task.id) }) { Text(tr(R.string.p22_view_result)) }
                        }
                        if (task.report != null) {
                            TextButton(onClick = { vm.previewReport(task.id) }) { Text(tr(R.string.p22_preview_report)) }
                        }
                    }
                }
            }
        }
    }
}
