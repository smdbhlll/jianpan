package dev.jianpan

import dev.jianpan.core.MagnetSearchRepository
import dev.jianpan.core.MagnetSource
import dev.jianpan.ui.MagnetSearchState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MagnetSearchStateTest {
    private fun results(title: String, pageHasMore: Boolean = false): MockResponse {
        val row = JSONObject().put("hash", "a".repeat(40)).put("name", title)
        return MockResponse().setBody(
            JSONObject().put("code", 200)
                .put("data", JSONArray(List(if (pageHasMore) 30 else 1) { row }))
                .toString()
        )
    }

    @Test
    fun switchingSitesRestoresResultsAndPaginationUntilTheKeywordChanges() = runBlocking {
        MockWebServer().use { server ->
            val url = server.url("/").toString()
            val state = MagnetSearchState(
                MagnetSearchRepository(MagnetSource.entries.associateWith { listOf(url) }),
                this,
            )
            suspend fun finished() = withTimeout(5000) { while (state.busy) delay(10) }
            server.enqueue(results("Ubuntu 第 1 页", pageHasMore = true))
            state.query = "Ubuntu"
            state.submit(reset = true)
            finished()
            assertEquals("Ubuntu 第 1 页", state.results.single().title)
            assertTrue(state.next)

            server.enqueue(MockResponse().setBody("<table class=torrent-list><tbody></tbody></table>"))
            state.changeSource(MagnetSource.NYAA)
            finished()
            assertTrue(state.results.isEmpty())
            assertEquals(2, server.requestCount)

            state.changeSource(MagnetSource.BTSOW)
            assertFalse(state.busy)
            assertEquals("Ubuntu 第 1 页", state.results.single().title)
            assertEquals(1, state.page)
            assertTrue(state.next)
            assertEquals(2, server.requestCount)

            server.enqueue(results("重复结果"))
            state.submit(reset = false)
            finished()
            assertEquals(2, state.page)
            assertEquals("Ubuntu 第 1 页", state.results.single().title)
            assertFalse(state.next)
            server.enqueue(MockResponse().setBody("<table class=torrent-list><tbody></tbody></table>"))
            state.changeSource(MagnetSource.NYAA)
            finished()
            assertEquals(4, server.requestCount) // Empty sites are retried, unlike successful results.
            state.changeSource(MagnetSource.BTSOW)
            assertEquals(2, state.page)
            assertFalse(state.next)

            state.query = "Debian"
            state.changeSource(MagnetSource.NYAA)
            assertTrue(state.results.isEmpty())
            assertFalse(state.busy)
            assertEquals(4, server.requestCount)
            server.enqueue(MockResponse().setBody("<table class=torrent-list><tbody></tbody></table>"))
            state.submit(reset = true)
            finished()
            server.enqueue(results("Debian 第 1 页"))
            state.changeSource(MagnetSource.BTSOW)
            finished()
            assertEquals("Debian 第 1 页", state.results.single().title)
            assertEquals(6, server.requestCount)
        }
    }
}
