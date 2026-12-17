package de.syss.MifareClassicTool.ui.main

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.ui.EditorActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页「专业编辑器」入口（P21）。
 *
 * 用 SAF 选择任意本地 Dump 文件，读取后交给 [EditorActivity]；
 * 整个过程只读本地文件，不触发任何 NFC 操作。
 */
@Composable
fun ProfessionalEditorEntry(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readLines().toTypedArray()
                    }
                }.getOrNull()
            }
            if (loaded == null || loaded.isEmpty()) {
                Toast.makeText(context, R.string.editor_open_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            val name = queryDisplayName(context, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                ?: "dump"
            context.startActivity(
                EditorActivity.intentForLines(context, loaded, name)
            )
        }
    }

    Row(modifier = modifier.fillMaxWidth()) {
        CoreActionCard(
            title = stringResource(R.string.p24_home_editor_title),
            subtitle = stringResource(R.string.p24_home_editor_desc),
            icon = painterResource(R.drawable.ic_dump_edit),
            enabled = true,
            modifier = Modifier.weight(1f),
            testTag = "btn_professional_editor",
            onClick = { launcher.launch(arrayOf("*/*")) },
            accentColor = MaterialTheme.colorScheme.primary
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()
