package de.syss.mct.hce.reader

import android.nfc.TagLostException
import de.syss.mct.hce.reader.HceReaderEngine.hexToByteArray
import de.syss.mct.hce.reader.HceReaderEngine.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HceReaderEngineTest {

    private val sampleTagInfo = TargetTagInfo(
        uidHex = "04A1B2C3D4",
        historicalBytesHex = "804D4354",
        hiLayerResponseHex = "00",
        maxTransceiveLength = 261,
        isExtendedLengthSupported = false
    )

    @Test
    fun testSuccessfulFullExecutionPlan() {
        val mockTransceiver: (ByteArray) -> ByteArray = { cmd ->
            val cmdHex = cmd.toHexString()
            when {
                cmdHex.startsWith("00A4040006F04D43540001") -> {
                    "MCT-HCE-TEST-1.0".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x90.toByte(), 0x00)
                }
                cmdHex.startsWith("00CA0002") -> {
                    ByteArray(16) { 0x22 } + byteArrayOf(0x90.toByte(), 0x00)
                }
                cmdHex.startsWith("8000000004DEADBEEF") -> {
                    "DEADBEEF".hexToByteArray() + byteArrayOf(0x90.toByte(), 0x00)
                }
                cmdHex.startsWith("00CA9F7F") -> {
                    "MCT-CPLC-SYNTHETIC".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x90.toByte(), 0x00)
                }
                else -> byteArrayOf(0x6D.toByte(), 0x00)
            }
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.SUCCESS, result.status)
        assertEquals(RfFailureReason.NONE, result.failureReason)
        assertEquals(4, result.records.size)
        assertTrue(result.records.all { it.isSuccess })
        assertNull(result.errorMessage)
        assertNotNull(result.targetTagInfo)
        assertEquals("04A1B2C3D4", result.targetTagInfo?.uidHex)
    }

    @Test
    fun testSelectAidRejectedWith6A82AbortsPlan() {
        val mockTransceiver: (ByteArray) -> ByteArray = { _ ->
            byteArrayOf(0x6A.toByte(), 0x82.toByte())
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.FAILED, result.status)
        assertEquals(RfFailureReason.SELECT_AID_FAILED, result.failureReason)
        assertEquals(1, result.records.size)
        assertFalse(result.records[0].isSuccess)
        assertEquals("6A82", result.records[0].statusWord)
        assertTrue(result.errorMessage!!.contains("未能识别测试 AID"))
    }

    @Test
    fun testGetDataFailureAbortsAtStep2() {
        val mockTransceiver: (ByteArray) -> ByteArray = { cmd ->
            val cmdHex = cmd.toHexString()
            if (cmdHex.startsWith("00A4040006F04D43540001")) {
                "MCT-HCE-TEST-1.0".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x90.toByte(), 0x00)
            } else {
                // Return 67 00 on GET DATA
                byteArrayOf(0x67.toByte(), 0x00)
            }
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.FAILED, result.status)
        assertEquals(RfFailureReason.GET_DATA_FAILED, result.failureReason)
        assertEquals(2, result.records.size)
        assertTrue(result.records[0].isSuccess)
        assertFalse(result.records[1].isSuccess)
        assertEquals("6700", result.records[1].statusWord)
    }

    @Test
    fun testEchoMismatchFailureAbortsAtStep3() {
        val mockTransceiver: (ByteArray) -> ByteArray = { cmd ->
            val cmdHex = cmd.toHexString()
            when {
                cmdHex.startsWith("00A4040006F04D43540001") -> {
                    "MCT-HCE-TEST-1.0".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x90.toByte(), 0x00)
                }
                cmdHex.startsWith("00CA0002") -> {
                    ByteArray(16) { 0x00 } + byteArrayOf(0x90.toByte(), 0x00)
                }
                else -> {
                    // Return corrupted ECHO
                    "BADDCAFE".hexToByteArray() + byteArrayOf(0x90.toByte(), 0x00)
                }
            }
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.FAILED, result.status)
        assertEquals(RfFailureReason.ECHO_FAILED, result.failureReason)
        assertEquals(3, result.records.size)
        assertTrue(result.records[0].isSuccess)
        assertTrue(result.records[1].isSuccess)
        assertFalse(result.records[2].isSuccess)
    }

    @Test
    fun testTagLostExceptionHandling() {
        val mockTransceiver: (ByteArray) -> ByteArray = { _ ->
            throw TagLostException("Tag was lost in field")
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.FAILED, result.status)
        assertEquals(RfFailureReason.TIMEOUT_OR_DISCONNECTED, result.failureReason)
        assertTrue(result.errorMessage!!.contains("TagLostException"))
    }

    @Test
    fun testIOExceptionHandling() {
        val mockTransceiver: (ByteArray) -> ByteArray = { _ ->
            throw IOException("Transceive timeout")
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)

        assertEquals(RfTestStatus.FAILED, result.status)
        assertEquals(RfFailureReason.TIMEOUT_OR_DISCONNECTED, result.failureReason)
        assertTrue(result.errorMessage!!.contains("I/O 异常"))
    }

    @Test
    fun testFormatDiagnosticReport() {
        val mockTransceiver: (ByteArray) -> ByteArray = { _ ->
            byteArrayOf(0x6A.toByte(), 0x82.toByte())
        }

        val result = HceReaderEngine.executeTestPlan(mockTransceiver, sampleTagInfo)
        val report = HceReaderEngine.formatDiagnosticReport(result)

        assertTrue(report.contains("=== MCT HCE 双设备射频测试报告 ==="))
        assertTrue(report.contains("SELECT_AID_FAILED"))
        assertTrue(report.contains("04A1B2C3D4"))
        assertTrue(report.contains("261 字节"))
        assertTrue(report.contains(">> 00A4040006F04D43540001"))
        assertTrue(report.contains("<< 6A82"))
    }

    @Test
    fun testHexConversions() {
        val bytes = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00)
        assertEquals("00A40400", bytes.toHexString())
        assertEquals(4, "00A40400".hexToByteArray().size)
        assertEquals(0, "".hexToByteArray().size)
        assertEquals("", ByteArray(0).toHexString())
    }
}
