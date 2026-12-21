package de.flkaiser.audioanalyzer.wiki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WikiMarkdownTest {

    @Test
    fun articleWithTitleLeadAndBlocks() {
        val article = WikiMarkdown.parseArticle(
            "thd",
            """
            # Harmonic distortion

            Short **answer** with ${'$'}f${'$'}
            on two lines.

            ## Formula

            ${'$'}${'$'}
            d = \frac{a}{b}
            ${'$'}${'$'}

            - one
            - two [link](sweep.md)

            > A note.

            | A | B |
            | --- | --- |
            | ${'$'}x|y${'$'} | 2 |
            """.trimIndent(),
        )
        assertEquals("Harmonic distortion", article.title)
        val lead = article.lead!!
        assertEquals(Inline.Text("Short "), lead[0])
        assertEquals(Inline.Text("answer", bold = true), lead[1])
        assertEquals(Inline.Math("f"), lead[3])
        assertEquals(Inline.Text(" on two lines."), lead[4])
        val blocks = article.blocks
        assertEquals(Block.Heading(2, listOf(Inline.Text("Formula"))), blocks[1])
        assertEquals(Block.Formula("d = \\frac{a}{b}"), blocks[2])
        assertEquals(2, (blocks[3] as Block.ListBlock).items.size)
        assertTrue(blocks[4] is Block.Note)
        val table = blocks[5] as Block.Table
        assertEquals(2, table.header.size)
        assertEquals(listOf(Inline.Math("x|y")), table.rows[0][0])
        assertEquals(setOf("sweep"), article.links)
    }

    @Test
    fun inlineMarkup() {
        val inline = WikiMarkdown.parseInline("*it* `code` [web](https://example.com) [art](other.md#x) a \\* b")
        assertEquals(Inline.Text("it", italic = true), inline[0])
        assertEquals(Inline.Code("code"), inline[2])
        assertEquals(Inline.Link("https://example.com", listOf(Inline.Text("web")), external = true), inline[4])
        assertEquals(Inline.Link("other", listOf(Inline.Text("art")), external = false), inline[6])
        assertEquals(Inline.Text(" a * b"), inline[7])
    }

    @Test
    fun asterisksInsideFormulasDontStartItalic() {
        val inline = WikiMarkdown.parseInline("*see ${'$'}x^*${'$'} here*")
        assertEquals(listOf(Inline.Text("see ", italic = true), Inline.Math("x^*"), Inline.Text(" here", italic = true)), inline)
    }

    @Test
    fun indexSectionsAndEntries() {
        val index = WikiMarkdown.parseIndex(
            """
            # Wiki

            Intro text.

            ## Basics

            - [Decibels](decibels.md) - dB and levels
            - [FFT](fft.md) - Spectra

            ## Live

            - [BPM](bpm.md) - Tempo
            """.trimIndent(),
        )
        assertEquals("Wiki", index.title)
        assertEquals(listOf("Basics", "Live"), index.sections.map { it.title })
        assertEquals("decibels", index.sections[0].entries[0].id)
        assertEquals("dB and levels", index.sections[0].entries[0].summary)
        assertEquals(3, index.entries.size)
    }
}
