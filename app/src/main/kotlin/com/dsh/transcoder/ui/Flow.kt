package com.dsh.transcoder.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * 全局流动时钟：所有按钮和页面背景共用同一个动画帧，避免每个控件各开一套无限动画。
 * 读 State 发生在 draw 阶段，不会触发整棵 UI 树重组。
 * slow 为 16 秒一圈的线性相位，用于正弦漂移时首尾可以无缝衔接。
 */
@Stable
class FlowClock(val fast: State<Float>, val slow: State<Float>)

val LocalFlowClock = compositionLocalOf<FlowClock?> { null }

@Composable
fun ProvideFlowClock(content: @Composable () -> Unit) {
    val transition = rememberInfiniteTransition(label = "globalFlow")
    val fast = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Restart),
        label = "globalFlowFast",
    )
    val slow = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "globalFlowSlow",
    )
    val clock = remember { FlowClock(fast, slow) }
    CompositionLocalProvider(LocalFlowClock provides clock, content = content)
}

/**
 * 一团边缘完全虚化的颜色：中心浓、向外多级柔和衰减，肉眼像高斯模糊后的色块，
 * 不需要 RenderEffect，所以 Android 10 起全部可用且绘制开销低。
 */
private fun DrawScope.drawSoftBlob(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float,
) {
    if (radius <= 0f || alpha <= 0f) return
    val a = alpha.coerceIn(0f, 1f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = a),
            0.35f to color.copy(alpha = a * 0.72f),
            0.62f to color.copy(alpha = a * 0.30f),
            0.82f to color.copy(alpha = a * 0.09f),
            1f to Color.Transparent,
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}

/**
 * 给任意圆角/圆形控件叠一层缓缓流动的模糊色块。
 * baseColor 是静态底色；accent / accent2 是两团主色；accent3 由底色向白色提亮而来。
 * 光斑位置用正弦运动，16 秒一圈首尾衔接，速度很慢。
 */
@Composable
fun Modifier.flowingBackground(
    shape: Shape = CircleShape,
    baseColor: Color = Color.Transparent,
    accent: Color = MaterialTheme.colorScheme.primary,
    accent2: Color = MaterialTheme.colorScheme.tertiary,
    intensity: Float = 1f,
    phaseOffset: Float = 0f,
): Modifier {
    val clock = LocalFlowClock.current
    return this.clip(shape).drawBehind {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@drawBehind
        if (baseColor.alpha > 0f) drawRect(baseColor)
        val t = clock?.slow?.value ?: 0f
        val p = 2f * PI.toFloat() * (t + phaseOffset)
        val k = intensity.coerceIn(0f, 1.5f)
        val maxDim = max(w, h)

        // 左上暖色团
        drawSoftBlob(
            center = Offset(w * (0.16f + 0.12f * sin(p)), h * (0.30f + 0.22f * sin(p + 1.1f))),
            radius = maxDim * 0.82f,
            color = accent,
            alpha = 0.24f * k,
        )
        // 右下色团
        drawSoftBlob(
            center = Offset(w * (0.86f + 0.12f * sin(p + 2.3f)), h * (0.72f + 0.22f * sin(p + 3.5f))),
            radius = maxDim * 0.68f,
            color = accent2,
            alpha = 0.16f * k,
        )
        // 中间偏上的提亮色团
        drawSoftBlob(
            center = Offset(w * (0.52f + 0.16f * sin(p + 4.2f)), h * (0.20f + 0.24f * sin(p + 0.6f))),
            radius = maxDim * 0.56f,
            color = lerp(baseColor, Color.White, 0.68f),
            alpha = 0.12f * k,
        )
    }
}

/** 全屏流动背景：底色上四团大面积的模糊色块，很慢地彼此错开漂移。 */
@Composable
fun FlowingBackdrop(
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    dark: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val clock = LocalFlowClock.current
    val base = if (dark) Color(0xFF0B0705) else colors.background
    val blobA = if (dark) Color(0xFFFF9A63) else colors.primary
    val blobB = if (dark) Color(0xFFE8B36F) else lerp(colors.tertiary, colors.primary, 0.35f)
    val blobC = if (dark) Color(0xFFA85C3C) else colors.secondary
    val blobD = if (dark) Color(0xFFFFC98A) else lerp(colors.secondary, Color.White, 0.60f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        drawRect(base)
        val t = clock?.slow?.value ?: 0f
        val p = 2f * PI.toFloat() * t
        val maxDim = max(w, h)
        val k = intensity.coerceIn(0f, 1.5f)

        drawSoftBlob(
            center = Offset(w * (0.18f + 0.16f * sin(p)), h * (0.15f + 0.10f * sin(p + 1.3f))),
            radius = maxDim * 0.62f,
            color = blobA,
            alpha = 0.26f * k,
        )
        drawSoftBlob(
            center = Offset(w * (0.86f + 0.14f * sin(p + 2.4f)), h * (0.34f + 0.12f * sin(p + 3.1f))),
            radius = maxDim * 0.52f,
            color = blobB,
            alpha = 0.20f * k,
        )
        drawSoftBlob(
            center = Offset(w * (0.22f + 0.15f * sin(p + 4.0f)), h * (0.86f + 0.10f * sin(p + 0.7f))),
            radius = maxDim * 0.55f,
            color = blobC,
            alpha = 0.18f * k,
        )
        drawSoftBlob(
            center = Offset(w * (0.78f + 0.16f * sin(p + 5.2f)), h * (0.84f + 0.09f * sin(p + 2.0f))),
            radius = maxDim * 0.58f,
            color = blobD,
            alpha = 0.22f * k,
        )
    }
}
