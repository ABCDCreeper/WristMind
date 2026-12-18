package com.wristmind.app.ui.markdown

import androidx.compose.runtime.Immutable

@Immutable
sealed interface RenderBlock {
    val index: Int

    @Immutable
    data class Heading(
        override val index: Int,
        val level: Int,
        val text: String
    ) : RenderBlock

    @Immutable
    data class Paragraph(
        override val index: Int,
        val spans: List<InlineSpan>
    ) : RenderBlock

    @Immutable
    data class CodeBlock(
        override val index: Int,
        val language: String,
        val code: String,
        val isClosed: Boolean
    ) : RenderBlock

    @Immutable
    data class BulletList(
        override val index: Int,
        val items: List<List<InlineSpan>>
    ) : RenderBlock
}

@Immutable
data class InlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val isLink: Boolean = false
)
