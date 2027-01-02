package com.dsh.transcoder.core

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

enum class TargetCodec(
    val mime: String,
    val label: String,
    val shortLabel: String,
    val fileToken: String,
) {
    H264("video/avc", "H.264 / AVC", "H.264", "h264"),
    HEVC("video/hevc", "H.265 / HEVC", "H.265", "h265"),
    AV1("video/av01", "AV1", "AV1", "av1"),
    VP9("video/x-vnd.on2.vp9", "VP9", "VP9", "vp9"),
    VP8("video/x-vnd.on2.vp8", "VP8", "VP8", "vp8"),
}

/** 支持的输出封装格式。 */
enum class ContainerFormat(
    val label: String,
    /** FFmpeg 封装器名，传给 Rust 软转码内核 */
    val ffmpegName: String,
    val extension: String,
    val mimeType: String,
    val saveLocationLabel: String,
    val allowedCodecs: List<TargetCodec>,
) {
    MP4(
        "MP4", "mp4", "mp4", "video/mp4", "相册 / Movies / 帧流",
        listOf(TargetCodec.H264, TargetCodec.HEVC, TargetCodec.AV1, TargetCodec.VP9),
    ),
    MKV(
        "MKV", "matroska", "mkv", "video/x-matroska", "下载 / Download / 帧流",
        listOf(TargetCodec.H264, TargetCodec.HEVC, TargetCodec.AV1, TargetCodec.VP9, TargetCodec.VP8),
    ),
    WEBM(
        "WebM", "webm", "webm", "video/webm", "相册 / Movies / 帧流",
        listOf(TargetCodec.AV1, TargetCodec.VP9, TargetCodec.VP8),
    );

    fun supports(codec: TargetCodec): Boolean = codec in allowedCodecs

    /** 当前硬件管线（MediaCodec + MediaMuxer MP4）是否支持该编码。 */
    fun hardwareEligible(codec: TargetCodec): Boolean = when {
        this != MP4 -> false
        codec == TargetCodec.H264 || codec == TargetCodec.HEVC -> true
        // MediaMuxer 的 MP4 封装从 Android 14 才支持 AV1
        codec == TargetCodec.AV1 -> Build.VERSION.SDK_INT >= 34
        else -> false // VP9/VP8 无法通过 MediaMuxer 写入带 AAC 的 MP4
    }
}

enum class ResolutionOption(val shortSide: Int, val label: String) {
    ORIGINAL(0, "原画"),
    P1080(1080, "1080p"),
    P720(720, "720p"),
    P480(480, "480p"),
}

enum class Preset(val title: String, val bitrateFactor: Float) {
    COMPAT("兼容优先", 1.0f),
    SMALL("体积优先", 0.72f),
    QUALITY("画质优先", 1.25f),
}

