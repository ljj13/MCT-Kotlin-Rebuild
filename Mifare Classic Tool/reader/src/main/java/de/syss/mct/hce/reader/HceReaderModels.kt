package de.syss.mct.hce.reader

enum class RfTestStatus {
    IDLE,              // Waiting for NFC tap
    TESTING,           // Interacting over ISO-DEP
    SUCCESS,           // All APDU tests passed with 90 00
    FAILED             // Test failed or interrupted
}

enum class RfFailureReason(val code: String, val messageZh: String) {
    NONE("NONE", "无错误 / 测试通过"),
    NO_TAG_DISCOVERED("NO_TAG_DISCOVERED", "未发现任何 NFC 目标"),
    NOT_ISO_DEP("NOT_ISO_DEP", "发现目标，但不支持 ISO-DEP 协议 (可能为 Mifare Classic/NTAG 等非 HCE 标签)"),
    CONNECT_FAILED("CONNECT_FAILED", "ISO-DEP 射频连接建立失败"),
    SELECT_AID_FAILED("SELECT_AID_FAILED", "SELECT AID 失败 (目标未安装、未开启 HCE 或 AID 未路由)"),
    GET_DATA_FAILED("GET_DATA_FAILED", "GET DATA 指令响应异常或状态字非 90 00"),
    ECHO_FAILED("ECHO_FAILED", "ECHO 回显指令响应异常或未原样返回载荷"),
    TIMEOUT_OR_DISCONNECTED("TIMEOUT_OR_DISCONNECTED", "通信超时或射频链路中途断开 (TagLostException/IOException)"),
    UNEXPECTED_ERROR("UNEXPECTED_ERROR", "发生未预期的异常")
}

data class ApduExchangeRecord(
    val stepIndex: Int,
    val commandName: String,
    val commandHex: String,
    val responseHex: String,
    val statusWord: String,
    val latencyMs: Long,
    val isSuccess: Boolean,
    val detail: String
)

data class TargetTagInfo(
    val uidHex: String,
    val historicalBytesHex: String,
    val hiLayerResponseHex: String,
    val maxTransceiveLength: Int,
    val isExtendedLengthSupported: Boolean
)

data class RfTestSessionResult(
    val sessionTimestamp: String,
    val status: RfTestStatus,
    val failureReason: RfFailureReason,
    val targetTagInfo: TargetTagInfo?,
    val records: List<ApduExchangeRecord>,
    val totalLatencyMs: Long,
    val errorMessage: String? = null
)
