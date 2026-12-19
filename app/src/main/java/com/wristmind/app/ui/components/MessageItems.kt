package com.wristmind.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.agent.ToolCallStatus
import com.wristmind.app.agent.ToolCallTrace
import com.wristmind.app.agent.tools.CalculateTool
import com.wristmind.app.agent.tools.CountTextTool
import com.wristmind.app.agent.tools.FetchWebpageTool
import com.wristmind.app.agent.tools.TimeTool
import com.wristmind.app.agent.tools.WebSearchTool
import com.wristmind.app.ui.markdown.InlineSpan
import com.wristmind.app.ui.markdown.RenderBlock
import com.wristmind.app.ui.theme.LocalWristMindFontScale
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private val compactArgsJson = Json { ignoreUnknownKeys = true }

@Composable
fun UserMessageBubble(
    text: String,
    modifier: Modifier = Modifier
) {
    val maxWidthDp = (LocalConfiguration.current.screenWidthDp * 0.84f).dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidthDp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = 18.dp,
                        bottomEnd = 4.dp
                    )
                )
                .background(WristMindColors.SurfaceUserBubble)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = WristMindColors.TextPrimary
            )
        }
    }
}

@Composable
fun ThinkingCard(
    reasoning: String,
    isStreaming: Boolean,
    cardKey: String,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(cardKey) { mutableStateOf(false) }
    val haptic = rememberWatchHaptic()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(WristMindColors.SurfaceLow)
            .clickable {
                haptic(WatchHaptic.TAP)
                expanded = !expanded
            }
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SparkleIcon(size = 11.dp, tint = WristMindColors.AccentBright)
                Text(
                    text = if (isStreaming) {
                        stringResource(R.string.thinking_streaming)
                    } else {
                        stringResource(R.string.thinking_title)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = WristMindColors.AccentBright
                )
                if (isStreaming) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(10.dp),
                        strokeWidth = 1.5.dp
                    )
                }
            }
            ChevronIcon(
                expanded = expanded,
                size = 11.dp,
                tint = WristMindColors.TextSecondary
            )
        }

        if (!expanded && reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = reasoning.trim().replace('\n', ' '),
                style = MaterialTheme.typography.bodyExtraSmall,
                color = WristMindColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(visible = expanded && reasoning.isNotBlank()) {
            Column {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = reasoning.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = WristMindColors.TextSecondary
                )
            }
        }
    }
}

