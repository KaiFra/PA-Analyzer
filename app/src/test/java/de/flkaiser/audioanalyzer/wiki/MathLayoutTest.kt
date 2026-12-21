package de.flkaiser.audioanalyzer.wiki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathLayoutTest {

    /** Every character 0.5 em wide, 0.7 em above and 0.2 em below the baseline. */
    private val metrics = MathMetrics { text, _, size -> GlyphMetrics(0.5f * size * text.length, 0.7f * size, 0.2f * size) }
    private val layout = MathLayout(metrics, 20f)

    private fun texts(box: MathBox) = box.ops.filterIsInstance<DrawOp.Text>()

    @Test
    fun relationsGetSpaceAroundThem() {
        val tight = layout.layout(MathParser.parse("ab"))
        val spaced = layout.layout(MathParser.parse("a=b"))
        // Three glyphs of 10 px plus two thick spaces (5/18 em each).
        assertEquals(20f, tight.width, 0.01f)
        assertEquals(30f + 2 * 5f / 18 * 20f, spaced.width, 0.01f)
    }

    @Test
    fun leadingMinusIsNotABinaryOperator() {
        val box = layout.layout(MathParser.parse("-x"))
        assertEquals(20f, box.width, 0.01f)
    }

    @Test
    fun fractionStacksAroundTheAxis() {
        val box = layout.layout(MathParser.parse("\\frac{a}{b}"))
        val (num, den) = texts(box)
        assertTrue("numerator above the baseline", num.y < 0)
        assertTrue("denominator below the numerator", den.y > num.y)
        val bar = box.ops.filterIsInstance<DrawOp.Shape>().single()
        assertEquals(-0.25f * 20f, bar.points[1], 0.01f)
        assertTrue(box.ascent > 0.7f * 20f && box.descent > 0.2f * 20f)
    }

    @Test
    fun superscriptIsRaisedAndSubscriptLowered() {
        val box = layout.layout(MathParser.parse("x_k^2"))
        val (base, sup, sub) = texts(box).let { Triple(it[0], it[1], it[2]) }
        assertEquals(0f, base.y, 0.01f)
        assertTrue(sup.y < 0 && sub.y > 0)
        assertTrue("scripts are smaller", sup.size < base.size && sub.size < base.size)
        assertEquals(base.x + 10f, sup.x, 0.01f)
    }

    @Test
    fun displaySumHasLimitsAboveAndBelow() {
        val box = layout.layout(MathParser.parse("\\sum_{k=1}^{N}"), display = true)
        val glyphs = texts(box)
        val sum = glyphs.first { it.text == "∑" }
        val n = glyphs.first { it.text == "N" }
        val k = glyphs.first { it.text == "k" }
        assertTrue(n.y < sum.y && k.y > sum.y)
        // Inline, the limits go to the side.
        val inline = texts(layout.layout(MathParser.parse("\\sum_{k=1}^{N}"), display = false))
        assertTrue(inline.first { it.text == "N" }.x > inline.first { it.text == "∑" }.x)
    }

    @Test
    fun alignedRowsLineUpAtTheRelation() {
        val box = layout.layout(MathParser.parse("\\begin{aligned} a &= b \\\\ ccc &= d \\end{aligned}"))
        val equals = texts(box).filter { it.text == "=" }
        assertEquals(2, equals.size)
        assertEquals(equals[0].x, equals[1].x, 0.01f)
        assertTrue(equals[1].y > equals[0].y)
    }

    @Test
    fun delimitersGrowWithTheirContent() {
        val small = layout.layout(MathParser.parse("\\left( x \\right)"))
        val tall = layout.layout(MathParser.parse("\\left( \\frac{\\frac{a}{b}}{c} \\right)"))
        assertTrue(tall.height > small.height)
        assertTrue("tall parentheses are drawn as shapes", tall.ops.filterIsInstance<DrawOp.Shape>().size >= 3)
    }

    @Test
    fun everyFormulaHasAPositiveSize() {
        for (tex in listOf("\\sqrt{x}", "\\hat{H}", "\\begin{cases} 1 & x \\end{cases}", "\\int_0^\\infty h^2\\,dt", "\\big( x \\big)")) {
            val box = layout.layout(MathParser.parse(tex))
            assertTrue(tex, box.width > 0 && box.height > 0)
        }
    }
}
