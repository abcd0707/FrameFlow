package com.dsh.transcoder.ui

import android.app.Activity
import android.widget.Toast
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.JobKind
import com.dsh.transcoder.core.BatchCenter
import com.dsh.transcoder.core.JobRequest
import com.dsh.transcoder.core.TranscodeState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.core.formatDuration
import com.dsh.transcoder.core.formatFps
import com.dsh.transcoder.ui.theme.TabularNumbers
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun ProgressScreen(
    state: TranscodeState,
    canRetry: Boolean,
    batchMode: Boolean = false,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onOpenOutput: () -> Unit,
    onAgain: () -> Unit,
    onRetry: () -> Unit,
    onBackToConfigure: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val phase = state.phase
    val batch by BatchCenter.state.collectAsState()
    val showBatch = batchMode && batch.active
    val isHls = state.request?.kind != null &&
        state.request?.kind != JobKind.TRANSCODE

    DisposableEffect(phase) {
        val window = (view.context as? Activity)?.window
        if (phase == Phase.RUNNING) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (phase == Phase.RUNNING) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 进度页没有标题脚手架提供的局部背景源，关闭这里对页面背景的玻璃采样，避免按钮采样到自身。
                CompositionLocalProvider(LocalMochiBackdrop provides null) {
                    AppBackButton(onClick = onBack)
                }
                Text(
                    when (phase) {
                        Phase.SUCCESS, Phase.FAILED -> if (isHls) "转换结果" else "转码结果"
                        else -> if (showBatch) "批量转码" else if (isHls) "正在转换" else "正在转码"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                Spacer(Modifier.weight(1f))
                if (phase == Phase.RUNNING) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = colors.surface.copy(alpha = 0.62f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PulsingDot()
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (state.cancelling) "正在取消" else "本机处理中",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = phase,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    (fadeIn(tween(380)) + scaleIn(initialScale = 0.97f, animationSpec = tween(380))) togetherWith
                        (fadeOut(tween(200)) + scaleOut(targetScale = 0.98f, animationSpec = tween(200)))
                },
                label = "progressPhase",
            ) { p ->
                when (p) {
                    Phase.SUCCESS -> SuccessContent(state, onOpenOutput, onAgain)
                    Phase.FAILED -> FailedContent(state, canRetry, onRetry, onBackToConfigure)
                    else -> RunningContent(
                        state = state,
                        onCancel = onCancel,
                        batch = if (showBatch) batch else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun PulsingDot(size: Dp = 7.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )
    Box(
        Modifier
            .size(size)
            .graphicsLayer { this.alpha = alpha }
            .background(color, CircleShape),
    )
}

@Composable
private fun RequestTags(request: JobRequest) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (request.kind) {
            JobKind.HLS_EXPORT -> {
                TagPill(
                    text = "m3u8",
                    container = colors.primaryContainer.copy(alpha = 0.65f),
                    content = colors.onPrimaryContainer,
                )
                TagPill(text = "${request.hlsSegmentSeconds} 秒分片")
                TagPill(text = if (request.hlsForceTranscode) "重编码" else "无损优先")
            }
            JobKind.REMUX -> {
                TagPill(
                    text = "无损转换",
                    container = colors.primaryContainer.copy(alpha = 0.65f),
                    content = colors.onPrimaryContainer,
                )
                TagPill(text = request.containerLabel)
                TagPill(text = "流复制")
            }
            JobKind.TRANSCODE -> {
                TagPill(
                    text = request.targetLabel,
                    container = colors.primaryContainer.copy(alpha = 0.65f),
                    content = colors.onPrimaryContainer,
                )
                TagPill(text = request.containerLabel)
                TagPill(text = if (request.softwareEngine) "软件编码" else "硬件编码")
            }
        }
    }
}

@Composable
private fun RunningContent(
    state: TranscodeState,
    onCancel: () -> Unit,
    batch: com.dsh.transcoder.core.BatchState? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isHls = state.request?.kind != null &&
        state.request?.kind != JobKind.TRANSCODE
    val displayProgress = batch?.displayProgress ?: state.progress
    var showDialog by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(14.dp))
        ProgressRing(progress = displayProgress, cancelling = state.cancelling, hls = isHls)
        if (batch != null && batch.total > 0) {
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "批量进度 · 第 ${(batch.currentIndex + 1).coerceAtLeast(1)}/${batch.total} 个",
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumbers),
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${(batch.overallProgress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleSmall.merge(TabularNumbers),
                            color = colors.primary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { batch.overallProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = colors.primary,
                        trackColor = colors.surfaceContainerHighest,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "已完成 ${batch.completedCount} · 失败 ${batch.failedCount}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            state.summary.ifEmpty { state.request?.summaryLine() ?: "正在准备转码" },
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            state.request?.inputName ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        val request = state.request
        if (request != null) {
            Spacer(Modifier.height(10.dp))
            RequestTags(request)
        }
        Spacer(Modifier.height(20.dp))
        StatsCard(state, displayProgress)
        Spacer(Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = colors.surfaceContainerLow.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f)),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isHls) "可以切到其它应用，转换会继续" else "可以切到其它应用，转码会继续",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        AppOutlinedButton(
            onClick = { showDialog = true },
            enabled = !state.cancelling,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                colors.outline.copy(alpha = if (state.cancelling) 0.3f else 0.7f),
            ),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
        ) {
            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    state.cancelling -> "正在取消…"
                    isHls -> "取消转换"
                    else -> "取消转码"
                },
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showDialog) {
        if (LocalUiStyle.current == UiStyle.MOCHI) {
            MochiDialog(
                visible = showDialog,
                onDismissRequest = { showDialog = false },
                title = if (isHls) "取消转换？" else "取消转码？",
                message = "已经处理的画面不会保存，输出文件也会被删除。",
                actions = persistentListOf(
                    MochiDialogAction(
                        label = if (isHls) "继续转换" else "继续转码",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { showDialog = false },
                    ),
                    MochiDialogAction(
                        label = if (isHls) "取消转换" else "取消转码",
                        role = MochiDialogActionRole.Destructive,
                        onClick = { onCancel() },
                    ),
                ),
            )
        } else {
        if (showDialog) {
            AlertDialog(
                onDismissRequest = { showDialog = false },
                shape = RoundedCornerShape(28.dp),
                containerColor = colors.surfaceContainerHigh,
                title = { Text(if (isHls) "取消转换？" else "取消转码？") },
                text = { Text("已经处理的画面不会保存，输出文件也会被删除。") },
                confirmButton = {
                    AppButton(
                        onClick = {
                            showDialog = false
                            onCancel()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) { Text(if (isHls) "取消转换" else "取消转码") }
                },
                dismissButton = {
                    AppTextButton(onClick = { showDialog = false }) {
                        Text(if (isHls) "继续转换" else "继续转码")
                    }
                },
            )
        }
        }
    }
}

@Composable
private fun ProgressRing(progress: Float, cancelling: Boolean = false, hls: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "ringProgress",
    )
    val accent by animateColorAsState(
        targetValue = if (cancelling) colors.error else colors.primary,
        animationSpec = tween(300),
        label = "ringAccent",
    )
    val accent2 by animateColorAsState(
        targetValue = if (cancelling) colors.secondary else colors.tertiary,
        animationSpec = tween(300),
        label = "ringAccent2",
    )
    val transition = rememberInfiniteTransition(label = "ringFx")
    val halo by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
        label = "ringHalo",
    )
    val scan by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "ringScan",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1300, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "ringPulse",
    )
    val stage = when {
        cancelling -> "正在取消…"
        progress <= 0.001f -> "准备中"
        progress < 0.03f -> "解析中"
        progress < 0.94f -> if (hls) "正在转换" else "正在转码"
        progress < 0.999f -> "收尾中"
        else -> "即将完成"
    }
    Box(Modifier.size(256.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = this.center
            val minDim = size.minDimension
            val arcRadius = minDim * 0.365f
            val stroke = 14.dp.toPx()
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
            val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
            val startAngle = 135f
            val fullSweep = 270f

            // 中心柔光底盘
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.10f),
                        accent2.copy(alpha = 0.045f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = minDim * 0.49f,
                ),
                radius = minDim * 0.49f,
                center = center,
            )

            // 外围缓慢旋转的细弧
            rotate(degrees = halo, pivot = center) {
                val haloRadius = arcRadius + 27.dp.toPx()
                val haloSize = Size(haloRadius * 2f, haloRadius * 2f)
                val haloTopLeft = Offset(center.x - haloRadius, center.y - haloRadius)
                for (i in 0..2) {
                    drawArc(
                        color = accent.copy(alpha = 0.20f),
                        startAngle = i * 120f,
                        sweepAngle = 48f,
                        useCenter = false,
                        topLeft = haloTopLeft,
                        size = haloSize,
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            // 刻度：已完成部分点亮
            val tickCount = 36
            for (i in 0..tickCount) {
                val fraction = i / tickCount.toFloat()
                val angle = Math.toRadians((startAngle + fullSweep * fraction).toDouble())
                val longTick = i % 3 == 0
                val innerRadius = arcRadius + 12.dp.toPx()
                val outerRadius = innerRadius + (if (longTick) 8.dp.toPx() else 5.dp.toPx())
                val color = if (fraction <= animated + 0.001f) {
                    accent.copy(alpha = if (longTick) 0.72f else 0.48f)
                } else {
                    colors.outlineVariant.copy(alpha = if (longTick) 0.62f else 0.42f)
                }
                drawLine(
                    color = color,
                    start = Offset(
                        center.x + innerRadius * cos(angle).toFloat(),
                        center.y + innerRadius * sin(angle).toFloat(),
                    ),
                    end = Offset(
                        center.x + outerRadius * cos(angle).toFloat(),
                        center.y + outerRadius * sin(angle).toFloat(),
                    ),
                    strokeWidth = if (longTick) 2.dp.toPx() else 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 内圈细线
            val innerRadius = arcRadius - 10.dp.toPx()
            drawArc(
                color = colors.outlineVariant.copy(alpha = 0.32f),
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = Offset(center.x - innerRadius, center.y - innerRadius),
                size = Size(innerRadius * 2f, innerRadius * 2f),
                style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round),
            )

            // 底环
            drawArc(
                color = colors.surfaceContainerHighest.copy(alpha = 0.72f),
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )

            // 沿底环滑动的扫描光
            val scanStart = startAngle + scan * (fullSweep - 34f)
            drawArc(
                color = accent.copy(alpha = 0.10f),
                startAngle = scanStart,
                sweepAngle = 34f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke + 12.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = Color.White.copy(alpha = 0.16f),
                startAngle = scanStart,
                sweepAngle = 34f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke * 0.45f, cap = StrokeCap.Round),
            )

            if (animated > 0.001f) {
                val sweep = fullSweep * animated
                // 外层柔光
                drawArc(
                    color = accent.copy(alpha = 0.06f),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke + 28.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    color = accent.copy(alpha = 0.11f),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke + 14.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(accent, accent2, accent, accent2, accent),
                        center = center,
                    ),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                // 弧线中央的细高光
                drawArc(
                    color = Color.White.copy(alpha = 0.17f),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke * 0.30f, cap = StrokeCap.Round),
                )

                // 末端拖尾光点
                for (k in 1..4) {
                    val backSweep = sweep - k * 10.5f
                    if (backSweep > 0f) {
                        val a = Math.toRadians((startAngle + backSweep).toDouble())
                        val pos = Offset(
                            center.x + arcRadius * cos(a).toFloat(),
                            center.y + arcRadius * sin(a).toFloat(),
                        )
                        val strength = (1f - k / 6f) * pulse
                        drawCircle(
                            color = accent2.copy(alpha = 0.42f * strength),
                            radius = (4.7f - k * 0.75f).dp.toPx(),
                            center = pos,
                        )
                    }
                }

                // 末端发光圆点
                val headAngle = Math.toRadians((startAngle + sweep).toDouble())
                val head = Offset(
                    center.x + arcRadius * cos(headAngle).toFloat(),
                    center.y + arcRadius * sin(headAngle).toFloat(),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.55f * pulse), Color.Transparent),
                        center = head,
                        radius = 26.dp.toPx(),
                    ),
                    radius = 26.dp.toPx(),
                    center = head,
                )
                drawCircle(color = colors.background, radius = 9.dp.toPx(), center = head)
                drawCircle(color = accent, radius = 5.5.dp.toPx(), center = head)
                drawCircle(color = Color.White.copy(alpha = 0.82f), radius = 2.dp.toPx(), center = head)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (hls) "转换进度" else "转码进度",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.9f),
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "${(animated * 100).toInt()}",
                    style = MaterialTheme.typography.displayMedium.merge(TabularNumbers),
                    color = colors.onSurface,
                )
                Text(
                    "%",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PulsingDot(size = 5.dp, color = accent)
                Text(
                    stage,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GlowProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "barProgress",
    )
    val transition = rememberInfiniteTransition(label = "barShimmer")
    val shimmer by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "barShimmerPos",
    )
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(shape)
            .background(colors.surfaceContainerHighest),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated.coerceAtLeast(0.001f))
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(colors.primary, colors.tertiary, colors.primary),
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated.coerceAtLeast(0.001f))
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.25f), Color.Transparent),
                    ),
                ),
        )
        Canvas(Modifier.fillMaxSize()) {
            val band = 58.dp.toPx()
            val x = -band + (size.width + band * 2f) * shimmer
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.50f),
                        Color.Transparent,
                    ),
                    startX = x - band,
                    endX = x + band,
                ),
                size = size,
            )
            if (animated > 0.002f) {
                val endX = size.width * animated
                val cy = size.height / 2f
                val glowR = 9.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.72f), Color.Transparent),
                        center = Offset(endX, cy),
                        radius = glowR,
                    ),
                    radius = glowR,
                    center = Offset(endX, cy),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.95f),
                    radius = 2.4.dp.toPx(),
                    center = Offset(endX, cy),
                )
            }
        }
    }
}

