package com.tvbox.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.tvbox.app.drama.DiscoveryScreen
import com.tvbox.app.drama.DiscoveryViewModel

/**
 * 找剧页。竖屏、浅色，是 App 的门面页；点卡片进 [DramaActivity] 的竖屏沉浸流。
 */
class DiscoveryActivity : SwipeBackActivity() {

    private val discoveryViewModel: DiscoveryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    background = Color.White,
                    surface = Color.White,
                    primary = Color(0xFFFF2C55),
                    onBackground = Color(0xFF111111),
                    onSurface = Color(0xFF111111),
                ),
            ) {
                DiscoveryScreen(
                    vm = discoveryViewModel,
                    onPlayDrama = { dramaId ->
                        startActivity(
                            Intent(this, RecommendActivity::class.java)
                                .putExtra(RecommendActivity.EXTRA_DRAMA_ID, dramaId),
                        )
                    },
                    onOpenFeed = {
                        startActivity(Intent(this, DramaActivity::class.java))
                    },
                    onOpenRecommend = {
                        startActivity(Intent(this, RecommendActivity::class.java))
                    },
                    onOpenSettings = {
                        startActivity(Intent(this, SettingsActivity::class.java))
                    },
                )
            }
        }
    }
}