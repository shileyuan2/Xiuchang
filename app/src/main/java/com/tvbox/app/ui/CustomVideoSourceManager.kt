package com.tvbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tvbox.app.domain.CustomVideoApiLine
import com.tvbox.app.ui.components.PageSurface
import com.tvbox.app.ui.theme.TvColors

/** 自定义视频源管理：一条一条地删，删完首页和搜索都不再出现。 */
@Composable
internal fun CustomVideoSourceManager(state: TvBoxUiState, actions: TvBoxViewModel) {
    val lines = state.appSettings.customVideoApiLines
    val disabledIds = state.appSettings.disabledApiLineIds.toSet()
    var pendingDelete by remember { mutableStateOf<CustomVideoApiLine?>(null) }
    var clearAllConfirm by remember { mutableStateOf(false) }
    val firstRowFocus = remember { FocusRequester() }
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) runCatching { firstRowFocus.requestFocus() }
    }

    if (clearAllConfirm) {
        DeleteAllConfirmDialog(
            count = lines.size,
            onConfirm = {
                actions.clearCustomVideoApiLines()
                clearAllConfirm = false
            },
            onDismiss = { clearAllConfirm = false },
        )
    }

    pendingDelete?.let { target ->
        DeleteSourceConfirmDialog(
            name = target.name,
            onConfirm = {
                actions.removeCustomVideoApiLine(target.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    PageSurface { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("自定义视频源", style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (lines.isNotEmpty()) {
                        SettingsActionButton("全部删除", { clearAllConfirm = true })
                    }
                    SettingsActionButton("返回", { actions.closeCustomSourceManager() })
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "共 ${lines.size} 条。选中一条按 OK 开关它，关掉的源不参与首页和搜索；按右方向键到「删除」可删掉这一条。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            if (lines.isEmpty()) {
                Text("还没有自定义视频源。用扫码或 U 盘 txt 添加。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(lines, key = { it.id }) { line ->
                        CustomSourceRow(
                            line = line,
                            enabled = line.id !in disabledIds,
                            onToggle = { enabled -> actions.setApiLineEnabled(line.id, enabled) },
                            modifier = if (line.id == lines.first().id) Modifier.focusRequester(firstRowFocus) else Modifier,
                            onClick = { pendingDelete = line },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomSourceRow(
    line: CustomVideoApiLine,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    // 0 = 整条（开关）有焦点，1 = 删除按钮有焦点，-1 = 都没有。电视遥控器按右方向键在两者间移动。
    var focusTarget by remember { mutableIntStateOf(-1) }
    val shape = RoundedCornerShape(10.dp)
    val mainShape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(
                2.dp,
                if (focusTarget >= 0) TvColors.Accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape,
            )
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(mainShape)
                .background(if (focusTarget == 0) TvColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
                .clickable { onToggle(!enabled) }
                .onFocusChanged { if (it.isFocused) focusTarget = 0 }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    line.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (enabled) line.baseUrl else "已关闭 · ${line.baseUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (enabled) "开" else "关",
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) TvColors.Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
            )
            Switch(checked = enabled, onCheckedChange = null)
        }
        Text(
            "删除",
            color = if (focusTarget == 1) Color.White else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (focusTarget == 1) TvColors.Accent else Color.Transparent)
                .clickable { onClick() }
                .onFocusChanged { if (it.isFocused) focusTarget = 1 }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun DeleteAllConfirmDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 540.dp),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("删除全部 $count 个视频源？", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "内置源不受影响；删掉的自定义源首页和搜索都不再出现，需要时可重新扫码或导入。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagerDialogButton("取消", primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                    ManagerDialogButton("全部删除", primary = true, modifier = Modifier.weight(1f), onClick = onConfirm)
                }
            }
        }
    }
}

@Composable
private fun DeleteSourceConfirmDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 520.dp),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("删除这个视频源？", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagerDialogButton("取消", primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                    ManagerDialogButton("删除", primary = true, modifier = Modifier.weight(1f), onClick = onConfirm)
                }
            }
        }
    }
}

@Composable
private fun ManagerDialogButton(
    text: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(12.dp)
    val accent = TvColors.Accent
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    Box(
        modifier
            .heightIn(min = 54.dp)
            .clip(shape)
            .background(if (focused) accent else if (primary) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(3.dp, if (focused) Color.White else Color.Transparent, shape)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (focused) Color.White else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
