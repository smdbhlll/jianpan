package dev.jianpan.ui

import androidx.compose.runtime.*
import dev.jianpan.core.*
import kotlinx.coroutines.*

enum class ResourceTab(val label: String) {
    SHARES("网盘分享"), MAGNET("磁力")
}

data class FeedResults(
    val items: List<ResourceHit> = emptyList(),
    val page: Int = 0,
    val more: Boolean = false,
    val busy: Boolean = false,
    val error: String = "",
    val retryPage: Int = 1,
    val partial: Boolean = false,
) {
    val nextPage get() = page + 1
    val showLoadMore get() = more && (error.isEmpty() || retryPage != nextPage)
}

class ResourceSearchState(
    private val repository: ResourceSearchRepository,
    private val scope: CoroutineScope,
    initialTab: ResourceTab,
) {
    var tab by mutableStateOf(initialTab)
    var submitted by mutableStateOf("")
        private set
    private val feeds = mutableStateMapOf<ResourceFeed, FeedResults>()
    private val jobs = mutableMapOf<ResourceFeed, Job>()
    private var generation = 0
    fun status(feed: ResourceFeed) = feeds[feed] ?: FeedResults()
    val hits get() = mergeShareResults(ResourceFeed.entries.flatMap { status(it).items })

    fun submit(keyword: String) {
        val term = keyword.trim()
        if (term.isBlank()) return
        generation++
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        feeds.clear()
        submitted = term
        ResourceFeed.entries.forEach { load(it, 1) }
    }

    fun retry(feed: ResourceFeed) {
        val current = status(feed)
        if (current.busy || current.error.isEmpty()) return
        load(feed, current.retryPage)
    }

    fun loadMore(feed: ResourceFeed) {
        val current = status(feed)
        if (current.busy || !current.showLoadMore) return
        load(feed, current.nextPage)
    }

    fun load(feed: ResourceFeed, page: Int) {
        if (status(feed).busy || submitted.isBlank()) return
        val term = submitted
        val version = generation
        feeds[feed] = status(feed).copy(busy = true, error = "", retryPage = page, partial = false)
        jobs[feed] = scope.launch {
            try {
                val batch = withTimeout(45_000) { repository.search(feed, term, page) }
                if (version != generation) return@launch
                val current = status(feed)
                val items = (current.items + batch.items).distinctBy { it.link }
                feeds[feed] = FeedResults(
                    items = items,
                    page = maxOf(current.page, page),
                    more = if (page >= current.page) batch.next else current.more,
                    busy = false,
                    error = if (batch.incomplete) "部分详情暂未读到" else "",
                    retryPage = page,
                    partial = batch.incomplete,
                )
            } catch (_: TimeoutCancellationException) {
                if (version == generation)
                    feeds[feed] = status(feed).copy(busy = false, error = "搜索超时", partial = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (version == generation)
                    feeds[feed] =
                        status(feed).copy(
                            busy = false,
                            error = requestError(failure, "来源暂不可用"),
                            partial = false,
                        )
            }
        }
    }
}

internal fun mergeShareResults(items: List<ResourceHit>): List<ResourceHit> {
    val byDrive = items.groupBy { it.link.url }.values
        .map { copies -> copies.firstOrNull { it.link.password.isNotBlank() } ?: copies.first() }
        .groupBy { it.link.provider }.values
    return buildList {
        repeat(byDrive.maxOfOrNull { it.size } ?: 0) { index ->
            byDrive.forEach { results -> results.getOrNull(index)?.let { add(it) } }
        }
    }
}
