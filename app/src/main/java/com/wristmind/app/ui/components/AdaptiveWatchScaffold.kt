package com.wristmind.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.timeTextCurvedText
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun isRoundWatch(): Boolean = LocalConfiguration.current.isScreenRound

fun watchHorizontalPadding(isRound: Boolean): Dp = if (isRound) 14.dp else 8.dp

enum class WatchHaptic {
    TAP,
    CONFIRM,
    DANGER
}

/**
 * Triggers crisp system haptic feedback without requiring extra permissions.
 */
@Composable
fun rememberWatchHaptic(): (WatchHaptic) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { type ->
            val constant = when (type) {
                WatchHaptic.TAP -> HapticFeedbackConstants.CLOCK_TICK
                WatchHaptic.CONFIRM -> HapticFeedbackConstants.CONFIRM
                WatchHaptic.DANGER -> HapticFeedbackConstants.REJECT
            }
            view.performHapticFeedback(constant)
        }
    }
}

/**
 * Wires hardware bezel/crown rotary events smoothly to any [ScrollableState]
 * and optionally re-acquires focus whenever the hosting screen resumes.
 */
@Composable
fun Modifier.watchRotaryScroll(
    scrollableState: ScrollableState,
    requestFocusOnResume: Boolean = true
): Modifier {
    val focusRequester = remember { FocusRequester() }
    if (requestFocusOnResume) {
        val lifecycleOwner = LocalLifecycleOwner.current
        val coroutineScope = rememberCoroutineScope()
        LaunchedEffect(lifecycleOwner, focusRequester) {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                withFrameNanos { }
                runCatching { focusRequester.requestFocus() }
            }
        }
        DisposableEffect(lifecycleOwner, focusRequester) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    coroutineScope.launch {
                        withFrameNanos { }
                        runCatching { focusRequester.requestFocus() }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }
    return this.rotaryScrollable(
        behavior = RotaryScrollableDefaults.behavior(scrollableState = scrollableState),
        focusRequester = focusRequester
    )
}

/**
 * Centered One UI 8 Watch stadium primary pill button (never left-aligned).
 */
