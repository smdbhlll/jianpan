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

    private var loaded by mutableStateOf<MagnetPage?>(null)
    val results get() = loaded?.items.orEmpty()
    val page get() = loaded?.page ?: 0
    val next get() = loaded?.hasNext == true
    val notice get() = loaded?.notice.orEmpty()

    var busy by mutableStateOf(false)
        private set

    var error by mutableStateOf("")
        private set

    private var job: Job? = null
    private var generation = 0
    private var cachedTerm = ""
    private val cachedSites = mutableMapOf<MagnetSource, MagnetPage>()

    fun cancel() {
        job?.cancel()
        generation++
        busy = false
    }

    fun changeSource(value: MagnetSource) {
        if (source == value) return
        cancel()
        source = value
        loaded = null
        submitted = ""
        error = ""
        if (cachedTerm.isBlank() || query.trim() != cachedTerm) return
        val cached = cachedSites[value]
        if (cached == null) submit(reset = true)
        else {
            submitted = cachedTerm
            loaded = cached
        }
    }

    fun submit(reset: Boolean) {
        val term = if (reset) query.trim() else submitted
        if (term.isBlank()) return
        cancel()
        val version = generation
        val chosen = source
        val targetPage = if (reset) 1 else page + 1
        if (reset) {
            if (cachedTerm != term) {
                cachedSites.clear()
                cachedTerm = term
            }
            loaded = null
            submitted = term
        }
        busy = true
        error = ""
        job = scope.launch {
            try {
                val response = repository.search(chosen, term, targetPage)
                if (version == generation) {
                    val combined = (results + response.items).distinctBy { it.hash }
                    val snapshot = response.copy(
                        items = combined.take(100),
                        hasNext = response.hasNext && combined.size < 100,
                        notice = response.notice.ifBlank {
                            if (combined.size >= 100) "已显示最多 100 条，请缩小关键词" else ""
                        },
                    )
                    loaded = snapshot
                    if (snapshot.items.isNotEmpty()) cachedSites[chosen] = snapshot
                    else cachedSites.remove(chosen)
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
