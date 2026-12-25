package com.dsh.transcoder.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * MP4 → m3u8：
 *  - 优先无损转封装（H.264/H.265 + AAC、无旋转）；
 *  - 不兼容或强制重编码时，先用 FFmpeg 软核转成 H.264 + AAC 再封装；
 *  - 保存为 下载 / 帧流 / <名称>_hls_时间戳/ 下的 index.m3u8 和 TS 分片。
 * 导出过程通过回调上报真实进度，并支持取消。
 */
object HlsExporter {
    data class ExportOptions(
        val segmentSeconds: Int = 4,
        val forceTranscode: Boolean = false,
        val threads: Int = 0,
    )

    data class ExportResult(
        val folderName: String,
        val saveLocationLabel: String,
        val fileCount: Int,
        val usedCopy: Boolean,
        val segmentSeconds: Int,
        val totalBytes: Long,
        val playlistUri: String? = null,
    )

    class CancelledException : Exception("已取消")

    suspend fun export(
        context: Context,
        uri: Uri,
        options: ExportOptions = ExportOptions(),
        onProgress: (Float, String) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ExportResult = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(context, uri)
        val baseName = sanitizeName(displayName.substringBeforeLast('.').ifBlank { displayName })
        val segmentSeconds = options.segmentSeconds.coerceIn(1, 60)
        val tokenDir = File(context.cacheDir, "hls_export_${System.currentTimeMillis()}")
        if (!tokenDir.exists() && !tokenDir.mkdirs()) {
            throw IOException("无法创建 HLS 转换缓存目录")
        }
        try {
            val inputFile = File(tokenDir, "input.mp4")
            copyInput(context, uri, inputFile, onProgress) { isCancelled() }
            ensureNotCancelled(isCancelled)
            onProgress(0.13f, "读取 MP4 信息")
            val probe = VideoProbe.probeLocal(inputFile.absolutePath)
            val outDir = File(tokenDir, "hls")
            if (!outDir.mkdirs()) throw IOException("无法创建 HLS 输出目录")

            val copyCompatible = !options.forceTranscode && isCopyCompatible(probe)
            val usedCopy = if (copyCompatible) {
                runWithNativeProgress(
                    from = 0.15f,
                    to = 0.92f,
                    stage = "逐流复制到 m3u8",
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                ) {
                    remux(inputFile, outDir, segmentSeconds, isCancelled)
                }
                true
            } else {
                val displayW = if (probe.rotation == 90 || probe.rotation == 270) {
                    probe.height
                } else {
                    probe.width
                }
                val displayH = if (probe.rotation == 90 || probe.rotation == 270) {
                    probe.width
                } else {
                    probe.height
                }
                val targetW = (displayW and 1.inv()).coerceAtLeast(2)
                val targetH = (displayH and 1.inv()).coerceAtLeast(2)
                val fps = probe.fps.roundToInt().coerceIn(1, 120)
                val bitrate = recommendedH264Bitrate(targetW, targetH, fps)
                val transcoded = File(tokenDir, "transcoded_h264.mp4")
                val code = runWithNativeProgress(
                    from = 0.15f,
                    to = 0.80f,
                    stage = "转码为 H.264/AAC",
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                ) {
                    NativeCodec.startSoftware(
                        inputPath = inputFile.absolutePath,
                        outputPath = transcoded.absolutePath,
                        targetMime = "video/avc",
                        width = targetW,
                        height = targetH,
                        bitrate = bitrate,
                        fps = fps,
                        rotation = probe.rotation,
                        durationUs = probe.durationUs.coerceAtLeast(0L),
                        keepAudio = probe.audioCodec != null,
                        container = "mp4",
                        threads = options.threads,
                    )
                }
                if (code == 2 || isCancelled()) throw CancelledException()
                if (code != 0 || !transcoded.exists() || transcoded.length() <= 0L) {
                    throw IOException(NativeCodec.lastError() ?: "MP4 转 H.264 失败")
                }
                runWithNativeProgress(
                    from = 0.80f,
                    to = 0.92f,
                    stage = "生成 m3u8 和分片",
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                ) {
                    remux(transcoded, outDir, segmentSeconds, isCancelled)
                }
                false
            }
            ensureNotCancelled(isCancelled)

            val files = outDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L }
                ?.sortedBy { it.name }
                ?: emptyList()
            if (files.none { it.name == "index.m3u8" }) {
                throw IOException("HLS 转换没有生成 index.m3u8")
            }
            val result = publish(
                context = context,
                files = files,
                baseName = baseName,
                onSaveProgress = { fraction -> onProgress(0.92f + 0.08f * fraction, "保存 m3u8 和分片") },
                isCancelled = isCancelled,
            )
            onProgress(1f, "完成")
            result.copy(
                usedCopy = usedCopy,
                segmentSeconds = segmentSeconds,
                totalBytes = files.sumOf { it.length() },
            )
        } finally {
            runCatching { tokenDir.deleteRecursively() }
        }
    }

    private fun isCopyCompatible(probe: VideoProbe.LocalProbe): Boolean {
        val video = probe.videoCodec.lowercase()
        val audio = probe.audioCodec?.lowercase()
        return probe.rotation == 0 &&
            video in setOf("h264", "hevc") &&
            (audio == null || audio == "aac")
    }

    private fun remux(input: File, outDir: File, segmentSeconds: Int, isCancelled: () -> Boolean) {
        val result = NativeCodec.remuxToHls(input.absolutePath, outDir.absolutePath, segmentSeconds)
        if (result.startsWith("OK")) return
        val message = result.removePrefix("ERROR:").trim()
        if (message == "已取消" || isCancelled()) throw CancelledException()
        throw IOException(message.ifBlank { "m3u8 封装失败" })
    }

    private fun ensureNotCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw CancelledException()
    }

    /**
     * 在 IO 线程执行阻塞式原生调用，同时轮询 NativeCodec.progress() 把进度映射到整体进度区间。
     */
    private suspend fun <T> runWithNativeProgress(
        from: Float,
        to: Float,
        stage: String,
        onProgress: (Float, String) -> Unit,
        isCancelled: () -> Boolean,
        block: () -> T,
    ): T = coroutineScope {
        val job = async(Dispatchers.IO) { block() }
        try {
            onProgress(from, stage)
            while (!job.isCompleted) {
                // 等原生内核先重置进度，避免上一阶段的 100% 短暂映射到这一阶段末尾
                delay(120)
                if (job.isCompleted) break
                if (isCancelled()) NativeCodec.cancel()
                val native = NativeCodec.progress().coerceIn(0f, 1f)
                onProgress(from + (to - from) * native, stage)
                delay(120)
            }
            job.await()
        } catch (t: Throwable) {
            if (!job.isCompleted) NativeCodec.cancel()
            throw t
        }
    }

    private fun recommendedH264Bitrate(width: Int, height: Int, fps: Int): Int {
        val raw = width.toDouble() * height.toDouble() * fps.coerceIn(15, 60) * 0.045
        return raw.toLong().coerceIn(400_000L, 30_000_000L).toInt()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                }
            }
        }
        return name.ifBlank { "video" }
    }

    private fun querySizeBytes(context: Context, uri: Uri): Long {
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) size = cursor.getLong(0)
            }
        }
        if (size <= 0L) {
            size = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()?.takeIf { it > 0L } ?: 0L
        }
        return size
    }

    private fun sanitizeName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trim()
            .take(40)
            .ifBlank { "video" }
    }

    private suspend fun copyInput(
        context: Context,
        uri: Uri,
        dest: File,
        onProgress: (Float, String) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val total = querySizeBytes(context, uri)
        onProgress(0f, "复制 MP4 到临时文件")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("无法打开所选 MP4")
        var copied = 0L
        var lastReport = 0L
        input.use { ins ->
            dest.outputStream().use { outs ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    if (isCancelled()) throw CancelledException()
                    val read = ins.read(buffer)
                    if (read < 0) break
                    outs.write(buffer, 0, read)
                    copied += read
                    val now = System.nanoTime()
                    if (now - lastReport > 120_000_000L) {
                        lastReport = now
                        val fraction = if (total > 0L) {
                            (copied.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
                        } else {
                            0f
                        }
                        onProgress(fraction * 0.12f, "复制 MP4 到临时文件")
                    }
                }
            }
        }
        if (copied <= 0L) throw IOException("所选 MP4 是空文件")
    }

    private suspend fun publish(
        context: Context,
        files: List<File>,
        baseName: String,
        onSaveProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
    ): ExportResult {
        val resolver = context.contentResolver
        val folderName = "${baseName}_hls_${System.currentTimeMillis()}"
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/帧流/$folderName"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val inserted = mutableListOf<Uri>()
        var totalBytes = 0L
        var playlistUri: String? = null
        try {
            for ((index, file) in files.withIndex()) {
                if (isCancelled()) throw CancelledException()
                val mime = mimeForFile(file.name)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values)
                    ?: throw IOException("无法在下载目录创建 ${file.name}")
                inserted.add(uri)
                if (file.name == "index.m3u8") playlistUri = uri.toString()
                val stream = resolver.openOutputStream(uri, "w")
                    ?: throw IOException("无法写入 ${file.name}")
                stream.use { out ->
                    file.inputStream().use { ins -> ins.copyTo(out, 1 shl 20) }
                }
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                totalBytes += file.length()
                onSaveProgress((index + 1).toFloat() / files.size.toFloat())
            }
        } catch (t: Throwable) {
            inserted.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
            if (t is CancelledException) throw t
            if (t is IOException) throw t
            throw IOException("保存 HLS 文件失败：${t.message ?: t.javaClass.simpleName}")
        }
        return ExportResult(
            folderName = folderName,
            saveLocationLabel = "下载 / Download / 帧流 / $folderName",
            fileCount = files.size,
            usedCopy = false,
            segmentSeconds = 0,
            totalBytes = totalBytes,
            playlistUri = playlistUri,
        )
    }

    private fun mimeForFile(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "m3u8" -> "application/vnd.apple.mpegurl"
        "ts" -> "video/mp2t"
        "m4s" -> "video/iso.segment"
        "mp4" -> "video/mp4"
        "aac" -> "audio/aac"
        else -> "application/octet-stream"
    }
}
