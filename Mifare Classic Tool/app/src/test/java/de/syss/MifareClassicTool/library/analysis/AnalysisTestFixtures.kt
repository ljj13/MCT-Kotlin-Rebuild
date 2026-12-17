package de.syss.MifareClassicTool.library.analysis

import de.syss.MifareClassicTool.editor.diff.EditorDiff
import de.syss.MifareClassicTool.editor.diff.EditorDiffer

/**
 * P22 引擎层测试共用的全合成数据。
 *
 * 这里不读取设备、数据库或真实 dump；所有凭据样式的内容均为明显可识别的合成值。
 */
object AnalysisTestFixtures {
    const val GENERATED_AT = 1_735_689_600_000L // 2025-01-01T00:00:00Z

    const val KEY_A = "A1A2A3A4A5A6"
    const val KEY_B = "B1B2B3B4B5B6"
    const val ALT_KEY_A = "C1C2C3C4C5C6"
    const val ALT_KEY_B = "D1D2D3D4D5D6"
    const val UID_BLOCK = "DEADBEEF0102030405060708090A0B0C"
    const val UID_LABEL = "DEADBEEF01"
    const val FULL_SHA_A = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    const val FULL_SHA_B = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"

    fun hex(vararg bytes: Int): String =
        bytes.joinToString("") { "%02X".format(it and 0xFF) }

    fun dataBlock(fill: Int = 0): String = hex(*IntArray(16) { fill })

    fun trailer(
        keyA: String = KEY_A,
        ac: String = "FF0780",
        gpb: String = "69",
        keyB: String = KEY_B
    ): String = keyA + ac + gpb + keyB

    /**
     * 生成一个 1K（16 扇区 × 4 块）的标准 MCT 文本 dump。
     * - [unreadSectors] 中的扇区写成整扇区未读取的星号标记；
     * - [opaqueSector]/[opaqueBlock] 写入无法解析的非 hex 行；
     * - [truncatedSector] 省略该扇区尾部块，制造可证实的结构截断；
     * - [noDataBlock] 写入标准 NO_DATA 未读取块；
     * - [changedSector] 修改该扇区数据块 0；
     * - [changedTrailerSector] 修改该扇区 Key 与 AC（用于 Diff 报告）。
     */
    fun dump1k(
        unreadSectors: Set<Int> = emptySet(),
        opaqueSector: Int = -1,
        opaqueBlock: Int = 0,
        truncatedSector: Int = -1,
        noDataBlock: Pair<Int, Int>? = null,
        changedSector: Int = -1,
        changedTrailerSector: Int = -1
    ): Array<String> {
        val lines = ArrayList<String>()
        for (sector in 0 until 16) {
            lines += "+Sector: $sector"
            if (sector in unreadSectors) {
                lines += "*Sector: $sector was not read (synthetic)"
                continue
            }
            for (block in 0 until 4) {
                if (sector == truncatedSector && block == 3) continue
                val line = when {
                    sector == opaqueSector && block == opaqueBlock -> "not-a-valid-block"
                    noDataBlock == (sector to block) -> "--------------------------------"
                    sector == 0 && block == 0 -> UID_BLOCK
                    block == 3 && sector == changedTrailerSector ->
                        trailer(keyA = ALT_KEY_A, ac = "7F0780", keyB = ALT_KEY_B)
                    block == 3 -> trailer()
                    sector == changedSector && block == 0 -> dataBlock(0x5A)
                    sector == 1 && block == 0 -> "01000000FEFFFFFF0100000000FF00FF"
                    else -> dataBlock()
                }
                lines += line
            }
        }
        return lines.toTypedArray()
    }

    fun valid1kBytes(): ByteArray = dump1k().joinToString("\n").toByteArray(Charsets.UTF_8)

    fun unread1kBytes(): ByteArray =
        dump1k(unreadSectors = setOf(4)).joinToString("\n").toByteArray(Charsets.UTF_8)

    fun changedDiff(): EditorDiff = EditorDiffer.diff(
        "A UID: $UID_LABEL.dump",
        dump1k(),
        "B $KEY_A.dump",
        dump1k(
            changedSector = 1,
            changedTrailerSector = 2,
            unreadSectors = setOf(3)
        )
    )
}
