package de.syss.MifareClassicTool.library.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.library.backup.BackupScope
import de.syss.MifareClassicTool.library.backup.RestoreStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BackupActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                val vm: BackupViewModel = viewModel()
                BackupRoute(vm, onBack = { finish() })
            }
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, BackupActivity::class.java))
        }
    }
}

private fun copyUriToCache(context: Context, uri: Uri, name: String): File? = runCatching {
    val target = File(context.cacheDir, "import-$name")
    context.contentResolver.openInputStream(uri)?.use { input ->
        target.outputStream().use { output -> input.copyTo(output) }
    } ?: return null
    target
}.getOrNull()

private fun copyFileToUri(context: Context, file: File, uri: Uri): Boolean = runCatching {
    context.contentResolver.openOutputStream(uri)?.use { output ->
        file.inputStream().use { input -> input.copyTo(output) }
    } != null
}.getOrDefault(false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupRoute(vm: BackupViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var mode by remember { mutableStateOf(0) } // 0 = 创建, 1 = 恢复
    var includeTrash by remember { mutableStateOf(false) }
    var passwordDialog by remember { mutableStateOf(false) }
    var restorePasswordDialog by remember { mutableStateOf(false) }
    var pendingCreateUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreFile by remember { mutableStateOf<File?>(null) }
    var selectedStrategy by remember { mutableStateOf(RestoreStrategy.KEEP_BOTH) }
    val scope = rememberCoroutineScope()

    val nowStamp = remember { SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date()) }
    val suggestedName = "mct-backup-$nowStamp.mctbackup"

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            pendingCreateUri = uri
            passwordDialog = true
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // 读取 SAF 文件可能很大，必须在后台线程完成，否则主线程会卡住甚至有 ANR 风险。
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    copyUriToCache(context, uri, "restore.mctbackup")
                }
                if (file == null) {
                    vm.showLocalError("无法读取所选备份文件")
                } else {
                    pendingRestoreFile = file
                    restorePasswordDialog = true
                }
            }
        }
    }

    LaunchedEffect(state.lastBackupPath) {
        val path = state.lastBackupPath ?: return@LaunchedEffect
        val uri = pendingCreateUri
        val file = File(path)
        var exported = true
        if (uri != null && file.exists()) {
            exported = withContext(Dispatchers.IO) { copyFileToUri(context, file, uri) }
            if (!exported) vm.showLocalError("备份已生成但写入所选位置失败")
        }
        // 只有真正写到用户选定位置之后，才把"最近备份时间"记到资料上。
        vm.markExportFinished(exported)
        withContext(Dispatchers.IO) { file.delete() }
        pendingCreateUri = null
        vm.forgetBackupPath()
    }

    LaunchedEffect(state.preview, state.error) {
        // 解锁流程结束（成功得到预览，或失败报错）后，回收 SAF 复制到缓存的大文件。
        val leftover = pendingRestoreFile ?: return@LaunchedEffect
        if (state.preview != null || state.error != null) {
            pendingRestoreFile = null
            withContext(Dispatchers.IO) { leftover.delete() }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.clearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("加密备份与恢复") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("创建备份") })
                FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("恢复备份") })
            }

            Spacer(Modifier.height(12.dp))

            if (mode == 0) {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("备份内容", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "卡片资料库元数据、标签与分组、全部历史快照文件。" +
                                "加密格式为 .mctbackup（AES-256-GCM + PBKDF2-HMAC-SHA256）。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Switch(checked = includeTrash, onCheckedChange = { includeTrash = it })
                            Spacer(Modifier.width(8.dp))
                            Text("包含回收站中的资料", fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "密码只用于加密备份文件，不写入日志或数据库；换机恢复只需密码。",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.Button(
                            onClick = { createLauncher.launch(suggestedName) },
                            enabled = !state.busy
                        ) { Text("创建加密备份") }
                    }
                }
            } else {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("恢复流程", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "选择备份 → 输入密码 → 校验并预览 → 选择冲突策略 → 提交。" +
                                "在全部校验通过之前，不会修改现有资料库。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.Button(
                            onClick = { openLauncher.launch(arrayOf("*/*")) },
                            enabled = !state.busy
                        ) { Text("选择备份文件") }
                        state.preview?.let { preview ->
                            Spacer(Modifier.height(12.dp))
                            androidx.compose.material3.HorizontalDivider()
                            Spacer(Modifier.height(8.dp))
                            Text("备份预览", fontWeight = FontWeight.SemiBold)
                            Text("应用版本：${preview.appVersion}", fontSize = 12.sp)
                            Text("格式版本：v${preview.backupFormatVersion} · 库结构 v${preview.dbSchemaVersion}", fontSize = 12.sp)
                            Text("资料 ${preview.cards} 条 · 快照 ${preview.snapshots} 个 · 标签 ${preview.tags} · 分组 ${preview.folders}", fontSize = 12.sp)
                            Text(
                                "冲突 ${preview.conflictingCards} 条 · 内容重复 ${preview.duplicateSnapshots} 个 · 约 ${preview.totalBytes / 1024} KB",
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("选择冲突策略", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Column {
                                RestoreStrategy.entries.forEach { strategy ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = selectedStrategy == strategy,
                                            onClick = { selectedStrategy = strategy }
                                        )
                                        Text(strategy.label, fontSize = 12.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.Button(
                                    onClick = { vm.applyRestore(selectedStrategy) },
                                    enabled = !state.busy
                                ) { Text("开始恢复") }
                                TextButton(onClick = { vm.cancelRestore() }) { Text("取消") }
                            }
                        }
                    }
                }
            }

            if (state.busy) {
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                spacerLine(state.phase)
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "说明：应用锁与文件加密是两种不同的能力；备份文件加密不会加密应用沙盒内的数据库。" +
                    "普通 ZIP 备份的导入请在导入导出工具中继续使用。",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (passwordDialog) {
        PasswordDialog(
            title = "设置备份密码",
            confirmLabel = "开始备份",
            requireConfirm = true,
            onDismiss = { passwordDialog = false; pendingCreateUri = null },
            onConfirm = { password ->
                val uri = pendingCreateUri
                if (uri == null) {
                    passwordDialog = false
                    return@PasswordDialog
                }
                val temp = File(context.cacheDir, "backup-${System.currentTimeMillis()}.mctbackup")
                vm.createBackup(temp, password, BackupScope(includeTrash = includeTrash))
                pendingCreateUri = uri
                passwordDialog = false
            }
        )
    }

    if (restorePasswordDialog) {
        PasswordDialog(
            title = "输入备份密码",
            confirmLabel = "解锁",
            requireConfirm = false,
            onDismiss = {
                restorePasswordDialog = false
                // 取消时删掉 SAF 复制到缓存的大文件，避免几十 MB 的临时文件长期滞留。
                val leftover = pendingRestoreFile
                pendingRestoreFile = null
                if (leftover != null) scope.launch(Dispatchers.IO) { leftover.delete() }
            },
            onConfirm = { password ->
                val file = pendingRestoreFile
                restorePasswordDialog = false
                // 文件的删除交给 open 完成后的 LaunchedEffect，避免与后台读取竞争。
                if (file != null) vm.openBackup(file, password)
            }
        )
    }
}

private var selectedStrategy: RestoreStrategy = RestoreStrategy.KEEP_BOTH

@Composable
private fun spacerLine(text: String) {
    if (text.isNotBlank()) {
        Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirmLabel: String,
    requireConfirm: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val tooShort = password.length < 8
    val mismatch = requireConfirm && confirm != password
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码（至少 8 位）") },
                    singleLine = true
                )
                if (requireConfirm) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = { Text("确认密码") },
                        singleLine = true
                    )
                }
                if (requireConfirm && password.isNotEmpty() && tooShort) {
                    Text("密码太短", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
                if (requireConfirm && mismatch) {
                    Text("两次输入不一致", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(6.dp))
                Text("密码不写入磁盘、不记日志；它只用于本次密钥派生。输入框基于 String，进程内存中无法保证彻底擦除。忘记密码将无法恢复该备份。", fontSize = 10.sp)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val chars = password.toCharArray()
                    password = ""
                    confirm = ""
                    onConfirm(chars)
                },
                enabled = password.length >= 8 && !mismatch
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
