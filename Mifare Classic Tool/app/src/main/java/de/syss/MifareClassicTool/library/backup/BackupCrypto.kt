package de.syss.MifareClassicTool.library.backup

import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * PBKDF2-HMAC-SHA256。
 *
 * 用 `Mac` 手工实现而不是 `SecretKeyFactory("PBKDF2WithHmacSHA256")`，因为后者在 API 26
 * 以下不可用，而本应用 minSdk 21。实现严格按 RFC 8018 第 5.2 节，密码按 UTF-8 编码。
 */
object Pbkdf2HmacSha256 {

    private const val HASH_LEN = 32

    fun derive(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int = 32
    ): ByteArray {
        require(iterations > 0) { "iterations must be positive" }
        require(keyLengthBytes > 0) { "keyLength must be positive" }
        require(salt.isNotEmpty()) { "salt must not be empty" }

        val passwordBytes = String(password).toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))

        val blockCount = (keyLengthBytes + HASH_LEN - 1) / HASH_LEN
        val output = ByteArrayOutputStream(blockCount * HASH_LEN)

        for (block in 1..blockCount) {
            mac.reset()
            mac.update(salt)
            mac.update(byteArrayOf(
                (block ushr 24 and 0xFF).toByte(),
                (block ushr 16 and 0xFF).toByte(),
                (block ushr 8 and 0xFF).toByte(),
                (block and 0xFF).toByte()
            ))
            var u = mac.doFinal()
            val t = u.copyOf()

            for (i in 2..iterations) {
                mac.reset()
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            output.write(t)
        }
        val derived = output.toByteArray()
        return if (derived.size == keyLengthBytes) derived else derived.copyOf(keyLengthBytes)
    }
}

