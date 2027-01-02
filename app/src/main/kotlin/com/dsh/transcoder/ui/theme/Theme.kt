package com.dsh.transcoder.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.dsh.transcoder.ui.LocalUiStyle
import com.dsh.transcoder.ui.UiStyle
import androidx.compose.material3.LocalContentColor
import ui.feice.mochi.material3.MochiMaterialTheme
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.LocalContentColor as MochiLocalContentColor
import ui.feice.mochi.theme.mochiGlassMaterials

// Mochi 主题的材质：经典模式保持纯色；Mochi 模式启用整套液态玻璃。
// Android 13+ 使用 AGSL；Android 10–12 按库的规则回退到 GLSL / 毛玻璃。
private val SolidMochiMaterials = MochiMaterials(scrollEdge = null)
private val GlassMochiMaterials = mochiGlassMaterials()

val LightColors = lightColorScheme(
    primary = Color(0xFF8F4D21),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCC4),
    onPrimaryContainer = Color(0xFF341100),
    inversePrimary = Color(0xFFFFB688),
    secondary = Color(0xFF77574A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBCB),
    onSecondaryContainer = Color(0xFF2C160C),
    tertiary = Color(0xFF6C5D2F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6E2A9),
    onTertiaryContainer = Color(0xFF241A00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F5),
    onBackground = Color(0xFF221A16),
    surface = Color(0xFFFFF8F5),
    onSurface = Color(0xFF221A16),
    surfaceVariant = Color(0xFFF4DED2),
    onSurfaceVariant = Color(0xFF52443C),
    outline = Color(0xFF85736A),
    outlineVariant = Color(0xFFD7C2B7),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF372E2A),
    inverseOnSurface = Color(0xFFFFEDE4),
    surfaceBright = Color(0xFFFFF8F5),
    surfaceDim = Color(0xFFE8D7CD),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF2EA),
    surfaceContainer = Color(0xFFFCEBE0),
    surfaceContainerHigh = Color(0xFFF7E5DA),
    surfaceContainerHighest = Color(0xFFF1E0D5),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB688),
    onPrimary = Color(0xFF522300),
    primaryContainer = Color(0xFF703700),
    onPrimaryContainer = Color(0xFFFFDCC4),
    inversePrimary = Color(0xFF8F4D21),
    secondary = Color(0xFFE7BEB0),
    onSecondary = Color(0xFF442A20),
    secondaryContainer = Color(0xFF5D4035),
    onSecondaryContainer = Color(0xFFFFDBCB),
    tertiary = Color(0xFFD9C58D),
    onTertiary = Color(0xFF3B2F05),
    tertiaryContainer = Color(0xFF534618),
    onTertiaryContainer = Color(0xFFF6E2A9),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF1A120E),
    onBackground = Color(0xFFF0DFD7),
    surface = Color(0xFF1A120E),
    onSurface = Color(0xFFF0DFD7),
    surfaceVariant = Color(0xFF52443C),
    onSurfaceVariant = Color(0xFFD7C2B7),
    outline = Color(0xFF9F8D83),
    outlineVariant = Color(0xFF52443C),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFF0DFD7),
    inverseOnSurface = Color(0xFF372E2A),
    surfaceBright = Color(0xFF423732),
    surfaceDim = Color(0xFF1A120E),
    surfaceContainerLowest = Color(0xFF150D0A),
    surfaceContainerLow = Color(0xFF221A16),
    surfaceContainer = Color(0xFF271E1A),
    surfaceContainerHigh = Color(0xFF322823),
    surfaceContainerHighest = Color(0xFF3D322D),
)

val AppTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 52.sp, lineHeight = 60.sp, letterSpacing = (-0.5).sp),
    displayMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 44.sp, lineHeight = 52.sp, letterSpacing = (-0.25).sp),
    displaySmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
)

val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TranscodeTheme(
    darkTheme: Boolean,
    mochiStyle: Boolean = false,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
    ) {
        // MaterialTheme 本身不提供 LocalContentColor，默认是黑色；Mochi 的大标题等组件
        // 会读取它并透传给 MochiHostTheme，导致深色模式下标题仍是黑色。这里按当前配色补全。
        CompositionLocalProvider(
            LocalContentColor provides colorScheme.onSurface,
        ) {
            // Mochi 的桥接主题始终挂载，只切换控件外观开关，避免切换风格时重建整棵界面。
            MochiMaterialTheme(
                useMochiControls = mochiStyle,
                materials = if (mochiStyle) GlassMochiMaterials else SolidMochiMaterials,
            ) {
                CompositionLocalProvider(
                    MochiLocalContentColor provides colorScheme.onSurface,
                    LocalUiStyle provides if (mochiStyle) UiStyle.MOCHI else UiStyle.CLASSIC,
                ) {
                    content()
                }
            }
        }
    }
}