@Composable
fun ToolCallCard(
    trace: ToolCallTrace,
    cardKey: String,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(cardKey) { mutableStateOf(false) }
    val haptic = rememberWatchHaptic()
    val titleLabel = toolDisplayLabel(trace.name)
    val argSummary = remember(trace.name, trace.arguments) {
        extractArgumentSummary(trace.name, trace.arguments)
    }

    val containerColor = when (trace.status) {
        ToolCallStatus.ERROR -> WristMindColors.ErrorContainer
        ToolCallStatus.RUNNING -> WristMindColors.AccentContainer
        ToolCallStatus.DONE -> WristMindColors.SurfaceLow
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .clickable(enabled = !trace.resultPreview.isNullOrBlank() || trace.arguments.isNotBlank()) {
                haptic(WatchHaptic.TAP)
                expanded = !expanded
            }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolGlyph(
                toolName = trace.name,
                tint = when (trace.status) {
                    ToolCallStatus.ERROR -> WristMindColors.Error
                    ToolCallStatus.RUNNING -> WristMindColors.AccentBright
                    ToolCallStatus.DONE -> WristMindColors.Accent
                }
            )
            Text(
                text = titleLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = WristMindColors.TextPrimary,
                maxLines = 1
            )
            if (argSummary.isNotBlank()) {
                Text(
                    text = argSummary,
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = WristMindColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            when (trace.status) {
                ToolCallStatus.RUNNING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp
                    )
                }
                ToolCallStatus.DONE -> {
                    CheckIcon(size = 12.dp, tint = WristMindColors.Success)
                }
                ToolCallStatus.ERROR -> {
                    Text(
                        text = "!",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = WristMindColors.Error
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (trace.arguments.isNotBlank()) {
                    Text(
                        text = trace.arguments.trim(),
                        style = MaterialTheme.typography.bodyExtraSmall.copy(fontFamily = FontFamily.Monospace),
                        color = WristMindColors.TextTertiary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!trace.resultPreview.isNullOrBlank()) {
                    Text(
                        text = trace.resultPreview.trim(),
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = if (trace.status == ToolCallStatus.ERROR) {
                            WristMindColors.Error
                        } else {
                            WristMindColors.TextSecondary
                        },
                        maxLines = 10,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolGlyph(toolName: String, tint: Color) {
    when (toolName) {
        WebSearchTool.TOOL_NAME -> SearchIcon(size = 12.dp, tint = tint)
        CalculateTool.TOOL_NAME -> CalcIcon(size = 12.dp, tint = tint)
        CountTextTool.TOOL_NAME -> PenIcon(size = 12.dp, tint = tint)
        FetchWebpageTool.TOOL_NAME -> GlobeIcon(size = 12.dp, tint = tint)
        TimeTool.TOOL_NAME -> ClockIcon(size = 12.dp, tint = tint)
        else -> SparkleIcon(size = 12.dp, tint = tint)
    }
}

fun LazyListScope.assistantMarkdownBlocks(
    messageId: String,
    blocks: List<RenderBlock>,
    showStreamingCursor: Boolean = false
) {
    items(
        items = blocks,
        key = { block -> "$messageId:block:${block.index}" }
    ) { block ->
        val isLast = showStreamingCursor && block.index == blocks.lastOrNull()?.index
        MarkdownBlockItem(
            block = block,
            showStreamingCursor = isLast
        )
    }
}

@Composable
fun MarkdownBlockItem(
    block: RenderBlock,
    showStreamingCursor: Boolean = false,
    modifier: Modifier = Modifier
) {
    when (block) {
        is RenderBlock.Heading -> {
            val style = when {
                block.level <= 2 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(
                text = if (showStreamingCursor) "${block.text} ▍" else block.text,
                style = style,
                fontWeight = FontWeight.SemiBold,
                color = if (block.level == 1) WristMindColors.AccentBright else WristMindColors.TextPrimary,
                modifier = modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 1.dp)
            )
        }

        is RenderBlock.Paragraph -> {
            val annotated = remember(block.spans, showStreamingCursor) {
                buildInlineAnnotatedString(block.spans, showCursor = showStreamingCursor)
            }
            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium,
                color = WristMindColors.TextPrimary,
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
            )
        }

        is RenderBlock.CodeBlock -> {
            val fontScale = LocalWristMindFontScale.current
            val codeFontSize = (11.5f * fontScale).sp
            val hScroll = rememberScrollState()

            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WristMindColors.SurfaceCode)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (block.language.isNotBlank() || !block.isClosed) {
                    Text(
                        text = block.language.ifBlank { "code" },
                        style = MaterialTheme.typography.labelSmall,
                        color = WristMindColors.TextTertiary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                ) {
                    Text(
                        text = if (showStreamingCursor) "${block.code} ▍" else block.code,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            lineHeight = (15.5f * fontScale).sp
                        ),
                        color = WristMindColors.CodeText,
                        softWrap = false
                    )
                }
            }
        }

        is RenderBlock.BulletList -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                block.items.forEachIndexed { idx, itemSpans ->
                    val isLastBullet = showStreamingCursor && idx == block.items.lastIndex
                    val itemText = remember(itemSpans, isLastBullet) {
                        buildInlineAnnotatedString(itemSpans, showCursor = isLastBullet)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WristMindColors.AccentBright
                        )
                        Text(
                            text = itemText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = WristMindColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

fun buildInlineAnnotatedString(
    spans: List<InlineSpan>,
    showCursor: Boolean = false
): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            fontFamily = if (span.code) FontFamily.Monospace else null,
            color = when {
                span.code -> WristMindColors.CodeText
                span.isLink -> WristMindColors.AccentBright
                else -> WristMindColors.TextPrimary
            },
            background = if (span.code) WristMindColors.SurfaceHigh else Color.Unspecified,
            textDecoration = if (span.isLink) TextDecoration.Underline else null
        )
        withStyle(style) {
            append(span.text)
        }
    }
    if (showCursor) {
        withStyle(SpanStyle(color = WristMindColors.AccentBright, fontWeight = FontWeight.Bold)) {
            append(" ▍")
        }
    }
}

@Composable
fun PartialResponseBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.partial_badge),
        style = MaterialTheme.typography.labelSmall,
        color = WristMindColors.Warning,
        modifier = modifier
            .clip(CircleShape)
            .background(WristMindColors.SurfaceLow)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

@Composable
fun StreamingLoadingRow(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp
        )
        Text(
            text = stringResource(R.string.thinking_streaming),
            style = MaterialTheme.typography.bodySmall,
            color = WristMindColors.TextSecondary
        )
    }
}

@Composable
fun InlineBannerCard(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isError) WristMindColors.ErrorContainer else WristMindColors.AccentContainer
    val haptic = rememberWatchHaptic()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .clickable {
                haptic(WatchHaptic.TAP)
                onDismiss()
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) WristMindColors.Error else WristMindColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "✕",
            style = MaterialTheme.typography.labelSmall,
            color = WristMindColors.TextSecondary,
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

@Composable
private fun toolDisplayLabel(toolName: String): String = when (toolName) {
    WebSearchTool.TOOL_NAME -> stringResource(R.string.tool_web_search)
    CalculateTool.TOOL_NAME -> stringResource(R.string.tool_calculate)
    CountTextTool.TOOL_NAME -> stringResource(R.string.tool_count_text)
    FetchWebpageTool.TOOL_NAME -> stringResource(R.string.tool_fetch_webpage)
    TimeTool.TOOL_NAME -> stringResource(R.string.tool_get_time)
    else -> toolName
}

private fun extractArgumentSummary(toolName: String, rawArguments: String): String {
    val trimmed = rawArguments.trim()
    if (trimmed.isEmpty() || trimmed == "{}") {
        return if (toolName == TimeTool.TOOL_NAME) "本地时间" else ""
    }
    val parsedObj = runCatching {
        compactArgsJson.parseToJsonElement(trimmed) as? JsonObject
    }.getOrNull()

    if (parsedObj != null && toolName == CountTextTool.TOOL_NAME) {
        val modeLabel = when ((parsedObj["mode"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()) {
            "chinese" -> "中文"
            "english" -> "英文"
            else -> ""
        }
        val targetLabel = (parsedObj["target"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { "目标$it" }
            ?: ""
        val parts = listOf(modeLabel, targetLabel).filter { it.isNotEmpty() }
        return if (parts.isNotEmpty()) parts.joinToString(" · ") else "统计正文"
    }

    if (parsedObj != null) {
        val preferredKeys = listOf("query", "expression", "url", "q", "expr")
        for (key in preferredKeys) {
            val value = parsedObj[key]?.jsonPrimitive?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) {
                return value.take(48)
            }
        }
        val firstValue = parsedObj.values.firstOrNull()?.toString()?.trim('"')
        if (!firstValue.isNullOrBlank()) {
            return firstValue.take(48)
        }
    }
    return trimmed.take(48)
}
