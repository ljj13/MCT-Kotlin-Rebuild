package de.syss.MifareClassicTool.library.ui

import android.content.Context
import android.content.Intent

/**
 * 统一分析中心的显式只读入口契约。
 *
 * 所有入口最终都进入同一个 [LibraryAnalysisActivity]，不新增重复的分析页面。
 * 传入的 dump 文本只存在于 Intent 与内存，不写回编辑器、资料库或文件。
 */
object AnalysisCenterIntents {
    const val EXTRA_SNAPSHOT_ID = "de.syss.MifareClassicTool.analysis.SNAPSHOT_ID"
    const val EXTRA_EDITOR_NAME = "de.syss.MifareClassicTool.analysis.EDITOR_NAME"
    const val EXTRA_EDITOR_LINES = "de.syss.MifareClassicTool.analysis.EDITOR_LINES"
    const val EXTRA_DIFF_A = "de.syss.MifareClassicTool.analysis.DIFF_A"
    const val EXTRA_DIFF_B = "de.syss.MifareClassicTool.analysis.DIFF_B"
    const val EXTRA_TARGET_TAB = "de.syss.MifareClassicTool.analysis.TARGET_TAB"

    fun open(context: Context, targetTab: Int? = null): Intent =
        Intent(context, LibraryAnalysisActivity::class.java).apply {
            targetTab?.let { putExtra(EXTRA_TARGET_TAB, it) }
        }

    fun snapshot(context: Context, snapshotId: String): Intent =
        open(context).putExtra(EXTRA_SNAPSHOT_ID, snapshotId)

    fun editorBuffer(context: Context, fileName: String, lines: Array<String>): Intent =
        open(context).apply {
            putExtra(EXTRA_EDITOR_NAME, fileName)
            putStringArrayListExtra(EXTRA_EDITOR_LINES, ArrayList(lines.toList()))
        }

    fun diff(context: Context, snapshotA: String?, snapshotB: String?): Intent =
        open(context, targetTab = 1).apply {
            snapshotA?.let { putExtra(EXTRA_DIFF_A, it) }
            snapshotB?.let { putExtra(EXTRA_DIFF_B, it) }
        }
}
