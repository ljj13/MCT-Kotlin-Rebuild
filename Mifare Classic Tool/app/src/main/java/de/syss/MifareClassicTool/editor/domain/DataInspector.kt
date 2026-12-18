package de.syss.MifareClassicTool.editor.domain

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * P21.1 通用数据解释器（Data Inspector）。
 *
 * 只对当前选区字节做通用数值/文本解释（HEX / ASCII / Binary / 整数 / UTF-8），
 * 不推测任何字段的 MIFARE 业务含义。
 *
 * 规则：
 *  - 选区长度不足所需字节数时返回 null + 原因（"需要 N 字节"），绝不补零；
 *  - 选区包含被遮蔽（敏感）字节时，依赖这些字节的解释返回 null + 原因（"含已遮蔽字节"）；
 *  - UTF-8 解码严格校验，非法序列返回 null + 原因，不做替换字符兜底。
 */
object DataInspector {

    const val MAX_INSPECT_BYTES = 64

    /** P24.6 UI maps this code to locale resources without changing legacy test-facing text. */
    enum class UnavailableReason { INSUFFICIENT_BYTES, MASKED, NO_DATA, INVALID_UTF8 }

    /** 单个解释字段。value 为 null 时 unavailableReason 说明不可解释的原因。 */
    data class Field(
        val label: String,
        val value: String?,
        val unavailableReason: String? = null,
        val unavailableReasonCode: UnavailableReason? = null
    )

    data class Inspection(
        val byteLength: Int,
        val hex: String,
        val spacedHex: String,
        val ascii: String,
        val binary: String,
        val fields: List<Field>,
        val maskedIndices: Set<Int>,
        val truncated: Boolean = false
    ) {
        /** 可复制的纯文本解释结果（敏感字节保持遮蔽状态）。 */
        fun toText(): String {
            val sb = StringBuilder()
            sb.appendLine("长度: $byteLength 字节" + if (truncated) "（仅解释前 $MAX_INSPECT_BYTES 字节）" else "")
            sb.appendLine("HEX: $spacedHex")
            sb.appendLine("ASCII: $ascii")
            sb.appendLine("Binary: $binary")
            for (f in fields) {
                sb.appendLine("${f.label}: ${f.value ?: "不可解释（${f.unavailableReason ?: "数据不足"}）"}")
            }
            return sb.toString().trimEnd()
        }
    }

    /**
     * @param bytes 选区字节（最多解释前 [MAX_INSPECT_BYTES] 字节）
     * @param masked 与 [bytes] 等长的遮蔽标记；null 表示无遮蔽
     */
    fun inspect(bytes: ByteArray, masked: BooleanArray? = null): Inspection {
        require(masked == null || masked.size == bytes.size) { "masked 长度必须与 bytes 一致" }
        val limit = minOf(bytes.size, MAX_INSPECT_BYTES)
        val data = bytes.copyOfRange(0, limit)
        val mask = BooleanArray(limit) { masked?.get(it) ?: false }
        val maskedSet = mask.indices.filter { mask[it] }.toSet()

        val hex = StringBuilder(limit * 3)
        val spaced = StringBuilder(limit * 4)
        val ascii = StringBuilder(limit)
        val binary = StringBuilder(limit * 10)
        for (i in 0 until limit) {
            if (i > 0) {
                spaced.append(' ')
                binary.append(' ')
            }
            if (mask[i]) {
                hex.append("**")
                spaced.append("**")
                ascii.append('*')
                binary.append("********")
            } else {
                val b = data[i].toInt() and 0xFF
                val hexByte = b.toString(16).uppercase().padStart(2, '0')
                hex.append(hexByte)
                spaced.append(hexByte)
                ascii.append(if (b in 32..126) b.toChar() else '.')
                binary.append(b.toString(2).padStart(8, '0'))
            }
        }
        return Inspection(
            byteLength = limit,
            hex = hex.toString(),
            spacedHex = spaced.toString(),
            ascii = ascii.toString(),
            binary = binary.toString(),
            fields = fields(data, mask),
            maskedIndices = maskedSet,
            truncated = bytes.size > MAX_INSPECT_BYTES
        )
    }

