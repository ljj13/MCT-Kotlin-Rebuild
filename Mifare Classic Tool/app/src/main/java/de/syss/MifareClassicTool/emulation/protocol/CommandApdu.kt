package de.syss.MifareClassicTool.emulation.protocol

/**
 * Parsed representation of an ISO/IEC 7816-4 Command APDU.
 * Header: CLA (1 byte), INS (1 byte), P1 (1 byte), P2 (1 byte).
 * Body: Lc (length of data), Data bytes, Le (expected response length).
 */
data class CommandApdu(
    val cla: Int,
    val ins: Int,
    val p1: Int,
    val p2: Int,
    val data: ByteArray,
    val le: Int?
) {
    val isSelectAid: Boolean
        get() = cla == 0x00 && ins == 0xA4 && p1 == 0x04 && p2 == 0x00

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as CommandApdu
        if (cla != other.cla) return false
        if (ins != other.ins) return false
        if (p1 != other.p1) return false
        if (p2 != other.p2) return false
        if (!data.contentEquals(other.data)) return false
        if (le != other.le) return false

        return true
    }

    override fun hashCode(): Int {
        var result = cla
        result = 31 * result + ins
        result = 31 * result + p1
        result = 31 * result + p2
        result = 31 * result + data.contentHashCode()
        result = 31 * result + (le ?: 0)
        return result
    }

    companion object {
        /**
         * Parses a raw byte array into a [CommandApdu].
         * Returns null if the byte array is shorter than the 4-byte APDU header.
         */
        fun parse(raw: ByteArray?): CommandApdu? {
            if (raw == null || raw.size < 4) return null

            val cla = raw[0].toInt() and 0xFF
            val ins = raw[1].toInt() and 0xFF
            val p1 = raw[2].toInt() and 0xFF
            val p2 = raw[3].toInt() and 0xFF

            if (raw.size == 4) {
                // Case 1: Header only, no data, no Le
                return CommandApdu(cla, ins, p1, p2, ByteArray(0), null)
            }

            val raw5 = raw[4].toInt() and 0xFF
            return if (raw.size == 5) {
                // Case 2: Header + Le (1 byte Le)
                val le = if (raw5 == 0) 256 else raw5
                CommandApdu(cla, ins, p1, p2, ByteArray(0), le)
            } else {
                val lc = raw5
                val availableData = raw.size - 5
                if (availableData < lc) {
                    return null // Malformed length
                }
                val data = raw.copyOfRange(5, 5 + lc)
                val remaining = availableData - lc
                val le = if (remaining > 0) {
                    val rawLe = raw[raw.size - 1].toInt() and 0xFF
                    if (rawLe == 0) 256 else rawLe
                } else {
                    null
                }
                CommandApdu(cla, ins, p1, p2, data, le)
            }
        }
    }
}
