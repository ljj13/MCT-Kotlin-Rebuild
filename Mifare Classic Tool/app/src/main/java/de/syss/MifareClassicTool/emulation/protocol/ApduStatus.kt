package de.syss.MifareClassicTool.emulation.protocol

/**
 * Standard ISO/IEC 7816-4 APDU Status Words (SW1-SW2).
 */
object ApduStatus {
    /** 90 00: Normal processing / Command successful */
    val SUCCESS = byteArrayOf(0x90.toByte(), 0x00.toByte())

    /** 6A 82: File / Application not found */
    val FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())

    /** 6D 00: Instruction code (INS) not supported or invalid */
    val INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())

    /** 6E 00: Class (CLA) not supported */
    val CLA_NOT_SUPPORTED = byteArrayOf(0x6E.toByte(), 0x00.toByte())

    /** 67 00: Wrong length (Lc or Le incorrect) */
    val WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())

    /** 69 82: Security condition not satisfied */
    val SECURITY_NOT_SATISFIED = byteArrayOf(0x69.toByte(), 0x82.toByte())

    /** 6A 86: Incorrect parameters P1-P2 */
    val INCORRECT_P1_P2 = byteArrayOf(0x6A.toByte(), 0x86.toByte())

    /** 69 85: Conditions of use not satisfied */
    val CONDITIONS_NOT_SATISFIED = byteArrayOf(0x69.toByte(), 0x85.toByte())

    /** 6F 00: No precise diagnosis / General error */
    val UNKNOWN_ERROR = byteArrayOf(0x6F.toByte(), 0x00.toByte())
}
