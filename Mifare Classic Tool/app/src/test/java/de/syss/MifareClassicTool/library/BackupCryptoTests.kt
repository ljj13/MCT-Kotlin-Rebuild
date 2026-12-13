package de.syss.MifareClassicTool.library

import de.syss.MifareClassicTool.library.backup.BackupCrypto
import de.syss.MifareClassicTool.library.backup.BackupCryptoResult
import de.syss.MifareClassicTool.library.backup.BackupHeader
import de.syss.MifareClassicTool.library.backup.Pbkdf2HmacSha256
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * P20.12 备份密码学专项：
 * 1) PBKDF2-HMAC-SHA256 对齐 RFC 7914 标准测试向量；
 * 2) 纯 Kotlin 回退路径与平台实现逐字节一致（低版本系统/无 JCE 时的兼容性）；
 * 3) AES-256-GCM 输出可被标准 JCE 解回（文件格式兼容性），且 AAD 覆盖头部；
 * 4) 篡改、错误密码、截断必须失败而不是返回垃圾数据；
 * 5) 流式加密/解密与大文件往返。
 */
class BackupCryptoTests {

    private fun hex(text: String): ByteArray =
        text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun pbkdf2_matchesRfc7914TestVectors() {
        val salt = "salt".toByteArray(Charsets.US_ASCII)
        val password = "password".toCharArray()

        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            Pbkdf2HmacSha256.derive(password, salt, 1, 32).toHex()
        )
        assertEquals(
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            Pbkdf2HmacSha256.derive(password, salt, 2, 32).toHex()
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            Pbkdf2HmacSha256.derive(password, salt, 4096, 32).toHex()
        )
    }

    @Test
    fun pbkdf2_fallbackImplementationMatchesPlatform() {
        val random = SecureRandom()
        repeat(5) {
            val salt = ByteArray(16).also(random::nextBytes)
            val password = CharArray(12) { ('a' + it % 26) }
            val platform = Pbkdf2HmacSha256.derive(password, salt, 4800, 32)
            val fallback = Pbkdf2HmacSha256.deriveFallback(password, salt, 4800, 32)
            assertArrayEquals("回退实现必须与平台实现一致", platform, fallback)
        }
    }

    @Test
    fun encrypt_usesCurrentHeaderAndIsReadableByStandardJce() {
        val password = "correct horse battery".toCharArray()
        val plaintext = ByteArray(2048) { (it % 251).toByte() }
        val blob = BackupCrypto.encrypt(plaintext, password, iterations = 12_000)

        val header = BackupHeader.readFrom(blob)
        assertNotNull("加密结果必须有 MCTBK 文件头", header)
        assertEquals(BackupHeader.FORMAT_VERSION, header!!.formatVersion)
        assertEquals(BackupHeader.KDF_PBKDF2_SHA256, header.kdfId)
        assertEquals(BackupHeader.CIPHER_AES_256_GCM, header.cipherId)
        assertEquals(12_000, header.iterations)

        // 用标准 JCE 按相同头部参数解回，验证格式与第三方实现兼容。
        val headerLength = BackupHeader.headerLength(header.salt.size, header.nonce.size)
        val key = Pbkdf2HmacSha256.derive(password, header.salt, header.iterations, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, header.nonce)
        )
        cipher.updateAAD(blob.copyOfRange(0, headerLength))
        val decrypted = cipher.doFinal(blob, headerLength, blob.size - headerLength)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun decrypt_roundTripsAndRejectsWrongPassword() {
        val password = "a-very-secret-passphrase".toCharArray()
        val plaintext = "资料库备份内容".toByteArray() + ByteArray(64) { it.toByte() }
        val blob = BackupCrypto.encrypt(plaintext, password, iterations = 12_000)

        val ok = BackupCrypto.decrypt(blob, password)
        assertTrue(ok is BackupCryptoResult.Success)
        assertArrayEquals(plaintext, (ok as BackupCryptoResult.Success).plaintext)

        val wrong = BackupCrypto.decrypt(blob, "another-password".toCharArray())
        assertTrue("错误密码必须返回失败", wrong is BackupCryptoResult.Failure)
        assertTrue(
            "错误密码提示应指向密码或文件被修改",
            (wrong as BackupCryptoResult.Failure).reason.contains("密码")
        )
    }

    @Test
    fun decrypt_rejectsTamperedCiphertextAndTruncatedFile() {
        val password = "tamper-check-pass".toCharArray()
        val blob = BackupCrypto.encrypt(ByteArray(512) { 7 }, password, iterations = 12_000)

        // 改动密文最后一字节：GCM tag 校验必须失败。
        val tampered = blob.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0x5A).toByte()
        val tamperedResult = BackupCrypto.decrypt(tampered, password)
        assertTrue(tamperedResult is BackupCryptoResult.Failure)
        assertTrue((tamperedResult as BackupCryptoResult.Failure).tampered)

        // 截断到只剩头部 + 一小段：必须报错，不能返回半截数据。
        val truncated = blob.copyOfRange(0, blob.size - 40)
        val truncatedResult = BackupCrypto.decrypt(truncated, password)
        assertTrue(truncatedResult is BackupCryptoResult.Failure)
    }

    @Test
    fun encryptFile_streamingRoundTripAndCleanup() {
        val dir = File(System.getProperty("java.io.tmpdir"), "mct-crypto-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        try {
            val source = File(dir, "payload.zip")
            val payload = ByteArray(3 * 1024 * 1024 + 17) { ((it * 31) % 256).toByte() }
            source.writeBytes(payload)

            val backup = File(dir, "payload${BackupCrypto.FILE_EXTENSION}")
            val written = BackupCrypto.encryptFile(source, backup, "streaming-pass".toCharArray(), 12_000)
            assertEquals(backup.length(), written)

            val restored = File(dir, "restored.zip")
            val result = BackupCrypto.decryptFile(backup, restored, "streaming-pass".toCharArray())
            assertTrue(result is BackupCryptoResult.StreamSuccess)
            assertArrayEquals(payload, restored.readBytes())

            // 失败路径不能把半成品留在目标位置。
            val broken = File(dir, "broken.zip")
            val bad = BackupCrypto.decryptFile(backup, broken, "wrong-pass".toCharArray())
            assertTrue(bad is BackupCryptoResult.Failure)
            assertTrue("解密失败不得写出目标文件", !broken.exists())

            // 临时文件必须清理干净。
            val leftovers = dir.listFiles()?.filter { it.name.startsWith(".tmp-") } ?: emptyList()
            assertTrue("不得残留临时文件：$leftovers", leftovers.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
