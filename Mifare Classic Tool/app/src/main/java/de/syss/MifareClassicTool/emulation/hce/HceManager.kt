package de.syss.MifareClassicTool.emulation.hce

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.cardemulation.HostApduService
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.toHexString
import de.syss.MifareClassicTool.emulation.protocol.ApduStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HceLogItem(
    val id: Long,
    val timeFormatted: String,
    val commandHex: String,
    val responseHex: String,
    val latencyMs: Long,
    val isSuccess: Boolean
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
 */
object HceManager {

    private const val PREF_HCE_ENABLED = "mct_hce_sandbox_enabled"

    val mDispatcher = ApduDispatcher()
    private var mLogIdCounter = 0L

    val isEmulationEnabled = mutableStateOf(false)
    val apduLogs = mutableStateListOf<HceLogItem>()

    /**
     * Initializes HCE state from preferences and synchronizes PackageManager component state.
     */
    fun init(context: Context) {
        val enabled = try {
            Common.getPreferences().getBoolean(PREF_HCE_ENABLED, false)
        } catch (_: Exception) {
            false
        }
        isEmulationEnabled.value = enabled
        syncComponentState(context, enabled)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        isEmulationEnabled.value = enabled
        syncComponentState(context, enabled)
        try {
            Common.getPreferences().edit().putBoolean(PREF_HCE_ENABLED, enabled).apply()
        } catch (_: Exception) {}

        if (!enabled) {
            mDispatcher.resetSession()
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
     * Processes an incoming Command APDU.
     * If emulation is disabled, returns 6A 82 (FILE_NOT_FOUND) immediately to prevent reader timeout.
     */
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
        val item = HceLogItem(
            id = ++mLogIdCounter,
            timeFormatted = timeStr,
            commandHex = commandHex,
            responseHex = responseHex,
            latencyMs = latency,
            isSuccess = isSuccess
        )

        // Keep last 50 entries
        if (apduLogs.size >= 50) {
            apduLogs.removeAt(0)
        }
        apduLogs.add(item)

        return response
    }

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
            isSuccess = true
        )
        if (apduLogs.size >= 50) {
            apduLogs.removeAt(0)
        }
        apduLogs.add(item)
    }

    fun clearLogs() {
        apduLogs.clear()
    }
}
