package de.syss.MifareClassicTool.library.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 卡片资料库的 Room 实体定义。
 *
 * 设计约束（P20.1）：
 * - 卡片条目用稳定的内部 UUID 标识，**不使用 UID 作为身份**；相同 UID 只作为提示，
 *   相同文件哈希只能证明内容一致，不能证明是同一张实体卡。
 * - 数据库只保存元数据与文件引用，原始 Dump 内容一律落在应用私有目录，避免把
 *   卡片内容 / 密钥在库里重复存储。
 * - 历史快照不可变：任何"保存"都会新增一行快照，从不原地覆盖。
 */

/** 分组（文件夹）。name 唯一，重复创建由仓库层做 get-or-create。 */
@Entity(
    tableName = "folders",
    indices = [Index(value = ["name"], unique = true)]
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/** 自定义标签。 */
@Entity(
    tableName = "tags",
    indices = [Index(value = ["name"], unique = true)]
)
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** ARGB 颜色，0 表示使用主题色。 */
    val color: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/**
 * 卡片资料条目。
 *
 * `deletedAt != null` 表示在回收站中（软删除），只有用户显式"彻底删除"才会真正移除行。
 */
@Entity(
    tableName = "cards",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = SET_NULL
        )
    ],
    indices = [
        Index("folder_id"),
        Index("deleted_at"),
        Index("updated_at"),
        Index("name"),
        Index("current_snapshot_id")
    ]
)
data class CardEntity(
    @PrimaryKey val id: String,
    val name: String,
    val notes: String = "",
    @ColumnInfo(name = "folder_id") val folderId: String? = null,
    /** [de.syss.MifareClassicTool.library.domain.CardType] 的枚举名。 */
    @ColumnInfo(name = "card_type") val cardType: String = "UNKNOWN",
    @ColumnInfo(name = "sector_count") val sectorCount: Int? = null,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_accessed_at") val lastAccessedAt: Long? = null,
    /** 当前快照的 id；没有外键，避免 cards / snapshots 互相依赖导致建表顺序问题。 */
    @ColumnInfo(name = "current_snapshot_id") val currentSnapshotId: String? = null,
    /** 非空表示在回收站，值为删除时间。 */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** UID 的 SHA-256 摘要（只作提示，不参与身份判定）。 */
    @ColumnInfo(name = "uid_digest") val uidDigest: String? = null,
    /** 从旧文件体系迁入时的原始路径，仅作溯源展示。 */
    @ColumnInfo(name = "legacy_path") val legacyPath: String? = null,
    /** 最近一次被纳入加密备份的时间（P20.6）。 */
    @ColumnInfo(name = "last_backup_at") val lastBackupAt: Long? = null
)

/** 不可变的历史快照。 */
@Entity(
    tableName = "snapshots",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["card_id"],
            onDelete = CASCADE
        )
    ],
    indices = [Index("card_id"), Index("sha256"), Index("created_at")]
)
data class SnapshotEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** [de.syss.MifareClassicTool.library.domain.SnapshotSource] 的枚举名。 */
    val source: String,
    val note: String = "",
    /** [de.syss.MifareClassicTool.library.domain.SnapshotFormat] 的枚举名。 */
    val format: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val sha256: String,
    /** 相对 filesDir/library 的路径，例如 `snapshots/<cardId>/<snapId>.dump`。 */
    @ColumnInfo(name = "relative_path") val relativePath: String,
    /** 结构化诊断摘要（JSON），由 M1Semantics 生成，缺失时为空。 */
    @ColumnInfo(name = "diagnostic_summary") val diagnosticSummary: String? = null,
    @ColumnInfo(name = "uid_digest") val uidDigest: String? = null,
    @ColumnInfo(name = "sector_count") val sectorCount: Int? = null,
    @ColumnInfo(name = "original_file_name") val originalFileName: String? = null
)

/** 卡片 ↔ 标签多对多。 */
@Entity(
    tableName = "card_tag",
    primaryKeys = ["card_id", "tag_id"],
    foreignKeys = [
        ForeignKey(entity = CardEntity::class, parentColumns = ["id"], childColumns = ["card_id"], onDelete = CASCADE),
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tag_id"], onDelete = CASCADE)
    ],
    indices = [Index("tag_id")]
)
data class CardTagCrossRef(
    @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "tag_id") val tagId: String
)

/** 键值元数据（库自述信息、备份格式描述等）。 */
@Entity(tableName = "library_meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String
)
