package de.syss.MifareClassicTool.emulation.hce

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.HostApduService
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.hexToByteArray
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.toHexString
import de.syss.MifareClassicTool.emulation.protocol.ApduStatus
import de.syss.MifareClassicTool.emulation.protocol.CommandApdu
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HceLogItem(
    val id: Long,
    val timeFormatted: String,
    val commandHex: String,
    val responseHex: String,
    val latencyMs: Long,
    val isSuccess: Boolean,
    val parsedSummary: String = ""
)

data class LastCommandResult(
    val commandName: String,
    val timeFormatted: String,
    val isSuccess: Boolean,
    val statusWord: String,
    val detail: String
)

/**
 * Singleton state manager for the MCT HCE Card Emulation Sandbox.
 *
 * Hardened Architecture:
 * 1. Component Level: Manifest defaults to android:enabled="false".
 * 2. PackageManager: Toggle dynamically registers/unregisters the service with Android
 *    NfcService, adding/removing the test AID from the hardware NFC routing table.
 * 3. Fallback Safety: If invoked while disabled, immediately returns 6A 82 (FILE_NOT_FOUND)
 *    within 1ms instead of returning null (which causes reader RF timeout).
 * 4. State Persistence & Reboot Consistency: Synchronizes SharedPreferences and PackageManager
 *    component state so that rebooted status and UI display remain strictly aligned.
 * 5. CardEmulation Preferred Service: Sets foreground priority when HceActivity is active,
 *    eliminating AID routing ambiguity on multi-HCE devices.
 * 6. Sanitized Diagnostics: Provides exportable, zero-credential diagnostic logs.
 */
object HceManager {

    private const val PREF_HCE_ENABLED = "mct_hce_sandbox_enabled"
    private const val MAX_LOG_CAPACITY = 50

    val mDispatcher = ApduDispatcher()
    private var mLogIdCounter = 0L

    val isEmulationEnabled = mutableStateOf(false)
    val isPreferredServiceActive = mutableStateOf(false)
    val isNfcHardwareEnabled = mutableStateOf(false)

    val apduLogs = mutableStateListOf<HceLogItem>()

    val lastSelectResult = mutableStateOf<LastCommandResult?>(null)
    val lastGetDataResult = mutableStateOf<LastCommandResult?>(null)
    val lastEchoResult = mutableStateOf<LastCommandResult?>(null)

    /**
     * Initializes HCE state from preferences and synchronizes PackageManager component state.
     * Guarantees reboot consistency between system component state and UI state.
     */
    @Synchronized
    fun init(context: Context) {
        updateNfcHardwareState(context)
        val prefs = try { Common.getPreferences() } catch (_: Exception) { null }
        val hasPref = prefs?.contains(PREF_HCE_ENABLED) == true
        val enabled = if (hasPref) {
            prefs?.getBoolean(PREF_HCE_ENABLED, false) ?: false
        } else {
            // First run or preferences missing: check actual PackageManager component state
            try {
                val pm = context.packageManager
                val componentName = ComponentName(context, HceEmulationService::class.java)
                pm.getComponentEnabledSetting(componentName) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } catch (_: Exception) {
                false
            }
        }
        isEmulationEnabled.value = enabled
        syncComponentState(context, enabled)
    }

    fun updateNfcHardwareState(context: Context) {
        val adapter = try { NfcAdapter.getDefaultAdapter(context) } catch (_: Exception) { null }
        isNfcHardwareEnabled.value = adapter?.isEnabled == true
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        isEmulationEnabled.value = enabled
        syncComponentState(context, enabled)
        try {
            Common.getPreferences().edit().putBoolean(PREF_HCE_ENABLED, enabled).apply()
        } catch (_: Exception) {}

        if (enabled) {
            if (context is Activity) {
                enablePreferredService(context)
            }
        } else {
            if (context is Activity) {
                disablePreferredService(context)
            }
            mDispatcher.resetSession()
        }
    }

