/*
 * P18-M1.1: Sensitive-data sanitizer for M1 reports (goal constraint #5).
 *
 * Diagnostic and diff reports are SHAREABLE by default, so they must not
 * leak credential material:
 *   - Key A / Key B (12 hex chars each in every sector trailer)
 *   - any UID-like material (the analyzer works on dumps, which contain no
 *     UID at all - enforced by NOT printing anything outside block data)
 *
 * The user must explicitly opt in (per report) before keys are embedded in
 * an EXPORTED file. The UI default is sanitized=true.
 *
 * Note on what is safe: access conditions, GPB, block data and value blocks
 * are card CONTENT (what the report is about) and stay in the report. Keys
 * are CREDENTIALS used to obtain the content - they are removed by default.
 */

package de.syss.MifareClassicTool

object M1Sanitizer {

    /** Mask used in place of key material (12 chars, like one key). */
    const val KEY_MASK = "XXXXXXXXXXXX"

    private val sectorHeaderRegex = Regex("^\\+Sector: ([0-9]{1,2})$")
    private val trailerHexRegex = Regex("^[0-9A-Fa-f-]{32}\\*?$")

    /**
     * Sanitize an M1 report text: replace key A/B fields with the mask unless
     * includeKeys is explicitly true.
     *
     * Implementation: line-level rewrite of "keyA=<12hex>" / "keyB=<12hex>"
     * fields produced by report formatters, so both M1Diagnostics.formatReport
     * and the v2 formatter are covered without duplicating logic.
     */
    fun sanitizeReport(report: String, includeKeys: Boolean): String {
        if (includeKeys) return report
        return report.lines().joinToString("\n") { sanitizeLine(it) }
    }

    fun sanitizeLine(line: String): String {
        if (!line.contains("keyA=") && !line.contains("keyB=")) return line
        var out = maskField(line, "keyA=")
        out = maskField(out, "keyB=")
        return out
    }

    /**
     * Sanitize a raw dump before sharing: every readable sector trailer has
     * its key A (chars 0..11) and key B (chars 20..31) masked; the access
     * bytes + GPB (chars 12..19) and all data blocks are kept untouched.
     *
     * Lines keep their original length and stay hex-structured; the mask char
     * 'X' is intentionally outside the hex alphabet and therefore visible to
     * any consumer, while Common.isValidDump(..., ignoreAsterisk=false) will
     * (correctly) refuse the masked dump as a data source - a masked dump is
     * for HUMAN review, never for re-import as a dataset.
     *
     * Trailer detection: position-based (Nth block after the sector header,
     * 4 or 16 depending on the sector index), the same rule the MCT editor
     * and reader use; a line that LOOKS like a trailer (trailerHexRegex) but
     * sits at a data position is masked ONLY if the previous line was the
     * sector's trailer candidate at the wrong position - not the case here,
     * so data blocks are never touched.
     */
    fun sanitizeDump(dumpLines: Array<String>): Array<String> {
        val out = arrayOfNulls<String>(dumpLines.size)
        var currentSector = -1
        var blocksSinceHeader = 0
        for (i in dumpLines.indices) {
            val line = dumpLines[i]
            val header = sectorHeaderRegex.matchEntire(line.trim())
            if (header != null) {
                currentSector = header.groupValues[1].toInt()
                blocksSinceHeader = 0
                out[i] = line
                continue
            }
            if (line.length != 32 &&
                !(line.length == 33 && line.endsWith("*"))
            ) {
                // "*No keys found or dead sector" or any marker line: nothing
                // to mask. Position counter resets: such a marker replaces a
                // whole sector.
                out[i] = line
                blocksSinceHeader = 0
                continue
            }
            val hex = if (line.length == 33) line.dropLast(1) else line
            val blocksPerSector = if (currentSector >= 32) 16 else 4
            val isTrailerPosition = blocksSinceHeader == blocksPerSector - 1
            out[i] = if (isTrailerPosition &&
                trailerHexRegex.matches(line) &&
                !hex.equals(MCReader.NO_DATA, true)
            ) {
                KEY_MASK + hex.substring(12, 20) + KEY_MASK
            } else {
                line
            }
            blocksSinceHeader++
        }
        @Suppress("UNCHECKED_CAST")
        return out as Array<String>
    }

    private fun maskField(line: String, field: String): String {
        val idx = line.indexOf(field)
        if (idx < 0) return line
        val start = idx + field.length
        val end = start + 12
        if (end > line.length) return line
        return line.substring(0, start) + KEY_MASK + line.substring(end)
    }
}
