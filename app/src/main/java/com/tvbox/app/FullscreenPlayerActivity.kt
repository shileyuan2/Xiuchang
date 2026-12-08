package com.tvbox.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tvbox.app.drama.buildDramaPlayer
import kotlinx.coroutines.delay

/**
 * 横屏片的全屏观看页：真正转成横屏、画面等比完整显示，退出时把进度带回竖屏播放页。
 *
 * 只在片源是横屏时由播放页给出入口，竖屏片不进这里。
 */
class FullscreenPlayerActivity : SwipeBackActivity() {

    private var playbackPosition = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val startPosition = intent.getLongExtra(EXTRA_POSITION, 0L)
        val speed = intent.getFloatExtra(EXTRA_SPEED, 1f)
        if (url.isBlank()) {
            finish()
            return
        }
        setContent {
            FullscreenPlayer(
                url = url,
                startPosition = startPosition,
                speed = speed,
                onPosition = { playbackPosition = it },
                onExit = { finish() },
            )
        }
    }

    override fun finish() {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_POSITION, playbackPosition))
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_POSITION = "extra_position"
        const val EXTRA_SPEED = "extra_speed"
    }
}

@Composable
private fun FullscreenPlayer(
    url: String,
    startPosition: Long,
    speed: Float,
    onPosition: (Long) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val exo = remember { buildDramaPlayer(context) }
    var playing by remember { mutableStateOf(true) }

    LaunchedEffect(url) {
        exo.setMediaItem(MediaItem.fromUri(url), startPosition)
        exo.setPlaybackParameters(PlaybackParameters(speed))
        exo.prepare()
        exo.playWhenReady = true
    }

    LaunchedEffect(exo) {
        while (true) {
            onPosition(exo.currentPosition)
            delay(400)
        }
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        exo.addListener(listener)
        onDispose {
            onPosition(exo.currentPosition)
            exo.removeListener(listener)
            exo.release()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    // 横屏片按原比例完整铺开，绝不裁切。
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { it.player = exo },
            modifier = Modifier
                .fillMaxSize()
                .clickable { if (exo.isPlaying) exo.pause() else exo.play() },
        )

        Text(
            text = if (playing) "⏸ 点击画面暂停" else "▶ 点击画面继续",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 22.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )

        Text(
            text = "‹ 退出全屏",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 14.dp, top = 10.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable { onExit() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
