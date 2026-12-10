package de.syss.MifareClassicTool.emulation.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.compose.setContent
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.emulation.hce.HceManager
import de.syss.MifareClassicTool.ui.theme.MctTheme

/**
 * Activity hosting the MCT P18 HCE Sandbox.
 * Retains [BasicActivity] lifecycle and manages foreground priority via CardEmulation.
 */
class HceActivity : BasicActivity() {

    private val mNfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                HceManager.updateNfcHardwareState(this@HceActivity)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        HceManager.init(this)

        setContent {
            MctTheme {
                HceScreen(onBackClick = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HceManager.updateNfcHardwareState(this)
        try {
            registerReceiver(mNfcStateReceiver, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED))
        } catch (_: Exception) {}

        if (HceManager.isEmulationEnabled.value) {
            HceManager.enablePreferredService(this)
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(mNfcStateReceiver)
        } catch (_: Exception) {}
        HceManager.disablePreferredService(this)
    }
}
