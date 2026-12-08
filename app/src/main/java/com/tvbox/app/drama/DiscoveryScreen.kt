package com.tvbox.app.drama

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private val Accent = Color(0xFFFF2C55)
private val Ink = Color(0xFF111111)
private val Sub = Color(0xFF8B8B90)
private val PageBg = Color(0xFFFFFFFF)
private val CardBg = Color(0xFFF6F6F8)
private val TagBg = Color(0xFFF4F4F6)

/**
 * 找剧页：顶部频道 + 四个入口 + 双列瀑布流。
 * 排行榜和搜索都是同一套卡片，只是数据源不同。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryScreen(
    vm: DiscoveryViewModel,
    onPlayDrama: (Int) -> Unit,
    onOpenFeed: () -> Unit,
    onOpenRecommend: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) { vm.start() }

    var showRank by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var mark by remember { mutableStateOf(DramaHistory.load(context)) }

    // 从播放页回来时刷新「继续播放」。Activity 用 singleTop 起，ON_RESUME 足够。
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) mark = DramaHistory.load(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showRank) {
        RankScreen(vm = vm, onBack = { showRank = false }, onPlayDrama = onPlayDrama)
        BackHandler { showRank = false }
        return
    }

    if (searchOpen) {
        SearchScreen(
            vm = vm,
            onBack = { searchOpen = false; vm.onSearchQuery("") },
            onPlayDrama = onPlayDrama,
        )
        BackHandler { searchOpen = false; vm.onSearchQuery("") }
        return
    }

    Column(Modifier.fillMaxSize().background(PageBg).statusBarsPadding()) {
        TopBar(
            onOpenRank = { showRank = true; vm.loadRanking(force = true) },
            onOpenSearch = { searchOpen = true },
        )
        ChipRow(
            filterActive = vm.filter.active,
            onFilter = { showFilter = true },
            onRank = { showRank = true; vm.loadRanking(force = true) },
            onNew = { vm.loadNew() },
            sort = vm.filter.sort,
        )
        DiscoveryGrid(
            vm = vm,
            mark = mark,
            onPlayDrama = onPlayDrama,
            modifier = Modifier.weight(1f),
        )
        BottomBar(
            onOpenFeed = onOpenFeed,
            onOpenRecommend = onOpenRecommend,
            onOpenSettings = onOpenSettings,
        )
    }

    if (showFilter) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilter = false },
            sheetState = sheetState,
            containerColor = Color.White,
        ) {
            FilterPanel(
                current = vm.filter,
                groups = vm.tagGroups,
                onConfirm = { next ->
                    vm.applyFilter(next)
                    showFilter = false
                },
            )
        }
        BackHandler { showFilter = false }
    }
}

/* ---------------------------------- 顶部 ---------------------------------- */

@Composable
private fun TopBar(onOpenRank: () -> Unit, onOpenSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("找剧", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.width(3.dp))
        Box(Modifier.width(16.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Ink))
        Spacer(Modifier.width(18.dp))
        Text(
            "排行榜",
            color = Sub,
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenRank() }.padding(vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .clickable { onOpenSearch() },
            contentAlignment = Alignment.Center,
        ) {
            Text("⌕", color = Ink, fontSize = 20.sp)
        }
    }
}

@Composable
private fun ChipRow(
    filterActive: Boolean,
    sort: String,
    onFilter: () -> Unit,
    onRank: () -> Unit,
    onNew: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EntryChip(
            icon = "▼",
            iconColor = Color(0xFFA78BFA),
            label = if (filterActive) "已筛选" else "筛选",
            highlight = filterActive,
            modifier = Modifier.weight(1f),
            onClick = onFilter,
        )
        EntryChip(
            icon = "♨",
            iconColor = Color(0xFFFF8A3D),
            label = "排行榜",
            modifier = Modifier.weight(1f),
            onClick = onRank,
        )
        EntryChip(
            icon = "▶",
            iconColor = Color(0xFF14C7B8),
            label = "新剧",
            highlight = sort == DramaFeedViewModel.SORT_NEW,
            modifier = Modifier.weight(1f),
            onClick = onNew,
        )
        EntryChip(
            icon = "▦",
            iconColor = Color(0xFFFFC53D),
            label = "预约",
            enabled = false,
            modifier = Modifier.weight(1f),
            onClick = {},
        )
    }
}

