package de.syss.MifareClassicTool.emulation.diag

import android.content.Context
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 观测通道。APDU 是 Android 公开 API 中唯一「外部读卡器 → App 进程」的帧路径
 * （HCE-A / ISO-DEP，ISO 14443-4 层）。M1 的 AUTH(0x60/0x61)、READ(0x30) 属于
 * 14443-3A 层，在该层之下。
 */
enum class DiagChannel(val label: String) {
    APDU("ISO-DEP"),
    LIFECYCLE("生命周期"),
    HEARTBEAT("心跳"),
    SYSTEM("环境"),
    MARK("标记")
}

data class DiagFrame(
    val seq: Long,
    val wall: Long,
    val relMs: Long,
    val channel: DiagChannel,
    val event: String,
    val hex: String,
    val note: String
) {
    fun format(): String {
        val sb = StringBuilder(96)
        sb.append(DiagLog.formatTime(wall))
            .append(" +").append(relMs).append("ms #").append(seq)
            .append(" [").append(channel.label).append("] ").append(event)
        if (hex.isNotEmpty()) sb.append('\n').append("    ").append(hex)
        if (note.isNotEmpty()) sb.append('\n').append("    └ ").append(note)
        return sb.toString()
    }
}

fun ByteArray.toHexSpaced(): String =
    joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

/**
 * 诊断日志：内存环形缓冲 + 逐条落盘 + 心跳 + 判读。
 *
 * 全部在设备内完成，不需要电脑：日志写到应用私有目录的
 * `MifareClassicTool/hce-diag/hce-diag-<时间戳>.log`，界面里可「分享」或「另存为」
 * 导出（走 FileProvider / SAF，不申请存储权限）。
 *
 * 心跳的意义：读卡器是固定的、只有 M1 一种模式，预期结果是「一帧都没有」。没有
 * 心跳的空日志无法区分「没收到帧」和「根本没在听」，所以每 5 秒写一条
 * `[心跳] 监听中：本窗口内 RF 帧 N`，把「无消息」变成可留证的状态。
 */
object DiagLog {

    const val TAG = "HCEDIAG"

    private const val MAX_FRAMES = 800
    private const val MAX_PAYLOAD = 261
    private const val HEARTBEAT_MS = 5_000L

    private val lock = Any()
    private val frames = ArrayList<DiagFrame>(MAX_FRAMES)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val wallFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val nameFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    private val handler = Handler(Looper.getMainLooper())

