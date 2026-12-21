package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import de.flkaiser.audioanalyzer.wiki.Block
import de.flkaiser.audioanalyzer.wiki.Inline
import de.flkaiser.audioanalyzer.wiki.Wiki
import de.flkaiser.audioanalyzer.wiki.WikiArticle
import de.flkaiser.audioanalyzer.wiki.WikiIndexEntry
import de.flkaiser.audioanalyzer.wiki.WikiMarkdown

/** The wiki's content for the stack [path] (see [WikiStack]); [onOpen] opens another article on top. */
@Composable
fun WikiScreen(path: String, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val wiki = remember { Wiki.get(context) }
    // Every page of the stack keeps its scroll position when the user comes back to it.
    val holder = rememberSaveableStateHolder()
    val id = WikiStack.top(path) ?: WikiStack.CONTENTS
    holder.SaveableStateProvider(path) {
        val article = wiki.article(id)
        if (id == WikiStack.CONTENTS || article == null) WikiContents(wiki, onOpen) else WikiArticleView(article, wiki, onOpen)
    }
}

/** Table of contents, laid out like the settings: sections with one row per article, and a search. */
@Composable
private fun WikiContents(wiki: Wiki, onOpen: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search the wiki") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
            }),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (query.isNotBlank()) {
            val results = wiki.search(query)
            if (results.isEmpty()) Hint("Nothing found for “$query”.") else EntryGroup(results, onOpen)
        } else {
            if (wiki.index.intro.isNotEmpty()) {
                WikiText(wiki.index.intro, MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant), onOpen)
            }
            for (section in wiki.index.sections) {
                Section(section.title)
                EntryGroup(section.entries, onOpen)
            }
        }
    }
}

/** Rows of article links in one rounded group, like a block of settings. */
@Composable
private fun EntryGroup(entries: List<WikiIndexEntry>, onOpen: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Column {
            entries.forEachIndexed { i, entry ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                EntryRow(entry.title, entry.summary) { onOpen(entry.id) }
            }
        }
    }
}

@Composable
private fun EntryRow(title: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary.isNotEmpty()) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One article: title, the short answer highlighted, then headings, text, formulas, notes and tables. */
@Composable
private fun WikiArticleView(article: WikiArticle, wiki: Wiki, onOpen: (String) -> Unit) {
    val body = MaterialTheme.typography.bodyMedium.copy(lineHeight = 1.45.em)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(article.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        val blocks = article.blocks
        val lead = article.lead
        if (lead != null) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                WikiText(lead, body.copy(color = MaterialTheme.colorScheme.onSecondaryContainer), onOpen, Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        for (block in if (lead != null) blocks.drop(1) else blocks) {
            WikiBlock(block, body, wiki, onOpen)
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
        TextButton(onClick = { onOpen(WikiStack.CONTENTS) }) { Text("All wiki topics") }
    }
}

@Composable
private fun WikiBlock(block: Block, body: TextStyle, wiki: Wiki, onOpen: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    when (block) {
        is Block.Heading -> {
            val style = if (block.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall
            WikiText(block.content, style.copy(fontWeight = FontWeight.SemiBold), onOpen, Modifier.padding(top = if (block.level <= 2) 8.dp else 2.dp))
        }
        is Block.Paragraph -> WikiText(block.content, body, onOpen)
        is Block.ListBlock -> {
            val links = block.items.mapNotNull { item -> (item.singleOrNull() as? Inline.Link)?.takeIf { !it.external } }
            if (!block.ordered && links.size == block.items.size) {
                // A list of links only ("See also"): rows like the contents.
                EntryGroup(links.map { link -> wiki.index.entries.firstOrNull { it.id == link.target } ?: WikiIndexEntry(link.target, WikiMarkdown.plainText(link.content), "") }, onOpen)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    block.items.forEachIndexed { i, item ->
                        Row {
                            Text(if (block.ordered) "${i + 1}." else "•", style = body, modifier = Modifier.width(if (block.ordered) 22.dp else 14.dp))
                            WikiText(item, body, onOpen, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        is Block.Formula -> FormulaBlock(block.tex)
        is Block.Note -> Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest),
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(colors.primary))
            WikiText(block.content, MaterialTheme.typography.bodySmall.copy(lineHeight = 1.4.em), onOpen, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
        is Block.Table -> WikiTable(block, onOpen)
    }
}

/** A display formula, centred; wide formulas scroll sideways instead of being squeezed. */
@Composable
private fun FormulaBlock(tex: String) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.padding(vertical = 4.dp)) {
            val width = maxWidth
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Box(Modifier.widthIn(min = width).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Formula(tex)
                }
            }
        }
    }
}

@Composable
private fun WikiTable(table: Block.Table, onOpen: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodySmall.copy(lineHeight = 1.35.em)
    // Columns as wide as their longest text needs, within limits, so short columns don't waste space.
    val columns = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    val weights = remember(table) {
        List(columns) { c ->
            val longest = (listOfNotNull(table.header.getOrNull(c)) + table.rows.mapNotNull { it.getOrNull(c) })
                .maxOfOrNull { WikiMarkdown.plainText(it).length } ?: 1
            longest.coerceIn(4, 28).toFloat()
        }
    }
    Surface(shape = RoundedCornerShape(10.dp), color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column {
            if (table.header.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 6.dp)) {
                    for (c in 0 until columns) {
                        WikiText(table.header.getOrNull(c) ?: emptyList(), style.copy(fontWeight = FontWeight.SemiBold), onOpen, Modifier.weight(weights[c]).padding(horizontal = 4.dp))
                    }
                }
            }
            table.rows.forEachIndexed { r, row ->
                if (r > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    for (c in 0 until columns) {
                        WikiText(row.getOrNull(c) ?: emptyList(), style, onOpen, Modifier.weight(weights[c]).padding(horizontal = 4.dp))
                    }
                }
            }
        }
    }
}

/** Running text with bold, italic, code, inline formulas and links (to articles or the web). */
@Composable
private fun WikiText(content: List<Inline>, style: TextStyle, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val text = remember(content, linkColor, codeBackground) {
        buildAnnotatedString { appendInlines(content, linkColor, codeBackground, onOpen) }
    }
    Text(text, style = style, modifier = modifier)
}

private fun AnnotatedString.Builder.appendInlines(content: List<Inline>, linkColor: Color, codeBackground: Color, onOpen: (String) -> Unit) {
    for (inline in content) {
        when (inline) {
            is Inline.Text -> withStyle(
                SpanStyle(
                    fontWeight = if (inline.bold) FontWeight.SemiBold else null,
                    fontStyle = if (inline.italic) FontStyle.Italic else null,
                ),
            ) { append(inline.text) }
            is Inline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) { append(inline.text) }
            is Inline.Math -> InlineMath.append(this, inline.tex)
            is Inline.Link -> {
                val styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = if (inline.external) TextDecoration.Underline else null, fontWeight = FontWeight.Medium))
                val link = if (inline.external) {
                    LinkAnnotation.Url(inline.target, styles)
                } else {
                    LinkAnnotation.Clickable(inline.target, styles) { onOpen(inline.target) }
                }
                withLink(link) { appendInlines(inline.content, linkColor, codeBackground, onOpen) }
            }
        }
    }
}
