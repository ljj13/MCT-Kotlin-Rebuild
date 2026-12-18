package de.syss.MifareClassicTool.editor.diff

import de.syss.MifareClassicTool.library.analysis.LocalFileAnalyzer
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
import de.syss.MifareClassicTool.library.files.DumpText
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * P24.2: one pure-Kotlin decoding path for Diff 2.0 and the analysis center.
 *
 * Text dumps are UTF-8 with an optional BOM. Standard MIFARE Classic dumps
 * (320 / 1024 / 2048 / 4096 bytes) are decoded into the exact same
 * `+Sector: n` / sixteen-byte-row representation used by the on-device
 * binary analyzer. Unsupported binary sizes fail explicitly instead of being
 * silently rendered as replacement characters.
 *
 * The object is Android-free so every rule can be covered by JVM tests.
 */
object DiffSourceLoader {
    val STANDARD_BINARY_SIZES: Set<Int> = setOf(320, 1024, 2048, 4096)

    /** Raised when bytes are known to be an MFD dump but do not have a standard capacity. */
    class UnsupportedBinaryCapacityException(val actualBytes: Int) : IllegalArgumentException(
        "Unsupported MFD binary capacity: $actualBytes bytes " +
            "(expected 320, 1024, 2048 or 4096)"
    )

    /**
     * Resolves the stored snapshot format exactly like [LocalFileAnalyzer]'s
     * consumers did: an explicit, recognised format wins; otherwise fall back
     * to the original filename extension.
     */
    fun resolveSnapshotFormat(formatName: String?, originalFileName: String?): SnapshotFormat {
        val declared = SnapshotFormat.fromName(formatName)
        if (declared != SnapshotFormat.UNKNOWN) return declared
        return SnapshotFormat.fromFileName(originalFileName)
    }

    /**
     * Decodes a standard MIFARE Classic binary dump. The resulting lines are
     * byte-for-byte identical to [LocalFileAnalyzer.binaryDumpLines].
     */
    @Throws(UnsupportedBinaryCapacityException::class)
    fun decodeBinary(bytes: ByteArray): Array<String> =
        LocalFileAnalyzer.binaryDumpLines(bytes)
            ?: throw UnsupportedBinaryCapacityException(bytes.size)

    /** Decodes UTF-8 dump text, always removing a single leading BOM if present. */
    fun decodeText(bytes: ByteArray, trimTrailingBlankLines: Boolean = false): Array<String> {
        val raw = String(bytes, StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .lines()
        if (!trimTrailingBlankLines) return raw.toTypedArray()
        var end = raw.size
        while (end > 0 && raw[end - 1].isBlank()) end--
        return raw.subList(0, end).toTypedArray()
    }

    /**
     * Decodes a local file chosen through SAF. The extension is a hint first;
     * when it is absent, the same conservative binary heuristics as the
     * analysis center are applied. Text is normalised without trailing blank
     * lines to preserve Diff 2.0's previous local-file behaviour.
     *
     * @throws UnsupportedBinaryCapacityException if the file is binary but
     *         its capacity is not one of [STANDARD_BINARY_SIZES].
     */
    @Throws(UnsupportedBinaryCapacityException::class)
    fun decodeLocalBytes(bytes: ByteArray, fileName: String? = null): Array<String> {
        if (looksLikeBinary(bytes, fileName)) return decodeBinary(bytes)
        return decodeText(bytes, trimTrailingBlankLines = true)
    }

    /**
     * Decodes snapshot text or MFD binary using the snapshot's stored format
     * and original filename. Snapshot text keeps `String.lines()` semantics
     * (including a possible trailing empty line) to match the analysis center.
     *
     * @throws UnsupportedBinaryCapacityException for binary snapshots whose
     *         payload is not a standard MIFARE Classic capacity.
     */
    @Throws(UnsupportedBinaryCapacityException::class)
    fun decodeSnapshot(
        bytes: ByteArray,
        formatName: String?,
        originalFileName: String? = null
    ): Array<String> {
        return when (resolveSnapshotFormat(formatName, originalFileName)) {
            SnapshotFormat.DUMP_BINARY -> decodeBinary(bytes)
            SnapshotFormat.DUMP_TEXT -> decodeText(bytes)
            SnapshotFormat.UNKNOWN -> {
                if (looksLikeBinary(bytes, originalFileName)) decodeBinary(bytes)
                else decodeText(bytes)
            }
        }
    }

    private fun looksLikeBinary(bytes: ByteArray, fileName: String?): Boolean {
        val lowerName = fileName?.lowercase().orEmpty()
        val binaryExtension = lowerName.endsWith(".mfd") || lowerName.endsWith(".bin")
        val hasBinaryContent = DumpText.isProbablyBinary(bytes) ||
            bytes.take(minOf(bytes.size, 4096)).any { it == 0.toByte() }
        // A standard-capacity payload containing invalid UTF-8 is a binary
        // dump whose SAF display name may have lost its extension. Valid text
        // dumps of the same length stay text.
        val standardButNotUtf8 = bytes.size in STANDARD_BINARY_SIZES && !isValidUtf8(bytes)
        return binaryExtension || hasBinaryContent || standardButNotUtf8
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { decoder.decode(ByteBuffer.wrap(bytes)) }.isSuccess
    }
}
