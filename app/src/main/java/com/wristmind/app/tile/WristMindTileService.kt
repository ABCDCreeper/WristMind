package com.wristmind.app.tile

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/**
 * Wear OS quick-launch Tile providing one-tap access to Ask, Chinese Essay (850 chars),
 * English Essay (180 words), and Resume Chat. Safely ignored on non-GMS watches (e.g. ColorOS Watch).
 */
class WristMindTileService : TileService() {

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> = CallbackToFutureAdapter.getFuture { completer ->
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(
                TimelineBuilders.Timeline.fromLayoutElement(buildRootLayout())
            )
            .build()
        completer.set(tile)
        "WristMindTileRequest"
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { completer ->
        val resources = ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .build()
        completer.set(resources)
        "WristMindTileResources"
    }

    private fun buildRootLayout(): LayoutElementBuilders.LayoutElement {
        val spacer6 = LayoutElementBuilders.Spacer.Builder()
            .setWidth(DimensionBuilders.dp(6f))
            .setHeight(DimensionBuilders.dp(6f))
            .build()

        val row1 = LayoutElementBuilders.Row.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.wrap())
            .addContent(
                tileButton(
                    id = "tile_ask",
                    label = "提问",
                    actionValue = ACTION_ASK,
                    bgColor = COLOR_PRIMARY,
                    textColor = COLOR_ON_PRIMARY
                )
            )
            .addContent(spacer6)
            .addContent(
                tileButton(
                    id = "tile_zh",
                    label = "语文作文",
                    actionValue = ACTION_ZH_ESSAY,
                    bgColor = COLOR_SURFACE,
                    textColor = COLOR_ACCENT_BRIGHT
                )
            )
            .build()

        val row2 = LayoutElementBuilders.Row.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.wrap())
            .addContent(
                tileButton(
                    id = "tile_en",
                    label = "英语作文",
                    actionValue = ACTION_EN_ESSAY,
                    bgColor = COLOR_SURFACE,
                    textColor = COLOR_ACCENT_BRIGHT
                )
            )
            .addContent(spacer6)
            .addContent(
                tileButton(
                    id = "tile_resume",
                    label = "继续对话",
                    actionValue = ACTION_RESUME,
                    bgColor = COLOR_SURFACE,
                    textColor = COLOR_TEXT_PRIMARY
                )
            )
            .build()

        val title = LayoutElementBuilders.Text.Builder()
            .setText("WristMind")
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(14f))
                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                    .setColor(ColorBuilders.argb(COLOR_TEXT_PRIMARY))
                    .build()
            )
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(title)
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setHeight(DimensionBuilders.dp(8f))
                    .build()
            )
            .addContent(row1)
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setHeight(DimensionBuilders.dp(6f))
                    .build()
            )
            .addContent(row2)
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(COLOR_BG))
                            .build()
                    )
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setStart(DimensionBuilders.dp(18f))
                            .setEnd(DimensionBuilders.dp(18f))
                            .build()
                    )
                    .build()
            )
            .addContent(column)
            .build()
    }

    private fun tileButton(
        id: String,
        label: String,
        actionValue: String,
        bgColor: Int,
        textColor: Int
    ): LayoutElementBuilders.LayoutElement {
        val launchAction = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName("com.wristmind.app.MainActivity")
                    .addKeyToExtraMapping(
                        EXTRA_TILE_ACTION,
                        ActionBuilders.AndroidStringExtra.Builder()
                            .setValue(actionValue)
                            .build()
                    )
                    .build()
            )
            .build()

        val modifiers = ModifiersBuilders.Modifiers.Builder()
            .setClickable(
                ModifiersBuilders.Clickable.Builder()
                    .setId(id)
                    .setOnClick(launchAction)
                    .build()
            )
            .setBackground(
                ModifiersBuilders.Background.Builder()
                    .setColor(ColorBuilders.argb(bgColor))
                    .setCorner(
                        ModifiersBuilders.Corner.Builder()
                            .setRadius(DimensionBuilders.dp(18f))
                            .build()
                    )
                    .build()
            )
            .setPadding(
                ModifiersBuilders.Padding.Builder()
                    .setStart(DimensionBuilders.dp(6f))
                    .setEnd(DimensionBuilders.dp(6f))
                    .setTop(DimensionBuilders.dp(12f))
                    .setBottom(DimensionBuilders.dp(12f))
                    .build()
            )
            .build()

        val text = LayoutElementBuilders.Text.Builder()
            .setText(label)
            .setMaxLines(1)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(12.5f))
                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                    .setColor(ColorBuilders.argb(textColor))
                    .build()
            )
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.weight(1f))
            .setHeight(DimensionBuilders.wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(modifiers)
            .addContent(text)
            .build()
    }

    companion object {
        const val EXTRA_TILE_ACTION = "com.wristmind.app.extra.TILE_ACTION"
        const val ACTION_ASK = "ask"
        const val ACTION_ZH_ESSAY = "zh_essay"
        const val ACTION_EN_ESSAY = "en_essay"
        const val ACTION_RESUME = "resume"

        private const val RESOURCES_VERSION = "1"
        private const val COLOR_BG = 0xFF000000.toInt()
        private const val COLOR_SURFACE = 0xFF1A1E24.toInt()
        private const val COLOR_PRIMARY = 0xFF2B6EF2.toInt()
        private const val COLOR_ON_PRIMARY = 0xFFFFFFFF.toInt()
        private const val COLOR_ACCENT_BRIGHT = 0xFF8AB4FF.toInt()
        private const val COLOR_TEXT_PRIMARY = 0xFFF1F3F5.toInt()
    }
}
