@file:OptIn(ExperimentalLayoutApi::class)

package com.dsh.transcoder.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.core.content.ContextCompat
import com.dsh.transcoder.core.JobRequest
import com.dsh.transcoder.core.JobKind
import com.dsh.transcoder.core.DeviceProfile
import com.dsh.transcoder.core.DeviceResolutionPolicy
import com.dsh.transcoder.core.DeviceSettings
import com.dsh.transcoder.core.DeviceThreadMode
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.TranscodeCenter
import com.dsh.transcoder.service.TranscodeService
import com.dsh.transcoder.ui.theme.TranscodeTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscodeApp() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("transcoder_prefs", Context.MODE_PRIVATE)
    }
    val darkTheme = when (AppModel.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    TranscodeTheme(darkTheme = darkTheme) {
        ProvideFlowClock {
        val state by TranscodeCenter.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var pendingJob by remember { mutableStateOf<JobRequest?>(null) }
        var showSettings by remember { mutableStateOf(false) }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        LaunchedEffect(Unit) { AppModel.initializeDevice(context) }

        fun launchJob(request: JobRequest) {
            if (TranscodeCenter.state.value.phase == Phase.RUNNING) return
            val started = runCatching {
                TranscodeService.start(context, request)
            }.isSuccess
            if (started) {
                AppModel.screen = Screen.PROGRESS
            } else {
                scope.launch { snackbarHostState.showSnackbar("无法启动转码服务") }
            }
        }

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val error = AppModel.pickVideo(context, uri)
                    if (error != null) {
                        snackbarHostState.showSnackbar(error)
                    }
                }
            }
        }

        val folderPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val error = AppModel.pickHlsFolder(context, uri)
                    if (error != null) {
                        snackbarHostState.showSnackbar(error)
                    }
                }
            }
        }

        val mp4Picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val error = AppModel.pickMp4ForHls(context, uri)
                    if (error != null) {
                        snackbarHostState.showSnackbar(error)
                    }
                }
            }
        }

        val losslessPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val error = AppModel.pickLosslessVideo(context, uri)
                    if (error != null) {
                        snackbarHostState.showSnackbar(error)
                    }
                }
            }
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { _ ->
            pendingJob?.let { launchJob(it) }
            pendingJob = null
        }

        fun startWithPermission(request: JobRequest?) {
            if (request == null) {
                scope.launch { snackbarHostState.showSnackbar("当前设置无法生成任务") }
                return
            }
            if (TranscodeCenter.state.value.phase == Phase.RUNNING) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingJob = request
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchJob(request)
            }
        }

        fun beginStart() {
            startWithPermission(AppModel.buildRequest())
        }

        fun beginHlsExport() {
            startWithPermission(AppModel.buildHlsExportRequest())
        }

        LaunchedEffect(state.phase) {
            when (state.phase) {
                Phase.CANCELED -> {
                    val wasHls = state.request?.kind != null &&
                        state.request?.kind != JobKind.TRANSCODE
                    if (AppModel.screen == Screen.PROGRESS) {
                        AppModel.screen = when {
                            state.request?.kind == JobKind.HLS_EXPORT -> Screen.HLS_EXPORT
                            AppModel.video?.isHls == true -> Screen.HLS_WORKBENCH
                            else -> Screen.CONFIGURE
                        }
                    }
                    snackbarHostState.showSnackbar(if (wasHls) "已取消转换" else "已取消转码")
                    TranscodeCenter.reset()
                }
                Phase.SUCCESS, Phase.FAILED -> {
                    if (AppModel.screen != Screen.PROGRESS) AppModel.screen = Screen.PROGRESS
                }
                else -> Unit
            }
        }

        BackHandler(enabled = AppModel.screen == Screen.CONFIGURE) {
            AppModel.screen = if (AppModel.video?.isHls == true) {
                Screen.HLS_WORKBENCH
            } else {
                Screen.HOME
            }
        }
        BackHandler(enabled = AppModel.screen == Screen.HLS_WORKBENCH) {
            AppModel.screen = Screen.HOME
        }
        BackHandler(enabled = AppModel.screen == Screen.HLS_EXPORT) {
            AppModel.screen = Screen.HLS_WORKBENCH
        }
        BackHandler(enabled = AppModel.screen == Screen.HISTORY) {
            AppModel.screen = Screen.HOME
        }
        BackHandler(enabled = AppModel.screen == Screen.PLAYER) {
            AppModel.screen = Screen.HLS_WORKBENCH
        }
        BackHandler(enabled = AppModel.screen == Screen.PROGRESS) {
            val phase = TranscodeCenter.state.value.phase
            val kind = TranscodeCenter.state.value.request?.kind
            if (phase == Phase.RUNNING) {
                AppModel.screen = Screen.HOME
            } else {
                if (phase == Phase.SUCCESS && kind != JobKind.HLS_EXPORT) {
                    AppModel.clearSelection()
                }
                TranscodeCenter.reset()
                AppModel.screen = if (phase == Phase.SUCCESS && kind == JobKind.HLS_EXPORT) {
                    Screen.HLS_WORKBENCH
                } else {
                    Screen.HOME
                }
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            FlowingBackdrop(Modifier.matchParentSize())
            AnimatedContent(
                targetState = AppModel.screen,
                transitionSpec = {
                    when {
                        targetState == Screen.CONFIGURE && initialState == Screen.HOME ->
                            (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { it / 4 } +
                                fadeIn(tween(380))) togetherWith
                                (slideOutHorizontally(tween(300)) { -it / 8 } + fadeOut(tween(220)))

                        targetState == Screen.HOME && initialState == Screen.CONFIGURE ->
                            (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { -it / 4 } +
                                fadeIn(tween(380))) togetherWith
                                (slideOutHorizontally(tween(300)) { it / 8 } + fadeOut(tween(220)))

                        targetState == Screen.PROGRESS ->
                            (slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 12 } +
                                fadeIn(tween(420))) togetherWith
                                (fadeOut(tween(220)) + scaleOut(targetScale = 0.98f, animationSpec = tween(220)))

                        targetState == Screen.PLAYER ->
                            fadeIn(tween(280)) togetherWith fadeOut(tween(200))

                        else ->
                            (fadeIn(tween(380)) + slideInVertically(tween(380)) { it / 12 }) togetherWith
                                (fadeOut(tween(220)) + scaleOut(targetScale = 0.98f, animationSpec = tween(220)))
                    }
                },
                label = "screens",
            ) { screen ->
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        state = state,
                        probing = AppModel.probing,
                        onPickVideo = {
                            if (TranscodeCenter.state.value.phase != Phase.RUNNING &&
                                !AppModel.probing && !AppModel.probingMp4
                            ) {
                                picker.launch(arrayOf("video/*"))
                            }
                        },
                        onOpenHlsWorkbench = {
                            if (TranscodeCenter.state.value.phase != Phase.RUNNING && !AppModel.probing) {
                                AppModel.screen = Screen.HLS_WORKBENCH
                            }
                        },
                        onOpenLossless = {
                            if (TranscodeCenter.state.value.phase != Phase.RUNNING &&
                                !AppModel.probing && !AppModel.probingMp4
                            ) {
                                losslessPicker.launch(arrayOf("video/*"))
                            }
                        },
                        onOpenHistory = { AppModel.screen = Screen.HISTORY },
                        onOpenProgress = { AppModel.screen = Screen.PROGRESS },
                        onOpenSettings = { showSettings = true },
                        resumeVideoName = AppModel.video?.name,
                        onResumeConfigure = {
                            AppModel.screen = if (AppModel.video?.isHls == true) {
                                Screen.HLS_WORKBENCH
                            } else {
                                Screen.CONFIGURE
                            }
                        },
                    )

                    Screen.CONFIGURE -> {
                        val video = AppModel.video
                        val settings = AppModel.settings
                        if (video != null && settings != null) {
                            ConfigureScreen(
                                video = video,
                                settings = settings,
                                thumbnail = AppModel.thumbnail,
                                state = state,
                                onBack = {
                                    AppModel.screen = if (video.isHls) {
                                        Screen.HLS_WORKBENCH
                                    } else {
                                        Screen.HOME
                                    }
                                },
                                onPreset = AppModel::applyPreset,
                                onCodec = AppModel::setCodec,
                                onContainer = AppModel::setContainer,
                                onEngine = AppModel::setEngine,
                                onResolution = AppModel::setResolution,
                                onBitrate = AppModel::setBitrate,
                                onAutoBitrate = AppModel::enableAutoBitrate,
                                onKeepAudio = AppModel::setKeepAudio,
                                lossless = AppModel.lossless,
                                losslessAvailable = AppModel.losslessAvailable(video),
                                onLossless = AppModel::setLosslessMode,
                                deviceProfile = AppModel.deviceProfile,
                                autoAdapt = AppModel.deviceSettings.autoAdapt,
                                threads = AppModel.effectiveThreads,
                                onDeviceRecommend = {
                                    if (!AppModel.applyDeviceRecommendation()) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("正在检测设备，请稍候再试")
                                        }
                                    }
                                },
                                onStart = { beginStart() },
                            )
                        } else {
                            LaunchedEffect(Unit) { AppModel.screen = Screen.HOME }
                        }
                    }

                    Screen.HLS_WORKBENCH -> {
                        val hlsVideo = AppModel.video?.takeIf { it.isHls }
                        HlsWorkbenchScreen(
                            video = hlsVideo,
                            thumbnail = if (hlsVideo != null) AppModel.thumbnail else null,
                            probing = AppModel.probing,
                            selectingMp4 = AppModel.probingMp4,
                            running = state.phase == Phase.RUNNING,
                            onBack = { AppModel.screen = Screen.HOME },
                            onPickFolder = {
                                if (TranscodeCenter.state.value.phase != Phase.RUNNING &&
                                    !AppModel.probing && !AppModel.probingMp4
                                ) {
                                    folderPicker.launch(null)
                                }
                            },
                            onConvertToMp4 = {
                                if (hlsVideo != null) AppModel.screen = Screen.CONFIGURE
                            },
                            onPlay = {
                                if (hlsVideo != null) AppModel.screen = Screen.PLAYER
                            },
                            onPickMp4 = {
                                if (TranscodeCenter.state.value.phase != Phase.RUNNING &&
                                    !AppModel.probingMp4 && !AppModel.probing
                                ) {
                                    mp4Picker.launch(arrayOf("video/mp4"))
                                }
                            },
                        )
                    }

                    Screen.HLS_EXPORT -> {
                        val source = AppModel.hlsSource
                        if (source != null) {
                            Mp4ToHlsScreen(
                                source = source,
                                thumbnail = AppModel.hlsSourceThumbnail,
                                segmentSeconds = AppModel.hlsSegmentSeconds,
                                forceTranscode = AppModel.hlsForceTranscode,
                                running = state.phase == Phase.RUNNING,
                                onBack = { AppModel.screen = Screen.HLS_WORKBENCH },
                                onSegment = { AppModel.hlsSegmentSeconds = it },
                                onForceTranscode = { AppModel.hlsForceTranscode = it },
                                onStart = { beginHlsExport() },
                            )
                        } else {
                            LaunchedEffect(Unit) { AppModel.screen = Screen.HLS_WORKBENCH }
                        }
                    }

                    Screen.HISTORY -> HistoryScreen(onBack = { AppModel.screen = Screen.HOME })

                    Screen.PLAYER -> {
                        val hlsVideo = AppModel.video?.takeIf { it.isHls }
                        if (hlsVideo != null) {
                            PlayerScreen(
                                video = hlsVideo,
                                onBack = { AppModel.screen = Screen.HLS_WORKBENCH },
                            )
                        } else {
                            LaunchedEffect(Unit) { AppModel.screen = Screen.HLS_WORKBENCH }
                        }
                    }

                    Screen.PROGRESS -> ProgressScreen(
                        state = state,
                        canRetry = TranscodeCenter.lastRequest != null,
                        onBack = {
                            val phase = TranscodeCenter.state.value.phase
                            val kind = TranscodeCenter.state.value.request?.kind
                            if (phase == Phase.RUNNING) {
                                AppModel.screen = Screen.HOME
                            } else {
                                if (phase == Phase.SUCCESS && kind != JobKind.HLS_EXPORT) {
                                    AppModel.clearSelection()
                                }
                                TranscodeCenter.reset()
                                AppModel.screen = if (
                                    phase == Phase.SUCCESS && kind == JobKind.HLS_EXPORT
                                ) {
                                    Screen.HLS_WORKBENCH
                                } else {
                                    Screen.HOME
                                }
                            }
                        },
                        onCancel = { TranscodeCenter.cancel() },
                        onOpenOutput = {
                            if (state.request?.kind == JobKind.HLS_EXPORT) {
                                TranscodeCenter.reset()
                                AppModel.screen = Screen.HLS_WORKBENCH
                            } else {
                                val uri = state.outputUri
                                if (uri != null) {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, state.request?.outputMime ?: "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("没有可以播放这个视频的应用")
                                    }
                                }
                                }
                            }
                        },
                        onAgain = {
                            TranscodeCenter.reset()
                            AppModel.clearSelection()
                            AppModel.screen = Screen.HOME
                        },
                        onRetry = {
                            TranscodeCenter.lastRequest?.let { request -> launchJob(request) }
                        },
                        onBackToConfigure = {
                            val kind = TranscodeCenter.state.value.request?.kind
                            TranscodeCenter.reset()
                            AppModel.screen = if (kind == JobKind.HLS_EXPORT) {
                                Screen.HLS_EXPORT
                            } else {
                                Screen.CONFIGURE
                            }
                        },
                    )
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            )
        }

        if (showSettings) {
            ModalBottomSheet(
                onDismissRequest = { showSettings = false },
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                dragHandle = { BottomSheetDefaults.DragHandle() },
            ) {
                SettingsSheetContent(
                    themeMode = AppModel.themeMode,
                    onTheme = { mode ->
                        AppModel.themeMode = mode
                        prefs.edit().putString("theme_mode", mode.name).apply()
                    },
                    deviceProfile = AppModel.deviceProfile,
                    deviceSettings = AppModel.deviceSettings,
                    deviceRefreshing = AppModel.deviceRefreshing,
                    hasCurrentVideo = AppModel.video != null,
                    canApplyDevice = AppModel.video != null && state.phase != Phase.RUNNING,
                    onDeviceSettings = { next ->
                        AppModel.updateDeviceSettings(context, next)
                    },
                    onRefreshDevice = {
                        scope.launch { AppModel.refreshDeviceProfile(context) }
                    },
                    onApplyDevice = {
                        if (AppModel.applyDeviceRecommendation()) {
                            showSettings = false
                            AppModel.screen = Screen.CONFIGURE
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar("正在检测设备，请稍候再试")
                            }
                        }
                    },
                )
            }
        }
        }
    }
}

