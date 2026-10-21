package de.syss.MifareClassicTool.emulation.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.ui.theme.MctTheme

/**
 * Activity hosting the MCT P18 HCE Sandbox.
 * Retains [BasicActivity] lifecycle and foreground dispatch semantics.
 */
class HceActivity : BasicActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        de.syss.MifareClassicTool.emulation.hce.HceManager.init(this)

        setContent {
            MctTheme {
                HceScreen(onBackClick = { finish() })
            }
        }
    }
}
