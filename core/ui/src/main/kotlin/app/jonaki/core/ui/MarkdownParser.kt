package app.jonaki.core.ui

/** The block structure of an assistant answer. */
sealed interface MarkdownBlock {
    data class Paragraph(val inlines: List<MarkdownInline>) : MarkdownBlock

    data class Heading(val level: Int, val inlines: List<MarkdownInline>) : MarkdownBlock

    data class CodeBlock(val code: String, val language: String?) : MarkdownBlock

    data class BulletList(val items: List<List<MarkdownInline>>) : MarkdownBlock

    data class OrderedList(val start: Int, val items: List<List<MarkdownInline>>) : MarkdownBlock

    /**
     * A thematic break: three or more '-', '*' or '_' alone on a line. Dashes
     * directly under a text line are a rule too, not a setext heading as in
     * CommonMark; the text above stays a paragraph.
     */
    data object Rule : MarkdownBlock

    /**
     * A picture alone on its line, `![description](artifacts/flow.svg)`. [path]
     * is relative to the thread folder; a web address or a path that leaves
     * the folder stays text, because loading it would send data out of the app.
     */
    data class Image(val description: String, val path: String) : MarkdownBlock

    /**
     * A GitHub-style table. Every row has exactly as many cells as [header];
     * [source] is the table's Markdown as the model wrote it, for copying.
     */
    data class Table(
        val alignments: List<TableAlignment>,
        val header: List<List<MarkdownInline>>,
        val rows: List<List<List<MarkdownInline>>>,
        val source: String,
    ) : MarkdownBlock
}

enum class TableAlignment { START, CENTER, END }

sealed interface MarkdownInline {
    data class Text(val text: String) : MarkdownInline

    data class Strong(val children: List<MarkdownInline>) : MarkdownInline

    data class Emphasis(val children: List<MarkdownInline>) : MarkdownInline

    data class Code(val code: String) : MarkdownInline

    data class Link(val text: String, val url: String) : MarkdownInline
}

/**
 * A small Markdown subset: the parts models use in chat answers. It never
 * fails; anything it does not recognise stays as plain text, which matters
 * because answers are parsed again on every streamed chunk.
 */
object MarkdownParser {
    private val headingPattern = Regex("^(#{1,6})\\s+(.*)$")
    private val bulletPattern = Regex("^\\s*[-*+]\\s+(.*)$")
    private val orderedPattern = Regex("^\\s*(\\d{1,9})[.)]\\s+(.*)$")

    /** CommonMark's thematic break; "- - -" would otherwise read as a bullet. */
    private val rulePattern = Regex("^ {0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")

    private val addressPattern = Regex("https?://[\\p{L}\\p{N}][^\\s<>\"`*\\]]*")

    private val imagePattern = Regex("^\\s*!\\[([^\\]]*)]\\(([^)\\s]+)\\)\\s*$")

