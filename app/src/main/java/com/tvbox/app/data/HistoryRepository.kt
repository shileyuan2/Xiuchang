package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.isBlockedContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface HistoryRepository {
    suspend fun getHistory(): List<WatchHistoryItem>
    suspend fun saveProgress(item: WatchHistoryItem): List<WatchHistoryItem>
    suspend fun clearHistory(): List<WatchHistoryItem>
}

/**
 * 观看历史：手机端（persistOnDisk=true）落盘保留，杀掉进程再进 App 还能续播；
 * 电视端维持原策略——只放内存、退出即清空，并在启动时清掉残留文件。
 * 两套规则由设备模式决定，互不影响。
 */
class SharedHistoryRepository(
    context: Context,
    private val persistOnDisk: Boolean = false,
) : HistoryRepository {
    private val prefs = context.applicationContext.getSharedPreferences("watch_history", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val items = mutableListOf<WatchHistoryItem>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        if (persistOnDisk) {
            runCatching {
                val raw = prefs.getString(KEY_HISTORY, null)
                if (!raw.isNullOrBlank()) {
                    val loaded = json.decodeFromString<List<WatchHistoryItem>>(raw)
                        .filterNot { isBlockedContent(it.movieName, it.remarks, it.typeName) }
                    items.addAll(loaded)
                }
            }
        } else {
            runCatching { prefs.edit().clear().apply() }
        }
    }

    override suspend fun getHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock { items.toList().sortedByDescending { it.updatedAtEpochMs } }
    }

    override suspend fun saveProgress(item: WatchHistoryItem): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updatedItem = item.copy(updatedAtEpochMs = System.currentTimeMillis())
            items.removeAll { it.apiLineId == item.apiLineId && it.movieId == item.movieId }
            items.add(0, updatedItem)
            while (items.size > MAX_HISTORY_ITEMS) items.removeAt(items.lastIndex)
            persist()
            items.toList()
        }
    }

    override suspend fun clearHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            items.clear()
            persist()
            emptyList()
        }
    }

    private fun persist() {
        if (!persistOnDisk) return
        runCatching {
            prefs.edit().putString(KEY_HISTORY, json.encodeToString(items.toList())).apply()
        }
    }

    private companion object {
        const val MAX_HISTORY_ITEMS = 100
        const val KEY_HISTORY = "items_v1"
    }
}
