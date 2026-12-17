package de.syss.MifareClassicTool.library.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.library.backup.BackupEngine
import de.syss.MifareClassicTool.library.backup.BackupOpenResult
import de.syss.MifareClassicTool.library.backup.BackupProgress
import de.syss.MifareClassicTool.library.backup.RestoreSession
import de.syss.MifareClassicTool.library.backup.RestoreStrategy
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.data.LibraryRepository
import de.syss.MifareClassicTool.library.data.SnapshotEntity
import de.syss.MifareClassicTool.library.data.TagEntity
import de.syss.MifareClassicTool.library.data.FolderEntity
import de.syss.MifareClassicTool.library.domain.CardListItem
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.DumpInspector
import de.syss.MifareClassicTool.library.domain.FolderFilter
import de.syss.MifareClassicTool.library.domain.LibraryFilter
import de.syss.MifareClassicTool.library.domain.LibraryQuery
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SnapshotWriteResult
import de.syss.MifareClassicTool.library.files.DumpText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun Application.localized(id: Int, vararg args: Any?): String = getString(id, *args)

data class LibraryUiState(
    val loading: Boolean = true,
    val allItems: List<CardListItem> = emptyList(),
    val visibleItems: List<CardListItem> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val filter: LibraryFilter = LibraryFilter(),
    val gridMode: Boolean = false,
    val stats: LibraryRepository.Stats? = null,
    val message: String? = null,
    val error: String? = null
) {
    val isEmpty: Boolean get() = !loading && visibleItems.isEmpty()
    val isFiltered: Boolean get() = filter.isActive
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = LibraryRepository(application, LibraryDatabaseProvider.get(application))
    val repository: LibraryRepository get() = repo

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val _filter = MutableStateFlow(LibraryFilter())

    init {
        viewModelScope.launch {
            combine(repo.observeItems(), repo.observeTags(), repo.observeFolders(), _filter) { items, tags, folders, filter ->
                val visible = LibraryQuery.apply(items, filter)
                _state.value.copy(
                    loading = false,
                    allItems = items,
                    visibleItems = visible,
                    tags = tags,
                    folders = folders,
                    filter = filter
                )
            }.collect { next ->
                _state.value = next
            }
        }
        viewModelScope.launch {
            runCatching { repo.recover() }
                .onSuccess { report ->
                    val stats = repo.stats()
                    _state.value = _state.value.copy(stats = stats)
                    if (report.missingSnapshotFiles > 0) {
                        _state.value = _state.value.copy(
                            error = getApplication<Application>().localized(R.string.p23_msg_missing_snapshots, report.missingSnapshotFiles)
                        )
                    }
                }
        }
        refreshStats()
    }

    fun setFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun updateQuery(query: String) = setFilter(_filter.value.copy(query = query))

    fun toggleTag(tagId: String) {
        val current = _filter.value.tagIds
        val next = if (tagId in current) current - tagId else current + tagId
        setFilter(_filter.value.copy(tagIds = next))
    }

    fun setFolderFilter(folderFilter: FolderFilter) = setFilter(_filter.value.copy(folder = folderFilter))

    fun setType(type: CardType?) = setFilter(_filter.value.copy(cardType = type))

    fun setFavoritesOnly(enabled: Boolean) = setFilter(_filter.value.copy(favoritesOnly = enabled))

    fun setSort(sortKind: de.syss.MifareClassicTool.library.domain.CardSort) =
        setFilter(_filter.value.copy(sort = sortKind))

    fun clearFilters() = setFilter(_filter.value.cleared())

    fun toggleGrid() {
        _state.value = _state.value.copy(gridMode = !_state.value.gridMode)
    }

    fun showMessage(message: String?) {
        _state.value = _state.value.copy(message = message, error = null)
    }

    fun showError(message: String?) {
        _state.value = _state.value.copy(error = message)
    }

    fun refreshStats() {
        viewModelScope.launch {
            val stats = runCatching { repo.stats() }.getOrNull()
            if (stats != null) _state.value = _state.value.copy(stats = stats)
        }
    }

    fun createCard(name: String, notes: String, folderId: String?, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { repo.createCard(name, notes, folderId) }
                .onSuccess { card ->
                    refreshStats()
                    onCreated(card.id)
                }
                .onFailure { showError(getApplication<Application>().localized(R.string.p23_msg_create_failed, it.message)) }
        }
    }

    fun toggleFavorite(cardId: String, favorite: Boolean) {
        viewModelScope.launch { runCatching { repo.setFavorite(cardId, favorite) } }
    }

    fun moveToTrash(cardId: String) {
        viewModelScope.launch {
            runCatching { repo.moveToTrash(cardId) }
                .onSuccess { showMessage(getApplication<Application>().localized(R.string.p23_msg_moved_trash)); refreshStats() }
                .onFailure { showError(getApplication<Application>().localized(R.string.p23_msg_move_trash_failed, it.message)) }
        }
    }

    /** 从外部文件（SAF）导入为一条新资料。 */
    fun importFromUri(uri: Uri, displayName: String?) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                showError(context.localized(R.string.p23_msg_read_failed))
                return@launch
            }
            val importedCard = context.localized(R.string.p23_msg_imported_card)
            val name = displayName?.substringBeforeLast('.')?.ifBlank { importedCard } ?: importedCard
            runCatching {
                val card = repo.createCard(name = name, notes = context.localized(R.string.p23_msg_imported_from_file, displayName ?: name))
                when (val result = repo.addSnapshotFromBytes(
                    cardId = card.id,
                    bytes = bytes,
                    source = SnapshotSource.IMPORT_FILE,
                    note = context.localized(R.string.p23_msg_import_note, displayName ?: context.localized(R.string.p23_msg_file_word)),
                    originalName = displayName
                )) {
                    is SnapshotWriteResult.Created -> showMessage(context.localized(R.string.p23_msg_imported_name, name))
                    is SnapshotWriteResult.Duplicate -> showMessage(context.localized(R.string.p23_msg_duplicate_not_imported))
                    is SnapshotWriteResult.Failed -> showError(context.localized(R.string.p23_msg_import_failed, result.reason))
                }
            }.onFailure { showError(context.localized(R.string.p23_msg_import_failed, it.message)) }
            refreshStats()
        }
    }

    fun scanLegacy(): LegacyScanState {
        return LegacyScanState(emptyList(), true)
    }

    fun loadLegacyFiles(onLoaded: (List<LibraryRepository.LegacyDumpFile>) -> Unit) {
        viewModelScope.launch {
            val files = runCatching { repo.scanLegacyDumps() }.getOrDefault(emptyList())
            onLoaded(files)
        }
    }

    fun importLegacy(files: List<LibraryRepository.LegacyDumpFile>, onDone: (LibraryRepository.ImportOutcome) -> Unit) {
        viewModelScope.launch {
            val outcome = runCatching { repo.importLegacyDumps(files) }
                .getOrElse {
                    LibraryRepository.ImportOutcome(
                        0, 0, files.size,
                        listOf(it.message ?: getApplication<Application>().localized(R.string.p23_msg_import_exception))
                    )
                }
            refreshStats()
            onDone(outcome)
        }
    }

    fun checkIntegrity(onResult: (IntegrityReport) -> Unit) {
        viewModelScope.launch {
            val missing = runCatching { repo.findMissingFiles() }.getOrDefault(emptyList())
            val orphans = runCatching { repo.findOrphanFiles() }.getOrDefault(emptyList())
            onResult(IntegrityReport(missing, orphans))
        }
    }

    fun deleteOrphans(files: List<File>, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { repo.deleteOrphanFiles(files) }
            showMessage(getApplication<Application>().localized(R.string.p23_msg_orphans_cleaned, removed))
            onDone(removed)
        }
    }

    data class IntegrityReport(val missing: List<SnapshotEntity>, val orphans: List<File>)

    data class LegacyScanState(val files: List<LibraryRepository.LegacyDumpFile>, val scanning: Boolean)
}