    fun enablePreferredService(activity: Activity) {
        try {
            val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
            val cardEmulation = CardEmulation.getInstance(adapter)
            val componentName = ComponentName(activity, HceEmulationService::class.java)
            val success = cardEmulation.setPreferredService(activity, componentName)
            isPreferredServiceActive.value = success
        } catch (_: Exception) {
            isPreferredServiceActive.value = false
        }
    }

    fun disablePreferredService(activity: Activity) {
        try {
            val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
            val cardEmulation = CardEmulation.getInstance(adapter)
            cardEmulation.unsetPreferredService(activity)
            isPreferredServiceActive.value = false
        } catch (_: Exception) {
            isPreferredServiceActive.value = false
        }
    }

    /**
     * Updates Android PackageManager component enabled setting to update NFC routing table.
     */
    private fun syncComponentState(context: Context, enabled: Boolean) {
        try {
            val pm = context.packageManager
            val componentName = ComponentName(context, HceEmulationService::class.java)
            val newState = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(componentName, newState, PackageManager.DONT_KILL_APP)
        } catch (_: Exception) {}
    }

    /**
     * Processes an incoming Command APDU in a thread-safe manner.
     * If emulation is disabled, returns 6A 82 (FILE_NOT_FOUND) immediately to prevent reader timeout.
     */
    @Synchronized
    fun processApdu(rawApdu: ByteArray?): ByteArray {
        if (!isEmulationEnabled.value) {
            // Hardened: Return 6A 82 instead of null.
            // Returning null causes Android to hold the RF connection asynchronously,
            // resulting in a 1000ms reader timeout. 6A 82 cleanly rejects in 1ms.
            return ApduStatus.FILE_NOT_FOUND
        }

        val startTime = System.currentTimeMillis()
        val response = mDispatcher.process(rawApdu)
        val latency = System.currentTimeMillis() - startTime

        val commandHex = rawApdu?.toHexString() ?: ""
        val responseHex = response.toHexString()
        val isSuccess = responseHex.endsWith("9000")

        val timeStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())

        // Track last result for each supported command type
        val cmd = CommandApdu.parse(rawApdu)
        val parsedSummary: String
        if (cmd != null) {
            val sw = if (responseHex.length >= 4) responseHex.takeLast(4) else "--"
            if (cmd.isSelectAid) {
                val isTargetAid = cmd.data.toHexString().equals(mDispatcher.testAidHex, ignoreCase = true)
                val detail = if (isTargetAid && isSuccess) {
                    if (cmd.p2 == 0x0C) "AID: ${cmd.data.toHexString()} (匹配成功, 无FCI)"
                    else "AID: ${cmd.data.toHexString()} (匹配成功)"
                } else {
                    "AID: ${cmd.data.toHexString()} (未匹配)"
                }
                lastSelectResult.value = LastCommandResult(
                    commandName = "SELECT AID",
                    timeFormatted = timeStr,
                    isSuccess = isSuccess,
                    statusWord = sw,
                    detail = detail
                )
                parsedSummary = "SELECT AID: ${cmd.data.toHexString()}"
            } else if (cmd.cla == 0x00 && cmd.ins == 0xCA) {
                val detail = if (cmd.p1 == 0x9F && cmd.p2 == 0x7F) {
                    "CPLC 生产周期查询, 长度: ${response.size - 2}B"
                } else if (isSuccess) {
                    "块 ${cmd.p2} (0x${String.format("%02X", cmd.p2)}), 长度: ${response.size - 2}B"
                } else {
                    "块 ${cmd.p2} 异常"
                }
                lastGetDataResult.value = LastCommandResult(
                    commandName = "GET DATA",
                    timeFormatted = timeStr,
                    isSuccess = isSuccess,
                    statusWord = sw,
                    detail = detail
                )
                parsedSummary = if (cmd.p1 == 0x9F && cmd.p2 == 0x7F) "GET DATA (CPLC 9F7F)" else "GET DATA (Block ${cmd.p2})"
            } else if (cmd.cla == 0x80 && cmd.ins == 0x00) {
                val detail = if (isSuccess) "回显 ${cmd.data.size} 字节 (${cmd.data.toHexString()})" else "回显异常"
                lastEchoResult.value = LastCommandResult(
                    commandName = "ECHO",
                    timeFormatted = timeStr,
                    isSuccess = isSuccess,
                    statusWord = sw,
                    detail = detail
                )
                parsedSummary = "ECHO (${cmd.data.size}B)"
            } else {
                parsedSummary = "CLA: 0x${String.format("%02X", cmd.cla)} INS: 0x${String.format("%02X", cmd.ins)}"
            }
        } else {
            parsedSummary = "MALFORMED APDU (${rawApdu?.size ?: 0}B)"
        }

