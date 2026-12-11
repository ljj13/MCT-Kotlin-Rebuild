package de.syss.MifareClassicTool.ui.dumpeditor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.MctSaveConflictDialog
import de.syss.MifareClassicTool.ui.components.MctTopAppBar
import de.syss.MifareClassicTool.ui.components.SaveConflictAction
import de.syss.MifareClassicTool.ui.components.SaveConflictRequest

/** 图例项：颜色 + 文案。 */
data class DumpLegendEntry(val color: Color, val label: String)

/**
 * 单个扇区在编辑器中的状态。
 *
 * @property number 扇区号（用于 "+Sector: N" 与 "Sector: N" 展示）
 * @property blocks 该扇区的块十六进制行（4 行或 16 行）
 * @property errorText 非空表示死扇区/无密钥，只读展示红色提示
 */
data class DumpSectorState(
    val number: String,
    val blocks: List<String>,
    val errorText: String? = null,
    /** 原始 "*…" 行（读失败的扇区），保存时原样写回，避免丢失扇区数据。 */
    val rawErrorLine: String? = null
) {
    val editable: Boolean get() = errorText == null && blocks.isNotEmpty()
}

/** 保存文件对话框状态（文件名 + 标题/提示文案由 Activity 决定）。 */
data class SaveDumpDialogState(
    val titleRes: Int,
    val messageRes: Int,
    val fileName: String,
    val isDump: Boolean
)

/** 编辑器菜单动作。 */
enum class DumpEditorAction {
    SAVE,
    SAVE_KEYS,
    ASCII,
    ACCESS_CONDITIONS,
    VALUE_BLOCKS_AS_INT,
    DECODE_MANUF_DATE,
    M1_DIAGNOSTICS,
    DIFF,
    WRITE,
    VALUE_BLOCK_TOOL,
    ACCESS_CONDITION_TOOL,
    BCC_TOOL,
    SHARE,
    COPY_ALL_SECTORS,
    EXPORT
}

/** 退出确认对话框动作。 */
enum class DumpEditorQuitAction {
    SAVE,
    CANCEL,
    DONT_SAVE
}

/**
 * DumpEditor 页面状态。
 */
data class DumpEditorUiState(
    val title: String = "",
    val sectors: List<DumpSectorState> = emptyList(),
    val legend: List<DumpLegendEntry> = emptyList(),
    val accentColor: Color = Color(0xFF1976D2),
    val errorColor: Color = Color(0xFFD32F2F),
    val hasChanges: Boolean = false,
    val writeDumpEnabled: Boolean = true,
    val saveDialog: SaveDumpDialogState? = null,
    val saveConflict: SaveConflictRequest? = null,
    val showQuitDialog: Boolean = false,
    val infoMessage: String? = null
)

/**
 * Dump 十六进制编辑器（Material 3）。
 *
 * 布局与原 XML 版本一致：顶部标题栏（溢出菜单）、中部扇区网格（每扇区一个多行十六进制输入框，
 * 按 KeyA/AC/KeyB/UID/ValueBlock 着色）、底部图例说明。
 */
