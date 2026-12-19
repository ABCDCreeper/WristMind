package com.wristmind.app.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun streamingPrefixPreservesCompletedBlockEquality() {
        val firstChunk = IncrementalMarkdownParser.parse("段落一\n\n段落二前半")
        val secondChunk = IncrementalMarkdownParser.parse("段落一\n\n段落二前半后半")

        assertEquals(2, firstChunk.size)
        assertEquals(2, secondChunk.size)
        assertEquals(0, firstChunk[0].index)
        assertEquals(firstChunk[0], secondChunk[0])
        assertTrue(firstChunk[1] != secondChunk[1])
        assertEquals(
            RenderBlock.Paragraph(
                index = 1,
                spans = listOf(InlineSpan(text = "段落二前半后半"))
            ),
            secondChunk[1]
        )
    }

    @Test
    fun parsesHeadingsListsAndInlineStyles() {
        val markdown = """
            # 标题

            包含 **粗体**、*斜体*、`code` 和 [链接](https://a.com)。

            - 条目一
            - **条目二**
        """.trimIndent()

        val blocks = IncrementalMarkdownParser.parse(markdown)
        assertEquals(3, blocks.size)

        assertEquals(
            RenderBlock.Heading(index = 0, level = 1, text = "标题"),
            blocks[0]
        )

        val paragraph = blocks[1] as RenderBlock.Paragraph
        assertEquals(1, paragraph.index)
        assertTrue(paragraph.spans.contains(InlineSpan(text = "粗体", bold = true)))
        assertTrue(paragraph.spans.contains(InlineSpan(text = "斜体", italic = true)))
        assertTrue(paragraph.spans.contains(InlineSpan(text = "code", code = true)))
        assertTrue(paragraph.spans.contains(InlineSpan(text = "链接", isLink = true)))

        val list = blocks[2] as RenderBlock.BulletList
        assertEquals(2, list.index)
        assertEquals(2, list.items.size)
        assertEquals(listOf(InlineSpan(text = "条目一")), list.items[0])
        assertEquals(listOf(InlineSpan(text = "条目二", bold = true)), list.items[1])
    }

    @Test
    fun handlesUnclosedCodeFenceMidStream() {
        val markdown = "示例：\n```kotlin\nval x = 1"
        val blocks = IncrementalMarkdownParser.parse(markdown)

        assertEquals(2, blocks.size)
        assertEquals(
            RenderBlock.Paragraph(index = 0, spans = listOf(InlineSpan(text = "示例："))),
            blocks[0]
        )
        val codeBlock = blocks[1] as RenderBlock.CodeBlock
        assertEquals(1, codeBlock.index)
        assertEquals("kotlin", codeBlock.language)
        assertEquals("val x = 1", codeBlock.code)
        assertFalse(codeBlock.isClosed)
    }

    @Test
    fun prettifiesCommonLatexMathSymbols() {
        val input = "a \\times b \\le c \\div 2, \\sqrt{x^2 + y^3}, \\frac{a+1}{b}, \\pi \\pm 1"
        val expected = "a × b ≤ c ÷ 2, √(x² + y³), (a+1)/(b), π ± 1"
        assertEquals(expected, IncrementalMarkdownParser.prettifyMath(input))
    }

    @Test
    fun doesNotCorruptCodeBlocksOrInlineCodeWithMathPrettifier() {
        val markdown = """
            公式 \frac{a}{b} 和 `\frac{a}{b}`

            ```tex
            \frac{a}{b} \times \pi x^2
            ```
        """.trimIndent()

        val blocks = IncrementalMarkdownParser.parse(markdown)
        assertEquals(2, blocks.size)

        val paragraph = blocks[0] as RenderBlock.Paragraph
        assertEquals(
            listOf(
                InlineSpan(text = "公式 (a)/(b) 和 "),
                InlineSpan(text = "\\frac{a}{b}", code = true)
            ),
            paragraph.spans
        )

        val codeBlock = blocks[1] as RenderBlock.CodeBlock
        assertEquals("tex", codeBlock.language)
        assertEquals("\\frac{a}{b} \\times \\pi x^2", codeBlock.code)
        assertTrue(codeBlock.isClosed)
    }

    @Test
    fun handlesNumberedListsSubheadingsUnclosedBoldAndMathEdgeCases() {
        val markdown = """
            ## 二级标题
            ### 三级标题
            • 圆点一
            1. 编号二
            2. **未闭合粗体 和 *斜体*
        """.trimIndent()

        val blocks = IncrementalMarkdownParser.parse(markdown)
        assertEquals(3, blocks.size)
        assertEquals(RenderBlock.Heading(0, 2, "二级标题"), blocks[0])
        assertEquals(RenderBlock.Heading(1, 3, "三级标题"), blocks[1])

        val list = blocks[2] as RenderBlock.BulletList
        assertEquals(3, list.items.size)
        assertEquals(listOf(InlineSpan("圆点一")), list.items[0])
        assertEquals(listOf(InlineSpan("编号二")), list.items[1])
        assertEquals(
            listOf(
                InlineSpan("**未闭合粗体 和 "),
                InlineSpan("斜体", italic = true)
            ),
            list.items[2]
        )

        assertEquals(
            "(√(x²))/(2) ≥ 0, 2¹⁰, costs \$5 and \$10",
            IncrementalMarkdownParser.prettifyMath(
                "\\frac{\\sqrt{x^2}}{2} \\geq 0, 2^10, costs \$5 and \$10"
            )
        )
    }

    @Test
    fun prettifiesChemistryGeometrySubscriptsAndPreservesSnakeCase() {
        assertEquals(
            "H₂O, Ca(OH)₂, 2H₂ + O₂ → 2H₂O",
            IncrementalMarkdownParser.prettifyMath(
                "H_2O, Ca(OH)_2, \\ce{2H_2 + O_2 \\to 2H_2O}"
            )
        )
        assertEquals(
            "N₂ + 3H₂ ⇌ 2NH₃ ↑ ↓ mol/L",
            IncrementalMarkdownParser.prettifyMath(
                "N_2 + 3H_2 \\rightleftharpoons 2NH_3 \\uparrow \\downarrow \\text{mol/L}"
            )
        )
        assertEquals(
            "∵ △ ABC ≅ △ DEF, ∠ A = 90°, AB ⊥ CD, AB ∥ EF",
            IncrementalMarkdownParser.prettifyMath(
                "\\because \\triangle ABC \\cong \\triangle DEF, \\angle A = 90^\\circ, AB \\perp CD, AB \\parallel EF"
            )
        )
        assertEquals(
            "aₙ₊₁ = ((1)/(2)), my_var_1, snake_case_name",
            IncrementalMarkdownParser.prettifyMath(
                "a_{n+1} = \\left(\\frac{1}{2}\\right), my_var_1, snake_case_name"
            )
        )
    }
}
