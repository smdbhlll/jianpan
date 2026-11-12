package dev.jianpan.core

import java.security.MessageDigest
import java.util.Locale

/** Signs requests using only the current user's own authenticated session. */
object PcsSignature {
    private fun digest(type: String, text: String) =
        MessageDigest.getInstance(type).digest(text.toByteArray()).joinToString("") {
            "%02x".format(Locale.ROOT, it)
        }

    fun parameters(
        bduss: String,
        uid: String,
        time: Long,
        device: String = digest("MD5", bduss).uppercase(Locale.ROOT) + "|0",
    ): Map<String, String> {
        val signature =
            digest(
                "SHA-1",
                digest("SHA-1", bduss) + uid + "ebrcUYiuxaZv2XGu7KIYKxUrqfnOfpDF" + time + device,
            )
        return mapOf("time" to "$time", "devuid" to device, "cuid" to device, "rand" to signature)
    }
}
