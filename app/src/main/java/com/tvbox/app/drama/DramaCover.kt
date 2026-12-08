package com.tvbox.app.drama

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest

/**
 * 封面。
 *
 * 黄果的图片地址带 auth_key 签名，两小时就过期，过期后 CDN 直接 403。
 * 所以加载失败时不能留白，得给一个带剧名首字的兜底块，至少让人知道这是哪一部。
 */
@Composable
fun DramaCover(
    url: String,
    title: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    // 源站每次返回的封面都带新的 auth_key，Coil 按 URL 做缓存键会导致每次刷新全部重下。
    // 去掉 query 当缓存键，同一张图只下一次。
    val cacheKey = url.substringBefore('?')
    val request = ImageRequest.Builder(LocalContext.current)
        .data(url)
        .memoryCacheKey(cacheKey)
        .diskCacheKey(cacheKey)
        .crossfade(true)
        .build()

    SubcomposeAsyncImage(
        model = request,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier,
        loading = { CoverFallback(title = title, note = "") },
        error = { CoverFallback(title = title, note = "暂无封面") },
    )
}

@Composable
private fun CoverFallback(title: String, note: String) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF24242A), Color(0xFF33333C)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title.take(1),
                color = Color(0xFF74747F),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )
            if (note.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(note, color = Color(0xFF66666F), fontSize = 10.sp)
            }
        }
    }
}