// ---------------------------------------------------------------------------

data class CardDetailUiState(
    val loading: Boolean = true,
    val card: de.syss.MifareClassicTool.library.data.CardEntity? = null,
    val snapshots: List<SnapshotEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val allTags: List<TagEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val missingSnapshotFiles: Set<String> = emptySet(),
    val message: String? = null,
    val error: String? = null
) {
    val cardType: CardType get() = CardType.fromName(card?.cardType)
    val maskedUid: String? get() = card?.uidDigest?.let { "•• •• •• ••" }
}

class CardDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = LibraryRepository(application, LibraryDatabaseProvider.get(application))
    private val app = application

    private val _state = MutableStateFlow(CardDetailUiState())
    val state: StateFlow<CardDetailUiState> = _state.asStateFlow()

    private var cardId: String? = null

    fun start(cardId: String) {
        if (this.cardId == cardId) return
        this.cardId = cardId
        viewModelScope.launch {
            combine(repo.observeCard(cardId), repo.observeSnapshots(cardId), repo.observeTags(), repo.observeFolders()) { card, snapshots, allTags, folders ->
                CardDetailUiState(
                    loading = false,
                    card = card,
                    snapshots = snapshots,
                    tags = repo.tagsOf(cardId),
                    allTags = allTags,
                    folders = folders,
                    missingSnapshotFiles = snapshots.filter { snap -> isMissingOnDisk(snap) }.map { it.id }.toSet()
                )
            }.collect { next -> _state.value = next }
        }
        viewModelScope.launch { runCatching { repo.touch(cardId) } }
    }

    private fun isMissingOnDisk(snapshot: SnapshotEntity): Boolean {
        val file = de.syss.MifareClassicTool.library.files.LibraryPaths
            .resolveInside(app, snapshot.relativePath) ?: return true
        return !file.exists()
    }

    fun saveMetadata(name: String, notes: String, folderId: String?) {
        val id = cardId ?: return
        viewModelScope.launch {
            runCatching { repo.updateMetadata(id, name, notes, folderId) }
                .onSuccess { _state.value = _state.value.copy(message = app.localized(R.string.p23_msg_saved)) }
                .onFailure { _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_save_failed, it.message)) }
        }
    }

    fun toggleFavorite() {
        val card = _state.value.card ?: return
        viewModelScope.launch { runCatching { repo.setFavorite(card.id, !card.isFavorite) } }
    }

    fun setTags(tagIds: Set<String>) {
        val id = cardId ?: return
        viewModelScope.launch { runCatching { repo.setTags(id, tagIds) } }
    }

    fun createTag(name: String) {
        viewModelScope.launch {
            runCatching { repo.createTag(name) }
                .onSuccess { tag ->
                    if (tag != null && cardId != null) {
                        repo.setTags(cardId!!, repo.tagsOf(cardId!!).map { it.id }.toSet() + tag.id)
                    }
                }
                .onFailure { _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_tag_failed, it.message)) }
        }
    }

    fun ensureFolder(name: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val folder = runCatching { repo.ensureFolder(name) }.getOrNull()
            onDone(folder?.id)
        }
    }

    fun deleteSnapshot(snapshotId: String) {
        viewModelScope.launch {
            val ok = runCatching { repo.deleteSnapshot(snapshotId) }.getOrDefault(false)
            _state.value = _state.value.copy(
                message = if (ok) app.localized(R.string.p23_msg_snapshot_deleted) else null,
                error = if (ok) null else app.localized(R.string.p23_msg_snapshot_delete_failed)
            )
        }
    }

    fun restoreSnapshot(snapshotId: String) {
        val id = cardId ?: return
        viewModelScope.launch {
            val snapshot = repo.getSnapshot(snapshotId)
            if (snapshot == null) {
                _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_snapshot_not_found))
                return@launch
            }
            when (val result = repo.addSnapshotFromSnapshot(id, snapshot, SnapshotSource.RESTORE, app.localized(R.string.p23_msg_restored_from, snapshot.createdAt))) {
                is SnapshotWriteResult.Created -> _state.value = _state.value.copy(message = app.localized(R.string.p23_msg_restored_new_version))
                is SnapshotWriteResult.Duplicate -> _state.value = _state.value.copy(message = app.localized(R.string.p23_msg_already_current))
                is SnapshotWriteResult.Failed -> _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_restore_failed, result.reason))
            }
        }
    }

    fun setCurrent(snapshotId: String) {
        val id = cardId ?: return
        viewModelScope.launch { runCatching { repo.setCurrentSnapshot(id, snapshotId) } }
    }

    fun updateSnapshotNote(snapshotId: String, note: String) {
        viewModelScope.launch { runCatching { repo.updateSnapshotNote(snapshotId, note) } }
    }

    fun addSnapshotFromUri(uri: Uri, displayName: String?, note: String) {
        val id = cardId ?: return
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_read_failed))
                return@launch
            }
            when (val result = repo.addSnapshotFromBytes(id, bytes, SnapshotSource.IMPORT_FILE, note, displayName)) {
                is SnapshotWriteResult.Created -> _state.value = _state.value.copy(message = app.localized(R.string.p23_msg_version_added))
                is SnapshotWriteResult.Duplicate -> _state.value = _state.value.copy(message = app.localized(R.string.p23_msg_content_exists))
                is SnapshotWriteResult.Failed -> _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_add_failed, result.reason))
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun showError(message: String) {
        _state.value = _state.value.copy(error = message)
    }

    suspend fun snapshotText(snapshot: SnapshotEntity): List<String>? = repo.readSnapshotText(snapshot)

    /** 读取快照文本（回调版，供 Compose 调用）。 */
    fun snapshotText(snapshot: SnapshotEntity, onResult: (List<String>?) -> Unit) {
        viewModelScope.launch { onResult(repo.readSnapshotText(snapshot)) }
    }

    /** 读取快照文本用于 M1 诊断。 */
    fun readSnapshotForDiagnostics(snapshot: SnapshotEntity, onResult: (Array<String>?) -> Unit) {
        viewModelScope.launch {
            val lines = repo.readSnapshotText(snapshot)
            onResult(lines?.toTypedArray())
        }
    }

    fun snapshotFile(snapshot: SnapshotEntity, onResolved: (File?) -> Unit) {
        viewModelScope.launch { onResolved(repo.snapshotAbsolutePath(snapshot)) }
    }

    fun moveToTrash(onDone: () -> Unit) {
        val id = cardId ?: return
        viewModelScope.launch {
            runCatching { repo.moveToTrash(id) }
                .onSuccess { onDone() }
        }
    }

    /** 诊断摘要：从当前快照文本重新生成，便于展示在详情页。 */
    fun diagnosisFor(snapshot: SnapshotEntity, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val lines = repo.readSnapshotText(snapshot)
            if (lines == null) {
                onResult(null)
                return@launch
            }
            val summary = de.syss.MifareClassicTool.library.files.SnapshotAnalyzer.summarize(lines)
            onResult(summary?.compact())
        }
    }
}

