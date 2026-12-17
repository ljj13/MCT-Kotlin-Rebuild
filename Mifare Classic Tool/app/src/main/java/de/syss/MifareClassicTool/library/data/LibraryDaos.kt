package de.syss.MifareClassicTool.library.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 资料库列表页所需的聚合投影。
 *
 * `COUNT` / `SUM` 由 SQLite 完成，避免把全部历史快照实体加载到 Kotlin 后再分组。
 * 当前快照只连接一次并带 `cur_` 前缀映射为 [SnapshotEntity]。
 */
data class ActiveCardListProjection(
    @androidx.room.ColumnInfo(name = "card_id") val cardId: String,
    @androidx.room.ColumnInfo(name = "snapshot_count") val snapshotCount: Int,
    @androidx.room.ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @Embedded(prefix = "cur_") val currentSnapshot: SnapshotEntity?
)

data class TrashCardAggregate(
    @androidx.room.ColumnInfo(name = "card_id") val cardId: String,
    @androidx.room.ColumnInfo(name = "snapshot_count") val snapshotCount: Int,
    @androidx.room.ColumnInfo(name = "total_bytes") val totalBytes: Long
)

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY sort_order ASC, name ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY sort_order ASC, name ASC")
    suspend fun getAll(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun getById(id: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): FolderEntity?

    @Upsert
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun count(): Int
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun getById(id: String): TagEntity?

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): TagEntity?

    @Upsert
    suspend fun upsert(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface CardDao {
    /** 回收站之外的资料条目（默认视图）。 */
    @Query("SELECT * FROM cards WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeActive(): Flow<List<CardEntity>>

    /** 回收站内容。 */
    @Query("SELECT * FROM cards WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeTrash(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id = :id")
    fun observeById(id: String): Flow<CardEntity?>

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getById(id: String): CardEntity?

    @Query("SELECT * FROM cards WHERE deleted_at IS NULL")
    suspend fun getAllActive(): List<CardEntity>

    @Query("SELECT * FROM cards")
    suspend fun getAllIncludingDeleted(): List<CardEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(card: CardEntity)

    @Upsert
    suspend fun upsert(card: CardEntity)

    @Query(
        """
        UPDATE cards SET name = :name, notes = :notes, folder_id = :folderId,
            card_type = :cardType, sector_count = :sectorCount, updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: String,
        name: String,
        notes: String,
        folderId: String?,
        cardType: String,
        sectorCount: Int?,
        updatedAt: Long
    )

    /**
     * 仅改名并刷新更新时间。返回受影响行数（0 表示不存在、已进回收站或名称未变）。
     * 不读取/重写 notes、folder 等无关字段，避免并发批量操作之间产生丢失更新。
     */
    @Query("UPDATE cards SET name = :name, updated_at = :updatedAt WHERE id = :id AND deleted_at IS NULL AND name != :name")
    suspend fun renameActive(id: String, name: String, updatedAt: Long): Int

    @Query("UPDATE cards SET is_favorite = :favorite, updated_at = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, updatedAt: Long)

    @Query("UPDATE cards SET last_accessed_at = :at WHERE id = :id")
    suspend fun touch(id: String, at: Long)

    @Query("UPDATE cards SET current_snapshot_id = :snapshotId, updated_at = :updatedAt WHERE id = :id")
    suspend fun setCurrentSnapshot(id: String, snapshotId: String?, updatedAt: Long)

    @Query("UPDATE cards SET deleted_at = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deletePermanently(id: String)

    @Query("UPDATE cards SET last_backup_at = :at WHERE id IN (:ids)")
    suspend fun markBackedUp(ids: List<String>, at: Long)

    @Query("SELECT COUNT(*) FROM cards WHERE deleted_at IS NULL")
    suspend fun countActive(): Int
}

@Dao
interface SnapshotDao {
    @Query(
        """
        SELECT c.id AS card_id,
               COUNT(s.id) AS snapshot_count,
               COALESCE(SUM(s.size_bytes), 0) AS total_bytes,
               cur.id AS cur_id,
               cur.card_id AS cur_card_id,
               cur.created_at AS cur_created_at,
               cur.source AS cur_source,
               cur.note AS cur_note,
               cur.format AS cur_format,
               cur.size_bytes AS cur_size_bytes,
               cur.sha256 AS cur_sha256,
               cur.relative_path AS cur_relative_path,
               cur.diagnostic_summary AS cur_diagnostic_summary,
               cur.uid_digest AS cur_uid_digest,
               cur.sector_count AS cur_sector_count,
               cur.original_file_name AS cur_original_file_name
        FROM cards c
        LEFT JOIN snapshots s ON s.card_id = c.id
        LEFT JOIN snapshots cur ON cur.id = c.current_snapshot_id AND cur.card_id = c.id
        WHERE c.deleted_at IS NULL
        GROUP BY c.id, cur.id
        """
    )
    fun observeActiveSummaries(): Flow<List<ActiveCardListProjection>>

    @Query(
        """
        SELECT s.card_id AS card_id,
               COUNT(s.id) AS snapshot_count,
               COALESCE(SUM(s.size_bytes), 0) AS total_bytes
        FROM snapshots s
        INNER JOIN cards c ON c.id = s.card_id
        WHERE c.deleted_at IS NOT NULL
        GROUP BY s.card_id
        """
    )
    fun observeTrashAggregates(): Flow<List<TrashCardAggregate>>

    /** 只取路径列用于完整性扫描，避免把诊断摘要等大字段载入内存。 */
    @Query("SELECT relative_path FROM snapshots")
    suspend fun getAllRelativePaths(): List<String>

    @Query("SELECT * FROM snapshots WHERE card_id = :cardId ORDER BY created_at DESC")
    fun observeByCard(cardId: String): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots WHERE card_id = :cardId ORDER BY created_at DESC")
    suspend fun getByCard(cardId: String): List<SnapshotEntity>

    @Query("SELECT * FROM snapshots WHERE id = :id")
    suspend fun getById(id: String): SnapshotEntity?

    @Query("SELECT * FROM snapshots ORDER BY created_at DESC")
    suspend fun getAll(): List<SnapshotEntity>

    @Query("SELECT * FROM snapshots ORDER BY created_at DESC")
    fun observeAll(): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots WHERE card_id = :cardId AND sha256 = :sha LIMIT 1")
    suspend fun findByContent(cardId: String, sha: String): SnapshotEntity?

    @Query("SELECT COUNT(*) FROM snapshots WHERE card_id = :cardId")
    suspend fun countByCard(cardId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(snapshot: SnapshotEntity)

    @Query("DELETE FROM snapshots WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM snapshots WHERE card_id = :cardId")
    suspend fun deleteByCard(cardId: String)

    @Query("SELECT * FROM snapshots WHERE relative_path = :path LIMIT 1")
    suspend fun findByPath(path: String): SnapshotEntity?

    @Query("UPDATE snapshots SET note = :note WHERE id = :id")
    suspend fun updateNote(id: String, note: String)
}

@Dao
interface CardTagDao {
    @Query("SELECT tag_id FROM card_tag WHERE card_id = :cardId")
    suspend fun tagIdsForCard(cardId: String): List<String>

    @Query("SELECT card_id FROM card_tag WHERE tag_id = :tagId")
    suspend fun cardIdsForTag(tagId: String): List<String>

    @Query("SELECT * FROM card_tag")
    suspend fun all(): List<CardTagCrossRef>

    @Query("SELECT * FROM card_tag")
    fun observeAll(): Flow<List<CardTagCrossRef>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(ref: CardTagCrossRef)

    @Query("DELETE FROM card_tag WHERE card_id = :cardId AND tag_id = :tagId")
    suspend fun delete(cardId: String, tagId: String)

    @Query("DELETE FROM card_tag WHERE card_id = :cardId")
    suspend fun deleteForCard(cardId: String)
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM library_meta WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(meta: MetaEntity)

    @Query("SELECT * FROM library_meta")
    suspend fun all(): List<MetaEntity>
}
