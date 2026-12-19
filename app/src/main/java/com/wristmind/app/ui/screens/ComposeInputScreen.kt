package com.wristmind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.RectangularColumnScrollIndicator
import com.wristmind.app.ui.components.SendIcon
import com.wristmind.app.ui.components.SparkleIcon
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.WatchPrimaryPillButton
import com.wristmind.app.ui.components.isRoundWatch
import com.wristmind.app.ui.components.watchHorizontalPadding
import com.wristmind.app.ui.components.watchRotaryScroll
import com.wristmind.app.ui.components.rememberWatchHaptic
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.coroutines.delay

@Composable
fun ComposeInputScreen(
    viewModel: MainViewModel,
    onSubmitted: () -> Unit
) {
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val composeDraft by viewModel.composeDraft.collectAsStateWithLifecycle()
    val isRound = isRoundWatch()
    val horizontalPadding = watchHorizontalPadding(isRound)

    var text by rememberSaveable { mutableStateOf(composeDraft.prefillText) }
    var agentEnabled by rememberSaveable { mutableStateOf(config.agentEnabled) }
    var didSubmit by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val haptic = rememberWatchHaptic()

    LaunchedEffect(composeDraft.prefillText, composeDraft.bannerLabel, composeDraft.isBranching) {
        if (composeDraft.prefillText.isNotEmpty()) {
            text = composeDraft.prefillText
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!didSubmit) {
                viewModel.clearComposeDraft()
            }
        }
    }

    fun submitCurrentText() {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        didSubmit = true
        keyboardController?.hide()
        viewModel.sendMessage(rawPrompt = trimmed, agentEnabledOverride = agentEnabled)
        onSubmitted()
    }

    LaunchedEffect(Unit) {
        delay(120L)
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WristMindColors.Background)
            .imePadding()
    ) {
        if (!isRound) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding, top = 6.dp, bottom = 2.dp)
            ) {
                RectWatchTitleBar(title = stringResource(R.string.input_title))
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .watchRotaryScroll(scrollState, requestFocusOnResume = false)
                    .padding(
                        top = if (isRound) 30.dp else 4.dp,
                        bottom = 6.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (composeDraft.bannerLabel != null) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = horizontalPadding)
                            .clip(CircleShape)
                            .background(WristMindColors.AccentContainer)
                            .clickable {
                                haptic(WatchHaptic.TAP)
                                viewModel.clearComposeDraft()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = composeDraft.bannerLabel!!,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = WristMindColors.AccentBright,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "✕",
                            style = MaterialTheme.typography.labelSmall,
                            color = WristMindColors.TextSecondary
                        )
                    }
                }

                if (config.quickPrompts.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = if (isRound) 28.dp else horizontalPadding + 2.dp)
                    ) {
                        items(
                            items = config.quickPrompts,
                            key = { it.id }
                        ) { qp ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(WristMindColors.Surface)
                                    .clickable {
                                        haptic(if (qp.autoSend) WatchHaptic.CONFIRM else WatchHaptic.TAP)
                                        if (qp.autoSend) {
                                            keyboardController?.hide()
                                            viewModel.sendMessage(
                                                rawPrompt = qp.prompt,
                                                agentEnabledOverride = agentEnabled
                                            )
                                            onSubmitted()
                                        } else {
                                            text = if (text.isBlank()) {
                                                qp.prompt
                                            } else if (text.startsWith(qp.prompt)) {
                                                text
                                            } else {
                                                "${qp.prompt}$text"
                                            }
                                            runCatching {
                                                focusRequester.requestFocus()
                                                keyboardController?.show()
                                            }
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = qp.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = WristMindColors.AccentBright,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding)
                        .heightIn(min = 72.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(WristMindColors.SurfaceLow)
                        .then(
                            if (text.isNotEmpty()) {
                                Modifier.border(1.dp, WristMindColors.AccentDim, RoundedCornerShape(20.dp))
                            } else {
                                Modifier
                            }
                        )
                        .clickable {
                            haptic(WatchHaptic.TAP)
                            runCatching {
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            }
                        }
                        .padding(horizontal = 13.dp, vertical = 10.dp)
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.input_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = WristMindColors.TextTertiary
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = if (text.isNotEmpty()) 24.dp else 0.dp)
                            .focusRequester(focusRequester),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = WristMindColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(WristMindColors.AccentBright),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = { submitCurrentText() }
                        ),
                        maxLines = 6
                    )

                    if (text.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(WristMindColors.SurfaceHigh)
                                .clickable {
                                    haptic(WatchHaptic.TAP)
                                    text = ""
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "✕",
                                style = MaterialTheme.typography.labelSmall,
                                color = WristMindColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (!isRound) {
                RectangularColumnScrollIndicator(
                    scrollState = scrollState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp, top = 6.dp, bottom = 6.dp)
                )
            }
        }

        // Always-reachable bottom action bar (remains visible above IME with adjustResize).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isRound) (if (isImeVisible) 22.dp else 34.dp) else horizontalPadding,
                    end = if (isRound) (if (isImeVisible) 22.dp else 34.dp) else horizontalPadding,
                    top = 4.dp,
                    bottom = if (isRound) (if (isImeVisible) 8.dp else 22.dp) else 6.dp
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (agentEnabled) WristMindColors.AccentContainer else WristMindColors.Surface
                    )
                    .clickable {
                    haptic(WatchHaptic.TAP)
                    agentEnabled = !agentEnabled
                }
                    .padding(horizontal = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SparkleIcon(
                    size = 11.dp,
                    tint = if (agentEnabled) WristMindColors.AccentBright else WristMindColors.TextTertiary
                )
                Text(
                    text = if (agentEnabled) "开" else "关",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (agentEnabled) WristMindColors.AccentBright else WristMindColors.TextSecondary,
                    maxLines = 1
                )
            }

            WatchPrimaryPillButton(
                label = stringResource(R.string.action_send),
                enabled = text.isNotBlank(),
                height = 36.dp,
                modifier = Modifier.weight(1f),
                icon = { SendIcon(size = 14.dp) },
                onClick = ::submitCurrentText
            )
        }
    }
}
