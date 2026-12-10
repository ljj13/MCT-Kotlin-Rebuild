package de.syss.MifareClassicTool.emulation.protocol

/**
 * Dispatches and processes ISO/IEC 7816-4 APDU commands for the MCT HCE PoC.
 * Strict testing sandbox: only responds to custom test AID and test commands.
 * Maintains session state across commands and handles repeated SELECT gracefully.
 */
class ApduDispatcher(
    val testAidHex: String = DEFAULT_TEST_AID
) {
    private val testAidBytes: ByteArray = testAidHex.hexToByteArray()

    /**
     * Session selection state. In ISO/IEC 7816-4, an application must be selected
     * before application-specific data commands (GET DATA, ECHO) are processed.
     */
    var isSelected: Boolean = false
        private set

    /**
     * Resets current active session (e.g. on deactivation, link loss, or deselect).
     */
    @Synchronized
    fun resetSession() {
        isSelected = false
    }

    /**
     * Processes a raw APDU byte array and returns the response bytes (Payload + SW1/SW2).
     */
    @Synchronized
    fun process(rawApdu: ByteArray?): ByteArray {
        try {
            if (rawApdu == null || rawApdu.size < 4) {
                return ApduStatus.UNKNOWN_ERROR
            }

            val command = CommandApdu.parse(rawApdu) ?: return ApduStatus.WRONG_LENGTH

            // 1. Validate CLA (only 0x00 standard ISO and 0x80 proprietary test class accepted)
            if (command.cla != 0x00 && command.cla != 0x80) {
                return ApduStatus.CLA_NOT_SUPPORTED
            }

            // 2. Handle SELECT AID (Can be invoked initially or repeatedly to reset/re-select)
            if (command.isSelectAid) {
                return handleSelectAid(command)
            }

            // 3. For any non-SELECT command: require active selection first (ISO 7816-4 rule)
            if (!isSelected) {
                return ApduStatus.SECURITY_NOT_SATISFIED
            }

            // 4. Handle GET DATA (INS = 0xCA)
            if (command.cla == 0x00 && command.ins == 0xCA) {
                return handleGetData(command)
            }

            // 5. Handle ECHO / PING (CLA = 0x80, INS = 0x00)
            if (command.cla == 0x80 && command.ins == 0x00) {
                return handleEcho(command)
            }

            // 6. Instruction not supported
            return ApduStatus.INS_NOT_SUPPORTED
        } catch (_: Throwable) {
            return ApduStatus.UNKNOWN_ERROR
        }
    }

    private fun handleSelectAid(command: CommandApdu): ByteArray {
        return if (command.data.contentEquals(testAidBytes)) {
            isSelected = true
            if (command.p2 == 0x0C) {
                // ISO 7816-4: P2 = 0x0C specifies "No FCI template / response data"
                ApduStatus.SUCCESS
            } else {
                // Returns synthetic test card header and 90 00
                val cardHeader = CARD_HEADER.toByteArray(Charsets.US_ASCII)
                cardHeader + ApduStatus.SUCCESS
            }
        } else {
            isSelected = false
            ApduStatus.FILE_NOT_FOUND
        }
    }

    private fun handleGetData(command: CommandApdu): ByteArray {
        // Tag 9F 7F: Synthetic Card Production Life Cycle (CPLC) query
        if (command.p1 == 0x9F && command.p2 == 0x7F) {
            val cplc = "MCT-CPLC-SYNTHETIC-20261022".toByteArray(Charsets.US_ASCII)
            return cplc + ApduStatus.SUCCESS
        }

        // P1 should be 0x00, P2 represents synthetic block index (0x00..0xFF)
        if (command.p1 != 0x00) {
            return ApduStatus.WRONG_LENGTH
        }
        val blockNumber = command.p2.toByte()
        val syntheticPayload = ByteArray(16) { i ->
            ((blockNumber.toInt() shl 4) or (i and 0x0F)).toByte()
        }
        return syntheticPayload + ApduStatus.SUCCESS
    }

    private fun handleEcho(command: CommandApdu): ByteArray {
        return command.data + ApduStatus.SUCCESS
    }

    companion object {
        const val DEFAULT_TEST_AID = "F04D43540001"
        const val CARD_HEADER = "MCT-HCE-TEST-1.0"

        fun ByteArray.toHexString(): String {
            val sb = java.lang.StringBuilder(size * 2)
            for (b in this) {
                sb.append(String.format("%02X", b.toInt() and 0xFF))
            }
            return sb.toString()
        }

        fun String.hexToByteArray(): ByteArray {
            val clean = this.replace(" ", "").replace(":", "").uppercase()
            val result = ByteArray(clean.length / 2)
            for (i in result.indices) {
                val index = i * 2
                result[i] = clean.substring(index, index + 2).toInt(16).toByte()
            }
            return result
        }
    }
}
