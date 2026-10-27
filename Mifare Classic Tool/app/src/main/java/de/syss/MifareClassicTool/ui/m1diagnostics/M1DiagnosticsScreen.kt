/*
 * P18-M1.4: M1 Diagnostics screen (Compose, read-only), productized.
 *
 * Shows the semantic v2 diagnosis of the dump passed via Intent extra
 * EXTRA_M1_DIAG_DUMP (same format DumpEditor consumes: "+Sector: N" + hex
 * lines). Two views:
 *   - Card overview: capacity guess, masked UID, evidence-based counters.
 *   - Per-sector detail: expandable list with per-block evidence, AC
 *     permission explanations and sanitized block hex.
 *
 * Sharing/report export is SANITIZED BY DEFAULT (no Key A/B); the user must
 * flip "include keys" explicitly to embed key material in an export. The
 * switch is never persisted (a screen recreation resets it to OFF - the safe
 * direction).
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import de.syss.MifareClassicTool.Activities.BasicActivity
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.M1Diagnostics
import de.syss.MifareClassicTool.M1Sanitizer
import de.syss.MifareClassicTool.M1Semantics
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.MctTopAppBar

/** Intent extra carrying the dump (StringArray), same contract as DumpEditor. */
const val EXTRA_M1_DIAG_DUMP = "de.syss.MifareClassicTool.M1_DIAG_DUMP"

/**
 * P18-M1.7 offline acceptance entry: set to a synthetic 1K/4K dump to open
 * the diagnostics screen without any NFC hardware. Nothing in the app ever
 * sends this extra, so production surfaces are unaffected; it exists for
 * manual/emulator instrumentation and the instrumentation tests.
 */
const val EXTRA_M1_DIAG_TEST_SAMPLE = "de.syss.MifareClassicTool.extra_test_sample"

/**
 * Synthetic 1K dump used with [EXTRA_M1_DIAG_TEST_SAMPLE]: transport
 * sector, one B-only sector, one never sector, one value-block sector.
 * All data is fabricated - no real card material.
 */
private fun buildSyntheticSample(): Array<String> = arrayOf(
    "+Sector: 0",
    "01020304AABBCCDDEEFF001122334455",
    "00000000000000000000000000000000",
    "00000000000000000000000000000000",
    "A1A1A1A1A1A1FF078069B2B2B2B2B2B2",
    "+Sector: 1",
    "00000000000000000000000000000000",
    "--------------------------------",
    "00000000000000000000000000000000",
    "A1A1A1A1A1A10F00FF69B2B2B2B2B2B2",
    "+Sector: 2",
    "00000000000000000000000000000000",
    "00000000000000000000000000000000",
    "00000000000000000000000000000000",
    "A1A1A1A1A1A100000069B2B2B2B2B2B2",
    "+Sector: 3",
    "640000009BFFFFFF6400000000FF00FF",
    "00000000000000000000000000000000",
    "00000000000000000000000000000000",
    "A1A1A1A1A1A1FF078069B2B2B2B2B2B2"
)

/**
 * Self-contained Compose activity shell. Hosted as a plain Activity so the
 * DumpEditor menu can launch it without touching the navigation graph.
 */
