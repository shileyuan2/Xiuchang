package com.tvbox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.BuildConfig
import com.tvbox.app.ui.components.PageSurface

@Composable
internal fun SettingsScreen(state: TvBoxUiState, actions: TvBoxViewModel) {
    val settings = state.appSettings
    var introEditorVisible by remember { mutableStateOf(false) }
    val homeSourceFocus = remember { FocusRequester() }
    val tvSourcesFocus = remember { FocusRequester() }
    var sourcePickerOpened by remember { mutableStateOf(false) }
    LaunchedEffect(state.homeSourcePicker != null) {
        if (state.homeSourcePicker != null) {
            sourcePickerOpened = true
        } else if (sourcePickerOpened) {
            sourcePickerOpened = false
            runCatching { homeSourceFocus.requestFocus() }
        }
    }
    var tvSourcesOpened by remember { mutableStateOf(false) }
    LaunchedEffect(state.tvSourceEditor != null) {
        if (state.tvSourceEditor != null) {
            tvSourcesOpened = true
        } else if (tvSourcesOpened) {
            tvSourcesOpened = false
            runCatching { tvSourcesFocus.requestFocus() }
        }
    }

    if (state.videoApiConfigDialogVisible) {
        PhoneConfigDialog(
            title = "扫码添加视频接口",
            instructions = "手机扫码后，把要加的接口逐行粘贴进去（名称,地址 或只写地址），一次可以加任意多条。打不开就检查：手机与电视是否同一 Wi-Fi、路由器是否开了 AP 隔离或访客网络。",
            url = state.videoApiConfigServerUrl,
            altUrls = state.videoApiConfigServerUrls,
            savedMessage = state.videoApiConfigSavedMessage,
            error = state.videoApiConfigServerError,
            onRegenerate = actions::openVideoApiConfigDialog,
            onClose = actions::closeVideoApiConfigDialog,
        )
    }

    if (state.confluxManagerVisible) {
        ConfluxManagerScreen(state, actions)
        return
    }

    if (state.customSourceManagerVisible) {
        CustomVideoSourceManager(state, actions)
        return
    }

    state.tvSourceEditor?.let { editorState ->
        TvSourceManager(editorState, settings.tvSources.customSources, actions)
        return
    }

    if (introEditorVisible) {
        IntroSkipDialog(
            seconds = settings.defaultIntroSkipSeconds,
            onDismiss = { introEditorVisible = false },
            onSave = actions::updateDefaultIntroSkipSeconds,
        )
    }

    PageSurface { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("设置", style = MaterialTheme.typography.headlineLarge)
                SettingsActionButton("返回", { actions.goBack() })
            }
            Spacer(Modifier.height(18.dp))
            SettingsColumns(
                modifier = Modifier.weight(1f),
                left = {
                    SettingsGroup("播放") {
                        SettingsRow(
                            "默认跳过片头",
                            introSkipLabel(settings.defaultIntroSkipSeconds),
                            onClick = { introEditorVisible = true },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            "自动换线",
                            settings.playbackAgentAutoSwitchEnabled,
                            actions::updatePlaybackAgentAutoSwitch,
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            "过滤源内广告",
                            settings.adFilterEnabled,
                            actions::updateAdFilter,
                        )
                    }
                },
                right = {
                    SettingsGroup("内置数据源") {
                        SettingsSwitchRow(
                            "启用内置数据源",
                            settings.builtinSourcesEnabled,
                            actions::setBuiltinSourcesEnabled,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "内置源数量",
                            "${state.apiLines.count { line -> settings.customVideoApiLines.none { it.id == line.id } }} 个",
                            onClick = {},
                        )
                        SettingsDivider()
                        SettingsRow(
                            "一键关闭全部 CMS 源",
                            when {
                                !settings.builtinSourcesEnabled && !settings.customSourcesEnabled -> "已全部关闭，点一下恢复"
                                settings.builtinSourcesEnabled && settings.customSourcesEnabled -> "内置＋自定义一起关，扩展源不受影响"
                                else -> "部分已关闭，点一下全部关闭"
                            },
                            onClick = actions::toggleAllCmsSources,
                        )
                    }
                    SettingsGroup("扩展源（Conflux）") {
                        SettingsSwitchRow(
                            "启用扩展源",
                            settings.confluxSourcesEnabled,
                            actions::setConfluxSourcesEnabled,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "管理扩展源",
                            "${state.confluxPackages.size} 个 · 订阅 / 开关 / 删除",
                            enabled = state.appSettingsLoaded,
                            onClick = actions::openConfluxManager,
                        )
                    }
                    SettingsGroup("自定义数据源") {
                        SettingsSwitchRow(
                            "启用自定义数据源",
                            settings.customSourcesEnabled,
                            actions::setCustomSourcesEnabled,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "管理自定义视频源",
                            "${settings.customVideoApiLines.size} 个 · 可逐条删除",
                            enabled = state.appSettingsLoaded,
                            onClick = actions::openCustomSourceManager,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "扫码添加视频接口",
                            "手机扫码",
                            enabled = state.appSettingsLoaded,
                            onClick = actions::openVideoApiConfigDialog,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "从文件导入接口",
                            "U盘 / 本地 txt",
                            enabled = state.appSettingsLoaded,
                            onClick = actions::requestVideoApiImportFile,
                        )
                    }
                    SettingsGroup("电视源") {
                        SettingsSwitchRow(
                            "使用内置默认源",
                            settings.tvSources.useDefaultSources,
                            actions::setDefaultTvSources,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "自定义电视源",
                            "${settings.tvSources.customSources.size} 个来源",
                            enabled = state.appSettingsLoaded,
                            modifier = Modifier.focusRequester(tvSourcesFocus),
                            onClick = actions::openTvSourceManager,
                        )
                    }
                    SettingsGroup("更新") {
                        SettingsSwitchRow(
                            "启动时检查更新",
                            settings.checkUpdatesOnStartup,
                            actions::updateStartupUpdateCheck,
                        )
                        SettingsDivider()
                        SettingsRow(
                            "立即检查更新",
                            if (state.updateChecking) "检查中…" else "v${BuildConfig.VERSION_NAME}",
                        ) { if (!state.updateChecking) actions.checkForAppUpdate(showError = true) }
                        state.updateError?.let {
                            Text(
                                it,
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        state.updateNotice?.let {
                            Text(
                                it,
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    SettingsGroup("关于") {
                        SettingsRow("版本", "v${BuildConfig.VERSION_NAME}", onClick = {})
                    }
                },
            )
        }
    }
}

@Composable
private fun SettingsColumns(
    modifier: Modifier = Modifier,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val spacing = Arrangement.spacedBy(16.dp)
        val scroll = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)
        if (maxWidth >= 640.dp) {
            Row(scroll, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = spacing, content = left)
                Column(Modifier.weight(1f), verticalArrangement = spacing, content = right)
            }
        } else {
            Column(scroll, verticalArrangement = spacing) {
                left()
                right()
            }
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.titleSmall)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        ) {
            Column(Modifier.padding(1.dp), content = content)
        }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
}

@Composable
internal fun SettingsRow(
    title: String,
    value: String = "",
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    valueMaxLines: Int = 1,
    onClick: () -> Unit,
) {
    SettingsRowContent(
        title, value, enabled,
        input = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        modifier = modifier,
        valueMaxLines = valueMaxLines,
    ) {
        Text("›", Modifier.clearAndSetSemantics { }, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun SettingsSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SettingsRowContent(
        title, if (checked) "开启" else "关闭", enabled = true,
        input = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        announceValue = false,
    ) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsRowContent(
    title: String,
    value: String,
    enabled: Boolean,
    input: Modifier,
    modifier: Modifier = Modifier,
    announceValue: Boolean = true,
    valueMaxLines: Int = 1,
    trailing: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (focused) colors.primary.copy(alpha = 0.13f) else Color.Transparent)
            .border(2.dp, if (focused) colors.primary else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .then(input)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, Modifier.weight(1f), color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (value.isNotEmpty()) {
            Box(Modifier.weight(0.9f), contentAlignment = Alignment.CenterEnd) {
                Text(
                    value,
                    if (announceValue) Modifier else Modifier.clearAndSetSemantics { },
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = valueMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}
