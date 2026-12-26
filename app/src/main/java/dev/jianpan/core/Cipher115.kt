package dev.jianpan.core

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import net.jpountz.lz4.LZ4Factory

/** Independent JVM implementation of the wire format; keys below are protocol public material. */
class Cipher115(
    private val seed: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) },
    private val publicKey: RSAPublicKeySpec = RSAPublicKeySpec(modulus, exponent),
) {
    init {
        require(seed.size == 16)
    }

    fun encrypt(text: String): String {
        val payload = seed + xor(xor(text.toByteArray(), derived(seed, 4)).reversedArray(), longKey)
        val key = KeyFactory.getInstance("RSA").generatePublic(publicKey)
        val out = ByteArrayOutputStream()
        for (start in payload.indices step 117) {
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            out.write(cipher.doFinal(payload.copyOfRange(start, minOf(start + 117, payload.size))))
        }
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    fun decrypt(text: String): String {
        val data = Base64.getDecoder().decode(text)
        require(data.isNotEmpty() && data.size % 128 == 0 && data.size <= 1024 * 1024) {
            "115 下载响应封装无效"
        }
        val out = ByteArrayOutputStream()
        for (start in data.indices step 128) {
            val value =
                BigInteger(1, data.copyOfRange(start, start + 128))
                    .modPow(publicKey.publicExponent, publicKey.modulus)
                    .toByteArray()
            val full = ByteArray(128)
            val significant =
                if (value.size > 128) value.copyOfRange(value.size - 128, value.size) else value
            significant.copyInto(full, 128 - significant.size)
            require(full[0] == 0.toByte() && full[1].toInt() in 1..2) { "115 RSA 响应无效" }
            val separator =
                (2 until full.size).firstOrNull { full[it] == 0.toByte() } ?: error("115 RSA 填充无效")
            require(separator >= 10)
            out.write(full, separator + 1, full.size - separator - 1)
        }
        val plain = out.toByteArray()
        require(plain.size > 16)
        return String(
            xor(
                xor(plain.copyOfRange(16, plain.size), derived(plain.copyOfRange(0, 16), 12))
                    .reversedArray(),
                derived(seed, 4),
            ),
            Charsets.UTF_8,
        )
    }

    companion object {
        private val modulus =
            BigInteger(
                "8686980c0f5a24c4b9d43020cd2c22703ff3f450756529058b1cf88f09b8602136477198a6e2683149659bd122c33592fdb5ad47944ad1ea4d36c6b172aad6338c3bb6ac6227502d010993ac967d1aef00f0c8e038de2e4d3bc2ec368af2e9f10a6f1eda4f7262f136420c07c331b871bf139f74f3010e3c4fe57df3afb71683",
                16,
            )
        private val exponent = BigInteger.valueOf(65537)

        private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        private val table =
            hex(
                "f0e569aebfdcbf8a1a45e8be7da673b8de8fe7c445da86c49b648b146ab4f1aa3801359e26692c86006b4fa5363462a62a966818f24afdbd6b978f4d8f8913b76c8e93ed0e0d483ed72f88d8fefe7e8650954fd1eb832634db667b9c7e9d7a8132eab633de3aa95934663baaba816048b9d5819cf86c8477ff5478265fbee81e369f34805c452c9b76d51b8fccc3b8f5"
            )
        private val longKey = hex("7806ad4c33865d184c013f46")

        private fun derived(seed: ByteArray, length: Int) =
            ByteArray(length) { i ->
                (((seed[i].toInt() and 255) + (table[i * length].toInt() and 255)) xor
                        (table[(length - 1 - i) * length].toInt() and 255))
                    .toByte()
            }

        private fun xor(data: ByteArray, key: ByteArray) =
            ByteArray(data.size) { i ->
                val prefix = data.size % 4
                (data[i].toInt() xor key[if (i < prefix) i else (i - prefix) % key.size].toInt())
                    .toByte()
            }

        private val aesKey = hex("fb1a19d652f5aaf7bc651d0f69bf422f")
        private val aesIv = hex("69bf422f49960550a0ad44ec3446cb4c")
        private val publicPoint =
            hex("1d030e80a178dceececda377de128d8ed9ddcf55ae61ed46ea121a1cfc81")

        fun uploadToken(timestamp: Long): String {
            val b = ByteArrayOutputStream()
            b.write(publicPoint, 0, 15)
            b.write(byteArrayOf(0, 0x73, 0, 0, 0))
            b.write(
                ByteBuffer.allocate(4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(timestamp.toInt())
                    .array()
            )
            b.write(publicPoint, 15, publicPoint.size - 15)
            b.write(byteArrayOf(0, 1, 0, 0, 0))
            val crc =
                CRC32().apply {
                    update("^j>WD3Kr?J2gLFjD4W2y@".toByteArray())
                    update(b.toByteArray())
                }
            b.write(
                ByteBuffer.allocate(4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(crc.value.toInt())
                    .array()
            )
            return Base64.getEncoder().encodeToString(b.toByteArray())
        }

        fun uploadEncrypt(data: ByteArray): ByteArray {
            val n = (16 - data.size % 16) % 16
            val padded = data + ByteArray(n) { n.toByte() }
            return Cipher.getInstance("AES/CBC/NoPadding")
                .apply {
                    init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesIv))
                }
                .doFinal(padded)
        }

        fun uploadDecrypt(data: ByteArray): ByteArray {
            require(data.isNotEmpty()) { "115 上传初始化返回空响应" }
            require(data.size < 1024 * 1024) { "115 上传初始化响应过大" }
            // The binary body can also begin with '{'. Only accept a complete plaintext object.
            if (data.first().toInt() == '{'.code || data.first().toInt() in 0..32 || data.first() == 0xef.toByte()) {
                val text = data.decodeToString().removePrefix("\uFEFF").trim()
                if (text.startsWith('{') && text.endsWith('}')) return text.toByteArray()
            }
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesIv))
            // initupload.php can append a partial block (observed 12 bytes) outside the ciphertext.
            // The decoded LZ4 length below still has to fit entirely inside the complete blocks.
            val encryptedLength = data.size - data.size % cipher.blockSize
            require(encryptedLength > 0) { "115 上传初始化响应过短（${data.size} 字节）" }
            val plain = cipher.doFinal(data, 0, encryptedLength)
            val out = ByteArrayOutputStream()
            var offset = 0
            while (offset < plain.size) {
                // A response can end directly after the final LZ4 block, followed by CBC padding.
                // Only recognize padding at a frame boundary, never trim compressed bytes.
                val remaining = plain.size - offset
                if (offset > 0 && remaining <= 16 &&
                    (offset until plain.size).all { plain[it].toInt() == remaining }) break
                require(remaining >= 2) { "115 压缩响应不完整" }
                val n =
                    (plain[offset].toInt() and 255) or ((plain[offset + 1].toInt() and 255) shl 8)
                if (n == 0) break
                require(offset + 2 + n <= plain.size) { "115 压缩响应不完整" }
                out.write(
                    LZ4Factory.fastestJavaInstance()
                        .safeDecompressor()
                        .decompress(plain, offset + 2, n, 8192)
                )
                offset += n + 2
            }
            require(out.size() > 0) { "115 上传响应为空" }
            return out.toByteArray()
        }

        fun digest(algorithm: String, data: ByteArray) =
            MessageDigest.getInstance(algorithm).digest(data).joinToString("") { "%02x".format(it) }
    }
}