class M1DiagnosticsActivity : BasicActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val dump = intent?.getStringArrayExtra(EXTRA_M1_DIAG_DUMP)
            ?: intent?.getStringArrayExtra("de.syss.MifareClassicTool.Activity.DUMP")
            ?: intent?.getStringArrayExtra(EXTRA_M1_DIAG_TEST_SAMPLE)
        setContent {
            de.syss.MifareClassicTool.ui.theme.MctTheme {
                M1DiagnosticsScreen(dumpLines = dump, onBackClick = { finish() })
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Derived view data (pure functions of the dump lines - no NFC, no I/O)
// ---------------------------------------------------------------------------

/** Card-level overview derived from the v2 diagnosis + block 0. */
private data class CardOverview(
    val uidMasked: String?,
    val capacityGuess: String,
    val sectorCount: Int,
    val blockCount: Int,
    val readBlocks: Int,
    val notReadBlocks: Int,
    val unknownEvidenceBlocks: Int,
    val acRestrictedSectors: Int,
    val invalidAcSectors: Int,
    val valueBlocks: Int
)

/**
 * Guess the capacity from the sectors present.
 * 4K: sectors 0..39 (32x4-block + 8x16-block). 2K: 0..31 (all 4-block).
 * 1K: 0..15. Mini: 0..4. Reported as a guess, never a fact: a truncated
 * dump looks like a smaller card.
 */
private fun capacityGuessOf(diagnosis: de.syss.MifareClassicTool.M1DiagnosisV2): String =
    when {
        diagnosis.sectors.any { it.sectorIndex >= 32 } -> "4K"
        diagnosis.sectors.size > 16 -> "2K"
        diagnosis.sectors.size == 16 -> "1K"
        else -> "<1K (Mini?)"
    }

/** Mask a UID hex string: show first 2 and last 2 chars only. */
private fun maskUid(uidHex: String): String =
    if (uidHex.length <= 4) "XX…XX" else uidHex.take(2) + "…" + uidHex.takeLast(2)

/**
 * UID as stored in block 0 (first 8 hex chars = 4-byte UID, the common case).
 * Longer UIDs (7/10 byte, CL2/CL3) span more of block 0 but the first 4 bytes
 * are always the UID prefix. Returns null when block 0 was not read.
 */
private fun uidFromDump(diagnosis: de.syss.MifareClassicTool.M1DiagnosisV2): String? {
    val s0 = diagnosis.sectors.firstOrNull { it.sectorIndex == 0 } ?: return null
    val b0 = s0.blocks.firstOrNull()?.hex ?: return null
    return b0.take(8)
}

private fun buildOverview(
    diagnosis: de.syss.MifareClassicTool.M1DiagnosisV2,
    dumpLines: Array<String>?
): CardOverview {
    val unknownEvidence = diagnosis.sectors.sumOf { s ->
        s.blocks.count { it.status == de.syss.MifareClassicTool.BlockReadStatus.SECTOR_NO_KEY }
    }
    val totalBlocks = diagnosis.sectors.sumOf { s ->
        if (s.noKeyAuthenticated) 0 else s.blocks.size + 1
    }
    return CardOverview(
        uidMasked = uidFromDump(diagnosis)?.let(::maskUid),
        capacityGuess = capacityGuessOf(diagnosis),
        sectorCount = diagnosis.sectors.size,
        blockCount = totalBlocks,
        readBlocks = diagnosis.readBlocks,
        notReadBlocks = diagnosis.notReadBlocks,
        unknownEvidenceBlocks = unknownEvidence,
        acRestrictedSectors = diagnosis.accessRestrictedSectors,
        invalidAcSectors = diagnosis.invalidAcSectors,
        valueBlocks = diagnosis.valueBlocks
    )
}

// ---------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------

@Composable
fun M1DiagnosticsScreen(
    dumpLines: Array<String>?,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    var includeKeys by remember { mutableStateOf(false) }
    // P18-M1.4: per-sector expansion survives configuration changes. Keys
    // visibility deliberately does NOT (safe default on recreation).
    var expandedSectors by rememberSaveable { mutableStateOf(setOf<Int>()) }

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
        if (diagnosis == null) {
            Card(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.m1_diagnostics_invalid_dump),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            return@Scaffold
        }

        val overview = remember(diagnosis) { buildOverview(diagnosis, dumpLines) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp)
                .testTag("m1_diagnostics_screen"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // --- card overview -------------------------------------------
            item(key = "overview") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.m1_diagnostics_card_overview),
                            style = MaterialTheme.typography.titleSmall
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_uid),
                            overview.uidMasked
                                ?: stringResource(R.string.m1_diagnostics_sector_unknown)
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_capacity),
                            overview.capacityGuess + " (" + stringResource(
                                R.string.m1_diagnostics_guessed_from_dump
                            ) + ")"
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_sectors_blocks),
                            "${overview.sectorCount} / ${overview.blockCount}"
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_read_not_read),
                            "${overview.readBlocks} / ${overview.notReadBlocks}"
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_ac_restricted),
                            overview.acRestrictedSectors.toString()
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_invalid_ac),
                            overview.invalidAcSectors.toString()
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_unknown_sectors),
                            overview.unknownEvidenceBlocks.toString()
                        )
                        OverviewRow(
                            stringResource(R.string.m1_diagnostics_value_blocks),
                            overview.valueBlocks.toString()
                        )
                    }
                }
            }

            // --- sanitization switch --------------------------------------
            item(key = "switch") {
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
            }

            // --- per-sector detail ----------------------------------------
            item(key = "sector_list_header") {
                Text(
                    text = stringResource(R.string.m1_diagnostics_sector_details),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(diagnosis.sectors, key = { it.sectorIndex }) { sector ->
                SectorCard(
                    sector = sector,
                    includeKeys = includeKeys,
                    expanded = expandedSectors.contains(sector.sectorIndex),
                    onToggle = {
                        expandedSectors = if (expandedSectors.contains(sector.sectorIndex)) {
                            expandedSectors - sector.sectorIndex
                        } else {
                            expandedSectors + sector.sectorIndex
                        }
                    }
                )
            }

            // --- textual report + share ------------------------------------
            item(key = "report") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = report ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.testTag("m1_report_text")
                        )
                        TextButton(
                            onClick = {
                                val text = report ?: return@TextButton
                                val send = Intent(android.content.Intent.ACTION_SEND)
                                send.type = "text/plain"
                                send.putExtra(Intent.EXTRA_TEXT, text)
                                context.startActivity(
                                    Intent.createChooser(
                                        send,
                                        context.getString(R.string.m1_diagnostics_share)
                                    )
                                )
                            },
                            modifier = Modifier.testTag("m1_share_button")
                        ) {
                            Text(stringResource(R.string.m1_diagnostics_share))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun SectorCard(
    sector: de.syss.MifareClassicTool.M1SectorV2,
    includeKeys: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sector_card_${sector.sectorIndex}"),
        colors = CardDefaults.cardColors(
            containerColor = when {
                sector.notReadAttribution ==
                    de.syss.MifareClassicTool.NotReadAttribution.CONFIRMED_BY_AC ->
                    MaterialTheme.colorScheme.errorContainer
                sector.noKeyAuthenticated -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        onClick = onToggle
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Verdict line - same semantics as the v2 text report.
            val verdict = when {
                sector.noKeyAuthenticated ->
                    stringResource(R.string.m1_diagnostics_sector_unknown)
                sector.trailerStatus == de.syss.MifareClassicTool.BlockReadStatus.BLOCK_NOT_READ ->
                    stringResource(R.string.m1_diagnostics_sector_partial)
                !sector.acValid ->
                    stringResource(R.string.m1_diagnostics_sector_invalid_ac)
                sector.notReadAttribution ==
                    de.syss.MifareClassicTool.NotReadAttribution.CONFIRMED_BY_AC ->
                    stringResource(R.string.m1_diagnostics_sector_restricted)
                sector.notReadAttribution ==
                    de.syss.MifareClassicTool.NotReadAttribution.UNKNOWN_CAUSE ->
                    stringResource(R.string.m1_diagnostics_sector_cause_unknown)
                else -> stringResource(R.string.m1_diagnostics_sector_ok)
            }
            Text(
                text = "S%02d  %s".format(sector.sectorIndex, verdict),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("sector_verdict_${sector.sectorIndex}")
            )
            if (expanded) {
                val acMatrix = sector.accessBytes?.let {
                    Common.acBytesToACMatrix(Common.hex2Bytes(it))
                }
                for (b in sector.blocks) {
                    val status = when (b.status) {
                        de.syss.MifareClassicTool.BlockReadStatus.READ -> "READ"
                        de.syss.MifareClassicTool.BlockReadStatus.BLOCK_NOT_READ -> "NOT READ"
                        de.syss.MifareClassicTool.BlockReadStatus.SECTOR_NO_KEY -> "UNKNOWN"
                    }
                    val perm = if (
                        b.status == de.syss.MifareClassicTool.BlockReadStatus.READ &&
                        acMatrix != null
                    ) {
                        val g = M1Semantics.acGroupIndex(sector.sectorIndex, b.blockIndex)
                        M1Diagnostics.describeDataBlockPermissions(
                            acMatrix[0][g], acMatrix[1][g], acMatrix[2][g]
                        )
                    } else {
                        "-"
                    }
                    val valueTxt = b.value?.let { " value=${it.value}@${it.addr}" } ?: ""
                    Text(
                        text = "  B%02d %s  %s%s".format(b.blockIndex, status, perm, valueTxt),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                // Trailer line + hex (masked unless keys explicitly included).
                val trailerIdx = sector.blocks.size
                val trailerStatus = when (sector.trailerStatus) {
                    de.syss.MifareClassicTool.BlockReadStatus.READ -> "READ"
                    de.syss.MifareClassicTool.BlockReadStatus.BLOCK_NOT_READ -> "NOT READ"
                    de.syss.MifareClassicTool.BlockReadStatus.SECTOR_NO_KEY -> "UNKNOWN"
                }
                val kb = acMatrix?.let {
                    val g = M1Semantics.acGroupIndex(sector.sectorIndex, trailerIdx)
                    Common.isKeyBReadable(it[0][g], it[1][g], it[2][g]).toString()
                } ?: "?"
                Text(
                    text = "  B%02d %s  AC=%s keyBReadable=%s".format(
                        trailerIdx, trailerStatus,
                        sector.accessBytes ?: "------", kb
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                if (sector.trailerStatus ==
                    de.syss.MifareClassicTool.BlockReadStatus.READ
                ) {
                    Text(
                        text = "  trailer: " + (sector.accessBytes ?: "------"),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
                sector.valueBlocks.forEach { (blockIndex, vb) ->
                    Text(
                        text = "  B%02d value=%d addr=%d".format(
                            blockIndex, vb.value, vb.addr
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}
