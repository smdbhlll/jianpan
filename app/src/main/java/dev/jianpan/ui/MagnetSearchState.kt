package dev.jianpan.ui

import androidx.compose.runtime.*
import dev.jianpan.core.*
import kotlinx.coroutines.*

/** Kept by CloudModel so changing bottom tabs preserves the current search. */
class MagnetSearchState(
    private val repository: MagnetSearchRepository,
    private val scope: CoroutineScope,
) {
    var source by mutableStateOf(MagnetSource.BTSOW)
        private set

    var query by mutableStateOf("")
    var sortMode by mutableStateOf(MagnetSortMode.RELEVANCE)
    var dateRange by mutableStateOf(MagnetDateRange.ALL)
    var sizeRange by mutableStateOf(MagnetSizeRange.ALL)
    val visibleResults: List<MagnetResult>
        get() = filterMagnetResults(results, sortMode, dateRange, sizeRange)

    val filtersActive: Boolean
        get() =
            sortMode != MagnetSortMode.RELEVANCE ||
                dateRange != MagnetDateRange.ALL ||
                sizeRange != MagnetSizeRange.ALL

    fun resetFilters() {
        sortMode = MagnetSortMode.RELEVANCE
        dateRange = MagnetDateRange.ALL
        sizeRange = MagnetSizeRange.ALL
    }

    var submitted by mutableStateOf("")
        private set

    var results by mutableStateOf<List<MagnetResult>>(emptyList())
        private set

    var page by mutableIntStateOf(0)
        private set

    var next by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set

    var error by mutableStateOf("")
        private set

    var notice by mutableStateOf("")
        private set

    private var job: Job? = null
    private var generation = 0

    fun cancel() {
        job?.cancel()
        generation++
        busy = false
    }

    fun changeSource(value: MagnetSource) {
        if (source == value) return
        cancel()
        source = value
        results = emptyList()
        submitted = ""
        page = 0
        next = false
        error = ""
        notice = ""
    }

    fun submit(reset: Boolean) {
        val term = if (reset) query.trim() else submitted
        if (term.isBlank()) return
        cancel()
        val version = generation
        val chosen = source
        val targetPage = if (reset) 1 else page + 1
        if (reset) {
            results = emptyList()
            page = 0
            next = false
            submitted = term
        }
        busy = true
        error = ""
        notice = ""
        job = scope.launch {
            try {
                val response = repository.search(chosen, term, targetPage)
                if (version == generation) {
                    val combined = (results + response.items).distinctBy { it.hash }
                    results = combined.take(100)
                    page = response.page
                    next = response.hasNext && combined.size < 100
                    notice =
                        response.notice.ifBlank {
                            if (combined.size >= 100) "已显示最多 100 条，请缩小关键词" else ""
                        }
                }
            } catch (e: TimeoutCancellationException) {
                if (version == generation) error = "搜索超时，可重试或切换来源"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (version == generation) error = requestError(e, "搜索失败，请切换来源重试")
            } finally {
                if (version == generation) busy = false
            }
        }
    }
}
