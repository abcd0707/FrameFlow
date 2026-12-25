@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.dsh.transcoder.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.VideoInfo
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.core.formatDuration
import com.dsh.transcoder.core.formatFps
import com.dsh.transcoder.ui.theme.TabularNumbers

private val SegmentOptions = listOf(2, 4, 6, 10)

@Composable
fun Mp4ToHlsScreen(
    source: VideoInfo,
    thumbnail: ImageBitmap?,
    segmentSeconds: Int,
    forceTranscode: Boolean,
    running: Boolean,
    onBack: () -> Unit,
    onSegment: (Int) -> Unit,
    onForceTranscode: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val copyCompatible = AppModel.isHlsCopyCompatible(source)
    val copies = !forceTranscode && copyCompatible
    val modeLabel = if (copies) "无损优先" else "重编码 H.264/AAC"
    val summary = "${source.displayWidth}×${source.displayHeight} · m3u8 · ${segmentSeconds} 秒分片 · $modeLabel"
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("MP4 转 m3u8 · 设置", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        bottomBar = {
            Surface(
                color = colors.surfaceContainer,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                shadowElevation = 14.dp,
                tonalElevation = 2.dp,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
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
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            if (running) Icons.Rounded.AutoAwesome else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (running) "正在转换…" else "开始转换",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Appear(0) { Mp4SourceCard(source, thumbnail) }
            Spacer(Modifier.height(18.dp))
            Appear(70) {
                SectionCard(title = "转换方式") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChoiceChip(
                            label = "自动（优先无损）",
                            selected = !forceTranscode,
                            enabled = !running,
                            onClick = { onForceTranscode(false) },
                        )
                        ChoiceChip(
                            label = "重编码 H.264/AAC",
                            selected = forceTranscode,
                            enabled = !running,
                            onClick = { onForceTranscode(true) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            forceTranscode ->
                                "所有画面都会重新编码成 H.264 + AAC，兼容性最好，但需要花较长时间。"
                            copyCompatible ->
                                "当前视频是 ${source.videoLabel} / ${source.audioLabel ?: "无音频"}，可以直接逐流复制，速度很快且不损失画质。"
                            else ->
                                "当前视频是 ${source.videoLabel} / ${source.audioLabel ?: "无音频"}，无法直接转封装，会自动转成 H.264 + AAC 再生成 m3u8。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Appear(120) {
                SectionCard(title = "HLS 分片") {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SegmentOptions.forEach { seconds ->
                            ChoiceChip(
                                label = "${seconds} 秒",
                                selected = segmentSeconds == seconds,
                                enabled = !running,
                                onClick = { onSegment(seconds) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "每个 TS 分片的时长。分片越短起播越快，但文件数量更多；默认 4 秒。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Appear(170) {
                SectionCard(title = "输出") {
                    OutputRow(label = "播放列表", value = "index.m3u8")
                    OutputRow(label = "分片文件", value = "segment_000.ts、segment_001.ts …")
                    OutputRow(label = "容器", value = "HLS / MPEG-TS")
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "下载 / Download / 帧流 / <名称>_hls_时间戳/",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun Mp4SourceCard(source: VideoInfo, thumbnail: ImageBitmap?) {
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
                    .height(168.dp)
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
                        .height(84.dp)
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
                        source.videoLabel,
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
                        formatDuration(source.durationMs),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = Color.White,
                    )
                }
            }
            Column(Modifier.padding(16.dp)) {
                Text(
                    source.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${source.displayWidth}×${source.displayHeight} · ${formatFps(source.fps)} · " +
                        "${formatBytes(source.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagPill("源视频")
                    TagPill("MP4")
                    if (source.hasAudio) {
                        TagPill("音频 ${source.audioLabel ?: "未知"}")
                    } else {
                        TagPill("无音频")
                    }
                    if (source.rotation != 0) TagPill("旋转 ${source.rotation}°")
                }
            }
        }
    }
}

@Composable
private fun OutputRow(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
