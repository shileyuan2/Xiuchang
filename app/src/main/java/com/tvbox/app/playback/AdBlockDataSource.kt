package com.tvbox.app.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * 只在数据源层动 m3u8 文本，不碰解码和渲染：
 * 播放列表被完整读进来、剔掉贴片分片、再把干净文本喂给 ExoPlayer。
 * 这样播放器看到的是一条从未插入过广告的流，进度条、时长、续播锚点全都自然连续。
 */
@UnstableApi
class AdBlockDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val enabled: () -> Boolean,
    private val onFiltered: (HlsAdFilter.Result) -> Unit,
) : DataSource.Factory {

    override fun createDataSource(): DataSource =
        AdBlockDataSource(upstreamFactory.createDataSource(), enabled, onFiltered)
}

@UnstableApi
private class AdBlockDataSource(
    private val upstream: DataSource,
    private val enabled: () -> Boolean,
    private val onFiltered: (HlsAdFilter.Result) -> Unit,
) : DataSource {

    private var uri: Uri? = null
    private var playlist: ByteArray? = null
    private var playlistOffset = 0
    private var playlistDecided = false
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        uri = dataSpec.uri
        playlist = null
        playlistOffset = 0
        playlistDecided = false

        val path = dataSpec.uri.path.orEmpty().lowercase()
        val looksPlaylist = path.endsWith(".m3u8") || path.endsWith(".m3u")
        if (!looksPlaylist || !enabled()) {
            opened = true
            playlistDecided = true
            return upstream.open(dataSpec)
        }

        // 播放列表是文本且不大，限制 8MB 防呆。
        val raw = readAll(dataSpec, MAX_PLAYLIST_BYTES)
        opened = true
        playlistDecided = true
        val text = raw.toString(Charsets.UTF_8)
        val result = HlsAdFilter.filter(text, dataSpec.uri.toString())
        if (!result.changed) {
            playlist = raw
            return raw.size.toLong()
        }
        val cleaned = result.text.toByteArray(Charsets.UTF_8)
        playlist = cleaned
        onFiltered(result)
        return cleaned.size.toLong()
    }

    private fun readAll(dataSpec: DataSpec, limit: Int): ByteArray {
        upstream.open(dataSpec)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val read = upstream.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        upstream.close()
        return out.toByteArray()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val data = playlist
        if (data != null) {
            if (playlistOffset >= data.size) return -1
            val count = minOf(length, data.size - playlistOffset)
            System.arraycopy(data, playlistOffset, buffer, offset, count)
            playlistOffset += count
            return count
        }
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = uri ?: upstream.uri

    override fun close() {
        val hadPlaylist = playlistDecided
        playlist = null
        playlistOffset = 0
        uri = null
        opened = false
        if (hadPlaylist) runCatching { upstream.close() }
    }

    private companion object {
        const val MAX_PLAYLIST_BYTES = 8 * 1024 * 1024
    }
}
