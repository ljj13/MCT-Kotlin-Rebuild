package de.syss.MifareClassicTool.editor.domain

/**
 * P21.3：编辑历史（撤销 / 重做）。
 *
 * 以差量记录为单位：一次用户动作 = 一个 [EditorEdit]，内部按字节保存 before/after，
 * 不复制整份文档。历史有界（条数与字节变更总数双上限），保存成功后由
 * [EditorSession.markSaved] 清空。
 */
class EditorHistory(
    private val maxEntries: Int = 200,
    private val maxChanges: Int = 100_000
) {
    private val undoStack = ArrayDeque<EditorEdit>()
    private val redoStack = ArrayDeque<EditorEdit>()
    private var totalChanges = 0

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun push(edit: EditorEdit) {
        if (edit.changes.isEmpty()) return
        undoStack.addLast(edit)
        totalChanges += edit.size
        redoStack.clear()
        while (undoStack.size > maxEntries || (totalChanges > maxChanges && undoStack.size > 1)) {
            totalChanges -= undoStack.removeFirst().size
        }
    }

    fun undo(): EditorEdit? {
        val edit = undoStack.removeLastOrNull() ?: return null
        totalChanges -= edit.size
        redoStack.addLast(edit)
        return edit
    }

    fun redo(): EditorEdit? {
        val edit = redoStack.removeLastOrNull() ?: return null
        totalChanges += edit.size
        undoStack.addLast(edit)
        return edit
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        totalChanges = 0
    }
}

/** 编辑请求结果。 */
sealed class EditResult {
    data class Applied(val edit: EditorEdit) : EditResult()
    data class Rejected(val reason: String) : EditResult()
}

/**
 * P21.1 / P21.3：编辑会话。
 *
 * 持有当前文档、基线文档（打开时 / 上次保存时）、编辑历史与只读策略。
 * 所有编辑都经过 [editable] 校验：厂商块、扇区 trailer、未读取块默认不可编辑。
 */
