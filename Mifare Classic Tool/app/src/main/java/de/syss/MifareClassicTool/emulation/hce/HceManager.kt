package de.syss.MifareClassicTool.emulation.hce

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.toHexString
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
 * Default is strictly DISABLED to prevent interference with physical tag reading.
 */
object HceManager {

    private val mDispatcher = ApduDispatcher()
    private var mLogIdCounter = 0L

    val isEmulationEnabled = mutableStateOf(false)
    val apduLogs = mutableStateListOf<HceLogItem>()

    fun setEnabled(enabled: Boolean) {
        isEmulationEnabled.value = enabled
    }

    fun processApdu(rawApdu: ByteArray?): ByteArray? {
        if (!isEmulationEnabled.value) {
            return null // Ignore completely when disabled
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

    fun clearLogs() {
        apduLogs.clear()
    }
}
