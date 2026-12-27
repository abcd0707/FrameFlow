@file:OptIn(ExperimentalMaterial3Api::class)

package com.dsh.transcoder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.VideoInfo
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.core.formatDuration
import com.dsh.transcoder.core.formatFps
import com.dsh.transcoder.ui.theme.TabularNumbers
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop

@Composable
fun HlsWorkbenchScreen(
    video: VideoInfo?,
    thumbnail: ImageBitmap?,
    probing: Boolean,
    selectingMp4: Boolean,
    running: Boolean,
    onBack: () -> Unit,
    onPickFolder: () -> Unit,
    onConvertToMp4: () -> Unit,
    onPlay: () -> Unit,
    onPickMp4: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hls = video?.takeIf { it.isHls }
    val barBackdrop = if (LocalUiStyle.current == UiStyle.MOCHI) {
        rememberMochiBackdrop(colors.background)
    } else {
        null
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            FlowTopBar(
                title = "m3u8 工作台",
                onBack = onBack,
                glassBackdrop = barBackdrop,
                classicTitle = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(colors.primary, colors.tertiary),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = colors.onPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("m3u8 工作台", style = MaterialTheme.typography.titleLarge)
                    }
                },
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
            Appear(0) {
                SectionCard(title = "m3u8 视频") {
                    if (hls == null) {
                        EmptyHlsState(
                            probing = probing,
                            busy = selectingMp4 || running,
                            onPickFolder = onPickFolder,
                        )
                    } else {
                        HlsSelectedContent(
                            video = hls,
                            thumbnail = thumbnail,
                            probing = probing,
                            busy = selectingMp4 || running,
                            onPickFolder = onPickFolder,
                            onConvertToMp4 = onConvertToMp4,
                            onPlay = onPlay,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Appear(100) {
                SectionCard(title = "MP4 转 m3u8") {
                    Text(
                        "选好 MP4 后先进入设置页，确认分片时长和转换方式，再开始生成 m3u8 播放列表和 TS 分片。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Mp4ConvertButton(
                        selecting = selectingMp4,
                        enabled = !selectingMp4 && !running,
                        onClick = onPickMp4,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "输出保存到：下载 / Download / 帧流 / <名称>_hls_时间戳/",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun EmptyHlsState(probing: Boolean, busy: Boolean, onPickFolder: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.primaryContainer,
                            colors.secondaryContainer,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "还没有选择 m3u8 文件夹",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "选择包含 m3u8 和分片的文件夹，自动识别封面、时长和编码信息",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(18.dp))
        GradientButton(
            onClick = onPickFolder,
            enabled = !probing && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (probing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = colors.onPrimary,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在扫描文件夹…", style = MaterialTheme.typography.titleMedium)
            } else {
                Icon(
                    Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("选择 m3u8 文件夹", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun HlsSelectedContent(
    video: VideoInfo,
    thumbnail: ImageBitmap?,
    probing: Boolean,
    busy: Boolean,
    onPickFolder: () -> Unit,
    onConvertToMp4: () -> Unit,
    onPlay: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(168.dp)
            .clip(RoundedCornerShape(18.dp))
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
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.size(50.dp),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(80.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                    ),
                ),
        )
        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = 0.5f),
        ) {
            Text(
                "m3u8 · ${video.videoLabel}",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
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
    Spacer(Modifier.height(12.dp))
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
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TagPill("m3u8 文件夹", colors.primaryContainer.copy(alpha = 0.65f), colors.onPrimaryContainer)
        if (video.hasAudio) {
            TagPill("音频 ${video.audioLabel ?: "未知"}")
        } else {
            TagPill("无音频")
        }
        if (video.rotation != 0) TagPill("旋转 ${video.rotation}°")
    }
    Spacer(Modifier.height(14.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GradientButton(
            onClick = onConvertToMp4,
            enabled = !probing && !busy,
            modifier = Modifier.weight(1.15f),
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("转成 MP4", style = MaterialTheme.typography.titleSmall)
        }
        AppOutlinedButton(
            onClick = onPlay,
            enabled = !probing && !busy,
            modifier = Modifier.weight(1f).height(56.dp),
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                colors.outline.copy(alpha = if (!probing && !busy) 0.7f else 0.3f),
            ),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text("播放", style = MaterialTheme.typography.titleSmall)
        }
    }
    Spacer(Modifier.height(10.dp))
    AppOutlinedButton(
        onClick = onPickFolder,
        enabled = !probing && !busy,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = CircleShape,
        border = BorderStroke(
            1.dp,
            colors.outline.copy(alpha = if (!probing && !busy) 0.55f else 0.25f),
        ),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurfaceVariant),
    ) {
        if (probing) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = colors.primary,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text("正在读取文件夹…", style = MaterialTheme.typography.labelLarge)
        } else {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("更换 m3u8 文件夹", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun Mp4ConvertButton(selecting: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = CircleShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (selecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = colors.onSecondaryContainer,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在读取 MP4…", style = MaterialTheme.typography.titleSmall)
            } else {
                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("选择 MP4", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
