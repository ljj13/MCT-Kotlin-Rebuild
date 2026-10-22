package de.syss.mct.hce.reader

import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Protocol engine for the independent MCT HCE RF Tester.
 * Automatically coordinates ISO-DEP APDU transactions (SELECT AID, GET DATA, ECHO, CPLC)
 * and classifies RF communication results and failures.
 */
object HceReaderEngine {

    const val TEST_AID_HEX = "F04D43540001"

    val APDU_SELECT_AID = "00A4040006F04D43540001".hexToByteArray()
    val APDU_GET_DATA_BLOCK2 = "00CA000210".hexToByteArray()
    val APDU_ECHO = "8000000004DEADBEEF".hexToByteArray()
    val APDU_CPLC = "00CA9F7F1C".hexToByteArray()

    /**
     * Executes the standard HCE RF test plan against any transceiver lambda.
     * This pure-function design allows full deterministic JVM testing without physical NFC hardware.
     */
    fun executeTestPlan(
        transceiver: (ByteArray) -> ByteArray,
        tagInfo: TargetTagInfo?
    ): RfTestSessionResult {
        val startTime = System.currentTimeMillis()
        val timeStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        val records = mutableListOf<ApduExchangeRecord>()

        try {
            // -----------------------------------------------------------------
            // Step 1: SELECT AID (00 A4 04 00 06 F04D43540001)
            // -----------------------------------------------------------------
            val t1Start = System.currentTimeMillis()
            val resp1 = transceiver(APDU_SELECT_AID)
            val t1Latency = System.currentTimeMillis() - t1Start
            val resp1Hex = resp1.toHexString()
            val sw1 = if (resp1Hex.length >= 4) resp1Hex.takeLast(4) else "--"
            val isSelectSuccess = sw1 == "9000"
            val headerText = if (resp1.size > 2) {
                String(resp1.copyOfRange(0, resp1.size - 2), Charsets.US_ASCII)
            } else ""

            records.add(
                ApduExchangeRecord(
                    stepIndex = 1,
                    commandName = "SELECT AID",
                    commandHex = APDU_SELECT_AID.toHexString(),
                    responseHex = resp1Hex,
                    statusWord = sw1,
                    latencyMs = t1Latency,
                    isSuccess = isSelectSuccess,
                    detail = if (isSelectSuccess) "应用握手成功 (卡片报头: $headerText)" else "握手失败 (SW: $sw1)"
                )
            )

            if (!isSelectSuccess) {
                return RfTestSessionResult(
                    sessionTimestamp = timeStr,
                    status = RfTestStatus.FAILED,
                    failureReason = RfFailureReason.SELECT_AID_FAILED,
                    targetTagInfo = tagInfo,
                    records = records,
                    totalLatencyMs = System.currentTimeMillis() - startTime,
                    errorMessage = "目标设备未能识别测试 AID: $TEST_AID_HEX (响应 SW: $sw1)"
                )
            }

            // -----------------------------------------------------------------
            // Step 2: GET DATA (00 CA 00 02 10) - Read Block 2 (16 bytes)
            // -----------------------------------------------------------------
            val t2Start = System.currentTimeMillis()
            val resp2 = transceiver(APDU_GET_DATA_BLOCK2)
            val t2Latency = System.currentTimeMillis() - t2Start
            val resp2Hex = resp2.toHexString()
            val sw2 = if (resp2Hex.length >= 4) resp2Hex.takeLast(4) else "--"
            val isGetDataSuccess = sw2 == "9000" && resp2.size >= 18

            records.add(
                ApduExchangeRecord(
                    stepIndex = 2,
                    commandName = "GET DATA (Block 2)",
                    commandHex = APDU_GET_DATA_BLOCK2.toHexString(),
                    responseHex = resp2Hex,
                    statusWord = sw2,
                    latencyMs = t2Latency,
                    isSuccess = isGetDataSuccess,
                    detail = if (isGetDataSuccess) "数据块 2 读取成功 (16 字节载荷)" else "数据块读取失败 (SW: $sw2)"
                )
            )

            if (!isGetDataSuccess) {
                return RfTestSessionResult(
                    sessionTimestamp = timeStr,
                    status = RfTestStatus.FAILED,
                    failureReason = RfFailureReason.GET_DATA_FAILED,
                    targetTagInfo = tagInfo,
                    records = records,
                    totalLatencyMs = System.currentTimeMillis() - startTime,
                    errorMessage = "GET DATA 指令响应异常 (SW: $sw2)"
                )
            }

            // -----------------------------------------------------------------
            // Step 3: ECHO (80 00 00 00 04 DEADBEEF)
            // -----------------------------------------------------------------
            val t3Start = System.currentTimeMillis()
            val resp3 = transceiver(APDU_ECHO)
            val t3Latency = System.currentTimeMillis() - t3Start
            val resp3Hex = resp3.toHexString()
            val sw3 = if (resp3Hex.length >= 4) resp3Hex.takeLast(4) else "--"
            val isEchoSuccess = sw3 == "9000" && resp3Hex.startsWith("DEADBEEF")

            records.add(
                ApduExchangeRecord(
                    stepIndex = 3,
                    commandName = "ECHO (PING)",
                    commandHex = APDU_ECHO.toHexString(),
                    responseHex = resp3Hex,
                    statusWord = sw3,
                    latencyMs = t3Latency,
                    isSuccess = isEchoSuccess,
                    detail = if (isEchoSuccess) "双向回显验证成功 (载荷: DEADBEEF)" else "回显载荷不匹配 (SW: $sw3)"
                )
            )

            if (!isEchoSuccess) {
                return RfTestSessionResult(
                    sessionTimestamp = timeStr,
                    status = RfTestStatus.FAILED,
                    failureReason = RfFailureReason.ECHO_FAILED,
                    targetTagInfo = tagInfo,
                    records = records,
                    totalLatencyMs = System.currentTimeMillis() - startTime,
                    errorMessage = "ECHO 指令回显不匹配 (SW: $sw3)"
                )
            }

            // -----------------------------------------------------------------
            // Step 4: CPLC Tag 9F 7F Query (00 CA 9F 7F 1C)
            // -----------------------------------------------------------------
            val t4Start = System.currentTimeMillis()
            val resp4 = transceiver(APDU_CPLC)
            val t4Latency = System.currentTimeMillis() - t4Start
            val resp4Hex = resp4.toHexString()
            val sw4 = if (resp4Hex.length >= 4) resp4Hex.takeLast(4) else "--"
            val isCplcSuccess = sw4 == "9000"

            records.add(
                ApduExchangeRecord(
                    stepIndex = 4,
                    commandName = "GET DATA (CPLC 9F7F)",
                    commandHex = APDU_CPLC.toHexString(),
                    responseHex = resp4Hex,
                    statusWord = sw4,
                    latencyMs = t4Latency,
                    isSuccess = isCplcSuccess,
                    detail = if (isCplcSuccess) "CPLC 生产周期查询成功 (${resp4.size - 2}B)" else "CPLC 查询失败 (SW: $sw4)"
                )
            )

            val totalLatency = System.currentTimeMillis() - startTime
            return RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.SUCCESS,
                failureReason = RfFailureReason.NONE,
                targetTagInfo = tagInfo,
                records = records,
                totalLatencyMs = totalLatency,
                errorMessage = null
            )

        } catch (e: TagLostException) {
            return RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.TIMEOUT_OR_DISCONNECTED,
                targetTagInfo = tagInfo,
                records = records,
                totalLatencyMs = System.currentTimeMillis() - startTime,
                errorMessage = "射频场丢失 (TagLostException): 两台设备贴合距离变动或信号中断"
            )
        } catch (e: IOException) {
            return RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.TIMEOUT_OR_DISCONNECTED,
                targetTagInfo = tagInfo,
                records = records,
                totalLatencyMs = System.currentTimeMillis() - startTime,
                errorMessage = "射频 I/O 异常或超时: ${e.message}"
            )
        } catch (e: Exception) {
            return RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.UNEXPECTED_ERROR,
                targetTagInfo = tagInfo,
                records = records,
                totalLatencyMs = System.currentTimeMillis() - startTime,
                errorMessage = "未预期的错误: ${e.message}"
            )
        }
    }

    /**
     * Interacts with a live Android [Tag] detected by [NfcAdapter.enableReaderMode].
     */
    fun processTag(tag: Tag): RfTestSessionResult {
        val timeStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        val isoDep = IsoDep.get(tag)
        if (isoDep == null) {
            val uid = tag.id?.toHexString() ?: "--"
            val techList = tag.techList.joinToString(", ") { it.substringAfterLast(".") }
            return RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.NOT_ISO_DEP,
                targetTagInfo = TargetTagInfo(
                    uidHex = uid,
                    historicalBytesHex = "--",
                    hiLayerResponseHex = "--",
                    maxTransceiveLength = 0,
                    isExtendedLengthSupported = false
                ),
                records = emptyList(),
                totalLatencyMs = 0,
                errorMessage = "发现 NFC 目标 (UID: $uid, 技术: $techList)，但不支持 ISO-DEP (Type 4A) 协议"
            )
        }

        return try {
            isoDep.connect()
            isoDep.timeout = 3000 // 3 seconds timeout

            val tagInfo = TargetTagInfo(
                uidHex = tag.id?.toHexString() ?: "--",
                historicalBytesHex = isoDep.historicalBytes?.toHexString() ?: "--",
                hiLayerResponseHex = isoDep.hiLayerResponse?.toHexString() ?: "--",
                maxTransceiveLength = isoDep.maxTransceiveLength,
                isExtendedLengthSupported = try { isoDep.isExtendedLengthApduSupported } catch (_: Throwable) { false }
            )

            executeTestPlan(
                transceiver = { apdu -> isoDep.transceive(apdu) },
                tagInfo = tagInfo
            )
        } catch (e: TagLostException) {
            RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.TIMEOUT_OR_DISCONNECTED,
                targetTagInfo = null,
                records = emptyList(),
                totalLatencyMs = 0,
                errorMessage = "连接建立前射频信号已丢失 (TagLostException)"
            )
        } catch (e: IOException) {
            RfTestSessionResult(
                sessionTimestamp = timeStr,
                status = RfTestStatus.FAILED,
                failureReason = RfFailureReason.CONNECT_FAILED,
                targetTagInfo = null,
                records = emptyList(),
                totalLatencyMs = 0,
                errorMessage = "ISO-DEP 连接建立失败: ${e.message}"
            )
        } finally {
            try {
                isoDep.close()
            } catch (_: Exception) {}
        }
    }

    /**
     * Formats a complete, sanitized diagnostic report of the RF test run.
     */
    fun formatDiagnosticReport(result: RfTestSessionResult): String {
        val sb = StringBuilder()
        sb.append("=== MCT HCE 双设备射频测试报告 ===\n")
        sb.append("测试时间: ").append(result.sessionTimestamp).append("\n")
        sb.append("总体状态: ").append(if (result.status == RfTestStatus.SUCCESS) "PASS (射频通信完全正常)" else "FAILED (${result.failureReason.code})").append("\n")
        sb.append("故障原因: ").append(result.failureReason.messageZh).append("\n")
        if (!result.errorMessage.isNullOrEmpty()) {
            sb.append("错误详情: ").append(result.errorMessage).append("\n")
        }
        sb.append("交互总耗时: ").append(result.totalLatencyMs).append(" ms\n")

        sb.append("\n--- 目标设备硬件参数 ---\n")
        val info = result.targetTagInfo
        if (info != null) {
            sb.append("· 目标动态 UID: ").append(info.uidHex).append("\n")
            sb.append("· 历史字节 (Historical): ").append(info.historicalBytesHex).append("\n")
            sb.append("· 高层应答 (HiLayer): ").append(info.hiLayerResponseHex).append("\n")
            sb.append("· 最大单帧长度 (MaxTransceive): ").append(info.maxTransceiveLength).append(" 字节\n")
            sb.append("· 扩展长报文支持 (Extended): ").append(if (info.isExtendedLengthSupported) "支持" else "不支持 (仅限短报文 <=255B)").append("\n")
        } else {
            sb.append("(未成功采集到目标硬件参数)\n")
        }

        sb.append("\n--- APDU 交互全纪录 (共 ").append(result.records.size).append(" 项) ---\n")
        if (result.records.isEmpty()) {
            sb.append("(无交互记录)\n")
        } else {
            result.records.forEach { r ->
                sb.append("[第 ").append(r.stepIndex).append(" 步] ")
                    .append(r.commandName).append(" -> ")
                    .append(if (r.isSuccess) "PASS" else "FAIL")
                    .append(" (SW: ").append(r.statusWord).append(", ").append(r.latencyMs).append("ms)\n")
                sb.append("  >> ").append(r.commandHex).append("\n")
                sb.append("  << ").append(r.responseHex).append("\n")
                sb.append("  说明: ").append(r.detail).append("\n")
            }
        }
        sb.append("\n=========================================\n")
        sb.append("结论声明: 本测试为真实 NFC 射频通信 (ISO-DEP / NFC-A)。所有数据均为测试专用合成数据，不涉及任何真实门禁或支付凭据。\n")
        return sb.toString()
    }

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
