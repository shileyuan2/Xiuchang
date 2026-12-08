package com.tvbox.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tvbox.app.drama.AboutScreen
import com.tvbox.app.drama.SettingsScreen

/** 设置页：独立 Activity，深色，从推荐流的 ☰ 和找剧页的「我的」进来。 */
class SettingsActivity : SwipeBackActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF0F0F10),
                    surface = Color(0xFF0F0F10),
                    primary = Color(0xFFFF2C55),
                ),
            ) {
                var showAbout by remember { mutableStateOf(false) }
                if (showAbout) {
                    AboutScreen(versionName = BuildConfig.VERSION_NAME, onBack = { showAbout = false })
                } else {
                    SettingsScreen(
                        versionName = BuildConfig.VERSION_NAME,
                        onBack = { finish() },
                        onOpenAbout = { showAbout = true },
                    )
                }
            }
        }
    }
}