/** 备份文件头。字段顺序即磁盘布局，不可随意调整。 */
data class BackupHeader(
    val formatVersion: Int,
    val flags: Int,
    val kdfId: Int,
    val cipherId: Int,
    val iterations: Int,
    val salt: ByteArray,
    val nonce: ByteArray
) {
    fun encode(): ByteArray {
        require(salt.size <= 255) { "salt too long" }
        require(nonce.size <= 255) { "nonce too long" }
        val out = ByteArrayOutputStream(HEADER_CORE_SIZE + salt.size + nonce.size)
        out.write(MAGIC)
        out.write(formatVersion and 0xFF)
        out.write(flags ushr 8 and 0xFF)
        out.write(flags and 0xFF)
        out.write(kdfId and 0xFF)
        out.write(cipherId and 0xFF)
        out.write(iterations ushr 24 and 0xFF)
        out.write(iterations ushr 16 and 0xFF)
        out.write(iterations ushr 8 and 0xFF)
        out.write(iterations and 0xFF)
        out.write(salt.size)
        out.write(nonce.size)
        out.write(salt)
        out.write(nonce)
        return out.toByteArray()
    }

    companion object {
        val MAGIC = byteArrayOf('M'.code.toByte(), 'C'.code.toByte(), 'T'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
        const val FORMAT_VERSION = 1
        const val KDF_PBKDF2_SHA256 = 1
        const val CIPHER_AES_256_GCM = 1
        const val DEFAULT_ITERATIONS = 210_000
        const val MIN_ITERATIONS = 10_000
        const val MAX_ITERATIONS = 5_000_000
        const val SALT_LEN = 16
        const val NONCE_LEN = 12

        private const val HEADER_CORE_SIZE = 5 + 1 + 2 + 1 + 1 + 4 + 1 + 1

        fun readFrom(bytes: ByteArray, offset: Int = 0): BackupHeader? {
            if (bytes.size - offset < HEADER_CORE_SIZE) return null
            val magic = bytes.copyOfRange(offset, offset + 5)
            if (!magic.contentEquals(MAGIC)) return null
            var pos = offset + 5
            val version = bytes[pos++].toInt() and 0xFF
            val flags = ((bytes[pos++].toInt() and 0xFF) shl 8) or (bytes[pos++].toInt() and 0xFF)
            val kdfId = bytes[pos++].toInt() and 0xFF
            val cipherId = bytes[pos++].toInt() and 0xFF
            val iterations = ((bytes[pos++].toInt() and 0xFF) shl 24) or
                ((bytes[pos++].toInt() and 0xFF) shl 16) or
                ((bytes[pos++].toInt() and 0xFF) shl 8) or
                (bytes[pos++].toInt() and 0xFF)
            val saltLen = bytes[pos++].toInt() and 0xFF
            val nonceLen = bytes[pos++].toInt() and 0xFF
            if (saltLen == 0 || nonceLen == 0 || bytes.size - pos < saltLen + nonceLen) return null
            val salt = bytes.copyOfRange(pos, pos + saltLen)
            pos += saltLen
            val nonce = bytes.copyOfRange(pos, pos + nonceLen)
            return BackupHeader(version, flags, kdfId, cipherId, iterations, salt, nonce)
        }

        /** 头部长度（含 salt 与 nonce）。 */
        fun headerLength(saltLen: Int, nonceLen: Int): Int = HEADER_CORE_SIZE + saltLen + nonceLen
    }
}

sealed class BackupCryptoResult {
    data class Success(val plaintext: ByteArray) : BackupCryptoResult()
    data class Failure(val reason: String, val tampered: Boolean = false) : BackupCryptoResult()
}

/**
 * 备份加密：AES-256-GCM + PBKDF2-HMAC-SHA256。
 *
 * - Salt / Nonce 每次都用 [SecureRandom] 重新生成，绝不复用。
 * - 文件头（含 salt / nonce / 迭代次数 / 版本）作为 GCM 的 AAD，因此头部被改动也会导致解密失败。
 * - 密码错误与密文被改动都会得到 `AEADBadTagException`，对外统一表现为"拒绝恢复"。
 */
object BackupCrypto {

    const val MAX_BACKUP_BYTES = 512L * 1024 * 1024

    fun encrypt(
        plaintext: ByteArray,
        password: CharArray,
        iterations: Int = BackupHeader.DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom()
    ): ByteArray {
        require(password.isNotEmpty()) { "password must not be empty" }
        require(iterations in BackupHeader.MIN_ITERATIONS..BackupHeader.MAX_ITERATIONS)
        val salt = ByteArray(BackupHeader.SALT_LEN).also { random.nextBytes(it) }
        val nonce = ByteArray(BackupHeader.NONCE_LEN).also { random.nextBytes(it) }
        val header = BackupHeader(
            formatVersion = BackupHeader.FORMAT_VERSION,
            flags = 0,
            kdfId = BackupHeader.KDF_PBKDF2_SHA256,
            cipherId = BackupHeader.CIPHER_AES_256_GCM,
            iterations = iterations,
            salt = salt,
            nonce = nonce
        )
        val headerBytes = header.encode()
        val key = Pbkdf2HmacSha256.derive(password, salt, iterations, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(headerBytes)
        val ciphertext = cipher.doFinal(plaintext)
        key.fill(0)
        return headerBytes + ciphertext
    }

    fun decrypt(fileBytes: ByteArray, password: CharArray): BackupCryptoResult {
        if (fileBytes.size > MAX_BACKUP_BYTES) {
            return BackupCryptoResult.Failure("备份文件过大")
        }
        if (fileBytes.size < 64) {
            return BackupCryptoResult.Failure("不是有效的备份文件")
        }
        val header = BackupHeader.readFrom(fileBytes)
            ?: return BackupCryptoResult.Failure("不是有效的备份文件（文件头无法识别）")
        if (header.formatVersion != BackupHeader.FORMAT_VERSION) {
            return BackupCryptoResult.Failure("不支持的备份格式版本：${header.formatVersion}")
        }
        if (header.kdfId != BackupHeader.KDF_PBKDF2_SHA256 || header.cipherId != BackupHeader.CIPHER_AES_256_GCM) {
            return BackupCryptoResult.Failure("不支持的备份加密算法")
        }
        if (header.iterations !in BackupHeader.MIN_ITERATIONS..BackupHeader.MAX_ITERATIONS) {
            return BackupCryptoResult.Failure("备份参数异常")
        }
        val headerLength = BackupHeader.headerLength(header.salt.size, header.nonce.size)
        if (fileBytes.size <= headerLength + 16) {
            return BackupCryptoResult.Failure("备份数据不完整")
        }
        val headerBytes = fileBytes.copyOfRange(0, headerLength)
        val ciphertext = fileBytes.copyOfRange(headerLength, fileBytes.size)
        return try {
            val key = Pbkdf2HmacSha256.derive(password, header.salt, header.iterations, 32)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.nonce))
            cipher.updateAAD(headerBytes)
            val plaintext = cipher.doFinal(ciphertext)
            key.fill(0)
            BackupCryptoResult.Success(plaintext)
        } catch (e: AEADBadTagException) {
            BackupCryptoResult.Failure("密码错误或备份文件已被修改", tampered = true)
        } catch (e: GeneralSecurityException) {
            BackupCryptoResult.Failure("解密失败：${e.javaClass.simpleName}", tampered = true)
        }
    }
}
