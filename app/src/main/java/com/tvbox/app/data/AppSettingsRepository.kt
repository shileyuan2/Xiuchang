package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.AiModelConfig
import com.tvbox.app.domain.AiProviders
import com.tvbox.app.domain.AppSettings
import com.tvbox.app.domain.CustomAiConfig
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.domain.TvSourceSettings
import com.tvbox.app.domain.TvFontScale
import com.tvbox.app.domain.TvTheme
import com.tvbox.app.domain.VideoScaleMode
import com.tvbox.app.domain.MAX_INTRO_SKIP_SECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.withContext

interface AppSettingsRepository {
    suspend fun getSettings(): AppSettings
    suspend fun saveSettings(settings: AppSettings): AppSettings
}

class SharedAppSettingsRepository(context: Context) : AppSettingsRepository {
    private val prefs = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    /**
     * 只有“视频源”相关配置会保留：自定义视频接口、首页默认源、电视源、是否已选过源。
     * 其余开关与播放偏好每次启动都回到默认值，保证每次打开都像新装一样干净。
     */
    override suspend fun getSettings(): AppSettings = withContext(Dispatchers.IO) {
        val raw = AppSettings(
            homeApiLineId = prefs.getString(KEY_HOME_API_LINE_ID, AppSettings().homeApiLineId)
                ?: AppSettings().homeApiLineId,
            homeSourcePromptHandled = prefs.getBoolean(KEY_HOME_SOURCE_PROMPT_HANDLED, false),
            customVideoApiLines = readCustomVideoApiLines(),
            builtinSourcesEnabled = prefs.getBoolean(KEY_BUILTIN_SOURCES_ENABLED, true),
            customSourcesEnabled = prefs.getBoolean(KEY_CUSTOM_SOURCES_ENABLED, true),
            confluxSourcesEnabled = prefs.getBoolean(KEY_CONFLUX_SOURCES_ENABLED, true),
            favoriteApiLineIds = readFavoriteApiLineIds(),
            disabledApiLineIds = readStringList(KEY_DISABLED_API_LINE_IDS),
            adFilterEnabled = prefs.getBoolean(KEY_AD_FILTER_ENABLED, true),
            tvSources = runCatching {
                json.decodeFromString<TvSourceSettings>(prefs.getString(KEY_TV_SOURCES, "{}").orEmpty())
            }.getOrDefault(TvSourceSettings()),
        )
        val sanitized = AppSettings().copy(
            homeApiLineId = raw.homeApiLineId,
            homeSourcePromptHandled = raw.homeSourcePromptHandled,
            customVideoApiLines = raw.customVideoApiLines,
            builtinSourcesEnabled = raw.builtinSourcesEnabled,
            customSourcesEnabled = raw.customSourcesEnabled,
            confluxSourcesEnabled = raw.confluxSourcesEnabled,
            favoriteApiLineIds = raw.favoriteApiLineIds,
            disabledApiLineIds = raw.disabledApiLineIds,
            adFilterEnabled = raw.adFilterEnabled,
            tvSources = raw.tvSources,
        )
        saveSettings(sanitized)
        sanitized
    }

