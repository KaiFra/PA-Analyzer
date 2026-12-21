package de.flkaiser.audioanalyzer.wiki

/** Inline content of a paragraph, heading, list item or table cell. */
sealed interface Inline {
    data class Text(val text: String, val bold: Boolean = false, val italic: Boolean = false) : Inline
    data class Code(val text: String) : Inline
    data class Math(val tex: String) : Inline

    /** [target] is an article id for links to other `.md` files, otherwise a URL. */
    data class Link(val target: String, val content: List<Inline>, val external: Boolean) : Inline
}

sealed interface Block {
    data class Heading(val level: Int, val content: List<Inline>) : Block
    data class Paragraph(val content: List<Inline>) : Block
    data class ListBlock(val items: List<List<Inline>>, val ordered: Boolean) : Block
    data class Formula(val tex: String) : Block

    /** A `>` quote, shown as a highlighted note. */
    data class Note(val content: List<Inline>) : Block
    data class Table(val header: List<List<Inline>>, val rows: List<List<List<Inline>>>) : Block
}

/** One wiki article: a Markdown file with a `# Title` and blocks. */
class WikiArticle(val id: String, val title: String, val blocks: List<Block>) {
    /** The first paragraph: a short answer, shown highlighted and used in search results. */
    val lead: List<Inline>? get() = (blocks.firstOrNull() as? Block.Paragraph)?.content

    /** Plain text of the whole article, for searching. */
    val plainText: String by lazy { blocks.joinToString(" ") { WikiMarkdown.plainText(it) } }

    /** Ids of all articles this one links to. */
    val links: Set<String> by lazy { blocks.flatMap { WikiMarkdown.links(it) }.toSet() }
}

class WikiIndexEntry(val id: String, val title: String, val summary: String)

class WikiSection(val title: String, val entries: List<WikiIndexEntry>)

/** The table of contents (index.md): sections with links to the articles and a one-line summary each. */
class WikiIndex(val title: String, val intro: List<Inline>, val sections: List<WikiSection>) {
    val entries: List<WikiIndexEntry> get() = sections.flatMap { it.entries }
}

/**
 * Reads the Markdown subset the wiki is written in. The files also render on GitHub:
 *
 * - `# Title`, `## Heading`, `### Subheading`
 * - paragraphs, `- ` and `1. ` lists, `> ` notes, `| … |` tables
 * - `$$ … $$` display formulas (on their own lines), `$…$` inline formulas
 * - `**bold**`, `*italic*`, `` `code` ``, `[text](other-article.md)` and `[text](https://…)`
 */
object WikiMarkdown {

    fun parseArticle(id: String, source: String): WikiArticle {
        val blocks = parseBlocks(source)
        val titleBlock = blocks.firstOrNull() as? Block.Heading
        val title = if (titleBlock?.level == 1) plainText(titleBlock.content) else id
        return WikiArticle(id, title, if (titleBlock?.level == 1) blocks.drop(1) else blocks)
    }

    fun parseIndex(source: String): WikiIndex {
        var title = "Wiki"
        val intro = mutableListOf<Inline>()
        val sections = mutableListOf<WikiSection>()
        var sectionTitle: String? = null
        var entries = mutableListOf<WikiIndexEntry>()
        fun flush() {
            sectionTitle?.let { sections += WikiSection(it, entries) }
            entries = mutableListOf()
        }
        for (block in parseBlocks(source)) {
            when (block) {
                is Block.Heading -> if (block.level == 1) {
                    title = plainText(block.content)
                } else {
                    flush()
                    sectionTitle = plainText(block.content)
                }
                is Block.Paragraph -> if (sectionTitle == null) intro += block.content
                is Block.ListBlock -> for (item in block.items) {
                    val link = item.firstOrNull() as? Inline.Link ?: continue
                    if (link.external) continue
                    val summary = plainText(item.drop(1)).trim().removePrefix("-").removePrefix(":").trim()
                    entries += WikiIndexEntry(link.target, plainText(link.content), summary)
                }
                else -> Unit
            }
        }
        flush()
        return WikiIndex(title, intro, sections)
    }

    // ---- Blocks ----

