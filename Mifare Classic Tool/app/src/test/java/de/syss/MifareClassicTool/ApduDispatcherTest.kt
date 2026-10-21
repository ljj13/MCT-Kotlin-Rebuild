package de.syss.MifareClassicTool

import de.syss.MifareClassicTool.emulation.hce.HceManager
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.hexToByteArray
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher.Companion.toHexString
import de.syss.MifareClassicTool.emulation.protocol.ApduStatus
import de.syss.MifareClassicTool.emulation.protocol.CommandApdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApduDispatcherTest {

    private lateinit var dispatcher: ApduDispatcher

    @Before
    fun setUp() {
        dispatcher = ApduDispatcher()
        HceManager.setEnabled(false)
        HceManager.clearLogs()
    }

    @Test
    fun testSelectAidSuccess() {
        // SELECT AID: 00 A4 04 00 06 F04D43540001
        val selectApdu = "00A4040006F04D43540001".hexToByteArray()
        val response = dispatcher.process(selectApdu)
        val responseHex = response.toHexString()

        assertTrue(responseHex.endsWith("9000"))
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
    }

    @Test
    fun testGetDataReturnsSyntheticBlock() {
        // GET DATA: 00 CA 00 02 10 (read block 2, expect 16 bytes)
        val getDataApdu = "00CA000210".hexToByteArray()
        val response = dispatcher.process(getDataApdu)
        val responseHex = response.toHexString()

        assertTrue(responseHex.endsWith("9000"))
        // 16 bytes payload + 2 bytes SW = 18 bytes
        assertEquals(18, response.size)
    }

    @Test
    fun testEchoCommand() {
        // ECHO: 80 00 00 00 04 DEADBEEF
        val echoApdu = "8000000004DEADBEEF".hexToByteArray()
        val response = dispatcher.process(echoApdu)
        val responseHex = response.toHexString()

        assertEquals("DEADBEEF9000", responseHex)
    }

    @Test
    fun testUnsupportedInsReturns6D00() {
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
    fun testHceManagerDormantWhenDisabled() {
        HceManager.setEnabled(false)
        val raw = "00A4040006F04D43540001".hexToByteArray()

        // When disabled, processApdu MUST return null to ignore traffic
        val response = HceManager.processApdu(raw)
        assertNull(response)
        assertEquals(0, HceManager.apduLogs.size)

        // When enabled, processApdu processes and logs
        HceManager.setEnabled(true)
        val activeResponse = HceManager.processApdu(raw)
        assertNotNull(activeResponse)
        assertTrue(activeResponse!!.toHexString().endsWith("9000"))
        assertEquals(1, HceManager.apduLogs.size)

        val log = HceManager.apduLogs[0]
        assertEquals("00A4040006F04D43540001", log.commandHex)
        assertTrue(log.isSuccess)
    }
}
