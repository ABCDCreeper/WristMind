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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.RectangularColumnScrollIndicator
import com.wristmind.app.ui.components.isRoundWatch
import com.wristmind.app.ui.components.watchHorizontalPadding
import com.wristmind.app.ui.components.watchRotaryScroll
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.coroutines.delay

@Composable
fun ComposeInputScreen(
    viewModel: MainViewModel,
    onSubmitted: () -> Unit
) {
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val isRound = isRoundWatch()
    val horizontalPadding = watchHorizontalPadding(isRound)

    var text by rememberSaveable { mutableStateOf("") }
    var agentEnabled by rememberSaveable { mutableStateOf(config.agentEnabled) }

    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    fun submitCurrentText() {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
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
                        top = if (isRound) 28.dp else 4.dp,
                        bottom = 6.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (config.quickPrompts.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        contentPadding = PaddingValues(horizontal = if (isRound) 24.dp else horizontalPadding + 2.dp)
                    ) {
                        items(
                            items = config.quickPrompts,
                            key = { it.id }
                        ) { qp ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(WristMindColors.SurfaceHigh)
                                    .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(10.dp))
                                    .clickable {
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
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = qp.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WristMindColors.Accent,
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
                        .heightIn(min = 68.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WristMindColors.SurfaceLow)
                        .border(
                            width = 1.dp,
                            color = if (text.isNotEmpty()) WristMindColors.Accent else WristMindColors.Outline,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            runCatching {
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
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
                            .padding(end = if (text.isNotEmpty()) 20.dp else 0.dp)
                            .focusRequester(focusRequester),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = WristMindColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(WristMindColors.Accent),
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
                                .clip(RoundedCornerShape(6.dp))
                                .background(WristMindColors.SurfaceHigh)
                                .clickable { text = "" }
                                .padding(horizontal = 5.dp, vertical = 2.dp)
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
                    start = if (isRound) (if (isImeVisible) 22.dp else 36.dp) else horizontalPadding,
                    end = if (isRound) (if (isImeVisible) 22.dp else 36.dp) else horizontalPadding,
                    top = 4.dp,
                    bottom = if (isRound) (if (isImeVisible) 8.dp else 24.dp) else 6.dp
                ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(
                        if (agentEnabled) WristMindColors.AccentContainer else WristMindColors.SurfaceLow
                    )
                    .border(
                        width = 1.dp,
                        color = if (agentEnabled) WristMindColors.AccentDim else WristMindColors.OutlineSubtle,
                        shape = RoundedCornerShape(17.dp)
                    )
                    .clickable { agentEnabled = !agentEnabled }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(if (agentEnabled) R.string.agent_on else R.string.agent_off),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (agentEnabled) WristMindColors.Accent else WristMindColors.TextSecondary,
                    maxLines = 1
                )
            }

            Button(
                onClick = ::submitCurrentText,
                enabled = text.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
                shape = RoundedCornerShape(17.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WristMindColors.Accent,
                    contentColor = WristMindColors.OnAccent,
                    disabledContainerColor = WristMindColors.SurfaceHigh,
                    disabledContentColor = WristMindColors.TextTertiary
                )
            ) {
                Text(
                    text = stringResource(R.string.action_send),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}