// ---------------------------------------------------------------------------

data class BackupUiState(
    val busy: Boolean = false,
    val phase: String = "",
    val progress: Float = 0f,
    val message: String? = null,
    val error: String? = null,
    val preview: de.syss.MifareClassicTool.library.backup.RestorePreview? = null,
    val sessionActive: Boolean = false,
    val lastBackupPath: String? = null,
    /** 本次备份包含的资料 id，等待"导出成功"后再用于更新最近备份时间。 */
    val lastBackupCardIds: List<String> = emptyList(),
    /** 导出是否成功：false 时不得宣称"最近备份"已更新。 */
    val lastExportSucceeded: Boolean = false
)

class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application
    private val db = LibraryDatabaseProvider.get(application)
    private val repo = LibraryRepository(application, db)
    private val engine = BackupEngine(application, db)

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private var session: RestoreSession? = null

    fun reset() {
        session?.discard()
        session = null
        _state.value = BackupUiState()
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun showLocalError(message: String) {
        _state.value = _state.value.copy(error = message)
    }

    fun createBackup(target: File, password: CharArray, scope: de.syss.MifareClassicTool.library.backup.BackupScope) {
        _state.value = _state.value.copy(busy = true, error = null, message = null, progress = 0f)
        viewModelScope.launch {
            val versionName = runCatching { Common.getVersionName() }.getOrNull() ?: "1.1.0"
            val result = withContext(Dispatchers.IO) {
                engine.createBackup(
                    targetFile = target,
                    password = password,
                    scope = scope,
                    appVersion = versionName,
                    markBackedUp = false
                ) { progress: BackupProgress ->
                    _state.value = _state.value.copy(
                        phase = progress.phase,
                        progress = if (progress.total > 0) progress.current.toFloat() / progress.total else 0f
                    )
                }
            }
            result.onSuccess { created ->
                _state.value = _state.value.copy(
                    busy = false,
                    progress = 1f,
                    phase = "",
                    message = app.localized(R.string.p23_msg_backup_created, created.cards, created.snapshots, created.sizeBytes / 1024),
                    lastBackupPath = created.file.absolutePath,
                    lastBackupCardIds = created.includedCardIds,
                    lastExportSucceeded = false
                )
            }.onFailure {
                _state.value = _state.value.copy(busy = false, error = app.localized(R.string.p23_msg_backup_failed, it.message))
            }
            password.fill('\u0000')
        }
    }

    fun forgetBackupPath() {
        _state.value = _state.value.copy(
            lastBackupPath = null,
            lastBackupCardIds = emptyList(),
            lastExportSucceeded = false
        )
    }

    /** 由界面在把备份文件真正写到用户选定位置后调用。 */
    fun markExportFinished(success: Boolean) {
        val ids = _state.value.lastBackupCardIds
        if (!success) {
            _state.value = _state.value.copy(lastExportSucceeded = false)
            return
        }
        _state.value = _state.value.copy(lastExportSucceeded = true)
        if (ids.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.markBackedUp(ids) }
        }
    }

    fun openBackup(file: File, password: CharArray) {
        _state.value = _state.value.copy(busy = true, progress = 0f, preview = null, error = null, message = null)
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.open(file, password) }) {
                is BackupOpenResult.Failure -> {
                    _state.value = _state.value.copy(busy = false, error = result.reason)
                }
                is BackupOpenResult.Success -> {
                    session?.discard()
                    session = result.session
                    _state.value = _state.value.copy(
                        busy = false,
                        preview = result.session.preview,
                        sessionActive = true
                    )
                }
            }
            password.fill('\u0000')
        }
    }

    fun applyRestore(strategy: RestoreStrategy) {
        val active = session ?: run {
            _state.value = _state.value.copy(error = app.localized(R.string.p23_msg_no_pending_backup))
            return
        }
        _state.value = _state.value.copy(busy = true, phase = app.localized(R.string.p23_msg_restoring), progress = 0f)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                engine.apply(active, strategy) { progress ->
                    _state.value = _state.value.copy(
                        phase = progress.phase,
                        progress = if (progress.total > 0) progress.current.toFloat() / progress.total else 0f
                    )
                }
            }
            result.onSuccess { restored ->
                session = null
                _state.value = _state.value.copy(
                    busy = false,
                    progress = 1f,
                    phase = "",
                    sessionActive = false,
                    preview = null,
                    message = app.localized(R.string.p23_msg_restore_done, restored.importedCards, restored.importedSnapshots) +
                        if (restored.skippedCards > 0) app.localized(R.string.p23_msg_restore_skipped, restored.skippedCards) else ""
                )
            }.onFailure {
                _state.value = _state.value.copy(busy = false, error = app.localized(R.string.p23_msg_restore_failed, it.message))
            }
        }
    }

    fun cancelRestore() {
        session?.discard()
        session = null
        _state.value = _state.value.copy(sessionActive = false, preview = null, busy = false)
    }

    override fun onCleared() {
        session?.discard()
        super.onCleared()
    }
}