@Composable
fun WatchPrimaryPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    isDanger: Boolean = false,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null
) {
    val containerColor = when {
        !enabled -> WristMindColors.SurfaceHigh
        isDanger -> WristMindColors.ErrorContainer
        else -> WristMindColors.PrimaryButton
    }
    val contentColor = when {
        !enabled -> WristMindColors.TextTertiary
        isDanger -> WristMindColors.Error
        else -> WristMindColors.OnAccent
    }

    val haptic = rememberWatchHaptic()

    Box(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(enabled = enabled) {
                haptic(if (isDanger) WatchHaptic.DANGER else WatchHaptic.CONFIRM)
                onClick()
            }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                icon?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Centered One UI 8 Watch tonal stadium pill button.
 */
@Composable
fun WatchTonalPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    containerColor: Color = WristMindColors.Surface,
    contentColor: Color = WristMindColors.TextPrimary,
    icon: (@Composable () -> Unit)? = null
) {
    val haptic = rememberWatchHaptic()

    Box(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(containerColor)
            .clickable {
                haptic(WatchHaptic.TAP)
                onClick()
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                icon?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Circular tonal icon button for One UI 8 Watch action clusters.
 */
@Composable
fun WatchCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    containerColor: Color = WristMindColors.Surface,
    contentColor: Color = WristMindColors.TextPrimary,
    labelBelow: String? = null,
    icon: @Composable () -> Unit
) {
    val haptic = rememberWatchHaptic()

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(containerColor)
                .clickable {
                    haptic(WatchHaptic.TAP)
                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides contentColor) {
                icon()
            }
        }
        if (labelBelow != null) {
            Text(
                text = labelBelow,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = WristMindColors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

/**
 * Single-screen non-overflowing adaptive scaffold (used for Chat empty/welcome states).
 */
@Composable
fun AdaptiveWatchStaticScaffold(
    modifier: Modifier = Modifier,
    rectTopBar: (@Composable () -> Unit)? = null,
    roundEdgeButton: (@Composable BoxScope.() -> Unit)? = null,
    rectBottomBar: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.(isRound: Boolean) -> Unit
) {
    val isRound = isRoundWatch()
    val horizontalPadding = watchHorizontalPadding(isRound)

    if (isRound) {
        val padding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 28.dp,
            bottom = if (roundEdgeButton != null) 54.dp else 22.dp
        )
        ScreenScaffold(
            modifier = modifier
                .fillMaxSize()
                .background(WristMindColors.Background),
            contentPadding = padding,
            timeText = {
                TimeText { time -> timeTextCurvedText(time) }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    content(true)
                }
                if (roundEdgeButton != null) {
                    Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                        roundEdgeButton()
                    }
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(WristMindColors.Background)
        ) {
            if (rectTopBar != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 6.dp, bottom = 4.dp)
                ) {
                    rectTopBar()
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
            ) {
                content(false)
            }
            if (rectBottomBar != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 2.dp, bottom = 6.dp)
                ) {
                    rectBottomBar()
                }
            }
        }
    }
}

/**
 * Adaptive dual-watch scaffold for scrollable `LazyColumn` screens:
 * - Round (`Galaxy Watch 6`): Wear M3 [ScreenScaffold], curved [TimeText], curved [ScrollIndicator],
 *   circular safe horizontal/vertical padding, and optional bottom [EdgeButton].
 * - Rectangular (`OPPO Watch 4 Pro`): Compact flat top bar, 8dp horizontal padding, straight
 *   right-edge vertical scroll indicator, and flat bottom pill dock.
 */
@Composable
fun AdaptiveWatchListScaffold(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    rectTopBar: (@Composable () -> Unit)? = null,
    roundEdgeButton: (@Composable BoxScope.() -> Unit)? = null,
    pinRoundEdgeButton: Boolean = false,
    rectBottomBar: (@Composable () -> Unit)? = null,
    overlayContent: (@Composable BoxScope.(PaddingValues) -> Unit)? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
    content: LazyListScope.(isRound: Boolean) -> Unit
) {
    val isRound = isRoundWatch()
    val horizontalPadding = watchHorizontalPadding(isRound)

    if (isRound) {
        val roundBasePadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 34.dp,
            bottom = if (roundEdgeButton != null) 10.dp else 36.dp
        )
        if (roundEdgeButton != null && pinRoundEdgeButton) {
            val layoutDirection = LocalLayoutDirection.current
            ScreenScaffold(
                scrollState = listState,
                modifier = modifier
                    .fillMaxSize()
                    .background(WristMindColors.Background),
                contentPadding = roundBasePadding,
                timeText = {
                    TimeText { time ->
                        timeTextCurvedText(time)
                    }
                },
                scrollIndicator = {
                    ScrollIndicator(
                        state = listState,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            ) { innerPadding ->
                val listPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() + 58.dp
                )
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .watchRotaryScroll(listState),
                        contentPadding = listPadding,
                        verticalArrangement = verticalArrangement
                    ) {
                        content(true)
                    }
                    overlayContent?.invoke(this, listPadding)
                    Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                        roundEdgeButton()
                    }
                }
            }
        } else if (roundEdgeButton != null) {
            ScreenScaffold(
                scrollState = listState,
                edgeButton = roundEdgeButton,
                modifier = modifier
                    .fillMaxSize()
                    .background(WristMindColors.Background),
                contentPadding = roundBasePadding,
                timeText = {
                    TimeText { time ->
                        timeTextCurvedText(time)
                    }
                },
                scrollIndicator = {
                    ScrollIndicator(
                        state = listState,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .watchRotaryScroll(listState),
                        contentPadding = innerPadding,
                        verticalArrangement = verticalArrangement
                    ) {
                        content(true)
                    }
                    overlayContent?.invoke(this, innerPadding)
                }
            }
        } else {
            ScreenScaffold(
                scrollState = listState,
                modifier = modifier
                    .fillMaxSize()
                    .background(WristMindColors.Background),
                contentPadding = roundBasePadding,
                timeText = {
                    TimeText { time ->
                        timeTextCurvedText(time)
                    }
                },
                scrollIndicator = {
                    ScrollIndicator(
                        state = listState,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .watchRotaryScroll(listState),
                        contentPadding = innerPadding,
                        verticalArrangement = verticalArrangement
                    ) {
                        content(true)
                    }
                    overlayContent?.invoke(this, innerPadding)
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(WristMindColors.Background)
        ) {
            if (rectTopBar != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 6.dp, bottom = 4.dp)
                ) {
                    rectTopBar()
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val rectContentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = if (rectTopBar == null) 8.dp else 4.dp,
                    bottom = if (rectBottomBar == null) 8.dp else 6.dp
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .watchRotaryScroll(listState),
                    contentPadding = rectContentPadding,
                    verticalArrangement = verticalArrangement
                ) {
                    content(false)
                }
                RectangularLazyScrollIndicator(
                    listState = listState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp, top = 6.dp, bottom = 6.dp)
                )
                overlayContent?.invoke(this, rectContentPadding)
            }

            if (rectBottomBar != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 2.dp, bottom = 6.dp)
                ) {
                    rectBottomBar()
                }
            }
        }
    }
}

