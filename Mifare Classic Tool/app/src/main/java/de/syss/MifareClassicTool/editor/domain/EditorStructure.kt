package de.syss.MifareClassicTool.editor.domain

import de.syss.MifareClassicTool.M1Semantics
import de.syss.MifareClassicTool.BlockReadStatus

/** 结构总览中的块角色。 */
enum class StructureRole { MANUFACTURER, DATA, TRAILER, VALUE_BLOCK }

data class StructureBlock(
    val ordinal: Int,
    val blockInSector: Int,
    val cardBlockIndex: Int,
    val role: StructureRole,
    val read: Boolean,
    val modified: Boolean,
    val value: Long? = null
)

data class StructureSector(
    val number: Int,
    val status: EditorSectorStatus,
    val blockCount: Int,
    val readBlockCount: Int,
    val modifiedBlockCount: Int,
    val acValid: Boolean,
    /** AC 证实受限（仅当证据充分时为非 null，沿用 M1.2 语义）。 */
    val acRestricted: Boolean?,
    val noKey: Boolean,
    val valueBlockCount: Int,
    val blocks: List<StructureBlock>,
    val notes: List<String>
)

data class EditorStructure(
    val cardKind: EditorCardKind,
    val totalBlocks: Int,
    val readBlocks: Int,
    val unreadBlocks: Int,
    val modifiedBlocks: Int,
    val sectors: List<StructureSector>,
    /** 供「M1 诊断」入口直接展示的报告文本。 */
    val report: String?,
    val notes: List<String>
)

/**
 * P21.5：扇区结构可视化数据源。
 *
 * 复用 [M1Semantics] 的 v2 语义（4K 大扇区分组、AC 反码校验、值块识别、
 * UNKNOWN 证据语义），不重新实现一套解析；也不根据离线 dump 推断实体卡可写性。
 */
object EditorStructureBuilder {

    fun build(document: EditorDocument): EditorStructure {
        val diagnosis = runCatching { M1Semantics.analyze(document.toLines()) }.getOrNull()
        val sectors = document.sectors.map { sector ->
            val diag = diagnosis?.sectors?.firstOrNull { it.sectorIndex == sector.number }
            val notes = ArrayList<String>()
            if (diag != null) {
                if (!diag.acValid && sector.readBlockCount > 0) notes += "AC 非法"
                if (diag.noKeyAuthenticated) notes += "无密钥 / 死扇区"
                diag.accessRestrictedByAc?.let { if (it) notes += "AC 证实受限" }
                if (diag.valueBlocks.isNotEmpty()) notes += "值块 ${diag.valueBlocks.size}"
            }
            val blocks = sector.blocks.map { block ->
                val role = when {
                    block.isManufacturer -> StructureRole.MANUFACTURER
                    block.isTrailer -> StructureRole.TRAILER
                    else -> {
                        val value = diag?.blocks?.firstOrNull { it.blockIndex == block.blockInSector }?.value
                        if (value != null) StructureRole.VALUE_BLOCK else StructureRole.DATA
                    }
                }
                val value = if (role == StructureRole.VALUE_BLOCK) {
                    diag?.blocks?.firstOrNull { it.blockIndex == block.blockInSector }?.value?.value
                } else {
                    null
                }
                StructureBlock(
                    ordinal = block.ordinal,
                    blockInSector = block.blockInSector,
                    cardBlockIndex = block.cardBlockIndex,
                    role = role,
                    read = block.isRead,
                    modified = block.isModified,
                    value = value
                )
            }
            StructureSector(
                number = sector.number,
                status = sector.status,
                blockCount = sector.blocks.size,
                readBlockCount = sector.readBlockCount,
                modifiedBlockCount = sector.modifiedBlockCount,
                acValid = diag?.acValid ?: false,
                acRestricted = diag?.accessRestrictedByAc,
                noKey = diag?.noKeyAuthenticated ?: (sector.status == EditorSectorStatus.UNREAD),
                valueBlockCount = diag?.valueBlocks?.size ?: 0,
                blocks = blocks,
                notes = notes
            )
        }
        val notes = ArrayList<String>()
        if (document.hasOpaqueData) notes += "存在无法解析、只能原样保留的内容"
        if (!document.wellFormed) notes += "文件结构不完整，卡型不作推断"
        if (diagnosis != null) {
            val notRead = diagnosis.sectors.sumOf { s ->
                s.blocks.count { it.status == BlockReadStatus.BLOCK_NOT_READ || it.status == BlockReadStatus.SECTOR_NO_KEY }
            }
            if (notRead > 0) notes += "存在 $notRead 个未读取块（不参与比较、不按 0x00 处理）"
        }
        return EditorStructure(
            cardKind = document.cardKind,
            totalBlocks = document.blocks.size,
            readBlocks = document.readBlockCount,
            unreadBlocks = document.unreadBlockCount,
            modifiedBlocks = document.modifiedBlockCount,
            sectors = sectors,
            report = diagnosis?.let { runCatching { M1Semantics.formatReportV2(it) }.getOrNull() },
            notes = notes
        )
    }
}
