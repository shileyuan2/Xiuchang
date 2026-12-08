package com.tvbox.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tvbox.app.drama.DramaFeedScreen
import com.tvbox.app.drama.DramaFeedViewModel

/**
 * 秀场主界面。竖屏沉浸流，一屏一集，上下滑动换集。
 *
 * 只是把播放器包在 Compose 里，别的都不做，越薄越不容易出问题。
 */
class DramaActivity : SwipeBackActivity() {

    private val feedViewModel: DramaFeedViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 从找剧页点某部剧进来时，只放这一部，从第 1 集开始；不带 id 就是全站流。
        val dramaId = intent.getIntExtra(EXTRA_DRAMA_ID, 0)
        if (dramaId > 0 && savedInstanceState == null) feedViewModel.openDrama(dramaId)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color.Black,
                    surface = Color.Black,
                    primary = Color(0xFFFF2C55),
                ),
            ) {
                DramaFeedScreen(feedViewModel)
            }
        }
    }

    companion object {
        const val EXTRA_DRAMA_ID = "extra_drama_id"

        /** 左右滑返回只在屏幕中段生效；底部留给快进/快退。 */
        private const val SWIPE_BACK_TOP_RATIO = 0.22f
        private const val SWIPE_BACK_BOTTOM_RATIO = 0.72f
    }

    override fun swipeBackAreaContains(y: Float): Boolean {
        val height = resources.displayMetrics.heightPixels.toFloat()
        return y >= height * SWIPE_BACK_TOP_RATIO && y <= height * SWIPE_BACK_BOTTOM_RATIO
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
