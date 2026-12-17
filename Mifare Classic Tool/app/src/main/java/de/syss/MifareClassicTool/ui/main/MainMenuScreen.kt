package de.syss.MifareClassicTool.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.MctSectionHeader
import de.syss.MifareClassicTool.ui.components.MctSettingGroup
import de.syss.MifareClassicTool.ui.components.MctSettingItem
import de.syss.MifareClassicTool.ui.components.MctTopAppBar

enum class NfcHardwareState {
    Ready,
    Disabled,
    EditorOnly,
    Unsupported
}

/** 首页「继续工作」条目的来源；最近草稿与最近资料卡片共用同一个聚合排序。 */
enum class HomeContinueKind { DRAFT, CARD }

data class HomeContinueItem(
    val kind: HomeContinueKind,
    val id: String,
    val title: String,
    val subtitle: String
)

private data class ToolItem(
    val titleRes: Int,
    val iconRes: Int?,
    val isEnabled: Boolean,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun MainMenuScreen(
    versionName: String,
    isEditorOnly: Boolean,
    nfcState: NfcHardwareState,
    onReadTagClick: () -> Unit,
    onWriteTagClick: () -> Unit,
    onOpenTagDumpEditorClick: () -> Unit,
    onOpenKeyEditorClick: () -> Unit,
    onHelpClick: () -> Unit,
    onPreferencesClick: () -> Unit,
    showAboutDialog: Boolean,
    onAboutClick: () -> Unit,
    onAboutDismiss: () -> Unit,
    onEnableNfcClick: () -> Unit,
    onTagInfoClick: () -> Unit,
    onCloneUidClick: () -> Unit,
    onDiffToolClick: () -> Unit,
    onAccessConditionToolClick: () -> Unit,
    onValueBlockToolClick: () -> Unit,
    onBccToolClick: () -> Unit,
    onDataConversionToolClick: () -> Unit,
    onUidLogToolClick: () -> Unit,
    onImportExportToolClick: () -> Unit,
    onHceDiagClick: () -> Unit,
    hceDiagAvailable: Boolean = true,
    onLibraryClick: () -> Unit = {},
    onBackupClick: () -> Unit = {},
    onMigrateClick: () -> Unit = {},
    onTrashClick: () -> Unit = {},
    onAnalysisCenterClick: () -> Unit = {},
    onOpenDiff2Click: () -> Unit = onDiffToolClick,
    onOpenDraftClick: (String) -> Unit = {},
    onOpenCardClick: (String) -> Unit = {},
    continueItems: List<HomeContinueItem> = emptyList()
) {
    var showToolsDialog by remember { mutableStateOf(false) }
    val aboutLabel = stringResource(R.string.dialog_about_mct_title)
    val nfcReady = nfcState == NfcHardwareState.Ready
    val statusText = stringResource(
        if (nfcReady) R.string.p24_home_status_online else R.string.p24_home_status_offline
    )
    val headingText = stringResource(R.string.p24_home_heading)

    Scaffold(
        topBar = {
            MctTopAppBar(
                title = "MCT Kotlin",
                actions = {
                    IconButton(
                        onClick = onPreferencesClick,
                        modifier = Modifier.testTag("btn_preferences")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.title_activity_preferences),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    IconButton(
                        onClick = onAboutClick,
                        modifier = Modifier
                            .testTag("btn_about")
                            .semantics { contentDescription = aboutLabel }
                    ) {
                        Text(
                            text = "ⓘ",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // 精简品牌头：状态一眼可见，同时把有限的首屏空间让给四条主工作流。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp)
                    .testTag("nfc_status_card")
                    .semantics { contentDescription = "$statusText, $headingText" }
            ) {
                Text(
                    text = stringResource(R.string.p24_home_eyebrow),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = headingText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(
                                    if (nfcReady) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                    CircleShape
                                )
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (nfcState == NfcHardwareState.Disabled && !isEditorOnly) {
                        TextButton(
                            onClick = onEnableNfcClick,
                            modifier = Modifier.testTag("btn_enable_nfc")
                        ) {
                            Text(stringResource(R.string.nfc_status_enable_button))
                        }
                    }
                }
            }

            // P24：可恢复草稿或最近资料存在时，才显示「继续工作」，避免空状态占位。
            if (continueItems.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ContinueWorkSection(
                    items = continueItems.take(2),
                    onOpenDraftClick = onOpenDraftClick,
                    onOpenCardClick = onOpenCardClick
                )
            }

            Spacer(Modifier.height(12.dp))
            MctSectionHeader(title = stringResource(R.string.p24_home_workbench))
            Text(
                text = stringResource(R.string.p24_home_workbench_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProfessionalEditorEntry(modifier = Modifier.weight(1f))
                CoreActionCard(
                    title = stringResource(R.string.p24_home_analysis_title),
                    subtitle = stringResource(R.string.p24_home_analysis_desc),
                    icon = painterResource(R.drawable.ic_uid_log),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_analysis_center",
                    onClick = onAnalysisCenterClick,
                    accentColor = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CoreActionCard(
                    title = stringResource(R.string.p24_home_library_title),
                    subtitle = stringResource(R.string.p24_home_library_desc),
                    icon = painterResource(R.drawable.ic_library),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_card_library",
                    onClick = onLibraryClick,
                    accentColor = MaterialTheme.colorScheme.secondary
                )
                CoreActionCard(
                    title = stringResource(R.string.p24_home_backup_title),
                    subtitle = stringResource(R.string.p24_home_backup_desc),
                    icon = painterResource(R.drawable.ic_import_export),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_encrypted_backup",
                    onClick = onBackupClick,
                    accentColor = MaterialTheme.colorScheme.tertiary
                )
            }

            Spacer(Modifier.height(14.dp))
            MctSectionHeader(title = stringResource(R.string.p24_home_nfc_actions))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CoreActionCard(
                    title = stringResource(R.string.action_read_tag),
                    subtitle = stringResource(R.string.home_action_read_tag_desc),
                    icon = painterResource(R.drawable.ic_nfc_scan),
                    enabled = !isEditorOnly && nfcReady,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_read_tag",
                    onClick = onReadTagClick,
                    accentColor = MaterialTheme.colorScheme.primary
                )
                CoreActionCard(
                    title = stringResource(R.string.action_write_tag),
                    subtitle = stringResource(R.string.home_action_write_tag_desc),
                    icon = painterResource(R.drawable.ic_nfc_write),
                    enabled = !isEditorOnly && nfcReady,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_write_tag",
                    onClick = onWriteTagClick,
                    accentColor = MaterialTheme.colorScheme.secondary
                )
            }

            Spacer(Modifier.height(14.dp))
            // 文件、Diff 2.0 与旧版编辑器聚合；其余低频工具保留在工具弹窗，旧入口不丢失。
            MctSettingGroup(
                title = stringResource(R.string.p24_home_files_and_compare),
                modifier = Modifier.testTag("group_file_management")
            ) {
                MctSettingItem(
                    title = stringResource(R.string.p24_home_diff_title),
                    description = stringResource(R.string.p24_home_diff_desc),
                    icon = painterResource(R.drawable.ic_data_conversion),
                    onClick = onOpenDiff2Click,
                    testTag = "btn_diff2"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = stringResource(R.string.p24_home_classic_dump_title),
                    description = stringResource(R.string.p24_home_classic_dump_desc),
                    icon = painterResource(R.drawable.ic_dump_edit),
                    onClick = onOpenTagDumpEditorClick,
                    testTag = "btn_edit_dump"
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = stringResource(R.string.action_edit_key_dump),
                    description = stringResource(R.string.p24_home_keys_desc),
                    icon = painterResource(R.drawable.ic_key_edit),
                    onClick = onOpenKeyEditorClick,
                    testTag = "btn_edit_keys"
                )
            }

            Spacer(Modifier.height(14.dp))
            MctSectionHeader(title = stringResource(R.string.p24_home_tools_help))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SecondaryActionCard(
                    title = stringResource(R.string.action_tools),
                    icon = painterResource(R.drawable.ic_toolbox),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_tools",
                    onClick = { showToolsDialog = true }
                )
                SecondaryActionCard(
                    title = stringResource(R.string.action_help),
                    icon = painterResource(R.drawable.ic_help_info),
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    testTag = "btn_help",
                    onClick = onHelpClick
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.p24_home_version, versionName),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_version_footer"),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showAboutDialog) {
        MctAboutDialog(onDismissRequest = onAboutDismiss)
    }

    if (showToolsDialog) {
        val toolsList = listOf(
            ToolItem(R.string.action_show_tag_info, R.drawable.ic_tag_info, !isEditorOnly, "tool_tag_info", onTagInfoClick),
            ToolItem(R.string.action_show_clone_uid, R.drawable.ic_clone_uid, !isEditorOnly, "tool_clone_uid", onCloneUidClick),
            ToolItem(R.string.action_show_diff_tool, R.drawable.ic_dump_edit, true, "tool_diff", onDiffToolClick),
            ToolItem(R.string.action_show_ac_tool, R.drawable.ic_access_condition, true, "tool_ac", onAccessConditionToolClick),
            ToolItem(R.string.action_show_vb_tool, R.drawable.ic_value_block, true, "tool_vb", onValueBlockToolClick),
            ToolItem(R.string.action_show_bcc_tool, R.drawable.ic_bcc_calc, true, "tool_bcc", onBccToolClick),
            ToolItem(R.string.action_show_data_conversion_tool, R.drawable.ic_data_conversion, true, "tool_data_conversion", onDataConversionToolClick),
            ToolItem(R.string.action_show_uid_log_tool, R.drawable.ic_uid_log, true, "tool_uid_log", onUidLogToolClick),
            ToolItem(R.string.action_show_import_export_tool, R.drawable.ic_import_export, true, "tool_import_export", onImportExportToolClick),
            ToolItem(R.string.title_activity_hce_diag, R.drawable.ic_nfc_scan, true, "tool_hce_diag", onHceDiagClick)
        ).let { base ->
            // Release 变体通过清单覆盖剔除 HCE 诊断探针，此时不展示入口，避免点进去崩溃。
            if (hceDiagAvailable) base else base.filterNot { it.testTag == "tool_hce_diag" }
        }

        AlertDialog(
            onDismissRequest = { showToolsDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.dialog_tools_menu_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(1),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(toolsList) { item ->
                        val itemTitle = stringResource(item.titleRes)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    enabled = item.isEnabled,
                                    role = Role.Button,
                                    onClickLabel = itemTitle
                                ) {
                                    showToolsDialog = false
                                    item.onClick()
                                }
                                .testTag(item.testTag)
                                .semantics { contentDescription = itemTitle },
                            shape = RoundedCornerShape(12.dp),
                            color = if (item.isEnabled) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (item.isEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.iconRes != null) {
                                        Image(
                                            painter = painterResource(item.iconRes),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                            colorFilter = ColorFilter.tint(
                                                if (item.isEnabled) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                            )
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(item.titleRes),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = if (item.isEnabled) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showToolsDialog = false },
                    modifier = Modifier.testTag("btn_close_tools")
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

@Composable
private fun ContinueWorkSection(
    items: List<HomeContinueItem>,
    onOpenDraftClick: (String) -> Unit,
    onOpenCardClick: (String) -> Unit
) {
    MctSectionHeader(
        title = stringResource(R.string.p24_home_continue),
        modifier = Modifier.testTag("home_continue_section")
    )
    Text(
        text = stringResource(R.string.p24_home_continue_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
    Spacer(Modifier.height(8.dp))
    MctSettingGroup {
        items.forEachIndexed { index, item ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
            }
            val isDraft = item.kind == HomeContinueKind.DRAFT
            MctSettingItem(
                title = item.title,
                description = item.subtitle,
                icon = painterResource(if (isDraft) R.drawable.ic_dump_edit else R.drawable.ic_library),
                valueText = stringResource(
                    if (isDraft) R.string.p24_home_continue_draft else R.string.p24_home_continue_card
                ),
                onClick = {
                    if (isDraft) onOpenDraftClick(item.id) else onOpenCardClick(item.id)
                },
                testTag = "home_continue_${if (isDraft) "draft" else "card"}_${item.id}"
            )
        }
    }
}

/**
 * Centered vertical 2-column card for primary workbench/NFC operations.
 * 保持 104dp 最小高度和两行副标题，避免小屏上的横向挤压或省略关键信息。
 */
@Composable
internal fun CoreActionCard(
    title: String,
    subtitle: String,
    icon: Painter,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    testTag: String = "",
    accentColor: Color? = null,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 104.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = title,
                onClick = onClick
            )
            .testTag(testTag)
            .semantics { contentDescription = "$title, $subtitle" },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (enabled && accentColor != null) accentColor.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (enabled && accentColor != null) accentColor.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    colorFilter = ColorFilter.tint(
                        if (enabled && accentColor != null) accentColor
                        else if (enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                ),
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                ),
                color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SecondaryActionCard(
    title: String,
    icon: Painter,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    testTag: String = "",
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 58.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = title,
                onClick = onClick
            )
            .testTag(testTag)
            .semantics { contentDescription = title },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(
                        if (enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                    )
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp
                ),
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
