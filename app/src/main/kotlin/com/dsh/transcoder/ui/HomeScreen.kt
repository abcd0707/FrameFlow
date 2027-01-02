@file:OptIn(ExperimentalMaterial3Api::class)

package com.dsh.transcoder.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.Phase
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import com.dsh.transcoder.core.TranscodeState
import com.dsh.transcoder.core.formatFps
import com.dsh.transcoder.core.formatDuration
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun HomeScreen(
    state: TranscodeState,
    probing: Boolean,
    onPickVideo: () -> Unit,
    onOpenHlsWorkbench: () -> Unit,
    onOpenLossless: () -> Unit,
    onOpenBatch: () -> Unit = {},
    onOpenHistory: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenSettings: () -> Unit,
    resumeVideoName: String? = null,
    onResumeConfigure: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val running = state.phase == Phase.RUNNING
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        // 保留页面下方的流动背景，同时让标题栏滚动边缘有一层半透明底色。
        val scaffoldBackground = colors.background.copy(alpha = 0.82f)
        MochiLargeTitleScaffold(
            title = "帧流",
            subtitle = "本机视频转码工作台",
            actions = {
                AppTopBarIconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "设置")
                }
            },
            background = scaffoldBackground,
        ) {
            HomeBody(
                state = state,
                running = running,
                probing = probing,
                onPickVideo = onPickVideo,
                onOpenHlsWorkbench = onOpenHlsWorkbench,
                onOpenLossless = onOpenLossless,
                onOpenBatch = onOpenBatch,
                onOpenHistory = onOpenHistory,
                onOpenProgress = onOpenProgress,
                resumeVideoName = resumeVideoName,
                onResumeConfigure = onResumeConfigure,
            )
        }
    } else {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                colors.primary,
                                                lerp(colors.primary, colors.tertiary, 0.55f),
                                            ),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.size(10.dp))
                            Text("帧流", style = MaterialTheme.typography.titleLarge)
                        }
                    },
                    actions = {
                        AppIconButton(onClick = onOpenSettings) {
                            Icon(Icons.Outlined.Settings, contentDescription = "设置")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                HomeBody(
                    state = state,
                    running = running,
                    probing = probing,
                    onPickVideo = onPickVideo,
                    onOpenHlsWorkbench = onOpenHlsWorkbench,
                    onOpenLossless = onOpenLossless,
                    onOpenBatch = onOpenBatch,
                    onOpenHistory = onOpenHistory,
                    onOpenProgress = onOpenProgress,
                    resumeVideoName = resumeVideoName,
                    onResumeConfigure = onResumeConfigure,
                )
            }
        }
    }
}

