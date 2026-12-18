package de.syss.MifareClassicTool.editor.draft

import android.content.Context
import de.syss.MifareClassicTool.editor.domain.DumpDocumentCodec
import de.syss.MifareClassicTool.editor.domain.EditorDocument
import de.syss.MifareClassicTool.editor.domain.EditorSelection
import de.syss.MifareClassicTool.editor.domain.EditorSourceKind
import de.syss.MifareClassicTool.library.files.AtomicFileStore
import de.syss.MifareClassicTool.library.files.Hashing
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter

/** 草稿元信息（列表页展示用，不解析正文）。 */
data class EditorDraftMeta(
    val id: String,
    val title: String,
    val sourcePath: String?,
    val updatedAt: Long,
    val blockCount: Int,
    val dirty: Boolean,
    val readOnly: Boolean,
    /** P24：可选来源，旧草稿文件缺字段时为 null。 */
    val cardId: String? = null,
    val snapshotId: String? = null,
    val sourceKind: EditorSourceKind? = null,
    val librarySnapshotLocked: Boolean = false
)

/** 完整草稿。 */
data class EditorDraft(
    val id: String,
    val title: String,
    val sourcePath: String?,
    val sourceSha256: String?,
    val updatedAt: Long,
    val readOnly: Boolean,
    val selection: EditorSelection?,
    val lines: List<String>,
    val dirty: Boolean,
    /** P24：可选来源，向后兼容旧版 JSON。 */
    val cardId: String? = null,
    val snapshotId: String? = null,
    val sourceKind: EditorSourceKind? = null,
    val librarySnapshotLocked: Boolean = false
) {
    fun toDocument(): EditorDocument = DumpDocumentCodec.parse(lines.toTypedArray())

    companion object {
        const val FORMAT_VERSION = 1
    }
}

/**
 * P21.4：编辑器草稿持久化。
 *
 * - 只写在应用私有目录 `filesDir/MifareClassicTool/editor-drafts/`，不上传、不写日志。
 * - 复用 P20.12 的 [AtomicFileStore]：写临时文件 → fsync → 原子替换，失败保留旧草稿。
 * - 每个草稿一个 `.json` 文件，文件名即文档 ID。
 * - 不依赖 Bundle：进程被杀后仍可通过 [list] 发现并恢复。
 */
class EditorDraftStore(private val rootDir: File) {

    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, "MifareClassicTool/editor-drafts")
    )

    private fun dir(): File = rootDir.apply { mkdirs() }

    fun fileOf(id: String): File = File(dir(), "$id.json")

    fun save(draft: EditorDraft): Boolean {
        val json = JSONObject().apply {
            put("version", EditorDraft.FORMAT_VERSION)
            put("id", draft.id)
            put("title", draft.title)
            put("sourcePath", draft.sourcePath)
            put("sourceSha256", draft.sourceSha256)
            put("updatedAt", draft.updatedAt)
            put("readOnly", draft.readOnly)
            put("dirty", draft.dirty)
            draft.cardId?.let { put("cardId", it) }
            draft.snapshotId?.let { put("snapshotId", it) }
            draft.sourceKind?.let { put("sourceKind", it.name) }
            put("librarySnapshotLocked", draft.librarySnapshotLocked)
            draft.selection?.let {
                put("selectionStart", it.start)
                put("selectionEnd", it.end)
            }
            put("lines", JSONArray(draft.lines))
        }
        val result = AtomicFileStore.write(fileOf(draft.id)) { out ->
            OutputStreamWriter(out, Charsets.UTF_8).use { it.write(json.toString()) }
        }
        return result.ok
    }

    fun list(): List<EditorDraftMeta> = dir().listFiles { f -> f.isFile && f.name.endsWith(".json") }
        ?.mapNotNull { file -> runCatching { metaOf(readJson(file)) }.getOrNull() }
        ?.sortedByDescending { it.updatedAt }
        ?: emptyList()

    fun load(id: String): EditorDraft? = runCatching {
        val file = fileOf(id)
        if (!file.exists()) return null
        val json = readJson(file)
        val lines = json.getJSONArray("lines").let { array ->
            (0 until array.length()).map { array.getString(it) }
        }
        EditorDraft(
            id = json.getString("id"),
            title = json.optString("title", ""),
            sourcePath = json.stringOrNull("sourcePath"),
            sourceSha256 = json.stringOrNull("sourceSha256"),
            updatedAt = json.optLong("updatedAt", 0L),
            readOnly = json.optBoolean("readOnly", false),
            selection = if (json.has("selectionStart")) {
                EditorSelection(json.getInt("selectionStart"), json.getInt("selectionEnd"))
            } else {
                null
            },
            lines = lines,
            dirty = json.optBoolean("dirty", true),
            cardId = json.stringOrNull("cardId"),
            snapshotId = json.stringOrNull("snapshotId"),
            sourceKind = parseSourceKind(json.stringOrNull("sourceKind")),
            librarySnapshotLocked = json.optBoolean("librarySnapshotLocked", false)
        )
    }.getOrNull()

    fun delete(id: String): Boolean = runCatching { fileOf(id).delete() }.getOrDefault(false)

    /** 清理过期草稿（默认 14 天）。 */
    fun cleanup(maxAgeDays: Int = 14): Int {
        val cutoff = System.currentTimeMillis() - maxAgeDays * 24L * 60L * 60L * 1000L
        var removed = 0
        list().filter { it.updatedAt < cutoff }.forEach { meta ->
            if (delete(meta.id)) removed++
        }
        return removed
    }

    /** 校验草稿引用的源文件是否已被外部修改（冲突提示用）。 */
    fun sourceChanged(draft: EditorDraft): Boolean {
        val path = draft.sourcePath ?: return false
        val hash = draft.sourceSha256 ?: return false
        val file = File(path)
        if (!file.exists()) return true
        val current = runCatching { Hashing.sha256(file) }.getOrNull() ?: return false
        return current != hash
    }

    private fun readJson(file: File): JSONObject =
        JSONObject(file.readText(Charsets.UTF_8))

    private fun JSONObject.stringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun parseSourceKind(name: String?): EditorSourceKind? =
        name?.let { raw -> EditorSourceKind.entries.firstOrNull { it.name == raw } }

    private fun metaOf(json: JSONObject): EditorDraftMeta {
        val lines = json.optJSONArray("lines")
        return EditorDraftMeta(
            id = json.getString("id"),
            title = json.optString("title", ""),
            sourcePath = json.stringOrNull("sourcePath"),
            updatedAt = json.optLong("updatedAt", 0L),
            blockCount = lines?.length() ?: 0,
            dirty = json.optBoolean("dirty", true),
            readOnly = json.optBoolean("readOnly", false),
            cardId = json.stringOrNull("cardId"),
            snapshotId = json.stringOrNull("snapshotId"),
            sourceKind = parseSourceKind(json.stringOrNull("sourceKind")),
            librarySnapshotLocked = json.optBoolean("librarySnapshotLocked", false)
        )
    }
}
