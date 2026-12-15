package de.syss.MifareClassicTool.editor.domain

/**
 * P21.1 编辑器领域模型。
 *
 * 关键不变量（与 P21 规格一致）：
 * - [EditorBlock.originalBytes] / [EditorBlock.currentBytes] 只在 [EditorBlockStatus.READ] 时非空；
 *   未读取的块**没有**字节数组，绝不填充 0x00。
 * - 实际存在的数据块即使全为 0x00，也与「未知 / 未读取」严格区分。
 * - 文档一旦解析完成即不可变；每次编辑生成新文档（copy-on-write），便于撤销与 Compose 状态比较。
 */

/** 块读取状态。READ 表示 dump 中确实存在该块的 32 个十六进制字符。 */
enum class EditorBlockStatus { READ, UNREAD }

/** 扇区状态：全部块已读 / 部分已读 / 完全未读（dump 中以 `*` 行表示）。 */
enum class EditorSectorStatus { READ, PARTIAL, UNREAD }

/** 卡片结构类型；仅在结构自洽时推断，否则为 UNKNOWN。 */
enum class EditorCardKind(val label: String, val sectorCount: Int, val totalBlocks: Int) {
    MINI("MIFARE Classic Mini (0.3K)", 5, 20),
    CLASSIC_1K("MIFARE Classic 1K", 16, 64),
    CLASSIC_2K("MIFARE Classic 2K", 32, 128),
    CLASSIC_4K("MIFARE Classic 4K", 40, 256),
    UNKNOWN("未知 / 不完整结构", 0, 0);

    companion object {
        /** 按已出现的扇区号推断；不完整的 dump 不得强行判定卡型。 */
        fun guess(sectorNumbers: Collection<Int>, completeSectors: Boolean): EditorCardKind {
            if (sectorNumbers.isEmpty() || !completeSectors) return UNKNOWN
            val max = sectorNumbers.max()
            val min = sectorNumbers.min()
            return when {
                min == 0 && max == 4 && sectorNumbers.size == 5 -> MINI
                min == 0 && max == 15 && sectorNumbers.size == 16 -> CLASSIC_1K
                min == 0 && max == 31 && sectorNumbers.size == 32 -> CLASSIC_2K
                min == 0 && max == 39 && sectorNumbers.size == 40 -> CLASSIC_4K
                else -> UNKNOWN
            }
        }
    }
}

/** 一个 16 字节块。UNREAD 时两个数组均为 null。 */
class EditorBlock(
    val ordinal: Int,
    val sectorNumber: Int,
    val blockInSector: Int,
    val status: EditorBlockStatus,
    val originalBytes: ByteArray?,
    val currentBytes: ByteArray?
) {
    val isRead: Boolean get() = status == EditorBlockStatus.READ
    val isModified: Boolean
        get() = originalBytes != null && currentBytes != null && !originalBytes.contentEquals(currentBytes)

    /** 该块在卡内的线性块号（M1 布局：扇区 0..31 每扇区 4 块，32..39 每扇区 16 块）。 */
    val cardBlockIndex: Int
        get() = if (sectorNumber < 32) sectorNumber * 4 + blockInSector
        else 128 + (sectorNumber - 32) * 16 + blockInSector

    fun currentByteOrNull(offset: Int): Byte? =
        if (offset in 0 until BLOCK_SIZE) currentBytes?.get(offset) else null

    fun originalByteOrNull(offset: Int): Byte? =
        if (offset in 0 until BLOCK_SIZE) originalBytes?.get(offset) else null

    /** 该块是否为扇区 trailer（每扇区最后一块）。 */
    val isTrailer: Boolean
        get() = if (sectorNumber < 32) blockInSector == 3 else blockInSector == 15

    /** 厂商块（扇区 0 第 0 块）只读：UID / BCC / SAK / ATQA 属于卡片身份。 */
    val isManufacturer: Boolean get() = sectorNumber == 0 && blockInSector == 0

    override fun toString(): String =
        "EditorBlock(#$cardBlockIndex sector=$sectorNumber/$blockInSector $status" +
            (if (isModified) " modified" else "") + ")"

    companion object {
        const val BLOCK_SIZE = 16
    }
}

/** 一个扇区（存在于 dump 中的扇区才会出现在文档里）。 */
class EditorSector(
    val number: Int,
    val status: EditorSectorStatus,
    val blocks: List<EditorBlock>,
    /** dump 中该扇区原样的错误行（例如 `*No keys found or dead sector`），无则 null。 */
    val errorLine: String?
) {
    val blockCount: Int get() = blocks.size
    val readBlockCount: Int get() = blocks.count { it.isRead }
    val modifiedBlockCount: Int get() = blocks.count { it.isModified }
}

