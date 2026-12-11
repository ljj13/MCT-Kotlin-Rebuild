package de.syss.MifareClassicTool.emulation.diag

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import java.util.Locale

/**
 * HCE-A 通道探针（ISO-DEP / ISO 14443-4），AID = F04D4354444941473031（"MCTDIAG01"）。
 *
 * 只做观测：记录每条 APDU、记录失活原因，对 SELECT by AID 回规范 FCI，其余回 6D00，
 * 不模拟任何卡、不解密任何数据。M1 读卡器的 AUTH(0x60/0x61) 按设计到不了这里，
 * 若真的出现会被特别标注——那说明有非标准转发，需要抓 hex 复核。
 */
class DiagApduService : HostApduService() {

    override fun onCreate() {
        super.onCreate()
        DiagLog.record(
            DiagChannel.LIFECYCLE,
            "HCE-A 服务已创建",
            note = "AID=$AID"
        )
    }

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        if (commandApdu == null || commandApdu.isEmpty()) {
            DiagLog.record(DiagChannel.APDU, "收到空 APDU")
            return SW_FILE_NOT_FOUND
        }

        val cla = commandApdu[0].toInt() and 0xFF
        val ins = if (commandApdu.size > 1) commandApdu[1].toInt() and 0xFF else 0x00
        val looksLikeMifareAuth = cla == 0x60 || cla == 0x61

        DiagLog.record(
            DiagChannel.APDU,
            "ISO-DEP APDU ${commandApdu.size}B",
            commandApdu,
            note = if (looksLikeMifareAuth) {
                "首字节 0x60/0x61：若确为 M1 AUTH 则越过了 ISO-DEP 边界（异常，需复核）"
            } else {
                "CLA=${hex(cla)} INS=${hex(ins)}"
            }
        )

        return if (cla == 0x00 && ins == 0xA4) FCI_OK else SW_INS_NOT_SUPPORTED
    }

    override fun onDeactivated(reason: Int) {
        val why = when (reason) {
            DEACTIVATION_LINK_LOSS -> "LINK_LOSS（读卡器离场）"
            DEACTIVATION_DESELECTED -> "DESELECTED（读卡器切换/取消选择）"
            else -> "reason=$reason"
        }
        DiagLog.record(DiagChannel.LIFECYCLE, "HCE-A 服务失活", note = why)
    }

    private fun hex(v: Int): String = String.format(Locale.US, "%02X", v)

    companion object {
        const val AID = "F04D4354444941473031"

        /** SELECT 成功的 FCI：6F 0C 84 0A <AID> 90 00 */
        private val FCI_OK = byteArrayOf(
            0x6F, 0x0C, 0x84.toByte(), 0x0A,
            0xF0.toByte(), 0x4D, 0x43, 0x54, 0x44, 0x49, 0x41, 0x47, 0x30, 0x31,
            0x90.toByte(), 0x00
        )

        /** ISO 7816-4：INS not supported */
        private val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D, 0x00)

        /** ISO 7816-4：file or application not found */
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
    }
}
