package de.syss.mct.hce.reader

import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.Executors

/**
 * Host Activity for the MCT HCE RF Reader Test tool.
 * Activates [NfcAdapter.enableReaderMode] with FLAG_READER_NFC_A | FLAG_READER_SKIP_NDEF_CHECK
 * and delegates APDU execution to [HceReaderEngine].
 */
class HceReaderActivity : ComponentActivity() {

    private val executor = Executors.newSingleThreadExecutor()

    val isReaderEnabled = mutableStateOf(true)
    val currentStatus = mutableStateOf(RfTestStatus.IDLE)
    val lastResult = mutableStateOf<RfTestSessionResult?>(null)

    private val readerCallback = NfcAdapter.ReaderCallback { tag ->
        runOnUiThread {
            currentStatus.value = RfTestStatus.TESTING
        }

        executor.submit {
            val result = HceReaderEngine.processTag(tag)
            runOnUiThread {
                lastResult.value = result
                currentStatus.value = result.status
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                HceReaderScreen(
                    isReaderEnabled = isReaderEnabled.value,
                    onReaderToggle = { enabled ->
                        isReaderEnabled.value = enabled
                        if (enabled) {
                            enableNfcReader()
                        } else {
                            disableNfcReader()
                            currentStatus.value = RfTestStatus.IDLE
                        }
                    },
                    currentStatus = currentStatus.value,
                    lastResult = lastResult.value,
                    onClearLogs = {
                        lastResult.value = null
                        currentStatus.value = RfTestStatus.IDLE
                    },
                    onBackClick = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isReaderEnabled.value) {
            enableNfcReader()
        }
    }

    override fun onPause() {
        super.onPause()
        disableNfcReader()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private fun enableNfcReader() {
        try {
            val adapter = NfcAdapter.getDefaultAdapter(this) ?: return
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            adapter.enableReaderMode(this, readerCallback, flags, null)
        } catch (_: Exception) {}
    }

    private fun disableNfcReader() {
        try {
            val adapter = NfcAdapter.getDefaultAdapter(this) ?: return
            adapter.disableReaderMode(this)
        } catch (_: Exception) {}
    }
}
