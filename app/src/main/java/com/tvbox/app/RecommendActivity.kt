package com.tvbox.app

import android.content.Intent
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
import com.tvbox.app.drama.RecommendFeedScreen
import com.tvbox.app.drama.RecommendViewModel

/**
 * 推荐流：一屏一部剧，上下滑换剧。点「观看完整剧集」才进剧集模式。
 */
class RecommendActivity : SwipeBackActivity() {

    private val recommendViewModel: RecommendViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        recommendViewModel.start(intent.getIntExtra(EXTRA_DRAMA_ID, 0))

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color.Black,
                    surface = Color.Black,
                    primary = Color(0xFFFF2C55),
                ),
            ) {
                RecommendFeedScreen(
                    vm = recommendViewModel,
                    onOpenDiscovery = {
                        startActivity(
                            Intent(this, DiscoveryActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                        )
                    },
                    onOpenTheater = {
                        startActivity(Intent(this, DramaActivity::class.java))
                    },
                    onOpenSettings = {
                        startActivity(Intent(this, SettingsActivity::class.java))
                    },
                    onOpenFullDrama = { dramaId ->
                        startActivity(
                            Intent(this, DramaActivity::class.java)
                                .putExtra(DramaActivity.EXTRA_DRAMA_ID, dramaId),
                        )
                    },
                )
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        const val EXTRA_DRAMA_ID = "extra_drama_id"
    }
}