        val item = HceLogItem(
            id = ++mLogIdCounter,
            timeFormatted = timeStr,
            commandHex = commandHex,
            responseHex = responseHex,
            latencyMs = latency,
            isSuccess = isSuccess,
            parsedSummary = parsedSummary
        )

        // Keep strictly within MAX_LOG_CAPACITY entries
        while (apduLogs.size >= MAX_LOG_CAPACITY) {
            apduLogs.removeAt(0)
        }
        apduLogs.add(item)

        return response
    }

    @Synchronized
    fun onDeactivated(reason: Int) {
        mDispatcher.resetSession()
        val reasonStr = when (reason) {
            HostApduService.DEACTIVATION_LINK_LOSS -> "LINK_LOSS"
            HostApduService.DEACTIVATION_DESELECTED -> "DESELECTED"
            else -> "REASON_$reason"
        }
        val timeStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        val item = HceLogItem(
            id = ++mLogIdCounter,
            timeFormatted = timeStr,
            commandHex = "[DEACTIVATED: $reasonStr]",
            responseHex = "--",
            latencyMs = 0,
            isSuccess = true,
            parsedSummary = "RF 射频失活 ($reasonStr)"
        )
        while (apduLogs.size >= MAX_LOG_CAPACITY) {
            apduLogs.removeAt(0)
        }
        apduLogs.add(item)
    }

    @Synchronized
    fun clearLogs() {
        apduLogs.clear()
        lastSelectResult.value = null
        lastGetDataResult.value = null
        lastEchoResult.value = null
    }

    /**
     * Executes an in-memory loopback self-test sequence.
     * Dispatches SELECT AID, GET DATA, ECHO, CPLC query, and an unsupported instruction test.
     * Allows the user to verify full state machine operation on a single device without an external reader.
     */
    @Synchronized
    fun runLoopbackSelfTest(): List<HceLogItem> {
        val wasEnabled = isEmulationEnabled.value
        isEmulationEnabled.value = true
        try {
            // 1. SELECT AID
            processApdu("00A4040006F04D43540001".hexToByteArray())
            // 2. GET DATA Block 2
            processApdu("00CA000210".hexToByteArray())
            // 3. ECHO Test
            processApdu("8000000004DEADBEEF".hexToByteArray())
            // 4. GET DATA CPLC
            processApdu("00CA9F7F1C".hexToByteArray())
            // 5. Unsupported INS
            processApdu("00B0000004".hexToByteArray())
        } finally {
            if (!wasEnabled) {
                isEmulationEnabled.value = wasEnabled
            }
        }
        return apduLogs.takeLast(5)
    }

    /**
     * Generates a comprehensive, fully sanitized diagnostic report for user inspection and sharing.
     * Contains zero real NFC keys, credentials, or personal identifiers.
     */
    fun getSanitizedDiagnostics(context: Context): String {
        val sb = StringBuilder()
        sb.append("=== MCT HCE 实验室脱敏诊断报告 ===\n")
        sb.append("生成时间: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())).append("\n")
        sb.append("应用版本: MCT Kotlin v").append(Common.getVersionCode() ?: "1.0.0").append(" (71)\n")
        sb.append("Android 架构: API ").append(Build.VERSION.SDK_INT)
            .append(" (Android ").append(Build.VERSION.RELEASE).append(")\n")
        sb.append("设备品牌型号: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n")

        val pm = context.packageManager
        val hasHce = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        val nfcAdapter = try { NfcAdapter.getDefaultAdapter(context) } catch (_: Exception) { null }
        val isNfcEnabled = nfcAdapter?.isEnabled == true

        sb.append("NFC 硬件状态: ").append(if (nfcAdapter == null) "不支持 NFC" else if (isNfcEnabled) "已开启" else "已关闭").append("\n")
        sb.append("Android HCE 支持: ").append(if (hasHce) "系统原生支持 (FEATURE_NFC_HOST_CARD_EMULATION)" else "不支持/未检测到").append("\n")
        sb.append("前台优先服务: ").append(if (isPreferredServiceActive.value) "已接受前台优先偏好注册 (CardEmulation.setPreferredService)" else "未激活前台优先 (或系统未支持)").append("\n")
        sb.append("HCE 实验开关: ").append(if (isEmulationEnabled.value) "已激活 (ENABLED)" else "已休眠 (DISABLED)").append("\n")

        val compState = try {
            val comp = ComponentName(context, HceEmulationService::class.java)
            when (pm.getComponentEnabledSetting(comp)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> "ENABLED (动态路由已加载)"
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> "DISABLED (动态路由已卸载)"
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> "DEFAULT (使用 Manifest 默认值: 禁用)"
                else -> "UNKNOWN"
            }
        } catch (_: Exception) { "ERROR" }
        sb.append("组件路由状态: ").append(compState).append("\n")
        sb.append("测试专有 AID: ").append(ApduDispatcher.DEFAULT_TEST_AID).append(" (Category: other)\n")
        sb.append("卡片应答报头: ").append(ApduDispatcher.CARD_HEADER).append("\n")
        sb.append("APDU 规范支持: ISO/IEC 7816-4 Short & Extended APDU, CPLC Tag 9F7F\n")
        sb.append("硬件限制提示: 软件支持最大 65536B Extended APDU，但多数手机 NFC 控制器射频帧缓冲限制在 261~512 字节\n")
        sb.append("\n--- 最近一次核心指令执行摘要 ---\n")
        sb.append("· SELECT: ").append(lastSelectResult.value?.let { "[${it.statusWord}] ${it.detail} @ ${it.timeFormatted}" } ?: "无记录").append("\n")
        sb.append("· GET DATA: ").append(lastGetDataResult.value?.let { "[${it.statusWord}] ${it.detail} @ ${it.timeFormatted}" } ?: "无记录").append("\n")
        sb.append("· ECHO: ").append(lastEchoResult.value?.let { "[${it.statusWord}] ${it.detail} @ ${it.timeFormatted}" } ?: "无记录").append("\n")
        sb.append("\n--- APDU 事务日志 (最新 ").append(apduLogs.size).append(" 条) ---\n")
        if (apduLogs.isEmpty()) {
            sb.append("(无通信记录)\n")
        } else {
            apduLogs.takeLast(20).forEach { item ->
                sb.append("[")
                    .append(item.timeFormatted)
                    .append("] ")
                    .append(if (item.parsedSummary.isNotEmpty()) "${item.parsedSummary} | " else "")
                    .append(">> ")
                    .append(item.commandHex)
                    .append(" | << ")
                    .append(item.responseHex)
                    .append(" (")
                    .append(item.latencyMs)
                    .append("ms)\n")
            }
        }
        sb.append("\n=========================================\n")
        sb.append("安全提示: 本日志已脱敏。此环境为 ISO-DEP 纯合成测试沙箱，不支持亦不记录任何真实 MIFARE Classic 物理密钥或凭据。\n")
        sb.append("物理射频提示: 内存自检仅验证本地纯函数状态机与解析逻辑，不产生真实射频，物理射频通信必须通过双设备实机验证。\n")
        return sb.toString()
    }
}
