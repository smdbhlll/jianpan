package dev.jianpan.core

import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

/** Okio may report thread cancellation as IOException instead of InterruptedException. */
suspend fun <T> cloudIo(block: () -> T): T =
    try {
        runInterruptible(Dispatchers.IO, block)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        throw e
    }

fun requestError(error: Throwable, fallback: String): String {
    val causes = generateSequence(error) { it.cause }.take(12).toList()
    return when {
        causes.any { it is SocketTimeoutException || it.message.equals("timeout", true) } ->
            "连接超时，请检查网络后重试"
        causes.any {
            it is InterruptedException ||
                it is InterruptedIOException ||
                it.message?.lowercase() in
                    setOf("interrupted", "canceled", "cancelled", "socket closed")
        } -> "连接已中断，请刷新确认后重试"
        causes.any { it is UnknownHostException } -> "无法连接网盘，请检查网络后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: fallback
    }
}
