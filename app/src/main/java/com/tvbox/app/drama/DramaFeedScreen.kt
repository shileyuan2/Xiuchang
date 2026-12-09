package com.tvbox.app.drama

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.tvbox.app.FullscreenPlayerActivity

private val Accent = Color(0xFFFF2C55)
private val SheetColor = Color(0xFF141414)

/** 底部快进/快退手势区的高度占比，与 DramaActivity 的左右滑返回区间对齐。 */
private const val SEEK_GESTURE_HEIGHT_RATIO = 0.28f
/** 整屏宽度对应的可拖动时长：从左拖到右约 90 秒。 */
private const val SEEK_SPAN_MS = 90_000f

/** 把毫秒格式化成 mm:ss。 */
private fun formatSeekTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) + 500L) / 1000L
    return String.format("%02d:%02d", total / 60, total % 60)
}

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
    // 界面是否在前台：退到桌面后后台的分页/刷新绝不能再把播放器点火。
    var foreground by remember { mutableStateOf(true) }
    // 用户是否自己点过暂停。手动暂停过，切后台再回来就保持暂停，不能自动续播。
    var userPaused by remember { mutableStateOf(false) }
    // 已经 prepare 过的片源 key，防止列表长度变化时把同一集从头重播。
    var preparedKey by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableFloatStateOf(PlayPrefs.speed(context)) }
    var showSpeed by remember { mutableStateOf(false) }
    // 记住 PlayerView，拿到片源真实宽高后按横/竖屏切缩放模式。
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    // 当前片源是否横屏；只有横屏才给「全屏观看」入口。
    var landscapeVideo by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf("") }
    // 播放页的文字层（顶部导航、剧名/集数/简介、右侧按钮、进度条）默认全部隐藏，轻点才浮现。
    var uiVisible by remember { mutableStateOf(false) }
    // 底部左右滑快进/快退时的提示文字，松手 1 秒后自动消失。
    var seekHint by remember { mutableStateOf<String?>(null) }

    val fullscreenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val position = result.data?.getLongExtra(FullscreenPlayerActivity.EXTRA_POSITION, -1L) ?: -1L
        if (position >= 0) exo.seekTo(position)
        userPaused = false
        exo.playWhenReady = true
    }

    // 倍速：改一次就写回播放器和本地偏好，换集也不会丢。
    LaunchedEffect(speed, exo) {
        exo.setPlaybackParameters(PlaybackParameters(speed))
        PlayPrefs.setSpeed(context, speed)
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        readyKey = currentKeyState.value
                        failedKey = null
                    }
                    Player.STATE_ENDED -> {
                        // 后台不自动连播：回到前台再让用户接着看，免得在桌面里偷偷翻集。
                        if (!foreground) return
                        // 自动连播：播完立刻翻下一页（同剧下一集，大结局后接下一部剧）。
                        // 注意这里必须实时读 vm.items —— 监听器只注册一次，捕获的列表是加载前的空值。
                        scope.launch {
                            val next = pagerState.currentPage + 1
                            var tries = 0
                            while (next >= vm.items.size && tries < 6) {
                                vm.loadMore()
                                kotlinx.coroutines.delay(400)
                                tries++
                            }
                            if (next < vm.items.size) pagerState.animateScrollToPage(next)
                        }
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                // 横屏片源要完整显示（上下留黑边，FIT）；只有竖屏片源才铺满裁切（ZOOM）。
                // 之前固定 ZOOM，16:9 的片在竖屏容器里被放大到只剩中间一条，看着就像变成竖屏。
                val target = if (videoSize.width > 0 && videoSize.width > videoSize.height) {
                    landscapeVideo = true
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else {
                    landscapeVideo = false
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                playerView?.resizeMode = target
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
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    resumeOnReturn = exo.isPlaying && !userPaused
                    exo.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    // 只有"用户没手动暂停、且离开前本来在播"才恢复；手动暂停的保持暂停。
                    if (resumeOnReturn && !userPaused) exo.play()
                    resumeOnReturn = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentPage = pagerState.currentPage

    // 当前页有变化就换地址；换页瞬间把旧画面的状态全部清掉。
    // key 不再带 feedItems.size —— 后台分页把列表变长时这个 effect 会重跑，导致后台重新开播。
    // 现在只有"当前这一条真的变了"才会换源，并且已经在放的同一条直接跳过。
    LaunchedEffect(currentPage, feedItems.isNotEmpty()) {
        val item = feedItems.getOrNull(currentPage) ?: return@LaunchedEffect
        val key = item.key
        if (preparedKey == key && currentKeyState.value == key) return@LaunchedEffect
        DramaHistory.save(context, item.drama, item.ep)
        currentKeyState.value = key
        preparedKey = key
        // 换到新的一集/新的一部，默认就是"用户在播"，清掉手动暂停标记。
        userPaused = false
        showSpeed = false
        uiVisible = false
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
        // 不在前台就只准备、不出声；回到前台再由用户/生命周期决定要不要播。
        exo.playWhenReady = foreground && !userPaused
        currentUrl = url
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
                    playerView = this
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
                speed = speed,
                controlsVisible = uiVisible && page == currentPage,
                onTap = {
                    // 轻点一次：暂停 + 浮出文字层；再轻点：收起文字层并继续播。
                    if (uiVisible) {
                        uiVisible = false
                        userPaused = false
                        exo.play()
                    } else {
                        uiVisible = true
                        userPaused = true
                        exo.pause()
                    }
                },
                onSelectEpisodes = { showEpisodes = true },
                onSpeedClick = { showSpeed = !showSpeed },
                onRetry = {
                    currentKeyState.value = null
                    readyKey = null
                    failedKey = null
                    // 触发重新播放：把当前页重置一下即可，effect 里会重新取地址。
                    preparedKey = null
                    scope.launch { pagerState.animateScrollToPage(page) }
                },
            )
        }

        // 底部快进/快退：右滑前进、左滑后退。只有文字层收起时才启用，
        // 免得和底部的「选集 / 倍速 / 全屏观看」按钮抢点击。
        if (!uiVisible && feedItems.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(SEEK_GESTURE_HEIGHT_RATIO)
                    .pointerInput(currentPage) {
                        var base = 0L
                        var delta = 0L
                        detectHorizontalDragGestures(
                            onDragStart = {
                                base = exo.currentPosition.coerceAtLeast(0L)
                                delta = 0L
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                // 整屏宽度约等于 90 秒；左右拖动按比例映射成秒数。
                                delta += (dragAmount / size.width * SEEK_SPAN_MS).toLong()
                                val duration = exo.duration
                                val target = if (duration > 0) {
                                    (base + delta).coerceIn(0L, duration)
                                } else {
                                    (base + delta).coerceAtLeast(0L)
                                }
                                seekHint = buildString {
                                    append(if (delta >= 0) "快进 " else "快退 ")
                                    append(formatSeekTime(kotlin.math.abs(delta)))
                                    append("  ")
                                    append(formatSeekTime(target))
                                    if (duration > 0) append(" / ").append(formatSeekTime(duration))
                                }
                            },
                            onDragEnd = {
                                val duration = exo.duration
                                val target = if (duration > 0) {
                                    (base + delta).coerceIn(0L, duration)
                                } else {
                                    (base + delta).coerceAtLeast(0L)
                                }
                                exo.seekTo(target)
                                delta = 0L
                                scope.launch {
                                    delay(1000)
                                    seekHint = null
                                }
                            },
                            onDragCancel = {
                                delta = 0L
                                seekHint = null
                            },
                        )
                    },
            )
        }

        seekHint?.let { hint ->
            Text(
                text = hint,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 150.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // 横屏片才出现「全屏观看」：点了转横屏全屏，退出时把进度带回来。
        if (landscapeVideo && currentUrl.isNotBlank() && uiVisible) {
            Text(
                text = "⛶ 全屏观看",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 12.dp, top = 10.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {
                        val position = exo.currentPosition
                        exo.pause()
                        fullscreenLauncher.launch(
                            Intent(context, FullscreenPlayerActivity::class.java).apply {
                                putExtra(FullscreenPlayerActivity.EXTRA_URL, currentUrl)
                                putExtra(FullscreenPlayerActivity.EXTRA_POSITION, position)
                                putExtra(FullscreenPlayerActivity.EXTRA_SPEED, speed)
                            },
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }

        if (showSpeed) {
            SpeedPanel(
                current = speed,
                onPick = {
                    speed = it
                    showSpeed = false
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp),
            )
        }

        AnimatedVisibility(
            visible = uiVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TopBar(
                sort = vm.sort,
                onSort = { key ->
                    vm.switchSort(key)
                    scope.launch { pagerState.scrollToPage(0) }
                },
                modifier = Modifier,
            )
        }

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
    speed: Float,
    controlsVisible: Boolean,
    onTap: () -> Unit,
    onSelectEpisodes: () -> Unit,
    onSpeedClick: () -> Unit,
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
                DramaCover(
                    url = item.drama.cover,
                    title = item.drama.title,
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

        if (active && controlsVisible) {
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
                CircleAction(label = speedLabel(speed), glyph = "»", onClick = onSpeedClick)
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
private fun SpeedPanel(current: Float, onPick: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpeedOptions.forEach { option ->
            val selected = kotlin.math.abs(option - current) < 0.01f
            Text(
                text = if (option == 1f) "1.0x" else "${option}x",
                color = if (selected) Color.White else Color(0xFFBBBBBB),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (selected) Accent else Color.Transparent)
                    .clickable { onPick(option) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            )
            Spacer(Modifier.width(2.dp))
        }
    }
}

private val SpeedOptions = listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

private fun speedLabel(value: Float): String =
    if (value == value.toInt().toFloat()) "${value.toInt()}.0x" else "${value}x"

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
