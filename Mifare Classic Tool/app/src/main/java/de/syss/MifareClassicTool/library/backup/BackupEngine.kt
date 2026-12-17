package de.syss.MifareClassicTool.library.backup

import android.content.Context
import androidx.room.withTransaction
import de.syss.MifareClassicTool.library.data.CardEntity
import de.syss.MifareClassicTool.library.data.CardTagCrossRef
import de.syss.MifareClassicTool.library.data.FolderEntity
import de.syss.MifareClassicTool.library.data.LibraryDatabase
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.data.TagEntity
import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.Hashing
import de.syss.MifareClassicTool.library.files.LibraryPaths
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** 恢复冲突策略。 */
enum class RestoreStrategy(val label: String) {
    SKIP("跳过冲突条目"),
    KEEP_BOTH("保留双方（生成新条目）"),
    DEDUPE("相同内容自动去重"),
    OVERWRITE("覆盖本地条目（需确认）")
}

/** 备份范围。 */
data class BackupScope(
    val includeTrash: Boolean = false,
    val includeTags: Boolean = true,
    val includeFolders: Boolean = true,
    val includeSnapshots: Boolean = true
)

data class BackupProgress(val phase: String, val current: Int, val total: Int)

data class BackupCreateResult(
    val file: File,
    val sizeBytes: Long,
    val cards: Int,
    val snapshots: Int,
    val skippedMissingFiles: Int,
    /** 已纳入本次备份的资料 id：导出到用户选定位置成功后再据此更新"最近备份时间"。 */
    val includedCardIds: List<String> = emptyList()
)

/** 恢复预览：全部在暂存区计算，不触碰现有资料库。 */
data class RestorePreview(
    val appVersion: String,
    val createdAt: Long,
    val backupFormatVersion: Int,
    val dbSchemaVersion: Int,
    val schemaCompatible: Boolean,
    val cards: Int,
    val snapshots: Int,
    val tags: Int,
    val folders: Int,
    val conflictingCards: Int,
    val duplicateSnapshots: Int,
    val totalBytes: Long
)

data class RestoreResult(
    val importedCards: Int,
    val importedSnapshots: Int,
    val skippedCards: Int,
    val dedupedSnapshots: Int,
    val overwrittenCards: Int,
    val warnings: List<String> = emptyList()
)

/** 打开但未提交的恢复会话；必须 [discard] 或成功 apply。 */
class RestoreSession internal constructor(
    internal val stagingDir: File,
    val manifest: BackupManifest,
    val preview: RestorePreview
) {
    private var finished = false

    fun discard(): Boolean {
        if (finished) return false
        finished = true
        return stagingDir.deleteRecursively()
    }

    internal fun markApplied() {
        finished = true
    }
}

sealed class BackupOpenResult {
    data class Success(val session: RestoreSession) : BackupOpenResult()
    data class Failure(val reason: String, val wrongPassword: Boolean = false) : BackupOpenResult()
}

/**
 * 加密备份与恢复引擎。
 *
 * 安全边界（如实声明）：
 * - 只保护**备份文件**，不加密应用沙盒内的数据库与快照；
 * - SHA-256 只用于完整性校验，不是身份认证或防篡改签名；
 * - 密码不写日志、不落库、不写配置文件。
 */
