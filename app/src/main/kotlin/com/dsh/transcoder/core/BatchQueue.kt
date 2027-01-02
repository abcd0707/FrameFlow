package com.dsh.transcoder.core

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

enum class BatchItemStatus { WAITING, RUNNING, SUCCESS, FAILED, CANCELED, SKIPPED }

data class BatchItem(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    /** 预先查询到的最后修改时间（ms），用于保留时间戳 */
    val modifiedMs: Long = 0L,
    val status: BatchItemStatus = BatchItemStatus.WAITING,
    val error: String? = null,
    val outputName: String? = null,
    val request: JobRequest? = null,
)

data class BatchState(
    val running: Boolean = false,
    val items: List<BatchItem> = emptyList(),
    val currentIndex: Int = -1,
    val progress: Float = 0f,
    val finished: Boolean = false,
) {
    val total: Int get() = items.size
    val completedCount: Int get() = items.count {
        it.status == BatchItemStatus.SUCCESS || it.status == BatchItemStatus.SKIPPED
    }
    val failedCount: Int get() = items.count { it.status == BatchItemStatus.FAILED }
    val overallProgress: Float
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
