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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.CheckIcon
import com.wristmind.app.ui.components.InlineBannerCard
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.WatchTonalPillButton
import com.wristmind.app.ui.components.rememberWatchHaptic
import com.wristmind.app.ui.theme.WristMindColors

@Composable
fun FetchModelsScreen(
    viewModel: MainViewModel
) {
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val remoteState by viewModel.remoteModelsState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val haptic = rememberWatchHaptic()

    var selectedProviderId by rememberSaveable {
        mutableStateOf(config.activeProviderId ?: config.providers.firstOrNull()?.id)
    }

    val activeProvider = config.providers.firstOrNull { it.id == selectedProviderId }
        ?: config.providers.firstOrNull()

    LaunchedEffect(activeProvider?.id) {
        val targetId = activeProvider?.id ?: return@LaunchedEffect
        if (selectedProviderId != targetId) {
            selectedProviderId = targetId
        }
        viewModel.fetchModelsForProvider(targetId)
    }

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectWatchTitleBar(title = stringResource(R.string.fetch_models_title))
        }
    ) { isRound ->
        if (isRound) {
            item(key = "fetch_models_title") {
                Text(
                    text = stringResource(R.string.fetch_models_title),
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

        if (activeProvider == null) {
            item(key = "no_provider") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(WristMindColors.SurfaceLow)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.fetch_models_no_provider),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return@AdaptiveWatchListScaffold
        }

        if (config.providers.size > 1) {
            item(key = "provider_tabs") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    items(
                        items = config.providers,
                        key = { it.id }
                    ) { provider ->
                        val selected = provider.id == activeProvider.id
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) WristMindColors.PrimaryButton else WristMindColors.SurfaceLow
                                )
                                .clickable {
                                    haptic(WatchHaptic.TAP)
                                    selectedProviderId = provider.id
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = provider.name.ifBlank { provider.id },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) WristMindColors.OnAccent else WristMindColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (remoteState.notice != null) {
            item(key = "remote_notice") {
                InlineBannerCard(
                    message = remoteState.notice!!,
                    isError = false,
                    onDismiss = viewModel::dismissRemoteModelsNotice
                )
            }
        }

        when {
            remoteState.isLoading && remoteState.providerId == activeProvider.id -> {
                item(key = "remote_loading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(WristMindColors.SurfaceLow)
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.fetch_models_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = WristMindColors.TextSecondary
                        )
                    }
                }
            }

            remoteState.error != null && remoteState.providerId == activeProvider.id -> {
                item(key = "remote_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(WristMindColors.ErrorContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = remoteState.error!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = WristMindColors.Error,
                            textAlign = TextAlign.Center
                        )
                        WatchTonalPillButton(
                            label = stringResource(R.string.action_retry),
                            height = 32.dp,
                            onClick = { viewModel.fetchModelsForProvider(activeProvider.id) }
                        )
                    }
                }
            }

            remoteState.providerId == activeProvider.id -> {
                val existingById = activeProvider.models.associateBy { it.modelId }
                items(
                    items = remoteState.models,
                    key = { "remote:$it" }
                ) { remoteModelId ->
                    val existing = existingById[remoteModelId]
                    val isAdded = existing != null
                    val isActive = existing != null &&
                        config.activeProviderId == activeProvider.id &&
                        config.activeModelId == existing.id

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                when {
                                    isActive -> WristMindColors.AccentContainer
                                    isAdded -> WristMindColors.Surface
                                    else -> WristMindColors.SurfaceLow
                                }
                            )
                            .clickable {
                                haptic(WatchHaptic.CONFIRM)
                                viewModel.addOrSelectRemoteModel(activeProvider.id, remoteModelId)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = remoteModelId,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = WristMindColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isAdded) {
                            CheckIcon(
                                size = 14.dp,
                                tint = if (isActive) WristMindColors.AccentBright else WristMindColors.Success,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "refresh_remote_models") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                WatchTonalPillButton(
                    label = stringResource(R.string.fetch_models_refresh),
                    modifier = if (isRound) {
                        Modifier.widthIn(min = 124.dp, max = 152.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    },
                    onClick = { viewModel.fetchModelsForProvider(activeProvider.id) }
                )
            }
        }

        item(key = "fetch_models_bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
