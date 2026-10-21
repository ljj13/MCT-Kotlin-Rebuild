package de.syss.MifareClassicTool.emulation.protocol

/**
 * Dispatches and processes ISO/IEC 7816-4 APDU commands for the MCT HCE PoC.
 * Strict testing sandbox: only responds to custom test AID and test commands.
 */
class ApduDispatcher(
    val testAidHex: String = DEFAULT_TEST_AID
) {
    private val testAidBytes: ByteArray = testAidHex.hexToByteArray()

    /**
     * Processes a raw APDU byte array and returns the response bytes (Payload + SW1/SW2).
     */
    fun process(rawApdu: ByteArray?): ByteArray {
        val command = CommandApdu.parse(rawApdu) ?: return ApduStatus.UNKNOWN_ERROR

        // 1. Validate CLA (only 0x00 standard and 0x80 proprietary test class accepted)
        if (command.cla != 0x00 && command.cla != 0x80) {
            return ApduStatus.CLA_NOT_SUPPORTED
        }

        // 2. Handle SELECT AID
        if (command.isSelectAid) {
            return handleSelectAid(command)
        }

        // 3. Handle GET DATA (INS = 0xCA)
        if (command.cla == 0x00 && command.ins == 0xCA) {
            return handleGetData(command)
        }

        // 4. Handle ECHO / PING (CLA = 0x80, INS = 0x00)
        if (command.cla == 0x80 && command.ins == 0x00) {
            return handleEcho(command)
        }

        // 5. Instruction not supported
        return ApduStatus.INS_NOT_SUPPORTED
    }

    private fun handleSelectAid(command: CommandApdu): ByteArray {
        return if (command.data.contentEquals(testAidBytes)) {
            // Returns synthetic test card header and 90 00
            val cardHeader = "MCT-HCE-TEST-v4.0".toByteArray(Charsets.US_ASCII)
            cardHeader + ApduStatus.SUCCESS
        } else {
            ApduStatus.FILE_NOT_FOUND
        }
    }

    private fun handleGetData(command: CommandApdu): ByteArray {
        // Returns a 16-byte synthetic test block payload + 90 00
        val blockNumber = command.p2.toByte()
        val syntheticPayload = ByteArray(16) { i ->
            ((blockNumber.toInt() shl 4) or (i and 0x0F)).toByte()
        }
        return syntheticPayload + ApduStatus.SUCCESS
    }

    private fun handleEcho(command: CommandApdu): ByteArray {
        // Echoes received test data payload + 90 00
        return command.data + ApduStatus.SUCCESS
    }

    companion object {
        /**
         * Dedicated proprietary test AID for MCT HCE Lab (F04D43540001).
         * F0: Category for proprietary/unregistered AIDs (ISO 7816-5).
         * 4D4354: ASCII for "MCT".
         * 0001: Sub-application identifier v1.
         */
        const val DEFAULT_TEST_AID = "F04D43540001"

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
