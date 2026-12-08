package com.tvbox.app.media

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * 只处理图床域名，视频 m3u8/ts 完全不动（那些是分片，不能整包读进内存）。
 */
class CryptoImageInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) return response

        val host = chain.request().url.host
        if (!host.contains("adjykj.com")) return response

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