@Composable
private fun EntryChip(
    icon: String,
    iconColor: Color,
    label: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlight) Accent.copy(alpha = 0.10f) else CardBg)
            .clickable(enabled = enabled) { onClick() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(16.dp).clip(RoundedCornerShape(4.dp))
                .background(iconColor.copy(alpha = if (enabled) 1f else 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(icon, color = Color.White, fontSize = 9.sp)
        }
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            color = if (!enabled) Color(0xFFBDBDC4) else if (highlight) Accent else Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/* ---------------------------------- 瀑布流 ---------------------------------- */

@Composable
private fun DiscoveryGrid(
    vm: DiscoveryViewModel,
    mark: WatchMark?,
    onPlayDrama: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyStaggeredGridState()

    LaunchedEffect(state, vm.items.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (last >= vm.items.size - 4) vm.loadMore()
            }
    }

    if (vm.items.isEmpty() && vm.loading) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
                Spacer(Modifier.height(12.dp))
                Text("正在加载", color = Sub, fontSize = 13.sp)
            }
        }
        return
    }

    if (vm.items.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(vm.error ?: "没有符合条件的剧", color = Sub, fontSize = 14.sp)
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
        return
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 14.dp,
    ) {
        if (mark != null) {
            item(span = StaggeredGridItemSpan.FullLine, key = "continue") {
                ContinueCard(mark = mark, onClick = { onPlayDrama(mark.dramaId) })
            }
        }
        items(vm.items, key = { it.id }) { drama ->
            DramaCard(drama = drama, onClick = { onPlayDrama(drama.id) })
        }
        if (vm.loading) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    Text("加载中…", color = Sub, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(mark: WatchMark, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .clickable { onClick() }
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DramaCover(
                url = mark.cover,
                title = mark.title,
                modifier = Modifier.size(width = 44.dp, height = 58.dp).clip(RoundedCornerShape(6.dp)),
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    mark.title,
                    color = Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "已看到 ${mark.ep}/${mark.total} 集",
                    color = Sub,
                    fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .clickable { onClick() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("▶", color = Color(0xFFFF6A00), fontSize = 11.sp)
            Spacer(Modifier.width(6.dp))
            Text("继续播放", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DramaCard(drama: Drama, onClick: () -> Unit) {
    Column(Modifier.clickable { onClick() }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFEDEDF0)),
        ) {
            DramaCover(
                url = drama.cover,
                title = drama.title,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.58f)),
                        ),
                    ),
            )
            val badge = when {
                drama.hot >= 20_000_000L -> "爆剧" to Color(0xFFFF3B30)
                drama.isFresh -> "新剧" to Color(0xFF00C08B)
                else -> null
            }
            if (badge != null) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .background(badge.second)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(badge.first, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                "🔥 ${formatHot(drama.hot)}热度",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 8.dp),
            )
        }
        Text(
            drama.title,
            color = Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 9.dp),
        )
        if (drama.tags.isNotEmpty()) {
            Row(
                Modifier.padding(top = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                drama.tags.take(3).forEach { tag ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TagBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(tag, color = Sub, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/* ---------------------------------- 底部导航 ---------------------------------- */

@Composable
private fun BottomBar(
    onOpenFeed: () -> Unit,
    onOpenRecommend: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(Color.White)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "推荐",
            color = Sub,
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenRecommend() }.padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Text("找剧", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            "剧场",
            color = Sub,
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenFeed() }.padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Text(
            "我的",
            color = Sub,
            fontSize = 15.sp,
            modifier = Modifier.clickable { onOpenSettings() }.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/* ---------------------------------- 筛选面板 ---------------------------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterPanel(
    current: DramaFilter,
    groups: List<TagGroup>,
    onConfirm: (DramaFilter) -> Unit,
) {
    var tags by remember { mutableStateOf(current.tags) }
    var status by remember { mutableStateOf(current.status) }
    var sort by remember { mutableStateOf(current.sort) }

    // 题材 40 多个，面板必须让中间可滚、底部按钮钉住，否则"确定"被顶到屏幕外，点了卡片像没反应。
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("筛选", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (tags.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("已选 ${tags.size} 个题材", color = Accent, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "重置",
                color = Sub,
                fontSize = 14.sp,
                modifier = Modifier.clickable {
                    tags = emptySet()
                    status = DramaStatusFilter.ALL
                    sort = DramaFeedViewModel.SORT_HOT
                }.padding(6.dp),
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            if (groups.isEmpty()) {
                Text("题材加载中…", color = Sub, fontSize = 13.sp)
            }
            groups.forEach { group ->
                Text(group.name, color = Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    group.tags.forEach { tag ->
                        SelectChip(
                            text = tag,
                            selected = tag in tags,
                            onClick = { tags = if (tag in tags) tags - tag else tags + tag },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            Text("状态", color = Sub, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DramaStatusFilter.entries.forEach { value ->
                    SelectChip(
                        text = value.label,
                        selected = status == value,
                        onClick = { status = value },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("排序", color = Sub, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectChip("最热", sort == DramaFeedViewModel.SORT_HOT) { sort = DramaFeedViewModel.SORT_HOT }
                SelectChip("最新", sort == DramaFeedViewModel.SORT_NEW) { sort = DramaFeedViewModel.SORT_NEW }
                SelectChip("收藏", sort == DramaFeedViewModel.SORT_COLLECT) { sort = DramaFeedViewModel.SORT_COLLECT }
            }
            Spacer(Modifier.height(16.dp))
        }

        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 20.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(Accent)
                .clickable { onConfirm(DramaFilter(tags = tags, status = status, sort = sort)) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (tags.isEmpty()) "查看全部" else "查看结果 · ${tags.size} 个题材",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Accent else CardBg)
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) Accent else Color.Transparent,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text,
            color = if (selected) Color.White else Ink,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/* ---------------------------------- 排行榜 ---------------------------------- */

@Composable
private fun RankScreen(
    vm: DiscoveryViewModel,
    onBack: () -> Unit,
    onPlayDrama: (Int) -> Unit,
) {
    LaunchedEffect(Unit) { vm.loadRanking() }
    Column(Modifier.fillMaxSize().background(PageBg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", color = Ink, fontSize = 26.sp, modifier = Modifier.clickable { onBack() }.padding(end = 8.dp))
            Text("排行榜", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(10.dp))
            Text("按热度排序", color = Sub, fontSize = 12.sp)
        }
        if (vm.ranking.isEmpty() && vm.rankingLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            }
            return
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            items(vm.ranking.size) { index ->
                val drama = vm.ranking[index]
                RankRow(rank = index + 1, drama = drama, onClick = { onPlayDrama(drama.id) })
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, drama: Drama, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rank.toString(),
            color = when (rank) {
                1 -> Color(0xFFFFB300)
                2 -> Color(0xFFA9B4C2)
                3 -> Color(0xFFCE8B4E)
                else -> Sub
            },
            fontSize = if (rank <= 3) 19.sp else 15.sp,
            fontWeight = if (rank <= 3) FontWeight.ExtraBold else FontWeight.Normal,
            modifier = Modifier.widthIn(min = 26.dp),
        )
        DramaCover(
            url = drama.cover,
            title = drama.title,
            modifier = Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                drama.title,
                color = Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                "${drama.episodeTotal} 集 · ${if (drama.finished) "已完结" else "连载中"}",
                color = Sub,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "🔥 ${formatHot(drama.hot)}热度",
                color = Color(0xFFFF6A00),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/* ---------------------------------- 搜索 ---------------------------------- */

@Composable
private fun SearchScreen(
    vm: DiscoveryViewModel,
    onBack: () -> Unit,
    onPlayDrama: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(PageBg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", color = Ink, fontSize = 26.sp, modifier = Modifier.clickable { onBack() }.padding(end = 8.dp))
            Row(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(CardBg)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(1.dp).height(18.dp).background(if (vm.searchQuery.isEmpty()) Sub else Ink))
                BasicTextField(
                    value = vm.searchQuery,
                    onValueChange = { vm.onSearchQuery(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = Ink, fontSize = 14.sp),
                    modifier = Modifier.weight(1f),
                )
                if (vm.searchQuery.isEmpty()) {
                    Text("搜剧名、题材、演员", color = Sub, fontSize = 14.sp)
                }
            }
        }
        if (vm.searching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            }
            return
        }
        if (vm.searchResults.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (vm.searchQuery.isBlank()) "输入关键词开始找剧" else "没搜到相关短剧",
                    color = Sub,
                    fontSize = 13.sp,
                )
            }
            return
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 14.dp,
        ) {
            items(vm.searchResults, key = { it.id }) { drama ->
                DramaCard(drama = drama, onClick = { onPlayDrama(drama.id) })
            }
        }
    }
}

private fun formatHot(value: Long): String = when {
    value >= 100_000_000L -> String.format("%.1f亿", value / 100_000_000.0)
    value >= 10_000L -> String.format("%.0f万", value / 10_000.0)
    else -> value.toString()
}