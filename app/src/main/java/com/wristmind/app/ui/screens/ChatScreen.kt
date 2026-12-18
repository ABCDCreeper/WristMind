package com.wristmind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.agent.ToolCallTrace
import com.wristmind.app.data.chat.ContextWindowBuilder
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.ToolTraceCodec
import com.wristmind.app.ui.components.AdaptiveEdgeAction
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.InlineBannerCard
import com.wristmind.app.ui.components.PartialResponseBadge
import com.wristmind.app.ui.components.StreamingLoadingRow
import com.wristmind.app.ui.components.ThinkingCard
import com.wristmind.app.ui.components.ToolCallCard
import com.wristmind.app.ui.components.UserMessageBubble
import com.wristmind.app.ui.components.assistantMarkdownBlocks
import com.wristmind.app.ui.components.isRoundWatch
import com.wristmind.app.ui.components.rememberClockString
import com.wristmind.app.ui.markdown.IncrementalMarkdownParser
import com.wristmind.app.ui.markdown.RenderBlock
import com.wristmind.app.ui.theme.WristMindColors
import kotlinx.coroutines.launch

private sealed interface PersistedRenderItem {
    val entity: MessageEntity

    data class User(override val entity: MessageEntity) : PersistedRenderItem

    data class ToolTraces(
        override val entity: MessageEntity,
        val traces: List<ToolCallTrace>
    ) : PersistedRenderItem

    data class Assistant(
        override val entity: MessageEntity,
        val blocks: List<RenderBlock>
    ) : PersistedRenderItem
}

