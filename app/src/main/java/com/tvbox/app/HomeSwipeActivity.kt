package com.tvbox.app

import android.content.Intent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import kotlin.math.abs

/**
 * 底边上滑回桌面。
 *
 * 判定全部在按下那一刻现算，不缓存屏幕尺寸，也不混用绝对坐标：
 * 1. 起手点必须在当前窗口最底部 [BAND_DP] 以内；
 * 2. 同时必须在整屏高度 90% 以下（防止高度取值异常时把判定带放大到整屏）；
 * 3. 往上滑过 [THRESHOLD_DP] 且竖直位移明显大于水平才触发。
 *
 * 触发后直接跳系统桌面；判定带只在底边，画面中间上滑照旧是换剧 / 换集。
 */
abstract class HomeSwipeActivity : ComponentActivity() {

    private var tracking = false
    private var startY = 0f
    private var startX = 0f

    /**
     * 应用从后台回到前台时，除了伪装页本身，任何界面都先退回伪装页。
     * 覆盖的情形：按 Home、从最近任务点回来、从其它 App 跳回、锁屏解锁后回来。
     */
    override fun onStart() {
        super.onStart()
        if (this is GateActivity) return
        if (!XiuchangApp.consumeReturnedFromBackground()) return
        runCatching {
            startActivity(
                Intent(this, GateActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                },
            )
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val height = currentHeight()
                if (height <= 0) {
                    tracking = false
                } else {
                    val band = (BAND_DP * resources.displayMetrics.density).coerceAtMost(height / 12f)
                    val floor = maxOf(height - band, height * 0.90f)
                    tracking = ev.y >= floor
                }
                startY = ev.y
                startX = ev.x
            }

            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dy = ev.y - startY
                val dx = ev.x - startX
                val upward = dy < 0 && abs(dy) > abs(dx) * 1.4f
                val thresholdPx = THRESHOLD_DP * resources.displayMetrics.density
                if (upward && dy <= -thresholdPx) {
                    tracking = false
                    goHome()
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 当前窗口真实高度；拿不到就返回 0，宁可不响应这个手势。 */
    private fun currentHeight(): Int {
        val decor = runCatching { window.decorView.height }.getOrDefault(0)
        if (decor > 0) return decor
        return runCatching { resources.displayMetrics.heightPixels }.getOrDefault(0)
    }

    /** 直接回系统桌面；没有可用桌面时退回后台。 */
    protected fun goHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(home) }.onFailure { moveTaskToBack(true) }
    }

    private companion object {
        /** 起手判定带：距底 36dp。 */
        const val BAND_DP = 36f
        /** 上滑过这个距离才真的回桌面。 */
        const val THRESHOLD_DP = 70f
    }
}