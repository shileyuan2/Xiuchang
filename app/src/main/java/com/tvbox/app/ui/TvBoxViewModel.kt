package com.tvbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tvbox.app.data.AppUpdateRepository
import com.tvbox.app.data.AppSettingsRepository
import com.tvbox.app.BuildConfig
import com.tvbox.app.data.DefaultMovieRepository
import com.tvbox.app.data.DefaultLiveRepository
import com.tvbox.app.data.DefaultDoubanHotRepository
import com.tvbox.app.data.DoubanHotRepository
import com.tvbox.app.data.HistoryRepository
import com.tvbox.app.data.LiveRepository
import com.tvbox.app.data.MovieRepository
import com.tvbox.app.data.VideoSourceCatalogRepository
import com.tvbox.app.data.MovieDetailUpdate
import com.tvbox.app.data.PlaybackHealthRepository
import com.tvbox.app.data.PhoneFormServer
import com.tvbox.app.data.PhoneFormSubmission
import com.tvbox.app.data.normalizeTvSubscriptionUrl
import com.tvbox.app.data.tvSourcePhoneForm
import com.tvbox.app.data.videoApiConfigServer
import com.tvbox.app.data.getHomeCategoriesOrNull
import com.tvbox.app.data.loadAvailableHomeCatalog
import com.tvbox.app.data.probeHomeSources
import com.tvbox.app.domain.AiModelConfig
import com.tvbox.app.domain.AppUpdate
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.introSkipKey
import com.tvbox.app.domain.withIntroSkipOverride
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.AiProviders
import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.domain.CustomTvSource
import com.tvbox.app.domain.DoubanHotItem
import com.tvbox.app.domain.LiveChannel
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.PlaybackAgent
import com.tvbox.app.domain.PlaybackAgentDecision
import com.tvbox.app.domain.PlaybackHealthSnapshot
import com.tvbox.app.domain.PlaybackIssueType
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.TvTheme
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.domain.TvSourceSettings
import com.tvbox.app.domain.findBestTitleMatchIndex
import com.tvbox.app.domain.playbackHealthKey
import com.tvbox.app.domain.resumeEpisodeIndex
import com.tvbox.app.domain.toApiLines
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

enum class TvScreen {
    Home,
    History,
    Search,
    Detail,
    Player,
    Live,
    Settings,
}

enum class HomeFeedMode {
    DoubanHot,
    Catalog,
}

data class HistoryResumeState(
    val item: WatchHistoryItem,
    val searching: Boolean = true,
    val recoveryEnabled: Boolean = true,
    val failedUrls: Set<String> = emptySet(),
    val failurePositionMs: Long? = null,
)

data class TvBoxUiState(
    val screen: TvScreen = TvScreen.Home,
    val settingsReturnScreen: TvScreen = TvScreen.Home,
    val apiLines: List<ApiLine> = emptyList(),
    val selectedApiLineId: String = "",
    val homeSourcePicker: HomeSourcePickerState? = null,
    val customSourceManagerVisible: Boolean = false,
    val confluxManagerVisible: Boolean = false,
    val confluxPackages: List<com.tvbox.app.conflux.ConfluxPackage> = emptyList(),
    val confluxBusy: Boolean = false,
    val confluxMessage: String? = null,
    val confluxImportRequested: Boolean = false,
    val categories: List<Category> = emptyList(),
    val homeFeedMode: HomeFeedMode = HomeFeedMode.DoubanHot,
    val selectedParentCategoryId: Int? = null,
    val selectedCategoryId: Int? = null,
    val movies: List<Movie> = emptyList(),
    val doubanHotMovies: List<DoubanHotItem> = emptyList(),
    val doubanHotFallbackActive: Boolean = false,
    val homeNotice: String? = null,
    val resolvingDoubanHotId: String? = null,
    val page: Int = 1,
    val pageCount: Int = 1,
    val total: Int = 0,
    val homeLoading: Boolean = false,
    val loadingMore: Boolean = false,
    val homeError: String? = null,
    val homeLoadMoreFailed: Boolean = false,
    val historyItems: List<WatchHistoryItem> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<Movie> = emptyList(),
    val searchLoading: Boolean = false,
    val searchError: String? = null,
    val searchCompletedSources: Int = 0,
    val searchTotalSources: Int = 0,
    val searchFailedSources: Int = 0,
    val detailMovie: Movie? = null,
    val historyResume: HistoryResumeState? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val detailCompletedSources: Int = 0,
    val detailTotalSources: Int = 0,
    val detailReturnScreen: TvScreen = TvScreen.Home,
    val selectedSourceIndex: Int = 0,
    val selectedEpisodeIndex: Int = 0,
    val playerSourceIndex: Int = 0,
    val playerEpisodeIndex: Int = 0,
    val playerStartPositionMs: Long = 0L,
    val playerCanSkipIntro: Boolean = false,
    // 所有影片、所有设备默认 2 倍速，进播放器即生效；播放中仍可随时切换。
    val playerSpeed: Float = 2f,
    val playerPlayWhenReady: Boolean = true,
    val liveChannels: List<LiveChannel> = emptyList(),
    val liveChannelIndex: Int = 0,
    val liveLineIndex: Int = 0,
    val liveLoading: Boolean = false,
    val liveError: String? = null,
    val availableUpdate: AppUpdate? = null,
    val updateDialogVisible: Boolean = false,
    val updateChecking: Boolean = false,
    val updateDownloading: Boolean = false,
    val updateDownloadProgress: Int? = null,
    val updateDownloadedApkPath: String? = null,
    val updateAutoInstallPath: String? = null,
    val updateAwaitingInstallPermission: Boolean = false,
    val updateExporting: Boolean = false,
    val updateExportMessage: String? = null,
    val updateError: String? = null,
    val updateNotice: String? = null,
    val appSettings: AppSettings = AppSettings(),
    val tvSourceEditor: TvSourceEditorState? = null,
    val videoApiConfigDialogVisible: Boolean = false,
    val videoApiConfigServerUrl: String? = null,
    val videoApiConfigServerUrls: List<String> = emptyList(),
    val videoApiConfigServerError: String? = null,
    val videoApiConfigSavedMessage: String? = null,
    val videoApiImportRequested: Boolean = false,
    val appSettingsLoaded: Boolean = false,
    val playbackHealth: PlaybackHealthSnapshot = PlaybackHealthSnapshot(),
) {
    val canLoadMore: Boolean
        get() = page < pageCount && homeError == null && !homeLoading && !loadingMore

    val isShowingDoubanHot: Boolean
        get() = homeFeedMode == HomeFeedMode.DoubanHot && !doubanHotFallbackActive

    val homeItemCount: Int
        get() = if (isShowingDoubanHot) doubanHotMovies.size else movies.size

    val selectedApiLine: ApiLine?
        get() = apiLines.firstOrNull { it.id == selectedApiLineId }

    val preferredHomeApiLine: ApiLine?
        get() = apiLines.firstOrNull { it.id == appSettings.homeApiLineId }
}

