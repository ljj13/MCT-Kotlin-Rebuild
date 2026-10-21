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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ApduDispatcherTest {

    private lateinit var dispatcher: ApduDispatcher

    @Before
    fun setUp() {
        dispatcher = ApduDispatcher()
        HceManager.isEmulationEnabled.value = false
        HceManager.clearLogs()
    }

    // =========================================================================
    // 1. SELECT AID Tests
    // =========================================================================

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
        assertEquals(ApduDispatcher.CARD_HEADER, text)
        assertEquals("MCT-HCE-TEST-1.0", text)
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

        // 5. Subsequent GET DATA is now rejected
        val respDataBlocked = dispatcher.process(getDataApdu)
        assertEquals("6982", respDataBlocked.toHexString())
    }

    // =========================================================================
    // 2. Unselected State Guard Tests
    // =========================================================================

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

        // Attempt unsupported INS before SELECT AID
        val unsupportedApdu = "00B0000004".hexToByteArray()
        val unsuppResponse = dispatcher.process(unsupportedApdu)
        assertArrayEquals(ApduStatus.SECURITY_NOT_SATISFIED, unsuppResponse)
    }

    // =========================================================================
    // 3. GET DATA & Block Boundaries Tests
    // =========================================================================

    @Test
    fun testGetDataReturnsSyntheticBlock() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // GET DATA: 00 CA 00 02 10 (read block 2, expect 16 bytes)
        val getDataApdu = "00CA000210".hexToByteArray()
        val response = dispatcher.process(getDataApdu)
        val responseHex = response.toHexString()

        assertTrue(responseHex.endsWith("9000"))
        assertEquals(18, response.size) // 16 bytes synthetic block + 2 bytes SW
    }

    @Test
    fun testGetDataBlockBoundaries() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // Block 0 (Sector 0, Block 0)
        val resp0 = dispatcher.process("00CA000010".hexToByteArray())
        assertTrue(resp0.toHexString().endsWith("9000"))
        assertEquals(18, resp0.size)

        // Block 63 (0x3F: Sector 15 Trailer on 1K card)
        val resp63 = dispatcher.process("00CA003F10".hexToByteArray())
        assertTrue(resp63.toHexString().endsWith("9000"))
        assertEquals(18, resp63.size)

        // Block 255 (0xFF: Max 1-byte block index)
        val resp255 = dispatcher.process("00CA00FF10".hexToByteArray())
        assertTrue(resp255.toHexString().endsWith("9000"))
        assertEquals(18, resp255.size)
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

    // =========================================================================
    // 4. ECHO Command Tests
    // =========================================================================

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
    fun testEchoZeroLengthPayload() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // ECHO with 4-byte header, zero data bytes
        val emptyEchoApdu = byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00)
        val response = dispatcher.process(emptyEchoApdu)
        assertEquals("9000", response.toHexString())
    }

    // =========================================================================
    // 5. APDU Length Boundaries & Malformed Handling
    // =========================================================================

    @Test
    fun testMalformedShortApduReturns6F00() {
        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, dispatcher.process(null))
        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, dispatcher.process(ByteArray(0)))
        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, dispatcher.process(byteArrayOf(0x00)))
        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, dispatcher.process(byteArrayOf(0x00, 0xA4.toByte())))
        assertArrayEquals(ApduStatus.UNKNOWN_ERROR, dispatcher.process(byteArrayOf(0x00, 0xA4.toByte(), 0x04)))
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
    fun testExtendedLengthApduHandling() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        // ECHO with 64-byte payload
        val data64 = ByteArray(64) { it.toByte() }
        val header = byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00, 64)
        val fullApdu = header + data64
        val response = dispatcher.process(fullApdu)

        assertTrue(response.toHexString().endsWith("9000"))
        assertEquals(66, response.size)
        assertArrayEquals(data64, response.copyOfRange(0, 64))
    }

    // =========================================================================
    // 6. Unsupported CLA / INS Tests
    // =========================================================================

    @Test
    fun testUnsupportedClaReturns6E00() {
        val testClas = intArrayOf(0x01, 0x10, 0x20, 0x90, 0xE0, 0xFF)
        for (cla in testClas) {
            val invalidClaApdu = byteArrayOf(cla.toByte(), 0x00, 0x00, 0x00)
            val response = dispatcher.process(invalidClaApdu)
            assertArrayEquals(ApduStatus.CLA_NOT_SUPPORTED, response)
            assertEquals("6E00", response.toHexString())
        }
    }

    @Test
    fun testUnsupportedInsReturns6D00() {
        dispatcher.process("00A4040006F04D43540001".hexToByteArray())

        val testInss = intArrayOf(0x00, 0x10, 0xB0, 0xD6, 0x82, 0xFF)
        for (ins in testInss) {
            // CLA 0x00 with non-supported INS
            val unsuppApdu = byteArrayOf(0x00, ins.toByte(), 0x00, 0x00)
            val response = dispatcher.process(unsuppApdu)
            assertArrayEquals(ApduStatus.INS_NOT_SUPPORTED, response)
            assertEquals("6D00", response.toHexString())
        }
    }

    // =========================================================================
    // 7. CommandApdu Parser Unit Tests
    // =========================================================================

    @Test
    fun testCommandApduParser() {
        // Case 1: 4-byte APDU (Header only)
        val cmd4 = CommandApdu.parse(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00))
        assertNotNull(cmd4)
        assertEquals(0x00, cmd4!!.cla)
        assertEquals(0xA4, cmd4.ins)
        assertEquals(0, cmd4.data.size)
        assertNull(cmd4.le)

        // Case 2: 5-byte APDU (Header + Le)
        val cmd5 = CommandApdu.parse(byteArrayOf(0x00, 0xCA.toByte(), 0x00, 0x01, 0x10))
        assertNotNull(cmd5)
        assertEquals(16, cmd5!!.le)
        assertEquals(0, cmd5.data.size)

        // Case 3: Header + Lc + Data
        val rawSelect = "00A4040006F04D43540001".hexToByteArray()
        val cmdSelect = CommandApdu.parse(rawSelect)
        assertNotNull(cmdSelect)
        assertEquals("F04D43540001", cmdSelect!!.data.toHexString())
        assertTrue(cmdSelect.isSelectAid)
        assertNull(cmdSelect.le)

        // Case 4: Header + Lc + Data + Le
        val rawWithLe = "00A4040006F04D4354000100".hexToByteArray()
        val cmdWithLe = CommandApdu.parse(rawWithLe)
        assertNotNull(cmdWithLe)
        assertEquals("F04D43540001", cmdWithLe!!.data.toHexString())
        assertEquals(256, cmdWithLe.le) // Le = 0x00 means 256 bytes in ISO 7816
    }

    // =========================================================================
    // 8. HceManager Hardening & Reader Timeout Prevention
    // =========================================================================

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

    // =========================================================================
    // 9. HceManager Recent Command Results Tracking
    // =========================================================================

    @Test
    fun testHceManagerRecentCommandTracking() {
        HceManager.isEmulationEnabled.value = true

        // 1. SELECT AID
        HceManager.processApdu("00A4040006F04D43540001".hexToByteArray())
        val selectRes = HceManager.lastSelectResult.value
        assertNotNull(selectRes)
        assertEquals("SELECT AID", selectRes!!.commandName)
        assertEquals("9000", selectRes.statusWord)
        assertTrue(selectRes.isSuccess)
        assertTrue(selectRes.detail.contains("F04D43540001"))

        // 2. GET DATA
        HceManager.processApdu("00CA000510".hexToByteArray())
        val getDataRes = HceManager.lastGetDataResult.value
        assertNotNull(getDataRes)
        assertEquals("GET DATA", getDataRes!!.commandName)
        assertEquals("9000", getDataRes.statusWord)
        assertTrue(getDataRes.isSuccess)
        assertTrue(getDataRes.detail.contains("5"))

        // 3. ECHO
        HceManager.processApdu("8000000004AABBCCDD".hexToByteArray())
        val echoRes = HceManager.lastEchoResult.value
        assertNotNull(echoRes)
        assertEquals("ECHO", echoRes!!.commandName)
        assertEquals("9000", echoRes.statusWord)
        assertTrue(echoRes.isSuccess)
        assertTrue(echoRes.detail.contains("AABBCCDD"))
    }

    // =========================================================================
    // 10. Deactivation, Link Loss & Re-selection Tests
    // =========================================================================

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

        // Re-select after disconnect
        HceManager.processApdu("00A4040006F04D43540001".hexToByteArray())
        assertTrue(HceManager.mDispatcher.isSelected)

        // Simulate NFC deselect
        HceManager.onDeactivated(HostApduService.DEACTIVATION_DESELECTED)
        assertFalse(HceManager.mDispatcher.isSelected)

        val finalLog = HceManager.apduLogs.last()
        assertTrue(finalLog.commandHex.contains("DESELECTED"))
    }

    // =========================================================================
    // 11. Log Capacity Limit (Strict 50 Items) & Clear
    // =========================================================================

    @Test
    fun testHceManagerLogCapacityStrictLimit() {
        HceManager.isEmulationEnabled.value = true
        HceManager.clearLogs()
        assertEquals(0, HceManager.apduLogs.size)

        // Select AID once
        HceManager.processApdu("00A4040006F04D43540001".hexToByteArray())

        // Send 60 ECHO commands
        for (i in 1..60) {
            val payload = String.format("%08X", i).hexToByteArray()
            val apdu = byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00, 0x04) + payload
            HceManager.processApdu(apdu)
        }

        // Verify size is capped strictly at 50
        assertEquals(50, HceManager.apduLogs.size)

        // Verify clearLogs cleans everything including last results
        HceManager.clearLogs()
        assertEquals(0, HceManager.apduLogs.size)
        assertNull(HceManager.lastSelectResult.value)
        assertNull(HceManager.lastGetDataResult.value)
        assertNull(HceManager.lastEchoResult.value)
    }

    // =========================================================================
    // 12. Concurrency & Thread Safety Test
    // =========================================================================

    @Test
    fun testHceManagerConcurrentApduProcessing() {
        HceManager.isEmulationEnabled.value = true
        HceManager.clearLogs()

        // Select AID first
        HceManager.processApdu("00A4040006F04D43540001".hexToByteArray())

        val threadCount = 8
        val commandsPerThread = 15
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val successCounter = AtomicInteger(0)

        for (t in 0 until threadCount) {
            executor.submit {
                try {
                    for (i in 0 until commandsPerThread) {
                        val getDataApdu = "00CA000110".hexToByteArray()
                        val response = HceManager.processApdu(getDataApdu)
                        if (response.toHexString().endsWith("9000")) {
                            successCounter.incrementAndGet()
                        }
                    }
                } finally {
                    latch.countDown()
                }
            }
        }

        latch.await()
        executor.shutdown()

        assertEquals(threadCount * commandsPerThread, successCounter.get())
        assertTrue(HceManager.apduLogs.size <= 50)
    }
}
