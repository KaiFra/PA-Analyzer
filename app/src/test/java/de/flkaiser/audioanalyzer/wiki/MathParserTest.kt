package de.flkaiser.audioanalyzer.wiki

import de.flkaiser.audioanalyzer.wiki.MathNode.BigOp
import de.flkaiser.audioanalyzer.wiki.MathNode.Fraction
import de.flkaiser.audioanalyzer.wiki.MathNode.Glyph
import de.flkaiser.audioanalyzer.wiki.MathNode.Row
import de.flkaiser.audioanalyzer.wiki.MathNode.Scripts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathParserTest {

    private fun parse(tex: String): Row {
        val (node, unknown) = MathParser.parseWithDiagnostics(tex)
        assertTrue("unknown: $unknown", unknown.isEmpty())
        return node as Row
    }

    @Test
    fun lettersAreItalicNumbersUpright() {
        val row = parse("x = 12.5")
        assertEquals(Glyph("x", AtomClass.ORD, MathFont.ITALIC), row.items[0])
        assertEquals(AtomClass.REL, (row.items[1] as Glyph).atom)
        assertEquals(Glyph("12.5", AtomClass.ORD, MathFont.ROMAN), row.items[2])
    }

    @Test
    fun minusIsAMathMinus() {
        assertEquals("−", (parse("a - b").items[1] as Glyph).text)
    }

    @Test
    fun scriptsTakeOneCharacterOrAGroup() {
        val row = parse("x^23 H_{k}")
        val x = row.items[0] as Scripts
        assertEquals(Glyph("2", AtomClass.ORD, MathFont.ROMAN), x.sup)
        assertEquals(Glyph("3", AtomClass.ORD, MathFont.ROMAN), row.items[1])
        assertEquals(Row(listOf(Glyph("k", AtomClass.ORD, MathFont.ITALIC))), (row.items[2] as Scripts).sub)
    }

    @Test
    fun fractionsAndRoots() {
        val frac = parse("\\frac{a}{b}").items.single() as Fraction
        assertEquals(Row(listOf(Glyph("a", AtomClass.ORD, MathFont.ITALIC))), frac.numerator)
        val root = parse("\\sqrt[3]{x}").items.single() as MathNode.Radical
        assertEquals(Row(listOf(Glyph("3", AtomClass.ORD, MathFont.ROMAN))), root.index)
    }

    @Test
    fun largeOperatorsKeepTheirLimits() {
        val sum = parse("\\sum_{k=2}^{N} x").items[0] as BigOp
        assertEquals("∑", sum.symbol)
        assertTrue(sum.limits)
        assertEquals(Row(listOf(Glyph("N", AtomClass.ORD, MathFont.ITALIC))), sum.sup)
        val log = parse("\\log_{10} x").items[0] as BigOp
        assertEquals("log", log.symbol)
        assertEquals(false, log.limits)
    }

    @Test
    fun greekTextAndOperatorNames() {
        val row = parse("\\tau \\Delta \\text{in s} \\operatorname{round}")
        assertEquals(Glyph("τ", AtomClass.ORD, MathFont.ITALIC), row.items[0])
        assertEquals(Glyph("Δ", AtomClass.ORD, MathFont.ROMAN), row.items[1])
        assertEquals(Glyph("in s", AtomClass.ORD, MathFont.TEXT), row.items[2])
        assertEquals("round", (row.items[3] as BigOp).symbol)
    }

    @Test
    fun leftRightDelimiters() {
        val d = parse("\\left( \\frac{1}{2} \\right)").items.single() as MathNode.Delimited
        assertEquals("(", d.left)
        assertEquals(")", d.right)
    }

    @Test
    fun casesEnvironment() {
        val table = parse("w = \\begin{cases} 1 & e > 0 \\\\ 0.35 & e \\le 0 \\end{cases}").items[2] as MathNode.Table
        assertEquals(2, table.rows.size)
        assertEquals(2, table.rows[0].size)
        assertEquals("{", table.left)
    }

    @Test
    fun linesOutsideAnEnvironmentAreStacked() {
        val (node, unknown) = MathParser.parseWithDiagnostics("a = b \\\\ c = d")
        assertTrue(unknown.isEmpty())
        assertEquals(2, (node as MathNode.Table).rows.size)
    }

    @Test
    fun unknownCommandsAreReportedNotThrown() {
        val (node, unknown) = MathParser.parseWithDiagnostics("\\foo x")
        assertEquals(listOf("\\foo"), unknown)
        assertEquals(2, (node as Row).items.size)
    }

    @Test
    fun primesBecomeSuperscripts() {
        val s = parse("f'").items.single() as Scripts
        assertEquals(Glyph("′", AtomClass.ORD, MathFont.ROMAN), s.sup)
    }
}