/**
 * Compact flat top bar tailored for rectangular watch screens (OPPO Watch 4 Pro).
 */
@Composable
fun RectWatchTitleBar(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val clockText by rememberClockString()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(WristMindColors.SurfaceLow)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = WristMindColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            trailing?.invoke()
            Text(
                text = clockText,
                style = MaterialTheme.typography.labelSmall,
                color = WristMindColors.TextSecondary
            )
        }
    }
}

@Composable
fun rememberClockString(): androidx.compose.runtime.State<String> {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val clockState = remember { mutableStateOf(LocalTime.now().format(formatter)) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalTime.now()
            clockState.value = now.format(formatter)
            val delayMs = ((60 - now.second) * 1000L).coerceIn(1_000L, 60_000L)
            delay(delayMs)
        }
    }
    return clockState
}

@Composable
fun RectangularLazyScrollIndicator(
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val layoutInfo = listState.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    if (totalItems == 0 || (!listState.canScrollBackward && !listState.canScrollForward)) return

    val visibleCount = layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    val thumbFraction = (visibleCount.toFloat() / totalItems.toFloat()).coerceIn(0.14f, 0.85f)
    val maxFirst = (totalItems - visibleCount).coerceAtLeast(1)
    val positionFraction = (listState.firstVisibleItemIndex.toFloat() / maxFirst.toFloat()).coerceIn(0f, 1f)

    VerticalBarIndicatorCanvas(
        thumbFraction = thumbFraction,
        positionFraction = positionFraction,
        modifier = modifier
    )
}

@Composable
fun RectangularColumnScrollIndicator(
    scrollState: ScrollState,
    modifier: Modifier = Modifier
) {
    val maxValue = scrollState.maxValue
    if (maxValue <= 0) return

    val thumbFraction = 0.28f
    val positionFraction = (scrollState.value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)

    VerticalBarIndicatorCanvas(
        thumbFraction = thumbFraction,
        positionFraction = positionFraction,
        modifier = modifier
    )
}

@Composable
private fun VerticalBarIndicatorCanvas(
    thumbFraction: Float,
    positionFraction: Float,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxHeight()
            .width(3.dp)
    ) {
        val trackWidth = size.width
        val trackHeight = size.height
        if (trackHeight <= 0f) return@Canvas
        val radius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.14f),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = radius
        )
        val thumbHeight = (trackHeight * thumbFraction).coerceAtLeast(14f)
        val thumbTop = (trackHeight - thumbHeight) * positionFraction
        drawRoundRect(
            color = WristMindColors.Accent.copy(alpha = 0.85f),
            topLeft = Offset(0f, thumbTop),
            size = Size(trackWidth, thumbHeight),
            cornerRadius = radius
        )
    }
}

/**
 * Adaptive primary bottom dock button hugging the bottom curve on round watches.
 */
@Composable
fun AdaptiveEdgeAction(
    label: String,
    isDanger: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null
) {
    val containerColor = if (isDanger) WristMindColors.ErrorContainer else WristMindColors.PrimaryButton
    val contentColor = if (isDanger) WristMindColors.Error else WristMindColors.OnAccent

    val haptic = rememberWatchHaptic()

    EdgeButton(
        onClick = {
            haptic(if (isDanger) WatchHaptic.DANGER else WatchHaptic.CONFIRM)
            onClick()
        },
        modifier = modifier,
        buttonSize = EdgeButtonSize.Small,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                icon?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1
                )
            }
        }
    }
}
