package de.syss.MifareClassicTool

import android.nfc.cardemulation.HostApduService
import de.syss.MifareClassicTool.emulation.hce.HceManager
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.hexToByteArray
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.toHexString
import de.syss.MifareClassicTool.emulation.protocol.ApduStatus
import de.syss.MifareClassicTool.emulation.protocol.CommandApdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApduDispatcherTest {

    private lateinit var dispatcher: ApduDispatcher

    @Before
    fun setUp() {
        dispatcher = ApduDispatcher()
        HceManager.isEmulationEnabled.value = false
        HceManager.clearLogs()
    }

    @Test
    fun testSelectAidSuccess() {
        // SELECT AID: 00 A4 04 00 06 F04D43540001
        val selectApdu = "00A4040006F04D43540001".hexToByteArray()
        val response = dispatcher.process(selectApdu)
        val responseHex = response.toHexString()

        assertTrue(responseHex.endsWith("9000"))
        assertTrue(dispatcher.isSelected)

        val payload = response.copyOfRange(0, response.size - 2)
        val text = String(payload, Charsets.US_ASCII)
        assertEquals("MCT-HCE-TEST-v4.0", text)
    }

    @Test
    fun testSelectAidUnknownReturns6A82() {
        // SELECT AID with unknown Visa AID (A0000000031010)
        val unknownAidApdu = "00A4040007A0000000031010".hexToByteArray()
        val response = dispatcher.process(unknownAidApdu)

        assertArrayEquals(ApduStatus.FILE_NOT_FOUND, response)
        assertEquals("6A82", response.toHexString())
        assertFalse(dispatcher.isSelected)
    }

    @Test
    fun testRepeatedSelectAidResetsSessionGracefully() {
        val selectApdu = "00A4040006F04D43540001".hexToByteArray()
        val getDataApdu = "00CA000210".hexToByteArray()

        // 1. Initial SELECT
        val resp1 = dispatcher.process(selectApdu)
        assertTrue(resp1.toHexString().endsWith("9000"))
        assertTrue(dispatcher.isSelected)

        // 2. Normal GET DATA works while selected
        val respData = dispatcher.process(getDataApdu)
        assertTrue(respData.toHexString().endsWith("9000"))

        // 3. Repeated SELECT resets and re-establishes session cleanly
        val resp2 = dispatcher.process(selectApdu)
        assertTrue(resp2.toHexString().endsWith("9000"))
        assertTrue(dispatcher.isSelected)

        // 4. Repeated SELECT with unknown AID clears selection
        val unknownSelect = "00A4040007A0000000031010".hexToByteArray()
        val respUnknown = dispatcher.process(unknownSelect)
        assertEquals("6A82", respUnknown.toHexString())
        assertFalse(dispatcher.isSelected)
    }

    @Test
    fun testCommandBeforeSelectAidRejectedWithSecurityNotSatisfied() {
        dispatcher.resetSession()
        assertFalse(dispatcher.isSelected)

        // Attempt GET DATA without prior SELECT AID
        val getDataApdu = "00CA000210".hexToByteArray()
        val response = dispatcher.process(getDataApdu)

        assertArrayEquals(ApduStatus.SECURITY_NOT_SATISFIED, response)
        assertEquals("6982", response.toHexString())

        // Attempt ECHO without prior SELECT AID
        val echoApdu = "8000000004DEADBEEF".hexToByteArray()
        val echoResponse = dispatcher.process(echoApdu)
        assertArrayEquals(ApduStatus.SECURITY_NOT_SATISFIED, echoResponse)
        assertEquals("6982", echoResponse.toHexString())
    }

    @Test
    fun testGetDataReturnsSyntheticBlock() {
        // Select application first
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // GET DATA: 00 CA 00 02 10 (read block 2, expect 16 bytes)
        val getDataApdu = "00CA000210".hexToByteArray()
        val response = dispatcher.process(getDataApdu)
        val responseHex = response.toHexString()

        assertTrue(responseHex.endsWith("9000"))
        // 16 bytes payload + 2 bytes SW = 18 bytes
        assertEquals(18, response.size)
    }

    @Test
    fun testGetDataWrongP1ReturnsWrongLength() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // Invalid P1 = 0x01
        val invalidP1Apdu = "00CA010210".hexToByteArray()
        val response = dispatcher.process(invalidP1Apdu)

        assertArrayEquals(ApduStatus.WRONG_LENGTH, response)
        assertEquals("6700", response.toHexString())
    }

    @Test
    fun testEchoCommand() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // ECHO: 80 00 00 00 04 DEADBEEF
        val echoApdu = "8000000004DEADBEEF".hexToByteArray()
        val response = dispatcher.process(echoApdu)
        val responseHex = response.toHexString()

        assertEquals("DEADBEEF9000", responseHex)
    }

    @Test
    fun testUnsupportedInsReturns6D00() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // 00 B0 00 00 (READ BINARY - unsupported INS 0xB0)
        val readBinaryApdu = "00B0000004".hexToByteArray()
        val response = dispatcher.process(readBinaryApdu)

        assertArrayEquals(ApduStatus.INS_NOT_SUPPORTED, response)
        assertEquals("6D00", response.toHexString())
    }

    @Test
    fun testUnsupportedClaReturns6E00() {
        // E0 00 00 00 (Proprietary unsupported CLA 0xE0)
        val invalidClaApdu = "E000000004DEADBEEF".hexToByteArray()
        val response = dispatcher.process(invalidClaApdu)

        assertArrayEquals(ApduStatus.CLA_NOT_SUPPORTED, response)
        assertEquals("6E00", response.toHexString())
    }

    @Test
    fun testMalformedShortApduReturns6F00() {
        val shortApdu = byteArrayOf(0x00, 0xA4.toByte())
        val response = dispatcher.process(shortApdu)

        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, response)
        assertEquals("6F00", response.toHexString())
    }

    @Test
    fun testMalformedWrongLcLengthReturns6700() {
        // Lc specifies 0x10 (16 bytes) but only 3 data bytes provided
        val wrongLcApdu = "00A4040010AABBCC".hexToByteArray()
        val response = dispatcher.process(wrongLcApdu)

        assertArrayEquals(ApduStatus.WRONG_LENGTH, response)
        assertEquals("6700", response.toHexString())
    }

    @Test
    fun testCommandApduParser() {
        val raw = "00A4040006F04D43540001".hexToByteArray()
        val cmd = CommandApdu.parse(raw)

        assertNotNull(cmd)
        assertEquals(0x00, cmd!!.cla)
        assertEquals(0xA4, cmd.ins)
        assertEquals(0x04, cmd.p1)
        assertEquals(0x00, cmd.p2)
        assertEquals("F04D43540001", cmd.data.toHexString())
        assertTrue(cmd.isSelectAid)
    }

    @Test
    fun testHceManagerHardenedAgainstReaderTimeoutWhenDisabled() {
        HceManager.isEmulationEnabled.value = false
        val raw = "00A4040006F04D43540001".hexToByteArray()

        // Hardened: When disabled, MUST return 6A 82 within 1ms, NOT null (which causes 1000ms RF timeout)
        val response = HceManager.processApdu(raw)
        assertNotNull(response)
        assertEquals("6A82", response.toHexString())
        assertEquals(0, HceManager.apduLogs.size)

        // When enabled, processApdu processes and logs
        HceManager.isEmulationEnabled.value = true
        val activeResponse = HceManager.processApdu(raw)
        assertNotNull(activeResponse)
        assertTrue(activeResponse.toHexString().endsWith("9000"))
        assertEquals(1, HceManager.apduLogs.size)

        val log = HceManager.apduLogs[0]
        assertEquals("00A4040006F04D43540001", log.commandHex)
        assertTrue(log.isSuccess)
    }

    @Test
    fun testHceManagerDeactivationClearsSessionAndLogs() {
        HceManager.isEmulationEnabled.value = true
        HceManager.processApdu("00A4040006F04D43540001".hexToByteArray())
        assertTrue(HceManager.mDispatcher.isSelected)

        // Simulate NFC RF link loss
        HceManager.onDeactivated(HostApduService.DEACTIVATION_LINK_LOSS)
        assertFalse(HceManager.mDispatcher.isSelected)

        val lastLog = HceManager.apduLogs.last()
        assertTrue(lastLog.commandHex.contains("LINK_LOSS"))

        // Simulate NFC deselect
        HceManager.onDeactivated(HostApduService.DEACTIVATION_DESELECTED)
        assertFalse(HceManager.mDispatcher.isSelected)

        val finalLog = HceManager.apduLogs.last()
        assertTrue(finalLog.commandHex.contains("DESELECTED"))
    }
}
