@file:OptIn(ExperimentalMaterial3Api::class)

package com.dsh.transcoder.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dsh.transcoder.core.HistoryStore
import com.dsh.transcoder.core.OutputRecord
import com.dsh.transcoder.core.formatBytes
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var records by remember { mutableStateOf(HistoryStore.load(context)) }
    var confirmClear by remember { mutableStateOf(false) }

    fun openRecord(record: OutputRecord) {
        val uri = record.uri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        if (uri == null) {
            Toast.makeText(context, "这条记录没有可打开的文件地址", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, record.mime ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            val message = if (record.mime == "application/vnd.apple.mpegurl") {
                "没有可以打开 m3u8 的应用"
            } else {
                "没有可以打开这个视频的应用"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiLazyCompactTitleScaffold(
            title = "输出历史",
            navigationIcon = { AppBackButton(onBack) },
            actions = {
                if (records.isNotEmpty()) {
                    AppTopBarIconButton(onClick = { confirmClear = true }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空历史")
                    }
                }
            },
            background = colors.background.copy(alpha = 0.82f),
            contentSpacing = 10.dp,
        ) {
            if (records.isEmpty()) {
                item {
                    Box(
                        Modifier.fillParentMaxSize().padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        HistoryEmptyContent()
                    }
                }
            } else {
                items(records, key = { it.id }) { record ->
                    HistoryCard(record = record, onClick = { openRecord(record) })
                }
            }
        }
    } else {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                FlowTopBar(
                    title = "输出历史",
                    onBack = onBack,
                    actions = {
                        if (records.isNotEmpty()) {
                            AppTopBarIconButton(onClick = { confirmClear = true }) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空历史")
                            }
                        }
                    },
                )
            },
        ) { padding ->
            if (records.isEmpty()) {
                Box(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HistoryEmptyContent()
                }
            } else {
                LazyColumn(
                    Modifier.padding(padding).fillMaxSize().padding(horizontal = 20.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(records, key = { it.id }) { record ->
                        HistoryCard(record = record, onClick = { openRecord(record) })
                    }
                }
            }
        }
    }

    if (confirmClear) {
        if (LocalUiStyle.current == UiStyle.MOCHI) {
            MochiDialog(
                visible = confirmClear,
                onDismissRequest = { confirmClear = false },
                title = "清空输出历史？",
                message = "只会清空历史记录，已经保存的视频和 m3u8 文件不会被删除。",
                actions = persistentListOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { confirmClear = false },
                    ),
                    MochiDialogAction(
                        label = "清空",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            HistoryStore.clear(context)
                            records = emptyList()
                        },
                    ),
                ),
            )
        } else {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("清空输出历史？") },
                text = { Text("只会清空历史记录，已经保存的视频和 m3u8 文件不会被删除。") },
                confirmButton = {
                    AppButton(
                        onClick = {
                            HistoryStore.clear(context)
                            records = emptyList()
                            confirmClear = false
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) { Text("清空") }
                },
                dismissButton = {
                    AppTextButton(onClick = { confirmClear = false }) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun HistoryEmptyContent() {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(84.dp)
                .background(colors.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.History,
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(40.dp),
            )
        }
        Spacer(Modifier.size(16.dp))
        Text(
            "还没有输出记录",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
        )
        Spacer(Modifier.size(6.dp))
        Text(
            "完成一次转码、无损转换或 m3u8 导出后，会显示在这里",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HistoryCard(record: OutputRecord, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val icon = when (record.kind) {
        "HLS_EXPORT" -> Icons.Rounded.VideoLibrary
        "REMUX" -> Icons.Rounded.SwapHoriz
        else -> Icons.Rounded.Movie
    }
    val kindLabel = when (record.kind) {
        "HLS_EXPORT" -> "m3u8"
        "REMUX" -> "无损转换"
        else -> "转码"
    }
    val kindContainer = when (record.kind) {
        "HLS_EXPORT" -> colors.primaryContainer.copy(alpha = 0.7f)
        "REMUX" -> colors.secondaryContainer
        else -> colors.surfaceContainerHigh
    }
    val kindContent = when (record.kind) {
        "HLS_EXPORT" -> colors.onPrimaryContainer
        "REMUX" -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    val time = remember(record.timestampMs) {
        if (record.timestampMs <= 0L) {
            ""
        } else {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(record.timestampMs))
        }
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).background(colors.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.onPrimaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        record.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    TagPill(text = kindLabel, container = kindContainer, content = kindContent)
                }
                if (record.summary.isNotBlank()) {
                    Spacer(Modifier.size(3.dp))
                    Text(
                        record.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.size(5.dp))
                Text(
                    listOf(formatBytes(record.sizeBytes), time)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                if (record.locationLabel.isNotBlank()) {
                    Text(
                        record.locationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}
