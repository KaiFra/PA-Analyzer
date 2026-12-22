package de.flkaiser.audioanalyzer.ui

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.flkaiser.audioanalyzer.wiki.AccentKind
import de.flkaiser.audioanalyzer.wiki.AtomClass
import de.flkaiser.audioanalyzer.wiki.DrawOp
import de.flkaiser.audioanalyzer.wiki.GlyphMetrics
import de.flkaiser.audioanalyzer.wiki.MathBox
import de.flkaiser.audioanalyzer.wiki.MathFont
import de.flkaiser.audioanalyzer.wiki.MathLayout
import de.flkaiser.audioanalyzer.wiki.MathMetrics
import de.flkaiser.audioanalyzer.wiki.MathNode
import de.flkaiser.audioanalyzer.wiki.MathParser

/** Measures and draws formula text with Android's serif font (math italic for variables). */
private class PaintMetrics : MathMetrics {
    private val regular = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    private val italic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    private val bold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = Rect()

    fun paintFor(font: MathFont, size: Float, color: Int): Paint = paint.apply {
        typeface = when (font) {
            MathFont.ITALIC -> italic
            MathFont.BOLD -> bold
            MathFont.ROMAN, MathFont.TEXT -> regular
        }
        textSize = size
        this.color = color
        style = Paint.Style.FILL
    }

    override fun measure(text: String, font: MathFont, size: Float): GlyphMetrics {
        val p = paintFor(font, size, 0)
        val width = p.measureText(text)
        p.getTextBounds(text, 0, text.length, bounds)
        // Ink overhanging the advance on the right (slanted letters), so superscripts don't collide.
        val overhang = (bounds.right - width).coerceAtLeast(0f)
        val ascent = if (text.isBlank()) 0f else -bounds.top.toFloat()
        val descent = if (text.isBlank()) 0f else bounds.bottom.toFloat()
        return GlyphMetrics(width, ascent, descent, if (font == MathFont.ITALIC) overhang else 0f)
    }
}

private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

/** A display formula from LaTeX source, drawn at its natural size. */
@Composable
fun Formula(tex: String, modifier: Modifier = Modifier, fontSize: TextUnit = 18.sp, color: Color = MaterialTheme.colorScheme.onSurface) {
    val density = LocalDensity.current
    val sizePx = with(density) { fontSize.toPx() }
    val metrics = remember { PaintMetrics() }
    val node = remember(tex) { MathParser.parse(tex) }
    val box: MathBox = remember(node, sizePx) { MathLayout(metrics, sizePx).layout(node, display = true) }
    val pad = 0.15f * sizePx
    val width = with(density) { (box.width + 2 * pad).toDp() }
    val height = with(density) { (box.height + 2 * pad).toDp() }
    val description = remember(node) { MathSpeech.linear(node) }
    val argb = color.toArgb()
    Canvas(modifier.size(width, height).semantics { contentDescription = description }) {
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            val dy = pad + box.ascent
            for (op in box.ops) {
                when (op) {
                    is DrawOp.Text -> c.drawText(op.text, op.x + pad, op.y + dy, metrics.paintFor(op.font, op.size, argb))
                    is DrawOp.Shape -> {
                        val path = android.graphics.Path()
                        path.moveTo(op.points[0] + pad, op.points[1] + dy)
                        for (i in 2 until op.points.size step 2) path.lineTo(op.points[i] + pad, op.points[i + 1] + dy)
                        if (op.fill) {
                            path.close()
                            fillPaint.color = argb
                            c.drawPath(path, fillPaint)
                        }
                        if (op.stroke > 0f) {
                            strokePaint.color = argb
                            strokePaint.strokeWidth = op.stroke
                            c.drawPath(path, strokePaint)
                        }
                    }
                }
            }
        }
    }
}

/** Formulas as plain text: for screen readers, and inline in running text. */
object MathSpeech {
    fun linear(node: MathNode): String = when (node) {
        is MathNode.Row -> node.items.joinToString("") { item ->
            val text = linear(item)
            when ((item as? MathNode.Glyph)?.atom) {
                AtomClass.REL, AtomClass.BIN -> " $text "
                AtomClass.PUNCT -> "$text "
                else -> text
            }
        }.replace("  ", " ")
        is MathNode.Glyph -> node.text
        is MathNode.Scripts -> linear(node.base) + (node.sub?.let { "_" + group(it) } ?: "") + (node.sup?.let { "^" + group(it) } ?: "")
        is MathNode.Fraction -> group(node.numerator) + "/" + group(node.denominator)
        is MathNode.Radical -> "√" + group(node.body)
        is MathNode.BigOp -> node.symbol + (node.sub?.let { "_" + group(it) } ?: "") + (node.sup?.let { "^" + group(it) } ?: "") + " "
        is MathNode.Delimited -> (if (node.left == ".") "" else node.left) + linear(node.body) + (if (node.right == ".") "" else node.right)
        is MathNode.Sized -> node.delimiter
        is MathNode.Accent -> linear(node.body)
        is MathNode.Space -> if (node.em > 0.2f) " " else ""
        is MathNode.Table -> node.rows.joinToString("; ") { row -> row.joinToString(" ") { linear(it) } }
    }.trim()

