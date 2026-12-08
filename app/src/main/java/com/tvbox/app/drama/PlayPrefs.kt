package com.tvbox.app.drama

import android.content.Context

/** 本机的几条播放偏好，只存 SharedPreferences，不联网。 */
object PlayPrefs {

    private const val SP = "xiuchang_prefs"
    private const val KEY_AUTO_NEXT = "auto_next"
    private const val KEY_MUTE = "start_muted"
    private const val KEY_SPEED = "play_speed"

    fun autoNext(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_NEXT, true)

    fun setAutoNext(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_NEXT, value).apply()
    }

    fun startMuted(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .getBoolean(KEY_MUTE, false)

    fun setStartMuted(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MUTE, value).apply()
    }

    /** 上次用过的倍速，下次进播放页沿用。 */
    fun speed(context: Context): Float =
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .getFloat(KEY_SPEED, 1f)

    fun setSpeed(context: Context, value: Float) {
        context.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_SPEED, value).apply()
    }

    fun clearHistory(context: Context) {
        context.applicationContext.getSharedPreferences("xiuchang_watch", Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}