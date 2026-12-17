package de.syss.MifareClassicTool.library.data

import android.content.Context
import androidx.room.withTransaction
import de.syss.MifareClassicTool.library.domain.CardListItem
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.DumpInspector
import de.syss.MifareClassicTool.library.domain.SnapshotFormat
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import de.syss.MifareClassicTool.library.analysis.BatchHealthItem
import de.syss.MifareClassicTool.library.analysis.DuplicateDetector
import de.syss.MifareClassicTool.library.analysis.DuplicateGroup
import de.syss.MifareClassicTool.library.analysis.FileIntegrityEvaluator
import de.syss.MifareClassicTool.library.analysis.FileNamePolicy
import de.syss.MifareClassicTool.library.analysis.HashOccurrence
import de.syss.MifareClassicTool.library.analysis.HistoryTrend
import de.syss.MifareClassicTool.library.analysis.IntegrityStatus
import de.syss.MifareClassicTool.library.analysis.LocalFileAnalyzer
import de.syss.MifareClassicTool.library.analysis.NotesBatchMode
import de.syss.MifareClassicTool.library.analysis.NotesBatchPlanner
import de.syss.MifareClassicTool.library.analysis.SnapshotIntegrity
import de.syss.MifareClassicTool.library.analysis.TagBatchMode
import de.syss.MifareClassicTool.library.analysis.TagBatchPlanner
import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.DumpText
import de.syss.MifareClassicTool.library.files.Hashing
import de.syss.MifareClassicTool.library.files.LibraryPaths
import de.syss.MifareClassicTool.library.files.SnapshotAnalyzer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * 资料库仓库层。
 *
 * 事务边界：数据库事务只覆盖 SQL；文件写入走 [AtomicFileStore] 的"原子写 + 失败回滚"，
 * 两者无法组成一个真正的跨介质事务，因此约定：
 * 1. 先写文件（原子），成功后在同一数据库事务里插入快照行；
 * 2. 插入失败 → 回滚事务并删除刚写入的文件；
 * 3. 删除时先删数据库行，提交后再删文件；删不掉的文件由 [findOrphanFiles] 检测，
 *    交由用户显式清理，绝不静默删除。
 */
