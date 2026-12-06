package com.tvbox.app.ui

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import kotlin.math.abs
import java.util.Date
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * 启动伪装页：伪装成电视系统的「存储管理 / 清理」工具页。
 * 全程没有可聚焦控件，遥控器按什么都不响应，真实入口只认方向键口令。
 */
@Composable
internal fun GateScreen(
    onCleanupFinished: () -> Unit = {},
    onDirection: (Int) -> Unit = {},
) {
    var progress by remember { mutableStateOf(Random.nextDouble(0.32, 0.40)) }
    var finished by remember { mutableStateOf(false) }
    var timeText by remember { mutableStateOf(currentTime()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_200)
            timeText = currentTime()
            if (finished) continue
            progress += Random.nextDouble(0.02, 0.045)
            if (progress >= 1.0) {
                progress = 1.0
                finished = true
                // 圈走到底＝清理完成，让用户看到“已释放”再自动退出软件。
                delay(2_500)
                onCleanupFinished()
                break
            }
        }
    }

    // 手机竖屏时收窄留白和圆环，电视保持原样。
    val narrow = LocalConfiguration.current.screenWidthDp < 480
    var swipeX by remember { mutableStateOf(0f) }
    var swipeY by remember { mutableStateOf(0f) }
    // 手机没有方向键：手指往哪个方向划，就当成按了一次对应的方向键。
    Box(
        Modifier.fillMaxSize().background(GateBackground).pointerInput(onDirection) {
            detectDragGestures(
                onDragStart = {
                    swipeX = 0f
                    swipeY = 0f
                },
                onDrag = { change, amount ->
                    change.consume()
                    swipeX += amount.x
                    swipeY += amount.y
                },
                onDragEnd = {
                    val ax = abs(swipeX)
                    val ay = abs(swipeY)
                    if (maxOf(ax, ay) > 60f) {
                        if (ax > ay) {
                            onDirection(if (swipeX > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                        } else {
                            onDirection(if (swipeY > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                        }
                    }
                    swipeX = 0f
                    swipeY = 0f
                },
            )
        },
    ) {
        Text(
            "存储管理",
            Modifier.align(Alignment.TopStart).padding(
                start = if (narrow) 22.dp else 56.dp,
                top = if (narrow) 26.dp else 38.dp,
            ),
            color = GateTextPrimary,
            fontSize = 20.sp,
        )
        Text(
            timeText,
            Modifier.align(Alignment.TopEnd).padding(
                end = if (narrow) 22.dp else 56.dp,
                top = if (narrow) 30.dp else 42.dp,
            ),
            color = GateTextTertiary,
            fontSize = 14.sp,
        )

        Column(
            Modifier.align(Alignment.Center)
                .fillMaxWidth(if (narrow) 0.84f else 1f)
                .widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StorageRing(progress = progress, finished = finished, compact = narrow)
            Spacer(Modifier.height(22.dp))
            Text(
                if (finished) "清理完成，系统状态良好" else "正在清理系统垃圾…",
                color = GateTextSecondary,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(40.dp))
            CleanRow("系统缓存", "MB", 632, progress)
            Spacer(Modifier.height(18.dp))
            CleanRow("应用残留", "MB", 218, progress)
            Spacer(Modifier.height(18.dp))
            CleanRow("安装包", "MB", 96, progress)
        }
    }
}

@Composable
private fun StorageRing(progress: Double, finished: Boolean, compact: Boolean = false) {
    Box(Modifier.size(if (compact) 168.dp else 220.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = GateRingTrack,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke),
                topLeft = Offset(inset, inset),
                size = arcSize,
            )
            drawArc(
                color = GateAccent,
                startAngle = -90f,
                sweepAngle = (progress * 360f).toFloat(),
                useCenter = false,
                style = Stroke(width = stroke),
                topLeft = Offset(inset, inset),
                size = arcSize,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                String.format(Locale.CHINA, "%.2f", progress * 2.0),
                color = GateTextPrimary,
                fontSize = if (compact) 34.sp else 44.sp,
                fontWeight = FontWeight.Light,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (finished) "GB 已释放" else "GB 已清理",
                color = GateTextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun CleanRow(name: String, unit: String, totalMb: Int, progress: Double) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, color = GateTextSecondary, fontSize = 14.sp)
            Text(
                "${(totalMb * progress).toInt()} $unit",
                color = GateTextTertiary,
                fontSize = 14.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            drawRect(GateRingTrack, size = size.copy(height = size.height))
            drawRect(
                GateAccent,
                size = Size(size.width * progress.toFloat(), size.height),
            )
        }
    }
}

private fun currentTime(): String = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())

private val GateBackground = Color(0xFF0E1116)
private val GateTextPrimary = Color(0xFFE7EAF0)
private val GateTextSecondary = Color(0xFF8B93A3)
private val GateTextTertiary = Color(0xFF5F6777)
private val GateRingTrack = Color(0xFF2A2F3A)
private val GateAccent = Color(0xFF2FD3B4)
