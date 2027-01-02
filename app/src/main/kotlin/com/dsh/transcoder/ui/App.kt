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
import androidx.compose.animation.scaleIn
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
import androidx.compose.material.icons.rounded.FolderOpen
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
import androidx.compose.runtime.CompositionLocalProvider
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
import com.dsh.transcoder.core.ConflictPolicy
import com.dsh.transcoder.core.OutputPrefs
import com.dsh.transcoder.core.DeviceThreadMode
import com.dsh.transcoder.core.BatchCenter
import com.dsh.transcoder.core.BatchItemStatus
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.TranscodeCenter
import com.dsh.transcoder.service.TranscodeService
import com.dsh.transcoder.ui.theme.TranscodeTheme
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurTransitions
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import kotlinx.coroutines.launch

private val AppPageBlurTransition = MochiBlurTransitions.Subtle.copy(
    blur = 6.dp,
    scale = 0.985f,
    exitScale = 0.985f,
)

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
    TranscodeTheme(darkTheme = darkTheme, mochiStyle = AppModel.uiStyle == UiStyle.MOCHI) {
        ProvideFlowClock {
        val useMochiTheme = AppModel.uiStyle == UiStyle.MOCHI
        val pageBackdrop = if (useMochiTheme) rememberMochiBackdrop(MaterialTheme.colorScheme.background) else null
        CompositionLocalProvider(LocalMochiBackdrop provides pageBackdrop) {
        val state by TranscodeCenter.state.collectAsState()
        val batchState by BatchCenter.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        val mochiToastState = rememberMochiToastState()
        val scope = rememberCoroutineScope()
        var pendingJob by remember { mutableStateOf<JobRequest?>(null) }
        var pendingBatch by remember { mutableStateOf<List<JobRequest>?>(null) }
        var showSettings by remember { mutableStateOf(false) }
        var outputTreeUri by remember { mutableStateOf(OutputPrefs.customTreeUri(context)) }
        var conflictPolicy by remember {
            mutableStateOf(
                runCatching { ConflictPolicy.valueOf(OutputPrefs.conflictPolicy(context)) }
                    .getOrDefault(ConflictPolicy.RENAME),
            )
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        // 设置面板只停留在玻璃档（半屏）；内容在面板内滚动，避免拉到全屏后被 MochiSheet 切成不透明底。
        val settingsSheetState = rememberMochiSheetState(
            detents = listOf(MochiSheetDetent.Medium),
            initial = MochiSheetDetent.Medium,
        )
        LaunchedEffect(Unit) { AppModel.initializeDevice(context) }
        LaunchedEffect(Unit) { AppModel.errorContext = context.applicationContext }
        LaunchedEffect(showSettings, useMochiTheme) {
            if (useMochiTheme) {
                if (showSettings) settingsSheetState.show() else settingsSheetState.hide()
            } else {
                settingsSheetState.hide()
            }
        }

        suspend fun showMessage(text: String) {
            if (AppModel.uiStyle == UiStyle.MOCHI) {
                mochiToastState.show(text)
            } else {
                snackbarHostState.showSnackbar(text)
            }
        }

        fun launchJob(request: JobRequest) {
            if (TranscodeCenter.state.value.phase == Phase.RUNNING) return
            val started = runCatching {
                TranscodeService.start(context, request)
            }.isSuccess
            if (started) {
                AppModel.screen = Screen.PROGRESS
            } else {
                scope.launch { showMessage("无法启动转码服务") }
            }
        }

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val error = AppModel.pickVideo(context, uri)
                    if (error != null) {
                        showMessage(error)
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
                        showMessage(error)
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
                        showMessage(error)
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
                        showMessage(error)
                    }
                }
            }
        }

        val outputFolderPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                OutputPrefs.setCustomTreeUri(context, uri.toString())
                outputTreeUri = uri.toString()
                scope.launch { showMessage("已设置自定义保存目录") }
            }
        }

        val batchPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    val existing = BatchCenter.state.value.items
                    val options = BatchCenter.state.value.options
                    AppModel.prepareBatch(context, uris, outputTreeUri, conflictPolicy, options)
                    if (existing.isNotEmpty() && !BatchCenter.state.value.finished) {
                        val mergedItems = existing + BatchCenter.state.value.items
                        val merged = mergedItems.mapNotNull { it.request }
                        BatchCenter.state.value = BatchCenter.state.value.copy(
                            items = mergedItems,
                            finished = false,
                        )
                        BatchCenter.pendingRequests = merged
                    }
                    AppModel.screen = Screen.BATCH
                }
            }
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { _ ->
            pendingJob?.let { launchJob(it) }
            pendingBatch?.let {
                TranscodeService.startBatch(context, it)
                AppModel.screen = Screen.PROGRESS
            }
            pendingJob = null
            pendingBatch = null
        }

        fun startWithPermission(request: JobRequest?) {
            if (request == null) {
                scope.launch { showMessage("当前设置无法生成任务") }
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
            if (BatchCenter.state.value.active) return@LaunchedEffect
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
                    showMessage(if (wasHls) "已取消转换" else "已取消转码")
                    TranscodeCenter.reset()
                }
                Phase.SUCCESS, Phase.FAILED -> {
                    if (AppModel.screen != Screen.PROGRESS) AppModel.screen = Screen.PROGRESS
                }
                else -> Unit
            }
        }

        // 批量任务结束（含取消）后，runBatch 会把 active 置回 false 并重置单任务状态为 IDLE。
        // 此时 LaunchedEffect(state.phase) 不会触发跳转，必须直接监听批次状态回到批量队列页。
        LaunchedEffect(batchState.active, batchState.finished) {
            if (!batchState.active && batchState.finished &&
                AppModel.screen == Screen.PROGRESS
            ) {
                AppModel.screen = Screen.BATCH
                val summary = "批量处理结束 · 成功 ${batchState.completedCount}" +
                    if (batchState.failedCount > 0) " · 失败 ${batchState.failedCount}" else ""
                showMessage(summary)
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
        BackHandler(enabled = AppModel.screen == Screen.BATCH) {
            if (!BatchCenter.state.value.running) AppModel.screen = Screen.HOME
        }
        BackHandler(enabled = AppModel.screen == Screen.PLAYER) {
            AppModel.screen = Screen.HLS_WORKBENCH
        }
        BackHandler(enabled = AppModel.screen == Screen.PROGRESS) {
            if (BatchCenter.state.value.active || BatchCenter.state.value.finished) {
                AppModel.screen = Screen.BATCH
                return@BackHandler
            }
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
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (pageBackdrop != null) {
                        Modifier.mochiBackdropSource(pageBackdrop)
                    } else {
                        Modifier
                    },
                ),
        ) {
            FlowingBackdrop(Modifier.matchParentSize())
            val renderScreen: @Composable (Screen) -> Unit = { screen ->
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
                        onOpenBatch = {
                            if (TranscodeCenter.state.value.phase != Phase.RUNNING &&
                                !AppModel.probing && !AppModel.probingMp4 &&
                                !BatchCenter.state.value.running
                            ) {
                                batchPicker.launch(arrayOf("video/*"))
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
                                onAudioBitrate = AppModel::setAudioBitrate,
                                onKeepAudio = AppModel::setKeepAudio,
                                lossless = AppModel.lossless,
                                losslessAvailable = AppModel.losslessAvailable(video),
                                onLossless = AppModel::setLosslessMode,
                                deviceProfile = AppModel.deviceProfile,
                                autoAdapt = AppModel.deviceSettings.autoAdapt,
                                threads = AppModel.effectiveThreads,
                                fullSpeed = AppModel.deviceSettings.threadMode == com.dsh.transcoder.core.DeviceThreadMode.FULL,
                                onFullSpeed = { enabled ->
                                    val next = AppModel.deviceSettings.copy(
                                        threadMode = if (enabled) {
                                            com.dsh.transcoder.core.DeviceThreadMode.FULL
                                        } else {
                                            com.dsh.transcoder.core.DeviceThreadMode.AUTO
                                        },
                                    )
                                    AppModel.updateDeviceSettings(context, next)
                                },
                                onDeviceRecommend = {
                                    if (!AppModel.applyDeviceRecommendation()) {
                                        scope.launch {
                                            showMessage("正在检测设备，请稍候再试")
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
                    Screen.BATCH -> BatchScreen(
                        customTreeUri = outputTreeUri,
                        conflictPolicy = conflictPolicy,
                        onPickMore = { batchPicker.launch(arrayOf("video/*")) },
                        onPickOutputFolder = { outputFolderPicker.launch(null) },
                        onClearOutputFolder = {
                            OutputPrefs.setCustomTreeUri(context, "")
                            outputTreeUri = ""
                        },
                        onConflictPolicy = { policy ->
                            OutputPrefs.setConflictPolicy(context, policy)
                            conflictPolicy = policy
                        },
                        onOptionsChange = { next ->
                            AppModel.rebuildBatchRequests(context, outputTreeUri, conflictPolicy, next)
                        },
                        onRemoveItem = { id ->
                            val cur = BatchCenter.state.value
                            BatchCenter.state.value = cur.copy(
                                items = cur.items.filterNot { it.id == id },
                                finished = false,
                            )
                        },
                        onStart = {
                            val snapshot = BatchCenter.state.value
                            val requests = snapshot.items.mapNotNull { it.request }
                            if (snapshot.finished) {
                                BatchCenter.state.value = snapshot.copy(
                                    finished = false,
                                    items = snapshot.items.map {
                                        it.copy(status = com.dsh.transcoder.core.BatchItemStatus.WAITING, error = null, outputName = null)
                                    },
                                )
                            }
                            if (requests.isNotEmpty()) {
                                if (Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    pendingBatch = requests
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    TranscodeService.startBatch(context, requests)
                                    AppModel.screen = Screen.PROGRESS
                                }
                            }
                        },
                        onCancel = { BatchCenter.cancelBatch() },
                        onBack = { AppModel.screen = Screen.HOME },
                    )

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
                        batchMode = true,
                        onBack = {
                            if (BatchCenter.state.value.active || BatchCenter.state.value.finished) {
                                AppModel.screen = Screen.BATCH
                                return@ProgressScreen
                            }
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
                        onCancel = {
                            if (BatchCenter.state.value.active) BatchCenter.cancelBatch()
                            else TranscodeCenter.cancel()
                        },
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
                                        showMessage("没有可以播放这个视频的应用")
                                    }
                                }
                                }
                            }
                        },
                        onAgain = {
                            TranscodeCenter.reset()
                            if (!BatchCenter.state.value.active) AppModel.clearSelection()
                            AppModel.screen = if (BatchCenter.state.value.finished) Screen.BATCH else Screen.HOME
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
            if (useMochiTheme) {
                MochiBlurCrossfade(
                    targetState = AppModel.screen,
                    modifier = Modifier.fillMaxSize(),
                    transition = AppPageBlurTransition,
                    contentAlignment = Alignment.Center,
                ) { screen ->
                    renderScreen(screen)
                }
            } else {
                AnimatedContent(
                    targetState = AppModel.screen,
                    transitionSpec = {
                        (fadeIn(tween(240)) + scaleIn(initialScale = 0.985f, animationSpec = tween(240))) togetherWith
                            (fadeOut(tween(180)) + scaleOut(targetScale = 0.985f, animationSpec = tween(180)))
                    },
                    label = "screens",
                ) { screen ->
                    renderScreen(screen)
                }
            }
            if (useMochiTheme) {
                MochiToastHost(state = mochiToastState)
            } else {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                )
            }
        }

        val settingsSheetBody: @Composable () -> Unit = {
            SettingsSheetContent(
                themeMode = AppModel.themeMode,
                onTheme = { mode ->
                    AppModel.themeMode = mode
                    prefs.edit().putString("theme_mode", mode.name).apply()
                },
                uiStyle = AppModel.uiStyle,
                onUiStyle = { style ->
                    AppModel.uiStyle = style
                    prefs.edit().putString("ui_style", style.name).apply()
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
                            showMessage("正在检测设备，请稍候再试")
                        }
                    }
                },
                customTreeUri = outputTreeUri,
                onPickOutputFolder = { outputFolderPicker.launch(null) },
                onClearOutputFolder = {
                    OutputPrefs.setCustomTreeUri(context, "")
                    outputTreeUri = ""
                },
                conflictPolicy = conflictPolicy,
                onConflictPolicy = { policy ->
                    OutputPrefs.setConflictPolicy(context, policy)
                    conflictPolicy = policy
                },
            )
        }
        if (showSettings && useMochiTheme) {
            MochiSheet(
                state = settingsSheetState,
                onDismiss = {
                    if (AppModel.uiStyle == UiStyle.MOCHI) showSettings = false
                },
            ) {
                MochiSheetHeader(title = "设置")
                MochiSheetContent {
                    settingsSheetBody()
                }
            }
        } else if (showSettings) {
            ModalBottomSheet(
                onDismissRequest = { showSettings = false },
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                dragHandle = { BottomSheetDefaults.DragHandle() },
            ) {
                settingsSheetBody()
            }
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
        AppOutlinedButton(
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
            AppSwitch(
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
            ChoiceChip(
                label = "全速",
                selected = settings.threadMode == DeviceThreadMode.FULL,
                onClick = { onSettings(settings.copy(threadMode = DeviceThreadMode.FULL)) },
            )
        }
        if (settings.threadMode == DeviceThreadMode.FULL) {
            Spacer(Modifier.size(6.dp))
            Text(
                "全速模式使用全部 ${settings.fullThreads(profile)} 个 CPU 核心，不考虑设备档位与温控；" +
                    "耗电和发热会明显增加，可能触发系统降频，仅建议插电或不介意发热时使用。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        }
        if (settings.threadMode == DeviceThreadMode.MANUAL) {
            Spacer(Modifier.size(2.dp))
            val currentThreads = settings.manualThreads.coerceIn(1, maxThreads)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(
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
                AppIconButton(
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
    uiStyle: UiStyle,
    onUiStyle: (UiStyle) -> Unit,
    deviceProfile: DeviceProfile?,
    deviceSettings: DeviceSettings,
    deviceRefreshing: Boolean,
    hasCurrentVideo: Boolean,
    canApplyDevice: Boolean,
    onDeviceSettings: (DeviceSettings) -> Unit,
    onRefreshDevice: () -> Unit,
    onApplyDevice: () -> Unit,
    customTreeUri: String,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    conflictPolicy: ConflictPolicy,
    onConflictPolicy: (ConflictPolicy) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        SettingsBody(
            themeMode = themeMode,
            onTheme = onTheme,
            uiStyle = uiStyle,
            onUiStyle = onUiStyle,
            deviceProfile = deviceProfile,
            deviceSettings = deviceSettings,
            deviceRefreshing = deviceRefreshing,
            hasCurrentVideo = hasCurrentVideo,
            canApplyDevice = canApplyDevice,
            onDeviceSettings = onDeviceSettings,
            onRefreshDevice = onRefreshDevice,
            onApplyDevice = onApplyDevice,
            customTreeUri = customTreeUri,
            onPickOutputFolder = onPickOutputFolder,
            onClearOutputFolder = onClearOutputFolder,
            conflictPolicy = conflictPolicy,
            onConflictPolicy = onConflictPolicy,
        )
    } else {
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
            SettingsBody(
                themeMode = themeMode,
                onTheme = onTheme,
                uiStyle = uiStyle,
                onUiStyle = onUiStyle,
                deviceProfile = deviceProfile,
                deviceSettings = deviceSettings,
                deviceRefreshing = deviceRefreshing,
                hasCurrentVideo = hasCurrentVideo,
                canApplyDevice = canApplyDevice,
                onDeviceSettings = onDeviceSettings,
                onRefreshDevice = onRefreshDevice,
                onApplyDevice = onApplyDevice,
                customTreeUri = customTreeUri,
                onPickOutputFolder = onPickOutputFolder,
                onClearOutputFolder = onClearOutputFolder,
                conflictPolicy = conflictPolicy,
                onConflictPolicy = onConflictPolicy,
            )
        }
    }
}

@Composable
private fun SettingsBody(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    uiStyle: UiStyle,
    onUiStyle: (UiStyle) -> Unit,
    deviceProfile: DeviceProfile?,
    deviceSettings: DeviceSettings,
    deviceRefreshing: Boolean,
    hasCurrentVideo: Boolean,
    canApplyDevice: Boolean,
    onDeviceSettings: (DeviceSettings) -> Unit,
    onRefreshDevice: () -> Unit,
    onApplyDevice: () -> Unit,
    customTreeUri: String,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    conflictPolicy: ConflictPolicy,
    onConflictPolicy: (ConflictPolicy) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        val mochi = LocalUiStyle.current == UiStyle.MOCHI
        if (mochi) {
            MochiAppearanceSettings(
                themeMode = themeMode,
                onTheme = onTheme,
                uiStyle = uiStyle,
                onUiStyle = onUiStyle,
            )
        } else {
            ClassicAppearanceSettings(
                themeMode = themeMode,
                onTheme = onTheme,
                uiStyle = uiStyle,
                onUiStyle = onUiStyle,
            )
        }
        if (mochi) {
            Spacer(Modifier.size(18.dp))
            MochiDeviceSettingsSection(
                profile = deviceProfile,
                settings = deviceSettings,
                refreshing = deviceRefreshing,
                hasCurrentVideo = hasCurrentVideo,
                canApply = canApplyDevice,
                onSettings = onDeviceSettings,
                onRefresh = onRefreshDevice,
                onApply = onApplyDevice,
            )
            Spacer(Modifier.size(24.dp))
        } else {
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
        }
        OutputSettingsSection(
            mochi = mochi,
            customTreeUri = customTreeUri,
            onPickOutputFolder = onPickOutputFolder,
            onClearOutputFolder = onClearOutputFolder,
            conflictPolicy = conflictPolicy,
            onConflictPolicy = onConflictPolicy,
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
                    "版本 1.6 · 全部在本机完成",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MochiDeviceSettingsSection(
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
    val currentThreads = settings.manualThreads.coerceIn(1, maxThreads)
    val cap = profile?.resolutionCapShortSide ?: 0
    val resolutionNote = when (settings.resolutionPolicy) {
        DeviceResolutionPolicy.AUTO -> when {
            !settings.autoAdapt -> "自动：关闭自动适配时不限制分辨率"
            cap > 0 -> "自动：跟随设备档位，上限 ${cap}p"
            else -> "自动：当前设备不限制分辨率"
        }
        DeviceResolutionPolicy.ORIGINAL -> "原画：不设置分辨率上限"
        else -> "固定上限：新视频最高 ${settings.resolutionPolicy.label}"
    }
    Column(Modifier.fillMaxWidth()) {
        MochiListSection(
            header = "设备与性能",
            footer = profile?.let { "${it.codecAdvice}\n${it.hardwareAdvice}" }
                ?: "自动检测手机 CPU、内存和编码器能力，给当前设备更稳的转码参数。",
        ) {
            MochiListRow(
                title = "设备能力",
                subtitle = profile?.summary ?: "正在检测设备…",
                loading = refreshing,
            )
            MochiListRow(
                title = "重新检测设备",
                subtitle = if (refreshing) "正在读取设备信息" else "重新读取 CPU、内存和编码器能力",
                chevron = true,
                enabled = !refreshing,
                loading = refreshing,
                onClick = if (refreshing) null else onRefresh,
            )
            MochiListRow(
                title = "自动适配设备",
                subtitle = "新视频默认采用推荐编码、硬件策略和码率",
                trailing = {
                    AppSwitch(
                        checked = settings.autoAdapt,
                        onCheckedChange = { onSettings(settings.copy(autoAdapt = it)) },
                    )
                },
            )
        }
        if (hasCurrentVideo) {
            Spacer(Modifier.size(10.dp))
            GradientButton(
                onClick = onApply,
                enabled = canApply,
                modifier = Modifier.fillMaxWidth(),
                height = 48.dp,
            ) {
                Text("应用推荐到当前视频", style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.size(18.dp))
        MochiListSection(header = "编码线程") {
            MochiListRow(
                title = "编码线程数",
                subtitle = "用于 FFmpeg 软件编码；硬件编码由系统调度。",
                    value = when (settings.threadMode) {
                        DeviceThreadMode.AUTO -> "自动（${profile?.recommendedThreads ?: "—"}）"
                        DeviceThreadMode.MANUAL -> "$currentThreads 线程"
                        DeviceThreadMode.FULL -> "全速（${settings.fullThreads(profile)} 线程）"
                    },
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                ) {
                    MochiSegmentedControl(
                        selectedIndex = settings.threadMode.ordinal,
                        onSelect = {
                            onSettings(
                                settings.copy(
                                    threadMode = DeviceThreadMode.entries[it.coerceIn(0, 2)],
                                ),
                            )
                        },
                        items = persistentListOf("自动", "手动", "全速"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (settings.threadMode == DeviceThreadMode.FULL) {
                    MochiListRow(
                        title = "全速转码",
                        subtitle = "使用全部 ${settings.fullThreads(profile)} 个 CPU 核心，不考虑设备档位与温控；" +
                            "耗电和发热会明显增加，可能触发系统降频，仅建议插电或不介意发热时使用。",
                    )
                }
            if (settings.threadMode == DeviceThreadMode.MANUAL) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconButton(
                        onClick = {
                            onSettings(
                                settings.copy(
                                    manualThreads = (currentThreads - 1).coerceAtLeast(1),
                                ),
                            )
                        },
                        enabled = currentThreads > 1,
                        glass = false,
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "减少线程")
                    }
                    Text(
                        "$currentThreads 线程",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    AppIconButton(
                        onClick = {
                            onSettings(
                                settings.copy(
                                    manualThreads = (currentThreads + 1).coerceAtMost(maxThreads),
                                ),
                            )
                        },
                        enabled = currentThreads < maxThreads,
                        glass = false,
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
        }
        Spacer(Modifier.size(18.dp))
        MochiListSection(header = "分辨率上限", footer = resolutionNote) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DeviceResolutionPolicy.entries.forEach { policy ->
                        ChoiceChip(
                            label = policy.label,
                            selected = settings.resolutionPolicy == policy,
                            onClick = {
                                onSettings(settings.copy(resolutionPolicy = policy))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassicAppearanceSettings(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    uiStyle: UiStyle,
    onUiStyle: (UiStyle) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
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
            AppRadioButton(
                selected = themeMode == mode,
                onClick = { onTheme(mode) },
            )
        }
    }
    Spacer(Modifier.size(18.dp))
    Text("组件主题", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
    Spacer(Modifier.size(4.dp))
    Text(
        "Mochi 使用连续圆角、弹性反馈与 AGSL 液态玻璃，主题色保持不变。",
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    Spacer(Modifier.size(10.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChoiceChip(
            label = "经典",
            selected = uiStyle == UiStyle.CLASSIC,
            onClick = { onUiStyle(UiStyle.CLASSIC) },
            modifier = Modifier.weight(1f),
        )
        ChoiceChip(
            label = "Mochi",
            selected = uiStyle == UiStyle.MOCHI,
            onClick = { onUiStyle(UiStyle.MOCHI) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MochiAppearanceSettings(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    uiStyle: UiStyle,
    onUiStyle: (UiStyle) -> Unit,
) {
    val themeLabel = when (themeMode) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
    }
    val styleLabel = if (uiStyle == UiStyle.MOCHI) "Mochi" else "经典"
    Column(Modifier.fillMaxWidth()) {
        MochiListSection(header = "外观") {
            MochiListRow(
                title = "深色模式",
                subtitle = "跟随系统，或固定为浅色 / 深色",
                value = themeLabel,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            ) {
                MochiSegmentedControl(
                    selectedIndex = themeMode.ordinal,
                    onSelect = { onTheme(ThemeMode.entries[it]) },
                    items = persistentListOf("跟随系统", "浅色", "深色"),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.size(18.dp))
        MochiListSection(header = "组件主题") {
            MochiListRow(
                title = "组件外观",
                subtitle = "Mochi 使用连续圆角、弹性反馈与 AGSL 液态玻璃，主题色保持不变",
                value = styleLabel,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            ) {
                MochiSegmentedControl(
                    selectedIndex = if (uiStyle == UiStyle.MOCHI) 1 else 0,
                    onSelect = {
                        onUiStyle(
                            if (it == 1) UiStyle.MOCHI else UiStyle.CLASSIC,
                        )
                    },
                    items = persistentListOf("经典", "Mochi"),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun OutputSettingsSection(
    mochi: Boolean,
    customTreeUri: String,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    conflictPolicy: ConflictPolicy,
    onConflictPolicy: (ConflictPolicy) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasCustom = customTreeUri.isNotBlank()
    if (mochi) {
        MochiListSection(
            header = "保存与时间戳",
            footer = "输出文件会保留源文件的修改时间；自定义目录需授权访问权限。",
        ) {
            MochiListRow(
                title = "自定义保存路径",
                subtitle = if (hasCustom) "已选择自定义文件夹" else "默认：相册 / Movies / 帧流",
                value = if (hasCustom) "已设置" else "默认",
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppOutlinedButton(
                    onClick = onPickOutputFolder,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(50),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选择目录", style = MaterialTheme.typography.labelLarge)
                }
                if (hasCustom) {
                    AppOutlinedButton(
                        onClick = onClearOutputFolder,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text("恢复默认", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            MochiListRow(
                title = "同名文件处理",
                subtitle = "覆盖前请确认目标目录，原文件将被替换",
                value = conflictPolicy.label,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ConflictPolicy.entries.forEach { policy ->
                        ChoiceChip(
                            label = policy.label,
                            selected = conflictPolicy == policy,
                            onClick = { onConflictPolicy(policy) },
                        )
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("保存与时间戳", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                "输出文件会保留源文件的修改时间；自定义目录需授权访问权限。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.size(12.dp))
            Text(
                if (hasCustom) "自定义保存路径（已设置）" else "自定义保存路径（默认：相册 / Movies / 帧流）",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppOutlinedButton(
                    onClick = onPickOutputFolder,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(50),
                ) {
                    Text("选择目录")
                }
                if (hasCustom) {
                    AppOutlinedButton(
                        onClick = onClearOutputFolder,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(50),
                    ) {
                        Text("恢复默认")
                    }
                }
            }
            Spacer(Modifier.size(14.dp))
            Text("同名文件处理", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Spacer(Modifier.size(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConflictPolicy.entries.forEach { policy ->
                    ChoiceChip(
                        label = policy.label,
                        selected = conflictPolicy == policy,
                        onClick = { onConflictPolicy(policy) },
                    )
                }
            }
        }
    }
}