    private fun simple(node: MathNode): Boolean = when (node) {
        is MathNode.Glyph -> true
        is MathNode.Row -> node.items.size == 1 && simple(node.items[0])
        is MathNode.Scripts -> simple(node.base)
        is MathNode.Delimited -> true
        else -> false
    }

    private fun group(node: MathNode): String = if (simple(node)) linear(node) else "(" + linear(node) + ")"
}

/** Inline formulas in running text: italic serif variables, raised and lowered scripts, a/b fractions. */
object InlineMath {
    private val serif = SpanStyle(fontFamily = FontFamily.Serif)
    private val italic = SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
    private val boldStyle = SpanStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)

    fun append(builder: AnnotatedString.Builder, tex: String) {
        append(builder, MathParser.parse(tex))
    }

    private fun append(b: AnnotatedString.Builder, node: MathNode) {
        when (node) {
            is MathNode.Row -> for ((i, item) in node.items.withIndex()) {
                val atom = (item as? MathNode.Glyph)?.atom
                val spaced = i > 0 && (atom == AtomClass.REL || (atom == AtomClass.BIN && i < node.items.lastIndex))
                if (spaced) b.append(" ")
                append(b, item)
                if (spaced || atom == AtomClass.PUNCT) b.append(" ")
            }
            is MathNode.Glyph -> styled(b, if (node.font == MathFont.ITALIC) italic else if (node.font == MathFont.BOLD) boldStyle else serif) { append(node.text) }
            is MathNode.Scripts -> {
                append(b, node.base)
                scripts(b, node.sub, node.sup)
            }
            is MathNode.Fraction -> {
                group(b, node.numerator)
                styled(b, serif) { append("/") }
                group(b, node.denominator)
            }
            is MathNode.Radical -> {
                styled(b, serif) { append("√") }
                group(b, node.body)
            }
            is MathNode.BigOp -> {
                val last = b.length.let { if (it > 0) b.toAnnotatedString().text.last() else ' ' }
                if (node.symbol.first().isLetter() && !last.isWhitespace() && last != '(') b.append("\u2009")
                styled(b, serif) { append(node.symbol) }
                scripts(b, node.sub, node.sup)
                if (node.symbol.first().isLetter()) b.append(" ")
            }
            is MathNode.Delimited -> {
                if (node.left != ".") styled(b, serif) { append(node.left) }
                append(b, node.body)
                if (node.right != ".") styled(b, serif) { append(node.right) }
            }
            is MathNode.Sized -> styled(b, serif) { append(node.delimiter) }
            is MathNode.Accent -> {
                append(b, node.body)
                val mark = when (node.kind) {
                    AccentKind.HAT -> "\u0302"
                    AccentKind.BAR -> "\u0304"
                    AccentKind.TILDE -> "\u0303"
                    AccentKind.VEC -> "\u20D7"
                    AccentKind.DOT -> "\u0307"
                    AccentKind.DDOT -> "\u0308"
                }
                if (isSingleGlyph(node.body)) b.append(mark)
            }
            is MathNode.Space -> if (node.em >= 0.3f) b.append(" ") else if (node.em > 0f) b.append("\u2009")
            is MathNode.Table -> node.rows.forEachIndexed { r, row ->
                if (r > 0) b.append(", ")
                row.forEach { append(b, it) }
            }
        }
    }

    private fun scripts(b: AnnotatedString.Builder, sub: MathNode?, sup: MathNode?) {
        sub?.let { styled(b, SpanStyle(baselineShift = BaselineShift(-0.2f), fontSize = 0.72.em)) { append(this, it) } }
        sup?.let { styled(b, SpanStyle(baselineShift = BaselineShift(0.45f), fontSize = 0.72.em)) { append(this, it) } }
    }

    private fun isSingleGlyph(node: MathNode): Boolean =
        node is MathNode.Glyph && node.text.length == 1 || node is MathNode.Row && node.items.size == 1 && isSingleGlyph(node.items[0])

    private fun group(b: AnnotatedString.Builder, node: MathNode) {
        val simple = when (node) {
            is MathNode.Glyph, is MathNode.Delimited -> true
            is MathNode.Row -> node.items.size == 1 && (node.items[0] is MathNode.Glyph || node.items[0] is MathNode.Scripts)
            is MathNode.Scripts -> true
            else -> false
        }
        if (simple) {
            append(b, node)
        } else {
            styled(b, serif) { append("(") }
            append(b, node)
            styled(b, serif) { append(")") }
        }
    }

    private inline fun styled(b: AnnotatedString.Builder, style: SpanStyle, block: AnnotatedString.Builder.() -> Unit) {
        val index = b.pushStyle(style)
        b.block()
        b.pop(index)
    }
}