@Composable
private fun StatsCard(state: TranscodeState, progress: Float) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f)),
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "实时进度",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${(progress.coerceIn(0f, 1f) * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                    color = colors.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
            GlowProgressBar(progress = progress)
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatItem(
                    "已用",
                    formatDuration(state.elapsedMs),
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Schedule,
                )
                VerticalDivider(
                    Modifier.height(42.dp),
                    color = colors.outlineVariant.copy(alpha = 0.55f),
                )
                StatItem(
                    "剩余",
                    state.etaSeconds?.let { formatDuration(it * 1000L) } ?: "--:--",
                    Modifier.weight(1f),
                    icon = Icons.Rounded.HourglassEmpty,
                )
                VerticalDivider(
                    Modifier.height(42.dp),
                    color = colors.outlineVariant.copy(alpha = 0.55f),
                )
                StatItem(
                    "速度",
                    formatFps(state.speedFps),
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Speed,
                )
            }
        }
    }
}

@Composable
private fun StatItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.78f),
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.merge(TabularNumbers),
            color = colors.onSurface,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun SuccessContent(state: TranscodeState, onOpenOutput: () -> Unit, onAgain: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val converting = state.request?.kind != null &&
        state.request?.kind != JobKind.TRANSCODE
    val hlsFolder = state.request?.kind == JobKind.HLS_EXPORT
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(22.dp))
        AnimatedCheckBadge()
        Spacer(Modifier.height(18.dp))
        Text(
            if (converting) "转换完成" else "转码完成",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            state.outputName ?: "",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                state.request?.saveLocationLabel ?: "相册 / Movies / 帧流",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        val request = state.request
        if (request != null) {
            Spacer(Modifier.height(12.dp))
            RequestTags(request)
        }
        Spacer(Modifier.height(20.dp))
        CompareCard(state)
        Spacer(Modifier.height(26.dp))
        GradientButton(
            onClick = onOpenOutput,
            enabled = if (hlsFolder) true else state.outputUri != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (hlsFolder) "返回 m3u8 工作台" else "打开视频",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (!hlsFolder) {
            Spacer(Modifier.height(10.dp))
            AppOutlinedButton(
                onClick = onAgain,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
            ) {
                Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("再转一个", style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun AnimatedCheckBadge() {
    val colors = MaterialTheme.colorScheme
    val scale = remember { Animatable(0.72f) }
    val draw = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        scale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow,
            ),
        )
        draw.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        burst.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    Box(
        Modifier
            .size(136.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = this.center
            val minDim = size.minDimension
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.primary.copy(alpha = 0.20f), Color.Transparent),
                    center = center,
                    radius = minDim * 0.52f,
                ),
                radius = minDim * 0.52f,
                center = center,
            )
            drawCircle(color = colors.primaryContainer, radius = minDim * 0.33f, center = center)
            drawCircle(
                color = colors.primary.copy(alpha = 0.28f),
                radius = minDim * 0.37f,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
            if (burst.value > 0f) {
                val b = burst.value
                for (i in 0..11) {
                    val angle = Math.toRadians((i * 30f + 15f).toDouble())
                    val dist = minDim * 0.40f + minDim * 0.07f * b
                    val pos = Offset(
                        center.x + dist * cos(angle).toFloat(),
                        center.y + dist * sin(angle).toFloat(),
                    )
                    val sparkColor = if (i % 2 == 0) colors.primary else colors.tertiary
                    drawCircle(
                        color = sparkColor.copy(alpha = (1f - b) * 0.75f),
                        radius = (if (i % 3 == 0) 3.4f else 2.3f).dp.toPx() * (1f - b * 0.35f),
                        center = pos,
                    )
                }
                drawCircle(
                    color = colors.primary.copy(alpha = (1f - b) * 0.22f),
                    radius = minDim * 0.37f + minDim * 0.08f * b,
                    center = center,
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
            val path = Path().apply {
                moveTo(size.width * 0.30f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.66f)
                lineTo(size.width * 0.72f, size.height * 0.37f)
            }
            if (draw.value > 0f) {
                val measure = PathMeasure()
                measure.setPath(path, false)
                val segment = Path()
                measure.getSegment(0f, measure.length * draw.value, segment, true)
                drawPath(
                    segment,
                    color = colors.primary,
                    style = Stroke(
                        width = 6.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CompareCard(state: TranscodeState) {
    val colors = MaterialTheme.colorScheme
    val request = state.request
    val converting = request?.kind != null && request?.kind != JobKind.TRANSCODE
    val hlsFolder = request?.kind == JobKind.HLS_EXPORT
    val original = request?.inputSizeBytes ?: 0L
    val output = state.outputSize
    val percent = if (original > 0) (1.0 - output.toDouble() / original) * 100.0 else 0.0
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (converting) "原视频" else "原文件",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        formatBytes(original),
                        style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                        color = colors.onSurface,
                    )
                }
                Icon(
                    Icons.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(
                        when {
                            hlsFolder -> "HLS 文件"
                            converting -> "转换后"
                            else -> "转码后"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        formatBytes(output),
                        style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                        color = colors.primary,
                    )
                }
            }
            if (original > 0 && abs(percent) >= 1.0) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val saved = percent > 0
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (saved) colors.primaryContainer else colors.errorContainer,
                    ) {
                        Text(
                            if (saved) "省 ${abs(percent).roundToInt()}%" else "大 ${abs(percent).roundToInt()}%",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumbers),
                            color = if (saved) colors.onPrimaryContainer else colors.onErrorContainer,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (saved) {
                            "比原文件小了 ${formatBytes(original - output)}"
                        } else {
                            "比原文件大了 ${formatBytes(output - original)}"
                        },
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(
                Modifier.padding(vertical = 14.dp),
                color = colors.outlineVariant.copy(alpha = 0.45f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatItem("用时", formatDuration(state.elapsedMs), Modifier.weight(1f))
                VerticalDivider(
                    Modifier.height(32.dp),
                    color = colors.outlineVariant.copy(alpha = 0.5f),
                )
                StatItem(
                    if (converting) "方式" else "编码",
                    request?.targetLabel ?: "--",
                    Modifier.weight(1f),
                )
                VerticalDivider(
                    Modifier.height(32.dp),
                    color = colors.outlineVariant.copy(alpha = 0.5f),
                )
                StatItem("音频", if (request?.keepAudio == true) "保留" else "移除", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FailedContent(
    state: TranscodeState,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onBackToConfigure: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hls = state.request?.kind != null &&
        state.request?.kind != JobKind.TRANSCODE
    var showLog by remember { mutableStateOf(false) }
    val scale = remember { Animatable(0.64f) }
    LaunchedEffect(Unit) {
        scale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow,
            ),
        )
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(36.dp))
        Box(
            Modifier
                .size(104.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(color = colors.errorContainer)
                drawCircle(
                    color = colors.error.copy(alpha = 0.18f),
                    radius = size.minDimension / 2 - 2.dp.toPx(),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            Icon(
                Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = colors.onErrorContainer,
                modifier = Modifier.size(50.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            if (hls) "转换失败" else "转码失败",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        ) {
            SelectionContainer {
                Text(
                    state.error ?: "发生未知错误，请重试",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        AppTextButton(
            onClick = { showLog = true },
            modifier = Modifier.fillMaxWidth().height(44.dp),
            shape = CircleShape,
        ) {
            Icon(
                Icons.Rounded.Description,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("查看完整错误日志", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(12.dp))
        AppButton(
            onClick = onRetry,
            enabled = canRetry,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("重试", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        AppOutlinedButton(
            onClick = onBackToConfigure,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
        ) {
            Text("返回修改设置", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(24.dp))
    }
    if (showLog) {
        ErrorLogDialog(log = state.log, onDismiss = { showLog = false })
    }
}

@Composable
private fun ErrorLogDialog(log: String, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Description,
                        contentDescription = null,
                        tint = colors.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "错误日志",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    AppIconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    SelectionContainer {
                        Text(
                            text = log.ifBlank { "（没有可显示的日志）" },
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            ),
                            color = colors.onSurface,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppOutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(log))
                            Toast.makeText(context, "日志已复制", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("复制日志", style = MaterialTheme.typography.labelLarge)
                    }
                    AppButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        Text("关闭", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}
