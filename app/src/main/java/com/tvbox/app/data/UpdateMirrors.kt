package com.tvbox.app.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 更新源镜像调度。
 *
 * 设计目标：
 * 1. manifest（版本清单）与 apk 各自有一组候选地址，GitHub 直连排在第一位。
 * 2. 直连不通时自动落到国内镜像，不需要用户手动干预。
 * 3. APK 下载前先对候选地址做首字节测速，挑最快的那个，避免"能连但极慢"。
 */
object UpdateMirrors {

    private const val TAG = "XiuchangUpdate"

    /**
     * 首选更新源：家里 NAS 上的 AppHub 私有更新服务（nginx 容器，端口 8090）。
     * 清单 schema：versionName / versionCode / url / size / notes / releaseAt。
     * 仅局域网可达，NAS 虚拟机开机才可用。
     */
    const val NAS_MANIFEST_URL = "http://192.168.1.105:8090/xiuchang/latest.json"

    /** 旧自有更新源：本机内网共享目录 + HTTP 服务提供的 version.json。 */
    const val LAN_MANIFEST_URL = "http://192.168.1.113:8899/version.json"

    /** 云端更新源：GitHub 仓库根目录的版本清单。 */
    const val GITHUB_MANIFEST_RAW = "https://raw.githubusercontent.com/shileyuan2/Xiuchang/main/version.json"

    /**
     * 版本清单候选。NAS AppHub 排第一（家里网内最快），GitHub 与国内代理作外网兜底，
     * 旧内网 8899 源最后。并发探测，取拿到的最新那份清单。
     */
    val manifestUrls: List<String> = listOf(
        NAS_MANIFEST_URL,
        GITHUB_MANIFEST_RAW,
        "https://cdn.jsdelivr.net/gh/shileyuan2/Xiuchang@main/version.json",
        "https://fastly.jsdelivr.net/gh/shileyuan2/Xiuchang@main/version.json",
        "https://gh-proxy.com/$GITHUB_MANIFEST_RAW",
        "https://ghfast.top/$GITHUB_MANIFEST_RAW",
        LAN_MANIFEST_URL,
    )

    /**
     * 为同一份 APK 生成候选下载地址。GitHub Release 资产无法走 jsdelivr，
     * 只能用 gh-proxy / ghfast 这类前缀代理。
     */
    fun apkCandidates(apkUrl: String): List<String> {
        if (apkUrl.isBlank()) return emptyList()
        val list = mutableListOf(apkUrl)
        if (apkUrl.contains("github.com") || apkUrl.contains("githubusercontent.com")) {
            // 国内直连镜像：下载前会并发测首字节，谁快用谁。
            list += "https://gh-proxy.com/$apkUrl"
            list += "https://ghfast.top/$apkUrl"
            list += "https://ghps.cc/$apkUrl"
            list += "https://hub.gitmirror.com/$apkUrl"
            list += "https://ghproxy.net/$apkUrl"
            // raw.githubusercontent.com 的包还能走 jsdelivr CDN（比前缀代理更稳）
            Regex("https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$")
                .find(apkUrl)?.let { m ->
                    val (owner, repo, ref, path) = m.destructured
                    list += "https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path"
                    list += "https://fastly.jsdelivr.net/gh/$owner/$repo@$ref/$path"
                }
        }
        // 已经是镜像地址时不重复套壳
        if (apkUrl.startsWith("https://gh-proxy.com/") || apkUrl.startsWith("https://ghfast.top/")) {
            return listOf(apkUrl)
        }
        return list.distinct()
    }

    /**
     * 并发探测候选地址的首字节耗时，返回最快且可用的地址。
     * 全部失败时退回列表第一个，让后续下载流程给出明确错误。
     */
    suspend fun pickFastest(
        urls: List<String>,
        client: OkHttpClient,
        timeoutMs: Long = 4000L,
    ): String = withContext(Dispatchers.IO) {
        if (urls.size <= 1) return@withContext urls.firstOrNull().orEmpty()
        val probe = client.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .callTimeout(3500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
        val results = coroutineScope {
            urls.map { url ->
                async {
                    val started = System.currentTimeMillis()
                    val ok = withTimeoutOrNull(timeoutMs) {
                        try {
                            val request = Request.Builder()
                                .url(url)
                                .header("Range", "bytes=0-65535")
                                .header("User-Agent", USER_AGENT)
                                .build()
                            probe.newCall(request).execute().use { response ->
                                response.body.byteStream().read(ByteArray(1024))
                                response.isSuccessful || response.code == 206
                            }
                        } catch (t: Throwable) {
                            false
                        }
                    } ?: false
                    Triple(url, ok, System.currentTimeMillis() - started)
                }
            }.awaitAll()
        }
        val reachable = results.filter { it.second }.sortedBy { it.third }
        results.forEach { Log.i(TAG, "probe ${it.first} ok=${it.second} ${it.third}ms") }
        reachable.firstOrNull()?.first ?: urls.first()
    }

    /**
     * 并发探测清单地址，返回最先拿到有效清单的那一个。
     *
     * 早期实现是 for 循环顺序请求。问题在于 OkHttp 的 execute() 是阻塞调用，
     * 协程的 withTimeoutOrNull 打断不了它，raw.githubusercontent.com 在国内电视上
     * 会一直卡到 connectTimeout 才返回，四个地址串起来最坏一分钟没有反馈，
     * 用户体感就是"点了没用"。这里改成并发 + 独立短超时客户端，最多等 5 秒。
     */
    suspend fun pickReachableManifest(client: OkHttpClient): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            val probe = client.newBuilder()
                .connectTimeout(3500, TimeUnit.MILLISECONDS)
                .readTimeout(3500, TimeUnit.MILLISECONDS)
                .callTimeout(5000, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .build()
            coroutineScope {
                val jobs = manifestUrls.map { url ->
                    async {
                        val started = System.currentTimeMillis()
                        val body = try {
                            val request = Request.Builder()
                                .url(url)
                                .header("Cache-Control", "no-cache")
                                .header("User-Agent", USER_AGENT)
                                .build()
                            probe.newCall(request).execute().use { response ->
                                if (response.isSuccessful) response.body.string() else null
                            }
                        } catch (t: Throwable) {
                            Log.w(TAG, "manifest fail $url")
                            null
                        }
                        Log.i(TAG, "manifest probe $url cost=${System.currentTimeMillis() - started}ms")
                        body?.takeIf { it.isNotBlank() && it.contains("versionCode") }?.let { url to it }
                    }
                }
                // 全部并发跑，都有 5 秒硬上限。
                // 不能只取第一个成功的：raw / gh-proxy 这类通道有 CDN 缓存，
                // 刚发版时会返回上一版清单，导致用户看到"已是最新"。
                // 所以把所有成功结果按 versionCode 取最大。
                val hits = jobs.awaitAll()
                jobs.forEach { job -> job.cancel() }
                hits.filterNotNull()
                    .maxByOrNull { manifestVersionCode(it.second) }
                    ?.also { Log.i(TAG, "manifest hit ${it.first} code=${manifestVersionCode(it.second)}") }
            }
        }

    /** 从清单文本里提取 versionCode，用于在多镜像结果里挑最新的那份。 */
    private fun manifestVersionCode(raw: String): Long =
        Regex("\"versionCode\"\\s*:\\s*(\\d+)").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    private const val USER_AGENT = "Xiuchang-Android"
}