@Composable
fun ChatScreen(
    viewModel: MainViewModel,
    onNavigateInput: () -> Unit,
    onNavigateHistory: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateLanConfig: () -> Unit
) {
    val activeModel by viewModel.activeModel.collectAsStateWithLifecycle()
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val persistedMessages by viewModel.persistedMessages.collectAsStateWithLifecycle()
    val liveTurnState by viewModel.liveTurnState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val chatBanner by viewModel.chatBanner.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()

    val renderedPersisted = remember(persistedMessages) {
        persistedMessages.map { entity ->
            when (entity.role) {
                ContextWindowBuilder.ROLE_TOOL -> PersistedRenderItem.ToolTraces(
                    entity = entity,
                    traces = ToolTraceCodec.decode(entity.toolCallsJson)
                )
                ContextWindowBuilder.ROLE_ASSISTANT -> PersistedRenderItem.Assistant(
                    entity = entity,
                    blocks = IncrementalMarkdownParser.parse(entity.content)
                )
                else -> PersistedRenderItem.User(entity = entity)
            }
        }
    }

    val liveTurn = liveTurnState?.takeIf { it.conversationId == activeConversationId }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var autoScrollEnabled by remember { mutableStateOf(true) }
    var programmaticScroll by remember { mutableStateOf(false) }

    LaunchedEffect(activeConversationId) {
        autoScrollEnabled = true
    }

    LaunchedEffect(isGenerating) {
        if (isGenerating) {
            autoScrollEnabled = true
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.canScrollForward,
                listState.layoutInfo.totalItemsCount
            )
        }.collect { (scrolling, canScrollForward, _) ->
            if (scrolling && !programmaticScroll) {
                autoScrollEnabled = !canScrollForward
            } else if (!scrolling && !canScrollForward) {
                autoScrollEnabled = true
            }
        }
    }

    val scrollTrigger = Triple(
        renderedPersisted.size,
        liveTurn?.content?.length ?: 0,
        (liveTurn?.reasoning?.length ?: 0) + (liveTurn?.toolCalls?.size ?: 0) * 1000
    )

    LaunchedEffect(activeConversationId, scrollTrigger, chatBanner, autoScrollEnabled) {
        if (!autoScrollEnabled) return@LaunchedEffect
        if (renderedPersisted.isEmpty() && liveTurn == null && chatBanner == null) return@LaunchedEffect
        val totalItems = listState.layoutInfo.totalItemsCount
        if (totalItems > 0) {
            programmaticScroll = true
            try {
                listState.scrollToItem(totalItems - 1)
            } finally {
                programmaticScroll = false
            }
        }
    }

    val modelLabel = activeModel?.model?.displayName ?: stringResource(R.string.model_unconfigured)

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            ChatCompactHeader(
                modelName = modelLabel,
                isModelConfigured = activeModel != null,
                agentEnabled = config.agentEnabled,
                showClock = true,
                onModelClick = onNavigateSettings,
                onHistoryClick = onNavigateHistory,
                onNewChatClick = viewModel::newConversation,
                onSettingsClick = onNavigateSettings
            )
        },
        roundEdgeButton = {
            AdaptiveEdgeAction(
                label = stringResource(if (isGenerating) R.string.action_stop else R.string.action_input),
                isDanger = isGenerating,
                onClick = {
                    if (isGenerating) viewModel.stopGeneration() else onNavigateInput()
                }
            )
        },
        rectBottomBar = {
            Button(
                onClick = {
                    if (isGenerating) viewModel.stopGeneration() else onNavigateInput()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isGenerating) WristMindColors.ErrorContainer else WristMindColors.Accent,
                    contentColor = if (isGenerating) WristMindColors.Error else WristMindColors.OnAccent
                )
            ) {
                Text(
                    text = stringResource(if (isGenerating) R.string.action_stop else R.string.action_input),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        },
        overlayContent = { innerPadding ->
            if (!autoScrollEnabled && listState.canScrollForward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = if (isRoundWatch()) 18.dp else 10.dp,
                            bottom = innerPadding.calculateBottomPadding() + 4.dp
                        )
                        .clip(CircleShape)
                        .background(WristMindColors.SurfaceHigh)
                        .border(1.dp, WristMindColors.AccentDim, CircleShape)
                        .clickable {
                            autoScrollEnabled = true
                            scope.launch {
                                val total = listState.layoutInfo.totalItemsCount
                                if (total > 0) {
                                    programmaticScroll = true
                                    try {
                                        listState.animateScrollToItem(total - 1)
                                    } finally {
                                        programmaticScroll = false
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "↓",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = WristMindColors.Accent
                    )
                }
            }
        }
    ) { isRound ->
        if (isRound) {
            item(key = "chat_round_header") {
                ChatCompactHeader(
                    modelName = modelLabel,
                    isModelConfigured = activeModel != null,
                    agentEnabled = config.agentEnabled,
                    showClock = false,
                    onModelClick = onNavigateSettings,
                    onHistoryClick = onNavigateHistory,
                    onNewChatClick = viewModel::newConversation,
                    onSettingsClick = onNavigateSettings
                )
            }
        }

        if (renderedPersisted.isEmpty() && liveTurn == null) {
            item(key = "chat_empty_state") {
                ChatEmptyStateCard(
                    activeModelName = activeModel?.model?.displayName,
                    onNavigateLanConfig = onNavigateLanConfig,
                    onNavigateSettings = onNavigateSettings
                )
            }
        } else {
            for (itemData in renderedPersisted) {
                when (itemData) {
                    is PersistedRenderItem.User -> {
                        item(key = "msg:${itemData.entity.id}") {
                            UserMessageBubble(text = itemData.entity.content)
                        }
                    }

                    is PersistedRenderItem.ToolTraces -> {
                        items(
                            items = itemData.traces,
                            key = { trace -> "msg:${itemData.entity.id}:tool:${trace.id}" }
                        ) { trace ->
                            ToolCallCard(
                                trace = trace,
                                cardKey = "msg:${itemData.entity.id}:tool:${trace.id}"
                            )
                        }
                    }

                    is PersistedRenderItem.Assistant -> {
                        val entity = itemData.entity
                        if (entity.reasoning.isNotBlank()) {
                            item(key = "msg:${entity.id}:thinking") {
                                ThinkingCard(
                                    reasoning = entity.reasoning,
                                    isStreaming = false,
                                    cardKey = "msg:${entity.id}:thinking"
                                )
                            }
                        }
                        if (itemData.blocks.isNotEmpty()) {
                            assistantMarkdownBlocks(
                                messageId = entity.id,
                                blocks = itemData.blocks,
                                showStreamingCursor = false
                            )
                        }
                        if (entity.isPartial) {
                            item(key = "msg:${entity.id}:partial") {
                                PartialResponseBadge()
                            }
                        }
                    }
                }
            }

            if (liveTurn != null) {
                if (liveTurn.reasoning.isNotBlank()) {
                    item(key = "live:thinking") {
                        ThinkingCard(
                            reasoning = liveTurn.reasoning,
                            isStreaming = liveTurn.isGenerating && liveTurn.content.isEmpty(),
                            cardKey = "live:${liveTurn.conversationId}:thinking"
                        )
                    }
                }
                if (liveTurn.toolCalls.isNotEmpty()) {
                    items(
                        items = liveTurn.toolCalls,
                        key = { trace -> "live:tool:${trace.id}" }
                    ) { trace ->
                        ToolCallCard(
                            trace = trace,
                            cardKey = "live:${liveTurn.conversationId}:tool:${trace.id}"
                        )
                    }
                }
                if (liveTurn.contentBlocks.isNotEmpty()) {
                    assistantMarkdownBlocks(
                        messageId = "live",
                        blocks = liveTurn.contentBlocks,
                        showStreamingCursor = liveTurn.isGenerating
                    )
                } else if (liveTurn.isGenerating && liveTurn.toolCalls.isEmpty() && liveTurn.reasoning.isEmpty()) {
                    item(key = "live:loading") {
                        StreamingLoadingRow()
                    }
                }
            }

            if (isRound && renderedPersisted.size >= 4) {
                item(key = "round_footer_nav") {
                    ChatQuickNavRow(
                        onHistoryClick = onNavigateHistory,
                        onNewChatClick = viewModel::newConversation,
                        onSettingsClick = onNavigateSettings,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        if (chatBanner != null) {
            item(key = "chat_banner") {
                InlineBannerCard(
                    message = chatBanner!!.message,
                    isError = chatBanner!!.isError,
                    onDismiss = viewModel::dismissChatBanner
                )
            }
        }

        item(key = "bottom_anchor") {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
private fun ChatCompactHeader(
    modelName: String,
    isModelConfigured: Boolean,
    agentEnabled: Boolean,
    showClock: Boolean,
    onModelClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(WristMindColors.SurfaceLow)
                    .border(
                        width = 1.dp,
                        color = if (isModelConfigured) WristMindColors.OutlineSubtle else WristMindColors.Warning.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable(onClick = onModelClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !isModelConfigured -> WristMindColors.Warning
                                agentEnabled -> WristMindColors.Success
                                else -> WristMindColors.TextTertiary
                            }
                        )
                )
                Text(
                    text = modelName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (isModelConfigured) WristMindColors.TextPrimary else WristMindColors.Warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showClock) {
                val clockText by rememberClockString()
                Text(
                    text = clockText,
                    style = MaterialTheme.typography.labelSmall,
                    color = WristMindColors.TextSecondary
                )
            }
        }

        ChatQuickNavRow(
            onHistoryClick = onHistoryClick,
            onNewChatClick = onNewChatClick,
            onSettingsClick = onSettingsClick
        )
    }
}

@Composable
private fun ChatQuickNavRow(
    onHistoryClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HeaderNavPill(
            label = stringResource(R.string.nav_history),
            onClick = onHistoryClick,
            modifier = Modifier.weight(1f)
        )
        HeaderNavPill(
            label = stringResource(R.string.action_new_chat),
            onClick = onNewChatClick,
            modifier = Modifier.weight(1f)
        )
        HeaderNavPill(
            label = stringResource(R.string.nav_settings),
            onClick = onSettingsClick,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HeaderNavPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(WristMindColors.Surface)
            .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = WristMindColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun ChatEmptyStateCard(
    activeModelName: String?,
    onNavigateLanConfig: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(WristMindColors.SurfaceLow)
            .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.welcome_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = WristMindColors.TextPrimary,
            textAlign = TextAlign.Center
        )

        if (activeModelName == null) {
            Text(
                text = stringResource(R.string.welcome_need_config),
                style = MaterialTheme.typography.bodySmall,
                color = WristMindColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onNavigateLanConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WristMindColors.Accent,
                    contentColor = WristMindColors.OnAccent
                )
            ) {
                Text(
                    text = stringResource(R.string.nav_lan_config),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            OutlinedButton(
                onClick = onNavigateSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_import_json),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        } else {
            Text(
                text = "就绪 · $activeModelName",
                style = MaterialTheme.typography.bodySmall,
                color = WristMindColors.Accent,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.welcome_ready_hint),
                style = MaterialTheme.typography.bodyExtraSmall,
                color = WristMindColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