    override suspend fun saveSettings(settings: AppSettings): AppSettings = withContext(Dispatchers.IO) {
        prefs.edit()
            .putString(KEY_HOME_API_LINE_ID, settings.homeApiLineId)
            .putBoolean(KEY_HOME_SOURCE_PROMPT_HANDLED, settings.homeSourcePromptHandled)
            .putString(KEY_CUSTOM_VIDEO_API_LINES, json.encodeToString(settings.customVideoApiLines))
            .putBoolean(KEY_BUILTIN_SOURCES_ENABLED, settings.builtinSourcesEnabled)
            .putBoolean(KEY_CUSTOM_SOURCES_ENABLED, settings.customSourcesEnabled)
            .putBoolean(KEY_CONFLUX_SOURCES_ENABLED, settings.confluxSourcesEnabled)
            .putString(KEY_FAVORITE_API_LINE_IDS, json.encodeToString(settings.favoriteApiLineIds))
            .putString(KEY_DISABLED_API_LINE_IDS, json.encodeToString(settings.disabledApiLineIds))
            .putBoolean(KEY_AD_FILTER_ENABLED, settings.adFilterEnabled)
            .putString(KEY_THEME, settings.theme.storageKey)
            .putString(KEY_FONT_SCALE, settings.fontScale.storageKey)
            .putString(KEY_AI_PROVIDER_ID, settings.aiProviderId)
            .putString(KEY_AI_MODEL_CONFIGS, json.encodeToString(settings.aiModelConfigs))
            .putString(KEY_CUSTOM_AI_CONFIG, settings.customAiConfig?.let { json.encodeToString(it) })
            .remove(KEY_AI_MODEL_NAME)
            .remove(KEY_AI_API_KEY)
            .putBoolean(KEY_CHECK_UPDATES_ON_STARTUP, settings.checkUpdatesOnStartup)
            .putBoolean(KEY_PLAYBACK_AGENT_AUTO_SWITCH, settings.playbackAgentAutoSwitchEnabled)
            .putString(KEY_VIDEO_SCALE_MODE, settings.videoScaleMode.storageKey)
            .putString(KEY_DEVICE_MODE, settings.deviceMode.storageKey)
            .putInt(KEY_INTRO_SKIP_DEFAULT, settings.defaultIntroSkipSeconds.coerceIn(0, MAX_INTRO_SKIP_SECONDS))
            .putString(KEY_INTRO_SKIP_OVERRIDES, json.encodeToString(settings.introSkipOverrides))
            .putString(KEY_TV_SOURCES, json.encodeToString(settings.tvSources))
            .apply()
        settings
    }

    private fun readStringList(key: String): List<String> {
        val raw = prefs.getString(key, "[]").orEmpty()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun readFavoriteApiLineIds(): List<String> {
        val raw = prefs.getString(KEY_FAVORITE_API_LINE_IDS, "[]").orEmpty()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun readCustomVideoApiLines(): List<CustomVideoApiLine> {
        val raw = prefs.getString(KEY_CUSTOM_VIDEO_API_LINES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<CustomVideoApiLine>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun readAiModelConfigs(providerId: String): Map<String, AiModelConfig> {
        val raw = prefs.getString(KEY_AI_MODEL_CONFIGS, null)
        if (raw != null) {
            return runCatching { json.decodeFromString<Map<String, AiModelConfig>>(raw) }
                .getOrDefault(emptyMap())
        }
        val model = prefs.getString(KEY_AI_MODEL_NAME, null)
        val key = prefs.getString(KEY_AI_API_KEY, null)
        val provider = AiProviders.find(providerId)
        if (provider.isCustom || (model == null && key == null)) return emptyMap()
        return mapOf(provider.id to AiModelConfig(model.orEmpty(), key.orEmpty()))
    }

    private companion object {
        const val KEY_HOME_API_LINE_ID = "home_api_line_id"
        const val KEY_HOME_SOURCE_PROMPT_HANDLED = "home_source_prompt_handled"
        const val KEY_CUSTOM_VIDEO_API_LINES = "custom_video_api_lines"
        const val KEY_BUILTIN_SOURCES_ENABLED = "builtin_sources_enabled"
        const val KEY_CUSTOM_SOURCES_ENABLED = "custom_sources_enabled"
        const val KEY_CONFLUX_SOURCES_ENABLED = "conflux_sources_enabled"
        const val KEY_FAVORITE_API_LINE_IDS = "favorite_api_line_ids"
        const val KEY_DISABLED_API_LINE_IDS = "disabled_api_line_ids"
        const val KEY_AD_FILTER_ENABLED = "ad_filter_enabled"
        const val KEY_THEME = "theme"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_AI_PROVIDER_ID = "ai_provider_id"
        const val KEY_AI_MODEL_NAME = "ai_model_name"
        const val KEY_AI_API_KEY = "ai_api_key"
        const val KEY_AI_MODEL_CONFIGS = "ai_model_configs"
        const val KEY_CUSTOM_AI_CONFIG = "custom_ai_config"
        const val KEY_CHECK_UPDATES_ON_STARTUP = "check_updates_on_startup"
        const val KEY_PLAYBACK_AGENT_AUTO_SWITCH = "playback_agent_auto_switch"
        const val KEY_VIDEO_SCALE_MODE = "video_scale_mode"
        const val KEY_DEVICE_MODE = "device_mode"
        const val KEY_INTRO_SKIP_DEFAULT = "intro_skip_default_seconds"
        const val KEY_INTRO_SKIP_OVERRIDES = "intro_skip_movie_overrides"
        const val KEY_TV_SOURCES = "tv_sources"
    }
}