    fun parseBlocks(source: String): List<Block> {
        val lines = source.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<Block>()
        var i = 0
        val paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += Block.Paragraph(parseInline(paragraph.joinToString(" ")))
                paragraph.clear()
            }
        }
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() || trimmed.startsWith("<!--") -> {
                    flushParagraph()
                    if (trimmed.startsWith("<!--")) {
                        while (i < lines.size && !lines[i].contains("-->")) i++
                    }
                }
                trimmed.startsWith("#") && trimmed.dropWhile { it == '#' }.startsWith(" ") -> {
                    flushParagraph()
                    val level = trimmed.takeWhile { it == '#' }.length
                    blocks += Block.Heading(level, parseInline(trimmed.drop(level).trim()))
                }
                trimmed.startsWith("$$") -> {
                    flushParagraph()
                    val tex = StringBuilder()
                    var rest = trimmed.removePrefix("$$")
                    if (rest.endsWith("$$") && rest.length >= 2) {
                        tex.append(rest.removeSuffix("$$"))
                    } else {
                        tex.append(rest).append('\n')
                        i++
                        while (i < lines.size) {
                            rest = lines[i].trim()
                            if (rest.endsWith("$$")) {
                                tex.append(rest.removeSuffix("$$"))
                                break
                            }
                            tex.append(rest).append('\n')
                            i++
                        }
                    }
                    blocks += Block.Formula(tex.toString().trim())
                }
                trimmed.startsWith(">") -> {
                    flushParagraph()
                    val text = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) {
                        text += lines[i].trim().removePrefix(">").trim()
                        i++
                    }
                    i--
                    blocks += Block.Note(parseInline(text.joinToString(" ")))
                }
                trimmed.startsWith("|") -> {
                    flushParagraph()
                    val rows = mutableListOf<List<List<Inline>>>()
                    var header: List<List<Inline>>? = null
                    while (i < lines.size && lines[i].trim().startsWith("|")) {
                        val cells = splitRow(lines[i].trim())
                        if (cells.all { c -> c.isNotEmpty() && c.all { it == '-' || it == ':' || it == ' ' } }) {
                            // The separator line under the header.
                        } else if (header == null) {
                            header = cells.map { parseInline(it) }
                        } else {
                            rows += cells.map { parseInline(it) }
                        }
                        i++
                    }
                    i--
                    blocks += Block.Table(header ?: emptyList(), rows)
                }
                isListItem(trimmed) -> {
                    flushParagraph()
                    val ordered = trimmed.first().isDigit()
                    val items = mutableListOf<String>()
                    while (i < lines.size) {
                        val t = lines[i].trim()
                        when {
                            isListItem(t) && t.first().isDigit() == ordered -> items += listItemText(t)
                            t.isNotEmpty() && lines[i].startsWith("  ") && items.isNotEmpty() -> items[items.lastIndex] = items.last() + " " + t
                            else -> break
                        }
                        i++
                    }
                    i--
                    blocks += Block.ListBlock(items.map { parseInline(it) }, ordered)
                }
                else -> paragraph += trimmed
            }
            i++
        }
        flushParagraph()
        return blocks
    }

    private val ORDERED_ITEM = Regex("""^\d+\.\s+""")

    private fun isListItem(t: String) = t.startsWith("- ") || t.startsWith("* ") || ORDERED_ITEM.containsMatchIn(t)

    private fun listItemText(t: String) = if (t.first().isDigit()) t.replaceFirst(ORDERED_ITEM, "") else t.drop(2).trim()

    /** Cells of a table row; `|` inside `$…$` or after a backslash does not split. */
    private fun splitRow(line: String): List<String> {
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inMath = false
        var k = 0
        val body = line.removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        while (k < body.length) {
            val c = body[k]
            when {
                c == '\\' && k + 1 < body.length -> {
                    current.append(c).append(body[k + 1])
                    k++
                }
                c == '$' -> {
                    inMath = !inMath
                    current.append(c)
                }
                c == '|' && !inMath -> {
                    cells += current.toString().trim()
                    current.clear()
                }
                else -> current.append(c)
            }
            k++
        }
        cells += current.toString().trim()
        return cells
    }

    // ---- Inline ----

    fun parseInline(text: String, bold: Boolean = false, italic: Boolean = false): List<Inline> {
        val out = mutableListOf<Inline>()
        val buffer = StringBuilder()
        fun flush() {
            if (buffer.isNotEmpty()) {
                out += Inline.Text(buffer.toString(), bold, italic)
                buffer.clear()
            }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length && text[i + 1] in "\\`*_[]()#+-.!\$|>" -> {
                    buffer.append(text[i + 1])
                    i += 2
                    continue
                }
                c == '$' -> {
                    val end = findUnescaped(text, '$', i + 1)
                    if (end > i + 1) {
                        flush()
                        out += Inline.Math(text.substring(i + 1, end))
                        i = end + 1
                        continue
                    }
                }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        flush()
                        out += Inline.Code(text.substring(i + 1, end))
                        i = end + 1
                        continue
                    }
                }
                text.startsWith("**", i) -> {
                    val end = findClosing(text, "**", i + 2)
                    if (end > i + 2) {
                        flush()
                        out += parseInline(text.substring(i + 2, end), true, italic)
                        i = end + 2
                        continue
                    }
                }
                c == '*' && i + 1 < text.length && !text[i + 1].isWhitespace() -> {
                    val end = findClosing(text, "*", i + 1)
                    if (end > i + 1) {
                        flush()
                        out += parseInline(text.substring(i + 1, end), bold, true)
                        i = end + 1
                        continue
                    }
                }
                c == '[' -> {
                    val close = findClosingBracket(text, i)
                    if (close > 0 && close + 1 < text.length && text[close + 1] == '(') {
                        val end = text.indexOf(')', close + 2)
                        if (end > 0) {
                            flush()
                            val href = text.substring(close + 2, end).trim()
                            val external = href.contains("://")
                            val target = if (external) href else href.substringBefore('#').removeSuffix(".md").substringAfterLast('/')
                            out += Inline.Link(target, parseInline(text.substring(i + 1, close), bold, italic), external)
                            i = end + 1
                            continue
                        }
                    }
                }
            }
            buffer.append(c)
            i++
        }
        flush()
        return out
    }

    private fun findUnescaped(text: String, ch: Char, from: Int): Int {
        var k = from
        while (k < text.length) {
            if (text[k] == '\\') {
                k += 2
                continue
            }
            if (text[k] == ch) return k
            k++
        }
        return -1
    }

    /** Closing marker that is not inside `$…$` and, for a single `*`, not part of `**`. */
    private fun findClosing(text: String, marker: String, from: Int): Int {
        var k = from
        var inMath = false
        while (k < text.length) {
            val c = text[k]
            if (c == '\\') {
                k += 2
                continue
            }
            if (c == '$') inMath = !inMath
            if (!inMath && text.startsWith(marker, k)) {
                if (marker == "*" && text.startsWith("**", k)) {
                    k += 2
                    continue
                }
                if (k > from && !text[k - 1].isWhitespace()) return k
            }
            k++
        }
        return -1
    }

    private fun findClosingBracket(text: String, open: Int): Int {
        var depth = 0
        var k = open
        var inMath = false
        while (k < text.length) {
            when (text[k]) {
                '\\' -> k++
                '$' -> inMath = !inMath
                '[' -> if (!inMath) depth++
                ']' -> if (!inMath && --depth == 0) return k
            }
            k++
        }
        return -1
    }

    // ---- Helpers ----

    fun plainText(content: List<Inline>): String = content.joinToString("") {
        when (it) {
            is Inline.Text -> it.text
            is Inline.Code -> it.text
            is Inline.Math -> it.tex
            is Inline.Link -> plainText(it.content)
        }
    }

    fun plainText(block: Block): String = when (block) {
        is Block.Heading -> plainText(block.content)
        is Block.Paragraph -> plainText(block.content)
        is Block.ListBlock -> block.items.joinToString(" ") { plainText(it) }
        is Block.Formula -> ""
        is Block.Note -> plainText(block.content)
        is Block.Table -> (block.header + block.rows.flatten()).joinToString(" ") { plainText(it) }
    }

    fun links(block: Block): List<String> {
        fun of(content: List<Inline>): List<String> = content.flatMap {
            when (it) {
                is Inline.Link -> (if (it.external) emptyList() else listOf(it.target)) + of(it.content)
                else -> emptyList()
            }
        }
        return when (block) {
            is Block.Heading -> of(block.content)
            is Block.Paragraph -> of(block.content)
            is Block.ListBlock -> block.items.flatMap { of(it) }
            is Block.Formula -> emptyList()
            is Block.Note -> of(block.content)
            is Block.Table -> (block.header + block.rows.flatten()).flatMap { of(it) }
        }
    }

    /** All formulas of a block (display and inline), for checking that they parse. */
    fun formulas(block: Block): List<String> {
        fun of(content: List<Inline>): List<String> = content.flatMap {
            when (it) {
                is Inline.Math -> listOf(it.tex)
                is Inline.Link -> of(it.content)
                else -> emptyList()
            }
        }
        return when (block) {
            is Block.Heading -> of(block.content)
            is Block.Paragraph -> of(block.content)
            is Block.ListBlock -> block.items.flatMap { of(it) }
            is Block.Formula -> listOf(block.tex)
            is Block.Note -> of(block.content)
            is Block.Table -> (block.header + block.rows.flatten()).flatMap { of(it) }
        }
    }
}
