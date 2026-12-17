package de.syss.MifareClassicTool.library.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 备份清单。
 *
 * 清单本身在密文内部，受 GCM 认证保护；任何字段被篡改都会导致解密失败，
 * 因此"伪造 Manifest"只能在密码已知的前提下发生，且仍受结构与哈希双重校验。
 */
data class BackupManifest(
    val formatVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val dbSchemaVersion: Int,
    val cards: List<BackupCard>,
    val snapshots: List<BackupSnapshot>,
    val tags: List<BackupTag>,
    val folders: List<BackupFolder>,
    val refs: List<BackupRef>,
    val entries: List<BackupEntry>,
    val settings: Map<String, String> = emptyMap()
) {
    fun toJson(): String {
        val root = JSONObject()
        root.put("formatVersion", formatVersion)
        root.put("keep", 0)
        root.put("appVersion", appVersion)
        root.put("createdAt", createdAt)
        root.put("dbSchemaVersion", dbSchemaVersion)
        root.put("cards", JSONArray(cards.map { it.toJson() }))
        root.put("snapshots", JSONArray(snapshots.map { it.toJson() }))
        root.put("tags", JSONArray(tags.map { it.toJson() }))
        root.put("folders", JSONArray(folders.map { it.toJson() }))
        root.put("refs", JSONArray(refs.map { it.toJson() }))
        root.put("entries", JSONArray(entries.map { it.toJson() }))
        val s = JSONObject()
        settings.forEach { (k, v) -> s.put(k, v) }
        root.put("settings", s)
        return root.toString()
    }

    companion object {
        const val CURRENT_FORMAT = 1

        fun fromJson(text: String): BackupManifest {
            val root = JSONObject(text)
            val formatVersion = root.optInt("formatVersion", -1)
            if (formatVersion != CURRENT_FORMAT) {
                throw IllegalArgumentException("不支持的清单版本：$formatVersion")
            }
            return BackupManifest(
                formatVersion = formatVersion,
                appVersion = root.optString("appVersion", "unknown"),
                createdAt = root.optLong("createdAt", 0L),
                dbSchemaVersion = root.optInt("dbSchemaVersion", 0),
                cards = root.optJSONArray("cards").objects { BackupCard.fromJson(it) },
                snapshots = root.optJSONArray("snapshots").objects { BackupSnapshot.fromJson(it) },
                tags = root.optJSONArray("tags").objects { BackupTag.fromJson(it) },
                folders = root.optJSONArray("folders").objects { BackupFolder.fromJson(it) },
                refs = root.optJSONArray("refs").objects { BackupRef.fromJson(it) },
                entries = root.optJSONArray("entries").objects { BackupEntry.fromJson(it) },
                settings = root.optJSONObject("settings")?.let { obj ->
                    obj.keys().asSequence().associateWith { obj.optString(it) }
                } ?: emptyMap()
            )
        }
    }
}

data class BackupCard(
    val id: String,
    val name: String,
    val notes: String,
    val folderId: String?,
    val cardType: String,
    val sectorCount: Int?,
    val isFavorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val lastAccessedAt: Long?,
    val currentSnapshotId: String?,
    val deletedAt: Long?,
    val uidDigest: String?,
    val legacyPath: String?
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("notes", notes)
        put("folderId", folderId ?: JSONObject.NULL)
        put("cardType", cardType)
        put("sectorCount", sectorCount ?: JSONObject.NULL)
        put("isFavorite", isFavorite)
        put("createdAt", createdAt); put("updatedAt", updatedAt)
        put("lastAccessedAt", lastAccessedAt ?: JSONObject.NULL)
        put("currentSnapshotId", currentSnapshotId ?: JSONObject.NULL)
        put("deletedAt", deletedAt ?: JSONObject.NULL)
        put("uidDigest", uidDigest ?: JSONObject.NULL)
        put("legacyPath", legacyPath ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject) = BackupCard(
            id = o.getString("id"),
            name = o.optString("name", "未命名"),
            notes = o.optString("notes", ""),
            folderId = o.nullableString("folderId"),
            cardType = o.optString("cardType", "UNKNOWN"),
            sectorCount = o.nullableInt("sectorCount"),
            isFavorite = o.optBoolean("isFavorite", false),
            createdAt = o.optLong("createdAt", 0L),
            updatedAt = o.optLong("updatedAt", 0L),
            lastAccessedAt = o.nullableLong("lastAccessedAt"),
            currentSnapshotId = o.nullableString("currentSnapshotId"),
            deletedAt = o.nullableLong("deletedAt"),
            uidDigest = o.nullableString("uidDigest"),
            legacyPath = o.nullableString("legacyPath")
        )
    }
}

