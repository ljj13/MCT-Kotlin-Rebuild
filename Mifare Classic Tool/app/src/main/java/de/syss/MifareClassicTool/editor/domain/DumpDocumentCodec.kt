package de.syss.MifareClassicTool.editor.domain

/**
 * MCT dump 文本格式的无损解析 / 序列化（P21.1）。
 *
 * 格式约束与 `Common.isValidDump()` 保持一致：
 * - 扇区头 `+Sector: <0..39>`（每个扇区出现一次）
 * - 扇区 0..31 每扇区 4 个块，32..39 每扇区 16 个块
 * - 数据行：32 个十六进制字符
 * - `*` 开头的行：该扇区未读取（保留原文，序列化时原样写回）
 *
 * 与旧解析器的差别：本实现**不**把未读取 / 不可解析的内容当成 0x00，
 * 无法解析的数据行以 UNREAD 状态保留原始文本，避免"渲染即填充"。
 */
object DumpDocumentCodec {

    private val HEADER = Regex("^\\+Sector: *(\\d{1,2})$")
    private val HEX_LINE = Regex("^[0-9A-Fa-f]{32}$")

    fun parse(lines: Array<String>?): EditorDocument {
        val issues = mutableListOf<EditorIssue>()
        if (lines == null || lines.isEmpty()) {
            return EditorDocument(
                sectors = emptyList(),
                issues = listOf(EditorIssue(EditorIssue.Severity.BLOCKING, "文件内容为空")),
                wellFormed = false
            )
        }

        val sectors = mutableListOf<EditorSector>()
        var hasOpaque = false
        var ordinal = 0
        var index = 0
        var wellFormed = true

        while (index < lines.size) {
            val raw = lines[index]
            val line = raw.trim()
            if (line.isEmpty()) {
                index++
                continue
            }
            val header = HEADER.matchEntire(line)
            if (header == null) {
                issues += EditorIssue(EditorIssue.Severity.BLOCKING, "第 ${index + 1} 行不是合法的扇区头：$line")
                wellFormed = false
                index++
                continue
            }
            val sectorNumber = header.groupValues[1].toInt()
            if (sectorNumber > 39) {
                issues += EditorIssue(EditorIssue.Severity.BLOCKING, "扇区号越界：$sectorNumber", sectorNumber)
                wellFormed = false
            }
            if (sectors.any { it.number == sectorNumber }) {
                issues += EditorIssue(EditorIssue.Severity.BLOCKING, "扇区 $sectorNumber 重复出现", sectorNumber)
                wellFormed = false
            }
            index++

            val expectedBlocks = if (sectorNumber >= 32) 16 else 4

            // 未读扇区：`*` 行
            if (index < lines.size && lines[index].trim().startsWith("*")) {
                val errorLine = lines[index]
                index++
                sectors += EditorSector(
                    number = sectorNumber,
                    status = EditorSectorStatus.UNREAD,
                    blocks = buildUnreadBlocks(sectorNumber, expectedBlocks) { ordinal++ },
                    errorLine = errorLine
                )
                continue
            }

            val blocks = mutableListOf<EditorBlock>()
            var readCount = 0
            for (blockInSector in 0 until expectedBlocks) {
                if (index >= lines.size) {
                    issues += EditorIssue(
                        EditorIssue.Severity.BLOCKING,
                        "扇区 $sectorNumber 缺少第 $blockInSector 块（文件被截断）",
                        sectorNumber,
                        blockInSector
                    )
                    wellFormed = false
                    break
                }
                val blockLine = lines[index].trim()
                if (blockLine.startsWith("+Sector:")) break
                index++
                if (HEX_LINE.matches(blockLine)) {
                    val bytes = hexToBytes(blockLine)
                    blocks += EditorBlock(
                        ordinal = ordinal++,
                        sectorNumber = sectorNumber,
                        blockInSector = blockInSector,
                        status = EditorBlockStatus.READ,
                        originalBytes = bytes,
                        currentBytes = bytes.copyOf()
                    )
                    readCount++
                } else {
                    hasOpaque = true
                    wellFormed = false
                    issues += EditorIssue(
                        EditorIssue.Severity.WARNING,
                        "扇区 $sectorNumber 第 $blockInSector 块内容无法解析，已原样保留且只读：$blockLine",
                        sectorNumber,
                        blockInSector
                    )
                    blocks += EditorBlock(
                        ordinal = ordinal++,
                        sectorNumber = sectorNumber,
                        blockInSector = blockInSector,
                        status = EditorBlockStatus.UNREAD,
                        originalBytes = null,
                        currentBytes = null
                    )
                }
            }
            val status = when {
                readCount == expectedBlocks -> EditorSectorStatus.READ
                readCount == 0 -> EditorSectorStatus.UNREAD
                else -> EditorSectorStatus.PARTIAL
            }
            sectors += EditorSector(sectorNumber, status, blocks, null)
        }

        // 未读扇区的原始文本需要保留，否则序列化会丢失 `*` 行内容
        return EditorDocument(
            sectors = sectors,
            issues = issues,
            wellFormed = wellFormed,
            hasOpaqueData = hasOpaque
        )
    }

    private inline fun buildUnreadBlocks(
        sectorNumber: Int,
        expectedBlocks: Int,
        nextOrdinal: () -> Int
    ): List<EditorBlock> = (0 until expectedBlocks).map { blockInSector ->
        EditorBlock(
            ordinal = nextOrdinal(),
            sectorNumber = sectorNumber,
            blockInSector = blockInSector,
            status = EditorBlockStatus.UNREAD,
            originalBytes = null,
            currentBytes = null
        )
    }

    fun serialize(document: EditorDocument): Array<String> {
        val out = ArrayList<String>(document.sectors.size * 5)
        for (sector in document.sectors) {
            out += "+Sector: " + sector.number
            if (sector.status == EditorSectorStatus.UNREAD && sector.errorLine != null) {
                out += sector.errorLine
                continue
            }
            for (block in sector.blocks) {
                val bytes = block.currentBytes
                out += if (bytes != null && bytes.size == EditorBlock.BLOCK_SIZE) {
                    bytesToHex(bytes)
                } else {
                    // 无法解析的块：保持只读占位，绝不写成 32 个 0
                    "*Unknown content (not editable)"
                }
            }
        }
        return out.toTypedArray()
    }

    fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            out[i] = (((hi shl 4) or lo) and 0xFF).toByte()
        }
        return out
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_DIGITS[v ushr 4]).append(HEX_DIGITS[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX_DIGITS = "0123456789ABCDEF"

    /** 单个十六进制片段校验（编辑器输入框使用）。 */
    fun isValidHexNibble(text: String): Boolean =
        text.isNotEmpty() && text.all { Character.digit(it, 16) >= 0 }

    fun parseHexOrNull(text: String): ByteArray? {
        val clean = text.trim().replace(" ", "").replace("\n", "")
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        if (!isValidHexNibble(clean)) return null
        return hexToBytes(clean)
    }
}
