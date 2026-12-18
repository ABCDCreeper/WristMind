package com.wristmind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.wristmind.app.data.db.ConversationEntity
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.AdaptiveEdgeAction
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.NewChatIcon
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.TrashIcon
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.WatchPrimaryPillButton
import com.wristmind.app.ui.components.rememberWatchHaptic
import com.wristmind.app.ui.theme.WristMindColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(
    viewModel: MainViewModel,
    onSelectConversation: (String) -> Unit,
    onNewChat: () -> Unit
) {
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectWatchTitleBar(title = stringResource(R.string.history_title))
        },
        roundEdgeButton = {
            AdaptiveEdgeAction(
                label = stringResource(R.string.action_new_chat),
                icon = { NewChatIcon(size = 13.dp) },
                onClick = onNewChat
            )
        },
        pinRoundEdgeButton = conversations.isEmpty(),
        rectBottomBar = {
            WatchPrimaryPillButton(
                label = stringResource(R.string.action_new_chat),
                height = 36.dp,
                modifier = Modifier.fillMaxWidth(),
                icon = { NewChatIcon(size = 13.dp) },
                onClick = onNewChat
            )
        }
    ) { isRound ->
        if (isRound) {
            item(key = "history_title") {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = WristMindColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp)
                )
            }
        }

        if (conversations.isEmpty()) {
            item(key = "history_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 26.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(
                items = conversations,
                key = { it.id }
            ) { conversation ->
                HistoryConversationCard(
                    conversation = conversation,
                    isActive = conversation.id == activeConversationId,
                    isConfirmingDelete = pendingDeleteId == conversation.id,
                    onClick = { onSelectConversation(conversation.id) },
                    onRequestDelete = { pendingDeleteId = conversation.id },
                    onCancelDelete = { pendingDeleteId = null },
                    onConfirmDelete = {
                        pendingDeleteId = null
                        viewModel.deleteConversation(conversation.id)
                    }
                )
            }
        }

        item(key = "history_bottom_spacer") {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
private fun HistoryConversationCard(
    conversation: ConversationEntity,
    isActive: Boolean,
    isConfirmingDelete: Boolean,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val containerColor = if (isActive) WristMindColors.AccentContainer else WristMindColors.SurfaceLow
    val haptic = rememberWatchHaptic()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .clickable(enabled = !isConfirmingDelete) {
                haptic(WatchHaptic.TAP)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = conversation.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    color = WristMindColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatRelativeTime(conversation.updatedAt),
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = WristMindColors.TextTertiary
                    )
                    if (isActive) {
                        Text(
                            text = "当前",
                            style = MaterialTheme.typography.labelSmall,
                            color = WristMindColors.AccentBright
                        )
                    }
                }
            }

            if (!isConfirmingDelete) {
                Box(
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(WristMindColors.SurfaceHigh)
                        .clickable {
                            haptic(WatchHaptic.TAP)
                            onRequestDelete()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    TrashIcon(size = 13.dp, tint = WristMindColors.TextSecondary)
                }
            }
        }

        if (isConfirmingDelete) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.history_delete_prompt),
                    style = MaterialTheme.typography.labelSmall,
                    color = WristMindColors.Error,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(WristMindColors.SurfaceHigh)
                        .clickable {
                            haptic(WatchHaptic.TAP)
                            onCancelDelete()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelSmall,
                        color = WristMindColors.TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(WristMindColors.Error)
                        .clickable {
                            haptic(WatchHaptic.DANGER)
                            onConfirmDelete()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = WristMindColors.Background
                    )
                }
            }
        }
    }
}

private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private fun formatRelativeTime(timestampMs: Long): String {
    val diffMs = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes}分钟前"
        hours < 24 -> "${hours}小时前"
        days < 7 -> "${days}天前"
        else -> Instant.ofEpochMilli(timestampMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DATE_FORMATTER)
    }
}
