package com.wristmind.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import com.wristmind.app.data.config.FontScaleOption

object WristMindColors {
    val Background = Color(0xFF000000)
    val SurfaceLow = Color(0xFF15171A)
    val Surface = Color(0xFF1A1E24)
    val SurfaceHigh = Color(0xFF1F242B)
    val SurfaceUserBubble = Color(0xFF132942)
    val SurfaceCode = Color(0xFF0D1117)

    val Accent = Color(0xFF58A6FF)
    val AccentDim = Color(0xFF2F6DB5)
    val AccentContainer = Color(0xFF122B4A)
    val OnAccent = Color(0xFF001428)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA7B3C2)
    val TextTertiary = Color(0xFF7D8A99)

    val Outline = Color(0xFF333B46)
    val OutlineSubtle = Color(0xFF232931)

    val Success = Color(0xFF4ADE80)
    val SuccessContainer = Color(0xFF123020)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFFF6B6B)
    val ErrorContainer = Color(0xFF3A1619)
    val CodeText = Color(0xFF79C0FF)
}

val LocalWristMindFontScale = staticCompositionLocalOf { 1.0f }

fun FontScaleOption.scaleFactor(): Float = when (this) {
    FontScaleOption.SMALL -> 0.88f
    FontScaleOption.MEDIUM -> 1.0f
    FontScaleOption.LARGE -> 1.16f
}

private val WristMindColorScheme = ColorScheme(
    primary = WristMindColors.Accent,
    primaryDim = WristMindColors.AccentDim,
    primaryContainer = WristMindColors.AccentContainer,
    onPrimary = WristMindColors.OnAccent,
    onPrimaryContainer = WristMindColors.TextPrimary,
    secondary = Color(0xFF8BBFFF),
    secondaryDim = Color(0xFF4D77A8),
    secondaryContainer = WristMindColors.SurfaceHigh,
    onSecondary = WristMindColors.OnAccent,
    onSecondaryContainer = WristMindColors.TextPrimary,
    tertiary = WristMindColors.Success,
    tertiaryDim = Color(0xFF29874D),
    tertiaryContainer = WristMindColors.SuccessContainer,
    onTertiary = Color(0xFF00210E),
    onTertiaryContainer = WristMindColors.TextPrimary,
    surfaceContainerLow = WristMindColors.SurfaceLow,
    surfaceContainer = WristMindColors.Surface,
    surfaceContainerHigh = WristMindColors.SurfaceHigh,
    onSurface = WristMindColors.TextPrimary,
    onSurfaceVariant = WristMindColors.TextSecondary,
    outline = WristMindColors.Outline,
    outlineVariant = WristMindColors.OutlineSubtle,
    background = WristMindColors.Background,
    onBackground = WristMindColors.TextPrimary,
    error = WristMindColors.Error,
    errorDim = Color(0xFFB34444),
    errorContainer = WristMindColors.ErrorContainer,
    onError = Color(0xFF2B0004),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val BaseTypography = Typography()

private fun TextStyle.scaledBy(factor: Float): TextStyle {
    if (factor == 1.0f) return this
    return copy(
        fontSize = if (fontSize != TextUnit.Unspecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight != TextUnit.Unspecified) lineHeight * factor else lineHeight
    )
}

private fun buildScaledTypography(factor: Float): Typography {
    if (factor == 1.0f) return BaseTypography
    return BaseTypography.copy(
        titleLarge = BaseTypography.titleLarge.scaledBy(factor),
        titleMedium = BaseTypography.titleMedium.scaledBy(factor),
        titleSmall = BaseTypography.titleSmall.scaledBy(factor),
        labelLarge = BaseTypography.labelLarge.scaledBy(factor),
        labelMedium = BaseTypography.labelMedium.scaledBy(factor),
        labelSmall = BaseTypography.labelSmall.scaledBy(factor),
        bodyLarge = BaseTypography.bodyLarge.scaledBy(factor),
        bodyMedium = BaseTypography.bodyMedium.scaledBy(factor),
        bodySmall = BaseTypography.bodySmall.scaledBy(factor),
        bodyExtraSmall = BaseTypography.bodyExtraSmall.scaledBy(factor)
    )
}

@Composable
fun WristMindTheme(
    fontScale: FontScaleOption = FontScaleOption.MEDIUM,
    content: @Composable () -> Unit
) {
    val factor = fontScale.scaleFactor()
    val typography = remember(factor) { buildScaledTypography(factor) }

    MaterialTheme(
        colorScheme = WristMindColorScheme,
        typography = typography
    ) {
        CompositionLocalProvider(
            LocalContentColor provides WristMindColors.TextPrimary,
            LocalWristMindFontScale provides factor
        ) {
            content()
        }
    }
}
