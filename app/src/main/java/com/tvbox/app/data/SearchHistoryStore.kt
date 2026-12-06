package com.tvbox.app.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 手机端搜索历史：最近搜过的关键词落盘保留，最多 12 条，重复的提到最前。 */
class SearchHistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun queries(): List<String> = runCatching {
        val raw = prefs.getString(KEY_QUERIES, null)
        if (raw.isNullOrBlank()) emptyList() else json.decodeFromString<List<String>>(raw)
    }.getOrDefault(emptyList())

    fun record(query: String): List<String> {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return queries()
        val next = (listOf(cleaned) + queries().filterNot { it.equals(cleaned, ignoreCase = true) })
            .take(MAX_ITEMS)
        runCatching { prefs.edit().putString(KEY_QUERIES, json.encodeToString(next)).apply() }
        return next
    }

    fun clear(): List<String> {
        runCatching { prefs.edit().remove(KEY_QUERIES).apply() }
        return emptyList()
    }

    private companion object {
        const val KEY_QUERIES = "queries_v1"
        const val MAX_ITEMS = 12
    }
}
