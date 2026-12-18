package de.syss.MifareClassicTool.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.theme.MctShapes
import de.syss.MifareClassicTool.ui.theme.MctSizes
import java.io.File

/** 目标文件已存在时，用户可选择的保存策略。 */
enum class SaveConflictAction {
    REPLACE,
    APPEND,
    CANCEL
}

/**
 * 保存冲突请求。
 *
 * 目标文件已存在时由 Activity 置入状态，Screen 据此弹出与全局一致的 Material 3 冲突对话框，
 * 取代原先通过 [android.app.AlertDialog] 构建的 M2 风格弹窗。
 *
 * @property file 目标文件
 * @property lines 待写入内容
 * @property isDump true 表示 Dump 文件，false 表示密钥文件（影响追加时的注释格式）
 * @property messageRes 冲突提示文案（dialog_save_conflict_dump / dialog_save_conflict_keyfile）
 */
class SaveConflictRequest(
    val file: File,
    val lines: Array<String>,
    val isDump: Boolean,
    val messageRes: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SaveConflictRequest) return false
        return file == other.file &&
            isDump == other.isDump &&
            messageRes == other.messageRes &&
            lines.contentEquals(other.lines)
    }

    override fun hashCode(): Int {
        var result = file.hashCode()
        result = 31 * result + lines.contentHashCode()
        result = 31 * result + isDump.hashCode()
        result = 31 * result + messageRes
        return result
    }
}

/**
 * 保存冲突对话框（Material 3）：替换 / 追加 / 取消。
 */
@Composable
fun MctSaveConflictDialog(
    request: SaveConflictRequest,
    onAction: (SaveConflictAction) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onAction(SaveConflictAction.CANCEL) },
        modifier = Modifier.testTag("dialog_save_conflict"),
        shape = MctShapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.dialog_save_conflict_title),
                modifier = Modifier.semantics { heading() },
                fontWeight = FontWeight.Bold
            )
        },
        text = { Text(stringResource(request.messageRes)) },
        confirmButton = {
            Row {
                TextButton(
                    onClick = { onAction(SaveConflictAction.CANCEL) },
                    modifier = Modifier
                        .testTag("btn_save_conflict_cancel")
                        .heightIn(min = MctSizes.TouchTargetMin)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(
                    onClick = { onAction(SaveConflictAction.APPEND) },
                    modifier = Modifier
                        .testTag("btn_save_conflict_append")
                        .heightIn(min = MctSizes.TouchTargetMin)
                ) {
                    Text(stringResource(R.string.action_append))
                }
                TextButton(
                    onClick = { onAction(SaveConflictAction.REPLACE) },
                    modifier = Modifier
                        .testTag("btn_save_conflict_replace")
                        .heightIn(min = MctSizes.TouchTargetMin)
                ) {
                    Text(stringResource(R.string.action_replace))
                }
            }
        }
    )
}