@Composable
private fun DeviceSettingsSection(
    profile: DeviceProfile?,
    settings: DeviceSettings,
    refreshing: Boolean,
    hasCurrentVideo: Boolean,
    canApply: Boolean,
    onSettings: (DeviceSettings) -> Unit,
    onRefresh: () -> Unit,
    onApply: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val maxThreads = settings.maxThreads(profile)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Memory,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("设备与性能", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
        }
        Spacer(Modifier.size(8.dp))
        Text(
            "自动检测手机 CPU、内存和编码器能力，给当前设备更稳的转码参数。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.size(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    profile?.summary ?: "正在检测设备…",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                if (profile != null) {
                    Spacer(Modifier.size(4.dp))
                    Text(
                        profile.codecAdvice,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        profile.hardwareAdvice,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        OutlinedButton(
            onClick = onRefresh,
            enabled = !refreshing,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(50),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (refreshing) "正在检测…" else "重新检测设备")
        }
        if (hasCurrentVideo) {
            Spacer(Modifier.size(8.dp))
            GradientButton(
                onClick = onApply,
                enabled = canApply,
                modifier = Modifier.fillMaxWidth(),
                height = 48.dp,
            ) {
                Text("应用推荐到当前视频", style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.size(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自动适配设备", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text(
                    "新视频默认采用推荐编码、硬件策略和码率",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.autoAdapt,
                onCheckedChange = { onSettings(settings.copy(autoAdapt = it)) },
            )
        }
        Spacer(Modifier.size(14.dp))
        Text("编码线程数", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        Spacer(Modifier.size(2.dp))
        Text(
            "用于 FFmpeg 软件编码；硬件编码由系统调度。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.size(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(
                label = "自动（${profile?.recommendedThreads ?: "—"}）",
                selected = settings.threadMode == DeviceThreadMode.AUTO,
                onClick = { onSettings(settings.copy(threadMode = DeviceThreadMode.AUTO)) },
            )
            ChoiceChip(
                label = "手动",
                selected = settings.threadMode == DeviceThreadMode.MANUAL,
                onClick = { onSettings(settings.copy(threadMode = DeviceThreadMode.MANUAL)) },
            )
        }
        if (settings.threadMode == DeviceThreadMode.MANUAL) {
            Spacer(Modifier.size(2.dp))
            val currentThreads = settings.manualThreads.coerceIn(1, maxThreads)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        onSettings(
                            settings.copy(
                                manualThreads = (currentThreads - 1).coerceAtLeast(1),
                            ),
                        )
                    },
                    enabled = currentThreads > 1,
                ) {
                    Icon(Icons.Rounded.Remove, contentDescription = "减少线程")
                }
                Text(
                    "$currentThreads 线程",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                IconButton(
                    onClick = {
                        onSettings(
                            settings.copy(
                                manualThreads = (currentThreads + 1).coerceAtMost(maxThreads),
                            ),
                        )
                    },
                    enabled = currentThreads < maxThreads,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "增加线程")
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "最多 $maxThreads 线程",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.size(14.dp))
        Text("分辨率上限", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        Spacer(Modifier.size(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeviceResolutionPolicy.entries.forEach { policy ->
                ChoiceChip(
                    label = policy.label,
                    selected = settings.resolutionPolicy == policy,
                    onClick = { onSettings(settings.copy(resolutionPolicy = policy)) },
                )
            }
        }
        Spacer(Modifier.size(6.dp))
        val cap = profile?.resolutionCapShortSide ?: 0
        Text(
            when (settings.resolutionPolicy) {
                DeviceResolutionPolicy.AUTO -> when {
                    !settings.autoAdapt -> "自动：关闭自动适配时不限制分辨率"
                    cap > 0 -> "自动：跟随设备档位，上限 ${cap}p"
                    else -> "自动：当前设备不限制分辨率"
                }
                DeviceResolutionPolicy.ORIGINAL -> "原画：不设置分辨率上限"
                else -> "固定上限：新视频最高 ${settings.resolutionPolicy.label}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsSheetContent(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    deviceProfile: DeviceProfile?,
    deviceSettings: DeviceSettings,
    deviceRefreshing: Boolean,
    hasCurrentVideo: Boolean,
    canApplyDevice: Boolean,
    onDeviceSettings: (DeviceSettings) -> Unit,
    onRefreshDevice: () -> Unit,
    onApplyDevice: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .flowingBackground(
                shape = RectangleShape,
                baseColor = colors.surfaceContainerLow,
                intensity = 0.35f,
                phaseOffset = 0.23f,
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
    ) {
        Text("外观", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
        Spacer(Modifier.size(6.dp))
        Text(
            "选择应用主题",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.size(14.dp))
        ThemeMode.entries.forEach { mode ->
            val label = when (mode) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色"
                ThemeMode.DARK -> "深色"
            }
            val icon = when (mode) {
                ThemeMode.SYSTEM -> Icons.Rounded.Contrast
                ThemeMode.LIGHT -> Icons.Rounded.LightMode
                ThemeMode.DARK -> Icons.Rounded.DarkMode
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onTheme(mode) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (themeMode == mode) colors.primaryContainer else colors.surfaceContainerHigh,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (themeMode == mode) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                RadioButton(
                    selected = themeMode == mode,
                    onClick = { onTheme(mode) },
                )
            }
        }
        HorizontalDivider(
            Modifier.padding(vertical = 16.dp),
            color = colors.outlineVariant.copy(alpha = 0.45f),
        )
        DeviceSettingsSection(
            profile = deviceProfile,
            settings = deviceSettings,
            refreshing = deviceRefreshing,
            hasCurrentVideo = hasCurrentVideo,
            canApply = canApplyDevice,
            onSettings = onDeviceSettings,
            onRefresh = onRefreshDevice,
            onApply = onApplyDevice,
        )
        HorizontalDivider(
            Modifier.padding(vertical = 16.dp),
            color = colors.outlineVariant.copy(alpha = 0.45f),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.primary,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "帧流",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    "版本 1.0 · 全部在本机完成",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
