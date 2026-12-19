package com.wristmind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.agent.tools.CountTextTool
import com.wristmind.app.data.config.FontScaleOption
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.assistantMarkdownBlocks
import com.wristmind.app.ui.components.rememberWatchHaptic
import com.wristmind.app.ui.markdown.IncrementalMarkdownParser
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    DisposableEffect(Unit) {
        viewModel.setReaderActive(true)
        onDispose {
            viewModel.setReaderActive(false)
        }
    }

    val message by viewModel.readerMessage.collectAsStateWithLifecycle()
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptic = rememberWatchHaptic()

    val currentMessage = message
    if (currentMessage == null) {
        AdaptiveWatchListScaffold(
            listState = listState,
            rectTopBar = {
                RectWatchTitleBar(title = stringResource(R.string.reader_title))
            }
        ) {
            item(key = "reader_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.reader_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary
                    )
                }
            }
            item(key = "reader_back") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    ReaderPillButton(
                        label = stringResource(R.string.action_back),
                        onClick = {
                            haptic(WatchHaptic.TAP)
                            onBack()
                        }
                    )
                }
            }
        }
        return
    }

    val blocks = remember(currentMessage.content) {
        IncrementalMarkdownParser.parse(currentMessage.content)
    }
    val metrics = remember(currentMessage.content) {
        CountTextTool.analyzeText(currentMessage.content)
    }
    val totalBlocks = blocks.size.coerceAtLeast(1)
    val currentBlock by remember(totalBlocks) {
        derivedStateOf {
            // Item 0 is the spacer clearing the pinned status pill.
            listState.firstVisibleItemIndex.coerceIn(1, totalBlocks)
        }
    }
    val countSuffix = if (metrics.mode == CountTextTool.MODE_CHINESE) "字" else "词"
    val statusLabel = "第 $currentBlock/$totalBlocks 段 · ${metrics.primaryCount}$countSuffix"

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectWatchTitleBar(title = stringResource(R.string.reader_title))
        },
        overlayContent = { _ ->
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .clip(CircleShape)
                    .background(WristMindColors.SurfaceHigh.copy(alpha = 0.94f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(WristMindColors.Success)
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = WristMindColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) { _ ->
        item(key = "reader_top_spacer") {
            Spacer(modifier = Modifier.height(22.dp))
        }

        assistantMarkdownBlocks(
            messageId = "reader:${currentMessage.id}",
            blocks = blocks,
            showStreamingCursor = false
        )

        item(key = "reader_controls") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderPillButton(
                    label = "A-",
                    enabled = config.fontScale != FontScaleOption.SMALL,
                    onClick = {
                        haptic(WatchHaptic.TAP)
                        val prev = when (config.fontScale) {
                            FontScaleOption.LARGE -> FontScaleOption.MEDIUM
                            FontScaleOption.MEDIUM -> FontScaleOption.SMALL
                            FontScaleOption.SMALL -> FontScaleOption.SMALL
                        }
                        viewModel.setFontScale(prev)
                    }
                )
                ReaderPillButton(
                    label = stringResource(R.string.reader_scroll_top),
                    onClick = {
                        haptic(WatchHaptic.TAP)
                        scope.launch {
                            listState.animateScrollToItem(0)
                        }
                    }
                )
                ReaderPillButton(
                    label = "A+",
                    enabled = config.fontScale != FontScaleOption.LARGE,
                    onClick = {
                        haptic(WatchHaptic.TAP)
                        val next = when (config.fontScale) {
                            FontScaleOption.SMALL -> FontScaleOption.MEDIUM
                            FontScaleOption.MEDIUM -> FontScaleOption.LARGE
                            FontScaleOption.LARGE -> FontScaleOption.LARGE
                        }
                        viewModel.setFontScale(next)
                    }
                )
            }
        }
    }
}

@Composable
private fun ReaderPillButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (enabled) WristMindColors.SurfaceHigh else WristMindColors.SurfaceLow
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (enabled) WristMindColors.TextPrimary else WristMindColors.TextTertiary,
            maxLines = 1
        )
    }
}
