@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.dsh.transcoder.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.ContainerFormat
import com.dsh.transcoder.core.DeviceProfile
import com.dsh.transcoder.core.Preset
import com.dsh.transcoder.core.ResolutionOption
import com.dsh.transcoder.core.TargetCodec
import com.dsh.transcoder.core.TranscodeState
import com.dsh.transcoder.core.VideoInfo
import com.dsh.transcoder.core.VideoProbe
import com.dsh.transcoder.core.formatBitrate
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.core.formatDuration
import com.dsh.transcoder.core.formatFps
import com.dsh.transcoder.ui.theme.TabularNumbers
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.theme.MochiGlassDefaults
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ConfigureScreen(
    video: VideoInfo,
    settings: SettingsState,
    thumbnail: ImageBitmap?,
    state: TranscodeState,
    onBack: () -> Unit,
    onPreset: (Preset) -> Unit,
    onCodec: (TargetCodec) -> Unit,
    onContainer: (ContainerFormat) -> Unit,
    onEngine: (Engine) -> Unit,
    onResolution: (ResolutionOption) -> Unit,
    onBitrate: (Int) -> Unit,
    onAutoBitrate: () -> Unit,
    onAudioBitrate: (Int) -> Unit = {},
    onKeepAudio: (Boolean) -> Unit,
    lossless: Boolean = false,
    losslessAvailable: Boolean = false,
    onLossless: (Boolean) -> Unit = {},
    deviceProfile: DeviceProfile? = null,
    autoAdapt: Boolean = false,
    threads: Int = 0,
    fullSpeed: Boolean = false,
    onFullSpeed: (Boolean) -> Unit = {},
    onDeviceRecommend: () -> Unit = {},
    onStart: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val running = state.phase == Phase.RUNNING
    val converting = lossless || video.isHls
    val barBackdrop = if (LocalUiStyle.current == UiStyle.MOCHI) {
        rememberMochiBackdrop(colors.background)
    } else {
        null
    }
    val canStart = if (lossless) {
        losslessAvailable
    } else {
        settings.engine == Engine.SOFTWARE || AppModel.hardwareAvailable(video, settings)
    }
    val currentDims = AppModel.targetDims(video, settings)
    val startSummary = if (lossless) {
        "${currentDims.first}×${currentDims.second} · ${video.videoLabel} · " +
            "${settings.container.label} · 无损"
    } else {
        "${currentDims.first}×${currentDims.second} · " +
            "${settings.codec.shortLabel} · ${settings.container.label} · " +
            if (settings.engine == Engine.SOFTWARE) "软件" else "硬件"
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = { FlowTopBar(title = "转码设置", onBack = onBack, glassBackdrop = barBackdrop) },
        bottomBar = {
            StartBar(
                enabled = !running && canStart,
                running = running,
                summary = startSummary,
                verb = if (converting) "转换" else "转码",
                onStart = onStart,
                glassBackdrop = barBackdrop,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .then(
                    if (barBackdrop != null) {
                        Modifier.mochiBackdropSource(barBackdrop)
                    } else {
                        Modifier
                    },
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Appear(0) { VideoCard(video, thumbnail) }
            Spacer(Modifier.height(14.dp))
            Appear(20) {
                DeviceAdviceCard(
                    profile = deviceProfile,
                    autoAdapt = autoAdapt,
                    threads = threads,
                    fullSpeed = fullSpeed,
                    onFullSpeed = onFullSpeed,
                    running = running,
                    onApply = onDeviceRecommend,
                )
            }
            Spacer(Modifier.height(14.dp))
            Appear(40) {
                ConversionModeCard(
                    video = video,
                    lossless = lossless,
                    losslessAvailable = losslessAvailable,
                    running = running,
                    onLossless = onLossless,
                )
            }
            if (!lossless) {
                Spacer(Modifier.height(14.dp))
                Appear(70) {
                    Column {
                        Text(
                            "快捷目标",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Preset.entries.forEach { preset ->
                                PresetPill(
                                    label = preset.title,
                                    selected = settings.preset == preset,
                                    onClick = { onPreset(preset) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (!video.isHls) {
                    Appear(120) {
                        ContainerSection(settings, onContainer)
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Appear(170) {
                    SectionCard(title = "输出编码") {
                        CodecRow(video, settings, onCodec)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Appear(220) {
                    EngineSection(video, settings, onEngine)
                }
                Spacer(Modifier.height(14.dp))
                Appear(270) {
                    SectionCard(title = "分辨率") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ResolutionOption.entries.forEach { option ->
                                val allowed = AppModel.isResolutionAllowed(video, option)
                                ChoiceChip(
                                    label = option.label,
                                    selected = settings.resolution == option,
                                    enabled = allowed,
                                    onClick = { onResolution(option) },
                                )
                            }
                        }
                        if (ResolutionOption.entries.any { it != ResolutionOption.ORIGINAL && it.shortSide > video.shortSide }) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "不会放大到超过原视频的分辨率",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Appear(320) {
                    BitrateCard(video, settings, onBitrate, onAutoBitrate, onAudioBitrate)
                }
                if (video.hasAudio) {
                    Spacer(Modifier.height(14.dp))
                    Appear(370) {
                        AudioCard(video, settings, onKeepAudio)
                    }
                }
            } else {
                if (!video.isHls) {
                    Spacer(Modifier.height(14.dp))
                    Appear(100) {
                        ContainerSection(
                            settings = settings,
                            onContainer = onContainer,
                            lossless = true,
                            source = video,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Appear(160) { OutputCard(video, settings) }
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun DeviceAdviceCard(
    profile: DeviceProfile?,
    autoAdapt: Boolean,
    threads: Int,
    fullSpeed: Boolean,
    onFullSpeed: (Boolean) -> Unit,
    running: Boolean,
    onApply: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.18f)),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "设备推荐",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onPrimaryContainer,
                    )
                    if (!autoAdapt) {
                        Spacer(Modifier.width(6.dp))
                        TagPill(
                            text = "自动适配已关",
                            container = colors.surface.copy(alpha = 0.55f),
                            content = colors.onPrimaryContainer,
                        )
                    }
                    if (threads >= 16 || threads >= (Runtime.getRuntime().availableProcessors() - 1)) {
                        Spacer(Modifier.width(6.dp))
                        TagPill(
                            text = "全速",
                            container = colors.error.copy(alpha = 0.18f),
                            content = colors.error,
                        )
                    }
                }
                Spacer(Modifier.size(3.dp))
                Text(
                    profile?.summary ?: "正在检测本机 CPU、内存与编码器…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimaryContainer.copy(alpha = 0.82f),
                )
                if (profile != null) {
                    Text(
                        "${profile.codecAdvice} · ${profile.hardwareAdvice} · 当前线程 $threads",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onPrimaryContainer.copy(alpha = 0.7f),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(
                        "全速转码（软转码）",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    AppSwitch(
                        checked = fullSpeed,
                        onCheckedChange = onFullSpeed,
                        enabled = !running,
                    )
                }
                if (fullSpeed) {
                    Text(
                        "使用 CPU 全部核心，不考虑设备性能与温控；耗电和发热会明显增加。",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = onApply,
                enabled = profile != null && !running,
                shape = CircleShape,
                color = colors.primary,
                contentColor = colors.onPrimary,
            ) {
                Text(
                    "应用推荐",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun ConversionModeCard(
    video: VideoInfo,
    lossless: Boolean,
    losslessAvailable: Boolean,
    running: Boolean,
    onLossless: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SectionCard(title = "转换方式") {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip(
                label = "重新编码",
                selected = !lossless,
                enabled = !running,
                onClick = { onLossless(false) },
                modifier = Modifier.weight(1f),
            )
            ChoiceChip(
                label = if (video.isHls) "无损快转" else "无损换封装",
                selected = lossless,
                enabled = !running && losslessAvailable,
                onClick = { onLossless(true) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        val note = when {
            lossless && video.isHls ->
                "直接把视频和音频流复制到 MP4，不重新编码，速度快且不损失画质。"
            lossless ->
                "只更换封装格式（MP4 / MKV / WebM），视频和音频流直接复制，不重新编码。"
            !losslessAvailable && video.isHls ->
                "当前 m3u8 的视频/音频编码组合不支持直接复制到 MP4，只能重新编码。"
            !losslessAvailable ->
                "当前视频的编码组合不支持无损换封装，只能重新编码。"
            else ->
                "无损转换不重新编码、画质不变；重新编码可以改变编码、分辨率和码率。"
        }
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
fun StartBar(
    enabled: Boolean,
    running: Boolean,
    summary: String,
    verb: String = "转码",
    onStart: () -> Unit,
    glassBackdrop: MochiBackdrop? = null,
) {
    val colors = MaterialTheme.colorScheme
    if (glassBackdrop != null && LocalUiStyle.current == UiStyle.MOCHI) {
        // 保留原有全宽底栏轮廓：玻璃顶部圆角、底部延伸到屏幕外由窗口裁掉，
        // 避免 MochiGlassSurface 四角同半径在底部露出圆角空隙。
        val extraPx = with(LocalDensity.current) { 28.dp.roundToPx() }
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .matchParentSize()
                    .layout { measurable, constraints ->
                        val w = constraints.maxWidth
                        val h = constraints.maxHeight
                        if (w <= 0 || h <= 0) {
                            val p = measurable.measure(constraints)
                            return@layout layout(p.width, p.height) { p.place(0, 0) }
                        }
                        val p = measurable.measure(Constraints.fixed(w, h + extraPx))
                        layout(w, h) { p.place(0, 0) }
                    },
            ) {
                MochiGlassSurface(
                    modifier = Modifier.fillMaxSize(),
                    material = MochiGlassDefaults.Regular,
                    backdrop = glassBackdrop,
                    cornerRadius = 28.dp,
                ) {}
            }
            StartBarContent(
                enabled = enabled,
                running = running,
                summary = summary,
                verb = verb,
                onStart = onStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    } else {
        Surface(
            color = colors.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            shadowElevation = 14.dp,
            tonalElevation = 2.dp,
        ) {
            StartBarContent(
                enabled = enabled,
                running = running,
                summary = summary,
                verb = verb,
                onStart = onStart,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun StartBarContent(
    enabled: Boolean,
    running: Boolean,
    summary: String,
    verb: String,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                summary,
                style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        GradientButton(
            onClick = onStart,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                if (running) Icons.Rounded.AutoAwesome else Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (running) "正在${verb}…" else "开始${verb}",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun VideoCard(video: VideoInfo, thumbnail: ImageBitmap?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(178.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(colors.primaryContainer, colors.secondaryContainer),
                        ),
                    ),
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer.copy(alpha = 0.42f),
                            modifier = Modifier.size(54.dp),
                        )
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(88.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                            ),
                        ),
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.5f),
                ) {
                    Text(
                        if (video.isHls) "m3u8 · ${video.videoLabel}" else video.videoLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                ) {
                    Text(
                        formatDuration(video.durationMs),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = Color.White,
                    )
                }
            }
            Column(Modifier.padding(16.dp)) {
                Text(
                    video.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${video.displayWidth}×${video.displayHeight} · ${formatFps(video.fps)} · ${formatBytes(video.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (video.isHls) {
                        TagPill(
                            text = "m3u8 文件夹",
                            container = colors.primaryContainer.copy(alpha = 0.65f),
                            content = colors.onPrimaryContainer,
                        )
                    }
                    TagPill(video.videoLabel)
                    TagPill(
                        "视频 ${if (video.bitrate > 0) formatBitrate(video.bitrate) else "码率未知"}",
                    )
                    if (video.hasAudio) {
                        TagPill("音频 ${video.audioLabel ?: "未知"}")
                        TagPill(
                            "音频 ${if (video.audioBitrate > 0) formatBitrate(video.audioBitrate) else "码率未知"}",
                        )
                    } else {
                        TagPill("无音频")
                    }
                    if (video.rotation != 0) {
                        TagPill("旋转 ${video.rotation}°")
                    }
                }
            }
        }
    }
}

@Composable
private fun ContainerSection(
    settings: SettingsState,
    onContainer: (ContainerFormat) -> Unit,
    lossless: Boolean = false,
    source: VideoInfo? = null,
) {
    val colors = MaterialTheme.colorScheme
    SectionCard(title = "输出格式") {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ContainerFormat.entries.forEach { format ->
                PresetPill(
                    label = format.label,
                    selected = settings.container == format,
                    enabled = !lossless || source == null ||
                        AppModel.isLosslessContainerCompatible(source, format),
                    onClick = { onContainer(format) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val note = if (lossless && source != null) {
            "无损模式只列出与源编码兼容的封装格式。当前源：${source.videoLabel} / " +
                "${source.audioLabel ?: "无音频"}"
        } else {
            when (settings.container) {
                ContainerFormat.MP4 ->
                    "MP4：兼容性最好。H.264/H.265 可用硬件；VP9 仅软件；不支持 VP8"
                ContainerFormat.MKV ->
                    "MKV：支持 H.264/H.265/AV1/VP9/VP8，软件编码，保存到下载目录"
                ContainerFormat.WEBM ->
                    "WebM：网页与开源播放器常用，支持 AV1/VP9/VP8 和 Opus 音频，软件编码"
            }
        }
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EngineSection(
    video: VideoInfo,
    settings: SettingsState,
    onEngine: (Engine) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hwAvailable = AppModel.hardwareAvailable(video, settings)
    SectionCard(title = "编码引擎") {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            EngineCard(
                label = "硬件编码",
                subtitle = if (hwAvailable) "更快、更省电" else "当前不可用",
                selected = settings.engine == Engine.HARDWARE,
                enabled = hwAvailable,
                onClick = { onEngine(Engine.HARDWARE) },
                icon = {
                    Icon(
                        Icons.Rounded.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.weight(1f),
            )
            EngineCard(
                label = "软件编码",
                subtitle = "FFmpeg · 较慢",
                selected = settings.engine == Engine.SOFTWARE,
                enabled = true,
                onClick = { onEngine(Engine.SOFTWARE) },
                icon = {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                video.isHls ->
                    "m3u8 文件夹使用内置 FFmpeg 软件转码，硬件编码不可选"
                !hwAvailable && settings.container != ContainerFormat.MP4 ->
                    "当前封装格式（${settings.container.label}）只能使用软件编码"
                !hwAvailable ->
                    "当前编码和分辨率没有可用的硬件编码路径，所以硬件编码不可选"
                else ->
                    "硬件编码调用手机 MediaCodec（快）；软件编码用内置 FFmpeg（兼容性更好，较慢）"
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EngineCard(
    label: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when {
            !enabled -> colors.surfaceContainerHigh.copy(alpha = 0.45f)
            selected -> colors.primaryContainer
            else -> colors.surfaceContainerHigh
        },
        animationSpec = tween(220),
        label = "engineContainer",
    )
    val content by animateColorAsState(
        targetValue = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
        animationSpec = tween(220),
        label = "engineContent",
    )
    val border by animateColorAsState(
        targetValue = if (selected && enabled) colors.primary else colors.outlineVariant.copy(alpha = 0.3f),
        animationSpec = tween(220),
        label = "engineBorder",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(86.dp),
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = content,
        border = BorderStroke(if (selected && enabled) 1.5.dp else 1.dp, border),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(6.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                )
                if (selected) {
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = if (selected && enabled) 0.72f else 0.62f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CodecRow(video: VideoInfo, settings: SettingsState, onCodec: (TargetCodec) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TargetCodec.entries.chunked(3).forEach { rowCodecs ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowCodecs.forEach { codec ->
                    CodecCard(video, settings, codec, onCodec, Modifier.weight(1f))
                }
                repeat(3 - rowCodecs.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "硬件编码仅用于 MP4 中的 H.264/H.265/AV1；VP9、VP8 与 MKV/WebM 使用软件编码",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
}

@Composable
private fun CodecCard(
    video: VideoInfo,
    settings: SettingsState,
    codec: TargetCodec,
    onCodec: (TargetCodec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val supported = settings.container.supports(codec)
    val hardwareRes = if (supported) {
        AppModel.hardwareResolutions(video, settings.encoders, codec, settings.container)
    } else {
        emptyList()
    }
    val selected = settings.codec == codec
    val containerColor by animateColorAsState(
        targetValue = when {
            !supported -> colors.surfaceContainerHigh.copy(alpha = 0.45f)
            selected -> colors.primaryContainer
            else -> colors.surfaceContainerHigh
        },
        animationSpec = tween(220),
        label = "codecContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !supported -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
        animationSpec = tween(220),
        label = "codecContent",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected && supported) colors.primary else colors.outlineVariant.copy(alpha = 0.3f),
        animationSpec = tween(220),
        label = "codecBorder",
    )
    Surface(
        onClick = { onCodec(codec) },
        enabled = supported,
        modifier = modifier.height(92.dp),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(if (selected && supported) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    codec.shortLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                )
                if (selected) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(18.dp).background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            val subtitle = when {
                !supported -> "此格式不支持"
                hardwareRes.isEmpty() -> "仅软件"
                hardwareRes.first() == ResolutionOption.ORIGINAL -> "硬件可用"
                else -> "硬≤${hardwareRes.first().label}"
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = if (selected) 0.72f else 0.62f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BitrateCard(
    video: VideoInfo,
    settings: SettingsState,
    onBitrate: (Int) -> Unit,
    onAutoBitrate: () -> Unit,
    onAudioBitrate: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bounds = AppModel.bitrateBounds(video, settings)
    val loMbps = bounds.first / 1_000_000f
    val hiMbps = bounds.last / 1_000_000f
    val sliderEnd = if (hiMbps > loMbps) hiMbps else loMbps + 1f
    val estimated = VideoProbe.estimatedOutputBytes(
        settings.bitrateBps,
        settings.keepAudio,
        video.durationMs,
    )
    SectionCard(
        title = "码率与体积",
        trailing = {
            if (LocalUiStyle.current == UiStyle.MOCHI) {
                val mochi = MochiChipDefaults.colors().copy(
                    container = colors.surfaceContainerHigh,
                    content = colors.onSurfaceVariant,
                    selectedContainer = colors.primaryContainer,
                    selectedContent = colors.onPrimaryContainer,
                )
                MochiChip(
                    label = "推荐",
                    selected = settings.autoBitrate,
                    onClick = onAutoBitrate,
                    showCheck = settings.autoBitrate,
                    colors = mochi,
                )
            } else {
                FilterChip(
                    selected = settings.autoBitrate,
                    onClick = onAutoBitrate,
                    label = { Text("推荐", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = colors.surfaceContainerHigh,
                        labelColor = colors.onSurfaceVariant,
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer,
                        selectedLeadingIconColor = colors.onPrimaryContainer,
                    ),
                )
            }
        },
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                formatBitrate(settings.bitrateBps),
                style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                color = colors.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (settings.autoBitrate) "按分辨率和编码自动推荐" else "手动设置",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        AppSlider(
            value = (settings.bitrateBps / 1_000_000f).coerceIn(loMbps, sliderEnd),
            onValueChange = { mbps ->
                onBitrate((mbps * 10).roundToInt() * 100_000)
            },
            valueRange = loMbps..sliderEnd,
            colors = SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = colors.primary,
                inactiveTrackColor = colors.surfaceContainerHighest,
                activeTickColor = colors.onPrimary,
                inactiveTickColor = colors.outlineVariant,
            ),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceContainerHigh,
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "预计输出体积",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    AnimatedContent(
                        targetState = formatBytes(estimated),
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "estimateValue",
                    ) { text ->
                        Text(
                            "≈ $text",
                            style = MaterialTheme.typography.titleLarge.merge(TabularNumbers),
                            color = colors.onSurface,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "原文件 ${formatBytes(video.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                        color = colors.onSurfaceVariant,
                    )
                }
                val percent = if (video.sizeBytes > 0) {
                    (1.0 - estimated.toDouble() / video.sizeBytes) * 100.0
                } else 0.0
                if (video.sizeBytes > 0 && abs(percent) >= 1.0) {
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
                } else if (video.sizeBytes > 0 && video.durationMs > 0) {
                    TagPill("体积相近")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "码率越低体积越小，画质损失越明显；拖动滑杆后会自动切到手动模式",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        if (bounds.first > AppModel.MIN_BITRATE || bounds.last < AppModel.MAX_BITRATE) {
            Spacer(Modifier.height(4.dp))
            Text(
                "当前编码器支持的码率范围：${formatBitrate(bounds.first)} – ${formatBitrate(bounds.last)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (video.hasAudio && settings.keepAudio) {
            Spacer(Modifier.height(14.dp))
            Text(
                "音频码率",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (settings.engine == Engine.SOFTWARE) {
                    "软件转码默认沿用源音频码率，也可手动指定。"
                } else {
                    "硬件转码会直接复制原音轨，音频码率设置仅在软件转码时生效。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val audioOptions = listOf(0, 96_000, 128_000, 192_000, 256_000, 320_000)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                audioOptions.forEach { bps ->
                    ChoiceChip(
                        label = if (bps == 0) "默认（源）" else "${bps / 1000}k",
                        selected = settings.audioBitrateBps == bps,
                        enabled = settings.engine == Engine.SOFTWARE,
                        onClick = { onAudioBitrate(bps) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioCard(
    video: VideoInfo,
    settings: SettingsState,
    onKeepAudio: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SectionCard(title = "音频") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                label = "保留原音",
                selected = settings.keepAudio,
                enabled = video.audioCanCopy || settings.engine == Engine.SOFTWARE,
                onClick = { onKeepAudio(true) },
            )
            ChoiceChip(
                label = "移除音频",
                selected = !settings.keepAudio,
                onClick = { onKeepAudio(false) },
            )
        }
        Spacer(Modifier.height(10.dp))
        val audioTarget = if (settings.container == ContainerFormat.WEBM) "Opus" else "AAC"
        val note = when {
            settings.engine == Engine.SOFTWARE && settings.keepAudio ->
                "软件编码会把原音轨重新编码为 $audioTarget 128k 立体声"
            settings.engine == Engine.SOFTWARE && !settings.keepAudio ->
                "将输出无声视频"
            video.audioCanCopy ->
                "原音轨（${video.audioLabel ?: "AAC"}）直接复制，不重新编码，音质不变"
            else ->
                "当前音频编码（${video.audioLabel ?: "未知"}）暂不支持保留，将输出无声视频"
        }
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun OutputCard(video: VideoInfo, settings: SettingsState) {
    val colors = MaterialTheme.colorScheme
    val outputName = VideoProbe.suggestedOutputName(
        video,
        settings.codec,
        settings.resolution.shortSide,
        settings.container.extension,
    )
    SectionCard(title = "保存位置") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape,
                color = colors.primaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    settings.container.saveLocationLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                Text(
                    "输出 ${settings.container.label}，完成后自动保存到" +
                        if (settings.container == ContainerFormat.MKV) "下载目录" else "相册",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    "输出文件名",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    outputName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                )
            }
        }
    }
}
