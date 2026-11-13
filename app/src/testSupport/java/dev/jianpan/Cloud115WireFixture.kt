package dev.jianpan

import dev.jianpan.core.Cipher115
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import org.json.JSONObject

/** A simulated server with its own RSA pair; it independently unwraps the real request bytes. */
class Cloud115WireFixture {
    private val pair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
    private val publicKey = pair.public as RSAPublicKey

    fun clientCipher() =
        Cipher115(ByteArray(16), RSAPublicKeySpec(publicKey.modulus, publicKey.publicExponent))

    fun decodeRequest(form: String): JSONObject {
        require(form.startsWith("data=") && !form.contains('&')) {
            "SSP requires a single data form field"
        }
        val encrypted =
            Base64.getDecoder().decode(URLDecoder.decode(form.substringAfter('='), "UTF-8"))
        require(encrypted.isNotEmpty() && encrypted.size % 128 == 0)
        val chunks = ByteArrayOutputStream()
        for (i in encrypted.indices step 128) {
            val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            rsa.init(Cipher.DECRYPT_MODE, pair.private)
            chunks.write(rsa.doFinal(encrypted.copyOfRange(i, i + 128)))
        }
        val raw = chunks.toByteArray()
        require(raw.take(16).all { it == 0.toByte() })
        // Constants are independently specified by the 115 protocol reference.
        val reversed =
            xor(raw.copyOfRange(16, raw.size), hex("7806ad4c33865d184c013f46")).reversedArray()
        return JSONObject(String(xor(reversed, hex("8da5a58d")), Charsets.UTF_8))
    }

    fun encryptedResponse(data: JSONObject): JSONObject {
        val transformed = xor(data.toString().toByteArray(), hex("8da5a58d")).reversedArray()
        val framed = ByteArray(16) + xor(transformed, hex("ac822114c15858c1142182ac"))
        return JSONObject().put("state", true).put("data", encodeResponse(framed))
    }

    private fun encodeResponse(raw: ByteArray): String {
        val encoded = ByteArrayOutputStream()
        for (i in raw.indices step 117) {
            val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            rsa.init(Cipher.ENCRYPT_MODE, pair.private)
            encoded.write(rsa.doFinal(raw.copyOfRange(i, minOf(i + 117, raw.size))))
        }
        return Base64.getEncoder().encodeToString(encoded.toByteArray())
    }

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun xor(data: ByteArray, key: ByteArray): ByteArray {
        val prefix = data.size % 4
        return ByteArray(data.size) { i ->
            (data[i].toInt() xor key[if (i < prefix) i else (i - prefix) % key.size].toInt())
                .toByte()
        }
    }
}
