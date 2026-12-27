package com.dsh.transcoder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiRadioButton
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSliderDefaults
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.material3.LocalContentColor as MaterialContentColor
import ui.feice.mochi.theme.LocalContentColor as MochiContentColor

/** 当前使用的组件风格；颜色始终来自外层的 MaterialTheme。 */
val LocalUiStyle = staticCompositionLocalOf { UiStyle.CLASSIC }

/**
 * 按当前风格选择 Material 3 或 Mochi 控件。Mochi 分支只替换形状、动效和手感，
 * 容器色、文字色与禁用态颜色仍然从现有 Material 配色映射过去。
 */

@Composable
fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        // 危险操作保持实色红；主要填充按钮在 Mochi 模式使用带主色染色的 ProminentGlass。
        val destructive = colors.containerColor == MaterialTheme.colorScheme.error
        val style = if (destructive) MochiButtonStyle.Filled else MochiButtonStyle.ProminentGlass
        val mochiColors = MochiButtonDefaults.colors(style).copy(
            container = colors.containerColor,
            content = colors.contentColor,
            disabledContainer = colors.disabledContainerColor,
            disabledContent = colors.disabledContentColor,
        )
        MochiButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            style = style,
            colors = mochiColors,
            contentPadding = contentPadding ?: MochiButtonDefaults.ContentPadding,
            content = {
                CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                    content()
                }
            },
        )
    } else {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape ?: ButtonDefaults.shape,
            colors = colors,
            contentPadding = contentPadding ?: ButtonDefaults.ContentPadding,
            content = content,
        )
    }
}

@Composable
fun AppOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    border: BorderStroke? = null,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val outline = border?.brush?.let { (it as? SolidColor)?.value }
            ?: MochiTheme.colorScheme.outlineVariant
        val mochiColors = MochiButtonDefaults.colors(MochiButtonStyle.Outlined).copy(
            container = colors.containerColor,
            content = colors.contentColor,
            outline = outline,
            disabledContainer = colors.disabledContainerColor,
            disabledContent = colors.disabledContentColor,
        )
        MochiButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            style = MochiButtonStyle.Outlined,
            colors = mochiColors,
            contentPadding = contentPadding ?: MochiButtonDefaults.ContentPadding,
            content = {
                CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                    content()
                }
            },
        )
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape ?: ButtonDefaults.outlinedShape,
            border = border ?: ButtonDefaults.outlinedButtonBorder(enabled),
            colors = colors,
            contentPadding = contentPadding ?: ButtonDefaults.ContentPadding,
            content = content,
        )
    }
}

@Composable
fun AppTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val mochiColors = MochiButtonDefaults.colors(MochiButtonStyle.Text).copy(
            content = colors.contentColor,
            disabledContent = colors.disabledContentColor,
        )
        MochiButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            style = MochiButtonStyle.Text,
            colors = mochiColors,
            contentPadding = contentPadding ?: MochiButtonDefaults.ContentPadding,
            content = {
                CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                    content()
                }
            },
        )
    } else {
        TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape ?: ButtonDefaults.textShape,
            colors = colors,
            contentPadding = contentPadding ?: ButtonDefaults.TextButtonContentPadding,
            content = content,
        )
    }
}

@Composable
fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 在 Mochi 模式下使用玻璃图标按钮；播放器这类深色浮层上的白色图标可传 false。 */
    glass: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiIconButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            style = if (glass) MochiButtonStyle.Glass else MochiButtonStyle.Text,
        ) {
            CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                content()
            }
        }
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            content = content,
        )
    }
}

@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
        )
    } else {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            colors = colors,
        )
    }
}

@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val mochiColors = MochiSliderDefaults.colors().copy(
            activeTrack = if (enabled) colors.activeTrackColor else colors.disabledActiveTrackColor,
            inactiveTrack = if (enabled) colors.inactiveTrackColor else colors.disabledInactiveTrackColor,
            thumb = if (enabled) colors.thumbColor else colors.disabledThumbColor,
            tick = if (enabled) colors.activeTickColor else colors.disabledActiveTickColor,
        )
        MochiSlider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = mochiColors,
        )
    } else {
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = colors,
        )
    }
}

@Composable
fun AppRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: RadioButtonColors = RadioButtonDefaults.colors(),
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiRadioButton(
            selected = selected,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
        )
    } else {
        RadioButton(
            selected = selected,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = colors,
        )
    }
}

/** 顶栏里的返回、设置等图标统一用主题主色，避免 Mochi 玻璃/中性前景把图标变成灰色。 */
@Composable
fun mochiBarPrimaryColors(): MochiButtonColors =
    MochiButtonDefaults.barColors().copy(content = MaterialTheme.colorScheme.primary)

@Composable
fun AppBackButton(onClick: () -> Unit) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiBackButton(
            onClick = onClick,
            colors = mochiBarPrimaryColors(),
        )
    } else {
        AppIconButton(onClick = onClick) {
            Icon(
                Icons.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 顶栏动作图标：经典主题沿用 Material IconButton，Mochi 主题使用栏内按钮并保留主题色。 */
@Composable
fun AppTopBarIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        MochiBarIconButton(
            onClick = onClick,
            enabled = enabled,
            colors = mochiBarPrimaryColors(),
        ) {
            CompositionLocalProvider(MaterialContentColor provides MochiContentColor.current) {
                content()
            }
        }
    } else {
        AppIconButton(onClick = onClick, enabled = enabled) {
            CompositionLocalProvider(MaterialContentColor provides MaterialTheme.colorScheme.primary) {
                content()
            }
        }
    }
}

/**
 * 页面顶栏：经典主题保留原有 Material TopAppBar；Mochi 主题换成 MochiTitleBar。
 * Mochi 模式在提供页面背景源时使用整块玻璃顶栏；经典主题仍保留 Material TopAppBar。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    classicTitle: (@Composable () -> Unit)? = null,
    glassBackdrop: MochiBackdrop? = null,
) {
    if (LocalUiStyle.current == UiStyle.MOCHI) {
        val mochiTitleBar: @Composable () -> Unit = {
            CompositionLocalProvider(LocalMochiBackdrop provides null) {
                MochiTitleBar(
                    title = title,
                    background = Color.Transparent,
                    backgroundProgress = { 0f },
                    navigationIcon = if (onBack != null) {
                        { AppBackButton(onBack) }
                    } else {
                        null
                    },
                    actions = actions,
                )
            }
        }
        if (glassBackdrop != null) {
            // 玻璃表面直接包住 MochiTitleBar，让玻璃高度与顶栏高度严格一致，
            // 避免手工拼接高度时底部露出页面背景形成色带。
            MochiGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                material = MochiGlassDefaults.Regular,
                backdrop = glassBackdrop,
                cornerRadius = 28.dp,
            ) {
                mochiTitleBar()
            }
        } else {
            mochiTitleBar()
        }
    } else {
        TopAppBar(
            title = {
                if (classicTitle != null) {
                    classicTitle()
                } else {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                }
            },
            navigationIcon = {
                if (onBack != null) AppBackButton(onBack)
            },
            actions = {
                if (actions != null) {
                    actions.invoke(this)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
    }
}
