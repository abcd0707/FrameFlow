package com.dsh.transcoder.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.system.Os
import com.dsh.transcoder.MainActivity
import com.dsh.transcoder.R
import com.dsh.transcoder.core.JobRequest
import com.dsh.transcoder.core.JobKind
import com.dsh.transcoder.core.BatchCenter
import com.dsh.transcoder.core.NativeCodec
import com.dsh.transcoder.core.Phase
import com.dsh.transcoder.core.TranscodeCenter
import com.dsh.transcoder.core.TranscodeState
import com.dsh.transcoder.core.HlsExporter
import com.dsh.transcoder.core.HistoryStore
import com.dsh.transcoder.core.OutputRecord
import com.dsh.transcoder.core.OutputPrefs
import com.dsh.transcoder.core.ConflictPolicy
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.core.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.File
import kotlin.math.roundToInt

class TranscodeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var batchMode = false
    private var batchPrefix: String = ""
    private var wakeLock: PowerManager.WakeLock? = null
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (job?.isActive == true) return START_NOT_STICKY
                batchMode = false
                val request = requestFromIntent(intent) ?: run {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithProgress(request)
                TranscodeCenter.state.value = TranscodeState(
                    phase = Phase.RUNNING,
                    request = request,
                    summary = request.summaryLine(),
                )
                job = scope.launch { runJob(request) }
            }
            ACTION_START_BATCH -> {
                if (job?.isActive == true) return START_NOT_STICKY
                val requests = BatchCenter.pendingRequests
                BatchCenter.pendingRequests = emptyList()
                if (requests.isEmpty()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                batchMode = true
                BatchCenter.batchCancelling = false
                job = scope.launch { runBatch(requests) }
            }
            ACTION_CANCEL -> {
                if (batchMode) BatchCenter.cancelBatch() else TranscodeCenter.cancel()
                updateProgressNotification(
                    TranscodeCenter.state.value.progress,
                    null,
                    null,
                    true,
                    hls = TranscodeCenter.state.value.request?.kind != null &&
                        TranscodeCenter.state.value.request?.kind != JobKind.TRANSCODE,
                )
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        runCatching { NativeCodec.cancel() }
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "帧流:transcode").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private suspend fun runJob(request: JobRequest) {
        acquireWakeLock()
        val startedAt = System.nanoTime()
        val klog = StringBuilder()
        var nativeCalled = false
        fun k(message: String) {
            klog.append("[K] ").append(message).append('\n')
        }
        fun fullLog(): String = buildString {
            append(klog)
            appendLine("=== Rust 内核日志 ===")
            if (nativeCalled || request.kind == JobKind.HLS_EXPORT) {
                append(NativeCodec.log() ?: "(空)")
            } else {
                append("(内核尚未启动)")
            }
        }
        k(
            "任务类型=" + if (request.kind == JobKind.HLS_EXPORT) {
                "MP4→m3u8（分片=${request.hlsSegmentSeconds}s 强制重编码=${request.hlsForceTranscode}）"
            } else {
                "转码"
            }
        )
        k("Android 侧开始任务：文件=${request.inputName} 大小=${request.inputSizeBytes} 时长=${request.durationMs}ms")
        k(
                "目标：mime=${request.targetMime} 格式=${request.containerLabel}/${request.containerFormat} " +
                    "尺寸=${request.targetWidth}x${request.targetHeight} " +
                    "码率=${request.bitrate} 引擎=${if (request.softwareEngine) "软件(FFmpeg)" else "硬件(MediaCodec)"} " +
                    "编码器=${request.encoderName.ifEmpty { "默认" }} 编码帧率提示=${request.encoderFps} 线程=${request.threads} " +
                    "源帧率=${request.fps} 保留音频=${request.keepAudio}"
        )
        if (TranscodeCenter.codecDiagnostics.isNotBlank()) {
            klog.append(TranscodeCenter.codecDiagnostics).append('\n')
        }

        var outputUri: Uri? = null
        var customOutputDocument: Uri? = null
        var inputPfd: ParcelFileDescriptor? = null
        var outputPfd: ParcelFileDescriptor? = null
        var poller: Job? = null
        var resultCode = 2
        var failureMessage: String? = null
        var producedSize = 0L

        try {
            if (request.kind == JobKind.HLS_EXPORT) {
                runHlsExport(request, startedAt, ::k, ::fullLog)
                return
            }
            var pendingUri: Uri? = null
            var skipExisting = false
            val policy = runCatching {
                ConflictPolicy.valueOf(request.conflictPolicy)
            }.getOrDefault(ConflictPolicy.RENAME)
            if (request.outputTreeUri.isNotBlank() && OutputPrefs.treeAvailable(this, request.outputTreeUri)) {
                val (uri, existing) = createCustomPendingOutput(request, policy)
                if (existing) {
                    skipExisting = true
                    k("目标目录已存在同名文件，按策略跳过：${request.outputName}")
                } else {
                    pendingUri = uri
                    customOutputDocument = uri
                }
            } else {
                pendingUri = createPendingOutput(request.outputName, request.outputMime)
            }
            outputUri = pendingUri
            k("已创建输出条目：$pendingUri")
            if (skipExisting) {
                TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                    phase = Phase.SUCCESS,
                    request = request,
                    progress = 1f,
                    elapsedMs = 0L,
                    etaSeconds = 0L,
                    cancelling = false,
                    error = null,
                    outputName = request.outputName,
                    outputSize = 0L,
                    log = fullLog(),
                )
                return
            }
            val finalOutputUri = pendingUri ?: throw IOException("无法在保存目录创建文件")

            if (request.kind == JobKind.REMUX) {
                val jobToken = System.nanoTime()
                val localPath = request.localInputPath.takeIf { it.isNotBlank() }
                val inFile: File
                val inFileIsTemp: Boolean
                if (localPath != null) {
                    inFile = File(localPath)
                    inFileIsTemp = false
                    if (!inFile.exists()) {
                        throw IOException("m3u8 缓存文件丢失，请重新选择文件夹")
                    }
                    k("无损转换本地输入：${inFile.absolutePath}（分片已自动拼接）")
                } else {
                    inFile = File(cacheDir, "remux_in_$jobToken.bin")
                    inFileIsTemp = true
                }
                val ext = when (request.containerFormat) {
                    "matroska" -> "mkv"
                    "webm" -> "webm"
                    else -> "mp4"
                }
                val outFile = File(cacheDir, "remux_out_$jobToken.$ext")
                try {
                    var inputReady = true
                    if (inFileIsTemp) {
                        k("无损转换：复制输入到临时文件")
                        val copied = withContext(Dispatchers.IO) {
                            copyInputToTemp(request, inFile) { message -> k(message) }
                        }
                        if (!copied) inputReady = false
                    }
                    if (inputReady && !TranscodeCenter.state.value.cancelling) {
                        poller = startProgressPoller(request, startedAt)
                        nativeCalled = true
                        k(
                            "调用 Rust 无损内核 remuxToContainer() 输入=${inFile.length()} 字节 " +
                                "格式=${request.containerFormat}"
                        )
                        val message = withContext(Dispatchers.IO) {
                            NativeCodec.remuxToContainer(
                                inputPath = inFile.absolutePath,
                                outputPath = outFile.absolutePath,
                                container = request.containerFormat,
                            )
                        }
                        k("Rust 无损内核返回：$message")
                        poller?.cancelAndJoin()
                        poller = null
                        if (message.startsWith("OK")) {
                            if (TranscodeCenter.state.value.cancelling) {
                                resultCode = 2
                            } else {
                                producedSize = outFile.length()
                                k("复制无损输出到相册：$producedSize 字节")
                                withContext(Dispatchers.IO) {
                                    contentResolver.openOutputStream(finalOutputUri, "w")?.use { out ->
                                        outFile.inputStream().use { it.copyTo(out, 1 shl 20) }
                                    } ?: throw IOException("无法打开相册输出文件")
                                }
                                resultCode = 0
                            }
                        } else if (message.contains("已取消") ||
                            TranscodeCenter.state.value.cancelling
                        ) {
                            resultCode = 2
                        } else {
                            resultCode = 1
                            failureMessage = message.removePrefix("ERROR:").trim()
                                .ifBlank { "无损转换失败" }
                            k("失败信息：$failureMessage")
                        }
                    } else {
                        resultCode = 2
                    }
                } finally {
                    if (inFileIsTemp) runCatching { inFile.delete() }
                    runCatching { outFile.delete() }
                }
            } else if (request.softwareEngine) {
                val jobToken = System.nanoTime()
                val localPath = request.localInputPath.takeIf { it.isNotBlank() }
                val inFile: File
                val inFileIsTemp: Boolean
                if (localPath != null) {
                    inFile = File(localPath)
                    inFileIsTemp = false
                    if (!inFile.exists()) {
                        throw IOException("m3u8 缓存文件丢失，请重新选择文件夹")
                    }
                    k("m3u8 本地输入：${inFile.absolutePath}（分片已自动拼接）")
                } else {
                    inFile = File(cacheDir, "soft_in_$jobToken.bin")
                    inFileIsTemp = true
                }
                val ext = when (request.containerFormat) {
                    "matroska" -> "mkv"
                    "webm" -> "webm"
                    else -> "mp4"
                }
                val outFile = File(cacheDir, "soft_out_$jobToken.$ext")
                try {
                    var inputReady = true
                    if (inFileIsTemp) {
                        k("软件引擎：复制输入到临时文件")
                        val copied = withContext(Dispatchers.IO) {
                            copyInputToTemp(request, inFile) { message -> k(message) }
                        }
                        if (!copied) inputReady = false
                    }
                    if (inputReady && !TranscodeCenter.state.value.cancelling) {
                        poller = startProgressPoller(request, startedAt)
                        nativeCalled = true
                        k("调用 Rust 软件内核 startSoftware() 输入=${inFile.length()} 字节")
                        resultCode = withContext(Dispatchers.IO) {
                            NativeCodec.startSoftware(
                                inputPath = inFile.absolutePath,
                                outputPath = outFile.absolutePath,
                                targetMime = request.targetMime,
                                width = request.targetWidth,
                                height = request.targetHeight,
                                bitrate = request.bitrate,
                                fps = request.fps.roundToInt().coerceIn(1, 120),
                                rotation = request.rotation,
                                durationUs = (request.durationMs * 1000L).coerceAtLeast(0L),
                                keepAudio = request.keepAudio,
                                container = request.containerFormat,
                                threads = request.threads,
                                audioBitrate = request.audioBitrateBps,
                            )
                        }
                        k("Rust 软件内核返回码=$resultCode")
                        poller?.cancelAndJoin()
                        poller = null
                        if (resultCode == 0) {
                            if (TranscodeCenter.state.value.cancelling) {
                                resultCode = 2
                            } else {
                                producedSize = outFile.length()
                                k("复制软件输出到相册：$producedSize 字节")
                                withContext(Dispatchers.IO) {
                                    contentResolver.openOutputStream(finalOutputUri, "w")?.use { out ->
                                        outFile.inputStream().use { it.copyTo(out, 1 shl 20) }
                                    } ?: throw IOException("无法打开相册输出文件")
                                }
                            }
                        } else if (resultCode == 1) {
                            failureMessage = NativeCodec.lastError() ?: "软件转码失败"
                            k("失败信息：$failureMessage")
                        }
                    } else {
                        resultCode = 2
                    }
                } finally {
                    if (inFileIsTemp) runCatching { inFile.delete() }
                    runCatching { outFile.delete() }
                }
            } else {
                inputPfd = contentResolver.openFileDescriptor(request.inputUri, "r")
                    ?: throw IOException("无法打开输入视频")
                outputPfd = contentResolver.openFileDescriptor(finalOutputUri, "rw")
                    ?: contentResolver.openFileDescriptor(finalOutputUri, "w")
                    ?: throw IOException("无法在相册目录创建输出文件")
                val statSize = inputPfd.statSize
                val osSize = runCatching { Os.fstat(inputPfd.fileDescriptor).st_size }.getOrDefault(0L)
                val length = if (statSize > 0) statSize else osSize.coerceAtLeast(0L)
                k("输入 fd=${inputPfd.fd} statSize=$statSize osSize=$osSize 长度=$length")
                if (!TranscodeCenter.state.value.cancelling) {
                    poller = startProgressPoller(request, startedAt)
                    nativeCalled = true
                    k("调用 Rust 硬件内核 start()")
                    resultCode = withContext(Dispatchers.IO) {
                        NativeCodec.start(
                            inputFd = inputPfd.fd,
                            outputFd = outputPfd.fd,
                            offset = 0L,
                            length = length,
                            durationUs = (request.durationMs * 1000L).coerceAtLeast(0L),
                            targetMime = request.targetMime,
                            width = request.targetWidth,
                            height = request.targetHeight,
                            bitrate = request.bitrate,
                            fps = request.encoderFps,
                            keepAudio = request.keepAudio,
                            encoderName = request.encoderName,
                        )
                    }
                    k("Rust 硬件内核返回码=$resultCode")
                    poller?.cancelAndJoin()
                    poller = null
                } else {
                    k("尚未启动内核前已请求取消")
                }
            }

            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            if (resultCode == 0) {
                runCatching { inputPfd?.close() }
                runCatching { outputPfd?.close() }
                inputPfd = null
                outputPfd = null
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                    if (request.sourceModifiedMs > 0L) {
                        put(MediaStore.MediaColumns.DATE_MODIFIED, request.sourceModifiedMs / 1000L)
                    }
                }
                runCatching { contentResolver.update(finalOutputUri, values, null, null) }
                if (customOutputDocument != null && request.sourceModifiedMs > 0L) {
                    runCatching {
                        contentResolver.update(
                            customOutputDocument!!,
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DATE_MODIFIED, request.sourceModifiedMs / 1000L)
                            },
                            null,
                            null,
                        )
                    }
                }
                val actualName = queryDisplayName(finalOutputUri) ?: request.outputName
                val size = querySize(finalOutputUri).takeIf { it > 0 } ?: producedSize
                TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                    phase = Phase.SUCCESS,
                    progress = 1f,
                    elapsedMs = elapsedMs,
                    etaSeconds = 0L,
                    cancelling = false,
                    outputUri = finalOutputUri,
                    outputName = actualName,
                    outputSize = size,
                    error = null,
                    log = fullLog(),
                )
                notifyDone(
                    actualName,
                    size,
                    if (request.kind == JobKind.TRANSCODE) "转码完成" else "转换完成",
                )
                runCatching {
                    HistoryStore.add(
                        this,
                        OutputRecord(
                            id = "${System.currentTimeMillis()}-${System.nanoTime()}",
                            name = actualName,
                            locationLabel = request.saveLocationLabel,
                            uri = finalOutputUri.toString(),
                            mime = request.outputMime,
                            sizeBytes = size,
                            timestampMs = System.currentTimeMillis(),
                            kind = request.kind.name,
                            summary = request.summaryLine(),
                        ),
                    )
                }
                outputUri = null
            } else if (resultCode == 2) {
                cleanupOutput(finalOutputUri, inputPfd, outputPfd)
                outputUri = null
                inputPfd = null
                outputPfd = null
                TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                    phase = Phase.CANCELED,
                    cancelling = false,
                    error = null,
                    log = fullLog(),
                )
            } else {
                val message = failureMessage ?: NativeCodec.lastError() ?: "转码失败"
                k("失败信息：$message")
                cleanupOutput(finalOutputUri, inputPfd, outputPfd)
                outputUri = null
                inputPfd = null
                outputPfd = null
                TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                    phase = Phase.FAILED,
                    error = message,
                    cancelling = false,
                    elapsedMs = elapsedMs,
                    log = fullLog(),
                )
            }
        } catch (e: CancellationException) {
            cleanupOutput(outputUri, inputPfd, outputPfd)
            outputUri = null
            throw e
        } catch (t: Throwable) {
            k("Android 侧异常：${t.javaClass.name}: ${t.message}")
            cleanupOutput(outputUri, inputPfd, outputPfd)
            outputUri = null
            TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                phase = Phase.FAILED,
                error = t.message ?: "转码失败",
                cancelling = false,
                log = fullLog(),
            )
        } finally {
            poller?.cancel()
            runCatching { inputPfd?.close() }
            runCatching { outputPfd?.close() }
            releaseWakeLock()
            if (!batchMode) {
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    /** 串行执行批次：逐条复用 runJob，单条失败不中断，完成后写批次汇总通知。 */
    private suspend fun runBatch(requests: List<JobRequest>) {
        acquireWakeLock()
        val items = BatchCenter.state.value.items.toMutableList()
        val total = requests.size
        var success = 0
        var failed = 0
        var canceled = 0
        val touchedIds = mutableSetOf<String>()
        BatchCenter.state.value = BatchCenter.state.value.copy(
            running = true, active = true, finished = false,
        )
        try {
            for ((index, request) in requests.withIndex()) {
                if (BatchCenter.batchCancelling) break
                val req = request.copy(outputName = uniqueBatchName(request.outputName, touchedIds))
                val itemIndex = items.indexOfFirst { it.name == request.inputName && it.status == com.dsh.transcoder.core.BatchItemStatus.WAITING }
                val itemId = if (itemIndex >= 0) items[itemIndex].id else "${index}-${request.inputName}"
                touchedIds.add(itemId)
                fun updateItem(
                    status: com.dsh.transcoder.core.BatchItemStatus,
                    error: String? = null,
                    outputName: String? = null,
                ) {
                    val idx = items.indexOfFirst { it.id == itemId }
                    if (idx >= 0) {
                        items[idx] = items[idx].copy(status = status, error = error, outputName = outputName)
                        BatchCenter.state.value = BatchCenter.state.value.copy(
                            items = items.toList(),
                            currentIndex = index,
                            progress = 0f,
                        )
                    }
                }
                fun updateProgress(p: Float) {
                    BatchCenter.state.value = BatchCenter.state.value.copy(
                        currentIndex = index,
                        progress = p.coerceIn(0f, 1f),
                    )
                }
                updateItem(com.dsh.transcoder.core.BatchItemStatus.RUNNING)
                BatchCenter.state.value = BatchCenter.state.value.copy(running = true, currentIndex = index)
                startForegroundWithProgress(req, "${index + 1}/$total")
                TranscodeCenter.state.value = TranscodeState(
                    phase = Phase.RUNNING,
                    request = req,
                    summary = req.summaryLine(),
                )
                runJob(req)
                updateProgress(1f)
                when (TranscodeCenter.state.value.phase) {
                    Phase.SUCCESS -> {
                        success++
                        updateItem(
                            com.dsh.transcoder.core.BatchItemStatus.SUCCESS,
                            outputName = TranscodeCenter.state.value.outputName,
                        )
                    }
                    Phase.FAILED -> {
                        failed++
                        updateItem(
                            com.dsh.transcoder.core.BatchItemStatus.FAILED,
                            error = TranscodeCenter.state.value.error,
                        )
                    }
                    else -> {
                        canceled++
                        updateItem(com.dsh.transcoder.core.BatchItemStatus.CANCELED)
                    }
                }
            }
            batchPrefix = ""
        } finally {
            val allDone = !BatchCenter.batchCancelling
            if (allDone) {
                items.forEachIndexed { i, item ->
                    if (item.status == com.dsh.transcoder.core.BatchItemStatus.WAITING) {
                        items[i] = item.copy(status = com.dsh.transcoder.core.BatchItemStatus.SKIPPED)
                    }
                }
            }
            BatchCenter.state.value = BatchCenter.state.value.copy(
                running = false,
                active = false,
                items = items.toList(),
                currentIndex = -1,
                progress = 0f,
                finished = true,
            )
            TranscodeCenter.reset()
            notifyDone(
                "批量处理完成",
                -1L,
                title = if (failed == 0 && canceled == 0) {
                    "批量处理完成 · 成功 $success/$total"
                } else {
                    "批量处理结束 · 成功 $success · 失败 $failed · 取消 $canceled"
                },
            )
            releaseWakeLock()
            stopForegroundCompat()
            batchMode = false
            stopSelf()
        }
    }

    private fun uniqueBatchName(base: String, used: MutableSet<String>): String {
        if (used.isEmpty()) return base
        val (stem, ext) = OutputPrefs.splitName(base)
        var candidate = base
        var index = 2
        while (used.contains(candidate) || used.any { it == candidate }) {
            candidate = "${stem}_$index$ext"
            index++
        }
        return candidate
    }

    /** MP4 → m3u8：复用 ProgressScreen 的进度与通知，完成后保存到下载目录。 */
    private suspend fun runHlsExport(
        request: JobRequest,
        startedAt: Long,
        k: (String) -> Unit,
        fullLog: () -> String,
    ) {
        var lastFrames = 0L
        var lastNs = System.nanoTime()
        var smoothedFps = 0f
        var lastStage = ""
        fun update(progress: Float, stage: String) {
            val p = progress.coerceIn(0f, 1f)
            val now = System.nanoTime()
            val nativeStage = stage.startsWith("逐流复制") ||
                stage.startsWith("转码为") ||
                stage.startsWith("生成 m3u8")
            val frames = if (nativeStage) NativeCodec.frames() else 0L
            val dt = (now - lastNs) / 1_000_000_000.0
            if (dt >= 0.25) {
                val instant = ((frames - lastFrames) / dt).toFloat().coerceAtLeast(0f)
                smoothedFps = if (!nativeStage) {
                    0f
                } else if (smoothedFps <= 0f) {
                    instant
                } else {
                    smoothedFps * 0.75f + instant * 0.25f
                }
                lastFrames = frames
                lastNs = now
            }
            val elapsedMs = (now - startedAt) / 1_000_000
            val eta: Long? = if (p > 0.008f) {
                ((elapsedMs / 1000.0) * (1.0 - p) / p).toLong().coerceAtLeast(0L)
            } else null
            val cur = TranscodeCenter.state.value
            if (cur.phase == Phase.RUNNING) {
                TranscodeCenter.state.value = cur.copy(
                    progress = p,
                    speedFps = smoothedFps,
                    elapsedMs = elapsedMs,
                    etaSeconds = eta,
                    summary = request.summaryLine(),
                )
                updateProgressNotification(p, eta, request.outputName, cur.cancelling, hls = true)
            }
            if (stage != lastStage) {
                lastStage = stage
                k("阶段：$stage")
            }
        }
        try {
            val result = HlsExporter.export(
                context = this,
                uri = request.inputUri,
                options = HlsExporter.ExportOptions(
                    segmentSeconds = request.hlsSegmentSeconds,
                    forceTranscode = request.hlsForceTranscode,
                    threads = request.threads,
                ),
                onProgress = { progress, stage -> update(progress, stage) },
                isCancelled = { TranscodeCenter.state.value.cancelling },
            )
            if (TranscodeCenter.state.value.cancelling) {
                throw HlsExporter.CancelledException()
            }
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            k(
                "HLS 转换完成：文件夹=${result.folderName} 文件数=${result.fileCount} " +
                    "总大小=${result.totalBytes} 方式=${if (result.usedCopy) "逐流复制" else "转 H.264/AAC"}"
            )
            TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                phase = Phase.SUCCESS,
                progress = 1f,
                elapsedMs = elapsedMs,
                etaSeconds = 0L,
                cancelling = false,
                outputUri = result.playlistUri?.let { Uri.parse(it) },
                outputName = result.folderName,
                outputSize = result.totalBytes,
                error = null,
                log = fullLog(),
                request = TranscodeCenter.state.value.request?.copy(
                    saveLocationLabel = result.saveLocationLabel,
                ),
            )
            notifyDone(result.folderName, result.totalBytes, "转换完成")
            runCatching {
                HistoryStore.add(
                    this,
                    OutputRecord(
                        id = "${System.currentTimeMillis()}-${System.nanoTime()}",
                        name = result.folderName,
                        locationLabel = result.saveLocationLabel,
                        uri = result.playlistUri,
                        mime = "application/vnd.apple.mpegurl",
                        sizeBytes = result.totalBytes,
                        timestampMs = System.currentTimeMillis(),
                        kind = JobKind.HLS_EXPORT.name,
                        summary = request.summaryLine(),
                    ),
                )
            }
        } catch (e: HlsExporter.CancelledException) {
            k("HLS 转换已取消")
            TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                phase = Phase.CANCELED,
                cancelling = false,
                error = null,
                log = fullLog(),
            )
        } catch (e: CancellationException) {
            TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                phase = Phase.CANCELED,
                cancelling = false,
                error = null,
                log = fullLog(),
            )
            throw e
        } catch (t: Throwable) {
            val message = t.message ?: "MP4 转 m3u8 失败"
            k("HLS 转换失败：$message")
            TranscodeCenter.state.value = TranscodeCenter.state.value.copy(
                phase = Phase.FAILED,
                cancelling = false,
                error = message,
                elapsedMs = (System.nanoTime() - startedAt) / 1_000_000,
                log = fullLog(),
            )
        }
    }

    private fun startProgressPoller(request: JobRequest, startedAt: Long): Job {
        return scope.launch {
            var lastFrames = 0L
            var lastNs = System.nanoTime()
            var smoothedFps = 0f
            while (isActive) {
                val progress = NativeCodec.progress().coerceIn(0f, 1f)
                val frames = NativeCodec.frames()
                val now = System.nanoTime()
                val dt = (now - lastNs) / 1_000_000_000.0
                if (dt >= 0.25) {
                    val instant = ((frames - lastFrames) / dt).toFloat().coerceAtLeast(0f)
                    smoothedFps = if (smoothedFps <= 0f) instant else smoothedFps * 0.75f + instant * 0.25f
                    lastFrames = frames
                    lastNs = now
                }
                val elapsedMs = (now - startedAt) / 1_000_000
                val eta: Long? = if (progress > 0.008f) {
                    ((elapsedMs / 1000.0) * (1.0 - progress) / progress)
                        .toLong().coerceAtLeast(0L)
                } else null
                val cur = TranscodeCenter.state.value
                if (cur.phase == Phase.RUNNING) {
                    TranscodeCenter.state.value = cur.copy(
                        progress = progress,
                        speedFps = if (smoothedFps > 0f) smoothedFps else cur.speedFps,
                        elapsedMs = elapsedMs,
                        etaSeconds = eta,
                    )
                    if (batchMode) {
                        BatchCenter.state.value = BatchCenter.state.value.copy(
                            progress = progress,
                        )
                        notifyBatchProgress(
                            batchOverallProgress(progress),
                            eta,
                            request.outputName,
                            cur.cancelling,
                        )
                    } else {
                    updateProgressNotification(
                        progress,
                        eta,
                        request.outputName,
                        cur.cancelling,
                        hls = request.kind != JobKind.TRANSCODE,
                    )
                    }
                }
                delay(200)
            }
        }
    }

    /** 总进度 = (已完成数 + 当前项进度) / 总数，直接随原生轮询器更新。 */
    private fun batchOverallProgress(currentProgress: Float): Float {
        val s = BatchCenter.state.value
        return if (s.total == 0) currentProgress
        else ((s.completedCount + currentProgress.coerceIn(0f, 1f)) / s.total).coerceIn(0f, 1f)
    }

    private suspend fun copyInputToTemp(
        request: JobRequest,
        dest: File,
        log: (String) -> Unit,
    ): Boolean {
        return withContext(Dispatchers.IO) {
            val input = contentResolver.openInputStream(request.inputUri)
                ?: throw IOException("无法打开输入视频")
            input.use { ins ->
                dest.outputStream().use { outs ->
                    val buf = ByteArray(1 shl 20)
                    var total = 0L
                    while (true) {
                        if (TranscodeCenter.state.value.cancelling) return@withContext false
                        val n = ins.read(buf)
                        if (n < 0) break
                        outs.write(buf, 0, n)
                        total += n
                    }
                    log("输入已复制到临时文件：$total 字节")
                }
            }
            true
        }
    }

    private fun createPendingOutput(outputName: String, mimeType: String): Uri {
        // MKV 不放进相册（部分设备相册不索引），保存到下载目录；其余进 Movies
        val toDownloads = mimeType == "video/x-matroska"
        val collection = if (toDownloads) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = (if (toDownloads) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_MOVIES) +
            "/帧流"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return contentResolver.insert(collection, values)
            ?: throw IOException("无法在保存目录创建文件")
    }

    /**
     * 自定义 SAF 目录输出：按冲突策略返回（Uri, 是否跳过）。
     * OVERWRITE 会先删除同名文档再创建；RENAME 自动追加 _2/_3；SKIP 直接跳过。
     */
    private fun createCustomPendingOutput(
        request: JobRequest,
        policy: ConflictPolicy,
    ): Pair<Uri, Boolean> {
        val treeUri = Uri.parse(request.outputTreeUri)
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val (base, ext) = OutputPrefs.splitName(request.outputName)
        var candidate = request.outputName
        var index = 2
        while (true) {
            val existing = findChildDocument(dirUri, candidate)
            if (existing == null) break
            when (policy) {
                ConflictPolicy.SKIP -> return existing to true
                ConflictPolicy.OVERWRITE -> {
                    runCatching { DocumentsContract.deleteDocument(contentResolver, existing) }
                    break
                }
                ConflictPolicy.RENAME -> {
                    candidate = "${base}_$index$ext"
                    index++
                }
            }
        }
        val values = ContentValues().apply {
            put(DocumentsContract.Document.COLUMN_DISPLAY_NAME, candidate)
            put(DocumentsContract.Document.COLUMN_MIME_TYPE, request.outputMime)
        }
        val created = DocumentsContract.createDocument(contentResolver, dirUri, request.outputMime, candidate)
            ?: throw IOException("无法在自定义目录创建文件：$candidate")
        return created to false
    }

    private fun findChildDocument(dirUri: Uri, name: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            dirUri,
            DocumentsContract.getDocumentId(dirUri),
        )
        return contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            ),
            null,
            null,
            null,
        )?.use { c ->
            val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            while (c.moveToNext()) {
                if (nameIdx >= 0 && idIdx >= 0 && c.getString(nameIdx) == name) {
                    return DocumentsContract.buildDocumentUriUsingTree(
                        dirUri,
                        c.getString(idIdx),
                    )
                }
            }
            null
        }
    }

    /** AV1 失败时用 Java MediaCodec 做一组 configure 探测，把结果写进错误日志。 */
    private fun diagnoseCodec(request: JobRequest): String {
        val sb = StringBuilder()
        sb.appendLine("Java MediaCodec configure 诊断（仅定位用）：")
        fun test(
            label: String,
            w: Int,
            h: Int,
            fps: Int,
            bitrate: Int,
            colorFormat: Int,
            profile: Int? = null,
            level: Int? = null,
            withIFrame: Boolean = true,
        ) {
            var codec: MediaCodec? = null
            try {
                codec = if (request.encoderName.isNotEmpty()) {
                    MediaCodec.createByCodecName(request.encoderName)
                } else {
                    MediaCodec.createEncoderByType(request.targetMime)
                }
                val format = MediaFormat.createVideoFormat(request.targetMime, w, h)
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate.coerceAtLeast(4096))
                format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                if (withIFrame) format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                if (profile != null) format.setInteger(MediaFormat.KEY_PROFILE, profile)
                if (level != null) format.setInteger(MediaFormat.KEY_LEVEL, level)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                sb.appendLine("  [$label] 成功")
            } catch (t: Throwable) {
                sb.appendLine("  [$label] 失败：${t.javaClass.simpleName}: ${t.message}")
            } finally {
                runCatching { codec?.release() }
            }
        }
        val w = request.targetWidth
        val h = request.targetHeight
        val fps = request.encoderFps
        val br = request.bitrate
        val surface = MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        test("基准 ${w}x${h}@$fps surface", w, h, fps, br, surface)
        if (request.fps > 30f && fps < 60) {
            test("${w}x${h}@60 surface", w, h, 60, br, surface)
        }
        test("640x480@30 surface", 640, 480, 30, minOf(br, 1_000_000), surface)
        test(
            "${w}x${h}@$fps YUV420Flexible(ByteBuffer)",
            w, h, fps, br,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
        )
        test(
            "${w}x${h}@$fps surface + Profile Main8 + Level 4.1",
            w, h, fps, br, surface,
            MediaCodecInfo.CodecProfileLevel.AV1ProfileMain8,
            MediaCodecInfo.CodecProfileLevel.AV1Level41,
        )
        test("${w}x${h}@$fps surface + 无 i-frame-interval", w, h, fps, br, surface, withIFrame = false)
        return sb.toString()
    }

    private fun cleanupOutput(
        uri: Uri?,
        inputPfd: ParcelFileDescriptor?,
        outputPfd: ParcelFileDescriptor?,
    ) {
        runCatching { inputPfd?.close() }
        runCatching { outputPfd?.close() }
        if (uri != null) {
            runCatching { contentResolver.delete(uri, null, null) }
        }
    }

    private fun querySize(uri: Uri): Long {
        return runCatching {
            contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()
    }

    // ---------- 通知 ----------

    private fun createChannels() {
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            "转码进度",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示正在进行的转码进度"
            setShowBadge(false)
        }
        val doneChannel = NotificationChannel(
            CHANNEL_DONE,
            "转码结果",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "转码完成或失败时提醒"
        }
        notificationManager.createNotificationChannels(listOf(progressChannel, doneChannel))
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_PROGRESS, true)
        }
        return PendingIntent.getActivity(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, TranscodeService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(
            this,
            2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun progressNotification(
        progress: Float,
        etaSeconds: Long?,
        name: String?,
        cancelling: Boolean,
        hls: Boolean = false,
    ): Notification {
        val percent = (progress.coerceIn(0f, 1f) * 100).roundToInt()
        val text = if (cancelling) {
            "正在取消…"
        } else {
            val eta = etaSeconds?.let { " · 剩余 ${formatDuration(it * 1000)}" } ?: ""
            "${name ?: "视频"} · $percent%$eta"
        }
        return Notification.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_transcode)
            .setContentTitle(
                when {
                    batchPrefix.isNotEmpty() && cancelling -> "正在取消批量处理"
                    batchPrefix.isNotEmpty() -> "批量处理中 · $batchPrefix"
                    cancelling && hls -> "正在取消转换"
                    cancelling -> "正在取消转码"
                    hls -> "正在转换"
                    else -> "正在转码"
                }
            )
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent())
            .setProgress(1000, (progress.coerceIn(0f, 1f) * 1000).roundToInt(), false)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "取消",
                    cancelIntent(),
                ).build()
            )
            .build()
    }

    private fun startForegroundWithProgress(request: JobRequest, prefix: String = "") {
        batchPrefix = prefix
        val notification = progressNotification(
            0f,
            null,
            request.outputName,
            false,
            hls = request.kind != JobKind.TRANSCODE,
        )
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        startForeground(NOTIF_PROGRESS_ID, notification, type)
    }

    private fun notifyBatchProgress(progress: Float, etaSeconds: Long?, name: String, cancelling: Boolean) {
        if (batchPrefix.isEmpty()) return
        runCatching {
            notificationManager.notify(
                NOTIF_PROGRESS_ID,
                progressNotification(progress, etaSeconds, name, cancelling, hls = false),
            )
        }
    }

    private fun updateProgressNotification(
        progress: Float,
        etaSeconds: Long?,
        name: String?,
        cancelling: Boolean,
        hls: Boolean = false,
    ) {
        val nameToShow = name ?: TranscodeCenter.state.value.request?.outputName
        runCatching {
            notificationManager.notify(
                NOTIF_PROGRESS_ID,
                progressNotification(progress, etaSeconds, nameToShow, cancelling, hls),
            )
        }
    }

    private fun stopForegroundCompat() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun notifyDone(name: String, size: Long, title: String = "转码完成") {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val notification = Notification.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_transcode)
            .setContentTitle(title)
            .setContentText(if (size < 0) name else "$name · ${formatBytes(size)}")
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        runCatching { notificationManager.notify(NOTIF_DONE_ID, notification) }
    }

    companion object {
        const val ACTION_START = "com.dsh.transcoder.action.START"
        const val ACTION_START_BATCH = "com.dsh.transcoder.action.START_BATCH"
        const val ACTION_CANCEL = "com.dsh.transcoder.action.CANCEL"
        private const val CHANNEL_PROGRESS = "transcode_progress"
        private const val CHANNEL_DONE = "transcode_done"
        private const val NOTIF_PROGRESS_ID = 1001
        private const val NOTIF_DONE_ID = 1002

        private const val E_INPUT_URI = "input_uri"
        private const val E_LOCAL_INPUT = "local_input"
        private const val E_INPUT_NAME = "input_name"
        private const val E_INPUT_SIZE = "input_size"
        private const val E_DURATION = "duration_ms"
        private const val E_SOURCE_MIME = "source_mime"
        private const val E_SOURCE_LABEL = "source_label"
        private const val E_ROTATION = "rotation"
        private const val E_FPS = "fps"
        private const val E_TARGET_MIME = "target_mime"
        private const val E_TARGET_LABEL = "target_label"
        private const val E_CONTAINER_FORMAT = "container_format"
        private const val E_CONTAINER_LABEL = "container_label"
        private const val E_OUTPUT_MIME = "output_mime"
        private const val E_SAVE_LOCATION = "save_location"
        private const val E_TARGET_W = "target_w"
        private const val E_TARGET_H = "target_h"
        private const val E_BITRATE = "bitrate"
        private const val E_KEEP_AUDIO = "keep_audio"
        private const val E_OUTPUT_NAME = "output_name"
        private const val E_ENCODER_NAME = "encoder_name"
        private const val E_ENCODER_FPS = "encoder_fps"
        private const val E_SOFTWARE_ENGINE = "software_engine"
        private const val E_KIND = "job_kind"
        private const val E_HLS_SEGMENT = "hls_segment_seconds"
        private const val E_HLS_FORCE = "hls_force_transcode"
        private const val E_THREADS = "threads"
        private const val E_AUDIO_BITRATE = "audio_bitrate"
        private const val E_SOURCE_MODIFIED = "source_modified_ms"
        private const val E_OUTPUT_TREE = "output_tree_uri"
        private const val E_CONFLICT_POLICY = "conflict_policy"

        fun start(context: Context, request: JobRequest) {
            val intent = Intent(context, TranscodeService::class.java).setAction(ACTION_START)
            intent.putExtra(E_INPUT_URI, request.inputUri.toString())
            intent.putExtra(E_LOCAL_INPUT, request.localInputPath)
            intent.putExtra(E_INPUT_NAME, request.inputName)
            intent.putExtra(E_INPUT_SIZE, request.inputSizeBytes)
            intent.putExtra(E_DURATION, request.durationMs)
            intent.putExtra(E_SOURCE_MIME, request.sourceMime)
            intent.putExtra(E_SOURCE_LABEL, request.sourceLabel)
            intent.putExtra(E_ROTATION, request.rotation)
            intent.putExtra(E_FPS, request.fps)
            intent.putExtra(E_TARGET_MIME, request.targetMime)
            intent.putExtra(E_TARGET_LABEL, request.targetLabel)
            intent.putExtra(E_CONTAINER_FORMAT, request.containerFormat)
            intent.putExtra(E_CONTAINER_LABEL, request.containerLabel)
            intent.putExtra(E_OUTPUT_MIME, request.outputMime)
            intent.putExtra(E_SAVE_LOCATION, request.saveLocationLabel)
            intent.putExtra(E_TARGET_W, request.targetWidth)
            intent.putExtra(E_TARGET_H, request.targetHeight)
            intent.putExtra(E_BITRATE, request.bitrate)
            intent.putExtra(E_KEEP_AUDIO, request.keepAudio)
            intent.putExtra(E_OUTPUT_NAME, request.outputName)
            intent.putExtra(E_ENCODER_NAME, request.encoderName)
            intent.putExtra(E_ENCODER_FPS, request.encoderFps)
            intent.putExtra(E_SOFTWARE_ENGINE, request.softwareEngine)
            intent.putExtra(E_KIND, request.kind.name)
            intent.putExtra(E_HLS_SEGMENT, request.hlsSegmentSeconds)
            intent.putExtra(E_HLS_FORCE, request.hlsForceTranscode)
            intent.putExtra(E_THREADS, request.threads)
            intent.putExtra(E_AUDIO_BITRATE, request.audioBitrateBps)
            intent.putExtra(E_SOURCE_MODIFIED, request.sourceModifiedMs)
            intent.putExtra(E_OUTPUT_TREE, request.outputTreeUri)
            intent.putExtra(E_CONFLICT_POLICY, request.conflictPolicy)
            context.startForegroundService(intent)
            TranscodeCenter.lastRequest = request
            TranscodeCenter.state.value = TranscodeState(
                phase = Phase.RUNNING,
                request = request,
                summary = request.summaryLine(),
            )
        }

        fun startBatch(context: Context, requests: List<JobRequest>) {
            if (requests.isEmpty()) return
            BatchCenter.pendingRequests = requests
            val intent = Intent(context, TranscodeService::class.java).setAction(ACTION_START_BATCH)
            context.startForegroundService(intent)
        }

        private fun requestFromIntent(intent: Intent): JobRequest? {
            val uri = intent.getStringExtra(E_INPUT_URI) ?: return null
            val fps = intent.getFloatExtra(E_FPS, 30f)
            return JobRequest(
                inputUri = Uri.parse(uri),
                localInputPath = intent.getStringExtra(E_LOCAL_INPUT) ?: "",
                inputName = intent.getStringExtra(E_INPUT_NAME) ?: "video",
                inputSizeBytes = intent.getLongExtra(E_INPUT_SIZE, 0L),
                durationMs = intent.getLongExtra(E_DURATION, 0L),
                sourceMime = intent.getStringExtra(E_SOURCE_MIME) ?: "video/avc",
                sourceLabel = intent.getStringExtra(E_SOURCE_LABEL) ?: "H.264",
                rotation = intent.getIntExtra(E_ROTATION, 0),
                fps = fps,
                targetMime = intent.getStringExtra(E_TARGET_MIME) ?: "video/avc",
                targetLabel = intent.getStringExtra(E_TARGET_LABEL) ?: "H.264",
                containerFormat = intent.getStringExtra(E_CONTAINER_FORMAT) ?: "mp4",
                containerLabel = intent.getStringExtra(E_CONTAINER_LABEL) ?: "MP4",
                outputMime = intent.getStringExtra(E_OUTPUT_MIME) ?: "video/mp4",
                saveLocationLabel = intent.getStringExtra(E_SAVE_LOCATION) ?: "相册 / Movies / 帧流",
                targetWidth = intent.getIntExtra(E_TARGET_W, 0),
                targetHeight = intent.getIntExtra(E_TARGET_H, 0),
                bitrate = intent.getIntExtra(E_BITRATE, 0),
                keepAudio = intent.getBooleanExtra(E_KEEP_AUDIO, false),
                outputName = intent.getStringExtra(E_OUTPUT_NAME) ?: "output.mp4",
                encoderName = intent.getStringExtra(E_ENCODER_NAME) ?: "",
                encoderFps = intent.getIntExtra(E_ENCODER_FPS, fps.roundToInt().coerceIn(15, 60)),
                softwareEngine = intent.getBooleanExtra(E_SOFTWARE_ENGINE, false),
                kind = runCatching {
                    JobKind.valueOf(intent.getStringExtra(E_KIND) ?: JobKind.TRANSCODE.name)
                }.getOrDefault(JobKind.TRANSCODE),
                hlsSegmentSeconds = intent.getIntExtra(E_HLS_SEGMENT, 4),
                hlsForceTranscode = intent.getBooleanExtra(E_HLS_FORCE, false),
                threads = intent.getIntExtra(E_THREADS, 0),
                audioBitrateBps = intent.getIntExtra(E_AUDIO_BITRATE, 0),
                sourceModifiedMs = intent.getLongExtra(E_SOURCE_MODIFIED, 0L),
                outputTreeUri = intent.getStringExtra(E_OUTPUT_TREE) ?: "",
                conflictPolicy = intent.getStringExtra(E_CONFLICT_POLICY) ?: "RENAME",
            )
        }
    }
}