    private val heartbeat = object : Runnable {
        override fun run() {
            if (!recording) return
            record(DiagChannel.HEARTBEAT, "监听中：本窗口内 RF 帧 $rfCount")
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    @Volatile
    private var version = 0

    @Volatile
    private var recording = false

    @Volatile
    private var sessionFile: File? = null

    @Volatile
    private var fileBroken = false

    private var seq = 0L
    private var startWall = 0L
    private var startElapsed = 0L
    private var rfCount = 0

    fun revision(): Int = version

    fun isRecording(): Boolean = recording

    fun currentFile(): File? = sessionFile

    fun formatTime(millis: Long): String =
        synchronized(wallFormat) { wallFormat.format(Date(millis)) }

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun snapshot(): List<DiagFrame> = synchronized(lock) { ArrayList(frames) }

    fun record(channel: DiagChannel, event: String, payload: ByteArray? = null, note: String = "") {
        val body = payload ?: ByteArray(0)
        val truncated = body.size > MAX_PAYLOAD
        val shown = if (truncated) body.copyOfRange(0, MAX_PAYLOAD) else body
        val hex = when {
            shown.isEmpty() -> ""
            truncated -> shown.toHexSpaced() + "  …（共 ${body.size}B，已截断）"
            else -> shown.toHexSpaced()
        }

        val frame: DiagFrame
        synchronized(lock) {
            if (startWall == 0L) {
                startWall = System.currentTimeMillis()
                startElapsed = SystemClock.elapsedRealtimeNanos()
            }
            seq += 1
            frame = DiagFrame(
                seq = seq,
                wall = System.currentTimeMillis(),
                relMs = (SystemClock.elapsedRealtimeNanos() - startElapsed) / 1_000_000L,
                channel = channel,
                event = event,
                hex = hex,
                note = note
            )
            if (channel == DiagChannel.APDU) rfCount += 1
            frames.add(frame)
            if (frames.size > MAX_FRAMES) frames.removeAt(0)
        }

        version += 1
        val text = frame.format()
        Log.i(TAG, text.replace('\n', ' '))
        appendToFile(text)
        listeners.forEach { it() }
    }

    /** 开始一个记录窗口：新建文件、写环境头、启动心跳。 */
    fun startSession(context: Context): File {
        val stamp = synchronized(nameFormat) { nameFormat.format(Date()) }
        val dir = File(context.filesDir, "MifareClassicTool/hce-diag")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "hce-diag-$stamp.log")
        try {
            if (!file.exists()) file.createNewFile()
        } catch (t: Throwable) {
            Log.w(TAG, "无法创建日志文件: ${t.message}")
        }

        sessionFile = file
        fileBroken = false
        synchronized(lock) {
            frames.clear()
            seq = 0L
            rfCount = 0
            startWall = System.currentTimeMillis()
            startElapsed = SystemClock.elapsedRealtimeNanos()
        }
        version += 1
        recording = true

        record(DiagChannel.MARK, "开始记录", note = "文件=${file.absolutePath}")
        record(DiagChannel.SYSTEM, "设备环境", note = environment(context))
        handler.removeCallbacks(heartbeat)
        handler.postDelayed(heartbeat, HEARTBEAT_MS)
        return file
    }

    /** 结束记录窗口：写总结、停心跳。返回本次文件（可能为 null）。 */
    fun stopSession(reason: String): File? {
        if (!recording) return sessionFile
        recording = false
        handler.removeCallbacks(heartbeat)
        record(DiagChannel.MARK, "结束记录", note = "$reason  窗口内 RF 帧=$rfCount")
        record(DiagChannel.SYSTEM, "判读", note = verdict())
        return sessionFile
    }

    /** 只清屏幕，不动已落盘的文件。 */
    fun clear() {
        synchronized(lock) {
            frames.clear()
            seq = 0L
            rfCount = 0
        }
        version += 1
        listeners.forEach { it() }
    }

    fun verdict(): String {
        val apdu = synchronized(lock) { frames.count { it.channel == DiagChannel.APDU } }
        return if (apdu > 0) {
            "收到 $apdu 条 ISO-DEP APDU：该读卡器走 14443-4 通道；若首字节为 0x60/0x61 需要复核"
        } else {
            "窗口内没有任何 RF 帧到达 App：14443-3A 层（M1 AUTH/READ）不可达"
        }
    }

    /** 供「分享 / 另存为」使用的完整文本。 */
    fun exportText(): String {
        val framesCopy = snapshot()
        return buildString {
            append("# MCT HCE 帧诊断日志\n")
            append("# 导出时间：").append(formatTime(System.currentTimeMillis())).append('\n')
            append("# 文件：").append(sessionFile?.absolutePath ?: "(未创建)").append('\n')
            append("# 判读：").append(verdict()).append('\n')
            append("# 记录条数：").append(framesCopy.size).append('\n')
            append('\n')
            framesCopy.forEach { append(it.format()).append('\n') }
        }
    }

    private fun appendToFile(text: String) {
        val file = sessionFile ?: return
        if (fileBroken) return
        try {
            file.appendText(text + "\n")
        } catch (t: Throwable) {
            fileBroken = true
            Log.w(TAG, "落盘失败: ${t.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun environment(context: Context): String {
        val adapter = NfcAdapter.getDefaultAdapter(context)
        val features = context.packageManager
        val hceA = features.hasSystemFeature("android.hardware.nfc.hce")
        val hceF = features.hasSystemFeature("android.hardware.nfc.hcef")
        return "device=${Build.MANUFACTURER} ${Build.MODEL}" +
            "  android=${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" +
            "  nfc=${if (adapter?.isEnabled == true) "ON" else "OFF"}" +
            "  hceA=$hceA hceF=$hceF"
    }
}
