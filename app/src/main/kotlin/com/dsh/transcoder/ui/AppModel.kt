package com.dsh.transcoder.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.dsh.transcoder.core.BatchCenter
import com.dsh.transcoder.core.BatchItem
import com.dsh.transcoder.core.BatchItemStatus
import com.dsh.transcoder.core.BatchOptions
import com.dsh.transcoder.core.BatchState
import com.dsh.transcoder.core.ConflictPolicy
import com.dsh.transcoder.core.EncoderSupport
import com.dsh.transcoder.core.ContainerFormat
import com.dsh.transcoder.core.DeviceDetector
import com.dsh.transcoder.core.DevicePrefsStore
import com.dsh.transcoder.core.DeviceProfile
import com.dsh.transcoder.core.DeviceSettings
import com.dsh.transcoder.core.HlsFolder
import com.dsh.transcoder.core.JobRequest
import com.dsh.transcoder.core.JobKind
import com.dsh.transcoder.core.OutputPrefs
import com.dsh.transcoder.core.Preset
import com.dsh.transcoder.core.ResolutionOption
import com.dsh.transcoder.core.TargetCodec
import com.dsh.transcoder.core.TranscodeCenter
import com.dsh.transcoder.core.VideoInfo
import com.dsh.transcoder.core.VideoProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

enum class Screen { HOME, CONFIGURE, PROGRESS, HLS_WORKBENCH, HLS_EXPORT, HISTORY, PLAYER, BATCH }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** 组件主题：经典 Material 3 或 Mochi 组件库；颜色角色始终复用现有配色。 */
enum class UiStyle { CLASSIC, MOCHI }

enum class Engine { HARDWARE, SOFTWARE }

data class SettingsState(
    val codec: TargetCodec,
    val container: ContainerFormat,
    val engine: Engine,
    val resolution: ResolutionOption,
    val bitrateBps: Int,
    /** 音频目标码率（bps）；0 沿用软件编码默认 128 kbps */
    val audioBitrateBps: Int = 0,
    val autoBitrate: Boolean,
    val factor: Float,
    val preset: Preset?,
    val keepAudio: Boolean,
    val encoders: EncoderSupport,
)

object AppModel {
    /** 由界面注入 Context，用于 buildRequest 读取保存偏好与源时间戳 */
    var errorContext: Context? = null
    var screen by mutableStateOf(Screen.HOME)
    var video by mutableStateOf<VideoInfo?>(null)
    var settings by mutableStateOf<SettingsState?>(null)
    var thumbnail by mutableStateOf<ImageBitmap?>(null)
    var probing by mutableStateOf(false)
    var probingMp4 by mutableStateOf(false)
    var deviceProfile by mutableStateOf<DeviceProfile?>(null)
    var deviceSettings by mutableStateOf(DeviceSettings())
    var deviceRefreshing by mutableStateOf(false)
    /** 当前源视频是否为“仅换封装、不重新编码”模式 */
    var lossless by mutableStateOf(false)
    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    var uiStyle by mutableStateOf(UiStyle.MOCHI)
    /** MP4 → m3u8 的源文件（等待用户确认设置后再转换） */
    var hlsSource by mutableStateOf<VideoInfo?>(null)
    var hlsSourceThumbnail by mutableStateOf<ImageBitmap?>(null)
    var hlsSegmentSeconds by mutableStateOf(4)
    var hlsForceTranscode by mutableStateOf(false)
    private var hlsCacheDir: File? = null

