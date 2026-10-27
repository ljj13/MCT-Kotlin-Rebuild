/*
 * P18-M1.1: M1 Diagnostics screen (Compose, read-only).
 *
 * Shows the semantic v2 diagnosis of the dump passed via Intent extra
 * EXTRA_DUMP (same format DumpEditor consumes: "+Sector: N" + hex lines).
 * Sharing/report export is SANITIZED BY DEFAULT (no Key A/B); the user must
 * flip "include keys" explicitly to embed key material in an export.
 *
 * The screen never touches NFC - it is a pure function of the dump lines.
 */

package de.syss.MifareClassicTool.ui.m1diagnostics

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.M1Diagnostics
import de.syss.MifareClassicTool.M1Semantics
import de.syss.MifareClassicTool.M1Sanitizer
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.MctTopAppBar

/** Intent extra carrying the dump (StringArray), same contract as DumpEditor. */
const val EXTRA_M1_DIAG_DUMP = "de.syss.MifareClassicTool.M1_DIAG_DUMP"

/** Report render mode: sanitized (default) vs. with key material (explicit opt-in). */
private enum class ReportMode { SANITIZED, WITH_KEYS }

/**
 * Self-contained Compose activity shell. Hosted as a plain Activity so the
 * DumpEditor menu can launch it without touching the navigation graph.
 */
class M1DiagnosticsActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val dump = intent?.getStringArrayExtra(EXTRA_M1_DIAG_DUMP)
            ?: intent?.getStringArrayExtra("de.syss.MifareClassicTool.Activity.DUMP")
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                M1DiagnosticsScreen(dumpLines = dump, onBackClick = { finish() })
            }
        }
    }
}

@Composable
fun M1DiagnosticsScreen(
    dumpLines: Array<String>?,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    var includeKeys by remember { mutableStateOf(false) }

    // v2 semantic diagnosis (always computed - drives the summary cards).
    val diagnosis = remember(dumpLines) { M1Semantics.analyze(dumpLines) }

    // P18-M1.2 (goal item 3): the switch must DO what it says.
    //  OFF (default) -> sanitized v2 semantic report: contains NO key
    //                   material (formatReportV2 never prints keys).
    //  ON            -> detailed v1 report (per-block permission strings),
    //                   which DOES contain the stored keyA=/keyB= fields,
    //                   passed through sanitizeReport(..., true) so the
    //                   behavior is explicit and testable.
    val report = remember(diagnosis, includeKeys, dumpLines) {
        when {
            diagnosis == null -> null
            !includeKeys -> M1Semantics.formatReportV2(diagnosis)
            else -> {
                val v1 = M1Diagnostics.analyzeDump(dumpLines)
                v1?.let { M1Sanitizer.sanitizeReport(M1Diagnostics.formatReport(it), true) }
                    ?: M1Semantics.formatReportV2(diagnosis)
            }
        }
    }

    androidx.compose.material3.Scaffold(
        topBar = {
            MctTopAppBar(
                title = stringResource(R.string.m1_diagnostics_title),
                onBackClick = onBackClick
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .testTag("m1_diagnostics_screen"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (diagnosis == null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.m1_diagnostics_invalid_dump),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                return@Column
            }

            // --- summary cards ------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryCard("READ", diagnosis.readBlocks, Modifier.weight(1f))
                SummaryCard("NOT READ", diagnosis.notReadBlocks, Modifier.weight(1f))
                SummaryCard("UNKNOWN SECTORS", diagnosis.noKeySectors, Modifier.weight(1f))
                SummaryCard("AC-RESTRICTED", diagnosis.accessRestrictedSectors, Modifier.weight(1f))
            }

            // --- sanitization switch -------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.m1_diagnostics_include_keys),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = includeKeys,
                            onCheckedChange = { includeKeys = it },
                            modifier = Modifier.testTag("m1_include_keys_switch")
                        )
                    }
                    // P18-M1.2: honest warning exactly when keys are visible.
                    if (includeKeys) {
                        Text(
                            text = stringResource(R.string.m1_diagnostics_include_keys_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .testTag("m1_include_keys_warning")
                        )
                    }
                }
            }

            // --- report ---------------------------------------------------
            Card(modifier = Modifier
                .fillMaxWidth()
                .weight(1f)) {
                Column(
                    modifier = Modifier
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = report ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("m1_report_text")
                    )
                }
            }

            // --- share (sanitized unless explicitly opted in) --------------
            TextButton(
                onClick = {
                    val text = report ?: return@TextButton
                    val send = Intent(android.content.Intent.ACTION_SEND)
                    send.type = "text/plain"
                    send.putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(
                        Intent.createChooser(send, context.getString(R.string.m1_diagnostics_share))
                    )
                },
                modifier = Modifier.testTag("m1_share_button")
            ) {
                Text(stringResource(R.string.m1_diagnostics_share))
            }
        }
    }
}

@Composable
private fun SummaryCard(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
