package com.dsh.transcoder.core

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

enum class Phase { IDLE, RUNNING, SUCCESS, FAILED, CANCELED }

/** 任务类型：普通转码、无损换封装，或 MP4 → m3u8（HLS）转换。 */
enum class JobKind { TRANSCODE, REMUX, HLS_EXPORT }

data class JobRequest(
    val inputUri: Uri,
    /** m3u8 文件夹任务：已拼接好的本地输入文件路径（为空表示按 inputUri 读取） */
    val localInputPath: String = "",
    val inputName: String,
    val inputSizeBytes: Long,
    val durationMs: Long,
    val sourceMime: String,
    val sourceLabel: String,
    val rotation: Int,
    val fps: Float,
    val targetMime: String,
    val targetLabel: String,
    val containerFormat: String = "mp4",
    val containerLabel: String = "MP4",
    val outputMime: String = "video/mp4",
    val saveLocationLabel: String = "相册 / Movies / 帧流",
    val targetWidth: Int,
    val targetHeight: Int,
    val bitrate: Int,
    val keepAudio: Boolean,
    val outputName: String,
    val encoderName: String = "",
    val encoderFps: Int = fps.roundToInt().coerceIn(15, 60),
    val softwareEngine: Boolean = false,
    val kind: JobKind = JobKind.TRANSCODE,
    /** MP4 → m3u8 的 HLS 分片时长（秒） */
    val hlsSegmentSeconds: Int = 4,
    /** MP4 → m3u8 是否强制重新编码为 H.264/AAC */
    val hlsForceTranscode: Boolean = false,
    /** 软件编码线程数；0 表示交给内核自动选择 */
    val threads: Int = 0,
    /** 音频目标码率（bps）；0 表示使用默认 128 kbps，仅软件编码时生效 */
    val audioBitrateBps: Int = 0,
    /** 输出文件的修改时间（ms，Unix epoch）；0 表示使用当前时间 */
    val sourceModifiedMs: Long = 0L,
    /** 自定义输出目录的 SAF tree URI；空表示沿用默认相册目录 */
    val outputTreeUri: String = "",
    /** 同名冲突策略：RENAME / OVERWRITE / SKIP */
    val conflictPolicy: String = "RENAME",
) {
    /** 例：1920×1080 → H.264 · 2.8 Mbps */
    fun summaryLine(): String {
        if (kind == JobKind.HLS_EXPORT) {
            val mode = if (hlsForceTranscode) "重编码 H.264/AAC" else "逐流复制优先"
            return "${targetWidth}×${targetHeight} → m3u8 · $mode · ${hlsSegmentSeconds} 秒分片"
        }
        if (kind == JobKind.REMUX) {
            return "${targetWidth}×${targetHeight} → 无损转换 · $containerLabel"
        }
        val engine = if (softwareEngine) "软件" else "硬件"
        return "${targetWidth}×${targetHeight} → $targetLabel · ${formatBitrate(bitrate)} · $engine · $containerLabel"
    }

    fun detailLine(): String = buildString {
        append(if (keepAudio) "保留原音" else "移除音频")
        append(" · ")
        append(formatFps(fps))
    }
}

data class TranscodeState(
    val phase: Phase = Phase.IDLE,
    val progress: Float = 0f,
    val speedFps: Float = 0f,
    val elapsedMs: Long = 0,
    val etaSeconds: Long? = null,
    val cancelling: Boolean = false,
    val error: String? = null,
    val outputUri: Uri? = null,
    val outputName: String? = null,
    val outputSize: Long = 0,
    val summary: String = "",
    val request: JobRequest? = null,
    val log: String = "",
)

/** 单进程内的任务状态，Activity 与 Service 共用。 */
object TranscodeCenter {
    val state = MutableStateFlow(TranscodeState())

    @Volatile
    var lastRequest: JobRequest? = null

    /** 选视频时采集的编码器能力清单，附在错误日志里 */
    @Volatile
    var codecDiagnostics: String = ""

    fun reset() {
        state.value = TranscodeState()
    }

    fun cancel() {
        NativeCodec.cancel()
        val cur = state.value
        if (cur.phase == Phase.RUNNING) {
            state.value = cur.copy(cancelling = true)
        }
    }
}
