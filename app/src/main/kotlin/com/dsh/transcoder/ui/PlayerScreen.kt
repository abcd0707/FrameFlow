package com.dsh.transcoder.ui

import android.app.Activity
import android.view.WindowManager
import android.widget.VideoView
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.dsh.transcoder.core.VideoInfo
import com.dsh.transcoder.core.formatDuration
import com.dsh.transcoder.ui.theme.TabularNumbers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val PlayerAccent = Color(0xFFFFB688)

@Composable
fun PlayerScreen(video: VideoInfo, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val path = video.localInputPath
    val darkAppTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableStateOf(0L) }
    var positionMs by remember { mutableStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableStateOf(0f) }

    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.isAppearanceLightStatusBars = !darkAppTheme
            controller?.isAppearanceLightNavigationBars = !darkAppTheme
            videoView?.stopPlayback()
        }
    }

    LaunchedEffect(prepared) {
        while (isActive && prepared) {
            val vv = videoView ?: break
            val currentDuration = vv.duration
            if (currentDuration > 0) durationMs = currentDuration.toLong()
            if (!dragging) {
                val current = vv.currentPosition.toLong().coerceAtLeast(0L)
                positionMs = current
                if (currentDuration > 0) {
                    sliderValue = (current.toFloat() / currentDuration.toFloat()).coerceIn(0f, 1f)
                }
            }
            playing = vv.isPlaying
            delay(250)
        }
    }

    fun togglePlayback() {
        val vv = videoView ?: return
        if (error != null) return
        if (completed) {
            vv.seekTo(0)
            completed = false
            positionMs = 0L
            sliderValue = 0f
            vv.start()
            playing = true
            return
        }
        if (vv.isPlaying) {
            vv.pause()
            playing = false
        } else {
            vv.start()
            playing = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        FlowingBackdrop(
            modifier = Modifier.matchParentSize(),
            intensity = 0.45f,
            dark = true,
        )
        if (path.isNullOrBlank()) {
            PlayerError(message = "没有可播放的 m3u8 文件")
        } else if (error != null) {
            PlayerError(message = error ?: "播放失败")
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(path)
                        setOnPreparedListener { mp ->
                            prepared = true
                            mp.isLooping = false
                            durationMs = getDuration().toLong().coerceAtLeast(0L)
                            start()
                            playing = true
                        }
                        setOnCompletionListener {
                            playing = false
                            completed = true
                            positionMs = durationMs
                            sliderValue = 1f
                        }
                        setOnErrorListener { _, what, extra ->
                            error = "无法播放这个 m3u8（$what / $extra）"
                            playing = false
                            true
                        }
                        videoView = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (!prepared) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(42.dp),
                    color = Color.White,
                    strokeWidth = 3.dp,
                )
            }
        }

        // 顶部返回与标题
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent),
                    ),
                )
                .statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconButton(onClick = onBack, glass = false) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    video.name.ifBlank { "m3u8 播放" },
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "m3u8 本地播放",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f),
                )
            }
        }

        // 底部播放控件
        if (!path.isNullOrBlank() && error == null) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp),
            ) {
                AppSlider(
                    value = sliderValue.coerceIn(0f, 1f),
                    onValueChange = {
                        dragging = true
                        sliderValue = it
                    },
                    onValueChangeFinished = {
                        val dur = durationMs
                        if (dur > 0) {
                            val target = (sliderValue * dur).toInt().coerceIn(0, dur.toInt())
                            videoView?.seekTo(target)
                            positionMs = target.toLong()
                            if (completed && sliderValue < 0.999f) completed = false
                        }
                        dragging = false
                    },
                    enabled = prepared && durationMs > 0,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = PlayerAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.30f),
                        disabledThumbColor = Color.White.copy(alpha = 0.35f),
                        disabledActiveTrackColor = Color.White.copy(alpha = 0.20f),
                        disabledInactiveTrackColor = Color.White.copy(alpha = 0.12f),
                    ),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconButton(onClick = { togglePlayback() }, enabled = prepared, glass = false) {
                        Icon(
                            imageVector = when {
                                completed -> Icons.Rounded.Replay
                                playing -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = when {
                                completed -> "重播"
                                playing -> "暂停"
                                else -> "播放"
                            },
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        formatDuration(positionMs),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        formatDuration(durationMs),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerError(message: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
    }
}
