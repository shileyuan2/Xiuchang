package com.tvbox.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.tvbox.app.media.CryptoImageInterceptor
import okhttp3.OkHttpClient

class XiuchangApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // 追踪前后台：计数归零即认为整个应用进了后台。
        // 再回前台时，除伪装页外的任何界面都会把自己换成伪装页，
        // 保证「按 Home 或从桌面重开」一定先看到系统清理的伪装画面。
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
            }

            override fun onActivityStopped(activity: Activity) {
                if (startedActivities > 0) startedActivities--
                if (startedActivities == 0) backgrounded = true
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor(CryptoImageInterceptor())
                    .build()
            }
            .crossfade(true)
            .build()

    companion object {
        @Volatile
        private var startedActivities = 0

        @Volatile
        private var backgrounded = false

        /** 读一次就清掉，避免同一轮返回被多次触发。 */
        fun consumeReturnedFromBackground(): Boolean {
            if (!backgrounded) return false
            backgrounded = false
            return true
        }
    }
}
