package com.dsh.transcoder.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor as MaterialContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipDefaults
import ui.feice.mochi.theme.LocalContentColor as MochiContentColor
import ui.feice.mochi.theme.MochiTheme

/** 入场动画：淡入 + 轻微上移，用于页面里的卡片依次出现。 */
@Composable
fun Appear(delayMillis: Int = 0, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0) delay(delayMillis.toLong())
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(450, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.985f, animationSpec = tween(450, easing = FastOutSlowInEasing)) +
            slideInVertically(tween(450, easing = FastOutSlowInEasing)) { it / 12 },
        exit = fadeOut(tween(150)),
    ) {
        content()
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mochi = LocalUiStyle.current == UiStyle.MOCHI
    val cardShape = if (mochi) MochiTheme.shapes.large else RoundedCornerShape(26.dp)
    if (mochi) {
        MochiSurface(
            modifier = modifier
                .fillMaxWidth()
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.45f), cardShape),
            shape = cardShape,
            color = colors.surfaceContainerLow,
            contentColor = colors.onSurface,
        ) {
            SectionCardInterior(title, trailing, content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = cardShape,
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
            shadowElevation = 1.dp,
        ) {
            SectionCardInterior(title, trailing, content)
        }
    }
}

@Composable
private fun SectionCardInterior(
    title: String?,
    trailing: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box {
        // 顶部一层极淡的暖色光泽，增加卡片的层次
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.primary.copy(alpha = 0.045f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            colors.onSurface.copy(alpha = 0.07f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            if (title != null || trailing != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (title != null) {
                        Box(
                            Modifier
                                .width(4.dp)
                                .height(18.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(colors.primary, colors.tertiary),
                                    ),
                                ),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    trailing?.invoke()
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
fun ChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val mochi = MochiChipDefaults.colors().copy(
            container = colors.surfaceContainerHigh,
            content = colors.onSurfaceVariant,
            selectedContainer = colors.primaryContainer,
            selectedContent = colors.onPrimaryContainer,
            disabledContainer = colors.surfaceContainerHigh.copy(alpha = 0.4f),
            disabledContent = colors.onSurface.copy(alpha = 0.35f),
        )
        MochiChip(
            label = label,
            selected = selected,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            showCheck = selected,
            colors = mochi,
        )
        return
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerHigh,
            labelColor = colors.onSurfaceVariant,
            disabledContainerColor = colors.surfaceContainerHigh.copy(alpha = 0.4f),
            disabledLabelColor = colors.onSurface.copy(alpha = 0.35f),
            selectedContainerColor = colors.primaryContainer,
            selectedLabelColor = colors.onPrimaryContainer,
            selectedLeadingIconColor = colors.onPrimaryContainer,
        ),
    )
}

@Composable
fun PresetPill(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val style = if (selected) MochiButtonStyle.Filled else MochiButtonStyle.Tonal
        val mochi = MochiButtonDefaults.colors(style).copy(
            container = if (selected) colors.primary else colors.surfaceContainerHigh,
            content = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            disabledContainer = colors.surfaceContainerHigh.copy(alpha = 0.4f),
            disabledContent = colors.onSurfaceVariant.copy(alpha = 0.35f),
        )
        MochiButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = 38.dp),
            style = style,
            colors = mochi,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        ) {
            CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    maxLines = 1,
                )
            }
        }
        return
    }
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceContainerHigh,
        animationSpec = tween(220),
        label = "presetContainer",
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = tween(220),
        label = "presetContent",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.graphicsLayer { alpha = if (enabled) 1f else 0.42f },
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = content,
        border = if (selected) {
            BorderStroke(1.dp, colors.onPrimary.copy(alpha = 0.16f))
        } else {
            BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f))
        },
        shadowElevation = if (selected) 3.dp else 0.dp,
    ) {
        Box {
            if (selected) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                            ),
                        ),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), maxLines = 1)
            }
        }
    }
}

@Composable
fun TagPill(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(8.dp), color = container) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
        )
    }
}

/** 主操作按钮：橙棕渐变 + 高光，给页面最主要的动作一个更有质感的落点。 */
@Composable
fun GradientButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(height),
            style = MochiButtonStyle.ProminentGlass,
            colors = MochiButtonDefaults.colors(MochiButtonStyle.ProminentGlass).copy(
                container = colors.primary,
                content = colors.onPrimary,
                disabledContainer = colors.onSurface.copy(alpha = 0.12f),
                disabledContent = colors.onSurface.copy(alpha = 0.38f),
            ),
        ) {
            CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                content()
            }
        }
        return
    }
    val alpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.55f,
        animationSpec = tween(220),
        label = "gradientButtonAlpha",
    )
    val shape = CircleShape
    val gradient = Brush.horizontalGradient(
        listOf(colors.primary, lerp(colors.primary, colors.tertiary, 0.45f)),
    )
    Box(
        modifier
            .height(height)
            .graphicsLayer { this.alpha = alpha }
            .shadow(if (enabled) 8.dp else 0.dp, shape, clip = false)
            .clip(shape)
            .background(gradient),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.18f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.06f),
                        ),
                    ),
                ),
        )
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = colors.onPrimary,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = colors.onPrimary.copy(alpha = 0.85f),
            ),
            elevation = null,
            content = content,
        )
    }
}
