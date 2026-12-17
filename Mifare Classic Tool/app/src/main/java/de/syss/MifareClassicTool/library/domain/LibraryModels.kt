package de.syss.MifareClassicTool.library.domain

import de.syss.MifareClassicTool.library.data.CardEntity
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import java.security.MessageDigest
import java.util.Locale

/**
 * 卡片类型。只在有充分证据时给出具体类型，缺证据一律 [UNKNOWN]。
 */
enum class CardType(val sectors: Int?, val blocks: Int?) {
    UNKNOWN(null, null),
    CLASSIC_MINI(5, 20),
    CLASSIC_1K(16, 64),
    CLASSIC_2K(32, 128),
    CLASSIC_4K(40, 256);

    val isKnown: Boolean get() = this != UNKNOWN

    /** 供 UI 展示的容量摘要，例如 "1K · 16 扇区 / 64 块"。 */
    fun capacitySummary(sectorCount: Int? = sectors): String {
        val s = sectorCount ?: sectors
        return when {
            s == null -> "类型未知"
            this == UNKNOWN -> "$s 扇区（类型未确认）"
            else -> "${label} · $s 扇区 / ${blocks} 块"
        }
    }

    val label: String
        get() = when (this) {
            UNKNOWN -> "未知卡型"
            CLASSIC_MINI -> "MIFARE Classic Mini"
            CLASSIC_1K -> "MIFARE Classic 1K"
            CLASSIC_2K -> "MIFARE Classic 2K"
            CLASSIC_4K -> "MIFARE Classic 4K"
        }

    companion object {
        fun fromName(name: String?): CardType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: UNKNOWN

        /** 由扇区数推断卡型：5/16/32/40 才有定论，其余一律未知。 */
        fun fromSectorCount(sectorCount: Int?): CardType = when (sectorCount) {
            5 -> CLASSIC_MINI
            16 -> CLASSIC_1K
            32 -> CLASSIC_2K
            40 -> CLASSIC_4K
            else -> UNKNOWN
        }
    }
}

/** 快照来源，用于时间线展示与审计。 */
enum class SnapshotSource(val label: String) {
    LIBRARY_CREATE("初始版本"),
    IMPORT_FILE("导入文件"),
    MIGRATION("旧文件迁移"),
    MANUAL_SNAPSHOT("手动快照"),
    SAVE_VERSION("保存新版本"),
    RESTORE("恢复历史版本")
}

/** 原始文件格式。 */
enum class SnapshotFormat(val extension: String) {
    DUMP_TEXT("dump"),
    DUMP_BINARY("mfd"),
    UNKNOWN("dat");

    companion object {
        fun fromName(name: String?): SnapshotFormat =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: UNKNOWN

        fun fromFileName(fileName: String?): SnapshotFormat {
            val lower = fileName?.lowercase(Locale.ROOT) ?: return UNKNOWN
            return when {
                lower.endsWith(".mfd") || lower.endsWith(".bin") -> DUMP_BINARY
                lower.endsWith(".dump") || lower.endsWith(".txt") -> DUMP_TEXT
                else -> UNKNOWN
            }
        }
    }
}

/** Dump 文本的纯函数解析工具（不触碰 Android / NFC）。 */
object DumpInspector {

    private val sectorHeader = Regex("^\\+Sector:\\s*(\\d{1,2})$")
    private val hexBlock = Regex("^\\*?[0-9A-Fa-f-]{32}\\*?$")

    /** 取出所有块行（不含扇区头 / 注释 / 纯 "+" 行）。 */
    fun blockLines(lines: List<String>): List<String> = lines.map { it.trim() }.filter { line ->
        line.isNotEmpty() &&
            !line.startsWith("+") &&
            !line.startsWith("#") &&
            !line.startsWith("//")
    }

    /** 扇区数：优先按 `+Sector: n` 头计数，否则按 4 块/扇区推算。 */
    fun sectorCount(lines: List<String>): Int? {
        val headers = lines.count { sectorHeader.matches(it.trim()) }
        if (headers > 0) return headers
        val blocks = blockLines(lines).count { hexBlock.matches(it) }
        return if (blocks > 0) blocks / 4 else null
    }

    /** 第一个块（Block 0）的十六进制内容，没有则返回 null。 */
    fun block0(lines: List<String>): String? =
        blockLines(lines).firstOrNull { hexBlock.matches(it) }?.trim()?.removePrefix("*")?.removeSuffix("*")

    /**
     * 从 Block 0 提取 UID 摘要。
     *
     * 4 字节 UID 时 BCC = XOR(uid[0..3])；7 字节 UID 时 BCC = XOR(uid[0..6])。
     * 两个校验都对不上就当"没有可信证据"，返回 null —— 绝不猜。
     */
    fun uidDigest(lines: List<String>): String? {
        val uidBytes = uidBytes(lines) ?: return null
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(uidBytes)
        val hex = "0123456789abcdef"
        val out = CharArray(digest.size * 2)
        var i = 0
        for (b in digest) {
            val v = b.toInt() and 0xFF
            out[i++] = hex[v ushr 4]
            out[i++] = hex[v and 0x0F]
        }
        return String(out)
    }

