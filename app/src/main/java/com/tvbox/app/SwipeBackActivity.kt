package com.tvbox.app

import android.view.MotionEvent
import kotlin.math.abs

/**
 * 全屏左右滑返回上一页。
 *
 * 和底边上滑回桌面（[HomeSwipeActivity]）并行工作，两者看的是不同的位移方向：
 * 1. 按下时记录起点，抬起时算总位移；
 * 2. 横向位移超过 [THRESHOLD_DP] 且明显大于纵向位移（1.3 倍）才触发；
 * 3. 只观察不消费事件，页面里的点按、上下滑换集照旧。
 *
 * 只有带「上一层」的页面才继承本类：找剧、推荐流、设置、播放页。
 * 启动页是根页面，不用它，避免误触直接退出。
 */
abstract class SwipeBackActivity : HomeSwipeActivity() {

    private var tracking = false
    private var startX = 0f
    private var startY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                // 只在允许的区域里跟踪，比如播放页把底部让给了快进快退。
                tracking = swipeBackAreaContains(startY)
            }

            MotionEvent.ACTION_UP -> if (tracking) {
                tracking = false
                val dx = ev.x - startX
                val dy = ev.y - startY
                val thresholdPx = THRESHOLD_DP * resources.displayMetrics.density
                if (abs(dx) > thresholdPx && abs(dx) > abs(dy) * 1.3f) {
                    onSwipeBack()
                    return true
                }
            }

            MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 左右滑返回的生效竖向区间，默认整屏。子类可以收窄，避开自己的手势区。 */
    protected open fun swipeBackAreaContains(y: Float): Boolean = true

    /** 默认就是返回上一层；子类想换行为可以覆写。 */
    protected open fun onSwipeBack() {
        onBackPressedDispatcher.onBackPressed()
    }

    private companion object {
        const val THRESHOLD_DP = 56f
    }
}
