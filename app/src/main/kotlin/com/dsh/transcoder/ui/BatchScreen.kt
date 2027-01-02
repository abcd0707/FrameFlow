@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.dsh.transcoder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.BatchCenter
import com.dsh.transcoder.core.BatchItem
import com.dsh.transcoder.core.BatchItemStatus
import com.dsh.transcoder.core.ConflictPolicy
import com.dsh.transcoder.core.OutputPrefs
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.ui.theme.TabularNumbers
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop

@Composable
fun BatchScreen(
    customTreeUri: String,
    conflictPolicy: ConflictPolicy,
    onPickMore: () -> Unit,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    onConflictPolicy: (ConflictPolicy) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val batch by BatchCenter.state.collectAsState()
    val barBackdrop = if (LocalUiStyle.current == UiStyle.MOCHI) {
        rememberMochiBackdrop(colors.background)
    } else {
        null
    }
    val running = batch.running
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            FlowTopBar(
                title = "批量压缩",
                onBack = onBack,
                glassBackdrop = barBackdrop,
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceContainerLow.copy(alpha = 0.96f),
                shadowElevation = 8.dp,
            ) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    if (running) {
                        val overall = batch.overallProgress
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "总进度 ${(overall * 100).roundToIntLocal()}%",
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumbers),
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            AppOutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(50),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("取消整批", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { overall.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = colors.primary,
                            trackColor = colors.surfaceContainerHighest,
                        )
                    } else {
                        val totalBytes = batch.items.sumOf { it.sizeBytes }
                        Text(
                            "共 ${batch.items.size} 个视频 · ${formatBytes(totalBytes)}" +
                                (if (batch.finished) " · 成功 ${batch.completedCount} / 失败 ${batch.failedCount}" else ""),
                            style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AppOutlinedButton(
                                onClick = onPickMore,
                                enabled = batch.items.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("添加视频", style = MaterialTheme.typography.labelLarge)
                            }
                            GradientButton(
                                onClick = onStart,
                                enabled = batch.items.isNotEmpty(),
                                modifier = Modifier.weight(1.2f),
                                height = 44.dp,
                            ) {
                                Text(
                                    if (batch.finished) "重新开始" else "开始批量压缩",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .then(if (barBackdrop != null) Modifier.mochiBackdropSource(barBackdrop) else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = colors.surfaceContainerLow,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.ViewModule,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("串行处理 · 保留时间戳", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "按设备推荐参数逐个压缩，单条失败不会影响其他视频；输出文件保留源文件的修改时间。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("保存路径", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (customTreeUri.isNotBlank()) "自定义目录" else "默认：相册 / Movies / 帧流",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppOutlinedButton(
                            onClick = onPickOutputFolder,
                            enabled = !running,
                            shape = RoundedCornerShape(50),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("选择目录", style = MaterialTheme.typography.labelLarge)
                        }
                        if (customTreeUri.isNotBlank()) {
                            AppOutlinedButton(
                                onClick = onClearOutputFolder,
                                enabled = !running,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text("恢复默认", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("同名文件", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ConflictPolicy.entries.forEach { policy ->
                            ChoiceChip(
                                label = policy.label,
                                selected = conflictPolicy == policy,
                                enabled = !running,
                                onClick = { onConflictPolicy(policy) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (batch.items.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Column(
                        Modifier.padding(vertical = 36.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.ViewModule,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("还没有添加视频", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点击下方「添加视频」一次选择多个文件",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            } else {
                batch.items.forEachIndexed { index, item ->
                    BatchItemRow(
                        index = index + 1,
                        item = item,
                        activeProgress = if (batch.currentIndex == index) batch.progress else 0f,
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun BatchItemRow(
    index: Int,
    item: BatchItem,
    activeProgress: Float,
) {
    val colors = MaterialTheme.colorScheme
    val statusText = when (item.status) {
        BatchItemStatus.WAITING -> "等待中"
        BatchItemStatus.RUNNING -> "${(activeProgress * 100).roundToIntLocal()}%"
        BatchItemStatus.SUCCESS -> "完成"
        BatchItemStatus.FAILED -> "失败"
        BatchItemStatus.CANCELED -> "已取消"
        BatchItemStatus.SKIPPED -> "已跳过"
    }
    val statusColor = when (item.status) {
        BatchItemStatus.SUCCESS -> colors.primary
        BatchItemStatus.FAILED -> colors.error
        BatchItemStatus.RUNNING -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (item.status == BatchItemStatus.RUNNING) colors.primary.copy(alpha = 0.5f)
            else colors.outlineVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$index", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        formatBytes(item.sizeBytes) + (item.outputName?.let { " → $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                val icon = when (item.status) {
                    BatchItemStatus.SUCCESS -> Icons.Rounded.CheckCircle
                    BatchItemStatus.FAILED -> Icons.Rounded.ErrorOutline
                    BatchItemStatus.WAITING -> Icons.Rounded.HourglassEmpty
                    else -> null
                }
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = statusColor, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(statusText, style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = statusColor)
            }
            if (item.status == BatchItemStatus.RUNNING) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { activeProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = colors.primary,
                    trackColor = colors.surfaceContainerHighest,
                )
            }
            if (item.error != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    item.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun Float.roundToIntLocal(): Int = kotlin.math.round(this).toInt()
