package com.tvbox.app.drama

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * 秀场的播放器。
 *
 * 只做三件事，但都是必须的：
 * 1. 用浏览器 UA——黄果的 CDN 对 ExoPlayer 默认 UA 不友好；
 * 2. 给每个请求补 Referer，分片和 key 都要；
 * 3. 换默认加载策略，单片失败多试几次，别整条线路重来。
 */
fun buildDramaPlayer(context: Context): ExoPlayer {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(HuangguoApi.BROWSER_UA)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(12_000)

    val resolvingFactory = ResolvingDataSource.Factory(httpFactory) { dataSpec ->
        dataSpec.withRequestHeaders(
            mapOf(
                "User-Agent" to HuangguoApi.BROWSER_UA,
                "Referer" to "${HuangguoApi.DEFAULT_BASE_URL}/",
            ),
        )
    }

    val mediaSourceFactory = DefaultMediaSourceFactory(resolvingFactory)
        .setLoadErrorHandlingPolicy(
            androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(4),
        )

    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_OFF
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
        }
}
