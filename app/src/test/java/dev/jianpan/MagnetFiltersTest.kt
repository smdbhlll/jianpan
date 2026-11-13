package dev.jianpan

import dev.jianpan.core.*
import dev.jianpan.ui.MagnetSearchState
import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class MagnetFiltersTest {
    private val now = 1800000000L

    private fun result(name: String, size: Long? = null, age: Long? = null) =
        MagnetResult(
            name,
            "magnet:?xt=urn:btih:" + name.first().code.toString(16).padStart(40, '0'),
            sizeBytes = size,
            dateEpochSeconds = age?.let { now - it * 86400 },
        )

    private fun filter(
        items: List<MagnetResult>,
        size: MagnetSizeRange = MagnetSizeRange.ALL,
        date: MagnetDateRange = MagnetDateRange.ALL,
        sort: MagnetSortMode = MagnetSortMode.RELEVANCE,
    ) = filterMagnetResults(items, sort, date, size, now).map { it.title }

    @Test
    fun sizeBoundariesAreExclusiveAtUpperEndAndUnknownDoesNotMatch() {
        val gb = 1L shl 30
        val items =
            listOf(
                result("a", gb - 1),
                result("b", gb),
                result("c", 5 * gb),
                result("d", 20 * gb),
                result("u"),
            )
        assertEquals(listOf("a"), filter(items, size = MagnetSizeRange.UNDER_1_GB))
        assertEquals(listOf("b"), filter(items, size = MagnetSizeRange.GB_1_TO_5))
        assertEquals(listOf("c"), filter(items, size = MagnetSizeRange.GB_5_TO_20))
        assertEquals(listOf("d"), filter(items, size = MagnetSizeRange.OVER_20_GB))
        assertEquals(5, filter(items).size)
    }

    @Test
    fun datesAndSizesCombineWithoutDiscardingOriginalResults() {
        val items =
            listOf(
                result("a", 2L shl 30, 7),
                result("b", 2L shl 30, 8),
                result("c", 25L shl 30, 1),
                result("u"),
            )
        assertEquals(
            listOf("a"),
            filter(items, MagnetSizeRange.GB_1_TO_5, MagnetDateRange.LAST_7_DAYS),
        )
        assertEquals(listOf("a", "b", "c"), filter(items, date = MagnetDateRange.LAST_30_DAYS))
        assertEquals(4, items.size)
    }

    @Test
    fun sortingKeepsUnknownValuesLastInBothDirectionsAndRelevanceStable() {
        val items = listOf(result("u"), result("b", 2, 30), result("a", 1, 1), result("c", 3, 100))
        assertEquals(
            listOf("a", "b", "c", "u"),
            filter(items, sort = MagnetSortMode.SIZE_ASCENDING),
        )
        assertEquals(
            listOf("c", "b", "a", "u"),
            filter(items, sort = MagnetSortMode.SIZE_DESCENDING),
        )
        assertEquals(listOf("a", "b", "c", "u"), filter(items, sort = MagnetSortMode.NEWEST))
        assertEquals(listOf("u", "b", "a", "c"), filter(items))
    }

    @Test
    fun sizeAndDateParsersHandleSourcesWithoutAcceptingMalformedValues() {
        assertEquals(1610612736L, parseMagnetSize("1.5 GiB"))
        assertEquals(2L shl 30, parseMagnetSize("2 GB"))
        assertEquals(1024L, parseMagnetSize("1,024 B"))
        assertNull(parseMagnetSize("未知"))
        assertNull(parseMagnetSize("-1 GB"))
        assertNull(parseMagnetSize("999999999 EB"))
        assertEquals(1700000000L, parseMagnetDate("2023-11-14 22:13:20"))
        assertEquals(parseMagnetDate("2023-11-14"), parseMagnetDate("2023/11/14 00:00"))
        assertNull(parseMagnetDate("2023-02-30"))
        assertNull(parseMagnetDate("2023-02-30 00:00"))
    }

    @Test
    fun btsowPreservesExactBytesBeforeDisplayRoundingAndNyaaUsesTimestamp() {
        val raw =
            """{"code":200,"data":[{"name":"Ubuntu","hash":"${"a".repeat(40)}","size":1073741823,"lastUpdateTime":1700000000}]}"""
        val item = MagnetParsers.btsow(raw, 1).items.single()
        assertEquals(1073741823L, item.sizeBytes)
        assertEquals(1700000000L, item.dateEpochSeconds)
        assertEquals(listOf("Ubuntu"), filter(listOf(item), size = MagnetSizeRange.UNDER_1_GB))
    }

    @Test
    fun filteringDoesNotRefetchAndNewPagesUseTheCurrentFilters() = runBlocking {
        MockWebServer().use { server ->
            fun row(index: Int, size: Long) =
                """{"name":"Ubuntu $index","hash":"${index.toString(16).padStart(40, '0')}","size":$size,"lastUpdateTime":1700000000}"""
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"code":200,"data":[${(1..30).joinToString(",") { row(it, 1024) }}]}"""
                    )
            )
            server.enqueue(
                MockResponse().setBody("""{"code":200,"data":[${row(31, 25L shl 30)}]}""")
            )
            val state =
                MagnetSearchState(
                    MagnetSearchRepository(
                        mapOf(MagnetSource.BTSOW to listOf(server.url("/").toString()))
                    ),
                    this,
                )
            suspend fun awaitSearch() = withTimeout(5000) { while (state.busy) delay(10) }
            state.query = "Ubuntu"
            state.submit(true)
            awaitSearch()
            assertTrue(state.next)
            state.sizeRange = MagnetSizeRange.OVER_20_GB
            assertTrue(state.visibleResults.isEmpty())
            assertEquals(1, server.requestCount)
            state.submit(false)
            awaitSearch()
            assertEquals(listOf("Ubuntu 31"), state.visibleResults.map { it.title })
            assertEquals(31, state.results.size)
            state.resetFilters()
            assertEquals(31, state.visibleResults.size)
            assertEquals(2, server.requestCount)
        }
    }
}
