package com.wristmind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.agent.ToolCallTrace
import com.wristmind.app.data.chat.BranchInfo
import com.wristmind.app.data.chat.ContextWindowBuilder
import com.wristmind.app.data.config.PromptPreset
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.StatusBanner
import com.wristmind.app.ui.ToolTraceCodec
import com.wristmind.app.ui.components.AdaptiveEdgeAction
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.AdaptiveWatchStaticScaffold
import com.wristmind.app.ui.components.ArrowDownIcon
import com.wristmind.app.ui.components.HistoryIcon
import com.wristmind.app.ui.components.ImportIcon
import com.wristmind.app.ui.components.InlineBannerCard
import com.wristmind.app.ui.components.NewChatIcon
import com.wristmind.app.ui.components.PartialResponseBadge
import com.wristmind.app.ui.components.PenIcon
import com.wristmind.app.ui.components.QrCodeIcon
import com.wristmind.app.ui.components.SettingsIcon
import com.wristmind.app.ui.components.SparkleIcon
import com.wristmind.app.ui.components.StopIcon
import com.wristmind.app.ui.components.StreamingLoadingRow
import com.wristmind.app.ui.components.ThinkingCard
import com.wristmind.app.ui.components.ToolCallCard
import com.wristmind.app.ui.components.UserMessageBubble
import com.wristmind.app.ui.components.WatchCircleIconButton
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.WatchPrimaryPillButton
import com.wristmind.app.ui.components.WatchTonalPillButton
import com.wristmind.app.ui.components.assistantMarkdownBlocks
import com.wristmind.app.ui.components.isRoundWatch
import com.wristmind.app.ui.components.rememberClockString
import com.wristmind.app.ui.components.rememberWatchHaptic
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
    onNewChat: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateLanConfig: () -> Unit,
    onOpenReader: (String) -> Unit,
    onBranchToInput: () -> Unit
) {
    val activeModel by viewModel.activeModel.collectAsStateWithLifecycle()
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val persistedMessages by viewModel.persistedMessages.collectAsStateWithLifecycle()
    val activeBranchMap by viewModel.activeBranchMap.collectAsStateWithLifecycle()
    val liveTurnState by viewModel.liveTurnState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val chatBanner by viewModel.chatBanner.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    var expandedUserActionsId by remember(activeConversationId) { mutableStateOf<String?>(null) }
    val haptic = rememberWatchHaptic()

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
    val modelLabel = activeModel?.model?.displayName ?: stringResource(R.string.model_unconfigured)
    val hasMessages = renderedPersisted.isNotEmpty() || liveTurn != null

    if (!hasMessages) {
        ChatEmptyScreen(
            activeModelName = activeModel?.model?.displayName,
            modelLabel = modelLabel,
            agentEnabled = config.agentEnabled,
            activePreset = config.activePromptPreset,
            onCyclePreset = {
                val all = PromptPreset.entries
                val next = all[(all.indexOf(config.activePromptPreset) + 1) % all.size]
                viewModel.setPromptPreset(next)
            },
            chatBanner = chatBanner,
            onDismissBanner = viewModel::dismissChatBanner,
            onNavigateInput = onNavigateInput,
            onNavigateHistory = onNavigateHistory,
            onNewChat = onNewChat,
            onNavigateSettings = onNavigateSettings,
            onNavigateLanConfig = onNavigateLanConfig,
            onImportLocalJson = viewModel::importLocalJsonFile
        )
        return
    }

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
        val totalItems = listState.layoutInfo.totalItemsCount
        if (totalItems > 0) {
            programmaticScroll = true
            try {
                listState.scrollToItem(totalItems - 1, scrollOffset = Int.MAX_VALUE)
            } finally {
                programmaticScroll = false
            }
        }
    }

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectChatTopBar(
                modelName = modelLabel,
                isModelConfigured = activeModel != null,
                agentEnabled = config.agentEnabled,
                onModelClick = onNavigateSettings,
                onHistoryClick = onNavigateHistory,
                onNewChatClick = onNewChat,
                onSettingsClick = onNavigateSettings
            )
        },
        roundEdgeButton = {
            AdaptiveEdgeAction(
                label = stringResource(if (isGenerating) R.string.action_stop else R.string.action_input),
                isDanger = isGenerating,
                icon = {
                    if (isGenerating) StopIcon(size = 13.dp) else PenIcon(size = 14.dp)
                },
                onClick = {
                    if (isGenerating) viewModel.stopGeneration() else onNavigateInput()
                }
            )
        },
        pinRoundEdgeButton = isGenerating,
        rectBottomBar = {
            WatchPrimaryPillButton(
                label = stringResource(if (isGenerating) R.string.action_stop else R.string.action_input),
                isDanger = isGenerating,
                height = 38.dp,
                modifier = Modifier.fillMaxWidth(),
                icon = {
                    if (isGenerating) StopIcon(size = 13.dp) else PenIcon(size = 14.dp)
                },
                onClick = {
                    if (isGenerating) viewModel.stopGeneration() else onNavigateInput()
                }
            )
        },
        overlayContent = { innerPadding ->
            if (!autoScrollEnabled && listState.canScrollForward) {
                val isRound = isRoundWatch()
                val haptic = rememberWatchHaptic()
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = if (isRound) 24.dp else 10.dp,
                            bottom = if (isRound) 44.dp else innerPadding.calculateBottomPadding() + 6.dp
                        )
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(WristMindColors.SurfaceHigh)
                        .clickable {
                            haptic(WatchHaptic.TAP)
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
                        },
                    contentAlignment = Alignment.Center
                ) {
                    ArrowDownIcon(size = 14.dp, tint = WristMindColors.AccentBright)
                }
            }
        }
    ) { isRound ->
        if (isRound) {
            item(key = "chat_round_header") {
                RoundChatCompactHeader(
                    modelName = modelLabel,
                    isModelConfigured = activeModel != null,
                    agentEnabled = config.agentEnabled,
                    onModelClick = onNavigateSettings,
                    onHistoryClick = onNavigateHistory,
                    onNewChatClick = onNewChat,
                    onSettingsClick = onNavigateSettings
                )
            }
        }

        val lastPersistedAssistantId = renderedPersisted
            .lastOrNull { it is PersistedRenderItem.Assistant }
            ?.entity
            ?.id
        var userTurnNumber = 0
        for ((itemIndex, itemData) in renderedPersisted.withIndex()) {
            when (itemData) {
                is PersistedRenderItem.User -> {
                    userTurnNumber++
                    val entity = itemData.entity
                    val branchInfo = activeBranchMap[entity.id]
                    val isLastPersisted = itemIndex == renderedPersisted.lastIndex
                    val showEdit = expandedUserActionsId == entity.id
                    item(key = "msg:${entity.id}") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            UserMessageBubble(
                                text = entity.content,
                                modifier = Modifier.clickable {
                                    haptic(WatchHaptic.TAP)
                                    expandedUserActionsId = if (showEdit) null else entity.id
                                }
                            )
                            if (branchInfo != null || showEdit || (isLastPersisted && !isGenerating)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (branchInfo != null) {
                                        BranchSwitcherChip(
                                            info = branchInfo,
                                            enabled = !isGenerating,
                                            onPrev = { viewModel.switchBranch(branchInfo.branchNodeId, -1) },
                                            onNext = { viewModel.switchBranch(branchInfo.branchNodeId, +1) }
                                        )
                                    }
                                    if (showEdit && !isGenerating) {
                                        CompactMessageActionChip(
                                            label = stringResource(R.string.action_edit_prompt),
                                            onClick = {
                                                expandedUserActionsId = null
                                                viewModel.prepareEditUserMessage(entity)
                                                onBranchToInput()
                                            }
                                        )
                                    }
                                    if (isLastPersisted && !isGenerating) {
                                        CompactMessageActionChip(
                                            label = stringResource(R.string.action_retry),
                                            onClick = {
                                                expandedUserActionsId = null
                                                viewModel.retryFromMessage(entity.id)
                                            }
                                        )
                                    }
                                }
                            }
                        }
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
                    val turnNo = userTurnNumber.coerceAtLeast(1)
                    val branchInfo = activeBranchMap[entity.id]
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
                    if (!isGenerating) {
                        item(key = "msg:${entity.id}:actions") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.Start),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (entity.content.isNotBlank()) {
                                        CompactMessageActionChip(
                                            label = stringResource(R.string.action_read),
                                            highlight = true,
                                            onClick = { onOpenReader(entity.id) }
                                        )
                                    }
                                    CompactMessageActionChip(
                                        label = stringResource(R.string.action_retry),
                                        onClick = { viewModel.retryFromMessage(entity.id) }
                                    )
                                    CompactMessageActionChip(
                                        label = stringResource(R.string.action_branch),
                                        onClick = {
                                            viewModel.prepareBranchFromAssistant(entity.id, turnNo)
                                            onBranchToInput()
                                        }
                                    )
                                }
                                if (branchInfo != null) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        BranchSwitcherChip(
                                            info = branchInfo,
                                            enabled = true,
                                            onPrev = { viewModel.switchBranch(branchInfo.branchNodeId, -1) },
                                            onNext = { viewModel.switchBranch(branchInfo.branchNodeId, +1) }
                                        )
                                    }
                                }
                                if (entity.id == lastPersistedAssistantId) {
                                    QuickFollowUpRow(
                                        onSendFollowUp = { prompt ->
                                            viewModel.sendMessage(prompt)
                                        }
                                    )
                                }
                            }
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                ) {
                    WatchCircleIconButton(
                        size = 34.dp,
                        onClick = onNavigateHistory,
                        icon = { HistoryIcon(size = 14.dp) }
                    )
                    WatchCircleIconButton(
                        size = 34.dp,
                        onClick = onNewChat,
                        icon = { NewChatIcon(size = 14.dp) }
                    )
                    WatchCircleIconButton(
                        size = 34.dp,
                        onClick = onNavigateSettings,
                        icon = { SettingsIcon(size = 14.dp) }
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
private fun ChatEmptyScreen(
    activeModelName: String?,
    modelLabel: String,
    agentEnabled: Boolean,
    activePreset: PromptPreset,
    onCyclePreset: () -> Unit,
    chatBanner: StatusBanner?,
    onDismissBanner: () -> Unit,
    onNavigateInput: () -> Unit,
    onNavigateHistory: () -> Unit,
    onNewChat: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateLanConfig: () -> Unit,
    onImportLocalJson: () -> Unit
) {
    val isConfigured = activeModelName != null
    val haptic = rememberWatchHaptic()

    AdaptiveWatchStaticScaffold(
        rectTopBar = {
            RectChatTopBar(
                modelName = modelLabel,
                isModelConfigured = isConfigured,
                agentEnabled = agentEnabled,
                onModelClick = onNavigateSettings,
                onHistoryClick = onNavigateHistory,
                onNewChatClick = onNewChat,
                onSettingsClick = onNavigateSettings
            )
        },
        roundEdgeButton = if (isConfigured) {
            {
                AdaptiveEdgeAction(
                    label = stringResource(R.string.action_ask),
                    icon = { PenIcon(size = 14.dp) },
                    onClick = onNavigateInput
                )
            }
        } else null,
        rectBottomBar = if (isConfigured) {
            {
                WatchPrimaryPillButton(
                    label = stringResource(R.string.action_ask),
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth(),
                    icon = { PenIcon(size = 14.dp) },
                    onClick = onNavigateInput
                )
            }
        } else null
    ) { isRound ->
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isConfigured) 10.dp else 8.dp, Alignment.CenterVertically)
        ) {
            if (!isConfigured) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(WristMindColors.AccentContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        SparkleIcon(size = 14.dp, tint = WristMindColors.AccentBright)
                    }
                    Text(
                        text = stringResource(R.string.welcome_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = WristMindColors.TextPrimary
                    )
                }

                Text(
                    text = if (chatBanner != null) chatBanner.message else stringResource(R.string.welcome_scan_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (chatBanner?.isError == true) WristMindColors.Error else WristMindColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = if (isRound) 16.dp else 6.dp)
                        .clickable(enabled = chatBanner != null) {
                            haptic(WatchHaptic.TAP)
                            onDismissBanner()
                        }
                )

                WatchPrimaryPillButton(
                    label = stringResource(R.string.nav_lan_config),
                    icon = { QrCodeIcon(size = 14.dp) },
                    modifier = Modifier.widthIn(min = 132.dp, max = 152.dp),
                    onClick = onNavigateLanConfig
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WatchTonalPillButton(
                        label = stringResource(R.string.nav_settings),
                        height = 32.dp,
                        icon = { SettingsIcon(size = 13.dp) },
                        onClick = onNavigateSettings
                    )
                    WatchTonalPillButton(
                        label = stringResource(R.string.action_import_short),
                        height = 32.dp,
                        icon = { ImportIcon(size = 13.dp) },
                        onClick = onImportLocalJson
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModelStatusPill(
                        modelName = modelLabel,
                        isModelConfigured = true,
                        agentEnabled = agentEnabled,
                        onClick = onNavigateSettings,
                        modifier = Modifier.widthIn(max = if (isRound) 118.dp else 170.dp)
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (activePreset == PromptPreset.GENERAL) {
                                    WristMindColors.SurfaceLow
                                } else {
                                    WristMindColors.AccentContainer
                                }
                            )
                            .clickable {
                                haptic(WatchHaptic.TAP)
                                onCyclePreset()
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = activePreset.shortLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (activePreset == PromptPreset.GENERAL) {
                                WristMindColors.TextSecondary
                            } else {
                                WristMindColors.AccentBright
                            },
                            maxLines = 1
                        )
                    }
                }

                if (isRound) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WatchCircleIconButton(
                            size = 40.dp,
                            labelBelow = stringResource(R.string.nav_history),
                            onClick = onNavigateHistory,
                            icon = { HistoryIcon(size = 16.dp) }
                        )
                        WatchCircleIconButton(
                            size = 40.dp,
                            labelBelow = stringResource(R.string.action_new_chat),
                            onClick = onNewChat,
                            icon = { NewChatIcon(size = 16.dp) }
                        )
                        WatchCircleIconButton(
                            size = 40.dp,
                            labelBelow = stringResource(R.string.nav_settings),
                            onClick = onNavigateSettings,
                            icon = { SettingsIcon(size = 16.dp) }
                        )
                    }
                }

                Text(
                    text = if (chatBanner != null) chatBanner.message else stringResource(R.string.welcome_ready_hint),
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = if (chatBanner?.isError == true) WristMindColors.Error else WristMindColors.TextTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = if (isRound) 18.dp else 8.dp)
                        .clickable(enabled = chatBanner != null) {
                            haptic(WatchHaptic.TAP)
                            onDismissBanner()
                        }
                )
            }
        }
    }
}

