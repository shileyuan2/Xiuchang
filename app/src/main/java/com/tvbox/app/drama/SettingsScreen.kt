package com.tvbox.app.drama

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tvbox.app.BuildConfig
import com.tvbox.app.data.DefaultAppUpdateRepository
import kotlinx.coroutines.launch
import java.io.File

private val Bg = Color(0xFF0F0F10)
private val RowBg = Color(0xFF17171A)
private val Accent = Color(0xFFFF2C55)
private val Title = Color(0xFFF2F2F5)
private val Note = Color(0xFF8B8B92)

/**
 * 设置页。先搭好骨架：能用的先接上，没做的明确标「待接入」，不留假开关。
 */
@Composable
fun SettingsScreen(
    versionName: String,
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    var autoNext by remember { mutableStateOf(PlayPrefs.autoNext(context)) }
    var muted by remember { mutableStateOf(PlayPrefs.startMuted(context)) }
    var toast by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = Title, fontSize = 26.sp)
            }
            Text("设置", color = Title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionTitle("播放")
            SwitchRow(
                title = "自动播下一部",
                note = "推荐流里一段播完，自动滑到下一部剧",
                checked = autoNext,
                onChecked = { autoNext = it; PlayPrefs.setAutoNext(context, it) },
            )
            SwitchRow(
                title = "启动时静音",
                note = "在办公室、地铁这种地方不突然出声",
                checked = muted,
                onChecked = { muted = it; PlayPrefs.setStartMuted(context, it) },
            )
            ValueRow(
                title = "播放清晰度",
                value = "自动",
                note = "接口只给一路 m3u8，等换了源再开放",
                enabled = false,
                onClick = {},
            )

            SectionTitle("观看")
            ActionRow(
                title = "清除观看记录",
                note = "只清本机的「继续播放」，不影响收藏",
                onClick = {
                    PlayPrefs.clearHistory(context)
                    toast = "观看记录已清除"
                },
            )
            ActionRow(
                title = "清除播放地址缓存",
                note = "播放地址本来就只在内存里存 20 分钟",
                onClick = { toast = "缓存会在退出应用后自动释放" },
            )

            SectionTitle("更新")
            UpdateSection(versionName = versionName)

            SectionTitle("其他")
            ActionRow(title = "意见反馈", note = "待接入", enabled = false, onClick = {})
            ActionRow(
                title = "关于秀场",
                note = "版本、内容来源",
                onClick = onOpenAbout,
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(if (toast != null) toast!! else "秀场 v$versionName", color = Note, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = Note,
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    note: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(RowBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Title, fontSize = 15.sp)
            Spacer(Modifier.height(3.dp))
            Text(note, color = Note, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Accent,
                uncheckedThumbColor = Color(0xFFBDBDC4),
                uncheckedTrackColor = Color(0xFF2A2A2E),
            ),
        )
    }
}

@Composable
private fun ValueRow(
    title: String,
    value: String,
    note: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(RowBg)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Title else Color(0xFF9A9AA0), fontSize = 15.sp)
            Spacer(Modifier.height(3.dp))
            Text(note, color = Note, fontSize = 11.sp)
        }
        Text(value, color = if (enabled) Title else Color(0xFF6E6E76), fontSize = 13.sp)
    }
}

@Composable
private fun ActionRow(
    title: String,
    note: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(RowBg)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Title else Color(0xFF9A9AA0), fontSize = 15.sp)
            Spacer(Modifier.height(3.dp))
            Text(note, color = Note, fontSize = 11.sp)
        }
        if (enabled) Text("›", color = Color(0xFF7C7C84), fontSize = 16.sp)
    }
}
/** 设置页的更新区：查内网清单 → 后台下载 → 用户点一下才安装。 */
@Composable
private fun UpdateSection(versionName: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { DefaultAppUpdateRepository(context.applicationContext) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var apkPath by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun checkAndDownload() {
        if (busy) return
        busy = true
        progress = null
        apkPath = null
        message = null
        scope.launch {
            try {
                val update = repository.checkForUpdate(BuildConfig.VERSION_CODE.toLong())
                if (update == null) {
                    message = "已是最新版本 v$versionName"
                    return@launch
                }
                message = "正在下载 ${update.versionName}…"
                val file = repository.downloadUpdate(update) { value ->
                    if (value in 0..100) progress = value
                }
                apkPath = file.absolutePath
                message = "已下载 ${update.versionName}，点「安装更新」完成升级"
            } catch (error: Throwable) {
                message = "更新失败：${error.message ?: "网络不可用"}"
            } finally {
                busy = false
                progress = null
            }
        }
    }

    ActionRow(
        title = "检查更新",
        note = if (busy) (progress?.let { "下载中 $it%" } ?: "正在检查…") else (message ?: "当前 v$versionName，点这里查新版并自动下载"),
        enabled = !busy,
        onClick = { checkAndDownload() },
    )
    if (busy && progress != null) {
        LinearProgressIndicator(
            progress = { (progress ?: 0) / 100f },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(3.dp),
            color = Accent,
            trackColor = Color(0xFF2A2A2E),
        )
    }
    apkPath?.let { path ->
        ActionRow(
            title = "安装更新",
            note = "下载完成，点这里打开系统安装界面",
            onClick = { installApk(context, path) { text -> message = text } },
        )
    }
}

private fun installApk(context: Context, apkPath: String, onMessage: (String) -> Unit) {
    val file = File(apkPath)
    if (!file.isFile) {
        onMessage("安装包已不存在，请重新检查更新")
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        onMessage("请先允许「安装未知应用」，返回后再点一次安装")
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        return
    }
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("xiuchang update", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        onMessage("已打开系统安装界面")
    } catch (error: Throwable) {
        Toast.makeText(context, "无法打开安装器：${error.message}", Toast.LENGTH_LONG).show()
        onMessage("无法打开安装器，请重试")
    }
}

/** 关于页：只有事实，不吹功能。 */
@Composable
fun AboutScreen(versionName: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = Title, fontSize = 26.sp)
            }
            Text("关于秀场", color = Title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
            Text("秀场", color = Title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text("版本 $versionName", color = Note, fontSize = 13.sp)
            Spacer(Modifier.height(26.dp))
            Text("内容来源", color = Note, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("短剧数据与播放地址来自黄果，本应用只做播放与整理，不托管任何片源。", color = Color(0xFFC9C9CF), fontSize = 13.sp)
            Spacer(Modifier.height(20.dp))
            Text("数据存储", color = Note, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("观看记录、播放偏好只存在本机，不上传；播放地址每次现取，只在内存里留 20 分钟。", color = Color(0xFFC9C9CF), fontSize = 13.sp)
        }
    }
}
