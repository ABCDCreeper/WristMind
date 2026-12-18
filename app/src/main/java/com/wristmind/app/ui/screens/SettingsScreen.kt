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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import com.wristmind.app.R
import com.wristmind.app.data.config.FontScaleOption
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.ModelListItem
import com.wristmind.app.ui.components.AdaptiveWatchListScaffold
import com.wristmind.app.ui.components.InlineBannerCard
import com.wristmind.app.ui.components.RectWatchTitleBar
import com.wristmind.app.ui.theme.WristMindColors

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onNavigateLanConfig: () -> Unit
) {
    val config by viewModel.configFlow.collectAsStateWithLifecycle()
    val allModels by viewModel.allModels.collectAsStateWithLifecycle()
    val importBanner by viewModel.importBanner.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    var confirmClearHistory by remember { mutableStateOf(false) }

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
            Button(
                onClick = onNavigateLanConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WristMindColors.Accent,
                    contentColor = WristMindColors.OnAccent
                )
            ) {
                Text(
                    text = stringResource(R.string.nav_lan_config),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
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
                        .clip(RoundedCornerShape(10.dp))
                        .background(WristMindColors.SurfaceLow)
                        .border(1.dp, WristMindColors.OutlineSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_no_models),
                        style = MaterialTheme.typography.bodySmall,
                        color = WristMindColors.TextSecondary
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
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(
                    onClick = viewModel::importLocalJsonFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_import_json),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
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
                Button(
                    onClick = { confirmClearHistory = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WristMindColors.ErrorContainer,
                        contentColor = WristMindColors.Error
                    )
                ) {
                    Text(
                        text = stringResource(R.string.settings_clear_history),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WristMindColors.ErrorContainer)
                        .border(1.dp, WristMindColors.Error.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_clear_confirm),
                        style = MaterialTheme.typography.labelSmall,
                        color = WristMindColors.Error
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(WristMindColors.SurfaceHigh)
                                .clickable { confirmClearHistory = false }
                                .padding(vertical = 5.dp),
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
                                .clip(RoundedCornerShape(8.dp))
                                .background(WristMindColors.Error)
                                .clickable {
                                    confirmClearHistory = false
                                    viewModel.clearAllHistory()
                                }
                                .padding(vertical = 5.dp),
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
        color = WristMindColors.Accent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 1.dp)
    )
}

@Composable
private fun ModelSwitcherRow(
    item: ModelListItem,
    onSelect: () -> Unit
) {
    val borderColor = if (item.isActive) WristMindColors.Accent else WristMindColors.OutlineSubtle
    val bgColor = if (item.isActive) WristMindColors.AccentContainer else WristMindColors.SurfaceLow

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 7.dp),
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
            Text(
                text = "✓",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = WristMindColors.Accent,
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
    SwitchButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.fillMaxWidth(),
        colors = SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = WristMindColors.AccentContainer,
            checkedContentColor = WristMindColors.TextPrimary,
            checkedThumbColor = WristMindColors.Accent,
            checkedTrackColor = WristMindColors.AccentDim,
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
private fun FontScaleSelectorRow(
    selected: FontScaleOption,
    onSelect: (FontScaleOption) -> Unit
) {
    val options = listOf(
        FontScaleOption.SMALL to stringResource(R.string.font_small),
        FontScaleOption.MEDIUM to stringResource(R.string.font_medium),
        FontScaleOption.LARGE to stringResource(R.string.font_large)
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for ((option, label) in options) {
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) WristMindColors.Accent else WristMindColors.SurfaceLow
                    )
                    .border(
                        width = 1.dp,
                        color = if (isSelected) WristMindColors.Accent else WristMindColors.OutlineSubtle,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(option) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) WristMindColors.OnAccent else WristMindColors.TextPrimary
                )
            }
        }
    }
}