class TvBoxViewModel(
    private val repository: MovieRepository = DefaultMovieRepository(),
    /** 启动时按设备类型判定：手机/平板进手机模式，电视保持电视模式。 */
    private val initialDeviceMode: DeviceMode = DeviceMode.Television,
    private val doubanHotRepository: DoubanHotRepository = DefaultDoubanHotRepository(),
    private val liveRepository: LiveRepository = DefaultLiveRepository(),
    private val appUpdateRepository: AppUpdateRepository = DefaultAppUpdateRepositoryPlaceholder(),
    private val appSettingsRepository: AppSettingsRepository = DefaultAppSettingsRepositoryPlaceholder(),
    private val videoSourceCatalogRepository: VideoSourceCatalogRepository? = null,
    private val playbackHealthRepository: PlaybackHealthRepository = DefaultPlaybackHealthRepositoryPlaceholder(),
    private val historyRepository: HistoryRepository,
    private val confluxSource: com.tvbox.app.conflux.ConfluxSource? = null,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow(TvBoxUiState())
    val state: StateFlow<TvBoxUiState> = _state.asStateFlow()

    private var homeJob: Job? = null
    private var homeSourceProbeJob: Job? = null
    private var videoSourceSyncJob: Job? = null
    private var videoSourceSettingsLoaded = false
    private var pendingDefaultVideoSources: List<ApiLine>? = null
    private var doubanHotResolveJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var historyResumeJob: Job? = null
    private var retryDetailRequest: (() -> Unit)? = null
    private var liveJob: Job? = null
    private var tvSourcePreviewJob: Job? = null
    private var activeTvSourceForm: PhoneFormServer? = null
    private var activeVideoConfigServer: PhoneFormServer? = null
    private val historyWriteMutex = Mutex()
    private var updateJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var updateInstallStateJob: Job? = null
    private var settingsWriteJob: Job? = null
    private val playbackAgent = PlaybackAgent()

    init {
        restorePendingUpdateDownload()
        checkForUpdateOnLaunch()
        val defaultApiLineId = repository.apiLines.firstOrNull()?.id.orEmpty()
        _state.update {
            it.copy(
                apiLines = repository.apiLines,
                selectedApiLineId = defaultApiLineId,
            )
        }
        viewModelScope.launch {
            val settings = runCatching { appSettingsRepository.getSettings() }
                .getOrDefault(AppSettings())
                .copy(deviceMode = initialDeviceMode)
            videoSourceCatalogRepository?.loadCachedSources()?.let(repository::replaceDefaultApiLines)
            repository.updateCustomApiLines(settings.customVideoApiLines.toApiLines())
            applyDisabledApiLines(settings)
            val availableApiLines = repository.apiLines.filterBySourceSwitches(settings)
            val selectedApiLineId = settings.homeApiLineId
                .takeIf { apiLineId -> availableApiLines.any { it.id == apiLineId } }
                ?: availableApiLines.firstOrNull()?.id.orEmpty()
            val playbackHealth = runCatching { playbackHealthRepository.getSnapshot() }
                .getOrDefault(PlaybackHealthSnapshot())
            _state.update {
                it.copy(
                    apiLines = availableApiLines,
                    selectedApiLineId = selectedApiLineId,
                    appSettings = settings,
                    appSettingsLoaded = true,
                    playbackHealth = playbackHealth,
                )
            }
            if (_state.value.screen == TvScreen.Live) loadLiveChannels()
            loadHistory()
            videoSourceSettingsLoaded = true
            syncVideoSources()
            if (settings.homeSourcePromptHandled) {
                refreshHome()
            } else {
                _state.update { it.copy(homeSourcePicker = HomeSourcePickerState(onboarding = true)) }
                startHomeSourceProbe()
            }
        }
    }

    fun syncVideoSources() {
        val catalog = videoSourceCatalogRepository ?: return
        if (!videoSourceSettingsLoaded || videoSourceSyncJob?.isActive == true) return
        videoSourceSyncJob = viewModelScope.launch {
            try {
                catalog.refreshSources()?.let { pendingDefaultVideoSources = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A network or verification failure leaves the active list intact.
            }
        }
    }

    // Apply only at navigation or refresh boundaries so a scan or playback keeps its source set.
    private fun applyPendingVideoSources(): Boolean {
        val pending = pendingDefaultVideoSources ?: return false
        val state = _state.value
        if (state.homeSourcePicker != null) return false
        pendingDefaultVideoSources = null
        repository.replaceDefaultApiLines(pending)
        val lines = repository.apiLines.filterBySourceSwitches(state.appSettings)
        if (lines == state.apiLines) return false
        val active = lines.firstOrNull { it.id == state.selectedApiLineId }
            ?: lines.firstOrNull { it.id == state.appSettings.homeApiLineId }
            ?: lines.firstOrNull()
        val homeChanged = active != state.selectedApiLine
        if (homeChanged) homeJob?.cancel()
        _state.update {
            if (homeChanged) {
                it.copy(
                    apiLines = lines,
                    selectedApiLineId = active?.id.orEmpty(),
                    selectedParentCategoryId = null,
                    selectedCategoryId = null,
                    categories = emptyList(),
                    movies = emptyList(),
                    doubanHotMovies = emptyList(),
                    page = 1,
                    pageCount = 1,
                    total = 0,
                    homeError = null,
                    homeNotice = null,
                )
            } else it.copy(apiLines = lines)
        }
        return homeChanged
    }

    fun refreshHome(forceRefresh: Boolean = false) {
        if (_state.value.screen == TvScreen.Home) applyPendingVideoSources()
        _state.update { state ->
            if (state.homeFeedMode == HomeFeedMode.DoubanHot) {
                state.copy(doubanHotFallbackActive = false, homeNotice = null)
            } else {
                state
            }
        }
        loadHomePage(reset = true, forceRefresh = forceRefresh)
    }

    fun selectDoubanHot() {
        val current = _state.value
        if (current.isShowingDoubanHot && current.doubanHotMovies.isNotEmpty()) return
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.DoubanHot,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    fun selectParentCategory(parentCategoryId: Int) {
        val current = _state.value
        if (current.selectedParentCategoryId == parentCategoryId && current.selectedCategoryId == null) return
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.Catalog,
                selectedParentCategoryId = parentCategoryId,
                selectedCategoryId = null,
                movies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    fun selectChildCategory(categoryId: Int) {
        val current = _state.value
        if (current.selectedCategoryId == categoryId) return
        val parentCategoryId = current.categories
            .firstOrNull { it.id == categoryId }
            ?.parentId
            ?.takeIf { it > 0 }
            ?: current.selectedParentCategoryId
        _state.update {
            it.copy(
                homeFeedMode = HomeFeedMode.Catalog,
                selectedParentCategoryId = parentCategoryId,
                selectedCategoryId = categoryId,
                movies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
            )
        }
        loadHomePage(reset = true)
    }

    fun selectApiLine(apiLineId: String) {
        updateHomeApiLine(apiLineId)
    }

    fun openCustomSourceManager() {
        _state.update { it.copy(customSourceManagerVisible = true) }
    }

    fun closeCustomSourceManager() {
        _state.update { it.copy(customSourceManagerVisible = false) }
    }

    // ---- Conflux 扩展源管理 ----

    fun openConfluxManager() {
        _state.update { it.copy(confluxManagerVisible = true, confluxPackages = confluxSource?.packages().orEmpty()) }
    }

    fun closeConfluxManager() {
        _state.update { it.copy(confluxManagerVisible = false, confluxMessage = null, confluxBusy = false) }
    }

    fun requestConfluxImportFile() {
        _state.update { it.copy(confluxImportRequested = true) }
    }

    fun consumeConfluxImportRequest() {
        _state.update { it.copy(confluxImportRequested = false) }
    }

    fun installConfluxFromText(raw: String) {
        val source = confluxSource ?: return
        viewModelScope.launch {
            _state.update { it.copy(confluxBusy = true, confluxMessage = "正在识别订阅…") }
            val parsed = withContext(Dispatchers.IO) { com.tvbox.app.data.SubscriptionParser.parse(raw) }
            when {
                parsed.confluxJson != null -> {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            source.installJson(parsed.confluxJson) { step ->
                                _state.update { it.copy(confluxMessage = step) }
                            }
                        }.getOrElse { 0 to (it.message ?: "安装失败") }
                    }
                    finishConfluxInstall(result.first, result.second)
                }
                parsed.cmsSources.isNotEmpty() -> {
                    val error = addCmsSourcesFromSubscription(parsed.cmsSources)
                    _state.update {
                        it.copy(
                            confluxBusy = false,
                            confluxPackages = confluxSource?.packages().orEmpty(),
                            confluxMessage = error ?: "这是影视仓/CMS 订阅，已作为自定义数据源加入 ${parsed.cmsSources.size} 条",
                        )
                    }
                }
                parsed.nestedUrls.isNotEmpty() -> installNestedSubscriptions(parsed.nestedUrls)
                else -> _state.update {
                    it.copy(confluxBusy = false, confluxMessage = com.tvbox.app.data.SubscriptionParser.summarize(parsed))
                }
            }
        }
    }

    private suspend fun installNestedSubscriptions(urls: List<String>) {
        val source = confluxSource ?: return
        _state.update { it.copy(confluxBusy = true, confluxMessage = "订阅里有 ${urls.size} 个子订阅，正在逐个读取…") }
        var added = 0
        var failed = ""
        withContext(Dispatchers.IO) {
            urls.take(8).forEachIndexed { index, url ->
                _state.update { it.copy(confluxMessage = "读取第 ${index + 1}/${minOf(urls.size, 8)} 个子订阅…") }
                val text = runCatching { source.fetchText(url) }.getOrNull()
                if (text == null) {
                    if (failed.isEmpty()) failed = "有子订阅打不开"
                    return@forEachIndexed
                }
                val parsed = com.tvbox.app.data.SubscriptionParser.parse(text)
                if (parsed.confluxJson != null) {
                    val result = runCatching {
                        source.installJson(parsed.confluxJson) { }
                    }.getOrElse { 0 to null }
                    added += result.first
                } else if (parsed.cmsSources.isNotEmpty()) {
                    addCmsSourcesFromSubscription(parsed.cmsSources)
                    added += parsed.cmsSources.size
                }
            }
        }
        _state.update {
            it.copy(
                confluxBusy = false,
                confluxPackages = confluxSource?.packages().orEmpty(),
                confluxMessage = if (added > 0) "子订阅已导入 $added 条" else (failed.ifBlank { "子订阅里没有可用内容" }),
            )
        }
        refreshApiLinesAfterConfluxChange()
    }

    /** 影视仓那种 sites 配置：直接变成自定义 CMS 源，自动去重。 */
    private fun addCmsSourcesFromSubscription(entries: List<Pair<String, String>>): String? {
        val text = entries.joinToString("\n") { (name, url) -> if (name.isBlank()) url else "$name,$url" }
        return importVideoApisFromText(text)
    }

    fun installConfluxFromUrl(url: String) {
        val source = confluxSource ?: return
        if (url.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(confluxBusy = true, confluxMessage = "正在读取订阅…") }
            val fetched = withContext(Dispatchers.IO) {
                runCatching { source.fetchText(url.trim()) }
            }
            val text = fetched.getOrNull()
            if (text.isNullOrBlank()) {
                _state.update {
                    it.copy(
                        confluxBusy = false,
                        confluxMessage = "订阅地址打不开：${fetched.exceptionOrNull()?.message?.take(60) ?: "网络错误"}",
                    )
                }
                return@launch
            }
            installConfluxFromText(text)
        }
    }

    private fun finishConfluxInstall(success: Int, error: String?) {
        val message = when {
            success > 0 && error == null -> "已安装 $success 个扩展"
            success > 0 -> "已安装 $success 个，另有失败：$error"
            else -> error ?: "没有安装任何扩展"
        }
        _state.update {
            it.copy(
                confluxBusy = false,
                confluxMessage = message,
                confluxPackages = confluxSource?.packages().orEmpty(),
            )
        }
        refreshApiLinesAfterConfluxChange()
    }

    fun setConfluxPackageEnabled(packageId: String, enabled: Boolean) {
        confluxSource?.setPackageEnabled(packageId, enabled)
        _state.update { it.copy(confluxPackages = confluxSource?.packages().orEmpty()) }
        refreshApiLinesAfterConfluxChange()
    }

    fun removeConfluxPackage(packageId: String) {
        confluxSource?.removePackage(packageId)
        _state.update { it.copy(confluxPackages = confluxSource?.packages().orEmpty()) }
        refreshApiLinesAfterConfluxChange()
    }

    private fun refreshApiLinesAfterConfluxChange() {
        val settings = _state.value.appSettings
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val keep = _state.value.selectedApiLineId.takeIf { id -> visible.any { it.id == id } }
        val next = keep ?: visible.firstOrNull()?.id.orEmpty()
        val changed = next != _state.value.selectedApiLineId
        _state.update {
            it.copy(
                apiLines = visible,
                selectedApiLineId = next,
                categories = if (changed) emptyList() else it.categories,
                movies = if (changed) emptyList() else it.movies,
            )
        }
    }

    /** 删除一条扫码/文件加进来的自定义视频源，删掉首页与搜索都不再出现。 */
    fun removeCustomVideoApiLine(id: String) {
        val current = _state.value
        val remaining = current.appSettings.customVideoApiLines.filterNot { it.id == id }
        if (remaining.size == current.appSettings.customVideoApiLines.size) return
        val settings = current.appSettings.copy(
            customVideoApiLines = remaining,
            homeApiLineId = if (current.appSettings.homeApiLineId == id) "" else current.appSettings.homeApiLineId,
        )
        saveSettings(settings)
        repository.updateCustomApiLines(settings.customVideoApiLines.toApiLines())
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val nextSelected = current.selectedApiLineId.takeIf { lineId -> visible.any { it.id == lineId } }
            ?: visible.firstOrNull()?.id.orEmpty()
        val nextHome = settings.homeApiLineId.takeIf { lineId -> visible.any { it.id == lineId } }
            ?: nextSelected
        val finalSettings = settings.copy(homeApiLineId = nextHome)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                appSettings = finalSettings,
                apiLines = visible,
                selectedApiLineId = nextSelected,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categories = emptyList(),
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
                videoApiConfigSavedMessage = "已删除 1 个视频源，剩 ${remaining.size} 个",
            )
        }
        refreshHome()
    }

    /** 一键清空所有自定义视频源，只保留内置源。 */
    fun clearCustomVideoApiLines() {
        val current = _state.value
        if (current.appSettings.customVideoApiLines.isEmpty()) return
        val removed = current.appSettings.customVideoApiLines.size
        val settings = current.appSettings.copy(
            customVideoApiLines = emptyList(),
            homeApiLineId = "",
        )
        saveSettings(settings)
        repository.updateCustomApiLines(emptyList())
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val nextSelected = visible.firstOrNull()?.id.orEmpty()
        val finalSettings = settings.copy(homeApiLineId = nextSelected)
        saveSettings(finalSettings)
        _state.update {
            it.copy(
                appSettings = finalSettings,
                apiLines = visible,
                selectedApiLineId = nextSelected,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categories = emptyList(),
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
                videoApiConfigSavedMessage = "已清空 $removed 个自定义视频源",
            )
        }
        refreshHome()
    }

    fun openHomeSourcePicker() {
        if (_state.value.homeSourcePicker != null) return
        if (applyPendingVideoSources()) refreshHome()
        _state.update { it.copy(homeSourcePicker = HomeSourcePickerState(onboarding = false)) }
    }

    fun startHomeSourceProbe() {
        val picker = _state.value.homeSourcePicker ?: return
        if (picker.testing) return
        val lines = _state.value.apiLines.distinctBy { it.id }
        _state.update {
            it.copy(homeSourcePicker = picker.copy(testing = true, tested = false, probes = emptyMap()))
        }
        homeSourceProbeJob = viewModelScope.launch {
            repository.probeHomeSources(lines).collect { result ->
                currentCoroutineContext().ensureActive()
                _state.update { state ->
                    val active = state.homeSourcePicker ?: return@update state
                    state.copy(homeSourcePicker = active.copy(probes = active.probes + (result.apiLineId to result)))
                }
            }
            currentCoroutineContext().ensureActive()
            _state.update { state ->
                state.copy(homeSourcePicker = state.homeSourcePicker?.copy(testing = false, tested = true))
            }
        }
    }

    fun dismissHomeSourcePicker() = finishHomeSourcePicker(null)

    fun selectHomeSource(apiLineId: String) {
        val current = _state.value
        if (current.homeSourcePicker?.testing != false || current.apiLines.none { it.id == apiLineId }) return
        finishHomeSourcePicker(apiLineId)
    }

    private fun finishHomeSourcePicker(apiLineId: String?) {
        val picker = _state.value.homeSourcePicker ?: return
        homeSourceProbeJob?.cancel()
        val current = _state.value
        val nextSettings = current.appSettings.copy(
            homeSourcePromptHandled = current.appSettings.homeSourcePromptHandled || picker.onboarding,
            homeApiLineId = apiLineId ?: current.appSettings.homeApiLineId,
        )
        if (nextSettings != current.appSettings) saveSettings(nextSettings)
        _state.update { it.copy(homeSourcePicker = null, appSettings = nextSettings) }
        if (apiLineId != null) {
            updateHomeApiLine(
                apiLineId,
                forceRefresh = picker.onboarding || apiLineId != current.appSettings.homeApiLineId,
            )
        } else if (picker.onboarding) {
            refreshHome()
        }
    }

    fun updateHomeApiLine(apiLineId: String, forceRefresh: Boolean = false) {
        val current = _state.value
        if (current.apiLines.none { it.id == apiLineId }) return
        if (!forceRefresh && current.appSettings.homeApiLineId == apiLineId && current.selectedApiLineId == apiLineId &&
            current.homeError == null
        ) return
        val settings = current.appSettings.copy(homeApiLineId = apiLineId)
        if (settings != current.appSettings) saveSettings(settings)
        _state.update {
            it.copy(
                appSettings = settings,
                selectedApiLineId = apiLineId,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categories = emptyList(),
                movies = emptyList(),
                doubanHotMovies = emptyList(),
                doubanHotFallbackActive = false,
                homeNotice = null,
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
            )
        }
        refreshHome()
    }

    fun loadNextPage() {
        val current = _state.value
        if (!current.canLoadMore) return
        loadHomePage(reset = false, forceRefresh = current.homeLoadMoreFailed || current.homeNotice != null)
    }

    fun openHome() {
        _state.update {
            it.copy(
                screen = TvScreen.Home,
                detailReturnScreen = TvScreen.Home,
            )
        }
        if (applyPendingVideoSources()) refreshHome()
    }

    fun openSearch() {
        _state.update { it.copy(screen = TvScreen.Search, searchError = null) }
    }

    fun openLive() {
        _state.update { it.copy(screen = TvScreen.Live, liveError = null) }
        if (_state.value.liveChannels.isEmpty()) {
            loadLiveChannels()
        }
    }

    fun openSettings() {
        openSettings(returnTo = TvScreen.Home)
    }

    private fun openSettings(returnTo: TvScreen) {
        _state.update { it.copy(screen = TvScreen.Settings, settingsReturnScreen = returnTo) }
        refreshPlaybackHealth()
    }

    fun refreshLive() {
        loadLiveChannels()
    }

    fun openTvSourceManager() {
        val current = _state.value
        if (!current.appSettingsLoaded) return
        if (current.screen == TvScreen.Live) {
            liveJob?.cancel()
            openSettings(returnTo = TvScreen.Live)
        }
        if (_state.value.screen == TvScreen.Settings) {
            _state.update { it.copy(tvSourceEditor = TvSourceEditorState()) }
        }
    }

    fun setDefaultTvSources(enabled: Boolean) {
        if (!_state.value.appSettingsLoaded) return
        updateTvSourceSettings(_state.value.appSettings.tvSources.copy(useDefaultSources = enabled))
    }

    fun openTvSubscription() {
        updateTvSourceEditor { it.copy(addressActive = true, error = null) }
    }

    fun updateTvSubscriptionAddress(address: String) {
        updateTvSourceEditor { it.copy(address = address.take(2048), error = null) }
    }

    fun previewTvSubscription() {
        val editor = _state.value.tvSourceEditor ?: return
        val url = normalizeTvSubscriptionUrl(editor.address)
        if (url == null) {
            reportTvSourceError("请输入有效的 HTTP(S) 订阅地址。")
            return
        }
        loadTvSourcePreview {
            TvSourceImportPreview(
                name = java.net.URI(url).host ?: "在线订阅",
                subscriptionUrl = url,
                channels = liveRepository.getSubscription(url),
            )
        }
    }

    fun previewLocalTvSource(read: suspend () -> Pair<String, List<LiveChannel>>) {
        if (_state.value.tvSourceEditor == null) return
        closeTvSourceQr()
        updateTvSourceEditor { it.copy(addressActive = false) }
        loadTvSourcePreview {
            val (name, channels) = read()
            TvSourceImportPreview(name, subscriptionUrl = null, channels)
        }
    }

    private fun loadTvSourcePreview(read: suspend () -> TvSourceImportPreview) {
        tvSourcePreviewJob?.cancel()
        updateTvSourceEditor { it.copy(loading = true, error = null, preview = null) }
        tvSourcePreviewJob = viewModelScope.launch {
            try {
                val preview = read()
                currentCoroutineContext().ensureActive()
                updateTvSourceEditor { it.copy(loading = false, preview = preview) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportTvSourceError(
                    if (error is SecurityException) "无法读取文件，请通过系统文件选择器重新选择。"
                    else error.userMessage(),
                )
            }
        }
    }

    fun reportTvSourceError(message: String) {
        updateTvSourceEditor { it.copy(loading = false, error = message) }
    }

    fun toggleTvSourceGroup(group: String) {
        updateTvSourceEditor { editor ->
            val preview = editor.preview ?: return@updateTvSourceEditor editor
            val selected = preview.selectedGroups
            val groups = if (group in selected) selected - group else selected + group
            editor.copy(preview = preview.copy(selectedGroups = groups))
        }
    }

    fun saveTvSource() {
        val preview = _state.value.tvSourceEditor?.preview ?: return
        val selectedChannels = preview.channels.filter { it.groupName in preview.selectedGroups }
        if (selectedChannels.isEmpty()) return
        val current = _state.value.appSettings.tvSources
        val existing = preview.subscriptionUrl?.let { url -> current.customSources.firstOrNull { it.subscriptionUrl == url } }
        val source = CustomTvSource(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = existing?.name ?: preview.name,
            subscriptionUrl = preview.subscriptionUrl,
            selectedGroups = preview.selectedGroups,
            channelCount = selectedChannels.size,
            localChannels = if (preview.subscriptionUrl == null) selectedChannels else emptyList(),
        )
        val sources = if (existing == null) current.customSources + source
        else current.customSources.map { if (it.id == existing.id) source else it }
        updateTvSourceSettings(current.copy(customSources = sources))
        updateTvSourceEditor { TvSourceEditorState() }
    }

    fun removeTvSource(sourceId: String) {
        val current = _state.value.appSettings.tvSources
        updateTvSourceSettings(current.copy(customSources = current.customSources.filterNot { it.id == sourceId }))
    }

    private fun updateTvSourceSettings(sources: TvSourceSettings) {
        val current = _state.value
        if (current.appSettings.tvSources == sources) return
        liveJob?.cancel()
        val settings = current.appSettings.copy(tvSources = sources)
        _state.update {
            it.copy(
                appSettings = settings,
                liveChannels = emptyList(),
                liveChannelIndex = 0,
                liveLineIndex = 0,
                liveLoading = false,
                liveError = null,
            )
        }
        saveSettings(settings)
        if (_state.value.screen == TvScreen.Live) loadLiveChannels()
    }

    fun openTvSourceQr() {
        val current = _state.value
        if (current.screen != TvScreen.Settings || current.tvSourceEditor?.addressActive != true) return
        closeTvSourceQr()
        updateTvSourceEditor { it.copy(qrVisible = true) }
        lateinit var form: PhoneFormServer
        form = tvSourcePhoneForm(
            scope = viewModelScope,
            onSubmit = { url ->
                withContext(Dispatchers.Main.immediate) {
                    if (activeTvSourceForm !== form || !form.isSessionActive || _state.value.screen != TvScreen.Settings) {
                        PhoneFormSubmission.Inactive("电视已离开扫码页面，请重新扫码。")
                    } else {
                        activeTvSourceForm = null
                        updateTvSourceEditor { it.copy(address = url, qrVisible = false, qrUrl = null, qrError = null) }
                        previewTvSubscription()
                        PhoneFormSubmission.Accepted
                    }
                }
            },
            onExpired = {
                withContext(Dispatchers.Main.immediate) {
                    if (activeTvSourceForm === form) {
                        activeTvSourceForm = null
                        updateTvSourceEditor { it.copy(qrUrl = null, qrError = "二维码已过期，请重新生成。") }
                    }
                }
            },
        )
        activeTvSourceForm = form
        viewModelScope.launch {
            try {
                val url = withContext(Dispatchers.IO) { form.start() }
                if (activeTvSourceForm === form) updateTvSourceEditor { it.copy(qrUrl = url) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (activeTvSourceForm === form) {
                    updateTvSourceEditor { it.copy(qrError = "无法生成二维码，请确认设备已连接局域网。") }
                }
            }
        }
    }

    fun closeTvSourceQr() {
        activeTvSourceForm?.stop()
        activeTvSourceForm = null
        updateTvSourceEditor { it.copy(qrVisible = false, qrUrl = null, qrError = null) }
    }

    fun backTvSourceEditor() {
        val current = _state.value
        val editor = current.tvSourceEditor ?: return
        if (editor.qrVisible) {
            closeTvSourceQr()
            return
        }
        tvSourcePreviewJob?.cancel()
        when {
            editor.preview != null || editor.loading ->
                updateTvSourceEditor { it.copy(preview = null, loading = false, error = null) }
            editor.addressActive -> updateTvSourceEditor { it.copy(addressActive = false, error = null) }
            else -> {
                dismissTvSourceEditor()
                if (current.settingsReturnScreen == TvScreen.Live) {
                    _state.update { it.copy(settingsReturnScreen = TvScreen.Home) }
                    openLive()
                }
            }
        }
    }

    fun dismissTvSourceEditor() {
        tvSourcePreviewJob?.cancel()
        closeTvSourceQr()
        _state.update { it.copy(tvSourceEditor = null) }
    }

    private fun updateTvSourceEditor(transform: (TvSourceEditorState) -> TvSourceEditorState) {
        _state.update { state -> state.copy(tvSourceEditor = state.tvSourceEditor?.let(transform)) }
    }

    fun openHistory() {
        loadHistory()
        _state.update { it.copy(screen = TvScreen.History) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { historyRepository.clearHistory() }
                .onSuccess { history ->
                    _state.update { it.copy(historyItems = history) }
                }
        }
    }

    /**
     * 启动时静默检查一次更新：有新版本就在后台直接下载，不弹窗、不打断播放。
     * 下载完成后不自动拉起安装器，等用户自己点「安装更新」。
     */
    private fun checkForUpdateOnLaunch() {
        if (_state.value.updateDownloading || _state.value.updateDownloadedApkPath != null) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            val update = runCatching {
                appUpdateRepository.checkForUpdate(BuildConfig.VERSION_CODE.toLong())
            }.getOrNull() ?: return@launch
            val current = _state.value
            if (current.updateDownloading || current.updateDownloadedApkPath != null) return@launch
            _state.update {
                it.copy(
                    availableUpdate = update,
                    updateDialogVisible = false,
                    updateError = null,
                    updateNotice = null,
                )
            }
            startUpdateDownload()
        }
    }

    fun checkForAppUpdate(showError: Boolean = false) {
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _state.update { it.copy(updateChecking = true, updateError = null, updateNotice = null) }
            runCatching { appUpdateRepository.checkForUpdate(BuildConfig.VERSION_CODE.toLong()) }
                .onSuccess { update ->
                    _state.update {
                        if (update == null) {
                            // 没有新版本时必须有可见反馈，否则用户以为按钮坏了
                            it.copy(
                                updateChecking = false,
                                updateNotice = "已是最新版本 v${BuildConfig.VERSION_NAME}",
                                updateError = null,
                            )
                        } else if (it.updateDownloading ||
                            it.updateDownloadedApkPath?.let { path -> java.io.File(path).isFile } == true
                        ) {
                            it.copy(updateChecking = false)
                        } else {
                            it.copy(
                                availableUpdate = update,
                                updateDialogVisible = true,
                                updateChecking = false,
                                updateDownloading = false,
                                updateDownloadProgress = null,
                                updateDownloadedApkPath = null,
                                updateError = null,
                                updateNotice = null,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            updateChecking = false,
                            updateNotice = if (showError) null else "检查更新失败：${error.userMessage()}",
                            updateDialogVisible = showError && it.availableUpdate != null,
                            updateError = if (showError) error.userMessage() else null,
                        )
                    }
                }
        }
    }

    fun dismissUpdateDialog() {
        if (_state.value.availableUpdate?.force == true) return
        _state.update { it.copy(updateDialogVisible = false, updateError = null) }
    }

    fun startUpdateDownload() {
        val update = _state.value.availableUpdate ?: return
        if (_state.value.updateDownloading) return
        updateDownloadJob?.cancel()
        _state.update {
            it.copy(updateDialogVisible = false, updateDownloading = true,
                updateDownloadProgress = 0, updateDownloadedApkPath = null,
                updateAutoInstallPath = null, updateAwaitingInstallPermission = false, updateError = null,
                updateExporting = false, updateExportMessage = null)
        }
        updateDownloadJob = viewModelScope.launch {
            try {
                updateInstallStateJob?.join()
                val apkFile = appUpdateRepository.downloadUpdate(update) { progress ->
                    _state.update { it.copy(updateDownloadProgress = progress.takeIf { value -> value >= 0 }) }
                }
                // 只下载不自动安装：安装动作交给用户点「安装更新」。
                val awaitingPermission = appUpdateRepository.isAwaitingInstallPermission(apkFile.absolutePath)
                _state.update {
                    it.copy(updateDownloading = false, updateDownloadProgress = 100,
                        updateDownloadedApkPath = apkFile.absolutePath,
                        updateAwaitingInstallPermission = awaitingPermission,
                        updateAutoInstallPath = null, updateError = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(updateDownloading = false, updateDownloadProgress = null,
                        updateDownloadedApkPath = null, updateAutoInstallPath = null,
                        updateAwaitingInstallPermission = false, updateError = error.userMessage())
                }
            }
        }
    }

    private fun restorePendingUpdateDownload() {
        viewModelScope.launch {
            val pending = runCatching { appUpdateRepository.pendingDownload() }.getOrNull() ?: return@launch
            if (_state.value.updateDownloading) return@launch
            _state.update { it.copy(availableUpdate = pending, updateDialogVisible = false) }
            startUpdateDownload()
        }
    }

    fun markUpdateInstallPrompted(apkPath: String) {
        _state.update { it.copy(updateAutoInstallPath = null, updateDialogVisible = false,
            updateAwaitingInstallPermission = false, updateError = null) }
        persistUpdateInstallState { appUpdateRepository.markInstallPrompted(apkPath) }
    }

    fun beginUpdateInstallAttempt(apkPath: String): Boolean {
        if (_state.value.updateDownloadedApkPath != apkPath || _state.value.updateExporting) return false
        // Consume only the UI event, not the persistent successful-launch marker.
        _state.update { it.copy(updateAutoInstallPath = null, updateDialogVisible = false,
            updateAwaitingInstallPermission = false, updateError = null) }
        return true
    }

    fun awaitUpdateInstallPermission(apkPath: String, message: String? = null) {
        if (_state.value.updateDownloadedApkPath != apkPath) return
        _state.update { it.copy(updateAutoInstallPath = null, updateAwaitingInstallPermission = true,
            updateError = message) }
        persistUpdateInstallState { appUpdateRepository.setAwaitingInstallPermission(apkPath, true) }
    }

    fun resumeUpdateInstallAfterPermission(apkPath: String) {
        _state.update {
            if (it.updateDownloadedApkPath == apkPath && it.updateAwaitingInstallPermission)
                it.copy(updateAutoInstallPath = apkPath, updateError = null) else it
        }
    }

    fun reportUpdateInstallFailure(apkPath: String, message: String, fileMissing: Boolean = false) {
        _state.update { it.copy(updateAutoInstallPath = null, updateAwaitingInstallPermission = false,
            updateDownloadedApkPath = if (fileMissing) null else it.updateDownloadedApkPath, updateError = message) }
        persistUpdateInstallState {
            if (fileMissing) appUpdateRepository.forgetDownload(apkPath)
            else appUpdateRepository.setAwaitingInstallPermission(apkPath, false)
        }
    }

    fun beginUpdateApkExport(apkPath: String): Boolean {
        if (_state.value.updateDownloadedApkPath != apkPath || _state.value.updateExporting) return false
        _state.update { it.copy(updateAutoInstallPath = null, updateAwaitingInstallPermission = false,
            updateExporting = true, updateExportMessage = null, updateError = null) }
        persistUpdateInstallState { appUpdateRepository.chooseManualInstall(apkPath) }
        return true
    }

    fun cancelUpdateApkExport(message: String = "已取消保存，安装包仍保留") {
        _state.update { it.copy(updateExporting = false, updateExportMessage = message) }
    }

    fun saveUpdateApk(apkPath: String, destination: android.net.Uri?) {
        _state.update { it.copy(updateExporting = true, updateExportMessage = null) }
        viewModelScope.launch {
            try {
                updateInstallStateJob?.join()
                val location = appUpdateRepository.exportUpdateApk(apkPath, destination)
                _state.update { it.copy(updateExporting = false,
                    updateExportMessage = "已保存：$location。请通过文件管理器打开安装") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("HgtvUpdate", "Unable to export update APK", error)
                _state.update { it.copy(updateExporting = false, updateExportMessage = "保存失败：${error.userMessage()}") }
            }
        }
    }

    private fun persistUpdateInstallState(write: suspend () -> Unit) {
        val previous = updateInstallStateJob
        updateInstallStateJob = viewModelScope.launch {
            previous?.join()
            try { write() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { android.util.Log.w("HgtvUpdate", "Unable to persist install state", error) }
        }
    }

    fun updateStartupUpdateCheck(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(checkUpdatesOnStartup = enabled)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    /** 只保留开关打开的数据源：自定义那组看 customSourcesEnabled，内置那组看 builtinSourcesEnabled。 */
    private fun List<ApiLine>.filterBySourceSwitches(settings: AppSettings): List<ApiLine> {
        val customIds = settings.customVideoApiLines.map { it.id }.toSet()
        val disabledIds = settings.disabledApiLineIds.toSet()
        return filter { line ->
            line.id !in disabledIds && when {
                line.id.startsWith("conflux:") -> settings.confluxSourcesEnabled
                line.id in customIds -> settings.customSourcesEnabled
                else -> settings.builtinSourcesEnabled
            }
        }
    }

    fun setConfluxSourcesEnabled(enabled: Boolean) {
        val current = _state.value
        val settings = current.appSettings.copy(confluxSourcesEnabled = enabled)
        if (settings == current.appSettings) return
        saveSettings(settings)
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val keep = current.selectedApiLineId.takeIf { id -> visible.any { it.id == id } }
        val next = keep ?: visible.firstOrNull()?.id.orEmpty()
        val changed = next != current.selectedApiLineId
        _state.update {
            it.copy(
                appSettings = settings,
                apiLines = visible,
                selectedApiLineId = next,
                categories = if (changed) emptyList() else it.categories,
                movies = if (changed) emptyList() else it.movies,
            )
        }
        if (changed) refreshHome()
    }

    /** 一键关闭/开启所有内置 CMS 源，和 Conflux 扩展源互不影响。 */


    fun setBuiltinSourcesEnabled(enabled: Boolean) = setSourceSwitch(enabled, custom = false)

    fun setCustomSourcesEnabled(enabled: Boolean) = setSourceSwitch(enabled, custom = true)

    /** 单独关掉/打开某一条数据源，只影响这一条。 */
    fun setApiLineEnabled(id: String, enabled: Boolean) {
        if (id.isBlank()) return
        val current = _state.value
        val disabled = current.appSettings.disabledApiLineIds
        val next = if (enabled) disabled - id else (disabled + id).distinct()
        if (next == disabled) return
        val settings = current.appSettings.copy(disabledApiLineIds = next)
        saveSettings(settings)
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val keep = current.selectedApiLineId.takeIf { lineId -> visible.any { it.id == lineId } }
        val nextLine = keep ?: visible.firstOrNull()?.id.orEmpty()
        val changed = nextLine != current.selectedApiLineId
        _state.update {
            it.copy(
                appSettings = settings,
                apiLines = visible,
                selectedApiLineId = nextLine,
                categories = if (changed) emptyList() else it.categories,
                movies = if (changed) emptyList() else it.movies,
                page = if (changed) 1 else it.page,
                pageCount = if (changed) 1 else it.pageCount,
                total = if (changed) 0 else it.total,
            )
        }
        if (changed && visible.isNotEmpty()) refreshHome()
    }

    /** 给某条线路点星/取消星：收藏的线路在首页数据源列表里排到最前面。 */
    fun toggleFavoriteApiLine(id: String) {
        if (id.isBlank()) return
        val current = _state.value
        val favorites = current.appSettings.favoriteApiLineIds
        val next = if (id in favorites) favorites - id else favorites + id
        val settings = current.appSettings.copy(favoriteApiLineIds = next)
        if (settings == current.appSettings) return
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    /** 把“被关掉”的线路 id 告诉仓储层，让搜索与详情多源匹配也跳过它们。 */
    private fun applyDisabledApiLines(settings: AppSettings) {
        val customIds = settings.customVideoApiLines.map { it.id }.toSet()
        val disabled = repository.apiLines
            .filter { line ->
                line.id in settings.disabledApiLineIds || when {
                    line.id.startsWith("conflux:") -> !settings.confluxSourcesEnabled
                    line.id in customIds -> !settings.customSourcesEnabled
                    else -> !settings.builtinSourcesEnabled
                }
            }
            .map { it.id }
            .toSet()
        repository.setDisabledApiLines(disabled)
    }

    private fun setSourceSwitch(enabled: Boolean, custom: Boolean) {
        val current = _state.value
        val settings = if (custom) {
            current.appSettings.copy(customSourcesEnabled = enabled)
        } else {
            current.appSettings.copy(builtinSourcesEnabled = enabled)
        }
        applySourceSettings(current, settings)
    }

    /** 一键关/开整套 CMS：内置和自定义一起，扩展源（Conflux）不受影响。 */
    fun toggleAllCmsSources() {
        val current = _state.value
        val anyEnabled = current.appSettings.builtinSourcesEnabled || current.appSettings.customSourcesEnabled
        val target = !anyEnabled
        val settings = current.appSettings.copy(
            builtinSourcesEnabled = target,
            customSourcesEnabled = target,
        )
        applySourceSettings(current, settings)
    }

    private fun applySourceSettings(current: TvBoxUiState, settings: AppSettings) {
        if (settings != current.appSettings) saveSettings(settings)
        applyDisabledApiLines(settings)
        val visible = repository.apiLines.filterBySourceSwitches(settings)
        val keep = current.selectedApiLineId.takeIf { id -> visible.any { it.id == id } }
        val next = keep ?: visible.firstOrNull()?.id.orEmpty()
        val changed = next != current.selectedApiLineId
        _state.update {
            it.copy(
                appSettings = settings,
                apiLines = visible,
                selectedApiLineId = next,
                selectedParentCategoryId = if (changed) null else it.selectedParentCategoryId,
                selectedCategoryId = if (changed) null else it.selectedCategoryId,
                categories = if (changed) emptyList() else it.categories,
                movies = if (changed) emptyList() else it.movies,
                doubanHotMovies = if (changed) emptyList() else it.doubanHotMovies,
                page = if (changed) 1 else it.page,
                pageCount = if (changed) 1 else it.pageCount,
                total = if (changed) 0 else it.total,
                homeError = null,
                homeNotice = if (visible.isEmpty()) "所有数据源都已关闭，打开开关后恢复显示" else null,
            )
        }
        if (changed && visible.isNotEmpty()) {
            updateHomeApiLine(next, forceRefresh = true)
        } else if (visible.isEmpty()) {
            homeJob?.cancel()
        }
    }

    fun updatePlaybackAgentAutoSwitch(enabled: Boolean) {
        val settings = _state.value.appSettings.copy(playbackAgentAutoSwitchEnabled = enabled)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    fun updateVideoScaleMode(mode: com.tvbox.app.domain.VideoScaleMode) {
        val settings = _state.value.appSettings.copy(videoScaleMode = mode)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    fun updateAdFilter(enabled: Boolean) {
        if (_state.value.appSettings.adFilterEnabled == enabled) return
        val settings = _state.value.appSettings.copy(adFilterEnabled = enabled)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun openDoubanHotDetail(item: DoubanHotItem) {
        val current = _state.value
        if (current.resolvingDoubanHotId == item.doubanId) return

        val apiLineId = current.selectedApiLineId
        doubanHotResolveJob?.cancel()
        doubanHotResolveJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    homeNotice = null,
                    resolvingDoubanHotId = item.doubanId,
                )
            }
            runCatching { findPlayableDoubanMovie(item.title, apiLineId) }
                .onSuccess { movie ->
                    _state.update { it.copy(resolvingDoubanHotId = null) }
                    if (movie == null) {
                        _state.update { it.copy(homeNotice = "暂无该视频资源") }
                    } else {
                        openDetail(movie.id, apiLineId)
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            resolvingDoubanHotId = null,
                            homeNotice = error.userMessage(),
                        )
                    }
                }
        }
    }

    fun submitSearch() = search(retryUnavailableSources = false)

    fun retrySearch() = search(retryUnavailableSources = true)

    private fun search(retryUnavailableSources: Boolean) {
        val query = _state.value.searchQuery.trim()
        if (query.isBlank()) {
            _state.update { it.copy(searchResults = emptyList(), searchError = "请输入搜索关键词") }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    searchLoading = true,
                    searchError = null,
                    searchResults = emptyList(),
                    searchCompletedSources = 0,
                    searchTotalSources = 0,
                    searchFailedSources = 0,
                )
            }
            try {
                repository.searchProgressively(
                    apiLineId = _state.value.let { it.preferredHomeApiLine?.id ?: it.selectedApiLineId },
                    page = 1,
                    keyword = query,
                    retryUnavailableSources = retryUnavailableSources,
                ).collect { update ->
                    val finished = update.completedSources == update.totalSources
                    val failedSources = update.completedSources - update.successfulSources
                    _state.update {
                        it.copy(
                            searchLoading = !finished,
                            searchResults = update.movies,
                            searchCompletedSources = update.completedSources,
                            searchTotalSources = update.totalSources,
                            searchFailedSources = failedSources,
                            searchError = when {
                                !finished || update.movies.isNotEmpty() -> null
                                update.successfulSources == 0 -> "暂时无法连接视频源，请重试"
                                failedSources > 0 -> "可用视频源未找到相关影片，部分视频源请求失败"
                                else -> "没有找到相关影片"
                            },
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _state.update {
                    it.copy(searchLoading = false, searchError = error.userMessage())
                }
            }
        }
    }

    fun openDetail(movieId: Int, apiLineId: String = _state.value.selectedApiLineId) {
        historyResumeJob?.cancel()
        detailJob?.cancel()
        retryDetailRequest = { openDetail(movieId, apiLineId) }
        val current = _state.value
        val returnScreen = when (current.screen) {
            TvScreen.Search -> TvScreen.Search
            TvScreen.History -> TvScreen.History
            TvScreen.Detail -> current.detailReturnScreen
            else -> TvScreen.Home
        }
        _state.update {
            it.copy(
                screen = TvScreen.Detail,
                detailReturnScreen = returnScreen,
                detailMovie = null,
                historyResume = null,
                detailLoading = true,
                detailError = null,
                detailCompletedSources = 0,
                detailTotalSources = 0,
                selectedSourceIndex = 0,
                selectedEpisodeIndex = 0,
                playerSourceIndex = 0,
                playerEpisodeIndex = 0,
                playerStartPositionMs = 0L,
            )
        }
        detailJob = viewModelScope.launch {
            var receivedPrimary = false
            try {
                repository.getDetailProgressively(apiLineId = apiLineId, id = movieId).collect { update ->
                    currentCoroutineContext().ensureActive()
                    if (receivedPrimary) {
                        _state.update { it.appendDetailSources(update) }
                    } else {
                        _state.update { state ->
                            val sourceIndex = resolveBestPlaybackSourceIndex(
                                state, update.movie, update.movie.preferredSourceIndex(), episodeIndex = 0,
                            )
                            state.copy(
                                detailMovie = update.movie,
                                detailLoading = false,
                                detailError = null,
                                detailCompletedSources = update.completedSources,
                                detailTotalSources = update.totalSources,
                                selectedSourceIndex = sourceIndex,
                                playerSourceIndex = sourceIndex,
                            )
                        }
                        receivedPrimary = true
                    }
                }
                if (!receivedPrimary) {
                    _state.update {
                        it.copy(detailLoading = false, detailError = "影片详情不存在")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                currentCoroutineContext().ensureActive()
                _state.update {
                    if (receivedPrimary) it.copy(detailTotalSources = 0)
                    else it.copy(detailLoading = false, detailError = error.userMessage())
                }
            }
        }
    }

    fun selectPlaySource(index: Int) {
        _state.update { state ->
            val maxIndex = (state.detailMovie?.playSources?.lastIndex ?: 0).coerceAtLeast(0)
            state.copy(
                selectedSourceIndex = index.coerceIn(0, maxIndex),
                selectedEpisodeIndex = 0,
            )
        }
    }

    fun openPlayer(sourceIndex: Int, episodeIndex: Int, startPositionMs: Long = 0L) {
        val movie = _state.value.detailMovie
        val episode = movie?.playSources?.getOrNull(sourceIndex)?.episodes?.getOrNull(episodeIndex)
        if (movie != null && episode != null && episode.url.isBlank()) {
            // Conflux 扩展源的播放地址要按集现取，取到再进播放器。
            viewModelScope.launch {
                val prepared = withContext(Dispatchers.IO) {
                    runCatching { repository.prepareEpisode(movie, sourceIndex, episodeIndex) }.getOrNull()
                }
                if (prepared != null) _state.update { it.copy(detailMovie = prepared) }
                openPlayerNow(sourceIndex, episodeIndex, startPositionMs)
            }
            return
        }
        openPlayerNow(sourceIndex, episodeIndex, startPositionMs)
    }

    private fun openPlayerNow(sourceIndex: Int, episodeIndex: Int, startPositionMs: Long = 0L) {
        stopHistoryRecovery()
        _state.update { state ->
            val movie = state.detailMovie
            val maxSourceIndex = (movie?.playSources?.lastIndex ?: 0).coerceAtLeast(0)
            val requestedSourceIndex = sourceIndex.coerceIn(0, maxSourceIndex)
            val requestedSource = movie?.playSources?.getOrNull(requestedSourceIndex)
            val requestedEpisodeIndex = episodeIndex.coerceIn(
                0,
                (requestedSource?.episodes?.lastIndex ?: 0).coerceAtLeast(0),
            )
            val selectedSourceIndex = movie?.let {
                resolveBestPlaybackSourceIndex(
                    state = state,
                    movie = it,
                    requestedSourceIndex = requestedSourceIndex,
                    episodeIndex = requestedEpisodeIndex,
                )
            } ?: requestedSourceIndex
            val selectedSource = movie?.playSources?.getOrNull(selectedSourceIndex)
            val selectedEpisodeIndex = requestedEpisodeIndex.coerceIn(
                0,
                (selectedSource?.episodes?.lastIndex ?: 0).coerceAtLeast(0),
            )
            state.copy(
                screen = TvScreen.Player,
                selectedSourceIndex = selectedSourceIndex,
                selectedEpisodeIndex = selectedEpisodeIndex,
                playerSourceIndex = selectedSourceIndex,
                playerEpisodeIndex = selectedEpisodeIndex,
                playerStartPositionMs = startPositionMs.coerceAtLeast(0L),
                playerCanSkipIntro = startPositionMs <= 0L,
                playerPlayWhenReady = true,
            )
        }
    }

    fun clearPlaybackStats() {
        viewModelScope.launch {
            runCatching { playbackHealthRepository.clear() }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
        }
    }

    fun resumeHistory(item: WatchHistoryItem, returnScreen: TvScreen = TvScreen.Home) {
        historyResumeJob?.cancel()
        detailJob?.cancel()
        retryDetailRequest = { resumeHistory(item, returnScreen) }
        _state.update {
            it.copy(
                screen = TvScreen.Detail,
                detailReturnScreen = returnScreen,
                detailMovie = null,
                historyResume = HistoryResumeState(item),
                detailLoading = true,
                detailError = null,
                detailCompletedSources = 0,
                detailTotalSources = 0,
                selectedSourceIndex = item.sourceIndex,
                selectedEpisodeIndex = item.episodeIndex,
            )
        }
        historyResumeJob = viewModelScope.launch {
            try {
                repository.findResumeSources(item).collect { candidate ->
                    currentCoroutineContext().ensureActive()
                    _state.update { it.applyResumeCandidate(item, candidate) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Finish this lookup just as when all candidate sources have failed.
            }
            currentCoroutineContext().ensureActive()
            _state.update { state ->
                val resume = state.historyResume ?: return@update state
                state.copy(
                    historyResume = resume.copy(searching = false),
                    detailLoading = false,
                    detailError = if (state.detailMovie == null) "暂时无法找到这一集的播放地址，请重试" else null,
                )
            }
        }
    }

    private fun stopHistoryRecovery() {
        val resume = _state.value.historyResume ?: return
        historyResumeJob?.cancel()
        _state.update {
            it.copy(historyResume = resume.copy(searching = false, recoveryEnabled = false, failurePositionMs = null))
        }
    }

    internal fun reportHistoryPlaybackFailure(positionMs: Long, issueType: PlaybackIssueType?): Boolean {
        val current = _state.value
        val resume = current.historyResume ?: return false
        if (!resume.recoveryEnabled || !current.appSettings.playbackAgentAutoSwitchEnabled ||
            current.screen != TvScreen.Player
        ) return false
        val url = current.detailMovie?.playSources?.getOrNull(current.playerSourceIndex)
            ?.episodes?.getOrNull(current.playerEpisodeIndex)?.url ?: return false
        if (issueType != null) recordPlaybackIssue(current, issueType)
        _state.update {
            it.copy(historyResume = resume.copy(
                failedUrls = resume.failedUrls + url,
                failurePositionMs = positionMs.coerceAtLeast(0L),
            ))
        }
        return true
    }

    internal fun recoverHistoryPlayback(): Boolean {
        val current = _state.value
        val resume = current.historyResume ?: return false
        val position = resume.failurePositionMs ?: return false
        if (current.screen != TvScreen.Player || !current.playerPlayWhenReady ||
            !current.appSettings.playbackAgentAutoSwitchEnabled || !resume.recoveryEnabled
        ) return false
        val target = current.historyPlaybackTarget() ?: return false
        _state.update {
            it.copy(
                historyResume = resume.copy(failurePositionMs = null),
                selectedSourceIndex = target.first, playerSourceIndex = target.first,
                selectedEpisodeIndex = target.second, playerEpisodeIndex = target.second,
                playerStartPositionMs = position, playerCanSkipIntro = false,
            )
        }
        return true
    }

    internal fun clearHistoryPlaybackFailure() {
        _state.update { state ->
            val resume = state.historyResume ?: return@update state
            if (resume.failurePositionMs == null && resume.failedUrls.isEmpty()) return@update state
            state.copy(historyResume = resume.copy(failurePositionMs = null, failedUrls = emptySet()))
        }
    }

    internal fun retryHistoryPlayback() {
        val current = _state.value
        val resume = current.historyResume ?: return
        val position = resume.failurePositionMs ?: return
        if (current.screen == TvScreen.Player && !resume.searching) {
            val latest = current.historyItems.firstOrNull {
                it.apiLineId == resume.item.apiLineId && it.movieId == resume.item.movieId
            } ?: resume.item
            resumeHistory(latest.copy(positionMs = position), current.detailReturnScreen)
        }
    }

    fun playNextEpisode() {
        val current = _state.value
        val episodes = current.detailMovie
            ?.playSources
            ?.getOrNull(current.playerSourceIndex)
            ?.episodes
            .orEmpty()
        if (current.playerEpisodeIndex < episodes.lastIndex) {
            stopHistoryRecovery()
            _state.update {
                val nextEpisodeIndex = it.playerEpisodeIndex + 1
                it.copy(
                    selectedSourceIndex = it.playerSourceIndex,
                    selectedEpisodeIndex = nextEpisodeIndex,
                    playerEpisodeIndex = nextEpisodeIndex,
                    playerStartPositionMs = 0L,
                    playerCanSkipIntro = true,
                )
            }
        }
    }

    fun playPreviousEpisode() {
        if (_state.value.playerEpisodeIndex > 0) {
            stopHistoryRecovery()
            _state.update {
                val previousEpisodeIndex = it.playerEpisodeIndex - 1
                it.copy(
                    selectedSourceIndex = it.playerSourceIndex,
                    selectedEpisodeIndex = previousEpisodeIndex,
                    playerEpisodeIndex = previousEpisodeIndex,
                    playerStartPositionMs = 0L,
                    playerCanSkipIntro = true,
                )
            }
        }
    }

    fun switchToNextPlayableSource(
        blockedSourceIndexes: Set<Int>,
        positionMs: Long,
        playWhenReady: Boolean,
        issueType: PlaybackIssueType? = null,
        autoTriggered: Boolean = true,
    ): PlaybackAgentDecision {
        val current = _state.value
        if (issueType != null) {
            recordPlaybackIssue(current, issueType)
        }
        if (autoTriggered && !current.appSettings.playbackAgentAutoSwitchEnabled) {
            return PlaybackAgentDecision(nextSourceIndex = null)
        }
        val movie = current.detailMovie ?: return PlaybackAgentDecision(nextSourceIndex = null)
        val decision = playbackAgent.selectNextSource(
            movie = movie,
            currentSourceIndex = current.playerSourceIndex,
            episodeIndex = current.playerEpisodeIndex,
            blockedSourceIndexes = blockedSourceIndexes,
            healthSnapshot = current.playbackHealth,
        )
        val nextSourceIndex = decision.nextSourceIndex ?: return decision

        if (!switchPlayerSource(nextSourceIndex, positionMs, playWhenReady)) {
            return PlaybackAgentDecision(nextSourceIndex = null)
        }
        return decision
    }

    fun recordPlaybackSuccess() {
        val current = _state.value
        val key = current.playbackHealthKeyOrNull() ?: return
        viewModelScope.launch {
            runCatching { playbackHealthRepository.recordSuccess(key, System.currentTimeMillis()) }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
        }
    }

    fun playNextLiveChannel() {
        _state.update { state ->
            val channels = state.liveChannels
            if (channels.isEmpty()) return@update state
            state.copy(
                liveChannelIndex = (state.liveChannelIndex + 1) % channels.size,
                liveLineIndex = 0,
            )
        }
    }

    fun updateDeviceMode(mode: DeviceMode) {
        if (_state.value.appSettings.deviceMode == mode) return
        val settings = _state.value.appSettings.copy(deviceMode = mode)
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
    }

    fun updateDefaultIntroSkipSeconds(seconds: Int) {
        val settings = _state.value.appSettings.copy(defaultIntroSkipSeconds = seconds.coerceIn(0, 600))
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
    }

    fun consumeIntroStartRequest(playbackKey: String?) {
        _state.update {
            if (playbackKey != null && it.currentPlaybackKey() == playbackKey) it.copy(playerCanSkipIntro = false) else it
        }
    }

    fun updateMovieIntroSkipSeconds(seconds: Int?) {
        val movie = _state.value.detailMovie ?: return
        val settings = _state.value.appSettings.withIntroSkipOverride(introSkipKey(movie.apiLineId, movie.id), seconds)
        _state.update { it.copy(appSettings = settings) }
        saveSettings(settings)
    }

    fun updateTheme(theme: TvTheme) {
        if (_state.value.appSettings.theme == theme) return
        val settings = _state.value.appSettings.copy(theme = theme)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    fun updateFontScale(fontScale: TvFontScale) {
        if (_state.value.appSettings.fontScale == fontScale) return
        val settings = _state.value.appSettings.copy(fontScale = fontScale)
        saveSettings(settings)
        _state.update { it.copy(appSettings = settings) }
    }

    fun playPreviousLiveChannel() {
        _state.update { state ->
            val channels = state.liveChannels
            if (channels.isEmpty()) return@update state
            val previousIndex = if (state.liveChannelIndex <= 0) channels.lastIndex else state.liveChannelIndex - 1
            state.copy(
                liveChannelIndex = previousIndex,
                liveLineIndex = 0,
            )
        }
    }

    fun playNextLiveLine(): Boolean {
        val state = _state.value
        val lines = state.liveChannels.getOrNull(state.liveChannelIndex)?.lines.orEmpty()
        if (lines.size <= 1) return false
        _state.update {
            it.copy(liveLineIndex = (it.liveLineIndex + 1) % lines.size)
        }
        return true
    }

    fun playPreviousLiveLine(): Boolean {
        val state = _state.value
        val lines = state.liveChannels.getOrNull(state.liveChannelIndex)?.lines.orEmpty()
        if (lines.size <= 1) return false
        _state.update {
            val previousIndex = if (it.liveLineIndex <= 0) lines.lastIndex else it.liveLineIndex - 1
            it.copy(liveLineIndex = previousIndex)
        }
        return true
    }

    fun advanceLiveLineAfterFailure(): Boolean {
        val state = _state.value
        val lines = state.liveChannels.getOrNull(state.liveChannelIndex)?.lines.orEmpty()
        val nextIndex = state.liveLineIndex + 1
        if (nextIndex !in lines.indices) return false
        _state.update { it.copy(liveLineIndex = nextIndex) }
        return true
    }

    fun selectLiveChannel(index: Int) {
        _state.update { state ->
            val channels = state.liveChannels
            if (channels.isEmpty()) return@update state
            state.copy(
                liveChannelIndex = index.coerceIn(0, channels.lastIndex),
                liveLineIndex = 0,
            )
        }
    }

    fun selectLiveChannelNumber(number: Int): Boolean {
        val index = number - 1
        val channels = _state.value.liveChannels
        if (index !in channels.indices) return false
        selectLiveChannel(index)
        return true
    }

    fun switchPlayerSource(index: Int, positionMs: Long, playWhenReady: Boolean): Boolean {
        val current = _state.value
        val movie = current.detailMovie ?: return false
        val target = com.tvbox.app.domain.resolvePlaybackSourceSwitch(
            movie, current.playerSourceIndex, current.playerEpisodeIndex, index, positionMs, playWhenReady,
        ) ?: return false
        if (index != current.playerSourceIndex) stopHistoryRecovery()
        _state.update {
            it.copy(
                playerSourceIndex = target.sourceIndex,
                selectedSourceIndex = target.sourceIndex,
                playerEpisodeIndex = target.episodeIndex,
                selectedEpisodeIndex = target.episodeIndex,
                playerStartPositionMs = target.positionMs,
                playerCanSkipIntro = false,
                playerPlayWhenReady = target.playWhenReady,
            )
        }
        return true
    }

    fun updatePlaybackSpeed(speed: Float) {
        if (speed <= 0f || _state.value.playerSpeed == speed) return
        _state.update { it.copy(playerSpeed = speed) }
    }

    fun updatePlayerPlayIntent(playWhenReady: Boolean) {
        _state.update { it.copy(playerPlayWhenReady = playWhenReady) }
    }

    fun savePlaybackProgress(positionMs: Long, durationMs: Long, snapshot: TvBoxUiState = _state.value) {
        val current = snapshot
        val movie = current.detailMovie ?: return
        val source = movie.playSources.getOrNull(current.playerSourceIndex) ?: return
        val episode = source.episodes.getOrNull(current.playerEpisodeIndex) ?: return
        if (episode.url.isBlank()) return

        val history = current.historyResume?.item
        val item = WatchHistoryItem(
            movieId = history?.movieId ?: movie.id,
            apiLineId = history?.apiLineId ?: movie.apiLineId,
            apiLineName = history?.apiLineName ?: movie.apiLineName,
            movieName = movie.name,
            posterUrl = movie.posterUrl,
            typeName = movie.typeName,
            remarks = movie.remarks,
            sourceIndex = current.playerSourceIndex,
            sourceName = source.sourceName,
            episodeIndex = current.playerEpisodeIndex,
            episodeTitle = episode.title,
            episodeUrl = episode.url,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            updatedAtEpochMs = System.currentTimeMillis(),
            playedApiLineId = source.lineId.ifBlank { movie.apiLineId },
            playedMovieId = source.movieId ?: movie.id,
            movieYear = movie.year.ifBlank { history?.movieYear.orEmpty() },
        )
        viewModelScope.launch {
            historyWriteMutex.withLock {
                runCatching { historyRepository.saveProgress(item) }
                    .onSuccess { history ->
                        _state.update { it.copy(historyItems = history) }
                    }
            }
        }
    }

    fun retryCurrent() {
        when (_state.value.screen) {
            TvScreen.Home -> refreshHome(forceRefresh = true)
            TvScreen.History -> loadHistory()
            TvScreen.Search -> retrySearch()
            TvScreen.Detail -> if (_state.value.detailError != null) retryDetailRequest?.invoke()
            TvScreen.Player -> Unit
            TvScreen.Live -> refreshLive()
            TvScreen.Settings -> checkForAppUpdate(showError = true)
        }
    }

    fun goBack(): Boolean {
        val current = _state.value
        val handled = when (current.screen) {
            TvScreen.Player -> {
                stopHistoryRecovery()
                _state.update {
                    it.copy(
                        screen = TvScreen.Detail,
                        selectedSourceIndex = it.playerSourceIndex,
                        selectedEpisodeIndex = it.playerEpisodeIndex,
                    )
                }
                true
            }
            TvScreen.Detail -> {
                historyResumeJob?.cancel()
                detailJob?.cancel()
                retryDetailRequest = null
                _state.update { it.copy(screen = it.detailReturnScreen) }
                true
            }
            TvScreen.Settings -> {
                if (current.confluxManagerVisible) {
                    _state.update { it.copy(confluxManagerVisible = false) }
                } else if (current.customSourceManagerVisible) {
                    _state.update { it.copy(customSourceManagerVisible = false) }
                } else if (current.tvSourceEditor != null) backTvSourceEditor()
                else _state.update { it.copy(screen = current.settingsReturnScreen, settingsReturnScreen = TvScreen.Home) }
                true
            }
            TvScreen.Search, TvScreen.History -> {
                _state.update { it.copy(screen = TvScreen.Home) }
                true
            }
            TvScreen.Live -> {
                liveJob?.cancel()
                _state.update { it.copy(screen = TvScreen.Home, liveLoading = false) }
                true
            }
            TvScreen.Home -> false
        }
        if (handled && _state.value.screen == TvScreen.Home && applyPendingVideoSources()) refreshHome()
        return handled
    }

    private fun loadHomePage(reset: Boolean, forceRefresh: Boolean = false) {
        homeJob?.cancel()
        val current = _state.value
        val nextPage = if (reset) 1 else current.page + 1
        homeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    homeLoading = reset,
                    loadingMore = !reset,
                    homeError = null,
                    homeLoadMoreFailed = false,
                    page = if (reset) 1 else it.page,
                    pageCount = if (reset) 1 else it.pageCount,
                    total = if (reset) 0 else it.total,
                    homeNotice = if (reset) null else it.homeNotice,
                    movies = if (reset) emptyList() else it.movies,
                    doubanHotMovies = if (reset && current.isShowingDoubanHot) emptyList() else it.doubanHotMovies,
                )
            }
            if (current.isShowingDoubanHot) {
                loadDoubanHotPage(current, nextPage, reset, forceRefresh)
            } else {
                loadCatalogHomePage(current, nextPage, reset)
            }
        }
    }

    fun syncPlayerEpisode(episodeIndex: Int) {
        val current = _state.value
        val movie = current.detailMovie
        val episode = movie?.playSources?.getOrNull(current.playerSourceIndex)?.episodes?.getOrNull(episodeIndex)
        if (movie != null && episode != null && episode.url.isBlank()) {
            viewModelScope.launch {
                val prepared = withContext(Dispatchers.IO) {
                    runCatching { repository.prepareEpisode(movie, current.playerSourceIndex, episodeIndex) }.getOrNull()
                }
                if (prepared != null) _state.update { it.copy(detailMovie = prepared) }
            }
        }
        if (episodeIndex != current.playerEpisodeIndex &&
            current.detailMovie?.playSources?.getOrNull(current.playerSourceIndex)?.episodes?.getOrNull(episodeIndex) != null
        ) stopHistoryRecovery()
        _state.update { state ->
            val episodes = state.detailMovie
                ?.playSources
                ?.getOrNull(state.playerSourceIndex)
                ?.episodes
                .orEmpty()
            if (episodeIndex !in episodes.indices) {
                state
            } else {
                state.copy(
                    selectedSourceIndex = state.playerSourceIndex,
                    selectedEpisodeIndex = episodeIndex,
                    playerEpisodeIndex = episodeIndex,
                    playerStartPositionMs = 0L,
                )
            }
        }
    }

    private suspend fun loadDoubanHotPage(
        current: TvBoxUiState,
        nextPage: Int,
        reset: Boolean,
        forceRefresh: Boolean,
    ): Unit = coroutineScope {
        val categoryRequest = if (reset) {
            async { repository.getHomeCategoriesOrNull(current.selectedApiLineId) }
        } else {
            null
        }
        val result = try {
            doubanHotRepository.getRecentHot(page = nextPage, forceRefresh = forceRefresh)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        val doubanUnavailable = result?.items.isNullOrEmpty()
        val categories = if (doubanUnavailable) {
            categoryRequest?.cancel()
            null
        } else {
            categoryRequest?.await()
        }
        currentCoroutineContext().ensureActive()
        if (reset && (doubanUnavailable || categories.isNullOrEmpty())) {
            loadCatalogHomePage(
                current = current,
                nextPage = 1,
                reset = true,
                fromDouban = true,
                doubanUnavailable = doubanUnavailable,
            )
        } else if (result == null) {
            _state.update {
                it.copy(loadingMore = false, homeLoadMoreFailed = true)
            }
        } else {
            _state.update {
                it.copy(
                    categories = categories ?: it.categories,
                    doubanHotMovies = if (reset) {
                        result.items
                    } else {
                        (it.doubanHotMovies + result.items)
                            .distinctBy { item -> item.doubanId.ifBlank { item.title } }
                    },
                    page = result.page,
                    pageCount = result.pageCount,
                    total = result.total,
                    homeLoading = false,
                    loadingMore = false,
                    homeNotice = null,
                )
            }
        }
    }

    private suspend fun loadCatalogHomePage(
        current: TvBoxUiState,
        nextPage: Int,
        reset: Boolean,
        fromDouban: Boolean = false,
        doubanUnavailable: Boolean = false,
    ) {
        val result = try {
            val selectedTypeId = current.selectedCategoryId
            val parentTypeIds = current.childCategoryIdsForSelectedParent()
            when {
                selectedTypeId != null -> repository.getMovies(
                    apiLineId = current.selectedApiLineId,
                    page = nextPage,
                    typeId = selectedTypeId,
                )
                parentTypeIds.isNotEmpty() -> repository.getMoviesByTypeIds(
                    apiLineId = current.selectedApiLineId,
                    page = nextPage,
                    typeIds = parentTypeIds,
                )
                current.selectedParentCategoryId != null -> repository.getMovies(
                    apiLineId = current.selectedApiLineId,
                    page = nextPage,
                    typeId = current.selectedParentCategoryId,
                )
                reset -> repository.loadAvailableHomeCatalog(current.selectedApiLineId)
                else -> repository.getHomeCatalogMovies(current.selectedApiLineId, nextPage)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            _state.update {
                if (reset) it.copy(homeLoading = false, homeError = error.userMessage())
                else it.copy(loadingMore = false, homeLoadMoreFailed = true)
            }
            return
        }
        currentCoroutineContext().ensureActive()
        if (result == null) {
            _state.update {
                it.copy(
                    homeLoading = false,
                    loadingMore = false,
                    doubanHotFallbackActive = fromDouban || it.doubanHotFallbackActive,
                    homeError = "暂时无法从任何视频源加载影片，请重试",
                )
            }
            return
        }

        val lineChanged = result.apiLine.id != current.selectedApiLineId
        val categories = result.categories.ifEmpty {
            val existing = if (lineChanged) emptyList() else current.categories
            if (reset && existing.isEmpty()) {
                repository.getHomeCategoriesOrNull(result.apiLine.id).orEmpty()
            } else {
                existing
            }
        }
        currentCoroutineContext().ensureActive()
        val notice = when {
            doubanUnavailable -> "豆瓣热播暂时不可用，已显示${result.apiLine.name}最近更新"
            lineChanged -> "已切换到${result.apiLine.name}"
            else -> null
        }
        _state.update {
            it.copy(
                selectedApiLineId = result.apiLine.id,
                categories = categories,
                movies = if (reset) {
                    result.movies
                } else {
                    (it.movies + result.movies).distinctBy { movie -> "${movie.apiLineId}-${movie.id}" }
                }.also { list ->
                    com.tvbox.app.conflux.ConfluxLog.add(
                        "界面合并 p${result.page}: 本页${result.movies.size}条 合计${list.size}条 " +
                            "pageCount=${result.pageCount} total=${result.total}",
                    )
                },
                page = result.page,
                pageCount = result.pageCount,
                total = result.total,
                homeLoading = false,
                loadingMore = false,
                doubanHotFallbackActive = fromDouban || it.doubanHotFallbackActive,
                homeNotice = if (reset) notice else it.homeNotice,
                homeError = if (result.movies.isEmpty() && reset) "当前没有影片" else null,
            )
        }
    }

    private suspend fun findPlayableDoubanMovie(title: String, apiLineId: String): Movie? {
        val keyword = title.trim()
        if (keyword.isBlank()) return null
        val movies = repository.getMovies(
            apiLineId = apiLineId,
            page = 1,
            keyword = keyword,
        ).movies
        val matchedIndex = findBestTitleMatchIndex(keyword, movies.map { it.name }) ?: return null
        return movies.getOrNull(matchedIndex)
    }

    private fun loadHistory() {
        viewModelScope.launch {
            runCatching { historyRepository.getHistory() }
                .onSuccess { history ->
                    _state.update { it.copy(historyItems = history) }
                }
        }
    }

    private fun refreshPlaybackHealth() {
        viewModelScope.launch {
            runCatching { playbackHealthRepository.getSnapshot() }
                .onSuccess { snapshot ->
                    _state.update { it.copy(playbackHealth = snapshot) }
                }
        }
    }

    private fun saveSettings(settings: AppSettings) {
        val previous = settingsWriteJob
        settingsWriteJob = viewModelScope.launch {
            previous?.join()
            runCatching { appSettingsRepository.saveSettings(settings) }
        }
    }

    private fun recordPlaybackIssue(state: TvBoxUiState, issueType: PlaybackIssueType) {
        val key = state.playbackHealthKeyOrNull() ?: return
        viewModelScope.launch {
            runCatching {
                playbackHealthRepository.recordIssue(
                    key = key,
                    issueType = issueType,
                    nowMs = System.currentTimeMillis(),
                )
            }.onSuccess { snapshot ->
                _state.update { it.copy(playbackHealth = snapshot) }
            }
        }
    }

    private fun loadLiveChannels() {
        val current = _state.value
        if (current.screen != TvScreen.Live) return
        liveJob?.cancel()
        _state.update { it.copy(liveLoading = true, liveError = null) }
        if (!current.appSettingsLoaded) return
        val sources = current.appSettings.tvSources
        liveJob = viewModelScope.launch {
            try {
                val channels = liveRepository.getChannels(sources)
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        liveChannels = channels,
                        liveChannelIndex = it.liveChannelIndex.coerceIn(0, channels.lastIndex.coerceAtLeast(0)),
                        liveLineIndex = 0,
                        liveLoading = false,
                        liveError = null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        liveChannels = emptyList(),
                        liveLoading = false,
                        liveError = error.userMessage(),
                    )
                }
            }
        }
    }

    private fun resolveBestPlaybackSourceIndex(
        state: TvBoxUiState,
        movie: Movie,
        requestedSourceIndex: Int,
        episodeIndex: Int,
    ): Int {
        val safeRequestedSourceIndex = requestedSourceIndex.coerceIn(
            0,
            movie.playSources.lastIndex.coerceAtLeast(0),
        )
        if (!state.appSettings.playbackAgentAutoSwitchEnabled) {
            return safeRequestedSourceIndex
        }
        return playbackAgent.selectBestSource(
            movie = movie,
            requestedSourceIndex = safeRequestedSourceIndex,
            episodeIndex = episodeIndex,
            healthSnapshot = state.playbackHealth,
        )?.sourceIndex ?: safeRequestedSourceIndex
    }

    fun openVideoApiConfigDialog() {
        closeVideoApiConfigDialog(stopOnly = true)
        lateinit var server: PhoneFormServer
        server = videoApiConfigServer(
            scope = viewModelScope,
            onSubmit = { entries ->
                withContext(Dispatchers.Main.immediate) {
                    if (activeVideoConfigServer !== server || !server.isSessionActive ||
                        _state.value.screen != TvScreen.Settings
                    ) {
                        PhoneFormSubmission.Inactive("电视已离开此配置会话，请重新扫码。")
                    } else {
                        applyCustomVideoApisFromPhone(entries)
                    }
                }
            },
            onExpired = {
                withContext(Dispatchers.Main.immediate) {
                    if (activeVideoConfigServer === server && _state.value.videoApiConfigSavedMessage == null) {
                        _state.update {
                            it.copy(videoApiConfigServerUrl = null, videoApiConfigServerError = "二维码已过期，请重新生成。")
                        }
                    }
                }
            },
        )
        activeVideoConfigServer = server
        _state.update {
            it.copy(
                videoApiConfigDialogVisible = true,
                videoApiConfigServerUrl = null,
                videoApiConfigServerError = null,
                videoApiConfigSavedMessage = null,
            )
        }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { server.start() } }
                .onSuccess { url ->
                    if (activeVideoConfigServer === server && server.isSessionActive) {
                        _state.update {
                            if (it.videoApiConfigSavedMessage != null) it
                            else it.copy(
                                videoApiConfigServerUrl = url,
                                videoApiConfigServerUrls = server.sessionUrls,
                                videoApiConfigServerError = null,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (activeVideoConfigServer === server) {
                        _state.update {
                            it.copy(videoApiConfigServerUrl = null, videoApiConfigServerError = "启动配置服务失败：${error.userMessage()}")
                        }
                    }
                }
        }
    }

    fun requestVideoApiImportFile() {
        _state.update { it.copy(videoApiImportRequested = true) }
    }

    fun consumeVideoApiImportRequest() {
        _state.update { it.copy(videoApiImportRequested = false) }
    }

    /** 从 txt 文本批量导入接口，返回错误信息（null 表示成功）。 */
    fun importVideoApisFromText(text: String): String? {
        return when (val result = applyCustomVideoApisFromPhone(text)) {
            is PhoneFormSubmission.Invalid -> result.message
            else -> null
        }
    }

    fun closeVideoApiConfigDialog() {
        closeVideoApiConfigDialog(stopOnly = false)
    }

    private fun closeVideoApiConfigDialog(stopOnly: Boolean) {
        activeVideoConfigServer?.stop()
        activeVideoConfigServer = null
        if (!stopOnly) {
            _state.update {
                it.copy(
                    videoApiConfigDialogVisible = false,
                    videoApiConfigServerUrl = null,
                    videoApiConfigServerError = null,
                    videoApiConfigSavedMessage = null,
                )
            }
        }
    }

    private fun applyCustomVideoApisFromPhone(entriesText: String): PhoneFormSubmission {
        val parsed = parseVideoApiEntries(entriesText)
        if (parsed.error != null) return PhoneFormSubmission.Invalid(parsed.error)
        if (parsed.lines.isEmpty()) return PhoneFormSubmission.Invalid("没有可添加的接口，请每行写一个。")

        val currentSettings = _state.value.appSettings
        val newLines = parsed.lines.map { (name, url) ->
            CustomVideoApiLine(
                id = customVideoApiLineId(url),
                name = name,
                baseUrl = url,
            )
        }
        // 自动去重：同一地址（忽略 http/https、大小写、结尾斜杠）只保留一条，
        // 导入列表内部重复的也一并合并掉。
        val knownKeys = currentSettings.customVideoApiLines
            .map { apiLineKey(it.baseUrl) }
            .toMutableSet()
        val uniqueNewLines = newLines.filter { knownKeys.add(apiLineKey(it.baseUrl)) }
        val merged = currentSettings.customVideoApiLines + uniqueNewLines
        val settings = currentSettings.copy(
            homeApiLineId = uniqueNewLines.first().id,
            customVideoApiLines = merged,
        )
        saveSettings(settings)
        repository.updateCustomApiLines(settings.customVideoApiLines.toApiLines())
        applyDisabledApiLines(settings)
        _state.update {
            it.copy(
                apiLines = repository.apiLines.filterBySourceSwitches(settings),
                selectedApiLineId = uniqueNewLines.first().id,
                appSettings = settings,
                selectedParentCategoryId = null,
                selectedCategoryId = null,
                categories = emptyList(),
                movies = emptyList(),
                page = 1,
                pageCount = 1,
                total = 0,
                homeError = null,
                videoApiConfigServerUrl = null,
                videoApiConfigServerUrls = emptyList(),
                videoApiConfigServerError = null,
                videoApiConfigSavedMessage = if (uniqueNewLines.size < newLines.size) {
                    "已添加 ${uniqueNewLines.size} 个视频接口（自动去重 ${newLines.size - uniqueNewLines.size} 条），共 ${merged.size} 个"
                } else {
                    "已添加 ${uniqueNewLines.size} 个视频接口，共 ${merged.size} 个"
                },
            )
        }
        refreshHome()
        return PhoneFormSubmission.Accepted
    }

    override fun onCleared() {
        closeTvSourceQr()
        activeVideoConfigServer?.stop()
        activeVideoConfigServer = null
        super.onCleared()
    }
}

internal fun TvBoxUiState.historyPlaybackTarget(): Pair<Int, Int>? {
    val resume = historyResume ?: return null
    return detailMovie?.playSources.orEmpty().withIndex().firstNotNullOfOrNull { (index, source) ->
        val episodeIndex = source.resumeEpisodeIndex(resume.item)
        if (index != playerSourceIndex && episodeIndex != null &&
            source.episodes[episodeIndex].url !in resume.failedUrls
        ) index to episodeIndex else null
    }
}

private fun TvBoxUiState.applyResumeCandidate(item: WatchHistoryItem, candidate: Movie): TvBoxUiState {
    val resume = historyResume ?: return this
    if (!resume.recoveryEnabled || (screen != TvScreen.Detail && screen != TvScreen.Player)) return this
    val active = detailMovie
    val knownUrls = active?.playSources.orEmpty().mapNotNull { source ->
        source.resumeEpisodeIndex(item)?.let { source.episodes[it].url }
    }.toMutableSet()
    val matches = candidate.playSources.filter { source ->
        source.resumeEpisodeIndex(item)?.let { knownUrls.add(source.episodes[it].url) } == true
    }
    if (matches.isEmpty()) return this
    if (active != null) return copy(detailMovie = active.copy(playSources = active.playSources + matches))

    val episodeIndex = matches.first().resumeEpisodeIndex(item) ?: return this
    return copy(
        detailMovie = candidate.copy(playSources = matches),
        detailLoading = false, detailError = null,
        selectedSourceIndex = 0, playerSourceIndex = 0,
        selectedEpisodeIndex = episodeIndex, playerEpisodeIndex = episodeIndex,
        playerStartPositionMs = item.positionMs.coerceAtLeast(0L),
        playerCanSkipIntro = false, playerPlayWhenReady = true,
        screen = TvScreen.Player,
    )
}

private fun TvBoxUiState.appendDetailSources(update: MovieDetailUpdate): TvBoxUiState {
    val active = detailMovie ?: return this
    if (active.id != update.movie.id || active.apiLineId != update.movie.apiLineId ||
        (screen != TvScreen.Player && screen != TvScreen.Detail)
    ) return this

    // Keep every existing playlist at its original index so the player never reloads it.
    val knownPlaylists = active.playSources.mapTo(mutableSetOf()) { source -> source.episodes.map { it.url } }
    val newSources = update.movie.playSources.filter { source ->
        knownPlaylists.add(source.episodes.map { it.url })
    }
    return copy(
        detailMovie = if (newSources.isEmpty()) active else active.copy(playSources = active.playSources + newSources),
        detailCompletedSources = update.completedSources,
        detailTotalSources = update.totalSources,
    )
}

private fun Throwable.userMessage(): String {
    return localizedMessage?.takeIf { it.isNotBlank() } ?: "网络请求失败，请稍后重试"
}

private fun TvBoxUiState.childCategoryIdsForSelectedParent(): List<Int> {
    val parentId = selectedParentCategoryId ?: return emptyList()
    return categories
        .filter { it.parentId == parentId }
        .map { it.id }
}

private fun TvBoxUiState.playbackHealthKeyOrNull(): String? {
    val movie = detailMovie ?: return null
    val source = movie.playSources.getOrNull(playerSourceIndex) ?: return null
    if (source.episodes.getOrNull(playerEpisodeIndex)?.url.isNullOrBlank()) return null
    return playbackHealthKey(
        movieId = movie.id,
        episodeIndex = playerEpisodeIndex,
        source = source,
    )
}

private fun String.normalizeAiMatchText(): String {
    return lowercase().filter { it.isLetterOrDigit() }
}

/** 判断两个接口地址是否算同一个：忽略协议、大小写和结尾斜杠。 */
private fun apiLineKey(baseUrl: String): String =
    baseUrl.trim()
        .lowercase()
        .removePrefix("https://")
        .removePrefix("http://")
        .trimEnd('/')

private fun customVideoApiLineId(baseUrl: String): String {
    return "custom_" + Integer.toUnsignedString(baseUrl.lowercase().hashCode(), 36)
}

private fun normalizeMacCmsApiUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }
    val withoutQuery = trimmed.substringBefore('?').substringBefore('#').trimEnd('/')
    if (withoutQuery.length <= "http://".length) return null
    return "$withoutQuery/"
}



private class DefaultAppUpdateRepositoryPlaceholder : AppUpdateRepository {
    override suspend fun checkForUpdate(currentVersionCode: Long): AppUpdate? = null
    override suspend fun downloadUpdate(update: AppUpdate, onProgress: (Int) -> Unit): java.io.File {
        error("AppUpdateRepository is not configured")
    }
}

private class DefaultAppSettingsRepositoryPlaceholder : AppSettingsRepository {
    override suspend fun getSettings(): AppSettings = AppSettings()
    override suspend fun saveSettings(settings: AppSettings): AppSettings = settings
}

private class DefaultPlaybackHealthRepositoryPlaceholder : PlaybackHealthRepository {
    override suspend fun getSnapshot(): PlaybackHealthSnapshot = PlaybackHealthSnapshot()
    override suspend fun recordIssue(
        key: String,
        issueType: PlaybackIssueType,
        nowMs: Long,
    ): PlaybackHealthSnapshot = PlaybackHealthSnapshot()

    override suspend fun recordSuccess(key: String, nowMs: Long): PlaybackHealthSnapshot = PlaybackHealthSnapshot()

    override suspend fun clear(): PlaybackHealthSnapshot = PlaybackHealthSnapshot()
}

private data class ParsedVideoApiEntries(
    val lines: List<Pair<String, String>>,
    val error: String? = null,
)

/** 每行一个接口：`名称,地址` / `名称|地址` / `地址`；不限条数。 */
private fun parseVideoApiEntries(text: String): ParsedVideoApiEntries {
    val result = mutableListOf<Pair<String, String>>()
    val invalid = mutableListOf<String>()
    var index = 0
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEach
        index++
        val name: String
        val urlRaw: String
        when {
            line.contains(',') -> {
                val parts = line.split(',', limit = 2)
                name = parts[0].trim()
                urlRaw = parts[1].trim()
            }
            line.contains('|') -> {
                val parts = line.split('|', limit = 2)
                name = parts[0].trim()
                urlRaw = parts[1].trim()
            }
            line.contains('\t') -> {
                val parts = line.split('\t', limit = 2)
                name = parts[0].trim()
                urlRaw = parts[1].trim()
            }
            else -> {
                val parts = line.split(Regex("\\s+"))
                val last = parts.last()
                if (last.startsWith("http://", true) || last.startsWith("https://", true)) {
                    name = line.removeSuffix(last).trim()
                    urlRaw = last
                } else {
                    name = ""
                    urlRaw = line
                }
            }
        }
        val url = normalizeMacCmsApiUrl(urlRaw)
        if (url == null) {
            invalid += "第 $index 行地址无效"
            return@forEach
        }
        val finalName = name.ifBlank {
            runCatching { java.net.URI(url).host }.getOrNull()?.substringAfterLast('.')?.ifBlank { null } ?: "接口 $index"
        }
        result += finalName to url
    }
    if (invalid.isNotEmpty()) {
        return ParsedVideoApiEntries(emptyList(), invalid.take(3).joinToString("；") + if (invalid.size > 3) "…" else "")
    }
    val deduped = result.distinctBy { it.second.lowercase() }
    return ParsedVideoApiEntries(deduped)
}
