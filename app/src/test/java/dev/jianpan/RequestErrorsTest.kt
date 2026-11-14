package dev.jianpan

import dev.jianpan.core.*
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class RequestErrorsTest {
    @Test
    fun canceledBlockingReadDoesNotEscapeAsAnOrdinaryInterruptedError() = runBlocking {
        val started = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        val child =
            launch(Dispatchers.Default) {
                try {
                    cloudIo {
                        started.countDown()
                        try {
                            Thread.sleep(20_000)
                        } catch (_: InterruptedException) {
                            throw InterruptedIOException("interrupted")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure.set(e)
                }
            }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        child.cancelAndJoin()
        assertTrue(child.isCancelled)
        assertNull(failure.get())
    }

    @Test
    fun actualTimeoutAndInterruptedConnectionsRemainVisibleAndUnderstandable() {
        assertEquals("连接超时，请检查网络后重试", requestError(SocketTimeoutException("timeout"), "失败"))
        assertEquals("连接已中断，请刷新确认后重试", requestError(InterruptedIOException("interrupted"), "失败"))
        assertEquals(
            "连接已中断，请刷新确认后重试",
            requestError(IOException("wrapper", InterruptedIOException("interrupted")), "失败"),
        )
        assertEquals("115：权限不足", requestError(IOException("115：权限不足"), "失败"))
    }
}
