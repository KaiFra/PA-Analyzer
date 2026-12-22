package de.flkaiser.audioanalyzer.wiki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Checks the articles in assets/wiki: complete, linked correctly, formulas that parse. */
class WikiContentTest {

    private val dir = File("src/main/assets/wiki")
    private val files = dir.listFiles { f -> f.name.endsWith(".md") }!!.associateBy { it.name.removeSuffix(".md") }
    private val wiki = Wiki.load(files.keys.map { "$it.md" }) { name -> File(dir, name).readText() }

    @Test
    fun everyTopicHasAnArticleInTheIndex() {
        val indexed = wiki.index.entries.map { it.id }.toSet()
        for (topic in WikiTopic.entries) {
            assertNotNull("No article for ${topic.id}", wiki.article(topic))
            assertTrue("${topic.id} is not in index.md", topic.id in indexed)
        }
    }

    @Test
    fun everyArticleIsInTheIndexAndHasATopic() {
        val indexed = wiki.index.entries.map { it.id }.toSet()
        for (id in files.keys - Wiki.INDEX) {
            assertTrue("$id.md is not listed in index.md", id in indexed)
            assertNotNull("$id has no WikiTopic", WikiTopic.of(id))
        }
        assertEquals("Index entries listed twice", indexed.size, wiki.index.entries.size)
    }

    @Test
    fun linksPointToArticles() {
        for (article in wiki.allArticles) {
            for (target in article.links) assertNotNull("${article.id} links to missing $target", wiki.article(target))
        }
    }

    @Test
    fun articlesHaveTitleLeadAndSummary() {
        for (entry in wiki.index.entries) {
            val article = wiki.article(entry.id)!!
            assertTrue("${entry.id}: no title", article.title != entry.id)
            assertNotNull("${entry.id}: no lead paragraph", article.lead)
            assertTrue("${entry.id}: no summary in index.md", entry.summary.isNotBlank())
        }
    }

    @Test
    fun formulasParse() {
        for (article in wiki.allArticles) {
            for (tex in article.blocks.flatMap { WikiMarkdown.formulas(it) }) {
                val (_, unknown) = MathParser.parseWithDiagnostics(tex)
                assertTrue("${article.id}: $unknown in $tex", unknown.isEmpty())
            }
        }
    }

    @Test
    fun formulasAreBalanced() {
        for ((id, file) in files) {
            val text = file.readText()
            assertEquals("$id: odd number of \$\$", 0, Regex("""\$\$""").findAll(text).count() % 2)
        }
    }

    @Test
    fun onlyPlainHyphens() {
        for ((id, file) in files) {
            val text = file.readText()
            assertTrue("$id uses an en or em dash; write - instead", '\u2013' !in text && '\u2014' !in text)
        }
    }

    @Test
    fun searchFindsArticlesByTitleAndText() {
        assertEquals("harmonic-distortion", wiki.search("THD").first().id)
        assertTrue(wiki.search("Schroeder").any { it.id == "reverberation" })
        assertTrue(wiki.search("").isEmpty())
        assertTrue(wiki.search("xylophone banana").isEmpty())
    }
}