@Composable
private fun HomeBody(
    state: TranscodeState,
    running: Boolean,
    probing: Boolean,
    onPickVideo: () -> Unit,
    onOpenHlsWorkbench: () -> Unit,
    onOpenLossless: () -> Unit,
    onOpenBatch: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProgress: () -> Unit,
    resumeVideoName: String?,
    onResumeConfigure: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(4.dp))
        Appear(0) {
            HeroCard(state = state, running = running, probing = probing, onPickVideo = onPickVideo)
        }
        Spacer(Modifier.height(14.dp))
        Appear(60) {
            HlsEntryCard(
                enabled = !running && !probing,
                onClick = onOpenHlsWorkbench,
            )
        }
        Spacer(Modifier.height(10.dp))
        Appear(85) {
            ToolEntryCard(
                icon = Icons.Rounded.SwapHoriz,
                title = "无损转换格式",
                subtitle = "MP4 / MKV / WebM 只换封装，不重新编码",
                enabled = !running && !probing,
                onClick = onOpenLossless,
            )
        }
        Spacer(Modifier.height(10.dp))
        Appear(90) {
            ToolEntryCard(
                icon = Icons.Rounded.ViewModule,
                title = "批量压缩",
                subtitle = "一次选择多个视频，串行压缩并保留时间戳",
                enabled = !running && !probing,
                onClick = onOpenBatch,
            )
        }
        Spacer(Modifier.height(10.dp))
        Appear(105) {
            ToolEntryCard(
                icon = Icons.Outlined.History,
                title = "输出历史",
                subtitle = "查看最近转码、无损转换和 m3u8 导出",
                onClick = onOpenHistory,
            )
        }
        if (!running && resumeVideoName != null) {
            Spacer(Modifier.height(12.dp))
            Appear(110) {
                ResumeCard(name = resumeVideoName, onClick = onResumeConfigure)
            }
        }
        Spacer(Modifier.height(16.dp))
        Appear(150) { FeatureCard() }
        if (running) {
            Spacer(Modifier.height(16.dp))
            Appear(190) { ActiveJobBanner(state = state, onClick = onOpenProgress) }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun ToolEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.55f },
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.secondaryContainer,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HlsEntryCard(enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.55f },
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(colors.primary, lerp(colors.primary, colors.tertiary, 0.45f)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "m3u8 工作台",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.width(6.dp))
                    TagPill(
                        text = "HLS",
                        container = colors.primaryContainer.copy(alpha = 0.65f),
                        content = colors.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "m3u8 无损转 MP4、MP4 转 m3u8，还能直接播放 m3u8 视频",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResumeCard(name: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = colors.secondaryContainer,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "继续上次设置",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun HeroCard(
    state: TranscodeState,
    running: Boolean,
    probing: Boolean,
    onPickVideo: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val drift by rememberInfiniteTransition(label = "heroDrift").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "heroDriftValue",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(358.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        colors.primaryContainer,
                        colors.secondaryContainer,
                        colors.tertiaryContainer,
                    ),
                ),
            ),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val driftPx = 12.dp.toPx() * drift
            val starAlpha = 0.16f + 0.22f * (0.5f + 0.5f * sin((drift * 2f) * PI.toFloat()))
            drawCircle(
                color = colors.onPrimaryContainer.copy(alpha = 0.055f),
                radius = size.minDimension * 0.62f,
                center = Offset(
                    size.width * 0.92f + driftPx,
                    size.height * 0.02f - driftPx * 0.6f,
                ),
            )
            drawCircle(
                color = colors.primary.copy(alpha = 0.10f),
                radius = size.minDimension * 0.38f,
                center = Offset(
                    size.width * 0.03f - driftPx * 0.7f,
                    size.height * 0.97f - driftPx * 0.4f,
                ),
            )
            drawCircle(
                color = colors.onPrimaryContainer.copy(alpha = 0.35f),
                radius = size.minDimension * 0.33f + driftPx * 0.15f,
                center = Offset(
                    size.width * 0.88f - driftPx * 0.5f,
                    size.height * 0.10f + driftPx * 0.4f,
                ),
                style = Stroke(width = 1.5.dp.toPx()),
            )
            // 轻微闪烁的小星点
            val stars = listOf(
                0.12f to 0.26f,
                0.31f to 0.11f,
                0.54f to 0.19f,
                0.74f to 0.34f,
                0.45f to 0.72f,
                0.83f to 0.59f,
            )
            stars.forEachIndexed { index, (fx, fy) ->
                val twinkle = 0.5f + 0.5f * sin(
                    (drift * 2f + index * 0.37f) * PI.toFloat(),
                )
                drawCircle(
                    color = colors.onPrimaryContainer.copy(
                        alpha = 0.12f + 0.28f * twinkle * starAlpha / 0.38f,
                    ),
                    radius = (if (index % 2 == 0) 2.2f else 1.5f).dp.toPx(),
                    center = Offset(size.width * fx, size.height * fy),
                )
            }
        }
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = colors.surface.copy(alpha = 0.55f),
                ) {
                    Text(
                        "本机转码 · 硬件 / 软件",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onPrimaryContainer,
                    )
                }
                CodecSwapBadge()
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "把视频换成\n更合适的编码",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "H.264 / H.265 / AV1 / VP9 / VP8\nMP4 / MKV / WebM，全部在本机完成",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer.copy(alpha = 0.78f),
            )
            Spacer(Modifier.weight(1f))
            GradientButton(
                onClick = onPickVideo,
                enabled = !probing && !running,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (probing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = colors.onPrimary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(10.dp))
                    Text("正在读取视频…", style = MaterialTheme.typography.titleMedium)
                } else {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        if (running) "当前任务进行中" else "选择视频",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun CodecSwapBadge() {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "swap")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shift",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        CodecMiniChip("H.265")
        Icon(
            Icons.Rounded.ArrowForward,
            contentDescription = null,
            tint = colors.onPrimaryContainer,
            modifier = Modifier
                .padding(horizontal = 5.dp)
                .size(16.dp)
                .graphicsLayer {
                    translationX = shift * 4.dp.toPx()
                    alpha = 0.45f + shift * 0.55f
                },
        )
        CodecMiniChip("H.264")
    }
}

@Composable
private fun CodecMiniChip(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.onPrimaryContainer.copy(alpha = 0.08f),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onPrimaryContainer,
        )
    }
}

@Composable
private fun FeatureCard() {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            FeatureRow(
                icon = { Icon(Icons.Rounded.Bolt, null, tint = colors.onPrimaryContainer) },
                title = "硬件 / 软件双引擎",
                subtitle = "硬件优先，不支持时自动改用软件编码",
            )
            FeatureDivider()
            FeatureRow(
                icon = { Icon(Icons.Rounded.Memory, null, tint = colors.onPrimaryContainer) },
                title = "自动适配设备",
                subtitle = "按 CPU、内存和编码器推荐最稳设置",
            )
            FeatureDivider()
            FeatureRow(
                icon = { Icon(Icons.Rounded.Lock, null, tint = colors.onPrimaryContainer) },
                title = "本机处理",
                subtitle = "视频不离开手机，全程离线完成",
            )
            FeatureDivider()
            FeatureRow(
                icon = { Icon(Icons.Outlined.NotificationsActive, null, tint = colors.onPrimaryContainer) },
                title = "后台运行",
                subtitle = "开始后可切到别的应用，通知栏看进度",
            )
        }
    }
}

@Composable
private fun FeatureDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        androidx.compose.material3.HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun FeatureRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(colors.primaryContainer, colors.secondaryContainer),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colors.onPrimaryContainer,
            ) { icon() }
        }
        Spacer(Modifier.size(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ActiveJobBanner(state: TranscodeState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val animated by animateFloatAsState(
        targetValue = state.progress.coerceIn(0f, 1f),
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "bannerProgress",
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { animated },
                    modifier = Modifier.size(42.dp),
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.14f),
                    strokeWidth = 4.dp,
                    strokeCap = StrokeCap.Round,
                )
                Text(
                    "${(animated * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onPrimaryContainer,
                )
            }
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text("正在转码", style = MaterialTheme.typography.titleMedium)
                Text(
                    state.summary.ifEmpty { state.request?.summaryLine() ?: "" },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimaryContainer.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}