data class BackupSnapshot(
    val id: String,
    val cardId: String,
    val createdAt: Long,
    val source: String,
    val note: String,
    val format: String,
    val sizeBytes: Long,
    val sha256: String,
    val relativePath: String,
    val diagnosticSummary: String?,
    val uidDigest: String?,
    val sectorCount: Int?,
    val originalFileName: String?,
    /** zip 内的条目路径，例如 files/ab12.dump。 */
    val entryPath: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("cardId", cardId); put("createdAt", createdAt)
        put("source", source); put("note", note); put("format", format)
        put("sizeBytes", sizeBytes); put("sha256", sha256)
        put("relativePath", relativePath)
        put("diagnosticSummary", diagnosticSummary ?: JSONObject.NULL)
        put("uidDigest", uidDigest ?: JSONObject.NULL)
        put("sectorCount", sectorCount ?: JSONObject.NULL)
        put("originalFileName", originalFileName ?: JSONObject.NULL)
        put("entryPath", entryPath)
    }

    companion object {
        fun fromJson(o: JSONObject) = BackupSnapshot(
            id = o.getString("id"),
            cardId = o.getString("cardId"),
            createdAt = o.optLong("createdAt", 0L),
            source = o.optString("source", "RESTORE"),
            note = o.optString("note", ""),
            format = o.optString("format", "DUMP_TEXT"),
            sizeBytes = o.optLong("sizeBytes", 0L),
            sha256 = o.optString("sha256", ""),
            relativePath = o.optString("relativePath", ""),
            diagnosticSummary = o.nullableString("diagnosticSummary"),
            uidDigest = o.nullableString("uidDigest"),
            sectorCount = o.nullableInt("sectorCount"),
            originalFileName = o.nullableString("originalFileName"),
            entryPath = o.getString("entryPath")
        )
    }
}

data class BackupTag(val id: String, val name: String, val color: Int, val createdAt: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("color", color); put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = BackupTag(
            id = o.getString("id"),
            name = o.optString("name", ""),
            color = o.optInt("color", 0),
            createdAt = o.optLong("createdAt", 0L)
        )
    }
}

data class BackupFolder(val id: String, val name: String, val sortOrder: Int, val createdAt: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("sortOrder", sortOrder); put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = BackupFolder(
            id = o.getString("id"),
            name = o.optString("name", ""),
            sortOrder = o.optInt("sortOrder", 0),
            createdAt = o.optLong("createdAt", 0L)
        )
    }
}

data class BackupRef(val cardId: String, val tagId: String) {
    fun toJson(): JSONObject = JSONObject().apply { put("cardId", cardId); put("tagId", tagId) }

    companion object {
        fun fromJson(o: JSONObject) = BackupRef(o.getString("cardId"), o.getString("tagId"))
    }
}

data class BackupEntry(val path: String, val sha256: String, val size: Long, val snapshotId: String) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("path", path); put("sha256", sha256); put("size", size); put("snapshotId", snapshotId)
    }

    companion object {
        fun fromJson(o: JSONObject) = BackupEntry(
            path = o.getString("path"),
            sha256 = o.optString("sha256", ""),
            size = o.optLong("size", 0L),
            snapshotId = o.optString("snapshotId", "")
        )
    }
}

private fun JSONObject.nullableString(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

private fun JSONObject.nullableInt(key: String): Int? = if (isNull(key)) null else optInt(key)

private fun JSONObject.nullableLong(key: String): Long? = if (isNull(key)) null else optLong(key)

private fun <T> JSONArray?.objects(mapper: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) out.add(mapper(getJSONObject(i)))
    return out
}

/** ZIP 打包 / 解包的纯逻辑实现，便于单元测试。 */
object BackupArchive {

    const val MANIFEST_NAME = "manifest.json"
    const val FILES_PREFIX = "files/"
    const val MAX_ENTRIES = 20_000
    const val MAX_UNCOMPRESSED_BYTES = 512L * 1024 * 1024

