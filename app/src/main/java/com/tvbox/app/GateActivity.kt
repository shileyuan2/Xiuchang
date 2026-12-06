package com.tvbox.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.content.pm.ActivityInfo
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.ui.GateScreen
import com.tvbox.app.ui.detectDeviceMode
import com.tvbox.app.ui.theme.TVBoxTheme

/**
 * 启动伪装页。真实界面的入口是一串方向键口令，遥控器上没有任何数字键也能用。
 */
class GateActivity : ComponentActivity() {

    private var progress = 0
    private var lastInputAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 手机竖屏进入伪装页，电视照旧横屏；两套规则分开。
        val mobile = detectDeviceMode() == DeviceMode.Mobile
        if (mobile) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setContent {
            TVBoxTheme {
                GateScreen(
                    onCleanupFinished = { finishToDesktop() },
                    onDirection = { keyCode -> feedSecretKey(keyCode) },
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_HOME) {
            goHome()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // 伪装页单击返回键即退出软件，回到电视桌面。
            progress = 0
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return true
        }
        if (keyCode !in SECRET_SEQUENCE) return super.onKeyDown(keyCode, event)
        feedSecretKey(keyCode)
        return true
    }

    /** 遥控器方向键和手机滑动手势共用同一套口令计数。 */
    private fun feedSecretKey(keyCode: Int) {
        if (keyCode !in SECRET_SEQUENCE) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastInputAt > RESET_TIMEOUT_MS) progress = 0
        lastInputAt = now
        if (keyCode == SECRET_SEQUENCE[progress]) {
            progress++
            if (progress == SECRET_SEQUENCE.size) {
                progress = 0
                openApp()
            }
        } else {
            progress = if (keyCode == SECRET_SEQUENCE[0]) 1 else 0
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        return if (keyCode in SECRET_SEQUENCE || keyCode == KeyEvent.KEYCODE_BACK ||
            keyCode == KeyEvent.KEYCODE_HOME
        ) true else super.onKeyUp(keyCode, event)
    }

    /** 清理进度走完，视作清理结束，自动退出回桌面。 */
    private fun finishToDesktop() {
        if (isFinishing) return
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** 伪装页按桌面键，直接回到电视自己的桌面。 */
    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(home) }.onFailure { moveTaskToBack(true) }
    }

    private fun openApp() {
        startActivity(Intent(this, DramaActivity::class.java))
        finish()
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

    private companion object {
        /** 初始口令：上 → 下 → 左 → 右（遥控器方向键依次按，间隔内有效）。 */
        val SECRET_SEQUENCE = intArrayOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        const val RESET_TIMEOUT_MS = 5_000L
    }
}
