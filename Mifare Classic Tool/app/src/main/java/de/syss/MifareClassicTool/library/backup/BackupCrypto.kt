package de.syss.MifareClassicTool.library.backup

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.CharBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.SecretKeyFactory

/**
 * PBKDF2-HMAC-SHA256（RFC 8018 §5.2），密码按 UTF-8 编码。
 *
 * 优先使用平台实现 `SecretKeyFactory("PBKDF2WithHmacSHA256")`（API 26+，Conscrypt/BouncyCastle
 * 等经过广泛验证的实现）；API 21–25 没有该算法名，回退到本文件内严格按 RFC 8018 实现的纯 Kotlin 版本。
 * 两条路径输出逐字节一致，由 [CryptoVectorsTest] 用标准向量与交叉比对保证。
 *
 * 密码内存说明（如实描述，不过度承诺）：`CharArray` 由调用方负责清零；派生时临时产生的
 * UTF-8 字节数组在本函数内 `finally` 清零；但 JVM 无法保证堆上任意中间副本被立即抹除，
 * 因此本实现不宣称"密码在物理内存中绝对不可恢复"。
 */
object Pbkdf2HmacSha256 {

    private const val HASH_LEN = 32
    private const val PLATFORM_ALGORITHM = "PBKDF2WithHmacSHA256"

    fun derive(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int = 32
    ): ByteArray {
        require(iterations > 0) { "iterations must be positive" }
        require(keyLengthBytes > 0) { "keyLength must be positive" }
        require(salt.isNotEmpty()) { "salt must not be empty" }
        return try {
            derivePlatform(password, salt, iterations, keyLengthBytes)
        } catch (_: GeneralSecurityException) {
            deriveFallback(password, salt, iterations, keyLengthBytes)
        }
    }

    private fun derivePlatform(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int
    ): ByteArray {
        val factory = SecretKeyFactory.getInstance(PLATFORM_ALGORITHM)
        val spec = PBEKeySpec(password, salt, iterations, keyLengthBytes * 8)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** 纯 Kotlin 回退实现，用于 API 21–25；行为与平台实现一致。 */
    internal fun deriveFallback(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int = 32
    ): ByteArray {
        val passwordBytes = passwordToUtf8(password)
        try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))

            val blockCount = (keyLengthBytes + HASH_LEN - 1) / HASH_LEN
            val output = ByteArrayOutputStream(blockCount * HASH_LEN)

            for (block in 1..blockCount) {
                mac.reset()
                mac.update(salt)
                mac.update(
                    byteArrayOf(
                        (block ushr 24 and 0xFF).toByte(),
                        (block ushr 16 and 0xFF).toByte(),
                        (block ushr 8 and 0xFF).toByte(),
                        (block and 0xFF).toByte()
                    )
                )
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
        } finally {
            passwordBytes.fill(0)
        }
    }

    /** CharArray → UTF-8 字节，不经过不可擦除的 String。 */
    internal fun passwordToUtf8(password: CharArray): ByteArray {
        val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (buffer.hasArray()) {
            val array = buffer.array()
            val offset = buffer.arrayOffset()
            java.util.Arrays.fill(array, offset, offset + array.size, 0)
        }
        return bytes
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

        /** 从文件读取头部（只读前缀，不加载整个备份）。 */
        fun readFromFile(file: File): BackupHeader? {
            if (file.length() < HEADER_CORE_SIZE) return null
            val probe = ByteArray(HEADER_CORE_SIZE + 255 + 255)
            val read = file.inputStream().use { input -> input.read(probe) }
            if (read <= 0) return null
            return readFrom(probe, 0)
        }

        /** 头部长度（含 salt 与 nonce）。 */
        fun headerLength(saltLen: Int, nonceLen: Int): Int = HEADER_CORE_SIZE + saltLen + nonceLen
    }
}

sealed class BackupCryptoResult {
    data class Success(val plaintext: ByteArray) : BackupCryptoResult()
    data class StreamSuccess(val bytesWritten: Long) : BackupCryptoResult()
    data class Failure(val reason: String, val tampered: Boolean = false) : BackupCryptoResult()
}

