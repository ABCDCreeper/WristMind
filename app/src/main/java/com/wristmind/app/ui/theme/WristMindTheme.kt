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
    val SurfaceLow = Color(0xFF14171C)
    val Surface = Color(0xFF1C2028)
    val SurfaceHigh = Color(0xFF272C36)
    val SurfaceUserBubble = Color(0xFF2563EB)
    val SurfaceCode = Color(0xFF11151C)

    val PrimaryButton = Color(0xFF3578F6)
    val Accent = Color(0xFF4D94FF)
    val AccentBright = Color(0xFF7CB2FF)
    val AccentDim = Color(0xFF2B5EA8)
    val AccentContainer = Color(0xFF162C4E)
    val OnAccent = Color(0xFFFFFFFF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA0AEC0)
    val TextTertiary = Color(0xFF6B7787)

    val Outline = Color(0xFF2E3542)
    val OutlineSubtle = Color(0xFF222731)

    val Success = Color(0xFF34D399)
    val SuccessContainer = Color(0xFF123023)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
    val ErrorContainer = Color(0xFF3B1519)
    val CodeText = Color(0xFF8EC5FF)
}

val LocalWristMindFontScale = staticCompositionLocalOf { 1.0f }

fun FontScaleOption.scaleFactor(): Float = when (this) {
    FontScaleOption.SMALL -> 0.88f
    FontScaleOption.MEDIUM -> 1.0f
    FontScaleOption.LARGE -> 1.16f
}

private val WristMindColorScheme = ColorScheme(
    primary = WristMindColors.PrimaryButton,
    primaryDim = WristMindColors.AccentDim,
    primaryContainer = WristMindColors.AccentContainer,
    onPrimary = WristMindColors.OnAccent,
    onPrimaryContainer = WristMindColors.TextPrimary,
    secondary = WristMindColors.AccentBright,
    secondaryDim = Color(0xFF4D77A8),
    secondaryContainer = WristMindColors.SurfaceHigh,
    onSecondary = Color(0xFF001428),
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
