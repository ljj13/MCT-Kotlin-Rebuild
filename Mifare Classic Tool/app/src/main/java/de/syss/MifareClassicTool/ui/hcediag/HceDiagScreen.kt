package de.syss.MifareClassicTool.ui.hcediag

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.emulation.diag.DiagApduService
import de.syss.MifareClassicTool.emulation.diag.DiagChannel
import de.syss.MifareClassicTool.emulation.diag.DiagLog
import kotlinx.coroutines.delay
import java.io.File

/**
 * HCE 帧诊断（P18 路线 D）—— 手机端独立完成，全程不需要电脑。
 *
 * 使用场景：读卡器固定安装、只有 M1 一种工作模式，手机必须被拿到读卡器前。
 * 因此本页把「就绪自检 → 开始记录 → 贴卡 → 结束保存 → 分享」全部做在同一屏，
 * 日志落在应用私有目录，可一键分享/另存为导出。
 */
class HceDiagActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 贴卡时屏幕不能熄灭，否则前台优先服务会随之失效。
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                HceDiagScreen(onBack = { finish() })
            }
        }
    }

    /**
     * 音量键打点：贴卡的那一下手在忙，屏幕按钮不好按，音量键是同一只手能盲按到的位置。
     * 只在记录期间拦截，其余时候音量键照常工作。
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        val isVolume = keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        if (isVolume && DiagLog.isRecording()) {
            DiagLog.record(
                DiagChannel.MARK,
                getString(R.string.p23_hce_log_mark_volume_event),
                note = getString(R.string.p23_hce_log_mark_volume_note)
            )
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

private data class Ready(
    val nfcOn: Boolean,
    val hceA: Boolean,
    val aidRouted: Boolean,
    val aidCount: Int,
    val preferred: Boolean,
    val dirWritable: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HceDiagScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(400)
            tick++
        }
    }

    val frames = remember(tick) { DiagLog.snapshot() }
    val recording = DiagLog.isRecording()
    var preferred by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(checkReady(context, preferred)) }
    var startedAt by remember { mutableStateOf(0L) }
    // 0 表示手动结束；其余为自动停止的分钟数。
    var durationMin by remember { mutableIntStateOf(3) }

    LaunchedEffect(tick) {
        if (tick % 3 == 0) {
            preferred = preferred && recording
            ready = checkReady(context, preferred)
        }
    }

    val apduFrames = frames.count { it.channel == DiagChannel.APDU }
    val elapsedSec = if (recording && startedAt > 0L) {
        ((System.currentTimeMillis() - startedAt) / 1000L).toInt()
    } else {
        0
    }

    val saveAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(DiagLog.exportText().toByteArray(Charsets.UTF_8))
                }
            }.isSuccess
            Toast.makeText(
                context,
                if (ok) context.getString(R.string.p23_hce_toast_saved_as)
                else context.getString(R.string.p23_hce_toast_save_as_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResourceLabel(R.string.title_activity_hce_diag)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.p23_hce_back)) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResourceLabel(R.string.hce_diag_subtitle),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))

            // ---- 大号状态卡：贴卡时一眼可见 ----
            val cardColor = when {
                apduFrames > 0 -> Color(0xFFB00020)
                recording -> Color(0xFF1B5E20)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val cardTextColor = if (recording || apduFrames > 0) Color.White
            else MaterialTheme.colorScheme.onSurfaceVariant
            Card(
                colors = CardDefaults.cardColors(containerColor = cardColor),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        text = when {
                            apduFrames > 0 -> stringResource(R.string.p23_hce_status_apdu, apduFrames)
                            recording -> stringResource(R.string.p23_hce_status_recording, elapsedSec)
                            else -> stringResource(R.string.p23_hce_status_idle)
                        },
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = cardTextColor
                    )
                    Text(
                        text = when {
                            apduFrames > 0 -> stringResource(R.string.p23_hce_hint_apdu)
                            recording -> stringResource(R.string.p23_hce_hint_recording, apduFrames)
                            else -> stringResource(R.string.p23_hce_hint_idle)
                        },
                        fontSize = 12.sp,
                        color = cardTextColor
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // ---- 就绪自检 ----
            ReadyLine(R.string.hce_diag_ready_nfc, ready.nfcOn)
            ReadyLine(R.string.hce_diag_ready_hce, ready.hceA)
            ReadyLine(
                labelRes = R.string.hce_diag_ready_aid,
                ok = ready.aidRouted,
                status = when {
                    ready.aidCount > 0 -> stringResource(R.string.p23_hce_aid_routed, ready.aidCount)
                    ready.preferred -> stringResource(R.string.p23_hce_service_registered)
                    else -> stringResource(R.string.p23_hce_unavailable)
                }
            )
            ReadyLine(R.string.hce_diag_ready_preferred, ready.preferred)
            ReadyLine(R.string.hce_diag_ready_file, ready.dirWritable)

            Spacer(Modifier.height(8.dp))

            // ---- 记录时长（到点自动结束，避免手忙脚乱） ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.p23_hce_duration_label),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf(1, 3, 5, 0).forEach { minutes ->
                    TextButton(onClick = { durationMin = minutes }, enabled = !recording) {
                        Text(
                            text = if (minutes == 0) stringResource(R.string.p23_hce_duration_manual)
                            else stringResource(R.string.p23_hce_duration_minutes, minutes),
                            fontSize = 12.sp,
                            fontWeight = if (durationMin == minutes) FontWeight.Bold
                            else FontWeight.Normal,
                            color = if (durationMin == minutes) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val stopAndSave: (String) -> Unit = { reason ->
                val file = DiagLog.stopSession(reason)
                (context as? Activity)?.let { unregisterPreferred(it) }
                preferred = false
                startedAt = 0L
                ready = checkReady(context, false)
                Toast.makeText(
                    context,
                    file?.let {
                        context.getString(R.string.p23_hce_toast_stopped_saved, DiagLog.snapshot().size, it.name)
                    } ?: context.getString(R.string.p23_hce_toast_stopped),
                    Toast.LENGTH_LONG
                ).show()
            }

            LaunchedEffect(recording, durationMin) {
                if (recording && durationMin > 0) {
                    delay(durationMin * 60_000L)
                    if (DiagLog.isRecording()) {
                        stopAndSave(context.getString(R.string.p23_hce_stop_reason_auto, durationMin))
                    }
                }
            }

            // ---- 操作 ----
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        val activity = context as? Activity ?: return@OutlinedButton
                        preferred = registerPreferred(activity)
                        startedAt = System.currentTimeMillis()
                        DiagLog.startSession(context)
                        ready = checkReady(context, preferred)
                        Toast.makeText(
                            context,
                            if (durationMin > 0) context.getString(R.string.p23_hce_toast_started_auto, durationMin)
                            else context.getString(R.string.p23_hce_toast_started_manual),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    enabled = !recording
                ) { Text(stringResourceLabel(R.string.hce_diag_btn_start)) }

                OutlinedButton(
                    onClick = { stopAndSave(context.getString(R.string.p23_hce_stop_reason_user)) },
                    enabled = recording
                ) {
                    Text(stringResourceLabel(R.string.hce_diag_btn_stop))
                }

                OutlinedButton(
                    onClick = {
                        DiagLog.record(
                            DiagChannel.MARK,
                            context.getString(R.string.p23_hce_log_mark_event),
                            note = context.getString(R.string.p23_hce_log_mark_note, apduFrames)
                        )
                    },
                    enabled = recording
                ) { Text(stringResource(R.string.p23_hce_mark)) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    DiagLog.clear()
                    Toast.makeText(
                        context,
                        context.getString(R.string.p23_hce_toast_cleared),
                        Toast.LENGTH_SHORT
                    ).show()
                }) { Text(stringResourceLabel(R.string.hce_diag_btn_clear)) }

                OutlinedButton(onClick = { shareLog(context) }) {
                    Text(stringResourceLabel(R.string.hce_diag_btn_share))
                }

                OutlinedButton(onClick = { saveAs.launch("hce-diag.txt") }) {
                    Text(stringResourceLabel(R.string.hce_diag_btn_save_as))
                }
            }

            Spacer(Modifier.height(8.dp))

            val listState = rememberLazyListState()
            LaunchedEffect(frames.size) {
                if (frames.isNotEmpty()) listState.scrollToItem(frames.size - 1)
            }

            Column(Modifier.weight(1f)) {
                if (frames.isEmpty()) {
                    Text(
                        stringResourceLabel(R.string.hce_diag_empty),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(frames) { frame ->
                            Text(
                                text = frame.format(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = if (frame.channel == DiagChannel.APDU) Color(0xFFB00020)
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                stringResourceLabel(R.string.hce_diag_hint),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ReadyLine(labelRes: Int, ok: Boolean, status: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = if (ok) "● " else "○ ",
            fontSize = 12.sp,
            color = if (ok) Color(0xFF1B5E20) else Color(0xFFB00020)
        )
        Text(
            text = stringResourceLabel(labelRes),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = status ?: stringResource(
                if (ok) R.string.p23_hce_status_ready else R.string.p23_hce_unavailable
            ),
            fontSize = 11.sp,
            color = if (ok) Color(0xFF1B5E20) else Color(0xFFB00020)
        )
    }
}

// ---------------------------------------------------------------------------
// 设备侧能力查询（全部本地，不需要 adb / 电脑）
// ---------------------------------------------------------------------------

@Suppress("DEPRECATION")
private fun checkReady(context: Context, preferred: Boolean): Ready {
    val adapter = NfcAdapter.getDefaultAdapter(context)
    val pm = context.packageManager
    val component = ComponentName(context, DiagApduService::class.java)
    val aids = try {
        CardEmulation.getInstance(adapter)?.getAidsForService(component, "other")?.size ?: 0
    } catch (_: Throwable) {
        0
    }
    val dir = File(context.filesDir, "MifareClassicTool/hce-diag")
    val writable = (dir.exists() || dir.mkdirs()) && dir.canWrite()
    // getAidsForService() 只是向 NFC 框架要一份路由表快照，部分 OEM 栈在服务不是
    // 当前首选服务、或刚安装/刚重启缓存未刷新时会返回空；而 setPreferredService()
    // 成功本身就说明框架已经认得这个组件，因此两者取或，避免误报。
    return Ready(
        nfcOn = adapter?.isEnabled == true,
        hceA = pm.hasSystemFeature("android.hardware.nfc.hce"),
        aidRouted = aids > 0 || preferred,
        aidCount = aids,
        preferred = preferred,
        dirWritable = writable
    )
}

private fun registerPreferred(activity: Activity): Boolean {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) {
        Toast.makeText(activity, activity.getString(R.string.p23_hce_toast_os_too_old), Toast.LENGTH_SHORT).show()
        return false
    }
    val adapter = NfcAdapter.getDefaultAdapter(activity) ?: run {
        Toast.makeText(activity, activity.getString(R.string.p23_hce_toast_no_nfc), Toast.LENGTH_SHORT).show()
        return false
    }
    return try {
        CardEmulation.getInstance(adapter).setPreferredService(
            activity,
            ComponentName(activity, DiagApduService::class.java)
        )
    } catch (t: Throwable) {
        Toast.makeText(
            activity,
            activity.getString(R.string.p23_hce_toast_register_failed, t.javaClass.simpleName),
            Toast.LENGTH_LONG
        )
            .show()
        false
    }
}

private fun unregisterPreferred(activity: Activity) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
    val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
    try {
        CardEmulation.getInstance(adapter).unsetPreferredService(activity)
    } catch (_: Throwable) {
        // 清理失败不影响已保存的日志
    }
}

private fun shareLog(context: Context) {
    val file = DiagLog.currentFile()
    val intent = if (file != null && file.exists()) {
        val uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            file
        )
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.p23_hce_share_subject))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.p23_hce_share_subject))
            putExtra(Intent.EXTRA_TEXT, DiagLog.exportText())
        }
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.p23_hce_share_chooser)))
}

@Composable
private fun stringResourceLabel(resId: Int): String =
    androidx.compose.ui.res.stringResource(resId)
