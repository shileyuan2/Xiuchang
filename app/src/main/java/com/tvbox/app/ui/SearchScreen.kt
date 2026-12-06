package com.tvbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.tvbox.app.ui.components.ErrorState
import com.tvbox.app.ui.components.LoadingState
import com.tvbox.app.ui.components.MoviePosterCard
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.components.tvFocusScale
import com.tvbox.app.ui.theme.TvColors
import com.tvbox.app.data.SearchHistoryStore
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.PinyinIndex
import com.tvbox.app.ui.theme.TvLayout

@Composable
fun SearchScreen(
    state: TvBoxUiState,
    actions: TvBoxViewModel,
) {
    val grid = rememberLazyGridState()
    val returnFocus = rememberReturnFocus()
    val searchButtonFocus = remember { FocusRequester() }
    LaunchedEffect(state.searchResults) {
        if (state.searchResults.isNotEmpty()) {
            PinyinIndex.remember(state.searchResults.map { it.name })
        }
    }
    // 手机端才有搜索历史：落盘保留，电视端不展示也不记录，规则分开。
    val context = LocalContext.current
    val mobile = remember { context.detectDeviceMode() == DeviceMode.Mobile }
    val historyStore = remember { if (mobile) SearchHistoryStore(context) else null }
    var searchHistory by remember { mutableStateOf(historyStore?.queries().orEmpty()) }
    var savedQuery by rememberSaveable { mutableStateOf(state.searchQuery) }
    var fieldValue by remember { mutableStateOf(queryFieldValue(state.searchQuery)) }
    val runSearch = {
        val keyword = fieldValue.text.trim()
        if (keyword.isNotEmpty() && historyStore != null) {
            searchHistory = historyStore.record(keyword)
        }
        actions.updateSearchQuery(fieldValue.text)
        actions.submitSearch()
    }

    LaunchedEffect(state.searchQuery) {
        if (fieldValue.text != state.searchQuery) {
            fieldValue = queryFieldValue(state.searchQuery)
        }
        if (savedQuery != state.searchQuery) {
            returnFocus.reset()
            grid.scrollToItem(0)
            savedQuery = state.searchQuery
        }
    }
    RestoreGridFocus(returnFocus, grid, state.searchResults.mapIndexed { index, item -> "${item.apiLineId}:${item.id}" to index })
    PageSurface { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                text = "搜索",
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = fieldValue,
                    onValueChange = {
                        fieldValue = it
                        actions.updateSearchQuery(it.text)
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("影片名称") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                )
                SearchActionButton(
                    text = if (state.searchLoading) "搜索中" else "搜索",
                    onClick = runSearch,
                    enabled = !state.searchLoading,
                    modifier = Modifier.focusRequester(searchButtonFocus),
                )
                SearchActionButton(text = "返回", onClick = actions::goBack)
            }
            if (searchHistory.isNotEmpty() && fieldValue.text.isBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(
                        text = "最近搜索",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    searchHistory.forEach { keyword ->
                        Surface(
                            onClick = {
                                fieldValue = queryFieldValue(keyword)
                                searchHistory = historyStore?.record(keyword) ?: searchHistory
                                actions.updateSearchQuery(keyword)
                                actions.submitSearch()
                            },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = keyword,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            val searchProgress = state.searchTotalSources.takeIf { it > 0 }?.let { total ->
                buildString {
                    append("已完成 ${state.searchCompletedSources}/$total 条线路 · 找到 ${state.searchResults.size} 个结果")
                    if (state.searchFailedSources > 0) append(" · ${state.searchFailedSources} 条请求失败")
                }
            }
            when {
                state.searchLoading && state.searchResults.isEmpty() -> LoadingState(
                    text = searchProgress ?: "正在搜索多个影视来源",
                )
                state.searchError != null && state.searchResults.isEmpty() -> ErrorState(
                    message = state.searchError,
                    onRetry = actions::retrySearch,
                )
                else -> Column(modifier = Modifier.fillMaxSize()) {
                    searchProgress?.let { progress ->
                        Text(
                            text = progress,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        // 手机竖屏一行固定两张，别让一张海报占满整行。
                        val narrow = maxWidth < 480.dp
                        LazyVerticalGrid(
                            columns = if (narrow) GridCells.Fixed(2) else GridCells.Adaptive(minSize = TvLayout.PosterGridMinWidth),
                            state = grid,
                            contentPadding = PaddingValues(bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 18.dp),
                            verticalArrangement = Arrangement.spacedBy(if (narrow) 14.dp else 22.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.searchResults, key = { "${it.apiLineId}-${it.id}" }) { movie ->
                                MoviePosterCard(
                                    movie = movie,
                                    onClick = {
                                        returnFocus.mark("${movie.apiLineId}:${movie.id}", state.searchResults.indexOf(movie))
                                        actions.openDetail(movie.id, movie.apiLineId)
                                    },
                                    modifier = returnFocus.modifier("${movie.apiLineId}:${movie.id}", state.searchResults.indexOf(movie)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// 搜索页重新进入时，String 版输入框会以 TextRange.Zero 重建内部光标，
// 遥控器只有退格键，光标之后的旧关键词将无法删除；统一用光标在末尾的 TextFieldValue，
// 每次进入组合都从 searchQuery 重建，光标位置不落盘恢复。
private fun queryFieldValue(query: String): TextFieldValue =
    TextFieldValue(query, TextRange(query.length))

@Composable
private fun SearchActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .tvFocusScale(
                shape = shape,
                focusedBorder = TvColors.FocusRing,
            )
            .onFocusChanged { focused = enabled && (it.isFocused || it.hasFocus) },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            focusedElevation = 10.dp,
        ),
    ) {
        Text(
            text = text,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/**
 * 拼音联想候选。做成大尺寸、可聚焦的胶囊，遥控器按左右即可切换。
 */
@Composable
private fun PinyinSuggestionChip(name: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) MaterialTheme.colorScheme.primary else TvColors.SurfaceRaised
    val fg = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        modifier = Modifier
            .tvFocusScale(RoundedCornerShape(50))
            .background(bg, RoundedCornerShape(50))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(name, color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
    }
}
