package com.tvbox.app.drama

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** 筛选条件：题材多选、完结状态、排序。 */
data class DramaFilter(
    val tags: Set<String> = emptySet(),
    val status: DramaStatusFilter = DramaStatusFilter.ALL,
    val sort: String = DramaFeedViewModel.SORT_HOT,
) {
    val active: Boolean get() = tags.isNotEmpty() || status != DramaStatusFilter.ALL
}

enum class DramaStatusFilter(val label: String) {
    ALL("全部"),
    FINISHED("已完结"),
    ONGOING("连载中"),
}

/** 标签接口给的一组题材，直接铺成筛选项。 */
data class TagGroup(val code: String, val name: String, val tags: List<String>)

/**
 * 找剧页的数据源。
 *
 * 黄果接口只给了 `sort`（hot / new / collect）这一个服务端筛选，题材和完结状态都没有对应参数，
 * 所以这里是「多取几页在本地筛」：把拉回来的列表堆进 [pool]，再按条件过滤出 [items]。
 * 条件命中率低时自动往后多取几页，避免第一屏筛空。
 */
class DiscoveryViewModel : ViewModel() {

    private val api = HuangguoApi()

    var pool by mutableStateOf<List<Drama>>(emptyList())
        private set
    var items by mutableStateOf<List<Drama>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var endReached by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var filter by mutableStateOf(DramaFilter())
        private set
    var tagGroups by mutableStateOf<List<TagGroup>>(emptyList())
        private set

    var ranking by mutableStateOf<List<Drama>>(emptyList())
        private set
    var rankingLoading by mutableStateOf(false)
        private set

    var searchQuery by mutableStateOf("")
        private set
    var searchResults by mutableStateOf<List<Drama>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set

    private var page = 0
    private var started = false
    private var searchJob: kotlinx.coroutines.Job? = null

    fun start() {
        if (started) return
        started = true
        loadTags()
        refresh()
    }

    private fun loadTags() {
        if (tagGroups.isNotEmpty()) return
        viewModelScope.launch {
            val groups = runCatching { api.tagGroups() }.getOrNull().orEmpty()
            // 伦理类标签不适合摆在首页筛选里，直接不展示。
            tagGroups = groups.filter { it.code != "djll" }
        }
    }

    fun refresh() {
        page = 0
        pool = emptyList()
        items = emptyList()
        endReached = false
        error = null
        loadMore(force = true)
    }

    /** 取一页；如果筛完不够一屏，继续往后取，最多再补 4 页。 */
    fun loadMore(force: Boolean = false) {
        if (loading) return
        if (!force && endReached) return
        loading = true
        error = null
        viewModelScope.launch {
            var extra = 0
            while (!endReached && (items.size < MIN_ITEMS || extra == 0)) {
                val next = page + 1
                val list = runCatching { api.feed(next, PAGE_SIZE, filter.sort) }.getOrNull()
                if (list.isNullOrEmpty()) {
                    endReached = true
                    break
                }
                page = next
                pool = (pool + list).distinctBy { it.id }
                reapply()
                extra++
                if (extra > MAX_EXTRA_PAGES) break
                if (list.size < PAGE_SIZE) endReached = true
                if (items.size >= MIN_ITEMS) break
            }
            if (items.isEmpty() && pool.isEmpty()) error = "加载失败，点一下重试"
            loading = false
        }
    }

    /**
     * 「新剧」入口。源站每天在更，这里不认缓存：无条件丢掉旧数据重新拉第一页。
     */
    fun loadNew() {
        filter = filter.copy(sort = DramaFeedViewModel.SORT_NEW)
        refresh()
    }

    fun applyFilter(next: DramaFilter) {
        val sortChanged = next.sort != filter.sort
        filter = next
        if (sortChanged) {
            refresh()
            return
        }
        reapply()
        // 现有缓存里不够就用同一条件再往后取。
        if (items.size < MIN_ITEMS && !endReached) loadMore()
        else if (items.isEmpty() && !endReached) loadMore()
    }

    fun retry() {
        if (pool.isEmpty()) refresh() else loadMore(force = true)
    }

    private fun reapply() {
        val f = filter
        items = pool.filter { drama ->
            val tagOk = f.tags.isEmpty() || drama.tags.any { it in f.tags }
            val statusOk = when (f.status) {
                DramaStatusFilter.ALL -> true
                DramaStatusFilter.FINISHED -> drama.finished
                DramaStatusFilter.ONGOING -> !drama.finished
            }
            tagOk && statusOk
        }
    }

    fun loadRanking(force: Boolean = false) {
        if (rankingLoading) return
        if (!force && ranking.isNotEmpty()) return
        rankingLoading = true
        viewModelScope.launch {
            val hot = runCatching { api.feed(1, PAGE_SIZE, DramaFeedViewModel.SORT_HOT) }
                .getOrNull().orEmpty()
            val hot2 = runCatching { api.feed(2, PAGE_SIZE, DramaFeedViewModel.SORT_HOT) }
                .getOrNull().orEmpty()
            ranking = (hot + hot2).distinctBy { it.id }.sortedByDescending { it.hot }
            rankingLoading = false
        }
    }

    fun onSearchQuery(text: String) {
        searchQuery = text
        searchJob?.cancel()
        if (text.isBlank()) {
            searchResults = emptyList()
            searching = false
            return
        }
        searching = true
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(350)
            val list = runCatching { api.search(text.trim()) }.getOrNull().orEmpty()
            searchResults = list
            searching = false
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val MIN_ITEMS = 12
        const val MAX_EXTRA_PAGES = 4
    }
}