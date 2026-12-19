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
import androidx.compose.foundation.layout.widthIn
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
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.data.config.FontScaleOption
import com.wristmind.app.data.config.PromptPreset
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.ModelListItem
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.CheckIcon
import com.wristmind.app.ui.components.ImportIcon
import com.wristmind.app.ui.components.InlineBannerCard
import com.wristmind.app.ui.components.QrCodeIcon
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.components.WatchHaptic
import com.wristmind.app.ui.components.WatchPrimaryPillButton
import com.wristmind.app.ui.components.WatchTonalPillButton
import com.wristmind.app.ui.components.rememberWatchHaptic
import com.wristmind.app.ui.theme.WristMindColors

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onNavigateLanConfig: () -> Unit,
    onNavigateFetchModels: () -> Unit
) {
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val allModels by viewModel.allModels.collectAsStateWithLifecycle()
    val importBanner by viewModel.importBanner.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    var confirmClearHistory by remember { mutableStateOf(false) }
    val haptic = rememberWatchHaptic()

    AdaptiveWatchListScaffold(
        listState = listState,
        rectTopBar = {
            RectWatchTitleBar(title = stringResource(R.string.settings_title))
        }
    ) { isRound ->
        if (isRound) {
            item(key = "settings_title") {
                Text(
                    text = stringResource(R.string.settings_title),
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

        item(key = "lan_config_cta") {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                WatchPrimaryPillButton(
                    label = stringResource(R.string.nav_lan_config),
                    icon = { QrCodeIcon(size = 14.dp) },
                    modifier = if (isRound) {
                        Modifier.widthIn(min = 136.dp, max = 160.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    },
                    onClick = onNavigateLanConfig
                )
            }
        }

        item(key = "section_models") {
            SettingsSectionTitle(stringResource(R.string.settings_model_section))
        }

        if (allModels.isEmpty()) {
            item(key = "no_models_hint") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(WristMindColors.SurfaceLow)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.settings_no_models),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(
                items = allModels,
                key = { "model:${it.provider.id}:${it.model.id}" }
            ) { item ->
                ModelSwitcherRow(
                    item = item,
                    onSelect = { viewModel.selectModel(item.provider.id, item.model.id) }
                )
            }
        }

        if (config.providers.isNotEmpty()) {
            item(key = "fetch_models_cta") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    WatchTonalPillButton(
                        label = stringResource(R.string.settings_fetch_models),
                        modifier = if (isRound) {
                            Modifier.widthIn(min = 136.dp, max = 164.dp)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                        onClick = onNavigateFetchModels
                    )
                }
            }
        }

        item(key = "section_preset") {
            SettingsSectionTitle(stringResource(R.string.settings_preset_section))
        }

        item(key = "prompt_preset_selector") {
            PromptPresetSelectorGrid(
                selected = config.activePromptPreset,
                onSelect = viewModel::setPromptPreset
            )
        }

        item(key = "agent_master_switch") {
            SettingsSwitchItem(
                title = stringResource(R.string.settings_agent_title),
                subtitle = stringResource(R.string.settings_agent_desc),
                checked = config.agentEnabled,
                onCheckedChange = viewModel::setAgentEnabled
            )
        }

        item(key = "section_tools") {
            SettingsSectionTitle(stringResource(R.string.settings_tools_section))
        }

        item(key = "tool_web_search") {
            SettingsSwitchItem(
                title = stringResource(R.string.tool_web_search),
                checked = config.toolToggles.webSearch,
                onCheckedChange = { enabled ->
                    viewModel.updateToolToggles { it.copy(webSearch = enabled) }
                }
            )
        }

        item(key = "tool_calculate") {
            SettingsSwitchItem(
                title = stringResource(R.string.tool_calculate),
                checked = config.toolToggles.calculate,
                onCheckedChange = { enabled ->
                    viewModel.updateToolToggles { it.copy(calculate = enabled) }
                }
            )
        }

        item(key = "tool_count_text") {
            SettingsSwitchItem(
                title = stringResource(R.string.tool_count_text),
                checked = config.toolToggles.countText,
                onCheckedChange = { enabled ->
                    viewModel.updateToolToggles { it.copy(countText = enabled) }
                }
            )
        }

        item(key = "tool_fetch_webpage") {
            SettingsSwitchItem(
                title = stringResource(R.string.tool_fetch_webpage),
                checked = config.toolToggles.fetchWebpage,
                onCheckedChange = { enabled ->
                    viewModel.updateToolToggles { it.copy(fetchWebpage = enabled) }
                }
            )
        }

        item(key = "tool_get_time") {
            SettingsSwitchItem(
                title = stringResource(R.string.tool_get_time),
                checked = config.toolToggles.getCurrentTime,
                onCheckedChange = { enabled ->
                    viewModel.updateToolToggles { it.copy(getCurrentTime = enabled) }
                }
            )
        }

        item(key = "section_font") {
            SettingsSectionTitle(stringResource(R.string.settings_font_section))
        }

        item(key = "font_scale_selector") {
            FontScaleSelectorRow(
                selected = config.fontScale,
                onSelect = viewModel::setFontScale
            )
        }

        item(key = "import_local_json") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                WatchTonalPillButton(
                    label = stringResource(R.string.settings_import_json),
                    icon = { ImportIcon(size = 13.dp) },
                    modifier = if (isRound) {
                        Modifier.widthIn(min = 136.dp, max = 160.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    },
                    onClick = viewModel::importLocalJsonFile
                )
                Text(
                    text = stringResource(R.string.settings_import_path_hint),
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = WristMindColors.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (importBanner != null) {
            item(key = "import_banner") {
                InlineBannerCard(
                    message = importBanner!!.message,
                    isError = importBanner!!.isError,
                    onDismiss = viewModel::dismissImportBanner
                )
            }
        }

        item(key = "clear_history_block") {
            if (!confirmClearHistory) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    WatchPrimaryPillButton(
                        label = stringResource(R.string.settings_clear_history),
                        isDanger = true,
                        height = 36.dp,
                        modifier = if (isRound) {
                            Modifier.widthIn(min = 120.dp, max = 148.dp)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                        onClick = { confirmClearHistory = true }
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(WristMindColors.ErrorContainer)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.settings_clear_confirm),
                        style = MaterialTheme.typography.labelSmall,
                        color = WristMindColors.Error,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(WristMindColors.SurfaceHigh)
                                .clickable {
                                    haptic(WatchHaptic.TAP)
                                    confirmClearHistory = false
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                style = MaterialTheme.typography.labelSmall,
                                color = WristMindColors.TextPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(WristMindColors.Error)
                                .clickable {
                                    haptic(WatchHaptic.DANGER)
                                    confirmClearHistory = false
                                    viewModel.clearAllHistory()
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.action_confirm),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = WristMindColors.Background
                            )
                        }
                    }
                }
            }
        }

        item(key = "settings_bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = WristMindColors.AccentBright,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, start = 6.dp, bottom = 1.dp)
    )
}

@Composable
private fun ModelSwitcherRow(
    item: ModelListItem,
    onSelect: () -> Unit
) {
    val bgColor = if (item.isActive) WristMindColors.AccentContainer else WristMindColors.SurfaceLow
    val haptic = rememberWatchHaptic()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .clickable {
                haptic(WatchHaptic.CONFIRM)
                onSelect()
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "${item.provider.name} · ${item.model.displayName}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (item.isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = WristMindColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.model.modelId,
                style = MaterialTheme.typography.bodyExtraSmall,
                color = WristMindColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (item.isActive) {
            CheckIcon(
                size = 14.dp,
                tint = WristMindColors.AccentBright,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = rememberWatchHaptic()
    SwitchButton(
        checked = checked,
        onCheckedChange = { newChecked ->
            haptic(WatchHaptic.TAP)
            onCheckedChange(newChecked)
        },
        modifier = Modifier.fillMaxWidth(),
        colors = SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = WristMindColors.AccentContainer,
            checkedContentColor = WristMindColors.TextPrimary,
            checkedThumbColor = WristMindColors.AccentBright,
            checkedTrackColor = WristMindColors.PrimaryButton,
            uncheckedContainerColor = WristMindColors.SurfaceLow,
            uncheckedContentColor = WristMindColors.TextPrimary
        ),
        secondaryLabel = subtitle?.let { sub ->
            {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = WristMindColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PromptPresetSelectorGrid(
    selected: PromptPreset,
    onSelect: (PromptPreset) -> Unit
) {
    val haptic = rememberWatchHaptic()
    val rows = listOf(
        listOf(PromptPreset.GENERAL, PromptPreset.CHINESE_ESSAY),
        listOf(PromptPreset.ENGLISH_ESSAY, PromptPreset.STEM_SOLVER)
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for (rowPresets in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (preset in rowPresets) {
                    val isSelected = preset == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) WristMindColors.PrimaryButton else WristMindColors.SurfaceLow
                            )
                            .clickable {
                                haptic(WatchHaptic.TAP)
                                onSelect(preset)
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = preset.shortLabel(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) WristMindColors.OnAccent else WristMindColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FontScaleSelectorRow(
    selected: FontScaleOption,
    onSelect: (FontScaleOption) -> Unit
) {
    val haptic = rememberWatchHaptic()
    val options = listOf(
        FontScaleOption.SMALL to stringResource(R.string.font_small),
        FontScaleOption.MEDIUM to stringResource(R.string.font_medium),
        FontScaleOption.LARGE to stringResource(R.string.font_large)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(WristMindColors.SurfaceLow)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for ((option, label) in options) {
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) WristMindColors.PrimaryButton else WristMindColors.SurfaceLow
                    )
                    .clickable {
                        haptic(WatchHaptic.TAP)
                        onSelect(option)
                    }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) WristMindColors.OnAccent else WristMindColors.TextSecondary
                )
            }
        }
    }
}
