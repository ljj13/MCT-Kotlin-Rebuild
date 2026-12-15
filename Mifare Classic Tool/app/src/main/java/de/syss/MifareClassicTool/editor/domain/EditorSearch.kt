package de.syss.MifareClassicTool.editor.domain

/** 搜索模式。 */
enum class SearchMode { HEX, ASCII }

/** 一处命中：position 为逻辑位置（ordinal*16+byteInBlock）。 */
data class SearchHit(val position: Int, val length: Int)

class SearchResult(
    val hits: List<SearchHit>,
    val error: String? = null
) {
    val isEmpty: Boolean get() = hits.isEmpty()
}

/**
 * P21.6：本地文档搜索。
 *
 * 只在已读取块内匹配，未读取 / 不可解析的块不参与（不会被当成 0x00），
 * 因此不会跨越未知数据产生虚假命中。匹配不跨块。
 */
object EditorSearch {

    fun search(document: EditorDocument, query: String, mode: SearchMode): SearchResult {
        if (query.isEmpty()) return SearchResult(emptyList(), "请输入搜索内容")
        val needle = when (mode) {
            SearchMode.HEX -> {
                val clean = query.replace(" ", "").replace("\n", "")
                when {
                    clean.isEmpty() -> return SearchResult(emptyList(), "请输入十六进制内容")
                    clean.length % 2 != 0 -> return SearchResult(emptyList(), "十六进制内容必须是偶数个字符")
                    !DumpDocumentCodec.isValidHexNibble(clean) ->
                        return SearchResult(emptyList(), "包含非法的十六进制字符")
                    else -> DumpDocumentCodec.hexToBytes(clean)
                }
            }
            SearchMode.ASCII -> {
                val bytes = ByteArray(query.length)
                query.forEachIndexed { i, c ->
                    if (c.code > 0xFF) return SearchResult(emptyList(), "仅支持单字节字符（0x00-0xFF）")
                    bytes[i] = c.code.toByte()
                }
                bytes
            }
        }
        if (needle.isEmpty()) return SearchResult(emptyList(), "请输入搜索内容")
        if (needle.size > EditorBlock.BLOCK_SIZE) {
            return SearchResult(emptyList(), "搜索内容不能超过 ${EditorBlock.BLOCK_SIZE} 字节（不跨块匹配）")
        }

        val hits = ArrayList<SearchHit>()
        for (block in document.blocks) {
            val bytes = block.currentBytes ?: continue
            var start = 0
            while (start <= bytes.size - needle.size) {
                var matched = true
                for (i in needle.indices) {
                    if (bytes[start + i] != needle[i]) {
                        matched = false
                        break
                    }
                }
                if (matched) {
                    hits += SearchHit(EditorPosition.pack(block.ordinal, start), needle.size)
                    start += 1
                } else {
                    start += 1
                }
            }
        }
        return SearchResult(hits)
    }
}

/** 选区数据解释。 */
data class DataInterpretation(
    val hex: String,
    val spacedHex: String,
    val ascii: String,
    val binary: String,
    val unsigned8: Int?,
    val signed8: Int?,
    val unsigned16: Int?,
    val signed16: Int?,
    val unsigned32: Long?,
    val signed32: Int?,
    val byteLength: Int
)

/**
 * P21.6：通用数据解释面板。
 *
 * 仅做通用格式展示（HEX / ASCII / 二进制 / 有符号与无符号整数），
 * 不推断门禁、余额、身份等业务字段含义，也不提供任何模板化改写。
 */
object EditorInterpreter {

    fun interpret(bytes: ByteArray, bigEndian: Boolean = false): DataInterpretation {
        val hex = DumpDocumentCodec.bytesToHex(bytes)
        val spaced = hex.chunked(2).joinToString(" ")
        val ascii = buildString {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append(if (v in 0x20..0x7E) v.toChar() else '.')
            }
        }
        val binary = bytes.joinToString(" ") { b ->
            (b.toInt() and 0xFF).toString(2).padStart(8, '0')
        }
        fun u8() = if (bytes.isNotEmpty()) bytes[0].toInt() and 0xFF else null
        fun i8() = if (bytes.isNotEmpty()) bytes[0].toInt() else null
        fun u16(): Int? {
            if (bytes.size < 2) return null
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            return if (bigEndian) (a shl 8) or b else (b shl 8) or a
        }
        fun i16(): Int? = u16()?.let { if (it >= 0x8000) it - 0x10000 else it }
        fun u32(): Long? {
            if (bytes.size < 4) return null
            var value = 0L
            val order = if (bigEndian) 0..3 else 3 downTo 0
            for (i in order) {
                value = (value shl 8) or (bytes[i].toLong() and 0xFF)
            }
            return value
        }
        fun i32(): Int? = u32()?.let { if (it >= 0x80000000L) (it - 0x100000000L).toInt() else it.toInt() }
        return DataInterpretation(
            hex = hex,
            spacedHex = spaced,
            ascii = ascii,
            binary = binary,
            unsigned8 = u8(),
            signed8 = i8(),
            unsigned16 = u16(),
            signed16 = i16(),
            unsigned32 = u32(),
            signed32 = i32(),
            byteLength = bytes.size
        )
    }
}