    fun uidBytes(lines: List<String>): ByteArray? {
        val hex = block0(lines)?.replace("-", "") ?: return null
        if (hex.length < 10 || hex.length % 2 != 0) return null
        val bytes = runCatching {
            ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull() ?: return null

        fun xor(range: IntRange): Byte {
            var v = 0
            for (i in range) v = v xor bytes[i].toInt()
            return v.toByte()
        }

        return when {
            bytes.size >= 5 && bytes[4] == xor(0..3) -> bytes.copyOfRange(0, 4)
            bytes.size >= 8 && bytes[7] == xor(0..6) -> bytes.copyOfRange(0, 7)
            else -> null
        }
    }

    /** 默认展示用掩码；无证据时返回 null，由 UI 显示"未知"。 */
    fun maskedUid(lines: List<String>): String? = if (uidBytes(lines) == null) null else "•• •• •• ••"

    /** 判断文本是否像 MCT 的 Dump 文本格式。 */
    fun looksLikeDumpText(lines: List<String>): Boolean {
        val blocks = blockLines(lines).count { hexBlock.matches(it) }
        return blocks >= 4
    }
}

/** 快照诊断摘要（存进 snapshots.diagnostic_summary）。 */
data class SnapshotSummary(
    val totalBlocks: Int,
    val readBlocks: Int,
    val notReadBlocks: Int,
    val noKeySectors: Int,
    val accessRestrictedSectors: Int,
    val invalidAcSectors: Int,
    val valueBlocks: Int,
    val sectors: Int
) {
    fun compact(): String =
        "$sectors 扇区 · 已读 $readBlocks/$totalBlocks 块 · 无密钥 $noKeySectors · 受限 $accessRestrictedSectors · 非法 AC $invalidAcSectors · 值块 $valueBlocks"
}

/** 列表项：卡片 + 关联信息，供过滤 / 排序 / 展示使用。 */
data class CardListItem(
    val card: CardEntity,
    val tags: List<String> = emptyList(),
    val folderName: String? = null,
    val snapshotCount: Int = 0,
    val currentSnapshot: SnapshotEntity? = null,
    /** 该资料全部快照占用的逻辑容量（字节），用于容量排序与统计。 */
    val totalBytes: Long = 0,
    /** 当前版本的格式；没有可识别版本时为 null。 */
    val fileType: SnapshotFormat? = null,
    /** 数据库有记录但磁盘文件缺失的快照数量。 */
    val missingCount: Int = 0
) {
    val latestTimestamp: Long get() = currentSnapshot?.createdAt ?: card.updatedAt
}

/** 分组筛选：全部 / 仅未分组 / 指定分组。 */
sealed interface FolderFilter {
    data object All : FolderFilter
    data object Unfiled : FolderFilter
    data class Only(val folderId: String) : FolderFilter
}

enum class CardSort(val label: String) {
    UPDATED_DESC("最近修改"),
    CREATED_DESC("创建时间"),
    ACCESSED_DESC("最近访问"),
    NAME_ASC("名称 A→Z"),
    NAME_DESC("名称 Z→A"),
    SIZE_DESC("容量从大到小"),
    SIZE_ASC("容量从小到大"),
    TYPE_ASC("文件类型 A→Z"),
    UPDATED_ASC("最早修改")
}

/** 高级筛选：按全部快照逻辑容量分档，避免把不同单位的口径混在一起。 */
enum class SizeFilter(val label: String, val minBytes: Long, val maxBytes: Long?) {
    ANY("任意容量", 0L, null),
    TINY("小于 4 KB", 0L, 4_096L - 1),
    SMALL("4 KB – 64 KB", 4_096L, 65_536L - 1),
    MEDIUM("64 KB – 1 MB", 65_536L, 1_048_576L - 1),
    LARGE("1 MB 及以上", 1_048_576L, null);

    fun matches(bytes: Long): Boolean = bytes >= minBytes && (maxBytes == null || bytes <= maxBytes)
}

/** 高级筛选：按资料最近修改时间分档。 */
enum class DateFilter(val label: String, val windowMs: Long?) {
    ANY("任意时间", null),
    LAST_DAY("最近 24 小时", 24L * 60 * 60 * 1000),
    LAST_WEEK("最近 7 天", 7L * 24 * 60 * 60 * 1000),
    LAST_MONTH("最近 30 天", 30L * 24 * 60 * 60 * 1000),
    LAST_QUARTER("最近 90 天", 90L * 24 * 60 * 60 * 1000);

