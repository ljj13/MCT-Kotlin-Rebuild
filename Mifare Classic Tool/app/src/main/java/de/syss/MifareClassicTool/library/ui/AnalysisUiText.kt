package de.syss.MifareClassicTool.library.ui

import android.content.Context
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.domain.EditorCardKind
import de.syss.MifareClassicTool.library.analysis.AnalysisAnomaly
import de.syss.MifareClassicTool.library.analysis.EvidenceKind
import de.syss.MifareClassicTool.library.analysis.FileAnalysis
import de.syss.MifareClassicTool.library.analysis.FileHealth
import de.syss.MifareClassicTool.library.analysis.FormatCheckStatus
import de.syss.MifareClassicTool.library.analysis.LocalFileFormat

/**
 * P24.6: the analysis domain keeps stable, test-facing labels; presentation layers
 * map them to locale resources so English UI never exposes hard-coded Chinese.
 */
internal fun Context.analysisHealthLabel(health: FileHealth): String {
    val id = when (health) {
        FileHealth.HEALTHY -> R.string.p24_health_healthy
        FileHealth.PARTIAL_EVIDENCE -> R.string.p24_health_partial
        FileHealth.ATTENTION -> R.string.p24_health_attention
        FileHealth.INVALID_FORMAT -> R.string.p24_health_invalid
        FileHealth.UNVERIFIED_FORMAT -> R.string.p24_health_unverified
    }
    val value = resources.getString(id)
    return value
}

internal fun Context.analysisFormatLabel(format: LocalFileFormat): String = resources.getString(
    when (format) {
        LocalFileFormat.MCT_DUMP_TEXT -> R.string.p24_format_dump_text
        LocalFileFormat.MFD_BINARY -> R.string.p24_format_mfd_binary
        LocalFileFormat.UNKNOWN -> R.string.p24_format_unknown
    }
)

internal fun Context.analysisEvidenceLabel(kind: EvidenceKind): String = resources.getString(
    when (kind) {
        EvidenceKind.READ -> R.string.p24_evidence_read
        EvidenceKind.UNREAD -> R.string.p24_evidence_unread
        EvidenceKind.UNKNOWN -> R.string.p24_evidence_unknown
        EvidenceKind.ANOMALY -> R.string.p24_evidence_anomaly
    }
)

internal fun Context.analysisFormatMessage(analysis: FileAnalysis): String = when {
    analysis.format == LocalFileFormat.MFD_BINARY &&
        analysis.formatCheck.status == FormatCheckStatus.UNVERIFIED ->
        resources.getString(R.string.p24_format_msg_binary)
    analysis.format == LocalFileFormat.UNKNOWN &&
        analysis.formatCheck.status == FormatCheckStatus.UNVERIFIED ->
        resources.getString(R.string.p24_format_msg_unknown)
    else -> resources.getString(
        when (analysis.formatCheck.status) {
            FormatCheckStatus.VALID -> R.string.p24_format_msg_valid
            FormatCheckStatus.WARNINGS -> R.string.p24_format_msg_warnings
            FormatCheckStatus.INVALID -> R.string.p24_format_msg_invalid
            FormatCheckStatus.UNVERIFIED -> R.string.p24_format_msg_unverified
        }
    )
}

internal fun Context.analysisCardKindLabel(analysis: FileAnalysis): String = when {
    analysis.format == LocalFileFormat.MFD_BINARY -> resources.getString(R.string.p24_card_kind_binary)
    analysis.format == LocalFileFormat.UNKNOWN -> resources.getString(R.string.p24_card_kind_unverified)
    else -> {
        val kind = analysis.structure?.cardKind
        when {
            kind == null -> analysis.cardKindLabel
            kind == EditorCardKind.UNKNOWN -> resources.getString(R.string.p24_card_kind_unknown)
            else -> kind.label
        }
    }
}

internal fun Context.analysisAnomalyLabel(issue: AnalysisAnomaly): String {
    val location = if (issue.sector != null) {
        "S%02d".format(issue.sector) + (issue.blockInSector?.let { " B$it" } ?: "")
    } else {
        resources.getString(R.string.p22_global)
    }
    return resources.getString(
        when (issue.code) {
            "STRUCTURE_INCOMPLETE" -> R.string.p24_anomaly_incomplete_location
            "BLOCK_UNPARSABLE" -> R.string.p24_anomaly_unparsable_location
            "INVALID_ACCESS_CONDITIONS" -> R.string.p24_anomaly_invalid_ac_location
            else -> R.string.p24_anomaly_generic_location
        },
        location
    )
}

internal fun Context.analysisStructureNotes(notes: List<String>): List<String> = notes.mapNotNull { note ->
    when {
        note == "AC 非法" -> resources.getString(R.string.p24_structure_note_invalid_ac)
        note == "无密钥 / 死扇区" -> resources.getString(R.string.p24_structure_note_no_key)
        note == "AC 证实受限" -> resources.getString(R.string.p24_structure_note_restricted_ac)
        note.startsWith("值块 ") -> note.removePrefix("值块 ").trim().toIntOrNull()?.let {
            resources.getString(R.string.p24_structure_note_value_blocks, it)
        }
        else -> null
    }
}