    /** 打包：manifest + 每个快照的原始内容。 */
    fun buildZip(manifest: BackupManifest, contents: Map<String, ByteArray>): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(manifest.toJson().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            manifest.entries.forEach { entry ->
                val bytes = contents[entry.snapshotId] ?: return@forEach
                zip.putNextEntry(ZipEntry(entry.path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    /**
     * 流式打包：manifest + 直接来自磁盘的快照文件，全程不把内容整体载入内存。
     * 返回生成的 zip 字节数。
     */
    fun buildZipToFile(manifest: BackupManifest, sources: Map<String, File>, target: File): Long {
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw java.io.IOException("无法创建临时目录")
        }
        FileOutputStream(target).use { fileOut ->
            ZipOutputStream(fileOut).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST_NAME))
                zip.write(manifest.toJson().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                manifest.entries.forEach { entry ->
                    val source = sources[entry.snapshotId] ?: return@forEach
                    if (!source.exists()) return@forEach
                    zip.putNextEntry(ZipEntry(entry.path))
                    source.inputStream().use { input -> input.copyTo(zip, 64 * 1024) }
                    zip.closeEntry()
                }
            }
        }
        // ZipOutputStream.close() closes the wrapped stream, so sync a fresh descriptor.
        // Calling fileOut.fd.sync() after that close throws SyncFailedException on Android.
        FileOutputStream(target, true).use { it.fd.sync() }
        return target.length()
    }

    sealed class ExtractResult {
        data class Success(val dir: File, val manifest: BackupManifest, val entryCount: Int) : ExtractResult()
        data class Failure(val reason: String) : ExtractResult()
    }

    /**
     * 解包到临时目录，带完整的路径与体积防护：
     * - 拒绝绝对路径、`..`、反斜杠逃逸、Windows 盘符；
     * - 拒绝重复条目（防 zip 覆盖攻击）；
     * - 限制条目数与解压体积（防 zip bomb）。
     */
    fun extractTo(zipBytes: ByteArray, targetDir: File): ExtractResult {
        if (zipBytes.size > BackupCrypto.MAX_BACKUP_BYTES) return ExtractResult.Failure("备份内容过大")
        return extractStream(ByteArrayInputStream(zipBytes), targetDir)
    }

    /** 流式解包：直接从磁盘读取 zip，语义与 [extractTo] 完全一致。 */
    fun extractFileTo(zipFile: File, targetDir: File): ExtractResult {
        if (zipFile.length() > BackupCrypto.MAX_BACKUP_BYTES) return ExtractResult.Failure("备份内容过大")
        return zipFile.inputStream().use { extractStream(it, targetDir) }
    }

    private fun extractStream(source: InputStream, targetDir: File): ExtractResult {
        if (!targetDir.exists() && !targetDir.mkdirs()) return ExtractResult.Failure("无法创建临时目录")

        val canonicalTarget = targetDir.canonicalFile
        var count = 0
        var total = 0L
        val seen = HashSet<String>()

        try {
            ZipInputStream(source).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    if (count > MAX_ENTRIES) return ExtractResult.Failure("压缩包条目过多")
                    val name = entry.name.replace('\\', '/')
                    if (!isSafeRelative(name)) return ExtractResult.Failure("压缩包包含非法路径：$name")
                    if (!seen.add(name)) return ExtractResult.Failure("压缩包包含重复条目：$name")

                    val outFile = File(canonicalTarget, name)
                    if (!outFile.canonicalPath.startsWith(canonicalTarget.canonicalPath + File.separator)) {
                        return ExtractResult.Failure("压缩包路径越界：$name")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                        continue
                    }
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_UNCOMPRESSED_BYTES) {
                                return ExtractResult.Failure("解压后体积超过上限")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            return ExtractResult.Failure("压缩包解析失败：${t.javaClass.simpleName}")
        }

        val manifestFile = File(canonicalTarget, MANIFEST_NAME)
        if (!manifestFile.exists()) return ExtractResult.Failure("备份缺少清单文件")
        val manifest = try {
            BackupManifest.fromJson(manifestFile.readText(Charsets.UTF_8))
        } catch (t: Throwable) {
            return ExtractResult.Failure("清单解析失败：${t.message ?: t.javaClass.simpleName}")
        }
        return ExtractResult.Success(canonicalTarget, manifest, count)
    }

    fun isSafeRelative(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(name)) return false
        val parts = name.split('/')
        if (parts.any { it == ".." || it == "." }) return false
        return true
    }
}