    suspend fun pickVideo(context: Context, uri: Uri): String? {
        probing = true
        return try {
            ensureDeviceProfile(context)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val info = VideoProbe.probe(context, uri)
                    val encoders = VideoProbe.queryEncoders()
                    val thumb = VideoProbe.loadThumbnail(context, uri)
                    Triple(info, encoders, thumb)
                }
            }
            val value = result.getOrElse { t ->
                return t.message ?: "读取视频失败，请换一个文件试试"
            }
            val (info, encoders, thumb) = value
            cleanupHlsCache()
            TranscodeCenter.codecDiagnostics = encoders.describe()
            video = info
            thumbnail = thumb
            settings = defaultSettings(info, encoders)
            lossless = false
            screen = Screen.CONFIGURE
            null
        } finally {
            probing = false
        }
    }

    /** 选择普通视频后直接进入“无损换封装”设置。 */
    suspend fun pickLosslessVideo(context: Context, uri: Uri): String? {
        probing = true
        return try {
            ensureDeviceProfile(context)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val info = VideoProbe.probe(context, uri)
                    val encoders = VideoProbe.queryEncoders()
                    val thumb = VideoProbe.loadThumbnail(context, uri)
                    Triple(info, encoders, thumb)
                }
            }
            val value = result.getOrElse { t ->
                return t.message ?: "读取视频失败，请换一个文件试试"
            }
            val (info, encoders, thumb) = value
            if (!losslessAvailable(info)) {
                return "这个视频的编码组合暂不支持无损换封装，可以用普通转码重新编码"
            }
            val target = preferredLosslessContainer(info) ?: return "这个视频的编码组合暂不支持无损换封装"
            val base = defaultSettings(info, encoders)
            val codec = targetCodecForSource(info) ?: base.codec
            cleanupHlsCache()
            TranscodeCenter.codecDiagnostics = encoders.describe()
            video = info
            thumbnail = thumb
            settings = base.copy(
                container = target,
                codec = codec,
                engine = Engine.SOFTWARE,
                resolution = ResolutionOption.ORIGINAL,
                keepAudio = info.hasAudio,
                autoBitrate = true,
                preset = null,
                factor = 1f,
            )
            lossless = true
            screen = Screen.CONFIGURE
            null
        } finally {
            probing = false
        }
    }

    /** 只探测选中的 MP4，不立即转换；进入 MP4 → m3u8 设置页。 */
    suspend fun pickMp4ForHls(context: Context, uri: Uri): String? {
        if (probingMp4) return "正在读取 MP4，请稍候"
        probingMp4 = true
        return try {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val info = VideoProbe.probe(context, uri)
                    val thumb = VideoProbe.loadThumbnail(context, uri)
                    info to thumb
                }
            }
            val value = result.getOrElse { t ->
                return t.message ?: "读取 MP4 失败，请换一个文件试试"
            }
            hlsSource = value.first
            hlsSourceThumbnail = value.second
            hlsSegmentSeconds = 4
            hlsForceTranscode = false
            screen = Screen.HLS_EXPORT
            null
        } finally {
            probingMp4 = false
        }
    }

    fun clearHlsSource() {
        hlsSource = null
        hlsSourceThumbnail = null
    }

    /** 当前 MP4 是否可以直接逐流复制成 HLS（无旋转、H.264/H.265 + AAC）。 */
    fun isHlsCopyCompatible(info: VideoInfo): Boolean =
        info.rotation % 360 == 0 &&
            info.videoMime.lowercase() in setOf("video/avc", "video/hevc") &&
            (info.audioMime == null || info.audioMime.lowercase() == "audio/mp4a-latm")

    /** 设置页点“开始转换”时组装 MP4 → m3u8 任务。 */
    fun buildHlsExportRequest(): JobRequest? {
        val info = hlsSource ?: return null
        val base = info.name.substringBeforeLast('.').ifBlank { info.name }
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trim()
            .take(40)
            .ifBlank { "video" }
        val copies = !hlsForceTranscode && isHlsCopyCompatible(info)
        return JobRequest(
            inputUri = info.uri,
            inputName = info.name,
            inputSizeBytes = info.sizeBytes,
            durationMs = info.durationMs,
            sourceMime = info.videoMime,
            sourceLabel = info.videoLabel,
            rotation = info.rotation,
            fps = info.fps,
            targetMime = "video/avc",
            targetLabel = if (copies) "无损优先" else "H.264/AAC",
            containerFormat = "hls",
            containerLabel = "m3u8",
            outputMime = "application/vnd.apple.mpegurl",
            saveLocationLabel = "下载 / Download / 帧流",
            targetWidth = info.displayWidth,
            targetHeight = info.displayHeight,
            bitrate = 0,
            keepAudio = info.hasAudio,
            outputName = "${base}_hls",
            softwareEngine = true,
            kind = JobKind.HLS_EXPORT,
            hlsSegmentSeconds = hlsSegmentSeconds.coerceIn(1, 60),
            hlsForceTranscode = hlsForceTranscode,
            threads = effectiveThreads,
        )
    }

    fun clearSelection() {
        cleanupHlsCache()
        video = null
        settings = null
        thumbnail = null
        lossless = false
    }

    /** 应用启动时读取设备性能偏好并检测本机。 */
    suspend fun initializeDevice(context: Context) {
        deviceSettings = DevicePrefsStore.load(context)
        if (deviceProfile == null) {
            deviceProfile = withContext(Dispatchers.IO) { DeviceDetector.detect(context) }
        }
    }

    /** 设置页“重新检测设备”。 */
    suspend fun refreshDeviceProfile(context: Context) {
        if (deviceRefreshing) return
        deviceRefreshing = true
        try {
            deviceProfile = withContext(Dispatchers.IO) { DeviceDetector.detect(context) }
        } finally {
            deviceRefreshing = false
        }
    }

    fun updateDeviceSettings(context: Context, settings: DeviceSettings) {
        val maxThreads = settings.maxThreads(deviceProfile)
        val normalized = settings.copy(
            manualThreads = settings.manualThreads.coerceIn(1, maxThreads),
        )
        deviceSettings = normalized
        DevicePrefsStore.save(context, normalized)
    }

    private suspend fun ensureDeviceProfile(context: Context) {
        if (deviceProfile == null) {
            deviceProfile = withContext(Dispatchers.IO) { DeviceDetector.detect(context) }
        }
    }

    val effectiveThreads: Int
        get() = deviceSettings.effectiveThreads(deviceProfile)

    /** 批量选择：逐个解析源信息、保留时间戳、按当前设备策略生成 JobRequest。 */
    /** 按当前批量选项，为一条已探测的视频生成 JobRequest。 */
    fun buildBatchRequest(
        info: VideoInfo,
        modifiedMs: Long,
        outputTreeUri: String,
        conflictPolicy: ConflictPolicy,
        options: BatchOptions,
        encoders: EncoderSupport,
    ): JobRequest? {
        val default = defaultSettings(info, encoders)
        val profile = deviceProfile
        var settings = if (deviceSettings.autoAdapt && profile != null) {
            deviceTunedSettings(info, default, profile, default.container, default.resolution)
        } else default
        // 统一编码与封装
        settings = settings.copy(
            codec = options.codec,
            container = options.container,
            engine = if (options.preferHardware) Engine.HARDWARE else Engine.SOFTWARE,
            autoBitrate = options.autoBitrate,
            bitrateBps = if (options.autoBitrate) 0 else options.bitrateBps,
        )
        // 硬件不支持时逐条自动降级到软件
        if (settings.engine == Engine.HARDWARE && !hardwareAvailable(info, settings)) {
            settings = settings.copy(engine = Engine.SOFTWARE)
        }
        if (settings.autoBitrate) {
            settings = settings.copy(
                bitrateBps = recommend(
                    info, encoders, settings.codec, settings.resolution, 1f,
                    settings.engine, settings.container,
                ),
            )
        } else {
            settings = settings.copy(
                bitrateBps = settings.bitrateBps.coerceIn(bitrateBounds(info, settings)),
            )
        }
        val (w, h) = targetDims(info, settings)
        val container = settings.container
        val software = settings.engine == Engine.SOFTWARE
        val choice = if (software) null else hardwareChoiceFor(
            info, encoders, settings.codec, settings.resolution, container,
        )
        if (!software && choice == null) return null
        val bitrate = settings.bitrateBps.coerceIn(bitrateBounds(info, settings))
        val outName = VideoProbe.suggestedOutputName(
            info, settings.codec, settings.resolution.shortSide, container.extension,
        )
        val softwareThreads = if (options.fullSpeed) {
            val cores = profile?.cpuCores ?: Runtime.getRuntime().availableProcessors()
            cores.coerceAtLeast(1)
        } else effectiveThreads
        return JobRequest(
            inputUri = info.uri,
            inputName = info.name,
            inputSizeBytes = info.sizeBytes,
            durationMs = info.durationMs,
            sourceMime = info.videoMime,
            sourceLabel = info.videoLabel,
            rotation = info.rotation,
            fps = info.fps,
            targetMime = settings.codec.mime,
            targetLabel = settings.codec.shortLabel,
            containerFormat = container.ffmpegName,
            containerLabel = container.label,
            outputMime = container.mimeType,
            saveLocationLabel = if (outputTreeUri.isNotBlank()) "自定义目录" else container.saveLocationLabel,
            targetWidth = w,
            targetHeight = h,
            bitrate = bitrate,
            outputName = outName,
            encoderName = choice?.name ?: "",
            encoderFps = choice?.fpsHint ?: info.fps.roundToInt().coerceIn(1, 120),
            softwareEngine = software,
            threads = if (software) softwareThreads else 0,
            audioBitrateBps = if (software) options.audioBitrateBps else 0,
            keepAudio = if (options.keepAudio) settings.keepAudio else false,
            sourceModifiedMs = modifiedMs,
            outputTreeUri = outputTreeUri,
            conflictPolicy = conflictPolicy.name,
        )
    }

    /** 批量选择：逐个解析源信息、保留时间戳、按批量参数生成 JobRequest。 */
    suspend fun prepareBatch(
        context: Context,
        uris: List<Uri>,
        outputTreeUri: String,
        conflictPolicy: ConflictPolicy,
        options: BatchOptions,
    ) {
        initializeDevice(context)
        val encoders = VideoProbe.queryEncoders()
        val items = mutableListOf<BatchItem>()
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val info = runCatching { VideoProbe.probe(context, uri) }.getOrNull() ?: continue
            val modifiedMs = querySourceModifiedMs(context, uri)
            val request = buildBatchRequest(info, modifiedMs, outputTreeUri, conflictPolicy, options, encoders)
                ?: continue
            items.add(
                BatchItem(
                    id = "${System.nanoTime()}-${items.size}",
                    uri = uri,
                    name = info.name,
                    sizeBytes = info.sizeBytes,
                    modifiedMs = modifiedMs,
                    info = info,
                    status = BatchItemStatus.WAITING,
                    request = request,
                ),
            )
        }
        BatchCenter.state.value = BatchState(
            running = false,
            items = items,
            currentIndex = -1,
            progress = 0f,
            finished = false,
            options = options,
        )
    }

    /** 批量参数变化时，基于已探测的源信息重新生成所有待处理任务。 */
    fun rebuildBatchRequests(
        context: Context,
        outputTreeUri: String,
        conflictPolicy: ConflictPolicy,
        options: BatchOptions,
    ) {
        val encoders = VideoProbe.queryEncoders()
        val items = BatchCenter.state.value.items.mapNotNull { item ->
            val info = item.info ?: return@mapNotNull null
            val request = buildBatchRequest(
                info, item.modifiedMs, outputTreeUri, conflictPolicy, options, encoders,
            ) ?: return@mapNotNull null
            item.copy(request = request)
        }
        BatchCenter.state.value = BatchCenter.state.value.copy(
            items = items,
            options = options,
            finished = false,
        )
    }

    private fun cleanupHlsCache() {
        hlsCacheDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        hlsCacheDir = null
    }

    /**
     * 选择 m3u8 文件夹：扫描分片、拼接成一个本地输入文件，再用 FFmpeg 探测封面和基本信息。
     * m3u8 流程固定输出 MP4，并使用软件转码。
     */
    suspend fun pickHlsFolder(context: Context, treeUri: Uri): String? {
        probing = true
        ensureDeviceProfile(context)
        val tokenDir = File(context.cacheDir, "hls_${System.currentTimeMillis()}")
        return try {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val folder = HlsFolder.buildLocalInput(context, treeUri, tokenDir)
                    val probe = VideoProbe.probeLocal(folder.build.file.absolutePath)
                    val durationUs = if (probe.durationUs > 0L) {
                        probe.durationUs
                    } else {
                        folder.build.durationUs
                    }
                    val nearUs = (durationUs / 10L).coerceIn(0L, 3_000_000L)
                    val cover = VideoProbe.extractLocalCover(
                        folder.build.file.absolutePath,
                        nearUs,
                    )
                    val encoders = VideoProbe.queryEncoders()
                    val info = VideoInfo(
                        uri = treeUri,
                        name = folder.displayName,
                        sizeBytes = folder.build.totalBytes,
                        durationMs = (durationUs / 1000L).coerceAtLeast(1L),
                        width = probe.width,
                        height = probe.height,
                        rotation = probe.rotation,
                        videoMime = VideoProbe.videoMimeForCodec(probe.videoCodec),
                        videoLabel = VideoProbe.videoLabelForCodec(probe.videoCodec),
                        audioMime = probe.audioCodec?.let { VideoProbe.audioMimeForCodec(it) },
                        audioLabel = probe.audioCodec?.let { VideoProbe.audioLabelForCodec(it) },
                        fps = probe.fps,
                        bitrate = probe.bitrate.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                        isHls = true,
                        localInputPath = folder.build.file.absolutePath,
                    )
                    Triple(info, encoders, cover) to folder
                }
            }
            val value = result.getOrElse { t ->
                runCatching { tokenDir.deleteRecursively() }
                return t.message ?: "读取 m3u8 文件夹失败"
            }
            val (payload, folder) = value
            val (info, encoders, cover) = payload
            val previous = hlsCacheDir
            if (previous != null && previous.absolutePath != tokenDir.absolutePath) {
                runCatching { previous.deleteRecursively() }
            }
            hlsCacheDir = tokenDir
            val hlsNote = buildString {
                append("m3u8 源：").append(folder.build.topPlaylistName)
                append(" · 分片 ").append(folder.build.segmentCount).append(" 个")
                if (folder.build.mediaPlaylistName != folder.build.topPlaylistName) {
                    append(" · 媒体列表 ").append(folder.build.mediaPlaylistName)
                }
                append(" · 加密=").append(if (folder.build.encrypted) "是(AES-128 已解密)" else "否")
                append(" · fMP4=").append(folder.build.usedFmp4)
                append('\n')
            }
            TranscodeCenter.codecDiagnostics = hlsNote + encoders.describe()
            video = info
            thumbnail = cover
            val base = defaultSettings(info, encoders)
            val hlsLossless = isLosslessContainerCompatible(info, ContainerFormat.MP4)
            val sourceCodec = targetCodecForSource(info)
            lossless = hlsLossless
            settings = if (hlsLossless && sourceCodec != null) {
                base.copy(
                    container = ContainerFormat.MP4,
                    codec = sourceCodec,
                    engine = Engine.SOFTWARE,
                    resolution = ResolutionOption.ORIGINAL,
                    keepAudio = info.hasAudio,
                    autoBitrate = true,
                    preset = null,
                    factor = 1f,
                )
            } else {
                base
            }
            screen = Screen.HLS_WORKBENCH
            null
        } finally {
            probing = false
        }
    }

    fun targetCodecForSource(info: VideoInfo): TargetCodec? = when (info.videoMime.lowercase()) {
        "video/avc" -> TargetCodec.H264
        "video/hevc" -> TargetCodec.HEVC
        "video/av01" -> TargetCodec.AV1
        "video/x-vnd.on2.vp9" -> TargetCodec.VP9
        "video/x-vnd.on2.vp8" -> TargetCodec.VP8
        else -> null
    }

    private fun audioKeyForSource(info: VideoInfo): String? = when (info.audioMime?.lowercase()) {
        null -> null
        "audio/mp4a-latm" -> "aac"
        "audio/opus" -> "opus"
        "audio/mpeg" -> "mp3"
        "audio/vorbis" -> "vorbis"
        "audio/flac" -> "flac"
        "audio/ac3" -> "ac3"
        "audio/eac3" -> "eac3"
        "audio/raw" -> "pcm"
        else -> "other"
    }

    /**
     * 目标容器能否直接容纳源视频/音频编码而不重新编码。
     * MP4 只允许最常见且兼容性好的组合；MKV 最宽松；WebM 只支持开放编码。
     */
    fun isLosslessContainerCompatible(info: VideoInfo, container: ContainerFormat): Boolean {
        val video = targetCodecForSource(info) ?: return false
        val videoOk = when (container) {
            ContainerFormat.MP4 -> video == TargetCodec.H264 ||
                video == TargetCodec.HEVC ||
                video == TargetCodec.AV1
            ContainerFormat.MKV -> true
            ContainerFormat.WEBM -> video == TargetCodec.AV1 ||
                video == TargetCodec.VP9 ||
                video == TargetCodec.VP8
        }
        if (!videoOk) return false
        val audio = audioKeyForSource(info) ?: return true
        return when (container) {
            ContainerFormat.MP4 -> audio in setOf("aac", "mp3", "opus", "flac", "ac3", "eac3")
            ContainerFormat.MKV -> true
            ContainerFormat.WEBM -> audio in setOf("opus", "vorbis")
        }
    }

    /** 当前视频是否有任何兼容的无损换封装目标。HLS 只支持直接转 MP4。 */
    fun losslessAvailable(info: VideoInfo): Boolean =
        if (info.isHls) {
            isLosslessContainerCompatible(info, ContainerFormat.MP4)
        } else {
            ContainerFormat.entries.any { isLosslessContainerCompatible(info, it) }
        }

    /** 无损模式默认选择一个不同的容器；如果不存在则返回当前兼容容器。 */
    private fun preferredLosslessContainer(
        info: VideoInfo,
        current: ContainerFormat? = null,
    ): ContainerFormat? {
        val compatible = ContainerFormat.entries.filter { isLosslessContainerCompatible(info, it) }
        if (compatible.isEmpty()) return null
        if (current != null && current in compatible) return current
        val ext = info.name.substringAfterLast('.', "").lowercase()
        val order = when (ext) {
            "mp4" -> listOf(ContainerFormat.MKV, ContainerFormat.WEBM, ContainerFormat.MP4)
            "mkv" -> listOf(ContainerFormat.MP4, ContainerFormat.WEBM, ContainerFormat.MKV)
            "webm" -> listOf(ContainerFormat.MKV, ContainerFormat.MP4, ContainerFormat.WEBM)
            else -> listOf(ContainerFormat.MKV, ContainerFormat.MP4, ContainerFormat.WEBM)
        }
        return order.firstOrNull { it in compatible } ?: compatible.first()
    }

    /** 在设置页切换“重新编码 / 无损换封装”。 */
    fun setLosslessMode(enabled: Boolean) {
        val info = video ?: return
        val s = settings ?: return
        if (enabled) {
            if (!losslessAvailable(info)) return
            var container = if (info.isHls) {
                ContainerFormat.MP4
            } else if (isLosslessContainerCompatible(info, s.container)) {
                s.container
            } else {
                preferredLosslessContainer(info, s.container) ?: return
            }
            if (!info.isHls) {
                val sourceExt = info.name.substringAfterLast('.', "").lowercase()
                val sourceContainer = when (sourceExt) {
                    "mp4" -> ContainerFormat.MP4
                    "mkv" -> ContainerFormat.MKV
                    "webm" -> ContainerFormat.WEBM
                    else -> null
                }
                if (sourceContainer != null && container == sourceContainer) {
                    preferredLosslessContainer(info)?.let { container = it }
                }
            }
            val codec = targetCodecForSource(info) ?: s.codec
            settings = s.copy(
                container = container,
                codec = codec,
                engine = Engine.SOFTWARE,
                resolution = ResolutionOption.ORIGINAL,
                keepAudio = info.hasAudio,
                autoBitrate = true,
                preset = null,
                factor = 1f,
            )
            lossless = true
        } else {
            lossless = false
            val container = if (info.isHls) ContainerFormat.MP4 else s.container
            val codec = if (container.supports(s.codec)) {
                s.codec
            } else {
                when (container) {
                    ContainerFormat.MP4, ContainerFormat.MKV -> TargetCodec.H264
                    ContainerFormat.WEBM -> TargetCodec.VP9
                }
            }
            val desiredResolution = deviceSettings.resolutionOption(
                info = info,
                profile = deviceProfile,
                useDeviceCap = deviceSettings.autoAdapt,
            )
            val resolution = if (isResolutionAllowed(info, desiredResolution)) {
                desiredResolution
            } else {
                ResolutionOption.ORIGINAL
            }
            val engine = if (!info.isHls &&
                hardwareChoiceFor(info, s.encoders, codec, resolution, container) != null
            ) {
                Engine.HARDWARE
            } else {
                Engine.SOFTWARE
            }
            val profileFactor = if (deviceSettings.autoAdapt) {
                deviceProfile?.bitrateFactor ?: 1f
            } else {
                1f
            }
            val bitrate = if (s.autoBitrate) {
                recommend(info, s.encoders, codec, resolution, profileFactor, engine, container)
            } else {
                s.bitrateBps.coerceIn(
                    bitrateBoundsFor(info, s.encoders, codec, resolution, engine, container),
                )
            }
            settings = s.copy(
                container = container,
                codec = codec,
                resolution = resolution,
                engine = engine,
                bitrateBps = bitrate,
                factor = profileFactor,
                keepAudio = sanitizeKeep(info, codec, engine, s.keepAudio),
                preset = null,
            )
        }
    }

    fun allowedResolutions(info: VideoInfo): List<ResolutionOption> =
        ResolutionOption.entries.filter { isResolutionAllowed(info, it) }

    private fun hardwareChoiceFor(
        info: VideoInfo,
        encoders: EncoderSupport,
        codec: TargetCodec,
        resolution: ResolutionOption,
        container: ContainerFormat,
    ): EncoderSupport.Choice? {
        if (info.isHls) return null
        if (!container.hardwareEligible(codec)) return null
        val (w, h) = VideoProbe.targetDims(info, resolution.shortSide)
        return encoders.pickHardware(codec, w, h, info.fps)
    }

    /** 当前编码/分辨率下能否用硬件编码。 */
    fun hardwareAvailable(info: VideoInfo, s: SettingsState): Boolean =
        hardwareChoiceFor(info, s.encoders, s.codec, s.resolution, s.container) != null

    /** 该编码在哪些分辨率下有硬件编码器（按原画、1080p、720p、480p 顺序）。 */
    fun hardwareResolutions(
        info: VideoInfo,
        encoders: EncoderSupport,
        codec: TargetCodec,
        container: ContainerFormat,
    ): List<ResolutionOption> =
        allowedResolutions(info).filter {
            hardwareChoiceFor(info, encoders, codec, it, container) != null
        }

    private fun sanitizeKeep(
        info: VideoInfo,
        codec: TargetCodec,
        engine: Engine,
        keep: Boolean,
    ): Boolean = keep && info.hasAudio && (info.audioCanCopy || engine == Engine.SOFTWARE)

    private fun defaultSettings(info: VideoInfo, encoders: EncoderSupport): SettingsState {
        val base = SettingsState(
            codec = TargetCodec.H264,
            container = ContainerFormat.MP4,
            engine = Engine.SOFTWARE,
            resolution = ResolutionOption.ORIGINAL,
            bitrateBps = VideoProbe.recommendedBitrate(info, TargetCodec.H264, 0),
            autoBitrate = true,
            factor = 1f,
            preset = Preset.COMPAT,
            keepAudio = if (info.isHls) info.hasAudio else info.hasAudio && info.audioCanCopy,
            audioBitrateBps = 0,
            encoders = encoders,
        )
        var s = withPreset(base, info, Preset.COMPAT)
        val resolution = deviceSettings.resolutionOption(
            info = info,
            profile = deviceProfile,
            useDeviceCap = deviceSettings.autoAdapt,
        )
        if (resolution != s.resolution) {
            s = withResolution(info, s, resolution).copy(preset = null)
        }
        val profile = deviceProfile
        if (deviceSettings.autoAdapt && profile != null) {
            s = deviceTunedSettings(info, s, profile, s.container, s.resolution)
        }
        return s
    }

    private fun withResolution(
        info: VideoInfo,
        s: SettingsState,
        resolution: ResolutionOption,
    ): SettingsState {
        val engine = if (!info.isHls && s.engine == Engine.HARDWARE &&
            hardwareChoiceFor(info, s.encoders, s.codec, resolution, s.container) == null
        ) {
            Engine.SOFTWARE
        } else {
            s.engine
        }
        val bitrate = if (s.autoBitrate) {
            recommend(info, s.encoders, s.codec, resolution, s.factor, engine, s.container)
        } else {
            s.bitrateBps.coerceIn(
                bitrateBoundsFor(info, s.encoders, s.codec, resolution, engine, s.container),
            )
        }
        return s.copy(
            resolution = resolution,
            engine = engine,
            bitrateBps = bitrate,
            keepAudio = sanitizeKeep(info, s.codec, engine, s.keepAudio),
        )
    }

    private fun defaultSoftwareCodec(container: ContainerFormat): TargetCodec = when (container) {
        ContainerFormat.WEBM -> TargetCodec.VP9
        else -> TargetCodec.H264
    }

    /** 按设备档位自动选编码器、硬件/软件、分辨率上限与码率系数。 */
    private fun deviceTunedSettings(
        info: VideoInfo,
        s: SettingsState,
        profile: DeviceProfile,
        container: ContainerFormat,
        resolution: ResolutionOption,
    ): SettingsState {
        val targetContainer = if (info.isHls) ContainerFormat.MP4 else container
        val (w, h) = VideoProbe.targetDims(info, resolution.shortSide)
        var codec = defaultSoftwareCodec(targetContainer)
        var engine = Engine.SOFTWARE
        if (!info.isHls) {
            val hardware = listOf(
                TargetCodec.H264,
                TargetCodec.HEVC,
                TargetCodec.AV1,
                TargetCodec.VP9,
                TargetCodec.VP8,
            ).firstOrNull { candidate ->
                targetContainer.hardwareEligible(candidate) &&
                    s.encoders.pickHardware(candidate, w, h, info.fps) != null
            }
            if (hardware != null) {
                codec = hardware
                engine = Engine.HARDWARE
            }
        }
        val bitrate = recommend(
            info,
            s.encoders,
            codec,
            resolution,
            profile.bitrateFactor,
            engine,
            targetContainer,
        )
        return s.copy(
            codec = codec,
            container = targetContainer,
            engine = engine,
            resolution = resolution,
            bitrateBps = bitrate,
            autoBitrate = true,
            factor = profile.bitrateFactor,
            preset = null,
            keepAudio = sanitizeKeep(info, codec, engine, info.hasAudio),
        )
    }

    /** 设置页“应用设备推荐”：当前视频按本机档位重新选择稳定设置。 */
    fun applyDeviceRecommendation(): Boolean {
        val info = video ?: return false
        val s = settings ?: return false
        val profile = deviceProfile ?: return false
        val resolution = deviceSettings.resolutionOption(
            info = info,
            profile = profile,
            useDeviceCap = true,
        )
        settings = deviceTunedSettings(info, s, profile, ContainerFormat.MP4, resolution)
        lossless = false
        return true
    }

    private fun withPreset(s: SettingsState, info: VideoInfo, preset: Preset): SettingsState {
        val codec = when (preset) {
            Preset.COMPAT -> TargetCodec.H264
            Preset.SMALL, Preset.QUALITY -> TargetCodec.HEVC
        }
        val desired = when {
            preset == Preset.SMALL && info.shortSide > 720 -> ResolutionOption.P720
            else -> ResolutionOption.ORIGINAL
        }
        val resolution = if (isResolutionAllowed(info, desired)) desired else ResolutionOption.ORIGINAL
        // 当前容器不支持预设编码时回到 MP4（预设只选编码/分辨率，不改用户可用的容器）
        val container = if (info.isHls) {
            ContainerFormat.MP4
        } else if (s.container.supports(codec)) {
            s.container
        } else {
            ContainerFormat.MP4
        }
        val engine = if (hardwareChoiceFor(info, s.encoders, codec, resolution, container) != null) {
            Engine.HARDWARE
        } else {
            Engine.SOFTWARE
        }
        val bitrate = recommend(info, s.encoders, codec, resolution, preset.bitrateFactor, engine, container)
        return s.copy(
            codec = codec,
            container = container,
            engine = engine,
            resolution = resolution,
            bitrateBps = bitrate,
            autoBitrate = true,
            factor = preset.bitrateFactor,
            preset = preset,
            keepAudio = sanitizeKeep(info, codec, engine, s.keepAudio),
        )
    }

    /** 切换输出封装格式；不支持当前编码时自动换一个兼容编码。 */
    fun setContainer(container: ContainerFormat) {
        val info = video ?: return
        val s = settings ?: return
        if (info.isHls) return
        if (lossless) {
            if (!isLosslessContainerCompatible(info, container)) return
            val codec = targetCodecForSource(info) ?: return
            settings = s.copy(
                container = container,
                codec = codec,
                engine = Engine.SOFTWARE,
                resolution = ResolutionOption.ORIGINAL,
                keepAudio = info.hasAudio,
            )
            return
        }
        if (s.container == container) return
        val codec = if (container.supports(s.codec)) {
            s.codec
        } else {
            when (container) {
                ContainerFormat.MP4, ContainerFormat.MKV -> TargetCodec.H264
                ContainerFormat.WEBM -> TargetCodec.VP9
            }
        }
        val engine = if (s.engine == Engine.HARDWARE &&
            hardwareChoiceFor(info, s.encoders, codec, s.resolution, container) == null
        ) {
            Engine.SOFTWARE
        } else {
            s.engine
        }
        val bitrate = if (s.autoBitrate) {
            recommend(info, s.encoders, codec, s.resolution, 1f, engine, container)
        } else {
            s.bitrateBps.coerceIn(
                bitrateBoundsFor(info, s.encoders, codec, s.resolution, engine, container),
            )
        }
        settings = s.copy(
            codec = codec,
            container = container,
            engine = engine,
            bitrateBps = bitrate,
            preset = null,
            factor = 1f,
            keepAudio = sanitizeKeep(info, codec, engine, s.keepAudio),
        )
    }

    fun applyPreset(preset: Preset) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        settings = withPreset(s, info, preset)
    }

    /** 手动切换硬件/软件编码；硬件不可用时拒绝切换。 */
    fun setEngine(engine: Engine) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        if (s.engine == engine) return
        if (engine == Engine.HARDWARE && !hardwareAvailable(info, s)) return
        val bitrate = if (s.autoBitrate) {
            recommend(info, s.encoders, s.codec, s.resolution, 1f, engine, s.container)
        } else {
            s.bitrateBps.coerceIn(
                bitrateBoundsFor(info, s.encoders, s.codec, s.resolution, engine, s.container),
            )
        }
        settings = s.copy(
            engine = engine,
            bitrateBps = bitrate,
            preset = null,
            factor = 1f,
            keepAudio = sanitizeKeep(info, s.codec, engine, s.keepAudio),
        )
    }

    fun setCodec(codec: TargetCodec) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        if (s.codec == codec) return
        if (!s.container.supports(codec)) return
        // 新编码在当前分辨率没有硬件编码器时自动落到软件编码
        val engine = if (s.engine == Engine.HARDWARE &&
            hardwareChoiceFor(info, s.encoders, codec, s.resolution, s.container) == null
        ) {
            Engine.SOFTWARE
        } else {
            s.engine
        }
        val bitrate = if (s.autoBitrate) {
            recommend(info, s.encoders, codec, s.resolution, 1f, engine, s.container)
        } else {
            s.bitrateBps.coerceIn(
                bitrateBoundsFor(info, s.encoders, codec, s.resolution, engine, s.container),
            )
        }
        settings = s.copy(
            codec = codec,
            engine = engine,
            bitrateBps = bitrate,
            preset = null,
            factor = 1f,
            keepAudio = sanitizeKeep(info, codec, engine, s.keepAudio),
        )
    }

    fun setResolution(resolution: ResolutionOption) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        if (s.resolution == resolution) return
        if (!isResolutionAllowed(info, resolution)) return
        // 硬件编码不支持这个分辨率时自动切到软件编码
        val engine = if (s.engine == Engine.HARDWARE &&
            hardwareChoiceFor(info, s.encoders, s.codec, resolution, s.container) == null
        ) {
            Engine.SOFTWARE
        } else {
            s.engine
        }
        val bitrate = if (s.autoBitrate) {
            recommend(info, s.encoders, s.codec, resolution, 1f, engine, s.container)
        } else {
            s.bitrateBps.coerceIn(
                bitrateBoundsFor(info, s.encoders, s.codec, resolution, engine, s.container),
            )
        }
        settings = s.copy(
            resolution = resolution,
            engine = engine,
            bitrateBps = bitrate,
            preset = null,
            factor = 1f,
            keepAudio = sanitizeKeep(info, s.codec, engine, s.keepAudio),
        )
    }

    fun setBitrate(bps: Int) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        val clamped = roundBitrate(bps).coerceIn(bitrateBounds(info, s))
        settings = s.copy(
            bitrateBps = clamped,
            autoBitrate = false,
            preset = null,
            factor = 1f,
        )
    }

    fun enableAutoBitrate() {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        settings = s.copy(
            autoBitrate = true,
            preset = null,
            factor = 1f,
            bitrateBps = recommend(info, s.encoders, s.codec, s.resolution, 1f, s.engine, s.container),
        )
    }

    fun setKeepAudio(keep: Boolean) {
        if (lossless) return
        val info = video ?: return
        val s = settings ?: return
        if (keep && !info.audioCanCopy && s.engine != Engine.SOFTWARE) return
        settings = s.copy(
            keepAudio = keep && info.hasAudio &&
                (info.audioCanCopy || s.engine == Engine.SOFTWARE),
        )
    }

    fun setAudioBitrate(bps: Int) {
        if (lossless) return
        val s = settings ?: return
        settings = s.copy(audioBitrateBps = bps.coerceIn(0, 512_000))
    }

    fun isResolutionAllowed(info: VideoInfo, option: ResolutionOption): Boolean =
        option == ResolutionOption.ORIGINAL || option.shortSide <= info.shortSide

    fun estimatedBytes(info: VideoInfo, s: SettingsState): Long =
        VideoProbe.estimatedOutputBytes(s.bitrateBps, s.keepAudio, info.durationMs)

    fun targetDims(info: VideoInfo, s: SettingsState): Pair<Int, Int> =
        VideoProbe.targetDims(info, s.resolution.shortSide)

    fun outputName(info: VideoInfo, s: SettingsState): String =
        VideoProbe.suggestedOutputName(info, s.codec, s.resolution.shortSide, s.container.extension)

    /** 当前编码器（硬件则按硬件能力，软件则全局范围）允许的码率范围。 */
    fun bitrateBounds(info: VideoInfo, s: SettingsState): IntRange =
        bitrateBoundsFor(info, s.encoders, s.codec, s.resolution, s.engine, s.container)

    private fun bitrateBoundsFor(
        info: VideoInfo,
        encoders: EncoderSupport,
        codec: TargetCodec,
        resolution: ResolutionOption,
        engine: Engine,
        container: ContainerFormat,
    ): IntRange {
        if (engine == Engine.SOFTWARE) return MIN_BITRATE..MAX_BITRATE
        val choice = hardwareChoiceFor(info, encoders, codec, resolution, container)
            ?: return MIN_BITRATE..MAX_BITRATE
        val lo = maxOf(MIN_BITRATE, choice.minBitrate)
        val hi = minOf(MAX_BITRATE, choice.maxBitrate)
        return if (hi >= lo) lo..hi else MIN_BITRATE..MAX_BITRATE
    }

    private fun recommend(
        info: VideoInfo,
        encoders: EncoderSupport,
        codec: TargetCodec,
        res: ResolutionOption,
        factor: Float,
        engine: Engine,
        container: ContainerFormat,
    ): Int {
        val raw = roundBitrate(
            (VideoProbe.recommendedBitrate(info, codec, res.shortSide) * factor).roundToInt(),
        )
        return raw.coerceIn(bitrateBoundsFor(info, encoders, codec, res, engine, container))
    }

    fun buildRequest(appContext: Context? = null): JobRequest? {
        val ctx = appContext ?: errorContext ?: return null
        val info = video ?: return null
        val s = settings ?: return null
        if (lossless) {
            val container = if (info.isHls) ContainerFormat.MP4 else s.container
            if (!isLosslessContainerCompatible(info, container)) return null
            val codec = targetCodecForSource(info) ?: return null
            return JobRequest(
                inputUri = info.uri,
                localInputPath = info.localInputPath ?: "",
                inputName = info.name,
                inputSizeBytes = info.sizeBytes,
                durationMs = info.durationMs,
                sourceMime = info.videoMime,
                sourceLabel = info.videoLabel,
                rotation = info.rotation,
                fps = info.fps,
                targetMime = info.videoMime,
                targetLabel = "无损",
                containerFormat = container.ffmpegName,
                containerLabel = container.label,
                outputMime = container.mimeType,
                saveLocationLabel = container.saveLocationLabel,
                targetWidth = info.displayWidth,
                targetHeight = info.displayHeight,
                bitrate = 0,
                keepAudio = info.hasAudio,
                outputName = VideoProbe.suggestedOutputName(
                    info,
                    codec,
                    0,
                    container.extension,
                ),
                encoderFps = info.fps.roundToInt().coerceIn(1, 120),
                softwareEngine = true,
                kind = JobKind.REMUX,
            )
        }
        val (w, h) = targetDims(info, s)
        val container = if (info.isHls) ContainerFormat.MP4 else s.container
        val software = info.isHls || s.engine == Engine.SOFTWARE
        val choice = if (software) {
            null
        } else {
            hardwareChoiceFor(info, s.encoders, s.codec, s.resolution, container) ?: return null
        }
        val bitrate = s.bitrateBps.coerceIn(bitrateBounds(info, s))
        return JobRequest(
            inputUri = info.uri,
            localInputPath = info.localInputPath ?: "",
            inputName = info.name,
            inputSizeBytes = info.sizeBytes,
            durationMs = info.durationMs,
            sourceMime = info.videoMime,
            sourceLabel = info.videoLabel,
            rotation = info.rotation,
            fps = info.fps,
            targetMime = s.codec.mime,
            targetLabel = s.codec.shortLabel,
            containerFormat = container.ffmpegName,
            containerLabel = container.label,
            outputMime = container.mimeType,
            saveLocationLabel = container.saveLocationLabel,
            targetWidth = w,
            targetHeight = h,
            bitrate = bitrate,
            keepAudio = s.keepAudio,
            outputName = VideoProbe.suggestedOutputName(
                info,
                s.codec,
                s.resolution.shortSide,
                container.extension,
            ),
            encoderName = choice?.name ?: "",
            encoderFps = choice?.fpsHint ?: info.fps.roundToInt().coerceIn(1, 120),
            softwareEngine = software,
            threads = if (software) effectiveThreads else 0,
            audioBitrateBps = s.audioBitrateBps,
            sourceModifiedMs = querySourceModifiedMs(ctx, info.uri),
            outputTreeUri = OutputPrefs.customTreeUri(ctx),
            conflictPolicy = OutputPrefs.conflictPolicy(ctx),
        )
    }

    fun querySourceModifiedMs(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            if (idx >= 0 && c.moveToFirst()) c.getLong(idx) * 1000L else 0L
        }
    }.getOrDefault(0L) ?: 0L

    private fun roundBitrate(bps: Int): Int = ((bps + 50_000) / 100_000) * 100_000

    const val MIN_BITRATE = 400_000
    const val MAX_BITRATE = 30_000_000
}
