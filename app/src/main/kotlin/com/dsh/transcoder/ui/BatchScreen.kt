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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import com.dsh.transcoder.core.BatchOptions
import com.dsh.transcoder.core.ConflictPolicy
import com.dsh.transcoder.core.ContainerFormat
import com.dsh.transcoder.core.TargetCodec
import com.dsh.transcoder.core.formatBitrate
import com.dsh.transcoder.core.formatBytes
import com.dsh.transcoder.ui.theme.TabularNumbers
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import kotlin.math.roundToInt

@Composable
fun BatchScreen(
    customTreeUri: String,
    conflictPolicy: ConflictPolicy,
    onPickMore: () -> Unit,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    onConflictPolicy: (ConflictPolicy) -> Unit,
    onOptionsChange: (BatchOptions) -> Unit,
    onRemoveItem: (String) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val batch by BatchCenter.state.collectAsState()
    val options = batch.options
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
                                "总进度 ${(overall * 100).roundToInt()}%",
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
            BatchParamsCard(
                options = options,
                items = batch.items,
                running = running,
                onChange = onOptionsChange,
                customTreeUri = customTreeUri,
                onPickOutputFolder = onPickOutputFolder,
                onClearOutputFolder = onClearOutputFolder,
                conflictPolicy = conflictPolicy,
                onConflictPolicy = onConflictPolicy,
            )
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
                            Icons.Rounded.Memory,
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
                        canRemove = !running,
                        onRemove = { onRemoveItem(item.id) },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun BatchParamsCard(
    options: BatchOptions,
    items: List<BatchItem>,
    running: Boolean,
    onChange: (BatchOptions) -> Unit,
    customTreeUri: String,
    onPickOutputFolder: () -> Unit,
    onClearOutputFolder: () -> Unit,
    conflictPolicy: ConflictPolicy,
    onConflictPolicy: (ConflictPolicy) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val encoders = com.dsh.transcoder.core.VideoProbe.queryEncoders()
    val hwCount = items.count { item ->
        val info = item.info ?: return@count false
        options.container.hardwareEligible(options.codec) &&
            AppModel.hardwareResolutions(info, encoders, options.codec, options.container).isNotEmpty()
    }
    val allHwAvailable = items.isNotEmpty() && hwCount == items.size
    val anyHwAvailable = hwCount > 0
    val activeEngine = if (options.preferHardware && anyHwAvailable) Engine.HARDWARE else Engine.SOFTWARE
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("批量参数（对所有视频生效）", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                "串行处理 · 保留源文件修改时间 · 硬件不支持的视频会自动改用软件",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))

            Text("编码格式", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TargetCodec.entries.forEach { codec ->
                    ChoiceChip(
                        label = codec.shortLabel,
                        selected = options.codec == codec,
                        enabled = !running && options.container.supports(codec),
                        onClick = {
                            val container = if (!options.container.supports(codec)) ContainerFormat.MP4 else options.container
                            onChange(options.copy(codec = codec, container = container))
                        },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("封装格式", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ContainerFormat.entries.forEach { container ->
                    ChoiceChip(
                        label = container.label,
                        selected = options.container == container,
                        enabled = !running && container.supports(options.codec),
                        onClick = { onChange(options.copy(container = container)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            Text("编码引擎", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip(
                    label = if (allHwAvailable) "硬件编码（支持）" else if (anyHwAvailable) "硬件优先（部分支持）" else "硬件编码（不可用）",
                    selected = options.preferHardware && anyHwAvailable,
                    enabled = !running && anyHwAvailable,
                    onClick = { onChange(options.copy(preferHardware = true)) },
                    modifier = Modifier.weight(1f),
                )
                ChoiceChip(
                    label = "软件编码",
                    selected = !options.preferHardware || !anyHwAvailable,
                    enabled = !running,
                    onClick = { onChange(options.copy(preferHardware = false)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    !options.container.hardwareEligible(options.codec) ->
                        "当前封装与编码组合只能使用软件编码"
                    !anyHwAvailable ->
                        "所选视频中没有可用硬件编码路径，将全部使用软件编码"
                    !allHwAvailable ->
                        "$hwCount/${items.size} 个视频支持硬件编码，其余自动使用软件编码"
                    else -> "硬件编码由 MediaCodec 处理；软件编码使用内置 FFmpeg"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("全速转码（软转码时）", style = MaterialTheme.typography.labelLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                AppSwitch(
                    checked = options.fullSpeed,
                    onCheckedChange = { onChange(options.copy(fullSpeed = it)) },
                    enabled = !running,
                )
            }
            if (options.fullSpeed) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "软件编码将使用 CPU 全部核心，不考虑设备档位与温控；耗电和发热会明显增加。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            Spacer(Modifier.height(14.dp))

            Text("音频", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip(
                    label = "保留音频",
                    selected = options.keepAudio,
                    enabled = !running,
                    onClick = { onChange(options.copy(keepAudio = true)) },
                    modifier = Modifier.weight(1f),
                )
                ChoiceChip(
                    label = "移除音频",
                    selected = !options.keepAudio,
                    enabled = !running,
                    onClick = { onChange(options.copy(keepAudio = false)) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (options.keepAudio) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "音频码率（默认沿用源音频码率，软件编码时生效）",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0, 96_000, 128_000, 192_000, 256_000, 320_000).forEach { bps ->
                        ChoiceChip(
                            label = if (bps == 0) "默认（源）" else "${bps / 1000}k",
                            selected = options.audioBitrateBps == bps,
                            enabled = !running && activeEngine == Engine.SOFTWARE,
                            onClick = { onChange(options.copy(audioBitrateBps = bps)) },
                        )
                    }
                }
                if (activeEngine != Engine.SOFTWARE) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "硬件编码会直接复制原音轨，音频码率设置仅对软件编码的视频生效",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("视频码率", style = MaterialTheme.typography.labelLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                Text(
                    if (options.autoBitrate) "自动" else formatBitrate(options.bitrateBps),
                    style = MaterialTheme.typography.titleSmall.merge(TabularNumbers),
                    color = colors.primary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip(
                    label = "自动（按源推荐）",
                    selected = options.autoBitrate,
                    enabled = !running,
                    onClick = { onChange(options.copy(autoBitrate = true)) },
                )
                ChoiceChip(
                    label = "手动",
                    selected = !options.autoBitrate,
                    enabled = !running,
                    onClick = {
                        val suggested = items.firstOrNull()?.info?.let {
                            com.dsh.transcoder.core.VideoProbe.recommendedBitrate(it, options.codec, 0)
                        } ?: 2_000_000
                        onChange(
                            options.copy(
                                autoBitrate = false,
                                bitrateBps = if (options.bitrateBps > 0) options.bitrateBps else suggested,
                            ),
                        )
                    },
                )
            }
            if (!options.autoBitrate) {
                Spacer(Modifier.height(4.dp))
                val lo = 0.4f
                val hi = 20f
                AppSlider(
                    value = (options.bitrateBps / 1_000_000f).coerceIn(lo, hi),
                    onValueChange = { mbps ->
                        onChange(options.copy(bitrateBps = (mbps * 10).roundToInt() * 100_000))
                    },
                    valueRange = lo..hi,
                    enabled = !running,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.surfaceContainerHighest,
                    ),
                )
                Text(
                    "手动码率会在每条视频的编码器允许范围内自动校正；引擎：${if (activeEngine == Engine.HARDWARE) "硬件优先" else "软件"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))

            Text("保存与时间戳", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                if (customTreeUri.isNotBlank()) "自定义目录 · 保留源文件修改时间" else "默认：相册 / Movies / 帧流 · 保留源文件修改时间",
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
}

@Composable
private fun BatchItemRow(
    index: Int,
    item: BatchItem,
    activeProgress: Float,
    canRemove: Boolean,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val statusText = when (item.status) {
        BatchItemStatus.WAITING -> "等待中"
        BatchItemStatus.RUNNING -> "${(activeProgress * 100).roundToInt()}%"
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
                    val detail = buildString {
                        append(formatBytes(item.sizeBytes))
                        item.request?.let { r ->
                            append(" · ${r.targetLabel} ")
                            if (!r.softwareEngine) append("· 硬件")
                            else append("· 软件${if (r.threads >= 16) "全速" else ""}")
                            append(" · ${formatBitrate(r.bitrate)}")
                        }
                        item.outputName?.let { append(" → $it") }
                    }
                    Text(
                        detail,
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
                if (canRemove) {
                    Spacer(Modifier.width(6.dp))
                    AppIconButton(
                        onClick = onRemove,
                        enabled = canRemove,
                        modifier = Modifier.size(32.dp),
                        glass = false,
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "移除 ${item.name}",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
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