    fun parse(markdown: String): List<MarkdownBlock> {
        val builder = BlockBuilder()
        val lines = markdown.replace("\r\n", "\n").split("\n")
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            if (line.trimStart().startsWith("```")) {
                builder.flush()
                val language = line.trimStart().removePrefix("```").trim().ifEmpty { null }
                val codeLines = mutableListOf<String>()
                index += 1
                while (index < lines.size && !lines[index].trimStart().startsWith("```")) {
                    codeLines += lines[index]
                    index += 1
                }
                builder.blocks += MarkdownBlock.CodeBlock(codeLines.joinToString("\n"), language)
                index += 1
                continue
            }
            val table = MarkdownTables.readAt(lines, index)
            if (table != null) {
                builder.flush()
                builder.blocks += table.block
                index = table.nextLineIndex
                continue
            }
            builder.addLine(line)
            index += 1
        }
        builder.flush()
        return builder.blocks
    }

    private class BlockBuilder {
        val blocks = mutableListOf<MarkdownBlock>()
        private val paragraphLines = mutableListOf<String>()
        private val bulletItems = mutableListOf<List<MarkdownInline>>()
        private val orderedItems = mutableListOf<List<MarkdownInline>>()
        private var orderedStart = 1

        fun addLine(line: String) {
            if (line.isBlank()) {
                flush()
                return
            }
            val heading = headingPattern.matchEntire(line)
            if (heading != null) {
                flush()
                blocks += MarkdownBlock.Heading(heading.groupValues[1].length, parseInline(heading.groupValues[2].trim()))
                return
            }
            if (rulePattern.matches(line)) {
                flush()
                blocks += MarkdownBlock.Rule
                return
            }
            val image = imageAt(line)
            if (image != null) {
                flush()
                blocks += image
                return
            }
            val bullet = bulletPattern.matchEntire(line)
            if (bullet != null) {
                flushParagraph()
                flushOrdered()
                bulletItems += parseInline(bullet.groupValues[1].trim())
                return
            }
            val ordered = orderedPattern.matchEntire(line)
            if (ordered != null) {
                flushParagraph()
                flushBullets()
                if (orderedItems.isEmpty()) {
                    orderedStart = ordered.groupValues[1].toInt()
                }
                orderedItems += parseInline(ordered.groupValues[2].trim())
                return
            }
            flushBullets()
            flushOrdered()
            paragraphLines += line.trim()
        }

        fun flush() {
            flushParagraph()
            flushBullets()
            flushOrdered()
        }

        private fun flushParagraph() {
            if (paragraphLines.isEmpty()) return
            blocks += MarkdownBlock.Paragraph(parseInline(paragraphLines.joinToString(" ")))
            paragraphLines.clear()
        }

        private fun flushBullets() {
            if (bulletItems.isEmpty()) return
            blocks += MarkdownBlock.BulletList(bulletItems.toList())
            bulletItems.clear()
        }

        private fun flushOrdered() {
            if (orderedItems.isEmpty()) return
            blocks += MarkdownBlock.OrderedList(orderedStart, orderedItems.toList())
            orderedItems.clear()
        }
    }

    private fun imageAt(line: String): MarkdownBlock.Image? {
        val match = imagePattern.matchEntire(line) ?: return null
        val path = match.groupValues[2]
        if (!isThreadFilePath(path)) return null
        return MarkdownBlock.Image(match.groupValues[1].trim(), path)
    }

    /** Relative, with no scheme ("https:", "data:", "content:") and no step up out of the folder. */
    private fun isThreadFilePath(path: String): Boolean =
        !path.startsWith("/") &&
            !path.startsWith("\\") &&
            !path.contains(':') &&
            path.split('/', '\\').none { segment -> segment == ".." }

    fun parseInline(text: String): List<MarkdownInline> {
        val inlines = mutableListOf<MarkdownInline>()
        val plain = StringBuilder()

        fun flushPlain() {
            if (plain.isNotEmpty()) {
                inlines += MarkdownInline.Text(plain.toString())
                plain.clear()
            }
        }

        var index = 0
        while (index < text.length) {
            val span = spanAt(text, index)
            if (span == null) {
                plain.append(text[index])
                index += 1
                continue
            }
            flushPlain()
            inlines += span.inline
            index = span.end
        }
        flushPlain()
        return inlines
    }

    private class Span(val inline: MarkdownInline, val end: Int)

    private fun spanAt(text: String, index: Int): Span? {
        return when {
            text[index] == '`' -> codeSpan(text, index)
            text.startsWith("**", index) -> strongSpan(text, index)
            text[index] == '*' -> emphasisSpan(text, index)
            text[index] == '[' -> linkSpan(text, index)
            text.startsWith("http", index) -> addressSpan(text, index)
            else -> null
        }
    }

    private fun codeSpan(text: String, index: Int): Span? {
        val close = text.indexOf('`', index + 1)
        if (close <= index + 1) return null
        return Span(MarkdownInline.Code(text.substring(index + 1, close)), close + 1)
    }

    private fun strongSpan(text: String, index: Int): Span? {
        val close = text.indexOf("**", index + 2)
        if (close <= index + 2) return null
        val inner = text.substring(index + 2, close)
        if (!hasTightEdges(inner)) return null
        return Span(MarkdownInline.Strong(parseInline(inner)), close + 2)
    }

    private fun emphasisSpan(text: String, index: Int): Span? {
        var close = text.indexOf('*', index + 1)
        // A '*' that starts a '**' pair belongs to bold, not to this emphasis.
        while (close != -1 && text.startsWith("**", close)) {
            close = text.indexOf('*', close + 2)
        }
        if (close <= index + 1) return null
        val inner = text.substring(index + 1, close)
        if (!hasTightEdges(inner)) return null
        return Span(MarkdownInline.Emphasis(parseInline(inner)), close + 1)
    }

    private fun linkSpan(text: String, index: Int): Span? {
        val textEnd = text.indexOf("](", index + 1)
        if (textEnd == -1) return null
        val urlEnd = text.indexOf(')', textEnd + 2)
        if (urlEnd == -1) return null
        val label = text.substring(index + 1, textEnd)
        val url = text.substring(textEnd + 2, urlEnd).trim()
        if (label.isEmpty() || url.isEmpty() || url.contains(' ')) return null
        return Span(MarkdownInline.Link(label, url), urlEnd + 1)
    }

    /** A web address written without Markdown's link form. */
    private fun addressSpan(text: String, index: Int): Span? {
        var address = addressPattern.matchAt(text, index)?.value ?: return null
        // The end of a sentence or of a bracket around the address is not part of it; "Ada_(name)" keeps its own bracket.
        while (address.last() in ".,;:!?'" || (address.last() == ')' && address.count { it == ')' } > address.count { it == '(' })) {
            address = address.dropLast(1)
        }
        return Span(MarkdownInline.Link(address, address), index + address.length)
    }

    /** "2 * 3 * 4" is arithmetic, not emphasis: markers must hug their text. */
    private fun hasTightEdges(inner: String): Boolean =
        inner.isNotEmpty() && !inner.first().isWhitespace() && !inner.last().isWhitespace()
}
