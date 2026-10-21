package de.syss.MifareClassicTool.emulation.hce

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.util.Log

/**
 * Standard Android HostApduService for MCT P18 HCE Sandbox.
 * Communicates strictly via standard ISO/IEC 7816-4 APDU commands on ISO-DEP.
 * Defers to [HceManager] and remains dormant unless enabled by user in HCE Lab.
 */
class HceEmulationService : HostApduService() {

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "HceEmulationService onCreate: initializing HceManager")
        HceManager.init(this)
    }

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray? {
        Log.d(TAG, "processCommandApdu received: ${commandApdu?.size ?: 0} bytes")
        return HceManager.processApdu(commandApdu)
    }

    override fun onDeactivated(reason: Int) {
        val reasonStr = when (reason) {
            DEACTIVATION_LINK_LOSS -> "LINK_LOSS"
            DEACTIVATION_DESELECTED -> "DESELECTED"
            else -> "UNKNOWN ($reason)"
        }
        Log.d(TAG, "onDeactivated: $reasonStr")
        HceManager.onDeactivated(reason)
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "HceEmulationService onDestroy")
    }

    companion object {
        private const val TAG = "MctHceService"
    }
}
