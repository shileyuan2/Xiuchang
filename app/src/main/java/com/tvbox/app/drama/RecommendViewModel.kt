package com.tvbox.app.drama

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 推荐流的数据源：一页一部剧。
 *
 * 和剧集模式的区别只在「一页是什么」——这里一页是一部剧的某个片段，
 * 上下滑换剧；点底部的「观看完整剧集」才进剧集模式一屏一集。
 */
class RecommendViewModel : ViewModel() {

    private val api = HuangguoApi()

    var dramas by mutableStateOf<List<Drama>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var endReached by mutableStateOf(false)
        private set

    /** 点赞、收藏都只存在内存里，重启就清空，不假装有服务端。 */
    val liked = mutableStateMapOf<Int, Boolean>()
    val collected = mutableStateMapOf<Int, Boolean>()

    private var page = 0
    private var started = false
    private var startDramaId = 0
    private var singleDrama: Drama? = null

    private val resolveLock = Mutex()
    private val streamCache = mutableMapOf<String, Pair<String, Long>>()

    fun start(startId: Int = 0) {
        if (started && startId == startDramaId) return
        started = true
        startDramaId = startId
        page = 0
        endReached = false
        dramas = emptyList()
        error = null
        singleDrama = null
        if (startId > 0) loadSingle(startId) else loadMore(force = true)
    }

    private fun loadSingle(id: Int) {
        loading = true
        viewModelScope.launch {
            val drama = runCatching { api.detail(id) }.getOrNull()
            if (drama == null) {
                error = "这部剧没打开，点一下重试"
                loading = false
                return@launch
            }
            singleDrama = drama
            dramas = listOf(drama)
            page = 0
            endReached = false
            loading = false
            // 这部剧只用来打头，后面照常接推荐，上滑还能继续换剧。
            loadMore(force = true)
        }
    }

    fun loadMore(force: Boolean = false) {
        if (loading) return
        if (!force && endReached) return
        loading = true
        error = null
        viewModelScope.launch {
            // 随机推荐：原来按热门排行榜第 1 页、第 2 页往下铺，上滑永远是排行榜第 N 部。
            var list = runCatching { api.randomFeed(PAGE_SIZE, dramas.map { it.id }.toSet()) }
                .getOrNull().orEmpty()
            if (list.isEmpty() && dramas.isNotEmpty()) {
                list = runCatching { api.randomFeed(PAGE_SIZE, emptySet()) }.getOrNull().orEmpty()
            }
            if (list.isEmpty()) {
                endReached = true
                if (dramas.isEmpty()) error = "加载失败，点一下重试"
            } else {
                page++
                dramas = (dramas + list).distinctBy { it.id }
            }
            loading = false
        }
    }

    fun retry() {
        if (startDramaId > 0) {
            started = false
            start(startDramaId)
        } else {
            endReached = false
            loadMore(force = true)
        }
    }

    fun toggleLike(id: Int) {
        liked[id] = !(liked[id] ?: false)
    }

    fun toggleCollect(id: Int) {
        collected[id] = !(collected[id] ?: false)
    }

    suspend fun streamFor(dramaId: Int, ep: Int): String? = resolveLock.withLock {
        val key = "$dramaId:$ep"
        val cached = streamCache[key]
        if (cached != null && System.currentTimeMillis() - cached.second < STREAM_TTL_MS) {
            return cached.first
        }
        val url = runCatching { api.streamUrl(dramaId, ep) }.getOrNull()
        if (url != null) streamCache[key] = url to System.currentTimeMillis()
        url
    }

    private companion object {
        const val PAGE_SIZE = 10
        const val STREAM_TTL_MS = 20 * 60 * 1000L
    }
}