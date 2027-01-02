package com.dsh.transcoder.core

/**
 * Rust 转码内核（librust 的 JNI 入口）。
 * start 会阻塞到转码结束，必须放在 IO 线程调用；progress/cancel 可以随时从其它线程调用。
 */
object NativeCodec {
    init {
        System.loadLibrary("transcoder_core")
    }

    /** 返回值：0 成功，1 失败（lastError 取详情），2 已取消 */
    external fun start(
        inputFd: Int,
        outputFd: Int,
        offset: Long,
        length: Long,
        durationUs: Long,
        targetMime: String,
        width: Int,
        height: Int,
        bitrate: Int,
        fps: Int,
        keepAudio: Boolean,
        encoderName: String,
    ): Int

    external fun cancel()

    external fun progress(): Float

    external fun frames(): Long

    external fun lastError(): String?

    /** Rust 内核本次任务每一步的诊断日志 */
    external fun log(): String?

    /** 探测本地媒体（也用于 m3u8 拼接后的中间文件），返回 key=value 文本；失败时以 ERROR: 开头 */
    external fun probeLocalMedia(path: String): String

    /** 提取封面帧：返回 8 字节宽高（小端）+ RGBA 像素 */
    external fun extractCover(path: String, timeUs: Long): ByteArray?

    /** 将 MP4 无损转封装为 HLS（index.m3u8 + segment_*.ts）；返回 OK 或 ERROR:消息 */
    external fun remuxToHls(inputPath: String, outputDir: String, segmentSeconds: Int): String

    /** 无损换封装到 mp4 / matroska / webm；返回 OK 或 ERROR:消息 */
    external fun remuxToContainer(inputPath: String, outputPath: String, container: String): String

    /**
     * 内置 FFmpeg（libsvtav1 等）软件转码。
     * 输入/输出都是普通文件路径；返回 0 成功、1 失败（lastError 取详情）、2 已取消。
     */
    external fun startSoftware(
        inputPath: String,
        outputPath: String,
        targetMime: String,
        width: Int,
        height: Int,
        bitrate: Int,
        fps: Int,
        rotation: Int,
        durationUs: Long,
        keepAudio: Boolean,
        container: String,
        threads: Int,
        audioBitrate: Int = 0,
    ): Int
}