@Composable
fun DumpEditorScreen(
    state: DumpEditorUiState,
    onSectorTextChanged: (sectorIndex: Int, text: String) -> Unit,
    onAction: (DumpEditorAction) -> Unit,
    onUpdateColors: () -> Unit,
    onSaveDialogConfirm: (String) -> Unit,
    onSaveDialogCancel: () -> Unit,
    onSaveConflictAction: (SaveConflictAction) -> Unit,
    onQuitAction: (DumpEditorQuitAction) -> Unit,
    onInfoDismiss: () -> Unit,
    onBackClick: () -> Unit
) {
    BackHandler { onBackClick() }
    Scaffold(
        topBar = {
            MctTopAppBar(
                title = state.title,
                onBackClick = onBackClick,
                actions = {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { expanded = true },
                            modifier = Modifier.testTag("btn_dump_more")
                        ) {
                            Text(
                                text = "⋮",
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                            modifier = Modifier.testTag("menu_dump_editor")
                        ) {
                            DumpMenuItems(
                                writeDumpEnabled = state.writeDumpEnabled,
                                onDismiss = { expanded = false },
                                onAction = onAction
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 5.dp)
                    .testTag("dump_editor_grid")
            ) {
                if (state.sectors.isEmpty()) {
                    Text(
                        text = "—",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    )
                }
                state.sectors.forEachIndexed { index, sector ->
                    SectorHeader(sector.number, state.accentColor)
                    if (sector.editable) {
                        SectorTextField(
                            sector = sector,
                            sectorIndex = index,
                            state = state,
                            onTextChanged = onSectorTextChanged
                        )
                    } else if (sector.errorText != null) {
                        Text(
                            text = "   " + sector.errorText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            color = state.errorColor,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            CaptionFooter(
                legend = state.legend,
                accentColor = state.accentColor,
                onUpdateColors = onUpdateColors
            )
        }
    }

    // 保存文件名对话框
    state.saveDialog?.let { dialog ->
        SaveFileDialog(
            dialog = dialog,
            onConfirm = onSaveDialogConfirm,
            onCancel = onSaveDialogCancel
        )
    }

    // 保存冲突
    state.saveConflict?.let { request ->
        MctSaveConflictDialog(
            request = request,
            onAction = onSaveConflictAction
        )
    }

    // 退出确认
    if (state.showQuitDialog) {
        AlertDialog(
            onDismissRequest = { onQuitAction(DumpEditorQuitAction.CANCEL) },
            modifier = Modifier.testTag("dialog_quit_confirm"),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.dialog_save_before_quitting_title)) },
            text = { Text(stringResource(R.string.dialog_save_before_quitting)) },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = { onQuitAction(DumpEditorQuitAction.DONT_SAVE) },
                        modifier = Modifier.testTag("btn_quit_dont_save")
                    ) {
                        Text(stringResource(R.string.action_dont_save))
                    }
                    TextButton(
                        onClick = { onQuitAction(DumpEditorQuitAction.CANCEL) },
                        modifier = Modifier.testTag("btn_quit_cancel")
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(
                        onClick = { onQuitAction(DumpEditorQuitAction.SAVE) },
                        modifier = Modifier.testTag("btn_quit_save")
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        )
    }

    // 信息提示（生产日期等）
    state.infoMessage?.let { message ->
        AlertDialog(
            onDismissRequest = onInfoDismiss,
            modifier = Modifier.testTag("dialog_dump_info"),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.dialog_date_of_manuf_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = onInfoDismiss,
                    modifier = Modifier.testTag("btn_info_ok")
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }
}

@Composable
private fun DumpMenuItems(
    writeDumpEnabled: Boolean,
    onDismiss: () -> Unit,
    onAction: (DumpEditorAction) -> Unit
) {
    DumpMenuItem(R.string.action_save, "save", onDismiss, onAction, DumpEditorAction.SAVE)
    DumpMenuItem(R.string.action_save_keys, "save_keys", onDismiss, onAction, DumpEditorAction.SAVE_KEYS)
    DumpMenuItem(R.string.action_export_dump, "export", onDismiss, onAction, DumpEditorAction.EXPORT)
    DumpMenuItem(R.string.action_share, "share", onDismiss, onAction, DumpEditorAction.SHARE)
    DumpMenuItem(R.string.action_copy_all_sectors, "copy_all", onDismiss, onAction, DumpEditorAction.COPY_ALL_SECTORS)
    DumpMenuItem(R.string.action_data_as_ascii, "ascii", onDismiss, onAction, DumpEditorAction.ASCII)
    DumpMenuItem(R.string.action_decode_ac, "access_conditions", onDismiss, onAction, DumpEditorAction.ACCESS_CONDITIONS)
    DumpMenuItem(R.string.action_show_value_blocks_as_int, "value_blocks_int", onDismiss, onAction, DumpEditorAction.VALUE_BLOCKS_AS_INT)
    DumpMenuItem(R.string.action_decode_manuf_date, "manuf_date", onDismiss, onAction, DumpEditorAction.DECODE_MANUF_DATE)
    DumpMenuItem(R.string.action_m1_diagnostics, "m1_diagnostics", onDismiss, onAction, DumpEditorAction.M1_DIAGNOSTICS)
    DumpMenuItem(R.string.action_compare_dump, "diff", onDismiss, onAction, DumpEditorAction.DIFF)
    DumpMenuItem(
        R.string.action_write_dump, "write_dump", onDismiss, onAction,
        DumpEditorAction.WRITE, enabled = writeDumpEnabled
    )
    DumpMenuItem(R.string.action_show_vb_tool, "vb_tool", onDismiss, onAction, DumpEditorAction.VALUE_BLOCK_TOOL)
    DumpMenuItem(R.string.action_show_ac_tool, "ac_tool", onDismiss, onAction, DumpEditorAction.ACCESS_CONDITION_TOOL)
    DumpMenuItem(R.string.action_show_bcc_tool, "bcc_tool", onDismiss, onAction, DumpEditorAction.BCC_TOOL)
}

@Composable
private fun DumpMenuItem(
    titleRes: Int,
    tag: String,
    onDismiss: () -> Unit,
    onAction: (DumpEditorAction) -> Unit,
    action: DumpEditorAction,
    enabled: Boolean = true
) {
    DropdownMenuItem(
        text = { Text(stringResource(titleRes)) },
        enabled = enabled,
        onClick = {
            onDismiss()
            onAction(action)
        },
        modifier = Modifier.testTag("menu_dump_$tag")
    )
}

@Composable
private fun SectorHeader(number: String, accentColor: Color) {
    Text(
        text = stringResource(R.string.text_sector) + ": " + number,
        color = accentColor,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun SectorTextField(
    sector: DumpSectorState,
    sectorIndex: Int,
    state: DumpEditorUiState,
    onTextChanged: (sectorIndex: Int, text: String) -> Unit
) {
    val text = sector.blocks.joinToString("\n")
    BasicTextField(
        value = text,
        onValueChange = { raw -> onTextChanged(sectorIndex, raw) },
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface
        ),
        visualTransformation = SectorVisualTransformation(
            sectorNumber = sector.number,
            blockCount = sector.blocks.size.coerceAtLeast(1),
            keyA = state.legend.getOrNull(2)?.color ?: Color.Unspecified,
            keyB = state.legend.getOrNull(3)?.color ?: Color.Unspecified,
            ac = state.legend.getOrNull(4)?.color ?: Color.Unspecified,
            uid = state.legend.getOrNull(0)?.color ?: Color.Unspecified,
            valueBlock = state.legend.getOrNull(1)?.color ?: Color.Unspecified
        ),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii,
            autoCorrectEnabled = false
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .testTag("dump_sector_field_$sectorIndex")
    )
}

/**
 * 扇区内容着色：与旧版 colorDataBlock/colorSectorTrailer 规则一致
 * （Sector 0 首块 = UID；最后一块 = KeyA/AC/User/KeyB；其余按 ValueBlock 判定）。
 */
private class SectorVisualTransformation(
    private val sectorNumber: String,
    private val blockCount: Int,
    private val keyA: Color,
    private val keyB: Color,
    private val ac: Color,
    private val uid: Color,
    private val valueBlock: Color
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val builder = AnnotatedString.Builder()
        val lines = text.text.split("\n")
        lines.forEachIndexed { index, line ->
            if (index > 0) builder.append("\n")
            val styled = when {
                index == blockCount - 1 && line.length == 32 -> trailer(line)
                sectorNumber == "0" && index == 0 && line.isNotEmpty() -> annotate(line, uid)
                Common.isValueBlock(line) -> annotate(line, valueBlock)
                else -> null
            }
            if (styled == null) builder.append(line) else builder.append(styled)
        }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }

    private fun annotate(text: String, color: Color): AnnotatedString =
        buildAnnotatedString {
            pushStyle(SpanStyle(color = color))
            append(text)
            pop()
        }

    private fun trailer(text: String): AnnotatedString = buildAnnotatedString {
        pushStyle(SpanStyle(color = keyA))
        append(text.substring(0, 12))
        pop()
        pushStyle(SpanStyle(color = ac))
        append(text.substring(12, 18))
        pop()
        append(text.substring(18, 20))
        pushStyle(SpanStyle(color = keyB))
        append(text.substring(20))
        pop()
    }
}

@Composable
private fun CaptionFooter(
    legend: List<DumpLegendEntry>,
    accentColor: Color,
    onUpdateColors: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.text_caption_title) + ": (",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.text_update_colors),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor,
                    modifier = Modifier
                        .clickable { onUpdateColors() }
                        .testTag("btn_update_colors")
                )
                Text(
                    text = ")",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                legend.forEachIndexed { index, entry ->
                    if (index > 0) {
                        Text(
                            text = " | ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = entry.color
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveFileDialog(
    dialog: SaveDumpDialogState,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    var fileName by remember(dialog.fileName) { mutableStateOf(dialog.fileName) }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("dialog_save_dump"),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(dialog.titleRes)) },
        text = {
            Column {
                Text(stringResource(dialog.messageRes))
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.text_file_name)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_dump_file_name")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(fileName) },
                modifier = Modifier.testTag("btn_dump_save_confirm")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("btn_dump_save_cancel")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