class EditorSession(
    initial: EditorDocument,
    readOnly: Boolean = false,
    var allowTrailerEdit: Boolean = false,
    val history: EditorHistory = EditorHistory(),
    /** 历史快照 / 显式锁定：开启时 [readOnly] 永远不能被解除，直到保存为新版本并重建会话。 */
    val librarySnapshotLocked: Boolean = false
) {
    var readOnly: Boolean = readOnly || librarySnapshotLocked
        set(value) {
            // 即使有人直接赋值，也不能绕过快照只读锁。
            field = if (librarySnapshotLocked) true else value
        }

    var document: EditorDocument = initial
        private set

    /** 基线：用于「恢复初始状态」与脏标记判断。 */
    var baseline: EditorDocument = initial
        private set

    /**
     * 从磁盘草稿恢复时，基线只能取草稿正文本身；但相对原文件/资料库版本它仍是未保存更改。
     * 该标记让恢复出的草稿保持“脏”状态，直到真正保存/导出，避免直接退出时草稿被清掉。
     */
    private var restoredDraftDirty: Boolean = false

    val isDirty: Boolean get() = restoredDraftDirty || !document.contentEquals(baseline)

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    fun markSaved(newBaseline: EditorDocument = document) {
        baseline = newBaseline
        document = newBaseline
        history.clear()
        restoredDraftDirty = false
    }

    /** 标记本会话由尚未保存的草稿恢复；[markSaved] 后清除。 */
    fun markRestoredDraftDirty() {
        restoredDraftDirty = true
    }

    /**
     * 受控切换只读状态。返回 false 表示被 [librarySnapshotLocked] 拒绝；
     * UI 应展示错误而不是修改底层的只读布尔。
     */
    fun setReadOnly(value: Boolean): Boolean {
        if (librarySnapshotLocked && !value) {
            readOnly = true
            return false
        }
        readOnly = value
        return true
    }

    /** 判断单字节是否可编辑，并给出原因。 */
    fun editableReason(ordinal: Int, byteInBlock: Int): String? {
        if (readOnly) return "当前处于只读模式"
        val block = document.blockAt(ordinal) ?: return "该位置不存在"
        if (!block.isRead) return "该块未读取或内容不可解析，禁止编辑"
        if (byteInBlock !in 0 until EditorBlock.BLOCK_SIZE) return "字节索引越界"
        if (block.isManufacturer) return "厂商块（UID/BCC/SAK）为结构敏感字段，只读"
        if (block.isTrailer && !allowTrailerEdit) return "扇区 trailer（密钥 / 访问条件）默认只读，可在设置中开启"
        return null
    }

    fun editable(ordinal: Int, byteInBlock: Int): Boolean = editableReason(ordinal, byteInBlock) == null

    /** 取选区字节；若区间内存在不可读块则返回 null。 */
    fun bytesOf(selection: EditorSelection): ByteArray? {
        val out = ByteArray(selection.length)
        for (p in selection.first..selection.last) {
            val block = document.blockAt(EditorPosition.ordinalOf(p)) ?: return null
            val bytes = block.currentBytes ?: return null
            out[p - selection.first] = bytes[EditorPosition.byteOf(p)]
        }
        return out
    }

    /** 从左到右依次填充 [values]（超出选区长度时截断）。 */
    fun applyBytes(selection: EditorSelection, values: ByteArray, label: String): EditResult {
        if (values.isEmpty()) return EditResult.Rejected("没有要写入的数据")
        val count = minOf(values.size, selection.length)
        val changes = ArrayList<EditorByteChange>(count)
        for (i in 0 until count) {
            val position = selection.first + i
            val ordinal = EditorPosition.ordinalOf(position)
            val byteInBlock = EditorPosition.byteOf(position)
            editableReason(ordinal, byteInBlock)?.let { return EditResult.Rejected(it) }
            val block = document.blockAt(ordinal) ?: return EditResult.Rejected("该位置不存在")
            val current = block.currentBytes ?: return EditResult.Rejected("该块未读取")
            val before = current[byteInBlock]
            val after = values[i]
            if (before != after) {
                changes += EditorByteChange(position, before, after)
            }
        }
        if (changes.isEmpty()) return EditResult.Rejected("内容没有变化")
        val edit = EditorEdit(label, changes)
        document = applyForward(document, edit)
        history.push(edit)
        return EditResult.Applied(edit)
    }

    fun undo(): Boolean {
        val edit = history.undo() ?: return false
        document = applyBackward(document, edit)
        return true
    }

    fun redo(): Boolean {
        val edit = history.redo() ?: return false
        document = applyForward(document, edit)
        return true
    }

    /** 恢复到打开时 / 上次保存时的内容，作为一个可撤销动作。 */
    fun revertToBaseline(): Boolean {
        val changes = ArrayList<EditorByteChange>()
        for (ordinal in document.blocks.indices) {
            val current = document.blockAt(ordinal)?.currentBytes ?: continue
            val base = baseline.blockAt(ordinal)?.currentBytes ?: continue
            for (i in 0 until minOf(current.size, base.size)) {
                if (current[i] != base[i]) {
                    changes += EditorByteChange(EditorPosition.pack(ordinal, i), current[i], base[i])
                }
            }
        }
        if (changes.isEmpty()) return false
        val edit = EditorEdit("恢复初始状态", changes)
        document = applyForward(document, edit)
        history.push(edit)
        return true
    }

    fun validation(): EditorValidationResult {
        val issues = ArrayList(document.issues)
        if (document.sectors.isEmpty()) {
            issues += EditorIssue(EditorIssue.Severity.BLOCKING, "文档没有可用扇区")
        }
        return EditorValidationResult(issues)
    }

    private fun applyForward(document: EditorDocument, edit: EditorEdit): EditorDocument =
        applyChanges(document, edit.changes) { it.after }

    private fun applyBackward(document: EditorDocument, edit: EditorEdit): EditorDocument =
        applyChanges(document, edit.changes) { it.before }

    private fun applyChanges(
        source: EditorDocument,
        changes: List<EditorByteChange>,
        pick: (EditorByteChange) -> Byte
    ): EditorDocument {
        val byOrdinal = changes.groupBy { EditorPosition.ordinalOf(it.position) }
        val sectors = source.sectors.map { sector ->
            val blocks = sector.blocks.map { block ->
                val edits = byOrdinal[block.ordinal]
                if (edits.isNullOrEmpty() || block.currentBytes == null) {
                    block
                } else {
                    val bytes = block.currentBytes.copyOf()
                    for (change in edits) {
                        val offset = EditorPosition.byteOf(change.position)
                        if (offset in bytes.indices) bytes[offset] = pick(change)
                    }
                    EditorBlock(
                        ordinal = block.ordinal,
                        sectorNumber = block.sectorNumber,
                        blockInSector = block.blockInSector,
                        status = block.status,
                        originalBytes = block.originalBytes,
                        currentBytes = bytes
                    )
                }
            }
            val readCount = blocks.count { it.isRead }
            val status = when {
                readCount == blocks.size -> EditorSectorStatus.READ
                readCount == 0 -> EditorSectorStatus.UNREAD
                else -> EditorSectorStatus.PARTIAL
            }
            EditorSector(sector.number, status, blocks, sector.errorLine)
        }
        return EditorDocument(
            sectors = sectors,
            issues = source.issues,
            wellFormed = source.wellFormed,
            hasOpaqueData = source.hasOpaqueData
        )
    }
}
