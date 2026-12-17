package de.syss.MifareClassicTool.editor.domain

/**
 * P24：编辑器来源类型。
 *
 * 仅作为草稿的去向提示与恢复策略输入；旧版草稿 JSON 没有该字段时保持 null。
 */
enum class EditorSourceKind { FILE, LINES, SNAPSHOT, UNKNOWN }

/** 快照打开判定结果。无效/历史快照或显式锁定不可解锁；显式只读只影响初始状态。 */
data class EditorSnapshotAccessDecision(
    val allowed: Boolean,
    val isCurrent: Boolean,
    val readOnly: Boolean,
    val librarySnapshotLocked: Boolean
)

/** P24：快照打开与只读/锁定语义的纯逻辑（不依赖 Android / Room）。 */
object EditorOpenPolicy {

    /**
     * @param requestedCardId 调用方声明的资料条目 ID
     * @param requestedSnapshotId 调用方声明的快照 ID
     * @param snapshotCardId 仓库中该快照真实归属的 cardId
     * @param currentSnapshotId 仓库中该资料条目当前的 currentSnapshotId
     * @param cardExists 资料条目是否存在
     * @param explicitReadOnly intent 的 EXTRA_READ_ONLY（或草稿保存的 readOnly）
     * @param explicitLocked intent 的 EXTRA_LIBRARY_SNAPSHOT_LOCKED（或草稿保存的锁定）
     */
    fun resolveSnapshotAccess(
        requestedCardId: String?,
        requestedSnapshotId: String?,
        snapshotCardId: String?,
        currentSnapshotId: String?,
        cardExists: Boolean = true,
        explicitReadOnly: Boolean = false,
        explicitLocked: Boolean = false
    ): EditorSnapshotAccessDecision {
        val ownershipValid = !requestedCardId.isNullOrBlank() &&
            !requestedSnapshotId.isNullOrBlank() &&
            cardExists &&
            snapshotCardId != null &&
            snapshotCardId == requestedCardId
        if (!ownershipValid) {
            return EditorSnapshotAccessDecision(
                allowed = false,
                isCurrent = false,
                readOnly = true,
                librarySnapshotLocked = true
            )
        }
        val isCurrent = currentSnapshotId == requestedSnapshotId
        // `readOnly` 是初始展示/编辑状态，`librarySnapshotLocked` 才是不可绕过的安全锁：
        // 只有历史快照、归属异常或显式锁定才加锁；当前快照的显式只读仍允许用户手动解除。
        val locked = !isCurrent || explicitLocked
        return EditorSnapshotAccessDecision(
            allowed = true,
            isCurrent = isCurrent,
            readOnly = locked || explicitReadOnly,
            librarySnapshotLocked = locked
        )
    }

    /** 非快照来源：显式只读或快照锁都至少让本次打开为只读。 */
    fun effectiveReadOnly(readOnly: Boolean, librarySnapshotLocked: Boolean): Boolean =
        readOnly || librarySnapshotLocked
}

/** 保存前校验门禁结果。 */
data class EditorSaveGateResult(
    val allowed: Boolean,
    val blockingIssues: List<EditorIssue>,
    val warningIssues: List<EditorIssue>
)

/** 原文件写入前的磁盘一致性检查结果。 */
sealed interface EditorSourceWriteCheck {
    data object Allowed : EditorSourceWriteCheck

    data class Conflict(
        val expectedSha256: String?,
        val actualSha256: String?
    ) : EditorSourceWriteCheck
}

enum class EditorLibrarySaveOutcome { CREATED, DUPLICATE, FAILED }

/** 保存资料库结果对应的状态迁移决定。 */
data class EditorLibrarySaveDecision(
    val markSaved: Boolean,
    val clearDraft: Boolean,
    val newLibrarySnapshotId: String?,
    val unlockLibrarySnapshot: Boolean,
    val existingSnapshotId: String?
)

/**
 * P24：保存策略纯函数。
 *
 * - 所有写出目标（导出、资料库、原文件）先经过 [checkValidation]；
 * - 覆盖原文件前必须通过 [checkSourceWrite]（期望哈希为空表示无基线可核对）；
 * - 资料库 Created 才更新到新快照并解除锁；Duplicate 视为内容已持久化并清草稿，
 *   但不切换当前快照引用；Failed 不丢草稿、不标记已保存。
 */
object EditorSavePolicy {

    fun checkValidation(validation: EditorValidationResult): EditorSaveGateResult {
        val blocking = validation.blocking
        return EditorSaveGateResult(
            allowed = blocking.isEmpty(),
            blockingIssues = blocking,
            warningIssues = validation.warnings
        )
    }

    fun checkSourceWrite(
        expectedSha256: String?,
        actualSha256: String?,
        alreadyConflicted: Boolean = false
    ): EditorSourceWriteCheck {
        if (alreadyConflicted) {
            return EditorSourceWriteCheck.Conflict(expectedSha256, actualSha256)
        }
        if (expectedSha256 != null && expectedSha256 != actualSha256) {
            return EditorSourceWriteCheck.Conflict(expectedSha256, actualSha256)
        }
        return EditorSourceWriteCheck.Allowed
    }

    fun decideLibrarySave(
        outcome: EditorLibrarySaveOutcome,
        createdSnapshotId: String? = null,
        existingSnapshotId: String? = null
    ): EditorLibrarySaveDecision = when (outcome) {
        EditorLibrarySaveOutcome.CREATED -> EditorLibrarySaveDecision(
            markSaved = true,
            clearDraft = true,
            newLibrarySnapshotId = createdSnapshotId,
            unlockLibrarySnapshot = true,
            existingSnapshotId = null
        )
        EditorLibrarySaveOutcome.DUPLICATE -> EditorLibrarySaveDecision(
            markSaved = true,
            clearDraft = true,
            newLibrarySnapshotId = null,
            unlockLibrarySnapshot = false,
            existingSnapshotId = existingSnapshotId
        )
        EditorLibrarySaveOutcome.FAILED -> EditorLibrarySaveDecision(
            markSaved = false,
            clearDraft = false,
            newLibrarySnapshotId = null,
            unlockLibrarySnapshot = false,
            existingSnapshotId = null
        )
    }
}