/** 解析 / 编辑过程中发现的问题。BLOCKING 会阻止保存。 */
data class EditorIssue(
    val severity: Severity,
    val message: String,
    val sectorNumber: Int? = null,
    val blockInSector: Int? = null
) {
    enum class Severity { BLOCKING, WARNING }
}

/** 校验结果。 */
class EditorValidationResult(val issues: List<EditorIssue>) {
    val blocking: List<EditorIssue> get() = issues.filter { it.severity == EditorIssue.Severity.BLOCKING }
    val warnings: List<EditorIssue> get() = issues.filter { it.severity == EditorIssue.Severity.WARNING }
    val isSavable: Boolean get() = blocking.isEmpty()

    companion object {
        val OK = EditorValidationResult(emptyList())
    }
}

/**
 * 不可变编辑文档。
 *
 * [blocks] 按 dump 中出现顺序展开，仅包含实际出现在文件中的扇区；
 * `ordinal` 即该数组下标，等价于「逻辑位置 / 16」。
 */
class EditorDocument(
    val sectors: List<EditorSector>,
    val issues: List<EditorIssue> = emptyList(),
    /** 文件是否为合法 MCT dump（块数、字符集、长度全部通过）。 */
    val wellFormed: Boolean = true,
    /** 原文件是否包含无法解析的字符（如 `-`）；这类内容只读保留。 */
    val hasOpaqueData: Boolean = false
) {
    val blocks: List<EditorBlock> = sectors.flatMap { it.blocks }

    val cardKind: EditorCardKind by lazy {
        val complete = sectors.all { it.status == EditorSectorStatus.READ }
        EditorCardKind.guess(sectors.map { it.number }, complete)
    }

    val readBlockCount: Int get() = blocks.count { it.isRead }
    val unreadBlockCount: Int get() = blocks.size - readBlockCount
    val modifiedBlockCount: Int get() = blocks.count { it.isModified }
    val hasModifications: Boolean get() = blocks.any { it.isModified }

    fun blockAt(ordinal: Int): EditorBlock? = blocks.getOrNull(ordinal)

    fun sectorOf(sectorNumber: Int): EditorSector? = sectors.firstOrNull { it.number == sectorNumber }

    /** 逻辑位置 → 绝对导出字节偏移（块号 * 16 + 块内偏移），用于跳转与搜索定位。 */
    fun exportOffsetOf(ordinal: Int, byteInBlock: Int): Int = ordinal * EditorBlock.BLOCK_SIZE + byteInBlock

    /** 文档内容签名：只有「已读取块」参与比较，未读块不参与。 */
    fun contentEquals(other: EditorDocument): Boolean {
        if (blocks.size != other.blocks.size) return false
        for (i in blocks.indices) {
            val a = blocks[i]
            val b = other.blocks[i]
            if (a.status != b.status) return false
            val ab = a.currentBytes
            val bb = b.currentBytes
            if (ab == null || bb == null) {
                if (ab != null || bb != null) return false
            } else if (!ab.contentEquals(bb)) {
                return false
            }
        }
        return true
    }

    /** 以当前内容生成 MCT dump 行，用于保存、诊断与 Diff。 */
    fun toLines(): Array<String> = DumpDocumentCodec.serialize(this)
}

/** 逻辑位置：ordinal * 16 + byteInBlock，便于区间运算。 */
object EditorPosition {
    fun pack(ordinal: Int, byteInBlock: Int): Int = ordinal * EditorBlock.BLOCK_SIZE + byteInBlock
    fun ordinalOf(position: Int): Int = position / EditorBlock.BLOCK_SIZE
    fun byteOf(position: Int): Int = position % EditorBlock.BLOCK_SIZE
}

/** 选区（起止有序，闭区间）。 */
data class EditorSelection(val start: Int, val end: Int) {
    val first: Int get() = minOf(start, end)
    val last: Int get() = maxOf(start, end)
    val length: Int get() = last - first + 1

    fun contains(position: Int): Boolean = position in first..last

    fun single(): Boolean = first == last

    companion object {
        fun of(ordinal: Int, byteInBlock: Int): EditorSelection {
            val p = EditorPosition.pack(ordinal, byteInBlock)
            return EditorSelection(p, p)
        }

        fun range(a: Int, b: Int): EditorSelection = EditorSelection(minOf(a, b), maxOf(a, b))
    }
}

/** 单字节变更（撤销 / 重做的原子单位）。 */
data class EditorByteChange(
    val position: Int,
    val before: Byte,
    val after: Byte
)

/** 一次逻辑编辑事务；[changes] 为按位置升序的非空列表。 */
data class EditorEdit(
    val label: String,
    val changes: List<EditorByteChange>
) {
    val size: Int get() = changes.size
}
