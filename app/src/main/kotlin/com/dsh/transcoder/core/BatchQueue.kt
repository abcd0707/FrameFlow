package com.dsh.transcoder.core

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

enum class BatchItemStatus { WAITING, RUNNING, SUCCESS, FAILED, CANCELED, SKIPPED }

/** 批量压缩的统一参数：编码、码率、引擎、全速开关。 */
data class BatchOptions(
    val codec: TargetCodec = TargetCodec.H264,
    val container: ContainerFormat = ContainerFormat.MP4,
    val bitrateBps: Int = 0,
    val autoBitrate: Boolean = true,
    val preferHardware: Boolean = true,
    val fullSpeed: Boolean = false,
    /** 是否保留音频；false 表示输出无声视频 */
    val keepAudio: Boolean = true,
    /** 音频目标码率（bps）；0 表示默认 128 kbps，仅软件转码生效 */
    val audioBitrateBps: Int = 0,
)

data class BatchItem(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    /** 预先查询到的最后修改时间（ms），用于保留时间戳 */
    val modifiedMs: Long = 0L,
    /** 探测到的源视频信息，用于切换批量参数时重新生成任务 */
    val info: VideoInfo? = null,
    val status: BatchItemStatus = BatchItemStatus.WAITING,
    val error: String? = null,
    val outputName: String? = null,
    val request: JobRequest? = null,
)

data class BatchState(
    val running: Boolean = false,
    /** 批量任务是否已启动（用于在 ProgressScreen 中显示批次进度） */
    val active: Boolean = false,
    val items: List<BatchItem> = emptyList(),
    val currentIndex: Int = -1,
    val progress: Float = 0f,
    val finished: Boolean = false,
    val options: BatchOptions = BatchOptions(),
) {
    val total: Int get() = items.size
    val completedCount: Int get() = items.count {
        it.status == BatchItemStatus.SUCCESS || it.status == BatchItemStatus.SKIPPED
    }
    val failedCount: Int get() = items.count { it.status == BatchItemStatus.FAILED }
    val overallProgress: Float
        get() = if (total == 0) 0f else (completedCount + if (running) progress else 0f) / total
    /** 批量转码时供 ProgressScreen 使用的一步到位的总进度 */
    val displayProgress: Float
        get() = if (total == 0) 0f else (completedCount + if (running) progress else 0f) / total
}

/** 批次队列状态：Service 与批量页面共用，单进程内有效。 */
object BatchCenter {
    val state = MutableStateFlow(BatchState())

    /** Service 在收到 ACTION_START_BATCH 时读取一次队列并置空，避免重复消费。 */
    @Volatile
    var pendingRequests: List<JobRequest> = emptyList()

    /** 由 Service 设置，页面调用以取消整个批次。 */
    @Volatile
    var batchCancelling: Boolean = false

    fun reset() {
        state.value = BatchState()
        pendingRequests = emptyList()
        batchCancelling = false
    }

    fun cancelBatch() {
        batchCancelling = true
        TranscodeCenter.cancel()
    }
}
