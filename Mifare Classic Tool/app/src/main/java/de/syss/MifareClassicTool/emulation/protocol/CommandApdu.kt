package de.syss.MifareClassicTool.emulation.protocol

/**
 * Parsed representation of an ISO/IEC 7816-4 Command APDU.
 * Header: CLA (1 byte), INS (1 byte), P1 (1 byte), P2 (1 byte).
 * Body: Lc (length of data), Data bytes, Le (expected response length).
 *
 * Supports both Short APDUs (Lc/Le <= 256) and Extended APDUs (Lc/Le <= 65536).
 */
data class CommandApdu(
    val cla: Int,
    val ins: Int,
    val p1: Int,
    val p2: Int,
    val data: ByteArray,
    val le: Int?
) {
    /**
     * ISO/IEC 7816-4 SELECT AID command identifier:
     * CLA = 0x00, INS = 0xA4, P1 = 0x04 (Select by DF name / AID).
     * P2 can be 0x00 (First or only occurrence, return FCI),
     * 0x02 (Next occurrence), or 0x0C (No FCI response data requested).
     */
    val isSelectAid: Boolean
        get() = cla == 0x00 && ins == 0xA4 && p1 == 0x04 && (p2 == 0x00 || p2 == 0x02 || p2 == 0x0C)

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
         * Parses a raw byte array into a [CommandApdu] according to ISO/IEC 7816-4.
         * Returns null if the byte array is malformed or shorter than the 4-byte APDU header.
         */
        fun parse(raw: ByteArray?): CommandApdu? {
            if (raw == null || raw.size < 4) return null

            val cla = raw[0].toInt() and 0xFF
            val ins = raw[1].toInt() and 0xFF
            val p1 = raw[2].toInt() and 0xFF
            val p2 = raw[3].toInt() and 0xFF

            if (raw.size == 4) {
                // Case 1: Header only (No data, No Le)
                return CommandApdu(cla, ins, p1, p2, ByteArray(0), null)
            }

            val b1 = raw[4].toInt() and 0xFF

            if (b1 != 0) {
                // -------------------------------------------------------------
                // Short APDU Format (B1 is non-zero Lc, or 1-byte Le if size == 5)
                // -------------------------------------------------------------
                if (raw.size == 5) {
                    // Case 2S: Header + 1-byte Le
                    val le = b1
                    return CommandApdu(cla, ins, p1, p2, ByteArray(0), le)
                }

                val lc = b1
                val availableData = raw.size - 5
                if (availableData < lc) {
                    return null // Malformed: truncated data payload
                }

                val data = raw.copyOfRange(5, 5 + lc)
                val remaining = availableData - lc

                return when (remaining) {
                    0 -> {
                        // Case 3S: Header + Lc + Data
                        CommandApdu(cla, ins, p1, p2, data, null)
                    }
                    1 -> {
                        // Case 4S: Header + Lc + Data + 1-byte Le
                        val rawLe = raw[raw.size - 1].toInt() and 0xFF
                        val le = if (rawLe == 0) 256 else rawLe
                        CommandApdu(cla, ins, p1, p2, data, le)
                    }
                    else -> {
                        // Malformed: extra trailing bytes not matching Short APDU structure
                        null
                    }
                }
            } else {
                // -------------------------------------------------------------
                // B1 == 0: Either Short Le=256 (size 5) or Extended APDU (size >= 7)
                // -------------------------------------------------------------
                if (raw.size == 5) {
                    // Case 2S with Le = 0x00 (meaning 256 bytes)
                    return CommandApdu(cla, ins, p1, p2, ByteArray(0), 256)
                }

                if (raw.size == 6) {
                    // Malformed: 6 bytes cannot form a valid Extended APDU
                    return null
                }

                if (raw.size == 7) {
                    // Case 2E: Header + 0x00 + 2-byte Le (No data)
                    val rawLe = ((raw[5].toInt() and 0xFF) shl 8) or (raw[6].toInt() and 0xFF)
                    val le = if (rawLe == 0) 65536 else rawLe
                    return CommandApdu(cla, ins, p1, p2, ByteArray(0), le)
                }

                // Extended APDU with Data (Case 3E or 4E)
                // Bytes 5 and 6 form a 16-bit Lc
                val lc = ((raw[5].toInt() and 0xFF) shl 8) or (raw[6].toInt() and 0xFF)
                val availableData = raw.size - 7
                if (availableData < lc) {
                    return null // Malformed: truncated extended data
                }

                val data = raw.copyOfRange(7, 7 + lc)
                val remaining = availableData - lc

                return when (remaining) {
                    0 -> {
                        // Case 3E: Header + 0x00 + 2-byte Lc + Data
                        CommandApdu(cla, ins, p1, p2, data, null)
                    }
                    2 -> {
                        // Case 4E: Header + 0x00 + 2-byte Lc + Data + 2-byte Le
                        val rawLe = ((raw[raw.size - 2].toInt() and 0xFF) shl 8) or (raw[raw.size - 1].toInt() and 0xFF)
                        val le = if (rawLe == 0) 65536 else rawLe
                        CommandApdu(cla, ins, p1, p2, data, le)
                    }
                    else -> {
                        // Malformed: invalid trailing bytes for Extended APDU
                        null
                    }
                }
            }
        }
    }
}