class EncoderSupport(
    private val candidates: Map<TargetCodec, List<Candidate>>,
) {
    data class Candidate(
        val name: String,
        val hardware: Boolean,
        val surfaceAdvertised: Boolean,
        val video: MediaCodecInfo.VideoCapabilities?,
        val colorFormats: List<Int>,
        val bitrateMin: Int,
        val bitrateMax: Int,
    )

    data class Choice(
        val name: String,
        val hardware: Boolean,
        val fpsHint: Int,
        val minBitrate: Int,
        val maxBitrate: Int,
    )

    private val cache = HashMap<String, Choice?>()

    private fun fpsCandidates(sourceFps: Float): List<Int> {
        val s = sourceFps.roundToInt().coerceIn(1, 120)
        return listOf(s, 60, 50, 30, 25, 24, 15, 10).distinct().filter { it in 1..s }
    }

    /** 为某个编码器挑一个真正支持该尺寸/帧率的实现，并给出可用的帧率提示和码率范围。 */
    fun pick(codec: TargetCodec, width: Int, height: Int, sourceFps: Float): Choice? {
        val key = "any|${codec.mime}|${width}x${height}|${sourceFps.roundToInt()}"
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val result = computePick(codec, width, height, sourceFps, hardwareOnly = false)
        synchronized(cache) { cache[key] = result }
        return result
    }

    /** 只从硬件编码器里挑，且必须支持 Surface 输入（硬件管线要用 Surface）。 */
    fun pickHardware(codec: TargetCodec, width: Int, height: Int, sourceFps: Float): Choice? {
        val key = "hw|${codec.mime}|${width}x${height}|${sourceFps.roundToInt()}"
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val result = computePick(codec, width, height, sourceFps, hardwareOnly = true)
        synchronized(cache) { cache[key] = result }
        return result
    }

    private fun computePick(
        codec: TargetCodec,
        width: Int,
        height: Int,
        sourceFps: Float,
        hardwareOnly: Boolean,
    ): Choice? {
        val list = candidates[codec].orEmpty()
            .filter { !hardwareOnly || (it.hardware && it.surfaceAdvertised) }
            .sortedWith(
            compareByDescending<Candidate> { it.surfaceAdvertised }
                .thenByDescending { it.hardware },
            )
        for (c in list) {
            val vc = c.video
            if (vc == null) {
                return Choice(
                    name = c.name,
                    hardware = c.hardware,
                    fpsHint = sourceFps.roundToInt().coerceIn(15, 60),
                    minBitrate = c.bitrateMin,
                    maxBitrate = c.bitrateMax,
                )
            }
            for (fps in fpsCandidates(sourceFps)) {
                val supported = runCatching {
                    vc.areSizeAndRateSupported(width, height, fps.toDouble())
                }.getOrDefault(false)
                if (supported) {
                    return Choice(
                        name = c.name,
                        hardware = c.hardware,
                        fpsHint = fps,
                        minBitrate = c.bitrateMin,
                        maxBitrate = c.bitrateMax,
                    )
                }
            }
        }
        return null
    }

    fun supports(codec: TargetCodec, width: Int, height: Int, sourceFps: Float): Boolean =
        pick(codec, width, height, sourceFps) != null

    fun hasAny(codec: TargetCodec): Boolean = candidates[codec].orEmpty().isNotEmpty()

    fun isAvailable(codec: TargetCodec): Boolean = hasAny(codec)

    fun isHardware(codec: TargetCodec): Boolean = candidates[codec].orEmpty().any { it.hardware }

    fun firstAvailable(prefer: List<TargetCodec>): TargetCodec =
        prefer.firstOrNull { hasAny(it) } ?: TargetCodec.entries.firstOrNull { hasAny(it) }
            ?: TargetCodec.H264

    /** 给“错误日志”用的编码器能力清单。 */
    fun describe(): String = buildString {
        appendLine("编码器能力诊断（MediaCodecList）：")
        for (codec in TargetCodec.entries) {
            appendLine("[${codec.label}  ${codec.mime}]")
            val list = candidates[codec].orEmpty()
            if (list.isEmpty()) {
                appendLine("  （没有注册的编码器）")
                continue
            }
            for (c in list) {
                appendLine(
                    "  - ${c.name} | ${if (c.hardware) "硬件" else "软件"} | Surface=${if (c.surfaceAdvertised) "是" else "否"} | " +
                        "colorFormats=${c.colorFormats.joinToString(",") { "0x" + it.toString(16) }} | " +
                        "码率=${c.bitrateMin}..${c.bitrateMax}"
                )
                val vc = c.video
                if (vc == null) {
                    appendLine("    （无 VideoCapabilities）")
                    continue
                }
                val widths = runCatching { "${vc.supportedWidths.lower}..${vc.supportedWidths.upper}" }.getOrDefault("?")
                val heights = runCatching { "${vc.supportedHeights.lower}..${vc.supportedHeights.upper}" }.getOrDefault("?")
                val frameRates = runCatching {
                    "${vc.supportedFrameRates.lower}..${vc.supportedFrameRates.upper}"
                }.getOrDefault("?")
                val align = runCatching { "${vc.widthAlignment}x${vc.heightAlignment}" }.getOrDefault("?")
                val bitrates = runCatching {
                    "${vc.bitrateRange.lower}..${vc.bitrateRange.upper}"
                }.getOrDefault("?")
                appendLine("    宽=$widths 高=$heights 对齐=$align 帧率=$frameRates 码率=$bitrates")
                val probes = listOf(
                    3840 to 2160, 1920 to 1080, 1080 to 1920,
                    1280 to 720, 720 to 1280, 854 to 480, 480 to 854,
                )
                appendLine(
                    "    尺寸/帧率支持：" + probes.joinToString("  ") { (w, h) ->
                        val ok = runCatching {
                            vc.areSizeAndRateSupported(w, h, 30.0)
                        }.getOrDefault(false)
                        "${w}x$h@30=${if (ok) "是" else "否"}"
                    }
                )
            }
        }
    }
}