class LibraryRepository(
    private val context: Context,
    private val db: LibraryDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    private val cards = db.cardDao()
    private val snapshots = db.snapshotDao()
    private val tags = db.tagDao()
    private val folders = db.folderDao()
    private val crossRefs = db.cardTagDao()
    private val meta = db.metaDao()

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 列表页数据流：卡片 + 标签名 + 分组名 + 快照数 + 当前快照。 */
    fun observeItems(): Flow<List<CardListItem>> = combine(
        cards.observeActive(),
        snapshots.observeActiveSummaries(),
        tags.observeAll(),
        folders.observeAll(),
        crossRefs.observeAll()
    ) { cardList, projections, tagList, folderList, refs ->
        val tagNameById = tagList.associate { it.id to it.name }
        val folderNameById = folderList.associate { it.id to it.name }
        val projectionByCard = projections.associateBy { it.cardId }
        val tagsByCard = refs.groupBy({ it.cardId }, { tagNameById[it.tagId] ?: "" })
        cardList.map { card ->
            val projection = projectionByCard[card.id]
            val current = projection?.currentSnapshot
            val type = current?.let { snapshot ->
                SnapshotFormat.fromName(snapshot.format).takeIf { it != SnapshotFormat.UNKNOWN }
                    ?: SnapshotFormat.fromFileName(snapshot.originalFileName)
            }
            CardListItem(
                card = card,
                tags = tagsByCard[card.id].orEmpty().filter { it.isNotEmpty() },
                folderName = card.folderId?.let { folderNameById[it] },
                snapshotCount = projection?.snapshotCount ?: 0,
                currentSnapshot = current,
                totalBytes = projection?.totalBytes ?: 0L,
                fileType = type
            )
        }
    }

    fun observeTrash(): Flow<List<CardListItem>> = combine(
        cards.observeTrash(),
        snapshots.observeTrashAggregates()
    ) { cardList, aggregates ->
        val byCard = aggregates.associateBy { it.cardId }
        cardList.map { card ->
            val aggregate = byCard[card.id]
            CardListItem(
                card = card,
                snapshotCount = aggregate?.snapshotCount ?: 0,
                totalBytes = aggregate?.totalBytes ?: 0L
            )
        }
    }

    fun observeCard(cardId: String): Flow<CardEntity?> = cards.observeById(cardId)

    fun observeSnapshots(cardId: String): Flow<List<SnapshotEntity>> = snapshots.observeByCard(cardId)

    fun observeTags(): Flow<List<TagEntity>> = tags.observeAll()

    fun observeFolders(): Flow<List<FolderEntity>> = folders.observeAll()

    suspend fun getCard(cardId: String): CardEntity? = cards.getById(cardId)

    suspend fun getSnapshot(snapshotId: String): SnapshotEntity? = snapshots.getById(snapshotId)

    suspend fun tagsOf(cardId: String): List<TagEntity> {
        val ids = crossRefs.tagIdsForCard(cardId).toSet()
        return tags.getAll().filter { it.id in ids }
    }

    suspend fun snapshotsOf(cardId: String): List<SnapshotEntity> = snapshots.getByCard(cardId)

    /** 读取快照文本内容；文件缺失或损坏返回 null（UI 显示"文件缺失"）。 */
    suspend fun readSnapshotText(snapshot: SnapshotEntity): List<String>? {
        val file = LibraryPaths.resolveInside(context, snapshot.relativePath) ?: return null
        if (!file.exists()) return null
        return DumpText.readLines(file)
    }

    suspend fun readSnapshotBytes(snapshot: SnapshotEntity): ByteArray? {
        val file = LibraryPaths.resolveInside(context, snapshot.relativePath) ?: return null
        if (!file.exists()) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    suspend fun snapshotAbsolutePath(snapshot: SnapshotEntity): File? {
        val file = LibraryPaths.resolveInside(context, snapshot.relativePath) ?: return null
        return if (file.exists()) file else null
    }

    // ------------------------------------------------------------------
    // 卡片条目
    // ------------------------------------------------------------------

    /** 创建一条空资料（还没有快照，用于"先建卡再导入"的场景）。 */
    suspend fun createCard(
        name: String,
        notes: String = "",
        folderId: String? = null,
        favorite: Boolean = false
    ): CardEntity {
        val now = clock()
        val card = CardEntity(
            id = idFactory(),
            name = name.ifBlank { "未命名卡片" },
            notes = notes,
            folderId = folderId,
            isFavorite = favorite,
            createdAt = now,
            updatedAt = now
        )
        cards.insert(card)
        return card
    }

    suspend fun updateMetadata(cardId: String, name: String, notes: String, folderId: String?) {
        val card = cards.getById(cardId) ?: return
        cards.updateMetadata(
            id = cardId,
            name = name.ifBlank { card.name },
            notes = notes,
            folderId = folderId,
            cardType = card.cardType,
            sectorCount = card.sectorCount,
            updatedAt = clock()
        )
    }

    suspend fun setFavorite(cardId: String, favorite: Boolean) {
        cards.setFavorite(cardId, favorite, clock())
    }

    suspend fun touch(cardId: String) {
        cards.touch(cardId, clock())
    }

    suspend fun setFolder(cardId: String, folderId: String?) {
        val card = cards.getById(cardId) ?: return
        cards.updateMetadata(
            id = cardId,
            name = card.name,
            notes = card.notes,
            folderId = folderId,
            cardType = card.cardType,
            sectorCount = card.sectorCount,
            updatedAt = clock()
        )
    }

    suspend fun setTags(cardId: String, tagIds: Collection<String>) {
        db.withTransaction {
            crossRefs.deleteForCard(cardId)
            tagIds.distinct().forEach { crossRefs.insert(CardTagCrossRef(cardId, it)) }
        }
    }

    suspend fun createTag(name: String, color: Int = 0): TagEntity? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        tags.findByName(clean)?.let { return it }
        val tag = TagEntity(id = idFactory(), name = clean, color = color, createdAt = clock())
        tags.upsert(tag)
        return tag
    }

    suspend fun deleteTag(tagId: String) {
        tags.delete(tagId)
    }

    suspend fun ensureFolder(name: String): FolderEntity? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        folders.findByName(clean)?.let { return it }
        val folder = FolderEntity(id = idFactory(), name = clean, createdAt = clock())
        folders.upsert(folder)
        return folder
    }

    suspend fun deleteFolder(folderId: String) {
        folders.delete(folderId)
    }

    // ------------------------------------------------------------------
    // 快照
    // ------------------------------------------------------------------

    /**
     * 从本地文件新增快照。
     *
     * - 内容哈希与既有快照相同 → 返回 [SnapshotWriteResult.Duplicate]，不制造无意义重复。
     * - 文件写入失败 / 数据库插入失败 → 清理临时文件并返回 [SnapshotWriteResult.Failed]。
     */
    suspend fun addSnapshotFromFile(
        cardId: String,
        sourceFile: File,
        source: SnapshotSource,
        note: String = "",
        originalName: String? = sourceFile.name,
        makeCurrent: Boolean = true
    ): SnapshotWriteResult {
        val bytes = runCatching { sourceFile.readBytes() }.getOrNull()
            ?: return SnapshotWriteResult.Failed("无法读取源文件")
        return addSnapshotFromBytes(cardId, bytes, source, note, originalName, makeCurrent)
    }

    suspend fun addSnapshotFromBytes(
        cardId: String,
        bytes: ByteArray,
        source: SnapshotSource,
        note: String = "",
        originalName: String? = null,
        makeCurrent: Boolean = true
    ): SnapshotWriteResult {
        val card = cards.getById(cardId)
            ?: return SnapshotWriteResult.Failed("资料条目不存在")
        if (bytes.isEmpty()) return SnapshotWriteResult.Failed("文件为空")

        val sha = Hashing.sha256(bytes)
        val existing = snapshots.findByContent(cardId, sha)
        if (existing != null) return SnapshotWriteResult.Duplicate(existing)

        val snapshotId = idFactory()
        val now = clock()
        val relative = "${LibraryPaths.SNAPSHOTS_DIR}/$cardId/$snapshotId.${SnapshotFormat.DUMP_TEXT.extension}"
        val target = LibraryPaths.resolveInside(context, relative)
            ?: return SnapshotWriteResult.Failed("非法的存储路径")

        val write = AtomicFileStore.writeBytes(target, bytes)
        if (!write.ok) return SnapshotWriteResult.Failed(write.error ?: "写入失败")

        val lines = DumpText.readLines(bytes)
        val summary = SnapshotAnalyzer.summarize(lines)
        val sectorCount = summary?.sectors ?: SnapshotAnalyzer.sectorCount(lines)
        val uidDigest = lines?.let { DumpInspector.uidDigest(it) }
        val format = if (lines != null && DumpInspector.looksLikeDumpText(lines)) {
            SnapshotFormat.DUMP_TEXT
        } else if (originalName != null && SnapshotFormat.fromFileName(originalName) == SnapshotFormat.DUMP_BINARY) {
            SnapshotFormat.DUMP_BINARY
        } else {
            SnapshotFormat.UNKNOWN
        }

        val snapshot = SnapshotEntity(
            id = snapshotId,
            cardId = cardId,
            createdAt = now,
            source = source.name,
            note = note,
            format = format.name,
            sizeBytes = bytes.size.toLong(),
            sha256 = sha,
            relativePath = relative,
            diagnosticSummary = summary?.let { encodeSummary(it.sectors, it.totalBlocks, it.readBlocks, it.notReadBlocks, it.noKeySectors, it.accessRestrictedSectors, it.invalidAcSectors, it.valueBlocks) },
            uidDigest = uidDigest,
            sectorCount = sectorCount,
            originalFileName = originalName
        )

        return try {
            db.withTransaction {
                snapshots.insert(snapshot)
                if (makeCurrent) {
                    cards.setCurrentSnapshot(cardId, snapshotId, now)
                }
                val inferredType = CardType.fromSectorCount(sectorCount)
                cards.updateMetadata(
                    id = cardId,
                    name = card.name,
                    notes = card.notes,
                    folderId = card.folderId,
                    cardType = if (inferredType.isKnown) inferredType.name else card.cardType,
                    sectorCount = sectorCount ?: card.sectorCount,
                    updatedAt = now
                )
                if (makeCurrent && card.uidDigest == null && uidDigest != null) {
                    cards.upsert(card.copy(uidDigest = uidDigest))
                }
            }
            SnapshotWriteResult.Created(snapshot)
        } catch (t: Throwable) {
            AtomicFileStore.deleteQuietly(target)
            SnapshotWriteResult.Failed(t.message ?: "数据库写入失败")
        }
    }

    /** 从另一个快照的内容派生新版本（用于"保存新版本"与"恢复历史版本"）。 */
    suspend fun addSnapshotFromSnapshot(
        cardId: String,
        sourceSnapshot: SnapshotEntity,
        source: SnapshotSource,
        note: String = ""
    ): SnapshotWriteResult {
        val bytes = readSnapshotBytes(sourceSnapshot)
            ?: return SnapshotWriteResult.Failed("历史快照文件缺失")
        return addSnapshotFromBytes(cardId, bytes, source, note, sourceSnapshot.originalFileName, true)
    }

    /** 用一段编辑后的文本内容保存为新版本（DumpEditor 场景）。 */
    suspend fun addSnapshotFromText(
        cardId: String,
        text: String,
        source: SnapshotSource,
        note: String = ""
    ): SnapshotWriteResult =
        addSnapshotFromBytes(cardId, text.toByteArray(Charsets.UTF_8), source, note, null, true)

    suspend fun setCurrentSnapshot(cardId: String, snapshotId: String) {
        cards.setCurrentSnapshot(cardId, snapshotId, clock())
    }

    suspend fun updateSnapshotNote(snapshotId: String, note: String) {
        snapshots.updateNote(snapshotId, note)
    }

    /** 删除单个快照；若它是当前快照，则把当前引用移到剩下的最新一条。 */
    suspend fun deleteSnapshot(snapshotId: String): Boolean {
        val snapshot = snapshots.getById(snapshotId) ?: return false
        val remaining = snapshots.getByCard(snapshot.cardId).filter { it.id != snapshotId }
        return try {
            db.withTransaction {
                snapshots.deleteById(snapshotId)
                val card = cards.getById(snapshot.cardId)
                if (card?.currentSnapshotId == snapshotId) {
                    cards.setCurrentSnapshot(snapshot.cardId, remaining.firstOrNull()?.id, clock())
                }
            }
            LibraryPaths.resolveInside(context, snapshot.relativePath)?.let { AtomicFileStore.deleteQuietly(it) }
            true
        } catch (t: Throwable) {
            false
        }
    }

    // ------------------------------------------------------------------
    // 回收站
    // ------------------------------------------------------------------

    suspend fun moveToTrash(cardId: String) {
        cards.setDeletedAt(cardId, clock())
    }

    suspend fun restoreFromTrash(cardId: String) {
        cards.setDeletedAt(cardId, null)
    }

    /** 彻底删除：先删数据库（事务），提交后再删文件；删不掉的文件留待孤立文件清理。 */
    suspend fun purgeCard(cardId: String) {
        val paths = snapshots.getByCard(cardId).map { it.relativePath }
        db.withTransaction {
            cards.deletePermanently(cardId)
        }
        paths.forEach { relative ->
            LibraryPaths.resolveInside(context, relative)?.let { file ->
                AtomicFileStore.deleteQuietly(file)
            }
        }
        LibraryPaths.cardDir(context, cardId).delete()
    }

    // ------------------------------------------------------------------
    // 完整性
    // ------------------------------------------------------------------

    /** 数据库里有记录、磁盘上却没有文件的快照。 */
    suspend fun findMissingFiles(): List<SnapshotEntity> {
        val root = LibraryPaths.canonicalRoot(context) ?: return snapshots.getAll()
        return snapshots.getAll().filter { snapshot ->
            val file = LibraryPaths.resolveInside(root, snapshot.relativePath)
            file == null || !file.exists()
        }
    }

    /** 磁盘上存在、但没有任何记录引用的文件。 */
    suspend fun findOrphanFiles(): List<File> {
        val referenced = snapshots.getAllRelativePaths().toHashSet()
        val root = LibraryPaths.snapshotsRoot(context)
        if (!root.exists()) return emptyList()
        val result = mutableListOf<File>()
        root.walkTopDown().forEach { file ->
            if (file.isFile) {
                val relative = LibraryPaths.relativeOf(context, file)
                if (relative !in referenced) result.add(file)
            }
        }
        return result
    }

    /** 用户显式确认后的孤立文件清理。 */
    fun deleteOrphanFiles(files: List<File>): Int {
        var removed = 0
        files.forEach { file ->
            val relative = LibraryPaths.relativeOf(context, file)
            if (relative.startsWith(LibraryPaths.SNAPSHOTS_DIR) && AtomicFileStore.deleteQuietly(file)) {
                removed++
            }
        }
        return removed
    }

    /** 启动 / 打开资料库时的轻量自恢复：清临时文件 + 统计缺失文件。 */
    suspend fun recover(): RecoveryReport {
        val exportTemps = withContext(Dispatchers.IO) {
            context.cacheDir.listFiles()
                ?.count { it.isFile && it.name.startsWith("mct-export-") && it.name.endsWith(".tmp") && it.delete() }
                ?: 0
        }
        val temps = AtomicFileStore.cleanupTemps(context) + exportTemps
        val missing = findMissingFiles().size
        return RecoveryReport(removedTempFiles = temps, missingSnapshotFiles = missing)
    }

    data class RecoveryReport(val removedTempFiles: Int, val missingSnapshotFiles: Int)

    // ------------------------------------------------------------------
    // P22.1 / P22.2 批量文件管理与分析（全部为显式调用，无后台自动删除）
    // ------------------------------------------------------------------

    data class BulkOutcome(
        val succeeded: Int = 0,
        val failed: List<String> = emptyList(),
        val cancelled: Boolean = false,
        val skipped: Int = 0,
        /** 实际已提交成功的资料 ID；用于仅清理成功项，不能按索引猜测。 */
        val succeededIds: List<String> = emptyList()
    ) {
        val attempted: Int get() = succeeded + failed.size
        val fullySucceeded: Boolean get() = !cancelled && failed.isEmpty()
    }

    /**
     * 批量重命名。逐项事务提交；取消后停止处理剩余项，已成功项保留。
     * 名称策略在此再次强制校验，不信任上层计划。
     */
    suspend fun renameCards(
        updates: List<Pair<String, String>>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): BulkOutcome {
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        var done = 0
        for ((cardId, newName) in updates) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + updates.size - done, succeededIds = succeededIds)
            val problem = FileNamePolicy.validate(newName)
            if (problem != null) {
                failures += "${FileNamePolicy.truncateCodePoints(newName, 24)}：$problem"
            } else {
                try {
                    val changed = cards.renameActive(cardId, newName, clock())
                    if (changed > 0) {
                        succeeded++
                        succeededIds += cardId
                    } else {
                        val card = cards.getById(cardId)
                        if (card == null || card.deletedAt != null) {
                            failures += "资料不存在或在回收站：${cardId.take(8)}"
                        } else if (card.name == newName) {
                            skipped++
                        } else {
                            failures += "${FileNamePolicy.truncateCodePoints(newName, 24)}：更新失败"
                        }
                    }
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    failures += "${FileNamePolicy.truncateCodePoints(newName, 24)}：${t.message ?: "更新失败"}"
                }
            }
            done++
            onProgress(done, updates.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    /** 批量标签：按名称查找或创建标签；ADD / REMOVE / REPLACE 为显式用户选择。 */
    suspend fun applyTagBatch(
        cardIds: List<String>,
        tagNames: Set<String>,
        mode: TagBatchMode,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onTagCreated: (TagEntity) -> Unit = {}
    ): BulkOutcome {
        if (cardIds.isEmpty()) return BulkOutcome(failed = listOf("没有选中的资料"))
        if (mode != TagBatchMode.REPLACE && tagNames.isEmpty()) {
            return BulkOutcome(failed = listOf("请至少选择一个标签"))
        }
        val tagIds = LinkedHashSet<String>()
        val creatingTag = mode != TagBatchMode.REMOVE
        for (raw in tagNames) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            if (clean.length > 40) return BulkOutcome(failed = listOf("标签名称不能超过 40 个字符：${clean.take(40)}"))
            val existing = tags.findByName(clean)
            if (existing == null && !creatingTag) continue
            val tag = existing ?: TagEntity(id = idFactory(), name = clean, color = 0, createdAt = clock()).also {
                tags.upsert(it)
                onTagCreated(it)
            }
            tagIds += tag.id
        }
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        var done = 0
        val ids = cardIds.distinct()
        for (id in ids) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + ids.size - done, succeededIds = succeededIds)
            try {
                val card = cards.getById(id)
                if (card == null || card.deletedAt != null) {
                    failures += "资料不存在或在回收站：${id.take(8)}"
                } else {
                    val current = crossRefs.tagIdsForCard(id).toSet()
                    val next = TagBatchPlanner.apply(current, tagIds, mode)
                    if (next != current) {
                        db.withTransaction {
                            crossRefs.deleteForCard(id)
                            next.forEach { crossRefs.insert(CardTagCrossRef(id, it)) }
                            cards.updateMetadata(
                                id = id, name = card.name, notes = card.notes, folderId = card.folderId,
                                cardType = card.cardType, sectorCount = card.sectorCount, updatedAt = clock()
                            )
                        }
                        succeeded++
                        succeededIds += id
                    } else {
                        skipped++
                    }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "资料 ${id.take(8)}：${t.message ?: "标签更新失败"}"
            }
            done++
            onProgress(done, ids.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    suspend fun applyNotesBatch(
        cardIds: List<String>,
        text: String,
        mode: NotesBatchMode,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): BulkOutcome {
        if (cardIds.isEmpty()) return BulkOutcome(failed = listOf("没有选中的资料"))
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        var done = 0
        val ids = cardIds.distinct()
        for (id in ids) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + ids.size - done, succeededIds = succeededIds)
            try {
                val card = cards.getById(id)
                if (card == null || card.deletedAt != null) {
                    failures += "资料不存在或在回收站：${id.take(8)}"
                } else {
                    val next = NotesBatchPlanner.apply(card.notes, text, mode)
                    if (next == card.notes) {
                        skipped++
                    } else {
                        cards.updateMetadata(
                            id = id, name = card.name, notes = next, folderId = card.folderId,
                            cardType = card.cardType, sectorCount = card.sectorCount, updatedAt = clock()
                        )
                        succeeded++
                        succeededIds += id
                    }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "资料 ${id.take(8)}：${t.message ?: "备注更新失败"}"
            }
            done++
            onProgress(done, ids.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    /**
     * 读取本地文件并重新计算 SHA-256，与数据库摘要比对。
     * 只读；缺失、不可读、摘要不一致均如实记录，绝不修改或删除文件。
     */
    suspend fun checkIntegrity(
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Pair<List<SnapshotIntegrity>, Boolean> {
        val all = snapshots.getAll()
        val records = ArrayList<SnapshotIntegrity>(all.size)
        var done = 0
        for (snapshot in all) {
            coroutineContext.ensureActive()
            if (isCancelled()) return records to true
            val file = LibraryPaths.resolveInside(context, snapshot.relativePath)
            val record = if (file == null || !file.exists()) {
                FileIntegrityEvaluator.evaluate(snapshot.id, snapshot.cardId, snapshot.sha256, null)
            } else {
                try {
                    val actual = withContext(Dispatchers.IO) { Hashing.sha256(file) }
                    FileIntegrityEvaluator.evaluate(snapshot.id, snapshot.cardId, snapshot.sha256, actual)
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    FileIntegrityEvaluator.evaluate(snapshot.id, snapshot.cardId, snapshot.sha256, null, readFailed = true)
                }
            }
            records += record
            done++
            onProgress(done, all.size)
        }
        return records to false
    }

    /** 仅基于已持久化 SHA-256 的重复检测；跨资料出现 ≥2 次才报告。默认排除回收站。 */
    suspend fun findDuplicateGroups(includeTrash: Boolean = false): List<DuplicateGroup> {
        val trashIds = if (includeTrash) emptySet() else cards.getAllIncludingDeleted()
            .filter { it.deletedAt != null }.map { it.id }.toSet()
        val occurrences = snapshots.getAll()
            .filter { it.cardId !in trashIds && it.sha256.isNotBlank() }
            .map { HashOccurrence(it.id, it.cardId, it.sha256) }
        return DuplicateDetector.detect(occurrences)
    }

    /** 批量移入回收站（软删除，可恢复）。 */
    suspend fun moveToTrashBatch(
        cardIds: List<String>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): BulkOutcome {
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        val ids = cardIds.distinct()
        var done = 0
        for (id in ids) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + ids.size - done, succeededIds = succeededIds)
            try {
                val card = cards.getById(id)
                when {
                    card == null -> failures += "资料不存在：${id.take(8)}"
                    card.deletedAt != null -> skipped++
                    else -> {
                        cards.setDeletedAt(id, clock())
                        succeeded++
                        succeededIds += id
                    }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "资料 ${id.take(8)}：${t.message ?: "移入回收站失败"}"
            }
            done++
            onProgress(done, ids.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    /** 从回收站恢复。 */
    suspend fun restoreFromTrashBatch(
        cardIds: List<String>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): BulkOutcome {
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        val ids = cardIds.distinct()
        var done = 0
        for (id in ids) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + ids.size - done, succeededIds = succeededIds)
            try {
                val card = cards.getById(id)
                when {
                    card == null -> failures += "资料不存在：${id.take(8)}"
                    card.deletedAt == null -> skipped++
                    else -> {
                        cards.setDeletedAt(id, null)
                        succeeded++
                        succeededIds += id
                    }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "资料 ${id.take(8)}：${t.message ?: "恢复失败"}"
            }
            done++
            onProgress(done, ids.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    /**
     * 彻底删除，仅允许对回收站中的资料调用，并且 UI 必须二次明确确认。
     * 逐项提交；取消后保留尚未处理的回收站条目。
     */
    suspend fun purgeFromTrashBatch(
        cardIds: List<String>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): BulkOutcome {
        val failures = ArrayList<String>()
        val succeededIds = ArrayList<String>()
        var succeeded = 0
        var skipped = 0
        val ids = cardIds.distinct()
        var done = 0
        for (id in ids) {
            coroutineContext.ensureActive()
            if (isCancelled()) return BulkOutcome(succeeded, failures, cancelled = true, skipped = skipped + ids.size - done, succeededIds = succeededIds)
            try {
                val card = cards.getById(id)
                when {
                    card == null -> failures += "资料不存在：${id.take(8)}"
                    card.deletedAt == null -> failures += "仅可彻底删除回收站中的资料：${card.name.take(24)}"
                    else -> {
                        purgeCard(id)
                        succeeded++
                        succeededIds += id
                    }
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                failures += "资料 ${id.take(8)}：${t.message ?: "彻底删除失败"}"
            }
            done++
            onProgress(done, ids.size)
        }
        return BulkOutcome(succeeded, failures, cancelled = false, skipped = skipped, succeededIds = succeededIds)
    }

    /**
     * 将资料库内已有快照导出为 ZIP；条目在写入时才读取，避免一次载入全部字节。
     * 调用方必须提供用户通过系统选择器选定的输出流；取消或异常后由调用方清理输出。
     */
    suspend fun exportSnapshotsZip(
        snapshotsToExport: List<SnapshotEntity>,
        out: java.io.OutputStream,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): de.syss.MifareClassicTool.library.analysis.ZipExportOutcome = withContext(Dispatchers.IO) {
        val used = HashSet<String>()
        val entries = snapshotsToExport.map { snapshot ->
            val original = FileNamePolicy.sanitize(snapshot.originalFileName ?: "${snapshot.cardId.take(8)}_${snapshot.id.take(8)}.${SnapshotFormat.fromName(snapshot.format).extension}")
            val safe = de.syss.MifareClassicTool.library.analysis.FileNamePolicy.uniqueName(original, used)
            used += safe.lowercase(Locale.ROOT)
            de.syss.MifareClassicTool.library.analysis.ZipExportEntry(safe) {
                val file = LibraryPaths.resolveInside(context, snapshot.relativePath)
                if (file == null || !file.exists() || !file.isFile) null else runCatching { file.readBytes() }.getOrNull()
            }
        }
        de.syss.MifareClassicTool.library.analysis.ZipBatchExporter.write(out, entries, isCancelled, onProgress)
    }

    /** 本地文件批量健康检查：只读分析指定快照；单个失败只记入结果，不中断其他条目。 */
    suspend fun analyzeSnapshots(
        itemsToAnalyze: List<Pair<CardEntity, SnapshotEntity>>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Pair<List<BatchHealthItem>, Boolean> = withContext(Dispatchers.IO) {
        val byCard = itemsToAnalyze.groupBy({ it.first.id }, { it.second })
        val results = ArrayList<BatchHealthItem>(itemsToAnalyze.size)
        var done = 0
        for ((card, snapshot) in itemsToAnalyze) {
            coroutineContext.ensureActive()
            if (isCancelled()) return@withContext results to true
            val history: HistoryTrend = LocalFileAnalyzer.historyFromSnapshots(
                byCard[card.id].orEmpty().map { snap ->
                    snap.createdAt to Triple(
                        snap.sizeBytes,
                        snap.sha256,
                        runCatching { SnapshotSource.valueOf(snap.source).label }.getOrElse { snap.source }
                    )
                }
            )
            val displayName = snapshot.originalFileName?.takeIf { it.isNotBlank() }
                ?: "${FileNamePolicy.sanitize(card.name)}-${snapshot.id.take(8)}.${SnapshotFormat.fromName(snapshot.format).extension}"
            val file = LibraryPaths.resolveInside(context, snapshot.relativePath)
            val item = if (file == null || !file.exists() || !file.isFile) {
                BatchHealthItem(card.id, card.name, snapshot.id, FileNamePolicy.sanitize(displayName), error = "文件缺失或路径不可用")
            } else {
                try {
                    val analysis = LocalFileAnalyzer.analyzeFile(file, history)
                    // 报告/界面展示使用资料中记录的文件名，而不是内部随机文件名，避免泄露存储路径。
                    BatchHealthItem(card.id, card.name, snapshot.id, FileNamePolicy.sanitize(displayName), analysis.copy(fileName = FileNamePolicy.sanitize(displayName)))
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    BatchHealthItem(card.id, card.name, snapshot.id, FileNamePolicy.sanitize(displayName), error = "读取或分析失败：${t.message ?: "未知错误"}")
                }
            }
            results += item
            done++
            onProgress(done, itemsToAnalyze.size)
        }
        results to false
    }

    // ------------------------------------------------------------------
    // 旧文件迁移
    // ------------------------------------------------------------------

    data class LegacyDumpFile(
        val file: File,
        val name: String,
        val sizeBytes: Long,
        val sha256: String,
        val sectorCount: Int?,
        val alreadyImported: Boolean
    )

    /** 扫描旧体系 dump-files 目录（只读，不修改任何旧文件）。 */
    suspend fun scanLegacyDumps(): List<LegacyDumpFile> {
        val dir = LibraryPaths.legacyDumpDir()
        if (!dir.exists()) return emptyList()
        val existingHashes = snapshots.getAll().map { it.sha256 }.toSet()
        return dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".dump") || it.name.endsWith(".txt") || it.name.endsWith(".mfd")) }
            ?.sortedBy { it.name.lowercase() }
            ?.mapNotNull { file ->
                val sha = runCatching { Hashing.sha256(file) }.getOrNull() ?: return@mapNotNull null
                val lines = DumpText.readLines(file)
                LegacyDumpFile(
                    file = file,
                    name = file.name,
                    sizeBytes = file.length(),
                    sha256 = sha,
                    sectorCount = SnapshotAnalyzer.sectorCount(lines),
                    alreadyImported = sha in existingHashes
                )
            }
            ?: emptyList()
    }

    data class ImportOutcome(
        val imported: Int,
        val duplicates: Int,
        val failed: Int,
        val errors: List<String> = emptyList(),
        val cardNameToId: Map<String, String> = emptyMap()
    )

    /**
     * 把选中的旧文件导入为新资料条目。非破坏性：只读取旧文件，绝不删除 / 改名 / 改写。
     * 同名但内容不同的文件会各自成为独立条目（文件名后缀区分），不覆盖任何东西。
     */
    suspend fun importLegacyDumps(files: List<LegacyDumpFile>): ImportOutcome {
        var imported = 0
        var duplicates = 0
        var failed = 0
        val errors = mutableListOf<String>()
        val created = mutableMapOf<String, String>()

        files.forEach { legacy ->
            val hash = runCatching { Hashing.sha256(legacy.file) }.getOrNull()
            if (hash == null) {
                failed++
                errors.add("${legacy.name}: 无法读取")
                return@forEach
            }
            val existingSnapshot = snapshots.getAll().firstOrNull { it.sha256 == hash }
            if (existingSnapshot != null) {
                duplicates++
                return@forEach
            }
            val baseName = legacy.name.substringBeforeLast('.').ifBlank { "未命名" }
            val name = uniqueCardName(baseName)
            try {
                val card = createCard(
                    name = name,
                    notes = "从旧文件迁移：${legacy.name}",
                    folderId = null
                )
                when (val result = addSnapshotFromFile(
                    cardId = card.id,
                    sourceFile = legacy.file,
                    source = SnapshotSource.MIGRATION,
                    note = "迁移自 ${legacy.name}",
                    originalName = legacy.name
                )) {
                    is SnapshotWriteResult.Created -> {
                        imported++
                        created[name] = card.id
                    }
                    is SnapshotWriteResult.Duplicate -> {
                        duplicates++
                        purgeCard(card.id)
                    }
                    is SnapshotWriteResult.Failed -> {
                        failed++
                        errors.add("${legacy.name}: ${result.reason}")
                        purgeCard(card.id)
                    }
                }
            } catch (t: Throwable) {
                failed++
                errors.add("${legacy.name}: ${t.message ?: "导入异常"}")
            }
        }
        return ImportOutcome(imported, duplicates, failed, errors, created)
    }

    private suspend fun uniqueCardName(base: String): String {
        val taken = cards.getAllIncludingDeleted().map { it.name }.toSet()
        if (base !in taken) return base
        var index = 2
        while ("$base ($index)" in taken) index++
        return "$base ($index)"
    }

    // ------------------------------------------------------------------
    // 备份支持
    // ------------------------------------------------------------------

    suspend fun allCards(): List<CardEntity> = cards.getAllIncludingDeleted()

    suspend fun allSnapshots(): List<SnapshotEntity> = snapshots.getAll()

    suspend fun allTags(): List<TagEntity> = tags.getAll()

    suspend fun allFolders(): List<FolderEntity> = folders.getAll()

    suspend fun allRefs(): List<CardTagCrossRef> = crossRefs.all()

    suspend fun markBackedUp(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        cards.markBackedUp(cardIds, clock())
    }

    suspend fun putMeta(key: String, value: String) {
        meta.put(MetaEntity(key, value))
    }

    suspend fun getMeta(key: String): String? = meta.get(key)

    suspend fun stats(): Stats {
        val all = cards.getAllIncludingDeleted()
        val active = all.filter { it.deletedAt == null }
        return Stats(
            activeCards = active.size,
            trashCards = all.size - active.size,
            snapshots = snapshots.getAll().size,
            tags = tags.getAll().size,
            folders = folders.getAll().size,
            missingFiles = findMissingFiles().size
        )
    }

    data class Stats(
        val activeCards: Int,
        val trashCards: Int,
        val snapshots: Int,
        val tags: Int,
        val folders: Int,
        val missingFiles: Int
    )

    private fun encodeSummary(
        sectors: Int,
        totalBlocks: Int,
        readBlocks: Int,
        notReadBlocks: Int,
        noKeySectors: Int,
        restricted: Int,
        invalidAc: Int,
        valueBlocks: Int
    ): String = buildString {
        append('{')
        append("\"sectors\":").append(sectors).append(',')
        append("\"totalBlocks\":").append(totalBlocks).append(',')
        append("\"readBlocks\":").append(readBlocks).append(',')
        append("\"notReadBlocks\":").append(notReadBlocks).append(',')
        append("\"noKeySectors\":").append(noKeySectors).append(',')
        append("\"restrictedSectors\":").append(restricted).append(',')
        append("\"invalidAcSectors\":").append(invalidAc).append(',')
        append("\"valueBlocks\":").append(valueBlocks)
        append('}')
    }
}
