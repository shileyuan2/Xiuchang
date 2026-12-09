package com.tvbox.app.media

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * 图床密文解密。
 *
 * 黄果的图床换过域名：pic.adjykj.com → pic.gwvoos.com，密钥和算法没变，但按域名白名单
 * 判断会漏掉新域名，密文交给 Coil 解码失败，整站封面就变成白块/首字占位。
 * 所以这里不再认域名，统一按"响应不是正常图片格式就试一次解密"来处理：
 * 正常 JPEG/PNG 直接透传，解不出来也原样透传，不会误伤别的图。
 * 视频 m3u8/ts 不走这个 ImageLoader，不受影响。
 */
class CryptoImageInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) return response

        val body = response.body ?: return response
        val type = body.contentType()?.toString().orEmpty()
        // 图片本身是 binary/octet-stream，正常图片会命中 image/*，无需处理。
        if (type.startsWith("image/")) return response

        val raw = runCatching { body.bytes() }.getOrNull() ?: return response
        val plain = CryptoImage.decryptIfNeeded(raw) ?: return response.newBuilder()
            .body(raw.toResponseBody(body.contentType()))
            .build()

        val mediaType = if (plain.size > 3 && plain[0] == 0xFF.toByte()) "image/jpeg" else "image/png"
        return response.newBuilder()
            .body(plain.toResponseBody(mediaType.toMediaTypeOrNull()))
            .header("Content-Type", mediaType)
            .build()
    }
}
