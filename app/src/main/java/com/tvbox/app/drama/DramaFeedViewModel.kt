package com.tvbox.app.drama

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 竖向流里的一页：某部剧的第 ep 集。 */
data class FeedItem(val drama: Drama, val ep: Int) {
    val key: String get() = "${drama.id}:$ep"
    val title: String get() = "《${drama.title}》第 ${ep} 集"
}

class DramaFeedViewModel : ViewModel() {

    private val api = HuangguoApi()

    var items by mutableStateOf<List<FeedItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var sort by mutableStateOf(SORT_HOT)
        private set

    private var page = 0
    private var endReached = false
    private var started = false

    /** 已经铺进流的剧，随机取新剧时排除掉，避免反复推同几部。 */
    private val seenDramaIds = mutableSetOf<Int>()
    private var emptyRounds = 0

    /** 从找剧页点进来时只播这一部；0 表示全站流。 */
    private var singleDramaId = 0

    /** 播放地址现取现播，用锁串行化，避免同一集被并发请求多份。 */
    private val resolveLock = Mutex()
    private val streamCache = mutableMapOf<String, Pair<String, Long>>()

    fun start(sortKey: String = sort) {
        if (started && sortKey == sort) return
        started = true
        sort = sortKey
        page = 0
        endReached = false
        emptyRounds = 0
        seenDramaIds.clear()
        items = emptyList()
        error = null
        loadMore()
    }

    /** 只播一部剧：拉详情，按集数铺满竖向流；大结局后继续接随机推荐。 */
    fun openDrama(id: Int) {
        if (id <= 0) return
        singleDramaId = id
        started = true
        page = 0
        endReached = false
        emptyRounds = 0
        seenDramaIds.clear()
        seenDramaIds += id
        items = emptyList()
        error = null
        loading = true
        viewModelScope.launch {
            val drama = runCatching { api.detail(id) }.getOrNull()
            if (drama == null) {
                loading = false
                error = "这部剧没打开，点一下重试"
                return@launch
            }
            items = (1..drama.episodeTotal).map { ep -> FeedItem(drama, ep) }
            loading = false
        }
    }

    fun switchSort(sortKey: String) {
        if (sortKey == sort) return
        start(sortKey)
    }

    fun loadMore() {
        if (loading || endReached) return
        loading = true
        error = null
        viewModelScope.launch {
            // 随机推荐：不再按排行榜第 1 页、第 2 页的顺序铺，改成随机挑剧、打乱后接在后面。
            var batch = runCatching { api.randomFeed(BATCH_DRAMAS, seenDramaIds.toSet()) }.getOrNull().orEmpty()
            if (batch.isEmpty() && seenDramaIds.isNotEmpty()) {
                // 看得足够多、候选都被排除时，重置已看集合再随机一轮，别让流走不下去。
                seenDramaIds.clear()
                batch = runCatching { api.randomFeed(BATCH_DRAMAS, emptySet()) }.getOrNull().orEmpty()
            }
            if (batch.isEmpty()) {
                emptyRounds++
                if (emptyRounds >= 2) {
                    endReached = true
                    if (items.isEmpty()) error = "加载失败，点一下重试"
                }
            } else {
                emptyRounds = 0
                page++
                seenDramaIds += batch.map { it.id }
                items = items + batch.flatMap { drama ->
                    (1..drama.episodeTotal).map { ep -> FeedItem(drama, ep) }
                }
            }
            loading = false
        }
    }

    fun retry() {
        if (singleDramaId > 0) {
            openDrama(singleDramaId)
            return
        }
        if (items.isEmpty()) {
            started = false
            start(sort)
        } else {
            endReached = false
            loadMore()
        }
    }

    /** 取一集的播放地址；命中缓存直接返回，地址有效期按 20 分钟算。 */
    suspend fun streamFor(dramaId: Int, ep: Int): String? = resolveLock.withLock {
        val key = "$dramaId:$ep"
        val cached = streamCache[key]
        if (cached != null && System.currentTimeMillis() - cached.second < STREAM_TTL_MS) {
            return cached.first
        }
        val url = api.streamUrl(dramaId, ep)
        if (url != null) {
            streamCache[key] = url to System.currentTimeMillis()
        }
        url
    }

    companion object {
        const val SORT_HOT = "hot"
        const val SORT_NEW = "new"
        const val SORT_COLLECT = "collect"
        private const val PAGE_SIZE = 20

        /** 每次随机追加的剧数，一屏一集，太多会一次铺很长。 */
        private const val BATCH_DRAMAS = 4
        private const val STREAM_TTL_MS = 20 * 60 * 1000L
    }
}