data class VideoInfo(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val videoMime: String,
    val videoLabel: String,
    val audioMime: String?,
    val audioLabel: String?,
    /** 源音频轨码率（bps）；0 表示探测不到 */
    val audioBitrate: Int = 0,
    val fps: Float,
    val bitrate: Int,
    /** 来自 m3u8 文件夹，本地输入是已拼接好的分片文件 */
    val isHls: Boolean = false,
    /** m3u8 文件夹流程中，FFmpeg 实际读取的本地拼接文件路径 */
    val localInputPath: String? = null,
) {
    val displayWidth: Int get() = if (rotation == 90 || rotation == 270) height else width
    val displayHeight: Int get() = if (rotation == 90 || rotation == 270) width else height
    val shortSide: Int get() = min(displayWidth, displayHeight)
    val hasAudio: Boolean get() = audioMime != null
    val audioCanCopy: Boolean get() = audioMime == "audio/mp4a-latm"
    val durationSeconds: Double get() = durationMs / 1000.0
}

object VideoProbe {

    fun probe(context: Context, uri: Uri): VideoInfo {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
        var sizeBytes = 0L

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { displayName = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }
        if (sizeBytes <= 0) {
            sizeBytes = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()?.takeIf { it > 0 } ?: 0L
        }

        var videoMime: String? = null
        var audioMime: String? = null
        var audioBitrate = 0
        var width = 0
        var height = 0
        var rotation = 0
        var fps = 30f
        var bitrate = 0
        var durationUs = 0L

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = runCatching { extractor.getTrackFormat(i) }.getOrNull() ?: continue
                val mime = runCatching { format.getString(MediaFormat.KEY_MIME) }.getOrNull() ?: continue
                runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrNull()
                    ?.let { if (it > durationUs) durationUs = it }

                if (mime.startsWith("video/") && videoMime == null) {
                    videoMime = mime
                    width = fmtInt(format, MediaFormat.KEY_WIDTH) ?: 0
                    height = fmtInt(format, MediaFormat.KEY_HEIGHT) ?: 0
                    rotation = fmtInt(format, "rotation-degrees") ?: 0
                    fps = fmtFloat(format, MediaFormat.KEY_FRAME_RATE) ?: 30f
                    bitrate = fmtInt(format, MediaFormat.KEY_BIT_RATE) ?: 0
                } else if (mime.startsWith("audio/") && audioMime == null) {
                    audioMime = mime
                    audioBitrate = fmtInt(format, MediaFormat.KEY_BIT_RATE) ?: 0
                }
            }
        } finally {
            runCatching { extractor.release() }
        }

        if (videoMime == null) {
            throw IllegalArgumentException("这个文件里没有视频画面")
        }

        var durationMs = durationUs / 1000L
        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            if (durationMs <= 0) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.let { durationMs = it }
            }
            if (width <= 0 || height <= 0) {
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever?.release() }
        }

        if (width <= 0 || height <= 0) throw IllegalArgumentException("读不到视频分辨率")
        rotation = ((rotation % 360) + 360) % 360
        if (fps <= 1f || fps > 240f || fps.isNaN()) fps = 30f

        val mime = videoMime ?: "video/avc"
        return VideoInfo(
            uri = uri,
            name = displayName,
            sizeBytes = sizeBytes,
            durationMs = durationMs.coerceAtLeast(0),
            width = width,
            height = height,
            rotation = rotation,
            videoMime = mime,
            videoLabel = videoCodecLabel(mime),
            audioMime = audioMime,
            audioLabel = audioCodecLabel(audioMime),
            audioBitrate = audioBitrate,
            fps = fps,
            bitrate = bitrate,
        )
    }

    fun queryEncoders(): EncoderSupport {
        val infos = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList()
        }.getOrDefault(emptyList())
        val candidates = mutableMapOf<TargetCodec, List<EncoderSupport.Candidate>>()
        for (codec in TargetCodec.entries) {
            val list = infos.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(codec.mime, ignoreCase = true) }
            }.map { info ->
                val caps = runCatching { info.getCapabilitiesForType(codec.mime) }.getOrNull()
                val colorFormats = runCatching {
                    caps?.colorFormats?.toList() ?: emptyList()
                }.getOrDefault(emptyList())
                val video = runCatching { caps?.videoCapabilities }.getOrNull()
                val bitrateMin = runCatching { video?.bitrateRange?.lower }.getOrNull() ?: 1
                val bitrateMax = runCatching { video?.bitrateRange?.upper }.getOrNull() ?: Int.MAX_VALUE
                val surface = colorFormats.isEmpty() ||
                    colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                EncoderSupport.Candidate(
                    name = info.name,
                    hardware = runCatching { info.isHardwareAccelerated }.getOrDefault(false),
                    surfaceAdvertised = surface,
                    video = video,
                    colorFormats = colorFormats,
                    bitrateMin = bitrateMin,
                    bitrateMax = bitrateMax,
                )
            }
            candidates[codec] = list
        }
        return EncoderSupport(candidates)
    }

    fun loadThumbnail(context: Context, uri: Uri): ImageBitmap? {
        var retriever: MediaMetadataRetriever? = null
        return try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: return null
            val maxWidth = 720
            if (frame.width > maxWidth) {
                val h = (frame.height * maxWidth / frame.width).coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(frame, maxWidth, h, true)
                if (scaled !== frame) frame.recycle()
                scaled.asImageBitmap()
            } else {
                frame.asImageBitmap()
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever?.release() }
        }
    }

    data class LocalProbe(
        val durationUs: Long,
        val width: Int,
        val height: Int,
        val rotation: Int,
        val fps: Float,
        val bitrate: Long,
        val videoCodec: String,
        val audioCodec: String?,
    )

    /** 使用 Rust/FFmpeg 探测本地文件（m3u8 拼接后的中间文件）。 */
    fun probeLocal(path: String): LocalProbe {
        val text = NativeCodec.probeLocalMedia(path)
        if (text.startsWith("ERROR:")) {
            throw IOException(text.removePrefix("ERROR:").trim().ifBlank { "无法读取视频信息" })
        }
        val values = HashMap<String, String>()
        text.lineSequence().forEach { line ->
            val index = line.indexOf('=')
            if (index > 0) values[line.substring(0, index)] = line.substring(index + 1)
        }
        val width = values["width"]?.toIntOrNull() ?: 0
        val height = values["height"]?.toIntOrNull() ?: 0
        if (width <= 0 || height <= 0) throw IOException("无法读取视频画面尺寸")
        val videoCodec = values["videoCodec"].orEmpty().ifBlank { "unknown" }
        val audioCodec = values["audioCodec"].orEmpty().ifBlank { null }
        return LocalProbe(
            durationUs = values["durationUs"]?.toLongOrNull() ?: 0L,
            width = width,
            height = height,
            rotation = values["rotation"]?.toIntOrNull() ?: 0,
            fps = values["fps"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 30f,
            bitrate = values["bitrate"]?.toLongOrNull() ?: 0L,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
        )
    }

    /** 提取本地文件的封面帧（Rust 返回 8 字节宽高 + RGBA 像素）。 */
    fun extractLocalCover(path: String, nearUs: Long): ImageBitmap? {
        return try {
            val bytes = NativeCodec.extractCover(path, nearUs) ?: return null
            if (bytes.size < 8) return null
            val width = (bytes[0].toInt() and 0xFF) or
                ((bytes[1].toInt() and 0xFF) shl 8) or
                ((bytes[2].toInt() and 0xFF) shl 16) or
                ((bytes[3].toInt() and 0xFF) shl 24)
            val height = (bytes[4].toInt() and 0xFF) or
                ((bytes[5].toInt() and 0xFF) shl 8) or
                ((bytes[6].toInt() and 0xFF) shl 16) or
                ((bytes[7].toInt() and 0xFF) shl 24)
            if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return null
            val count = width * height
            if (bytes.size < 8 + count * 4) return null
            val pixels = IntArray(count)
            var offset = 8
            for (i in 0 until count) {
                val r = bytes[offset].toInt() and 0xFF
                val g = bytes[offset + 1].toInt() and 0xFF
                val b = bytes[offset + 2].toInt() and 0xFF
                val a = bytes[offset + 3].toInt() and 0xFF
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                offset += 4
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }

    fun videoMimeForCodec(codec: String): String = when (codec.lowercase()) {
        "h264" -> "video/avc"
        "hevc" -> "video/hevc"
        "av1" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"
        "vp8" -> "video/x-vnd.on2.vp8"
        "mpeg4" -> "video/mp4v-es"
        "mpeg2video" -> "video/mpeg2"
        "h263" -> "video/3gpp"
        else -> "video/x-${codec.lowercase()}"
    }

    fun videoLabelForCodec(codec: String): String = when (codec.lowercase()) {
        "h264" -> "H.264"
        "hevc" -> "H.265"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "vp8" -> "VP8"
        "mpeg4" -> "MPEG-4"
        "mpeg2video" -> "MPEG-2"
        "h263" -> "H.263"
        else -> codec.uppercase()
    }

    fun audioMimeForCodec(codec: String): String = when (codec.lowercase()) {
        "aac", "aac_latm" -> "audio/mp4a-latm"
        "opus" -> "audio/opus"
        "mp3" -> "audio/mpeg"
        "vorbis" -> "audio/vorbis"
        "ac3" -> "audio/ac3"
        "eac3" -> "audio/eac3"
        "flac" -> "audio/flac"
        else -> "audio/${codec.lowercase()}"
    }

    fun audioLabelForCodec(codec: String): String = when (codec.lowercase()) {
        "aac" -> "AAC"
        "aac_latm" -> "AAC-LATM"
        "opus" -> "Opus"
        "mp3" -> "MP3"
        "vorbis" -> "Vorbis"
        "ac3" -> "AC-3"
        "eac3" -> "E-AC-3"
        "flac" -> "FLAC"
        "pcm_s16le" -> "PCM"
        else -> codec.uppercase()
    }

    fun videoCodecLabel(mime: String?): String = when (mime?.lowercase()) {
        "video/avc" -> "H.264"
        "video/hevc" -> "H.265"
        "video/av01" -> "AV1"
        "video/vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/mp4v-es" -> "MPEG-4"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/dolby-vision" -> "Dolby Vision"
        null -> "未知"
        else -> mime.substringAfter('/').uppercase()
    }

    fun audioCodecLabel(mime: String?): String? = when (mime?.lowercase()) {
        null -> null
        "audio/mp4a-latm" -> "AAC"
        "audio/opus" -> "Opus"
        "audio/mpeg" -> "MP3"
        "audio/vorbis" -> "Vorbis"
        "audio/ac3" -> "AC-3"
        "audio/eac3" -> "E-AC-3"
        "audio/flac" -> "FLAC"
        "audio/raw" -> "PCM"
        else -> mime.substringAfter('/').uppercase()
    }

    fun targetDims(info: VideoInfo, shortSide: Int): Pair<Int, Int> {
        // 目标尺寸按「显示方向」计算：输出画面已经由内核旋转成正常方向。
        val evenW = (info.displayWidth and 1.inv()).coerceAtLeast(2)
        val evenH = (info.displayHeight and 1.inv()).coerceAtLeast(2)
        if (shortSide <= 0) return evenW to evenH
        val srcShort = min(evenW, evenH)
        if (shortSide >= srcShort) return evenW to evenH
        val scale = shortSide.toDouble() / srcShort
        var w = (evenW * scale).roundToInt() and 1.inv()
        var h = (evenH * scale).roundToInt() and 1.inv()
        if (w < 2) w = 2
        if (h < 2) h = 2
        return w to h
    }

    fun targetDisplayDims(info: VideoInfo, shortSide: Int): Pair<Int, Int> {
        return targetDims(info, shortSide)
    }

    fun displayDimsOf(w: Int, h: Int, rotation: Int): Pair<Int, Int> =
        w to h

    fun targetShortSide(info: VideoInfo, shortSide: Int): Int {
        val src = info.shortSide.coerceAtLeast(2)
        return if (shortSide <= 0) src else min(shortSide, src)
    }

    fun recommendedBitrate(info: VideoInfo, codec: TargetCodec, shortSide: Int): Int {
        val (w, h) = targetDims(info, shortSide)
        val fps = info.fps.coerceIn(15f, 60f).toDouble()
        val bpp = when (codec) {
            TargetCodec.H264 -> 0.045
            TargetCodec.HEVC -> 0.034
            TargetCodec.AV1 -> 0.028
            TargetCodec.VP9 -> 0.034
            TargetCodec.VP8 -> 0.070
        }
        val raw = (w.toDouble() * h.toDouble() * fps * bpp).toLong()
        return raw.coerceIn(400_000L, 30_000_000L).toInt()
    }

    fun estimatedOutputBytes(
        bitrateBps: Int,
        keepAudio: Boolean,
        durationMs: Long,
    ): Long {
        if (durationMs <= 0) return 0
        val audioBps = if (keepAudio) 128_000L else 0L
        val totalBps = bitrateBps.toLong() + audioBps
        return (totalBps * durationMs / 1000.0 / 8.0 * 1.015).toLong()
    }

    fun suggestedOutputName(
        info: VideoInfo,
        codec: TargetCodec,
        shortSide: Int,
        extension: String = "mp4",
    ): String {
        val base = info.name.substringBeforeLast('.').ifBlank { info.name }
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trim()
            .take(48)
            .ifBlank { "video" }
        val target = targetShortSide(info, shortSide)
        return "${base}_${codec.fileToken}_${target}p.$extension"
    }

    private fun fmtInt(format: MediaFormat, key: String): Int? =
        runCatching { format.getInteger(key) }.getOrNull()

    private fun fmtFloat(format: MediaFormat, key: String): Float? =
        runCatching { format.getFloat(key) }.getOrNull()
            ?: runCatching { format.getInteger(key).toFloat() }.getOrNull()
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return if (mb >= 100) String.format("%.0f MB", mb) else String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}

fun formatDuration(ms: Long): String {
    val total = (ms.coerceAtLeast(0) + 500) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

fun formatBitrate(bps: Int): String {
    val kbps = bps / 1000.0
    return if (kbps >= 1000) String.format("%.1f Mbps", kbps / 1000.0) else String.format("%.0f kbps", kbps)
}

fun formatFps(fps: Float): String = when {
    fps.isNaN() || fps <= 0f -> "--"
    kotlin.math.abs(fps - kotlin.math.round(fps)) < 0.05f -> "${fps.roundToInt()} fps"
    else -> String.format("%.2f fps", fps)
}
