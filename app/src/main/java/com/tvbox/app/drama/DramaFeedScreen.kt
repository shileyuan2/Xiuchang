package com.tvbox.app.drama

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Accent = Color(0xFFFF2C55)
private val SheetColor = Color(0xFF141414)

/**
 * 秀场主界面：竖屏沉浸流。
 *
 * 一个 ExoPlayer 实例固定贴在底层，VerticalPager 只负责「当前看到哪一集」。
 * 每页在自己的封面盖住之前不露出别的画面，所以滑动的观感是干净的。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DramaFeedScreen(vm: DramaFeedViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { vm.start() }

    val feedItems = vm.items
    val pagerState = rememberPagerState(pageCount = { feedItems.size.coerceAtLeast(1) })

    val exo = remember { buildDramaPlayer(context) }
    val currentKeyState = remember { mutableStateOf<String?>(null) }
    var readyKey by remember { mutableStateOf<String?>(null) }
    var failedKey by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var resumeOnReturn by remember { mutableStateOf(false) }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        readyKey = currentKeyState.value
                        failedKey = null
                    }
                    Player.STATE_ENDED -> {
                        val next = pagerState.currentPage + 1
                        if (next < feedItems.size) scope.launch { pagerState.animateScrollToPage(next) }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failedKey = currentKeyState.value
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    DisposableEffect(lifecycleOwner, exo) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resumeOnReturn = exo.isPlaying
                    exo.pause()
                }
                Lifecycle.Event.ON_RESUME -> if (resumeOnReturn) exo.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentPage = pagerState.currentPage

    // 当前页有变化就换地址；换页瞬间把旧画面的状态全部清掉。
    LaunchedEffect(currentPage, feedItems.size) {
        val item = feedItems.getOrNull(currentPage) ?: return@LaunchedEffect
        val key = item.key
        currentKeyState.value = key
        readyKey = null
        failedKey = null
        progress = 0f
        val url = vm.streamFor(item.drama.id, item.ep)
        if (currentKeyState.value != key) return@LaunchedEffect
        if (url == null) {
            failedKey = key
            return@LaunchedEffect
        }
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        exo.playWhenReady = true
        // 顺手把下一页的地址也取了，滑过去不用再等接口。
        launch {
            feedItems.getOrNull(currentPage + 1)?.let { next -> vm.streamFor(next.drama.id, next.ep) }
        }
    }

    LaunchedEffect(currentPage, feedItems.size) {
        if (feedItems.isNotEmpty() && currentPage >= feedItems.size - 5) vm.loadMore()
    }

    LaunchedEffect(currentPage) {
        while (true) {
            val duration = exo.duration
            if (duration > 0) {
                progress = (exo.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
            }
            delay(400)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { it.player = exo },
            modifier = Modifier.fillMaxSize(),
        )

        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = feedItems.getOrNull(page)
            FeedPage(
                item = item,
                active = page == currentPage,
                ready = item != null && readyKey == item.key,
                failed = item != null && failedKey == item.key,
                paused = !isPlaying,
                progress = if (page == currentPage) progress else 0f,
                onTap = {
                    if (exo.isPlaying) exo.pause() else exo.play()
                },
                onSelectEpisodes = { showEpisodes = true },
                onRetry = {
                    currentKeyState.value = null
                    readyKey = null
                    failedKey = null
                    // 触发重新播放：把当前页重置一下即可，effect 里会重新取地址。
                    scope.launch { pagerState.animateScrollToPage(page) }
                },
            )
        }

        TopBar(
            sort = vm.sort,
            onSort = { key ->
                vm.switchSort(key)
                scope.launch { pagerState.scrollToPage(0) }
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (feedItems.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (vm.error != null) {
                        Text(vm.error ?: "", color = Color(0xFFBBBBBB), fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "点击重试",
                            color = Accent,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { vm.retry() }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    } else {
                        CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("正在加载", color = Color(0xFF999999), fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (showEpisodes) {
        val drama = feedItems.getOrNull(currentPage)?.drama
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEpisodes = false },
            sheetState = sheetState,
            containerColor = SheetColor,
        ) {
            if (drama != null) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
                    Text(
                        drama.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "共 ${drama.episodeTotal} 集 · ${if (drama.finished) "已完结" else "连载中"}",
                        color = Color(0xFF9A9A9A),
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 460.dp),
                    ) {
                        items(count = drama.episodeTotal) { index ->
                            val ep = index + 1
                            val playing = feedItems.getOrNull(currentPage)?.ep == ep
                            Box(
                                modifier = Modifier
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (playing) Accent.copy(alpha = 0.18f) else Color(0xFF222222))
                                    .clickable {
                                        showEpisodes = false
                                        val target = feedItems.indexOfFirst {
                                            it.drama.id == drama.id && it.ep == ep
                                        }
                                        if (target >= 0) scope.launch { pagerState.scrollToPage(target) }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    ep.toString(),
                                    color = if (playing) Accent else Color(0xFFDDDDDD),
                                    fontSize = 14.sp,
                                    fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedPage(
    item: FeedItem?,
    active: Boolean,
    ready: Boolean,
    failed: Boolean,
    paused: Boolean,
    progress: Float,
    onTap: () -> Unit,
    onSelectEpisodes: () -> Unit,
    onRetry: () -> Unit,
) {
    if (item == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.key) { detectTapGestures { onTap() } },
    ) {
        // 视频层是全屏固定的，所以非当前页、或者当前页还没起来时，都必须用封面盖住。
        val covered = !active || !ready
        AnimatedVisibility(
            visible = covered,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AsyncImage(
                    model = item.drama.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.75f)),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        failed -> {
                            Text("这一集没加载出来", color = Color(0xFFBBBBBB), fontSize = 13.sp)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "点这里重试",
                                color = Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Accent)
                                    .clickable { onRetry() }
                                    .padding(horizontal = 22.dp, vertical = 9.dp),
                            )
                        }
                        active -> {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "第 ${item.ep} 集 加载中",
                                color = Color(0xFFCCCCCC),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        if (active && ready && paused) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("▶", color = Color.White, fontSize = 24.sp)
                }
            }
        }

        if (active) {
            // 顶部和底部的压暗，保证白字在亮画面上也能看清。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)),
                    ),
            )
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                            ),
                        ),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 92.dp, bottom = 30.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.drama.title,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "第 ${item.ep} / ${item.drama.episodeTotal} 集" +
                            if (item.drama.tags.isNotEmpty()) "  ·  " + item.drama.tags.take(3).joinToString(" ") else "",
                        color = Color(0xFFD0D0D0),
                        fontSize = 12.sp,
                    )
                    if (item.drama.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            item.drama.description,
                            color = Color(0xFFAFAFAF),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircleAction(label = "选集", glyph = "☰", onClick = onSelectEpisodes)
                Spacer(Modifier.height(18.dp))
                CircleAction(
                    label = formatCount(item.drama.hot),
                    glyph = "♨",
                    onClick = {},
                )
            }

            // 底部进度条
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(Accent),
                )
            }
        }
    }
}

@Composable
private fun CircleAction(label: String, glyph: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, color = Color.White, fontSize = 19.sp)
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = Color.White, fontSize = 10.sp)
    }
}

@Composable
private fun TopBar(sort: String, onSort: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "秀场",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(16.dp))
        SortTab("热门", DramaFeedViewModel.SORT_HOT, sort, onSort)
        Spacer(Modifier.width(14.dp))
        SortTab("最新", DramaFeedViewModel.SORT_NEW, sort, onSort)
        Spacer(Modifier.width(14.dp))
        SortTab("收藏", DramaFeedViewModel.SORT_COLLECT, sort, onSort)
    }
}

@Composable
private fun SortTab(text: String, key: String, current: String, onSort: (String) -> Unit) {
    val selected = key == current
    Text(
        text,
        color = if (selected) Color.White else Color(0xFF9C9C9C),
        fontSize = if (selected) 14.sp else 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onSort(key) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

private fun formatCount(value: Long): String = when {
    value >= 100_000_000 -> String.format("%.1f亿", value / 100_000_000.0)
    value >= 10_000 -> String.format("%.1f万", value / 10_000.0)
    else -> value.toString()
}