/**
 * 备份加密：AES-256-GCM + PBKDF2-HMAC-SHA256。
 *
 * - Salt / Nonce 每次都用 [SecureRandom] 重新生成，绝不复用。
 * - 文件头（含 salt / nonce / 迭代次数 / 版本）作为 GCM 的 AAD，因此头部被改动也会导致解密失败。
 * - 密码错误与密文被改动都会得到 `AEADBadTagException`，对外统一表现为"拒绝恢复"。
 * - 提供整块与流式两套 API；大备份一律走流式，避免 3 份 ByteArray 同时驻留内存。
 */
object BackupCrypto {

    const val MAX_BACKUP_BYTES = 512L * 1024 * 1024
    const val FILE_EXTENSION = ".mctbackup"

    /** 最小合法备份：头部 + 空 ZIP（22 字节）+ GCM tag（16 字节）。 */
    private const val MIN_VALID_BYTES = 32L

    fun encrypt(
        plaintext: ByteArray,
        password: CharArray,
        iterations: Int = BackupHeader.DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom()
    ): ByteArray {
        require(password.isNotEmpty()) { "password must not be empty" }
        require(iterations in BackupHeader.MIN_ITERATIONS..BackupHeader.MAX_ITERATIONS)
        val header = newHeader(iterations, random)
        val headerBytes = header.encode()
        val key = Pbkdf2HmacSha256.derive(password, header.salt, iterations, 32)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.nonce))
            cipher.updateAAD(headerBytes)
            headerBytes + cipher.doFinal(plaintext)
        } finally {
            key.fill(0)
        }
    }

    /**
     * 流式加密：把 [source] 加密写入 [target]（先写同目录临时文件再 rename）。
     * 返回写入字节数；失败时抛异常并清理临时文件。
     */
    fun encryptFile(
        source: File,
        target: File,
        password: CharArray,
        iterations: Int = BackupHeader.DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom()
    ): Long {
        require(password.isNotEmpty()) { "password must not be empty" }
        require(iterations in BackupHeader.MIN_ITERATIONS..BackupHeader.MAX_ITERATIONS)
        require(source.length() <= MAX_BACKUP_BYTES) { "数据过大，超过单次备份上限" }
        val parent = target.parentFile ?: throw IOException("目标目录不存在")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("无法创建目标目录")
        val header = newHeader(iterations, random)
        val headerBytes = header.encode()
        val tmp = File(parent, ".tmp-${UUID.randomUUID()}")
        val key = Pbkdf2HmacSha256.derive(password, header.salt, iterations, 32)
        try {
            FileOutputStream(tmp).use { fileOut ->
                fileOut.write(headerBytes)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.nonce))
                cipher.updateAAD(headerBytes)
                CipherOutputStream(fileOut, cipher).use { cipherOut ->
                    source.inputStream().use { input -> input.copyTo(cipherOut, 64 * 1024) }
                }
                // CipherOutputStream.close() 会一并关闭底层流，此时 sync 可能报 "sync failed"；
                // 落盘尽力而为，绝不因此判定写入失败。
                runCatching { fileOut.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("无法写入备份文件")
            }
            return target.length()
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        } finally {
            key.fill(0)
        }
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
        validateHeader(header)?.let { return it }
        val headerLength = BackupHeader.headerLength(header.salt.size, header.nonce.size)
        if (fileBytes.size <= headerLength + 16) {
            return BackupCryptoResult.Failure("备份数据不完整")
        }
        val headerBytes = fileBytes.copyOfRange(0, headerLength)
        val ciphertext = fileBytes.copyOfRange(headerLength, fileBytes.size)
        val key = Pbkdf2HmacSha256.derive(password, header.salt, header.iterations, 32)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.nonce))
            cipher.updateAAD(headerBytes)
            BackupCryptoResult.Success(cipher.doFinal(ciphertext))
        } catch (e: AEADBadTagException) {
            BackupCryptoResult.Failure(TAG_FAILURE_MESSAGE, tampered = true)
        } catch (e: GeneralSecurityException) {
            BackupCryptoResult.Failure("解密失败：${e.javaClass.simpleName}", tampered = true)
        } finally {
            key.fill(0)
        }
    }

    /**
     * 流式解密：认证通过才落盘（先写临时文件，读到 GCM tag 校验成功后再 rename）。
     * 密码错误/密文损坏时不会留下任何输出文件。
     */
    fun decryptFile(backup: File, target: File, password: CharArray): BackupCryptoResult {
        val length = backup.length()
        if (length > MAX_BACKUP_BYTES) return BackupCryptoResult.Failure("备份文件过大")
        if (length < MIN_VALID_BYTES) return BackupCryptoResult.Failure("不是有效的备份文件")
        val header = BackupHeader.readFromFile(backup)
            ?: return BackupCryptoResult.Failure("不是有效的备份文件（文件头无法识别）")
        validateHeader(header)?.let { return it }
        val headerLength = BackupHeader.headerLength(header.salt.size, header.nonce.size)
        val headerBytes = ByteArray(headerLength)
        backup.inputStream().use { input ->
            var read = 0
            while (read < headerLength) {
                val n = input.read(headerBytes, read, headerLength - read)
                if (n <= 0) return BackupCryptoResult.Failure("备份数据不完整")
                read += n
            }
        }
        val parent = target.parentFile ?: return BackupCryptoResult.Failure("目标目录不存在")
        if (!parent.exists() && !parent.mkdirs()) return BackupCryptoResult.Failure("无法创建目标目录")
        val tmp = File(parent, ".tmp-${UUID.randomUUID()}")
        val key = Pbkdf2HmacSha256.derive(password, header.salt, header.iterations, 32)
        var written = 0L
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.nonce))
            cipher.updateAAD(headerBytes)
            backup.inputStream().use { fileIn ->
                var skipped = 0L
                while (skipped < headerLength) {
                    val n = fileIn.skip(headerLength - skipped)
                    if (n <= 0) return BackupCryptoResult.Failure("备份数据不完整")
                    skipped += n
                }
                CipherInputStream(fileIn, cipher).use { cipherIn ->
                    FileOutputStream(tmp).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = cipherIn.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            written += n
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return BackupCryptoResult.Failure("无法写入解密结果")
            }
            BackupCryptoResult.StreamSuccess(written)
        } catch (e: IOException) {
            tmp.delete()
            if (e.isAuthFailure()) {
                BackupCryptoResult.Failure(TAG_FAILURE_MESSAGE, tampered = true)
            } else {
                BackupCryptoResult.Failure("解密失败：${e.message ?: e.javaClass.simpleName}")
            }
        } catch (e: GeneralSecurityException) {
            tmp.delete()
            BackupCryptoResult.Failure(TAG_FAILURE_MESSAGE, tampered = true)
        } finally {
            key.fill(0)
        }
    }

    private const val TAG_FAILURE_MESSAGE = "密码错误或备份文件已被修改"

    private fun IOException.isAuthFailure(): Boolean {
        var cause: Throwable? = this
        var depth = 0
        while (cause != null && depth < 6) {
            if (cause is AEADBadTagException) return true
            cause = cause.cause
            depth++
        }
        return false
    }

    private fun validateHeader(header: BackupHeader): BackupCryptoResult.Failure? {
        if (header.formatVersion != BackupHeader.FORMAT_VERSION) {
            return BackupCryptoResult.Failure("不支持的备份格式版本：${header.formatVersion}")
        }
        if (header.kdfId != BackupHeader.KDF_PBKDF2_SHA256 || header.cipherId != BackupHeader.CIPHER_AES_256_GCM) {
            return BackupCryptoResult.Failure("不支持的备份加密算法")
        }
        if (header.iterations !in BackupHeader.MIN_ITERATIONS..BackupHeader.MAX_ITERATIONS) {
            return BackupCryptoResult.Failure("备份参数异常")
        }
        return null
    }

    private fun newHeader(iterations: Int, random: SecureRandom): BackupHeader {
        val salt = ByteArray(BackupHeader.SALT_LEN).also { random.nextBytes(it) }
        val nonce = ByteArray(BackupHeader.NONCE_LEN).also { random.nextBytes(it) }
        return BackupHeader(
            formatVersion = BackupHeader.FORMAT_VERSION,
            flags = 0,
            kdfId = BackupHeader.KDF_PBKDF2_SHA256,
            cipherId = BackupHeader.CIPHER_AES_256_GCM,
            iterations = iterations,
            salt = salt,
            nonce = nonce
        )
    }
}