@Composable
private fun RoundChatCompactHeader(
    modelName: String,
    isModelConfigured: Boolean,
    agentEnabled: Boolean,
    onModelClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ModelStatusPill(
            modelName = modelName,
            isModelConfigured = isModelConfigured,
            agentEnabled = agentEnabled,
            onClick = onModelClick,
            modifier = Modifier.widthIn(max = 134.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WatchCircleIconButton(
                size = 34.dp,
                onClick = onHistoryClick,
                icon = { HistoryIcon(size = 14.dp) }
            )
            WatchCircleIconButton(
                size = 34.dp,
                onClick = onNewChatClick,
                icon = { NewChatIcon(size = 14.dp) }
            )
            WatchCircleIconButton(
                size = 34.dp,
                onClick = onSettingsClick,
                icon = { SettingsIcon(size = 14.dp) }
            )
        }
    }
}

@Composable
private fun RectChatTopBar(
    modelName: String,
    isModelConfigured: Boolean,
    agentEnabled: Boolean,
    onModelClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val clockText by rememberClockString()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModelStatusPill(
                modelName = modelName,
                isModelConfigured = isModelConfigured,
                agentEnabled = agentEnabled,
                onClick = onModelClick,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = clockText,
                style = MaterialTheme.typography.labelSmall,
                color = WristMindColors.TextSecondary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WatchTonalPillButton(
                label = stringResource(R.string.nav_history),
                height = 28.dp,
                onClick = onHistoryClick,
                modifier = Modifier.weight(1f)
            )
            WatchTonalPillButton(
                label = stringResource(R.string.action_new_chat),
                height = 28.dp,
                onClick = onNewChatClick,
                modifier = Modifier.weight(1f)
            )
            WatchTonalPillButton(
                label = stringResource(R.string.nav_settings),
                height = 28.dp,
                onClick = onSettingsClick,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ModelStatusPill(
    modelName: String,
    isModelConfigured: Boolean,
    agentEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberWatchHaptic()
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(WristMindColors.SurfaceLow)
            .clickable {
                haptic(WatchHaptic.TAP)
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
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
}

@Composable
private fun CompactMessageActionChip(
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    val haptic = rememberWatchHaptic()
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (highlight) WristMindColors.AccentContainer else WristMindColors.SurfaceLow
            )
            .clickable {
                haptic(WatchHaptic.TAP)
                onClick()
            }
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyExtraSmall,
            fontWeight = FontWeight.Medium,
            color = if (highlight) WristMindColors.AccentBright else WristMindColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun BranchSwitcherChip(
    info: BranchInfo,
    enabled: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val haptic = rememberWatchHaptic()
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(WristMindColors.Surface)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(enabled = enabled) {
                    haptic(WatchHaptic.TAP)
                    onPrev()
                }
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "‹",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (enabled) WristMindColors.AccentBright else WristMindColors.TextTertiary
            )
        }
        Text(
            text = "${info.index + 1}/${info.count}",
            style = MaterialTheme.typography.bodyExtraSmall,
            fontWeight = FontWeight.Medium,
            color = WristMindColors.TextPrimary,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(enabled = enabled) {
                    haptic(WatchHaptic.TAP)
                    onNext()
                }
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "›",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (enabled) WristMindColors.AccentBright else WristMindColors.TextTertiary
            )
        }
    }
}

private val FOLLOW_UP_PRESETS: List<Pair<String, String>> = listOf(
    "精简点" to "请把上面内容再精简一半，只保留最核心要点。",
    "换个例子" to "请换一个更贴切、有说服力的例子重写或补充说明。",
    "查字数" to "请调用 count_text 工具统计上面正文当前的准确字数/词数，并告诉我是否符合字数要求。"
)

@Composable
private fun QuickFollowUpRow(
    onSendFollowUp: (String) -> Unit
) {
    val haptic = rememberWatchHaptic()
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items(
            items = FOLLOW_UP_PRESETS,
            key = { it.first }
        ) { (label, prompt) ->
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(WristMindColors.Surface)
                    .clickable {
                        haptic(WatchHaptic.CONFIRM)
                        onSendFollowUp(prompt)
                    }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = WristMindColors.AccentBright,
                    maxLines = 1
                )
            }
        }
    }
}
