package com.tvbox.app.drama

import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Accent = Color(0xFFFF2C55)
private val PanelBg = Color(0xFF121212)
private val PillBg = Color(0xFF2A2A2A)
private val RailText = Color(0xFFEDEDED)

private data class Danmaku(val id: Long, val text: String, val lane: Int)

/**
 * 推荐流：一屏一部剧，上下滑换的是下一部。
 *
 * 想看完整剧情得点底部那条「观看完整剧集」，才进 [DramaFeedScreen] 的一屏一集。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendFeedScreen(
    vm: RecommendViewModel,
    onOpenDiscovery: () -> Unit,
    onOpenTheater: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFullDrama: (Int) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val dramas = vm.dramas
    val pagerState = rememberPagerState(pageCount = { dramas.size.coerceAtLeast(1) })

    val exo = remember { buildDramaPlayer(context) }
    val autoNext = remember { PlayPrefs.autoNext(context) }
    val startMuted = remember { PlayPrefs.startMuted(context) }
    val currentKeyState = remember { mutableStateOf<String?>(null) }
    var readyKey by remember { mutableStateOf<String?>(null) }
    var failedKey by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var resumeOnReturn by remember { mutableStateOf(false) }
    // 界面是否在前台：退到桌面后后台分页不能再把播放器点火。
    var foreground by remember { mutableStateOf(true) }
    // 用户自己点过暂停就记住，切后台再回来保持暂停。
    var userPaused by remember { mutableStateOf(false) }
    // 已 prepare 过的片源，列表长度变化时不要重播同一部。
    var preparedKey by remember { mutableStateOf<String?>(null) }

    var mark by remember { mutableStateOf(DramaHistory.load(context)) }
    var showComments by remember { mutableStateOf(false) }
    var danmakuInput by remember { mutableStateOf<String?>(null) }
    val danmaku = remember { mutableStateListOf<Danmaku>() }
    var danmakuSeq by remember { mutableStateOf(0L) }

    LaunchedEffect(exo, startMuted) {
        exo.volume = if (startMuted) 0f else 1f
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
                        // 后台不自动翻下一部，回到前台再让用户接着看。
                        if (!foreground) return
                        // 一部剧的片段播完就往下滑到下一部；设置里关掉就停在原地。
                        if (!autoNext) return
                        val next = pagerState.currentPage + 1
                        if (next < dramas.size) scope.launch { pagerState.animateScrollToPage(next) }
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
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    resumeOnReturn = exo.isPlaying && !userPaused
                    exo.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    mark = DramaHistory.load(context)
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

    // key 不再带 dramas.size：后台分页把列表变长时重跑 effect 会在桌面里偷偷开播。
    LaunchedEffect(currentPage, dramas.isNotEmpty()) {
        val drama = dramas.getOrNull(currentPage) ?: return@LaunchedEffect
        val ep = episodeFor(drama, mark)
        val key = "${drama.id}:$ep"
        if (preparedKey == key && currentKeyState.value == key) return@LaunchedEffect
        currentKeyState.value = key
        preparedKey = key
        userPaused = false
        readyKey = null
        failedKey = null
        progress = 0f
        val url = vm.streamFor(drama.id, ep)
        if (currentKeyState.value != key) return@LaunchedEffect
        if (url == null) {
            failedKey = key
            return@LaunchedEffect
        }
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        // 不在前台就只准备、不出声。
        exo.playWhenReady = foreground && !userPaused
        launch {
            dramas.getOrNull(currentPage + 1)?.let { next ->
                vm.streamFor(next.id, episodeFor(next, mark))
            }
        }
    }

    LaunchedEffect(currentPage, dramas.size) {
        if (dramas.isNotEmpty() && currentPage >= dramas.size - 3) vm.loadMore()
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
        // 视频按原比例铺满整屏居中，上下留黑，和红果观感一致。
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
            val drama = dramas.getOrNull(page)
            val ep = if (drama != null) episodeFor(drama, mark) else 1
            val ready = drama != null && readyKey == "${drama.id}:$ep"
            RecommendPage(
                drama = drama,
                ep = ep,
                active = page == currentPage,
                ready = ready,
                paused = !isPlaying,
                progress = if (page == currentPage) progress else 0f,
                liked = drama != null && (vm.liked[drama.id] ?: false),
                collected = drama != null && (vm.collected[drama.id] ?: false),
                onTap = {
                    if (exo.isPlaying) {
                        userPaused = true
                        exo.pause()
                    } else {
                        userPaused = false
                        exo.play()
                    }
                },
                onToggleLike = { drama?.let { vm.toggleLike(it.id) } },
                onToggleCollect = {
                    drama?.let {
                        vm.toggleCollect(it.id)
                        scope.launch {
                            val on = vm.collected[it.id] ?: false
                            if (on) {
                                danmakuSeq += 1
                                danmaku.add(Danmaku(danmakuSeq, "收藏了《${it.title}》", (danmaku.size % 3)))
                            }
                        }
                    }
                },
                onComment = { showComments = true },
                onShare = {
                    drama?.let { d ->
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "《${d.title}》正在秀场播，一起来看")
                                    },
                                    "分享到",
                                ),
                            )
                        }
                    }
                },
                onDanmaku = { danmakuInput = "" },
                onOpenFull = { drama?.let { onOpenFullDrama(it.id) } },
                onRetry = {
                    currentKeyState.value = null
                    readyKey = null
                    failedKey = null
                    preparedKey = null
                    scope.launch { pagerState.animateScrollToPage(page) }
                },
            )
        }

        // 弹幕层只盖在视频区，不压到底部信息面板。
        DanmakuLayer(
            items = danmaku,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(220.dp)
                .padding(top = 120.dp),
        )

        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "☰",
                color = Color.White,
                fontSize = 20.sp,
                modifier = Modifier.clickable { onOpenSettings() }.padding(end = 10.dp),
            )
            Text("推荐", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(4.dp))
            Box(Modifier.width(14.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
            Spacer(Modifier.width(16.dp))
            Text(
                "找剧",
                color = Color(0xFFB9B9C0),
                fontSize = 15.sp,
                modifier = Modifier.clickable { onOpenDiscovery() }.padding(end = 14.dp),
            )
            Text(
                "剧场",
                color = Color(0xFFB9B9C0),
                fontSize = 15.sp,
                modifier = Modifier.clickable { onOpenTheater() }.padding(end = 14.dp),
            )
            Spacer(Modifier.weight(1f))
            Text("⌕", color = Color.White, fontSize = 20.sp, modifier = Modifier.clickable { onOpenDiscovery() })
        }

        BottomNav(
            onOpenDiscovery = onOpenDiscovery,
            onOpenTheater = onOpenTheater,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        if (dramas.isEmpty() && vm.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            }
        }

        if (dramas.isEmpty() && !vm.loading && vm.error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(vm.error ?: "", color = Color(0xFFBBBBBB), fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "点这里重试",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Accent)
                            .clickable { vm.retry() }
                            .padding(horizontal = 22.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }

    if (showComments) {
        val drama = dramas.getOrNull(currentPage)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showComments = false },
            sheetState = sheetState,
            containerColor = PanelBg,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text(
                    "评论 ${formatShort(drama?.commentCount ?: 0)}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(26.dp))
                Text("评论区还没接上，先占个位置", color = Color(0xFF8A8A8A), fontSize = 13.sp)
                Spacer(Modifier.height(26.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(PillBg)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("说点什么…", color = Color(0xFF9A9A9A), fontSize = 13.sp)
                }
            }
        }
    }

    if (danmakuInput != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var text by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { danmakuInput = null },
            sheetState = sheetState,
            containerColor = PanelBg,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(PillBg)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        modifier = Modifier.weight(1f),
                    )
                    if (text.isEmpty()) {
                        Text("发条弹幕…", color = Color(0xFF9A9A9A), fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (text.isBlank()) Color(0xFF3A3A3A) else Accent)
                        .clickable(enabled = text.isNotBlank()) {
                            danmakuSeq += 1
                            danmaku.add(Danmaku(danmakuSeq, text.trim(), danmaku.size % 3))
                            danmakuInput = null
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text("发送", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/* ---------------------------------- 单页 ---------------------------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendPage(
    drama: Drama?,
    ep: Int,
    active: Boolean,
    ready: Boolean,
    paused: Boolean,
    progress: Float,
    liked: Boolean,
    collected: Boolean,
    onTap: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleCollect: () -> Unit,
    onComment: () -> Unit,
    onShare: () -> Unit,
    onDanmaku: () -> Unit,
    onOpenFull: () -> Unit,
    onRetry: () -> Unit,
) {
    if (drama == null) {
        Box(Modifier.fillMaxSize())
        return
    }
    var expanded by remember(drama.id) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        // 没起来之前用封面盖住，避免露出上一部剧的画面。
        if (!ready && active) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                DramaCover(
                    url = drama.cover,
                    title = drama.title,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.62f)),
                )
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(26.dp),
                )
            }
        }

        if (active && ready) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = 300.dp)
                    .pointerInput(drama.id) {
                        // 只识别「按下再抬起」，不抢 down 事件，竖向滑动仍然交给 pager。
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            if (waitForUpOrCancellation() != null) onTap()
                        }
                    },
            )
            if (paused) {
                Box(Modifier.fillMaxSize().padding(bottom = 300.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("▶", color = Color.White, fontSize = 24.sp)
                    }
                }
            }
        }

        if (active && !ready) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 330.dp),
            ) {
                Text(
                    "这一集没加载出来",
                    color = Color(0xCCBBBBBB),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { onRetry() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        // 右侧竖排互动
        if (active) {
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 348.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RailAction(
                    glyph = if (collected) "★" else "☆",
                    tint = if (collected) Color(0xFFFFC53D) else RailText,
                    label = formatShort(drama.collect + if (collected) 1 else 0),
                    onClick = onToggleCollect,
                )
                Spacer(Modifier.height(16.dp))
                RailAction(
                    glyph = "💬",
                    tint = RailText,
                    label = formatShort(drama.commentCount),
                    onClick = onComment,
                )
                Spacer(Modifier.height(16.dp))
                RailAction(
                    glyph = if (liked) "♥" else "♡",
                    tint = if (liked) Accent else RailText,
                    label = formatShort(drama.like + if (liked) 1 else 0),
                    onClick = onToggleLike,
                )
                Spacer(Modifier.height(16.dp))
                RailAction(
                    glyph = "↗",
                    tint = RailText,
                    label = "分享",
                    onClick = onShare,
                )
            }
        }

        // 底部信息面板
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(PanelBg)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp)
                .padding(bottom = 96.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PillBg)
                        .clickable { onDanmaku() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text("弹 | 发弹幕", color = Color(0xFFCFCFD4), fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "全屏观看",
                    color = Color(0xFFCFCFD4),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PillBg)
                        .clickable { onOpenFull() }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    drama.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(2.dp))
                Text("›", color = Color(0xFF9A9A9A), fontSize = 18.sp)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val chips = buildList {
                    if (drama.author.isNotBlank()) add("作者·${drama.author}")
                    addAll(drama.tags.take(3))
                }
                chips.forEach { tag ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(PillBg)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(tag, color = Color(0xFFD2D2D8), fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "第${ep}集 | ${drama.description.ifBlank { drama.title }}",
                    color = Color(0xFFB4B4BA),
                    fontSize = 12.sp,
                    maxLines = if (expanded) 6 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (drama.description.length > 18) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (expanded) "收起" else "展开",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { expanded = !expanded },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "ⓘ 作者声明：内容由 AI 生成",
                color = Color(0xFF7C7C84),
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1F1F1F))
                    .clickable { onOpenFull() }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("▶", color = Color.White, fontSize = 11.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "观看完整剧集 · 全${drama.episodeTotal}集",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text("›", color = Color(0xFF8A8A8A), fontSize = 16.sp)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxWidth(progress).height(2.dp).background(Accent))
            }
        }
    }
}

@Composable
private fun RailAction(glyph: String, tint: Color, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.28f)).clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, color = tint, fontSize = 20.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = RailText, fontSize = 10.sp)
    }
}

@Composable
private fun BottomNav(
    onOpenDiscovery: () -> Unit,
    onOpenTheater: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(PanelBg)
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("推荐", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            "找剧",
            color = Color(0xFF8A8A92),
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenDiscovery() }.padding(horizontal = 6.dp),
        )
        Text(
            "剧场",
            color = Color(0xFF8A8A92),
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenTheater() }.padding(horizontal = 6.dp),
        )
        Text(
            "我的",
            color = Color(0xFF8A8A92),
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenSettings() }.padding(horizontal = 6.dp),
        )
    }
}

/* ---------------------------------- 弹幕 ---------------------------------- */

@Composable
private fun DanmakuLayer(items: List<Danmaku>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth.toFloat()
        val lanePx = with(LocalDensity.current) { 34.dp.toPx() }
        items.takeLast(12).forEach { item ->
            key(item.id) {
                val anim = remember(item.id) { Animatable(1f) }
                LaunchedEffect(item.id) {
                    anim.animateTo(0f, tween(durationMillis = 7000, easing = LinearEasing))
                }
                Text(
                    item.text,
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (anim.value * widthPx).roundToInt(),
                                y = (item.lane * lanePx).roundToInt(),
                            )
                        }
                        .background(Color.Black.copy(alpha = 0.25f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private fun episodeFor(drama: Drama, mark: WatchMark?): Int {
    val raw = if (mark != null && mark.dramaId == drama.id) mark.ep else 1
    return raw.coerceIn(1, drama.episodeTotal)
}

private fun formatShort(value: Long): String = when {
    value >= 100_000_000L -> String.format("%.1f亿", value / 100_000_000.0)
    value >= 10_000L -> String.format("%.1f万", value / 10_000.0)
    else -> value.toString()
}