    private fun fields(data: ByteArray, mask: BooleanArray): List<Field> {
        val out = ArrayList<Field>(15)
        out += uint(1, data, mask, signed = false, label = "UInt8")
        out += uint(1, data, mask, signed = true, label = "Int8")
        for (endian in listOf("LE", "BE")) {
            val big = endian == "BE"
            out += uint(2, data, mask, signed = false, label = "UInt16", bigEndian = big, suffix = " $endian")
            out += uint(2, data, mask, signed = true, label = "Int16", bigEndian = big, suffix = " $endian")
        }
        for (endian in listOf("LE", "BE")) {
            val big = endian == "BE"
            out += uint(4, data, mask, signed = false, label = "UInt32", bigEndian = big, suffix = " $endian")
            out += uint(4, data, mask, signed = true, label = "Int32", bigEndian = big, suffix = " $endian")
        }
        for (endian in listOf("LE", "BE")) {
            val big = endian == "BE"
            out += uint(8, data, mask, signed = false, label = "UInt64", bigEndian = big, suffix = " $endian")
            out += uint(8, data, mask, signed = true, label = "Int64", bigEndian = big, suffix = " $endian")
        }
        out += utf8Field(data, mask)
        return out
    }

    private fun uint(
        size: Int,
        data: ByteArray,
        mask: BooleanArray,
        signed: Boolean,
        label: String,
        bigEndian: Boolean = false,
        suffix: String = ""
    ): Field {
        val fullLabel = label + suffix
        if (data.size < size) {
            return Field(
                fullLabel,
                null,
                "需要 $size 字节，当前 ${data.size} 字节",
                UnavailableReason.INSUFFICIENT_BYTES
            )
        }
        for (i in 0 until size) {
            if (mask[i]) return Field(fullLabel, null, "含已遮蔽字节", UnavailableReason.MASKED)
        }
        var acc = 0L
        for (i in 0 until size) {
            val b = data[i].toLong() and 0xFFL
            acc = if (bigEndian) (acc shl 8) or b else acc or (b shl (8 * i))
        }
        val text = when {
            signed -> when (size) {
                1 -> acc.toByte().toString()
                2 -> acc.toShort().toString()
                4 -> acc.toInt().toString()
                else -> acc.toString()
            }
            else -> if (size == 8) java.lang.Long.toUnsignedString(acc) else acc.toString()
        }
        return Field(fullLabel, text)
    }

    private fun utf8Field(data: ByteArray, mask: BooleanArray): Field {
        if (data.isEmpty()) return Field("UTF-8", null, "无数据", UnavailableReason.NO_DATA)
        if (mask.any { it }) return Field("UTF-8", null, "含已遮蔽字节", UnavailableReason.MASKED)
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = decoder.decode(ByteBuffer.wrap(data)).toString()
            Field("UTF-8", text)
        } catch (e: CharacterCodingException) {
            Field("UTF-8", null, "非法 UTF-8 序列", UnavailableReason.INVALID_UTF8)
        }
    }

    // ------------------------------------------------------------------
    // 敏感区域判定（编辑器中默认遮蔽的字节）
    // ------------------------------------------------------------------

    /**
     * 敏感字节：扇区 trailer 的 Key A（0..5）/ Key B（10..15），
     * 以及厂商块（扇区 0 块 0）的 UID/BCC（0..4）。
     * 访问条件位（6..9）、GPB（9）与普通数据字节不视为敏感。
     */
    fun isSensitiveByte(block: EditorBlock, byteInBlock: Int): Boolean {
        if (block.isTrailer) {
            return byteInBlock in 0..5 || byteInBlock in 10..15
        }
        if (block.isManufacturer) {
            return byteInBlock in 0..4
        }
        return false
    }

    /** 生成与 bytes 等长的遮蔽标记（缺省遮蔽敏感字节）。 */
    fun sensitiveMask(block: EditorBlock, bytes: ByteArray): BooleanArray =
        BooleanArray(bytes.size) { isSensitiveByte(block, it) }

    /** 选区各字节的默认遮蔽标记（按块逐字节计算）。 */
    fun sensitiveMask(document: EditorDocument, start: Int, end: Int): BooleanArray {
        val size = (end - start + 1).coerceAtLeast(0)
        return BooleanArray(size) { offset ->
            val position = start + offset
            val block = document.blocks.getOrNull(EditorPosition.ordinalOf(position))
            val sensitive = block != null && block.isRead &&
                isSensitiveByte(block, EditorPosition.byteOf(position))
            sensitive
        }
    }
}
