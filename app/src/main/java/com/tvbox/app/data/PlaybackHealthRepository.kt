package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.PlaybackHealthEntry
import com.tvbox.app.domain.PlaybackHealthSnapshot
import com.tvbox.app.domain.PlaybackIssueType
import com.tvbox.app.domain.prunePlaybackHealthEntries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface PlaybackHealthRepository {
    suspend fun getSnapshot(): PlaybackHealthSnapshot
    suspend fun recordIssue(key: String, issueType: PlaybackIssueType, nowMs: Long): PlaybackHealthSnapshot
    suspend fun recordSuccess(key: String, nowMs: Long): PlaybackHealthSnapshot
    suspend fun clear(): PlaybackHealthSnapshot
}

/**
 * 线路质量统计只放在内存里，进程结束即丢失，不写本地缓存。
 */
class SharedPlaybackHealthRepository(context: Context) : PlaybackHealthRepository {
    private val prefs = context.applicationContext.getSharedPreferences("playback_health", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val entries = mutableMapOf<String, PlaybackHealthEntry>()

    init {
        runCatching { prefs.edit().clear().apply() }
    }

    override suspend fun getSnapshot(): PlaybackHealthSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val nowMs = System.currentTimeMillis()
            val pruned = prunePlaybackHealthEntries(entries.values, nowMs)
            entries.clear()
            pruned.forEach { entries[it.key] = it }
            PlaybackHealthSnapshot(pruned.associateBy { it.key })
        }
    }

    override suspend fun recordIssue(
        key: String,
        issueType: PlaybackIssueType,
        nowMs: Long,
    ): PlaybackHealthSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entry = entries[key] ?: PlaybackHealthEntry(key = key)
            entries[key] = when (issueType) {
                PlaybackIssueType.Error -> entry.copy(
                    lastFailureAtMs = nowMs,
                    failureCount = entry.failureCount + 1,
                )
                PlaybackIssueType.SlowBuffer -> entry.copy(
                    lastSlowBufferAtMs = nowMs,
                    slowBufferCount = entry.slowBufferCount + 1,
                )
            }
            val pruned = prunePlaybackHealthEntries(entries.values, nowMs)
            entries.clear()
            pruned.forEach { entries[it.key] = it }
            PlaybackHealthSnapshot(pruned.associateBy { it.key })
        }
    }

    override suspend fun recordSuccess(key: String, nowMs: Long): PlaybackHealthSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entry = entries[key] ?: PlaybackHealthEntry(key = key)
            entries[key] = entry.copy(lastSuccessAtMs = nowMs, successCount = entry.successCount + 1)
            val pruned = prunePlaybackHealthEntries(entries.values, nowMs)
            entries.clear()
            pruned.forEach { entries[it.key] = it }
            PlaybackHealthSnapshot(pruned.associateBy { it.key })
        }
    }

    override suspend fun clear(): PlaybackHealthSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            entries.clear()
            PlaybackHealthSnapshot()
        }
    }
}
