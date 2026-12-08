package com.tvbox.app.drama

import android.content.Context

/**
 * 数据保鲜。
 *
 * 源站每天都在加新剧，App 不能一直咬着第一次拉到的列表，
 * 这里只记时间戳和"有没有新剧"的标记，判断交给页面在 ON_RESUME / 定时器里做。
 */
object FeedFreshness {

    private const val SP = "xiuchang_feed"
    private const val K_LAST_REFRESH = "last_refresh_at"
    private const val K_LAST_NEW = "last_new_at"
    private const val K_NEW_PENDING = "new_pending"

    /** 超过 10 分钟就当列表该重新拉了。 */
    const val STALE_MS = 10 * 60 * 1000L

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun markRefreshed(c: Context, now: Long = System.currentTimeMillis()) {
        sp(c).edit().putLong(K_LAST_REFRESH, now).apply()
    }

    fun isStale(c: Context, now: Long = System.currentTimeMillis()): Boolean {
        val last = sp(c).getLong(K_LAST_REFRESH, 0L)
        return last == 0L || now - last > STALE_MS
    }

    /** 上次看到的"最新一部剧的创建时间"，用来判断源站有没有上新的。 */
    fun lastNewAt(c: Context): String = sp(c).getString(K_LAST_NEW, "").orEmpty()

    fun setLastNewAt(c: Context, value: String) {
        if (value.isNotEmpty()) sp(c).edit().putString(K_LAST_NEW, value).apply()
    }

    fun hasNew(c: Context): Boolean = sp(c).getBoolean(K_NEW_PENDING, false)

    fun setNew(c: Context, pending: Boolean) {
        sp(c).edit().putBoolean(K_NEW_PENDING, pending).apply()
    }
}
