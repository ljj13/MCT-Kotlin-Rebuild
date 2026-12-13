package de.syss.MifareClassicTool.library

import de.syss.MifareClassicTool.library.backup.BackupCrypto
import de.syss.MifareClassicTool.library.backup.BackupCryptoResult
import de.syss.MifareClassicTool.library.backup.BackupHeader
import de.syss.MifareClassicTool.library.backup.Pbkdf2HmacSha256
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class CryptoAndBackupFormatTest {

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    // RFC 8018 / 常见 PBKDF2-HMAC-SHA256 参考向量
    @Test
    fun pbkdf2_matchesReferenceVectors() {
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            hex(Pbkdf2HmacSha256.derive("password".toCharArray(), "salt".toByteArray(), 1, 32))
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            hex(Pbkdf2HmacSha256.derive("password".toCharArray(), "salt".toByteArray(), 4096, 32))
        )
    }

    @Test
    fun pbkdf2_rejectsInvalidParameters() {
        val salt = ByteArray(16) { 1 }
        runCatching { Pbkdf2HmacSha256.derive("pw".toCharArray(), ByteArray(0), 10, 32) }
            .also { assertTrue(it.isFailure) }
        runCatching { Pbkdf2HmacSha256.derive("pw".toCharArray(), salt, 0, 32) }
            .also { assertTrue(it.isFailure) }
    }

    @Test
    fun encryptDecrypt_roundTrip() {
        val payload = "hello mct library 卡资料".toByteArray(Charsets.UTF_8)
        val encrypted = BackupCrypto.encrypt(payload, "correct horse".toCharArray(), 12_000)
        val result = BackupCrypto.decrypt(encrypted, "correct horse".toCharArray())
        assertTrue(result is BackupCryptoResult.Success)
        assertArrayEquals(payload, (result as BackupCryptoResult.Success).plaintext)
    }

    @Test
    fun decrypt_wrongPassword_isRejected() {
        val encrypted = BackupCrypto.encrypt("data".toByteArray(), "right-password".toCharArray(), 12_000)
        val result = BackupCrypto.decrypt(encrypted, "wrong-password".toCharArray())
        assertTrue(result is BackupCryptoResult.Failure)
        assertTrue((result as BackupCryptoResult.Failure).tampered)
    }

    @Test
    fun decrypt_tamperedCiphertext_isRejected() {
        val encrypted = BackupCrypto.encrypt("data".toByteArray(), "password123".toCharArray(), 12_000)
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 1] = (tampered.last().toInt() xor 0x01).toByte()
        val result = BackupCrypto.decrypt(tampered, "password123".toCharArray())
        assertTrue(result is BackupCryptoResult.Failure)
    }

    @Test
    fun decrypt_tamperedHeader_isRejected() {
        val encrypted = BackupCrypto.encrypt("data".toByteArray(), "password123".toCharArray(), 12_000)
        val tampered = encrypted.copyOf()
        // 改 salt 的最后一个字节（头部受 AAD 保护）
        tampered[BackupHeader.headerLength(BackupHeader.SALT_LEN, BackupHeader.NONCE_LEN) - 13] =
            (tampered[BackupHeader.headerLength(BackupHeader.SALT_LEN, BackupHeader.NONCE_LEN) - 13].toInt() xor 0x01).toByte()
        val result = BackupCrypto.decrypt(tampered, "password123".toCharArray())
        assertTrue(result is BackupCryptoResult.Failure)
    }

    @Test
    fun decrypt_garbage_isRejected() {
        val result = BackupCrypto.decrypt(ByteArray(100) { 7 }, "password123".toCharArray())
        assertTrue(result is BackupCryptoResult.Failure)
        assertFalse((result as BackupCryptoResult.Failure).tampered)
    }

    @Test
    fun header_roundTrip() {
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (it + 1).toByte() }
        val header = BackupHeader(
            formatVersion = BackupHeader.FORMAT_VERSION,
            flags = 0,
            kdfId = BackupHeader.KDF_PBKDF2_SHA256,
            cipherId = BackupHeader.CIPHER_AES_256_GCM,
            iterations = 210_000,
            salt = salt,
            nonce = nonce
        )
        val parsed = BackupHeader.readFrom(header.encode())
        assertNotNull(parsed)
        assertEquals(210_000, parsed!!.iterations)
        assertArrayEquals(salt, parsed.salt)
        assertArrayEquals(nonce, parsed.nonce)
    }

    @Test
    fun encrypt_usesFreshSaltAndNonce() {
        val random = SecureRandom()
        val a = BackupCrypto.encrypt("x".toByteArray(), "password123".toCharArray(), 12_000, random)
        val b = BackupCrypto.encrypt("x".toByteArray(), "password123".toCharArray(), 12_000, random)
        val ha = BackupHeader.readFrom(a)!!
        val hb = BackupHeader.readFrom(b)!!
        assertFalse(ha.salt.contentEquals(hb.salt))
        assertFalse(ha.nonce.contentEquals(hb.nonce))
    }
}
