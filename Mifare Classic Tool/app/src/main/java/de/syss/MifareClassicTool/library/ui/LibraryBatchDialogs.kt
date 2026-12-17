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
import de.syss.MifareClassicTool.R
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
        title = { Text(tr(R.string.p22_rename_title, selectedNames.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr(R.string.p22_rename_placeholders), fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pattern, onValueChange = { pattern = it }, singleLine = true,
                    label = { Text(tr(R.string.p22_rename_pattern)) }, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText, onValueChange = { startText = it.filter(Char::isDigit).take(6) },
                        singleLine = true, label = { Text(tr(R.string.p22_rename_start)) }, modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = paddingText, onValueChange = { paddingText = it.filter(Char::isDigit).take(1) },
                        singleLine = true, label = { Text(tr(R.string.p22_rename_padding)) }, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                when {
                    invalidNumbers -> Text(tr(R.string.p22_rename_invalid_numbers), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    plan?.errors?.isNotEmpty() == true -> Text(tr(R.string.p22_rename_template_error, plan.errors.first()), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    plan == null || plan.updates.isEmpty() -> Text(tr(R.string.p22_rename_none), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    else -> {
                        Text(tr(R.string.p22_rename_preview, plan.updates.size), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        plan.updates.take(5).forEach { (_, next) ->
                            Text("→ $next", fontSize = 12.sp, maxLines = 1)
                        }
                        if (plan.updates.size > 5) Text(tr(R.string.p22_rename_more, plan.updates.size - 5), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(tr(R.string.p22_rename_commit_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !invalidNumbers && plan?.errors?.isEmpty() == true && plan?.updates?.isNotEmpty() == true,
                onClick = { if (start != null && padding != null) onConfirm(pattern, start, padding) }
            ) { Text(tr(R.string.p22_rename_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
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
        title = { Text(tr(R.string.p22_tags_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SectionLabel(tr(R.string.p22_tags_mode))
                ChipRow {
                    TagBatchMode.entries.forEach { m ->
                        val label = when (m) {
                            TagBatchMode.ADD -> tr(R.string.p22_tags_add)
                            TagBatchMode.REMOVE -> tr(R.string.p22_tags_remove)
                            TagBatchMode.REPLACE -> tr(R.string.p22_tags_replace)
                        }
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(label) })
                    }
                }
                Text(
                    when (mode) {
                        TagBatchMode.ADD -> tr(R.string.p22_tags_add_desc)
                        TagBatchMode.REMOVE -> tr(R.string.p22_tags_remove_desc)
                        TagBatchMode.REPLACE -> tr(R.string.p22_tags_replace_desc)
                    }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (existingTags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SectionLabel(tr(R.string.p22_tags_existing))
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
                    label = { Text(tr(R.string.p22_tags_new)) }, modifier = Modifier.fillMaxWidth()
                )
                if (tooLong) Text(tr(R.string.p22_tags_too_long), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                if (mode == TagBatchMode.REPLACE && names.isEmpty()) {
                    Text(tr(R.string.p22_tags_clear_warning), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !tooLong && (names.isNotEmpty() || mode == TagBatchMode.REPLACE),
                onClick = { onConfirm(names, mode) }
            ) { Text(if (mode == TagBatchMode.REPLACE && names.isEmpty()) tr(R.string.p22_tags_confirm_clear) else tr(R.string.p22_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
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
        title = { Text(tr(R.string.p22_notes_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChipRow {
                    FilterChip(selected = mode == NotesBatchMode.APPEND, onClick = { mode = NotesBatchMode.APPEND }, label = { Text(tr(R.string.p22_notes_append)) })
                    FilterChip(selected = mode == NotesBatchMode.REPLACE, onClick = { mode = NotesBatchMode.REPLACE }, label = { Text(tr(R.string.p22_notes_replace)) })
                    FilterChip(selected = mode == NotesBatchMode.CLEAR, onClick = { mode = NotesBatchMode.CLEAR }, label = { Text(tr(R.string.p22_notes_clear)) })
                }
                Spacer(Modifier.height(6.dp))
                if (mode != NotesBatchMode.CLEAR) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.take(2000) },
                        label = { Text(if (mode == NotesBatchMode.APPEND) tr(R.string.p22_notes_append_label) else tr(R.string.p22_notes_replace_label)) },
                        minLines = 3, modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(tr(R.string.p22_notes_clear_warning), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                Text(tr(R.string.p22_notes_local_only), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = mode == NotesBatchMode.CLEAR || (mode == NotesBatchMode.APPEND && text.isNotBlank()) || (mode == NotesBatchMode.REPLACE && text.isNotBlank()),
                onClick = { onConfirm(text, mode) }
            ) { Text(if (mode == NotesBatchMode.CLEAR) tr(R.string.p22_confirm_clear) else tr(R.string.p22_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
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
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.p22_cancel)) } }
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
                    Text(tr(R.string.p22_processing, operation.done, operation.total))
                    Text(tr(R.string.p22_cancel_preserve), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(operation.summary, fontWeight = FontWeight.SemiBold)
                    if (operation.failures.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(tr(R.string.p22_failure_reasons, operation.failures.size), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        operation.failures.take(100).forEach { Text("• $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        if (operation.failures.size > 100) Text(tr(R.string.p22_more_failures, operation.failures.size - 100), fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (operation.running) TextButton(onClick = onCancel) { Text(tr(R.string.p22_cancel_task), color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = onDismiss) { Text(tr(R.string.p22_close)) }
        },
        dismissButton = { if (operation.running) TextButton(onClick = onCancel) { Text(tr(R.string.p22_request_cancel), color = MaterialTheme.colorScheme.error) } }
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
                    state.loading -> tr(R.string.p22_import_validating)
                    state.saving -> tr(R.string.p22_import_saving_title)
                    else -> tr(R.string.p22_import_review_title, state.entries.size)
                }
            )
        },
        text = {
            Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                if (state.loading || state.saving) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text(if (state.loading) tr(R.string.p22_import_reading, state.done, state.total) else tr(R.string.p22_import_saving_progress))
                    Text(
                        if (state.loading) tr(R.string.p22_import_reading_note)
                        else tr(R.string.p22_import_saving_note),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(tr(R.string.p22_import_ready_note), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tr(R.string.p22_import_duplicates_note), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                    ImportAdmission.READY -> tr(R.string.p22_import_ready)
                                    ImportAdmission.DUPLICATE -> tr(R.string.p22_import_duplicate_skip)
                                    ImportAdmission.INVALID -> tr(R.string.p22_import_invalid)
                                    ImportAdmission.UNREADABLE -> tr(R.string.p22_import_unreadable)
                                    ImportAdmission.TOO_LARGE -> tr(R.string.p22_import_too_large)
                                }
                                Text(
                                    tr(R.string.p22_import_verdict_line, verdict, formatByteCount(r.sizeBytes), r.formatLabel),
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
                TextButton(onClick = onCancel) { Text(tr(R.string.p22_import_cancel_read), color = MaterialTheme.colorScheme.error) }
            } else if (state.saving) {
                TextButton(onClick = onCancel) { Text(tr(R.string.p22_import_cancel_save), color = MaterialTheme.colorScheme.error) }
            } else {
                TextButton(enabled = selected.isNotEmpty(), onClick = { onConfirm(selected) }) {
                    Text(tr(R.string.p22_import_confirm_selected, selected.size))
                }
            }
        },
        dismissButton = { if (!state.loading && !state.saving) TextButton(onClick = onDismiss) { Text(tr(R.string.p22_import_not_now)) } }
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
        title = { Text(if (state.scanning) tr(R.string.p22_dup_scanning_title) else tr(R.string.p22_dup_result_title)) },
        text = {
            Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                when {
                    state.scanning -> {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(8.dp))
                        Text(tr(R.string.p22_dup_scanning_note))
                    }
                    state.error != null -> Text(tr(R.string.p22_dup_failed, state.error), color = MaterialTheme.colorScheme.error)
                    state.groups.isEmpty() -> {
                        Text(tr(R.string.p22_dup_none), fontWeight = FontWeight.SemiBold)
                        Text(tr(R.string.p22_dup_none_note), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Text(tr(R.string.p22_dup_found, state.groups.size, state.groups.sumOf { it.occurrences.size }), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(tr(R.string.p22_dup_warning), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(8.dp))
                        state.groups.forEachIndexed { groupIndex, group ->
                            Text(tr(R.string.p22_dup_group_title, groupIndex + 1, group.occurrences.size), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("SHA-256 ${group.sha256.take(20)}…", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            group.occurrences.forEach { occurrence ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Checkbox(
                                        checked = occurrence.snapshotId in state.selectedSnapshotIds,
                                        onCheckedChange = { onToggle(occurrence.snapshotId) }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(state.cardNames[occurrence.cardId] ?: tr(R.string.p22_dup_card, occurrence.cardId.take(8)), fontSize = 13.sp)
                                        Text(tr(R.string.p22_dup_meta, occurrence.snapshotId.take(8), occurrence.cardId.take(8)), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                state.scanning -> TextButton(onClick = onCancelScan) { Text(tr(R.string.p22_dup_cancel_scan), color = MaterialTheme.colorScheme.error) }
                state.groups.isNotEmpty() -> {
                    TextButton(enabled = state.selectedSnapshotIds.isNotEmpty(), onClick = onMoveSelected) {
                        Text(tr(R.string.p22_dup_move_selected, state.selectedSnapshotIds.size), color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> TextButton(onClick = onDismiss) { Text(tr(R.string.p22_close)) }
            }
        },
        dismissButton = {
            when {
                state.scanning -> Unit
                state.groups.isNotEmpty() -> {
                    if (state.selectedSnapshotIds.isNotEmpty()) TextButton(onClick = onClearSelection) { Text(tr(R.string.p22_dup_clear_selection)) }
                    TextButton(onClick = onDismiss) { Text(tr(R.string.p22_close)) }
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
        title = { Text(tr(R.string.p22_adv_title)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text(tr(R.string.p22_adv_query)) }, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                SectionLabel(tr(R.string.p22_adv_tags))
                if (tags.isEmpty()) Text(tr(R.string.p22_adv_no_tags), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text(tr(R.string.p22_adv_match_all), fontSize = 12.sp)
                    }
                }
                SectionLabel(tr(R.string.p22_adv_group))
                ChipRow {
                    FilterChip(selected = folder == FolderFilter.All, onClick = { folder = FolderFilter.All }, label = { Text(tr(R.string.p22_adv_all)) })
                    FilterChip(selected = folder == FolderFilter.Unfiled, onClick = { folder = FolderFilter.Unfiled }, label = { Text(tr(R.string.p22_adv_unfiled)) })
                    folders.forEach { f ->
                        FilterChip(
                            selected = folder == FolderFilter.Only(f.id),
                            onClick = { folder = FolderFilter.Only(f.id) },
                            label = { Text(f.name) }
                        )
                    }
                }
                SectionLabel(tr(R.string.p22_adv_card_file_type))
                ChipRow {
                    FilterChip(selected = cardType == null, onClick = { cardType = null }, label = { Text(tr(R.string.p22_adv_all_card_types)) })
                    CardType.entries.filter { it != CardType.UNKNOWN }.forEach { t ->
                        FilterChip(selected = cardType == t, onClick = { cardType = t }, label = { Text(t.label) })
                    }
                }
                ChipRow {
                    FilterChip(selected = fileType == null, onClick = { fileType = null }, label = { Text(tr(R.string.p22_adv_all_formats)) })
                    SnapshotFormat.entries.forEach { f ->
                        val label = when (f) {
                            SnapshotFormat.DUMP_TEXT -> tr(R.string.p22_format_dump_text)
                            SnapshotFormat.DUMP_BINARY -> tr(R.string.p22_format_dump_binary)
                            SnapshotFormat.UNKNOWN -> tr(R.string.p22_unknown)
                        }
                        FilterChip(selected = fileType == f, onClick = { fileType = f }, label = { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = favoritesOnly, onCheckedChange = { favoritesOnly = it })
                    Text(tr(R.string.p22_adv_favorites_only), fontSize = 12.sp)
                }
                SectionLabel(tr(R.string.p22_adv_capacity))
                ChipRow {
                    SizeFilter.entries.forEach { s ->
                        FilterChip(selected = sizeFilter == s, onClick = { sizeFilter = s }, label = { Text(sizeFilterLabel(s)) })
                    }
                }
                SectionLabel(tr(R.string.p22_adv_modified))
                ChipRow {
                    DateFilter.entries.forEach { d ->
                        FilterChip(selected = dateFilter == d, onClick = { dateFilter = d }, label = { Text(dateFilterLabel(d)) })
                    }
                }
                SectionLabel(tr(R.string.p22_adv_sort))
                ChipRow {
                    CardSort.entries.forEach { s ->
                        FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(cardSortLabel(s)) })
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
            }) { Text(tr(R.string.p22_adv_apply)) }
        },
        dismissButton = {
            TextButton(onClick = { onApply(current.cleared().copy(sort = sort)) }) { Text(tr(R.string.p22_adv_reset)) }
        }
    )
}