    fun matches(timestamp: Long, now: Long): Boolean =
        windowMs == null || (timestamp <= now && timestamp >= now - windowMs)
}

/** 组合筛选条件。 */
data class LibraryFilter(
    val query: String = "",
    val tagIds: Set<String> = emptySet(),
    val folder: FolderFilter = FolderFilter.All,
    val cardType: CardType? = null,
    val favoritesOnly: Boolean = false,
    val includeTrash: Boolean = false,
    val sort: CardSort = CardSort.UPDATED_DESC,
    /** true 时标签必须全部命中（AND），false 保持旧版“任一命中”。 */
    val tagMatchAll: Boolean = false,
    val fileType: SnapshotFormat? = null,
    val sizeFilter: SizeFilter = SizeFilter.ANY,
    val dateFilter: DateFilter = DateFilter.ANY
) {
    val isActive: Boolean
        get() = query.isNotBlank() || tagIds.isNotEmpty() || folder != FolderFilter.All ||
            cardType != null || favoritesOnly || fileType != null ||
            sizeFilter != SizeFilter.ANY || dateFilter != DateFilter.ANY

    fun cleared(): LibraryFilter = LibraryFilter(sort = sort)

    /** 高级条件数量（不含搜索词与排序），用于工具栏角标。 */
    val activeConditionCount: Int
        get() = listOf(
            tagIds.isNotEmpty(), folder != FolderFilter.All, cardType != null, favoritesOnly,
            fileType != null, sizeFilter != SizeFilter.ANY, dateFilter != DateFilter.ANY
        ).count { it }
}

/**
 * 纯函数过滤 + 排序，便于 JVM 单测；数据量是"个人卡包"级别（几十到几百条），
 * 元数据在内存里过滤完全够用，敏感内容不参与搜索。
 */
object LibraryQuery {

    fun apply(
        items: List<CardListItem>,
        filter: LibraryFilter,
        now: Long = System.currentTimeMillis()
    ): List<CardListItem> {
        val q = filter.query.trim().lowercase(Locale.ROOT)
        val filtered = items.filter { item ->
            val card = item.card
            val inTrash = card.deletedAt != null
            if (filter.includeTrash != inTrash) return@filter false
            if (filter.favoritesOnly && !card.isFavorite) return@filter false
            if (filter.cardType != null && CardType.fromName(card.cardType) != filter.cardType) return@filter false
            when (val f = filter.folder) {
                FolderFilter.All -> Unit
                FolderFilter.Unfiled -> if (card.folderId != null) return@filter false
                is FolderFilter.Only -> if (card.folderId != f.folderId) return@filter false
            }
            if (filter.tagIds.isNotEmpty()) {
                val lowered = item.tags.map { it.lowercase(Locale.ROOT) }
                val wanted = filter.tagIds.map { it.lowercase(Locale.ROOT) }
                val matched = if (filter.tagMatchAll) wanted.all { it in lowered }
                else wanted.any { it in lowered }
                if (!matched) return@filter false
            }
            if (filter.fileType != null && item.fileType != filter.fileType) return@filter false
            if (!filter.sizeFilter.matches(item.totalBytes)) return@filter false
            if (!filter.dateFilter.matches(card.updatedAt, now)) return@filter false
            if (q.isNotEmpty()) {
                // 只搜索用户可见的元数据；绝不读取或索引密钥/UID/块内容。
                val hit = card.name.lowercase(Locale.ROOT).contains(q) ||
                    card.notes.lowercase(Locale.ROOT).contains(q) ||
                    item.folderName.orEmpty().lowercase(Locale.ROOT).contains(q) ||
                    item.tags.any { it.lowercase(Locale.ROOT).contains(q) } ||
                    (item.fileType != null && item.fileType.name.lowercase(Locale.ROOT).contains(q))
                if (!hit) return@filter false
            }
            true
        }
        return when (filter.sort) {
            CardSort.UPDATED_DESC -> filtered.sortedByDescending { it.card.updatedAt }
            CardSort.CREATED_DESC -> filtered.sortedByDescending { it.card.createdAt }
            CardSort.ACCESSED_DESC -> filtered.sortedByDescending { it.card.lastAccessedAt ?: 0L }
            CardSort.NAME_ASC -> filtered.sortedBy { it.card.name.lowercase(Locale.ROOT) }
            CardSort.NAME_DESC -> filtered.sortedByDescending { it.card.name.lowercase(Locale.ROOT) }
            CardSort.SIZE_DESC -> filtered.sortedWith(compareByDescending<CardListItem> { it.totalBytes }.thenBy { it.card.name.lowercase(Locale.ROOT) })
            CardSort.SIZE_ASC -> filtered.sortedWith(compareBy<CardListItem> { it.totalBytes }.thenBy { it.card.name.lowercase(Locale.ROOT) })
            CardSort.TYPE_ASC -> filtered.sortedWith(compareBy<CardListItem> { it.fileType?.name ?: "\uFFFF" }.thenBy { it.card.name.lowercase(Locale.ROOT) })
            CardSort.UPDATED_ASC -> filtered.sortedBy { it.card.updatedAt }
        }
    }
}

/** 记录写入后返回的结果，供 UI 提示。 */
sealed interface SnapshotWriteResult {
    data class Created(val snapshot: SnapshotEntity) : SnapshotWriteResult
    data class Duplicate(val existing: SnapshotEntity) : SnapshotWriteResult
    data class Failed(val reason: String) : SnapshotWriteResult
}