class BackupEngine(
    private val context: Context,
    private val db: LibraryDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    private val cardDao = db.cardDao()
    private val snapshotDao = db.snapshotDao()
    private val tagDao = db.tagDao()
    private val folderDao = db.folderDao()
    private val refDao = db.cardTagDao()

    // ------------------------------------------------------------------
    // 备份
    // ------------------------------------------------------------------

    suspend fun createBackup(
        targetFile: File,
        password: CharArray,
        scope: BackupScope = BackupScope(),
        iterations: Int = BackupHeader.DEFAULT_ITERATIONS,
        appVersion: String,
        /** false 时由调用方在"导出到用户位置"成功后再调用 [markBackedUp]。 */
        markBackedUp: Boolean = true,
        onProgress: (suspend (BackupProgress) -> Unit)? = null
    ): Result<BackupCreateResult> {
        if (password.size < 8) return Result.failure(IllegalArgumentException("密码至少 8 位"))
        LibraryPaths.ensureDirs(context)

        val allCards = cardDao.getAllIncludingDeleted()
            .filter { scope.includeTrash || it.deletedAt == null }
        val includedIds = allCards.map { it.id }.toHashSet()
        val includedSnapshots = if (scope.includeSnapshots) {
            snapshotDao.getAll().filter { it.cardId in includedIds }
        } else {
            emptyList()
        }

        val total = includedSnapshots.size + 2
        var current = 0
        var skipped = 0
        val entries = mutableListOf<BackupEntry>()
        val sources = mutableMapOf<String, File>()
        val stagingZip = File(LibraryPaths.tmpRoot(context), "backup-${UUID.randomUUID()}.zip")

        return try {
            for (snapshot in includedSnapshots) {
                current++
                onProgress?.invoke(BackupProgress("读取快照", current, total))
                val file = LibraryPaths.resolveInside(context, snapshot.relativePath)
                if (file == null || !file.exists()) {
                    skipped++
                    continue
                }
                val digest = runCatching { Hashing.sha256(file) }.getOrNull()
                if (digest == null) {
                    skipped++
                    continue
                }
                val entryPath = "${BackupArchive.FILES_PREFIX}${snapshot.id}.dump"
                entries.add(BackupEntry(entryPath, digest, file.length(), snapshot.id))
                sources[snapshot.id] = file
            }

            onProgress?.invoke(BackupProgress("生成清单", current, total))
            val tagList = if (scope.includeTags) tagDao.getAll() else emptyList()
            val folderList = if (scope.includeFolders) folderDao.getAll() else emptyList()
            val includedTagIds = tagList.map { it.id }.toHashSet()
            val includedFolderIds = folderList.map { it.id }.toHashSet()

            val manifest = BackupManifest(
                formatVersion = BackupManifest.CURRENT_FORMAT,
                appVersion = appVersion,
                createdAt = clock(),
                dbSchemaVersion = LibraryDatabase.VERSION,
                cards = allCards.map { it.toBackupCard(includedFolderIds) },
                snapshots = includedSnapshots.mapNotNull { it.toBackupSnapshot(entries) },
                tags = tagList.map { BackupTag(it.id, it.name, it.color, it.createdAt) },
                folders = folderList.map { BackupFolder(it.id, it.name, it.sortOrder, it.createdAt) },
                refs = refDao.all()
                    .filter { it.cardId in includedIds && it.tagId in includedTagIds }
                    .map { BackupRef(it.cardId, it.tagId) },
                entries = entries
            )

            // 流式打包到临时 zip，再流式加密到目标文件：全程不把整库内容载入内存。
            BackupArchive.buildZipToFile(manifest, sources, stagingZip)
            onProgress?.invoke(BackupProgress("加密打包", total, total))

            val size = try {
                BackupCrypto.encryptFile(stagingZip, targetFile, password, iterations)
            } catch (t: Throwable) {
                return Result.failure(IllegalStateException("加密失败：${t.message ?: t.javaClass.simpleName}"))
            }

            val included = includedIds.toList()
            // 备份文件写成功 ≠ 用户已拿到文件；SAF 导出路径由调用方在成功后补记。
            if (markBackedUp) cardDao.markBackedUp(included, clock())
            Result.success(
                BackupCreateResult(
                    file = targetFile,
                    sizeBytes = size,
                    cards = allCards.size,
                    snapshots = entries.size,
                    skippedMissingFiles = skipped,
                    includedCardIds = included
                )
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("备份失败：${t.message ?: t.javaClass.simpleName}", t))
        } finally {
            stagingZip.delete()
        }
    }

    /** 导出到用户选定位置成功后补写"最近备份时间"。 */
    suspend fun markBackedUp(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        cardDao.markBackedUp(cardIds, clock())
    }
    private fun CardEntity.toBackupCard(includedFolderIds: Set<String>) = BackupCard(
        id = id,
        name = name,
        notes = notes,
        folderId = folderId?.takeIf { it in includedFolderIds },
        cardType = cardType,
        sectorCount = sectorCount,
        isFavorite = isFavorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastAccessedAt = lastAccessedAt,
        currentSnapshotId = currentSnapshotId,
        deletedAt = deletedAt,
        uidDigest = uidDigest,
        legacyPath = legacyPath
    )

    private fun SnapshotEntity.toBackupSnapshot(entries: List<BackupEntry>): BackupSnapshot? {
        val entry = entries.firstOrNull { it.snapshotId == id } ?: return null
        return BackupSnapshot(
            id = id,
            cardId = cardId,
            createdAt = createdAt,
            source = source,
            note = note,
            format = format,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            relativePath = relativePath,
            diagnosticSummary = diagnosticSummary,
            uidDigest = uidDigest,
            sectorCount = sectorCount,
            originalFileName = originalFileName,
            entryPath = entry.path
        )
    }

    // ------------------------------------------------------------------
    // 打开 / 预览
    // ------------------------------------------------------------------

    suspend fun open(backupFile: File, password: CharArray): BackupOpenResult {
        if (!backupFile.exists()) return BackupOpenResult.Failure("备份文件不存在")
        if (backupFile.length() > BackupCrypto.MAX_BACKUP_BYTES) {
            return BackupOpenResult.Failure("备份文件超过大小上限")
        }
        LibraryPaths.ensureDirs(context)
        val stagingZip = File(LibraryPaths.tmpRoot(context), "restore-${UUID.randomUUID()}.zip")
        val decrypted = BackupCrypto.decryptFile(backupFile, stagingZip, password)
        if (decrypted is BackupCryptoResult.Failure) {
            stagingZip.delete()
            return BackupOpenResult.Failure(decrypted.reason, decrypted.tampered)
        }

        val staging = File(LibraryPaths.tmpRoot(context), "restore-${UUID.randomUUID()}")
        val extracted = when (val result = BackupArchive.extractFileTo(stagingZip, staging)) {
            is BackupArchive.ExtractResult.Failure -> {
                staging.deleteRecursively()
                stagingZip.delete()
                return BackupOpenResult.Failure(result.reason)
            }
            is BackupArchive.ExtractResult.Success -> result
        }
        stagingZip.delete()

        val manifest = extracted.manifest
        if (manifest.dbSchemaVersion > LibraryDatabase.VERSION) {
            staging.deleteRecursively()
            return BackupOpenResult.Failure("备份来自更高版本的数据库结构（v${manifest.dbSchemaVersion}）")
        }
        if (manifest.entries.size > BackupArchive.MAX_ENTRIES) {
            staging.deleteRecursively()
            return BackupOpenResult.Failure("备份条目过多")
        }

        // 每个条目都必须存在、大小与 SHA-256 全部对上。
        for (entry in manifest.entries) {
            val file = File(extracted.dir, entry.path)
            if (!file.exists()) {
                staging.deleteRecursively()
                return BackupOpenResult.Failure("备份缺少文件：${entry.path}")
            }
            if (entry.size > 0 && file.length() != entry.size) {
                staging.deleteRecursively()
                return BackupOpenResult.Failure("备份文件大小不一致：${entry.path}")
            }
            if (entry.sha256.isNotEmpty()) {
                val actual = runCatching { Hashing.sha256(file) }.getOrNull()
                if (actual != entry.sha256) {
                    staging.deleteRecursively()
                    return BackupOpenResult.Failure("备份文件校验失败：${entry.path}")
                }
            }
        }

        val localCards = cardDao.getAllIncludingDeleted().map { it.id }.toHashSet()
        val localHashes = snapshotDao.getAll().map { it.sha256 }.toHashSet()

        val preview = RestorePreview(
            appVersion = manifest.appVersion,
            createdAt = manifest.createdAt,
            backupFormatVersion = manifest.formatVersion,
            dbSchemaVersion = manifest.dbSchemaVersion,
            schemaCompatible = true,
            cards = manifest.cards.size,
            snapshots = manifest.snapshots.size,
            tags = manifest.tags.size,
            folders = manifest.folders.size,
            conflictingCards = manifest.cards.count { it.id in localCards },
            duplicateSnapshots = manifest.entries.count { it.sha256 in localHashes },
            totalBytes = manifest.entries.sumOf { it.size }
        )
        return BackupOpenResult.Success(RestoreSession(staging, manifest, preview))
    }

    // ------------------------------------------------------------------
    // 恢复
    // ------------------------------------------------------------------

    /**
     * 提交恢复。
     *
     * 分两段：先在暂存区之外完成所有文件写入（记录已写文件），再用**单个数据库事务**
     * 完成删除 / 插入；事务失败则删除刚写入的文件，原资料库保持不变。
     */
    suspend fun apply(
        session: RestoreSession,
        strategy: RestoreStrategy,
        onProgress: (suspend (BackupProgress) -> Unit)? = null
    ): Result<RestoreResult> {
        val manifest = session.manifest
        val localCards = cardDao.getAllIncludingDeleted().associateBy { it.id }
        val localHashes = snapshotDao.getAll().map { it.sha256 }.toHashSet()

        var importedCards = 0
        var importedSnapshots = 0
        var skippedCards = 0
        var deduped = 0
        var overwritten = 0
        val warnings = mutableListOf<String>()

        val writtenFiles = mutableListOf<File>()
        val staleFiles = mutableListOf<File>()
        val purgeIds = mutableListOf<String>()
        val foldersToInsert = mutableListOf<FolderEntity>()
        val tagsToInsert = mutableListOf<TagEntity>()
        val cardsToUpsert = mutableListOf<CardEntity>()
        val snapshotsToInsert = mutableListOf<SnapshotEntity>()
        val refsToInsert = mutableListOf<CardTagCrossRef>()
        val currentSnapshotUpdates = mutableListOf<Pair<String, String>>()

        val folderIdMap = mutableMapOf<String, String>()
        val tagIdMap = mutableMapOf<String, String>()
        val cardIdMap = mutableMapOf<String, String>()
        val snapshotIdMap = mutableMapOf<String, String>()

        try {
            // 分组 / 标签：按名字 get-or-create
            manifest.folders.forEach { folder ->
                val existing = folderDao.findByName(folder.name)
                if (existing != null) {
                    folderIdMap[folder.id] = existing.id
                } else {
                    val newId = idFactory()
                    folderIdMap[folder.id] = newId
                    foldersToInsert.add(FolderEntity(newId, folder.name, folder.sortOrder, folder.createdAt))
                }
            }
            manifest.tags.forEach { tag ->
                val existing = tagDao.findByName(tag.name)
                if (existing != null) {
                    tagIdMap[tag.id] = existing.id
                } else {
                    val newId = idFactory()
                    tagIdMap[tag.id] = newId
                    tagsToInsert.add(TagEntity(newId, tag.name, tag.color, tag.createdAt))
                }
            }

            val totalSteps = (manifest.cards.size + manifest.snapshots.size).coerceAtLeast(1)
            var step = 0

            for (backupCard in manifest.cards) {
                step++
                onProgress?.invoke(BackupProgress("恢复卡片", step, totalSteps))
                val local = localCards[backupCard.id]
                val cardSnapshots = manifest.snapshots.filter { it.cardId == backupCard.id }

                var targetCardId = backupCard.id
                var targetName = backupCard.name

                if (local != null) {
                    when (strategy) {
                        RestoreStrategy.SKIP -> {
                            skippedCards++
                            continue
                        }
                        RestoreStrategy.DEDUPE -> {
                            val allPresent = cardSnapshots.isNotEmpty() &&
                                cardSnapshots.all { it.sha256 in localHashes }
                            if (allPresent) {
                                skippedCards++
                                continue
                            }
                            targetCardId = idFactory()
                            targetName = uniqueName(backupCard.name, localCards.keys.mapNotNull { localCards[it]?.name })
                        }
                        RestoreStrategy.KEEP_BOTH -> {
                            targetCardId = idFactory()
                            targetName = uniqueName(backupCard.name, localCards.keys.mapNotNull { localCards[it]?.name })
                        }
                        RestoreStrategy.OVERWRITE -> {
                            purgeIds.add(local.id)
                            // 覆盖时旧快照文件在事务提交后清理；新文件写在新的 snapshot id 上，
                            // 不会与旧文件重名，也不会误删刚写入的内容。
                            staleFiles.addAll(snapshotDao.getByCard(local.id).mapNotNull {
                                LibraryPaths.resolveInside(context, it.relativePath)
                            })
                            overwritten++
                        }
                    }
                }

                cardIdMap[backupCard.id] = targetCardId

                cardsToUpsert.add(
                    CardEntity(
                        id = targetCardId,
                        name = targetName,
                        notes = backupCard.notes,
                        folderId = backupCard.folderId?.let { folderIdMap[it] },
                        cardType = backupCard.cardType,
                        sectorCount = backupCard.sectorCount,
                        isFavorite = backupCard.isFavorite,
                        createdAt = backupCard.createdAt,
                        updatedAt = clock(),
                        lastAccessedAt = backupCard.lastAccessedAt,
                        currentSnapshotId = null,
                        deletedAt = backupCard.deletedAt,
                        uidDigest = backupCard.uidDigest,
                        legacyPath = backupCard.legacyPath
                    )
                )
                importedCards++

                for (backupSnapshot in cardSnapshots) {
                    step++
                    onProgress?.invoke(BackupProgress("恢复快照", step, totalSteps))
                    if (strategy == RestoreStrategy.DEDUPE && backupSnapshot.sha256 in localHashes) {
                        deduped++
                        continue
                    }
                    val entry = manifest.entries.firstOrNull { it.snapshotId == backupSnapshot.id }
                        ?: throw IllegalStateException("快照缺少文件条目：${backupSnapshot.id}")
                    val sourceFile = File(session.stagingDir, entry.path)
                    if (!sourceFile.exists()) {
                        throw IllegalStateException("暂存文件丢失：${entry.path}")
                    }
                    val newSnapshotId = idFactory()
                    val relative = "${LibraryPaths.SNAPSHOTS_DIR}/$targetCardId/$newSnapshotId.dump"
                    val target = LibraryPaths.resolveInside(context, relative)
                        ?: throw IllegalStateException("非法的目标路径")
                    val write = AtomicFileStore.copyInto(sourceFile, target)
                    if (!write.ok) {
                        // 任一必要快照写入失败都必须整体中止：否则 OVERWRITE 策略下会把旧卡
                        // 连同旧文件一起删掉，造成不可恢复的数据丢失。
                        throw IllegalStateException("快照写入失败：${entry.path}（${write.error}）")
                    }
                    writtenFiles.add(target)
                    snapshotIdMap[backupSnapshot.id] = newSnapshotId
                    snapshotsToInsert.add(
                        SnapshotEntity(
                            id = newSnapshotId,
                            cardId = targetCardId,
                            createdAt = backupSnapshot.createdAt,
                            source = backupSnapshot.source,
                            note = backupSnapshot.note,
                            format = backupSnapshot.format,
                            sizeBytes = backupSnapshot.sizeBytes,
                            sha256 = backupSnapshot.sha256,
                            relativePath = relative,
                            diagnosticSummary = backupSnapshot.diagnosticSummary,
                            uidDigest = backupSnapshot.uidDigest,
                            sectorCount = backupSnapshot.sectorCount,
                            originalFileName = backupSnapshot.originalFileName
                        )
                    )
                    importedSnapshots++
                }

                val currentNew = backupCard.currentSnapshotId?.let { snapshotIdMap[it] }
                if (currentNew != null) {
                    currentSnapshotUpdates.add(targetCardId to currentNew)
                }
            }

            val importedCardIdSet = cardsToUpsert.map { it.id }.toHashSet()
            manifest.refs.forEach { ref ->
                val cardId = cardIdMap[ref.cardId] ?: return@forEach
                val tagId = tagIdMap[ref.tagId] ?: return@forEach
                // 被跳过的卡片不会建立关联。
                if (cardId in importedCardIdSet) {
                    refsToInsert.add(CardTagCrossRef(cardId, tagId))
                }
            }

            val now = clock()
            db.withTransaction {
                purgeIds.forEach { cardDao.deletePermanently(it) }
                foldersToInsert.forEach { folderDao.upsert(it) }
                tagsToInsert.forEach { tagDao.upsert(it) }
                cardsToUpsert.forEach { cardDao.upsert(it.copy(updatedAt = now)) }
                snapshotsToInsert.forEach { snapshotDao.insert(it) }
                refsToInsert.forEach { refDao.insert(it) }
                currentSnapshotUpdates.forEach { (cardId, snapshotId) ->
                    cardDao.setCurrentSnapshot(cardId, snapshotId, now)
                }
            }

            staleFiles.forEach { AtomicFileStore.deleteQuietly(it) }
            session.markApplied()
            session.stagingDir.deleteRecursively()

            return Result.success(
                RestoreResult(
                    importedCards = importedCards,
                    importedSnapshots = importedSnapshots,
                    skippedCards = skippedCards,
                    dedupedSnapshots = deduped,
                    overwrittenCards = overwritten,
                    warnings = warnings
                )
            )
        } catch (t: Throwable) {
            writtenFiles.forEach { AtomicFileStore.deleteQuietly(it) }
            return Result.failure(IllegalStateException("恢复失败，已回滚：${t.message ?: t.javaClass.simpleName}"))
        }
    }

    private suspend fun uniqueName(base: String, alsoTaken: Collection<String>): String {
        val taken = (cardDao.getAllIncludingDeleted().map { it.name } + alsoTaken).toHashSet()
        if (base !in taken) return base
        var index = 2
        while ("$base ($index)" in taken) index++
        return "$base ($index)"
    }
}
