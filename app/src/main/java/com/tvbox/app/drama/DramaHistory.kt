package com.tvbox.app.drama

import android.content.Context

/** 最近一次看到哪一集，只存在本机，用来在找剧页顶部给一张「继续播放」。 */
data class WatchMark(
    val dramaId: Int,
    val ep: Int,
    val title: String,
    val cover: String,
    val total: Int,
)

object DramaHistory {

    private const val SP = "xiuchang_watch"
    private const val KEY_ID = "id"
    private const val KEY_EP = "ep"
    private const val KEY_TITLE = "title"
    private const val KEY_COVER = "cover"
    private const val KEY_TOTAL = "total"

    fun save(context: Context, drama: Drama, ep: Int) {
        runCatching {
            context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
                .putInt(KEY_ID, drama.id)
                .putInt(KEY_EP, ep)
                .putString(KEY_TITLE, drama.title)
                .putString(KEY_COVER, drama.cover)
                .putInt(KEY_TOTAL, drama.episodeTotal)
                .apply()
        }
    }

    fun load(context: Context): WatchMark? = runCatching {
        val sp = context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
        val id = sp.getInt(KEY_ID, 0)
        if (id <= 0) return null
        WatchMark(
            dramaId = id,
            ep = sp.getInt(KEY_EP, 1),
            title = sp.getString(KEY_TITLE, "").orEmpty(),
            cover = sp.getString(KEY_COVER, "").orEmpty(),
            total = sp.getInt(KEY_TOTAL, 0),
        )
    }.getOrNull()
}