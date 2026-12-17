package de.syss.MifareClassicTool.library.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.syss.MifareClassicTool.library.analysis.BatchRenamePlanner
import de.syss.MifareClassicTool.library.analysis.ImportAdmission
import de.syss.MifareClassicTool.library.analysis.NotesBatchMode
import de.syss.MifareClassicTool.library.analysis.RenameItem
import de.syss.MifareClassicTool.library.analysis.TagBatchMode
import de.syss.MifareClassicTool.library.data.FolderEntity
import de.syss.MifareClassicTool.library.data.TagEntity
import de.syss.MifareClassicTool.library.domain.CardSort
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.DateFilter
import de.syss.MifareClassicTool.library.domain.FolderFilter
import de.syss.MifareClassicTool.library.domain.LibraryFilter
import de.syss.MifareClassicTool.library.domain.SizeFilter
import de.syss.MifareClassicTool.library.domain.SnapshotFormat

internal fun formatByteCount(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun BatchRenameDialog(
    selectedNames: List<String>,
    reservedNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (pattern: String, startIndex: Int, padding: Int) -> Unit
) {
    var pattern by remember { mutableStateOf("{name}_{n}") }
    var startText by remember { mutableStateOf("1") }
    var paddingText by remember { mutableStateOf("2") }
    val start = startText.toIntOrNull()
    val padding = paddingText.toIntOrNull()
    val items = remember(selectedNames) { selectedNames.mapIndexed { i, name -> RenameItem("i$i", name) } }
    val plan = remember(items, pattern, start, padding, reservedNames) {
        if (start == null || padding == null) null
        else BatchRenamePlanner.plan(items, pattern, start, padding, reservedNames)
    }
    val invalidNumbers = start == null || start !in 1..999999 || padding == null || padding !in 1..8
    AlertDialog(
        onDismissRequest = { if (!invalidNumbers) onDismiss() else onDismiss() },
        title = { Text("批量重命名（${selectedNames.size} 项）") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("占位符：{name} 原名、{ext} 原扩展名、{n} 序号。文件扩展名由系统保护，不会被替换。", fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pattern, onValueChange = { pattern = it }, singleLine = true,
                    label = { Text("命名模板") }, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText, onValueChange = { startText = it.filter(Char::isDigit).take(6) },
                        singleLine = true, label = { Text("起始序号") }, modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = paddingText, onValueChange = { paddingText = it.filter(Char::isDigit).take(1) },
                        singleLine = true, label = { Text("位数（1–8）") }, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                when {
                    invalidNumbers -> Text("请输入有效的起始序号和位数。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    plan?.errors?.isNotEmpty() == true -> Text("模板问题：${plan.errors.first()}", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    plan == null || plan.updates.isEmpty() -> Text("没有可重命名的项目。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    else -> {
                        Text("预览（${plan.updates.size} 项）", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        plan.updates.take(5).forEach { (_, next) ->
                            Text("→ $next", fontSize = 12.sp, maxLines = 1)
                        }
                        if (plan.updates.size > 5) Text("… 以及另外 ${plan.updates.size - 5} 项", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text("重命名逐项提交；取消后已成功的项目保留。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !invalidNumbers && plan?.errors?.isEmpty() == true && plan?.updates?.isNotEmpty() == true,
                onClick = { if (start != null && padding != null) onConfirm(pattern, start, padding) }
            ) { Text("确认重命名") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun BatchTagsDialog(
    existingTags: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>, TagBatchMode) -> Unit
) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var newTagsText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(TagBatchMode.ADD) }
    val parsedNew = newTagsText.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val names = (selected + parsedNew).filter { it.isNotBlank() }.toSet()
    val tooLong = names.any { it.length > 40 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量管理标签") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SectionLabel("操作方式")
                ChipRow {
                    TagBatchMode.entries.forEach { m ->
                        val label = when (m) {
                            TagBatchMode.ADD -> "添加"
                            TagBatchMode.REMOVE -> "移除"
                            TagBatchMode.REPLACE -> "替换为所选"
                        }
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(label) })
                    }
                }
                Text(
                    when (mode) {
                        TagBatchMode.ADD -> "为选中资料添加所选标签，保留其原有标签。"
                        TagBatchMode.REMOVE -> "从选中资料移除所选标签，不影响其他标签。"
                        TagBatchMode.REPLACE -> "选中资料的标签集合将整体替换为下方所选；不选任何标签表示清空。"
                    }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (existingTags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SectionLabel("已有标签")
                    ChipRow {
                        existingTags.forEach { name ->
                            FilterChip(
                                selected = name in selected,
                                onClick = { selected = if (name in selected) selected - name else selected + name },
                                label = { Text(name) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newTagsText, onValueChange = { newTagsText = it.take(400) },
                    label = { Text("新标签（逗号或换行分隔）") }, modifier = Modifier.fillMaxWidth()
                )
                if (tooLong) Text("标签名称不能超过 40 个字符。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                if (mode == TagBatchMode.REPLACE && names.isEmpty()) {
                    Text("将清空所有选中资料的标签。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !tooLong && (names.isNotEmpty() || mode == TagBatchMode.REPLACE),
                onClick = { onConfirm(names, mode) }
            ) { Text(if (mode == TagBatchMode.REPLACE && names.isEmpty()) "确认清空标签" else "应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun BatchNotesDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, NotesBatchMode) -> Unit
) {
    var mode by remember { mutableStateOf(NotesBatchMode.APPEND) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量管理备注") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChipRow {
                    FilterChip(selected = mode == NotesBatchMode.APPEND, onClick = { mode = NotesBatchMode.APPEND }, label = { Text("追加") })
                    FilterChip(selected = mode == NotesBatchMode.REPLACE, onClick = { mode = NotesBatchMode.REPLACE }, label = { Text("整体替换") })
                    FilterChip(selected = mode == NotesBatchMode.CLEAR, onClick = { mode = NotesBatchMode.CLEAR }, label = { Text("清空备注") })
                }
                Spacer(Modifier.height(6.dp))
                if (mode != NotesBatchMode.CLEAR) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.take(2000) },
                        label = { Text(if (mode == NotesBatchMode.APPEND) "要追加的备注" else "新的备注内容") },
                        minLines = 3, modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text("将清空所有选中资料的备注，此操作不可自动撤销。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                Text("备注为纯文本，仅保存在本地。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = mode == NotesBatchMode.CLEAR || (mode == NotesBatchMode.APPEND && text.isNotBlank()) || (mode == NotesBatchMode.REPLACE && text.isNotBlank()),
                onClick = { onConfirm(text, mode) }
            ) { Text(if (mode == NotesBatchMode.CLEAR) "确认清空" else "应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ConfirmTrashDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun OperationDialog(operation: OperationUi, onCancel: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!operation.running) onDismiss() },
        title = { Text(operation.title) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (operation.running) {
                    LinearProgressIndicator(
                        progress = { if (operation.total > 0) operation.done.toFloat() / operation.total else 0f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("正在处理：${operation.done} / ${operation.total}")
                    Text("可随时取消；已提交的逐项事务会保留。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(operation.summary, fontWeight = FontWeight.SemiBold)
                    if (operation.failures.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("失败/跳过原因（${operation.failures.size}）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        operation.failures.take(100).forEach { Text("• $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        if (operation.failures.size > 100) Text("… 另有 ${operation.failures.size - 100} 条", fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (operation.running) TextButton(onClick = onCancel) { Text("取消任务", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = { if (operation.running) TextButton(onClick = onCancel) { Text("请求取消", color = MaterialTheme.colorScheme.error) } }
    )
}

@Composable
internal fun ImportReviewDialog(
    state: ImportReviewState,
    onDismiss: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: (Set<Int>) -> Unit
) {
    var selected by remember(state.entries) {
        mutableStateOf(state.entries.mapIndexedNotNull { i, e -> if (!state.loading && e.review.canSave) i else null }.toSet())
    }
    AlertDialog(
        onDismissRequest = { if (!state.loading && !state.saving) onDismiss() },
        title = {
            Text(
                when {
                    state.loading -> "正在校验导入文件"
                    state.saving -> "正在保存所选导入文件"
                    else -> "导入审阅（${state.entries.size} 个文件）"
                }
            )
        },
        text = {
            Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                if (state.loading || state.saving) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text(if (state.loading) "已读取并校验 ${state.done} / ${state.total}" else "按已勾选项目逐项保存；取消后已保存项保留")
                    Text(
                        if (state.loading) "仅读取本地文件进行格式、容量和 SHA-256 校验，尚未写入任何资料。"
                        else "正在复核文件摘要并保存；未完成项目不会写入，审阅列表保持不变。",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text("只有“可保存”的项目可勾选。疑似重复、格式无效或无法读取的文件不会被保存，也不会被删除。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("相同批次内的重复内容仅第一份可保存；请确认后才会写入。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    state.entries.forEachIndexed { index, entry ->
                        val r = entry.review
                        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = index in selected,
                                enabled = r.canSave,
                                onCheckedChange = { checked -> selected = if (checked) selected + index else selected - index }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(r.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                val verdict = when (r.admission) {
                                    ImportAdmission.READY -> "可保存"
                                    ImportAdmission.DUPLICATE -> "疑似重复 · 跳过"
                                    ImportAdmission.INVALID -> "格式校验未通过"
                                    ImportAdmission.UNREADABLE -> "无法读取"
                                    ImportAdmission.TOO_LARGE -> "超过容量上限"
                                }
                                Text(
                                    "$verdict · ${formatByteCount(r.sizeBytes)} · ${r.formatLabel}",
                                    fontSize = 11.sp,
                                    color = if (r.canSave) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Text(r.message, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                r.sha256?.let { Text("SHA-256 ${it.take(16)}…", fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (state.loading) {
                TextButton(onClick = onCancel) { Text("取消读取", color = MaterialTheme.colorScheme.error) }
            } else if (state.saving) {
                TextButton(onClick = onCancel) { Text("取消保存", color = MaterialTheme.colorScheme.error) }
            } else {
                TextButton(enabled = selected.isNotEmpty(), onClick = { onConfirm(selected) }) {
                    Text("确认保存所选（${selected.size}）")
                }
            }
        },
        dismissButton = { if (!state.loading && !state.saving) TextButton(onClick = onDismiss) { Text("暂不导入") } }
    )
}

@Composable
internal fun DuplicateDialog(
    state: DuplicateUiState,
    onToggle: (String) -> Unit,
    onClearSelection: () -> Unit,
    onMoveSelected: () -> Unit,
    onDismiss: () -> Unit,
    onCancelScan: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!state.scanning) onDismiss() },
        title = { Text(if (state.scanning) "正在检测重复内容" else "SHA-256 重复检测结果") },
        text = {
            Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                when {
                    state.scanning -> {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(8.dp))
                        Text("正在比较本地快照的 SHA-256 摘要（不读取网络）。")
                    }
                    state.error != null -> Text("检测失败：${state.error}", color = MaterialTheme.colorScheme.error)
                    state.groups.isEmpty() -> {
                        Text("未发现重复内容。", fontWeight = FontWeight.SemiBold)
                        Text("仅比较已保存快照的内容摘要；不同内容或尚未持久化的数据不会被推测为重复。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Text("发现 ${state.groups.size} 组相同内容，共 ${state.groups.sumOf { it.occurrences.size }} 个快照。请自行判断保留哪个副本。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("检测结果不预选任何文件，不会自动删除。仅当你勾选并再次确认后，所选副本所在资料才会移入回收站。", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(8.dp))
                        state.groups.forEachIndexed { groupIndex, group ->
                            Text("组 ${groupIndex + 1} · ${group.occurrences.size} 个副本", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("SHA-256 ${group.sha256.take(20)}…", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            group.occurrences.forEach { occurrence ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Checkbox(
                                        checked = occurrence.snapshotId in state.selectedSnapshotIds,
                                        onCheckedChange = { onToggle(occurrence.snapshotId) }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(state.cardNames[occurrence.cardId] ?: "资料 ${occurrence.cardId.take(8)}", fontSize = 13.sp)
                                        Text("快照 ${occurrence.snapshotId.take(8)} · 所属资料 ${occurrence.cardId.take(8)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.scanning -> TextButton(onClick = onCancelScan) { Text("取消检测", color = MaterialTheme.colorScheme.error) }
                state.groups.isNotEmpty() -> {
                    TextButton(enabled = state.selectedSnapshotIds.isNotEmpty(), onClick = onMoveSelected) {
                        Text("移入回收站（已选 ${state.selectedSnapshotIds.size}）", color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            when {
                state.scanning -> Unit
                state.groups.isNotEmpty() -> {
                    if (state.selectedSnapshotIds.isNotEmpty()) TextButton(onClick = onClearSelection) { Text("取消勾选") }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    )
}

@Composable
internal fun AdvancedFilterDialog(
    current: LibraryFilter,
    tags: List<TagEntity>,
    folders: List<FolderEntity>,
    onDismiss: () -> Unit,
    onApply: (LibraryFilter) -> Unit
) {
    var query by remember { mutableStateOf(current.query) }
    var tagNames by remember { mutableStateOf(current.tagIds) }
    var folder by remember { mutableStateOf(current.folder) }
    var cardType by remember { mutableStateOf(current.cardType) }
    var favoritesOnly by remember { mutableStateOf(current.favoritesOnly) }
    var tagMatchAll by remember { mutableStateOf(current.tagMatchAll) }
    var fileType by remember { mutableStateOf(current.fileType) }
    var sizeFilter by remember { mutableStateOf(current.sizeFilter) }
    var dateFilter by remember { mutableStateOf(current.dateFilter) }
    var sort by remember { mutableStateOf(current.sort) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("高级搜索与组合筛选") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("名称 / 备注 / 标签关键词") }, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                SectionLabel("标签（可多选）")
                if (tags.isEmpty()) Text("暂无标签", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChipRow {
                    tags.forEach { tag ->
                        FilterChip(
                            selected = tag.name in tagNames,
                            onClick = { tagNames = if (tag.name in tagNames) tagNames - tag.name else tagNames + tag.name },
                            label = { Text(tag.name) }
                        )
                    }
                }
                if (tagNames.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = tagMatchAll, onCheckedChange = { tagMatchAll = it })
                        Text("同时包含全部所选标签（AND）", fontSize = 12.sp)
                    }
                }
                SectionLabel("分组")
                ChipRow {
                    FilterChip(selected = folder == FolderFilter.All, onClick = { folder = FolderFilter.All }, label = { Text("全部") })
                    FilterChip(selected = folder == FolderFilter.Unfiled, onClick = { folder = FolderFilter.Unfiled }, label = { Text("未分组") })
                    folders.forEach { f ->
                        FilterChip(
                            selected = folder == FolderFilter.Only(f.id),
                            onClick = { folder = FolderFilter.Only(f.id) },
                            label = { Text(f.name) }
                        )
                    }
                }
                SectionLabel("卡型 / 文件类型")
                ChipRow {
                    FilterChip(selected = cardType == null, onClick = { cardType = null }, label = { Text("全部卡型") })
                    CardType.entries.filter { it != CardType.UNKNOWN }.forEach { t ->
                        FilterChip(selected = cardType == t, onClick = { cardType = t }, label = { Text(t.label) })
                    }
                }
                ChipRow {
                    FilterChip(selected = fileType == null, onClick = { fileType = null }, label = { Text("全部格式") })
                    SnapshotFormat.entries.forEach { f ->
                        val label = when (f) {
                            SnapshotFormat.DUMP_TEXT -> "MCT Dump 文本"
                            SnapshotFormat.DUMP_BINARY -> "MFD 二进制"
                            SnapshotFormat.UNKNOWN -> "未知"
                        }
                        FilterChip(selected = fileType == f, onClick = { fileType = f }, label = { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = favoritesOnly, onCheckedChange = { favoritesOnly = it })
                    Text("仅显示收藏", fontSize = 12.sp)
                }
                SectionLabel("容量（全部快照合计）")
                ChipRow {
                    SizeFilter.entries.forEach { s ->
                        FilterChip(selected = sizeFilter == s, onClick = { sizeFilter = s }, label = { Text(s.label) })
                    }
                }
                SectionLabel("修改时间")
                ChipRow {
                    DateFilter.entries.forEach { d ->
                        FilterChip(selected = dateFilter == d, onClick = { dateFilter = d }, label = { Text(d.label) })
                    }
                }
                SectionLabel("排序")
                ChipRow {
                    CardSort.entries.forEach { s ->
                        FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(current.copy(
                    query = query, tagIds = tagNames, folder = folder, cardType = cardType,
                    favoritesOnly = favoritesOnly, tagMatchAll = tagMatchAll, fileType = fileType,
                    sizeFilter = sizeFilter, dateFilter = dateFilter, sort = sort
                ))
            }) { Text("应用筛选") }
        },
        dismissButton = {
            TextButton(onClick = { onApply(current.cleared().copy(sort = sort)) }) { Text("重置条件") }
        }
    )
}
