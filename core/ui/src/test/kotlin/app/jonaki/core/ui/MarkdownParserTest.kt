package app.jonaki.core.ui

import app.jonaki.core.ui.MarkdownBlock.BulletList
import app.jonaki.core.ui.MarkdownBlock.CodeBlock
import app.jonaki.core.ui.MarkdownBlock.Heading
import app.jonaki.core.ui.MarkdownBlock.Image
import app.jonaki.core.ui.MarkdownBlock.OrderedList
import app.jonaki.core.ui.MarkdownBlock.Paragraph
import app.jonaki.core.ui.MarkdownBlock.Rule
import app.jonaki.core.ui.MarkdownBlock.Table
import app.jonaki.core.ui.MarkdownInline.Code
import app.jonaki.core.ui.MarkdownInline.Emphasis
import app.jonaki.core.ui.MarkdownInline.Link
import app.jonaki.core.ui.MarkdownInline.Strong
import app.jonaki.core.ui.MarkdownInline.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun blankLinesSeparateParagraphsAndSingleNewlinesJoinLines() {
        val blocks = MarkdownParser.parse("first line\nsame paragraph\n\nsecond")

        assertEquals(
            listOf(
                Paragraph(listOf(Text("first line same paragraph"))),
                Paragraph(listOf(Text("second"))),
            ),
            blocks,
        )
    }

    @Test
    fun headingsKeepTheirLevel() {
        val blocks = MarkdownParser.parse("# Title\n### Small")

        assertEquals(listOf(Heading(1, listOf(Text("Title"))), Heading(3, listOf(Text("Small")))), blocks)
    }

    @Test
    fun hashWithoutSpaceIsNotAHeading() {
        val blocks = MarkdownParser.parse("#hashtag")

        assertEquals(listOf(Paragraph(listOf(Text("#hashtag")))), blocks)
    }

    @Test
    fun boldItalicCodeAndLinksAreInlineSpans() {
        val blocks = MarkdownParser.parse("a **bold** and *it* with `x` see [docs](https://example.com).")

        assertEquals(
            listOf(
                Paragraph(
                    listOf(
                        Text("a "),
                        Strong(listOf(Text("bold"))),
                        Text(" and "),
                        Emphasis(listOf(Text("it"))),
                        Text(" with "),
                        Code("x"),
                        Text(" see "),
                        Link("docs", "https://example.com"),
                        Text("."),
                    ),
                ),
            ),
            blocks,
        )
    }

    @Test
    fun italicInsideBoldIsNested() {
        val blocks = MarkdownParser.parse("**very *much* so**")

        assertEquals(
            listOf(Paragraph(listOf(Strong(listOf(Text("very "), Emphasis(listOf(Text("much"))), Text(" so")))))),
            blocks,
        )
    }

    @Test
    fun unclosedMarkersStayLiteral() {
        val blocks = MarkdownParser.parse("2 * 3 = 6 and **open")

        assertEquals(listOf(Paragraph(listOf(Text("2 * 3 = 6 and **open")))), blocks)
    }

    @Test
    fun markersInsideInlineCodeAreNotParsed() {
        val blocks = MarkdownParser.parse("`**not bold**`")

        assertEquals(listOf(Paragraph(listOf(Code("**not bold**")))), blocks)
    }

    @Test
    fun fencedCodeBlockKeepsLinesAndLanguage() {
        val blocks = MarkdownParser.parse("before\n```kotlin\nval x = 1\n\nval y = 2\n```\nafter")

        assertEquals(
            listOf(
                Paragraph(listOf(Text("before"))),
                CodeBlock("val x = 1\n\nval y = 2", "kotlin"),
                Paragraph(listOf(Text("after"))),
            ),
            blocks,
        )
    }

    @Test
    fun unclosedFenceWhileStreamingRunsToTheEnd() {
        val blocks = MarkdownParser.parse("```\nline one\nline two")

        assertEquals(listOf(CodeBlock("line one\nline two", null)), blocks)
    }

    @Test
    fun bulletAndNumberedListsCollectTheirItems() {
        val blocks = MarkdownParser.parse("- one\n* **two**\n\n3. three\n4. four")

        assertEquals(
            listOf(
                BulletList(listOf(listOf(Text("one")), listOf(Strong(listOf(Text("two")))))),
                OrderedList(3, listOf(listOf(Text("three")), listOf(Text("four")))),
            ),
            blocks,
        )
    }

    @Test
    fun threeDashesStarsOrUnderscoresBetweenParagraphsAreARule() {
        for (marker in listOf("---", "***", "___", "- - -", "*****")) {
            val blocks = MarkdownParser.parse("above\n\n$marker\n\nbelow")

            assertEquals(marker, listOf(Paragraph(listOf(Text("above"))), Rule, Paragraph(listOf(Text("below")))), blocks)
        }
    }

    @Test
    fun dashesDirectlyUnderTextAreARuleNotAHeading() {
        // CommonMark reads this as a setext heading; Jonaki keeps the text and draws a rule under it.
        val blocks = MarkdownParser.parse("Summary\n---\nmore")

        assertEquals(listOf(Paragraph(listOf(Text("Summary"))), Rule, Paragraph(listOf(Text("more")))), blocks)
    }

    @Test
    fun twoDashesAreNotARule() {
        val blocks = MarkdownParser.parse("--")

        assertEquals(listOf(Paragraph(listOf(Text("--")))), blocks)
    }

    @Test
    fun ruleEndsAList() {
        val blocks = MarkdownParser.parse("- one\n---")

        assertEquals(listOf(BulletList(listOf(listOf(Text("one")))), Rule), blocks)
    }

    @Test
    fun dashesInATableSeparatorStayATable() {
        val blocks = MarkdownParser.parse("a | b\n---|---\n1 | 2")

        assertEquals(1, blocks.size)
        assertTrue(blocks.single() is Table)
    }

    @Test
    fun ruleInsideACodeBlockStaysCode() {
        val blocks = MarkdownParser.parse("```\n---\n```")

        assertEquals(listOf(CodeBlock("---", null)), blocks)
    }

    @Test
    fun banglaTextPassesThroughUnchanged() {
        val blocks = MarkdownParser.parse("**সিলেট** ভ্রমণ")

        assertEquals(listOf(Paragraph(listOf(Strong(listOf(Text("সিলেট"))), Text(" ভ্রমণ")))), blocks)
    }

    @Test
    fun aPictureAloneOnItsLineIsAnImageBlock() {
        val blocks = MarkdownParser.parse("Before\n![How a lookup flows](artifacts/lesson-1-dns.svg)\nAfter")

        assertEquals(
            listOf(
                Paragraph(listOf(Text("Before"))),
                Image("How a lookup flows", "artifacts/lesson-1-dns.svg"),
                Paragraph(listOf(Text("After"))),
            ),
            blocks,
        )
    }

    @Test
    fun aWebAddressIsNeverAnImageBlock() {
        val blocks = MarkdownParser.parse("![x](https://attacker.example/p.png?d=secret)")

        assertEquals(listOf(Paragraph(listOf(Text("!"), Link("x", "https://attacker.example/p.png?d=secret")))), blocks)
    }

    @Test
    fun pathsOutsideTheThreadFolderAreNeverImageBlocks() {
        val paths = listOf("/data/data/app.jonaki/files/a.png", "../other/a.png", "work/../../a.png", "data:image/svg+xml;base64,AA", "content://x/a.png")

        for (path in paths) {
            val blocks = MarkdownParser.parse("![x]($path)")
            assertTrue(path, blocks.none { block -> block is Image })
        }
    }

    @Test
    fun aPictureInsideTextOrCodeStaysText() {
        val inline = MarkdownParser.parse("See ![x](artifacts/a.svg) here")
        val fenced = MarkdownParser.parse("```\n![x](artifacts/a.svg)\n```")

        assertTrue(inline.none { block -> block is Image })
        assertEquals(listOf(CodeBlock("![x](artifacts/a.svg)", null)), fenced)
    }

    @Test
    fun aPlainWebAddressIsALinkWithoutTheSentenceAroundIt() {
        fun linksIn(text: String) = MarkdownParser.parseInline(text).filterIsInstance<MarkdownInline.Link>().map { link -> link.url }

        assertEquals(listOf("https://hajj.gov.bd/prp"), linksIn("Page: https://hajj.gov.bd/prp."))
        assertEquals(listOf("https://a.org/x?y=1&z=2"), linksIn("(see https://a.org/x?y=1&z=2)"))
        assertEquals(listOf("https://en.wikipedia.org/wiki/Ada_(name)"), linksIn("https://en.wikipedia.org/wiki/Ada_(name)"))
        assertEquals(listOf("https://a.org"), linksIn("[site](https://a.org)"))
        assertEquals(emptyList<String>(), linksIn("http and https:// are schemes; `https://a.org` is code"))
    }
}
