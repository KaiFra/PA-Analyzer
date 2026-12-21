package de.flkaiser.audioanalyzer.wiki

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Size of a piece of text: [width] is the advance, [ascent]/[descent] the ink above/below the baseline. */
class GlyphMetrics(val width: Float, val ascent: Float, val descent: Float, val italicCorrection: Float = 0f)

/** Measures text for the layout; implemented with Android's Paint in the app and with fixed sizes in tests. */
fun interface MathMetrics {
    fun measure(text: String, font: MathFont, size: Float): GlyphMetrics
}

/** What to draw, relative to the formula's origin (left end of the baseline, y grows downwards). */
sealed interface DrawOp {
    /** Text with its baseline at [y]. */
    data class Text(val text: String, val font: MathFont, val size: Float, val x: Float, val y: Float) : DrawOp

    /** A polyline (stroked) or polygon (filled). Coordinates alternate x, y. */
    data class Shape(val points: FloatArray, val stroke: Float, val fill: Boolean = false) : DrawOp
}

/** A laid-out formula or part of it. */
class MathBox(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val ops: List<DrawOp>,
    /** Extra room a superscript needs after a slanted letter. */
    val italicCorrection: Float = 0f,
) {
    val height: Float get() = ascent + descent

    fun shifted(dx: Float, dy: Float): List<DrawOp> = if (dx == 0f && dy == 0f) ops else ops.map {
        when (it) {
            is DrawOp.Text -> it.copy(x = it.x + dx, y = it.y + dy)
            is DrawOp.Shape -> DrawOp.Shape(FloatArray(it.points.size) { i -> it.points[i] + if (i % 2 == 0) dx else dy }, it.stroke, it.fill)
        }
    }

    companion object {
        val EMPTY = MathBox(0f, 0f, 0f, emptyList())
    }
}

/**
 * Lays out a [MathNode] like TeX does, simplified: atom spacing, scripts, fractions on the
 * math axis, stretchy delimiters and roots, large operators with limits, aligned rows.
 * Sizes are in pixels; [size] is the font size of the formula.
 */
class MathLayout(private val metrics: MathMetrics, private val size: Float) {

    /** [display]: block formula (larger operators, limits above and below, full-size fractions). */
    private class Style(val size: Float, val display: Boolean, val depth: Int) {
        fun text() = Style(size, false, depth)
        fun script() = Style(if (depth >= 1) size * 0.8f else size * 0.7f, false, depth + 1)
        fun fraction() = if (display) Style(size, false, depth) else script()
    }

    fun layout(node: MathNode, display: Boolean = true): MathBox = layout(node, Style(size, display, 0))

    private fun axis(s: Style) = 0.25f * s.size
    private fun rule(s: Style) = max(0.045f * s.size, 1f)

    private fun layout(node: MathNode, s: Style): MathBox = when (node) {
        is MathNode.Row -> row(node.items, s)
        is MathNode.Glyph -> glyph(node.text, node.font, s.size)
        is MathNode.Scripts -> scripts(layout(node.base, s), node.sub, node.sup, s)
        is MathNode.Fraction -> fraction(node, s)
        is MathNode.Radical -> radical(node, s)
        is MathNode.BigOp -> bigOp(node, s)
        is MathNode.Delimited -> delimited(node, s)
        is MathNode.Sized -> delimiter(node.delimiter, node.scale * s.size * 0.5f, s)
        is MathNode.Accent -> accent(node, s)
        is MathNode.Space -> MathBox(node.em * s.size, 0f, 0f, emptyList())
        is MathNode.Table -> table(node, s)
    }

    private fun glyph(text: String, font: MathFont, size: Float): MathBox {
        if (text.isEmpty()) return MathBox.EMPTY
        val m = metrics.measure(text, font, size)
        return MathBox(m.width, max(m.ascent, 0f), max(m.descent, 0f), listOf(DrawOp.Text(text, font, size, 0f, 0f)), m.italicCorrection)
    }

    // ---- Rows and spacing ----

    private fun atomOf(node: MathNode): AtomClass? = when (node) {
        is MathNode.Glyph -> node.atom
        is MathNode.Scripts -> atomOf(node.base) ?: AtomClass.ORD
        is MathNode.Fraction, is MathNode.Delimited -> AtomClass.INNER
        is MathNode.BigOp -> AtomClass.OP
        is MathNode.Sized -> node.atom
        is MathNode.Space -> null
        is MathNode.Row -> if (node.items.isEmpty()) AtomClass.ORD else AtomClass.ORD
        else -> AtomClass.ORD
    }

    /** Space in mu (1/18 em) between two atoms, after TeX's table (TeXbook, chapter 18). */
    private fun spacing(left: AtomClass, right: AtomClass, s: Style): Int {
        val script = s.depth > 0
        return when (left) {
            AtomClass.ORD -> when (right) {
                AtomClass.OP -> 3
                AtomClass.BIN -> if (script) 0 else 4
                AtomClass.REL -> if (script) 0 else 5
                AtomClass.INNER -> if (script) 0 else 3
                else -> 0
            }
            AtomClass.OP -> when (right) {
                AtomClass.ORD, AtomClass.OP -> 3
                AtomClass.REL -> if (script) 0 else 5
                AtomClass.INNER -> if (script) 0 else 3
                else -> 0
            }
            AtomClass.BIN -> when (right) {
                AtomClass.ORD, AtomClass.OP, AtomClass.OPEN, AtomClass.INNER -> if (script) 0 else 4
                else -> 0
            }
            AtomClass.REL -> when (right) {
                AtomClass.ORD, AtomClass.OP, AtomClass.OPEN, AtomClass.INNER -> if (script) 0 else 5
                else -> 0
            }
            AtomClass.OPEN -> 0
            AtomClass.CLOSE -> when (right) {
                AtomClass.OP -> 3
                AtomClass.BIN -> if (script) 0 else 4
                AtomClass.REL -> if (script) 0 else 5
                AtomClass.INNER -> if (script) 0 else 3
                else -> 0
            }
            AtomClass.PUNCT -> if (script || right == AtomClass.CLOSE) 0 else 3
            AtomClass.INNER -> when (right) {
                AtomClass.BIN -> if (script) 0 else 4
                AtomClass.REL -> if (script) 0 else 5
                AtomClass.CLOSE -> 0
                else -> if (script && right != AtomClass.OP) 0 else 3
            }
        }
    }

    private fun row(items: List<MathNode>, s: Style): MathBox {
        if (items.isEmpty()) return MathBox.EMPTY
        // A binary operator without operands on both sides (e.g. a leading minus) is an ordinary atom.
        val atoms = items.map { atomOf(it) }.toMutableList()
        var previous: AtomClass? = null
        for (i in atoms.indices) {
            val a = atoms[i] ?: continue
            if (a == AtomClass.BIN) {
                val next = atoms.drop(i + 1).firstOrNull { it != null }
                if (previous == null || previous in BIN_BREAKERS_BEFORE || next == null || next in BIN_BREAKERS_AFTER) atoms[i] = AtomClass.ORD
            }
            previous = atoms[i]
        }
        val ops = mutableListOf<DrawOp>()
        var x = 0f
        var ascent = 0f
        var descent = 0f
        var last: AtomClass? = null
        var lastBox: MathBox? = null
        for ((i, item) in items.withIndex()) {
            val atom = atoms[i]
            if (atom != null && last != null) x += spacing(last, atom, s) * s.size / 18f
            val box = layout(item, s)
            ops += box.shifted(x, 0f)
            x += box.width
            ascent = max(ascent, box.ascent)
            descent = max(descent, box.descent)
            if (atom != null) last = atom
            lastBox = box
        }
        return MathBox(x, ascent, descent, ops, lastBox?.italicCorrection ?: 0f)
    }

    // ---- Scripts ----

    private fun scripts(base: MathBox, subNode: MathNode?, supNode: MathNode?, s: Style): MathBox {
        val ss = s.script()
        val sup = supNode?.let { layout(it, ss) }
        val sub = subNode?.let { layout(it, ss) }
        var supShift = 0f
        var subShift = 0f
        if (sup != null) supShift = maxOf(base.ascent - 0.35f * s.size, 0.38f * s.size, sup.descent + 0.12f * s.size)
        if (sub != null) subShift = maxOf(base.descent + 0.05f * s.size, 0.18f * s.size, sub.ascent - 0.4f * s.size)
        if (sup != null && sub != null) {
            val gap = (supShift - sup.descent) - (sub.ascent - subShift)
            val minGap = 0.15f * s.size
            if (gap < minGap) subShift += minGap - gap
        }
        val ops = base.ops.toMutableList()
        var width = base.width
        val scriptSpace = 0.05f * s.size
        if (sup != null) {
            ops += sup.shifted(base.width + base.italicCorrection, -supShift)
            width = max(width, base.width + base.italicCorrection + sup.width + scriptSpace)
        }
        if (sub != null) {
            ops += sub.shifted(base.width, subShift)
            width = max(width, base.width + sub.width + scriptSpace)
        }
        val ascent = max(base.ascent, if (sup != null) supShift + sup.ascent else 0f)
        val descent = max(base.descent, if (sub != null) subShift + sub.descent else 0f)
        return MathBox(width, ascent, descent, ops)
    }

    // ---- Fractions and roots ----

    private fun fraction(node: MathNode.Fraction, s: Style): MathBox {
        val fs = s.fraction()
        val num = layout(node.numerator, fs)
        val den = layout(node.denominator, fs)
        val axis = axis(s)
        val rule = rule(s)
        val gap = if (s.display) 0.16f * s.size else 0.1f * s.size
        val pad = 0.1f * s.size
        val inner = max(num.width, den.width)
        val width = inner + 2 * pad
        val numBaseline = -(axis + rule / 2 + gap + num.descent)
        val denBaseline = -axis + rule / 2 + gap + den.ascent
        val ops = mutableListOf<DrawOp>()
        ops += num.shifted(pad + (inner - num.width) / 2, numBaseline)
        ops += den.shifted(pad + (inner - den.width) / 2, denBaseline)
        ops += DrawOp.Shape(floatArrayOf(pad * 0.4f, -axis, width - pad * 0.4f, -axis), rule)
        return MathBox(width, -numBaseline + num.ascent, denBaseline + den.descent, ops)
    }

    private fun radical(node: MathNode.Radical, s: Style): MathBox {
        val body = layout(node.body, s)
        val rule = rule(s)
        val clearance = if (s.display) 0.18f * s.size else 0.12f * s.size
        val top = -(max(body.ascent, 0.7f * s.size) + clearance)
        val bottom = max(body.descent, 0.2f * s.size) + 0.04f * s.size
        val height = bottom - top
        val signWidth = 0.5f * s.size + 0.04f * height
        val tickY = bottom - 0.42f * min(height, 1.4f * s.size)
        val ops = mutableListOf<DrawOp>()
        // The tick, the long stroke down and the rising stroke, then the bar over the body.
        ops += DrawOp.Shape(
            floatArrayOf(
                0.04f * s.size, tickY + 0.06f * s.size,
                0.16f * signWidth, tickY - 0.02f * s.size,
                0.48f * signWidth, bottom,
                signWidth, top,
                signWidth + body.width + 0.12f * s.size, top,
            ),
            rule,
        )
        ops += DrawOp.Shape(floatArrayOf(0.16f * signWidth, tickY - 0.02f * s.size, 0.48f * signWidth, bottom), rule * 1.8f)
        ops += body.shifted(signWidth + 0.06f * s.size, 0f)
        var width = signWidth + body.width + 0.16f * s.size
        var ascent = -top + rule
        node.index?.let { indexNode ->
            val index = layout(indexNode, s.script().script())
            val dx = max(0f, index.width - 0.35f * signWidth)
            ops.replaceAll { op -> MathBox(0f, 0f, 0f, listOf(op)).shifted(dx, 0f).first() }
            ops += index.shifted(0.05f * s.size, tickY - 0.12f * s.size - index.descent)
            width += dx
            ascent = max(ascent, -(tickY - 0.12f * s.size - index.descent) + index.ascent)
        }
        return MathBox(width, ascent, bottom + rule, ops)
    }

    // ---- Operators ----

    private fun bigOp(node: MathNode.BigOp, s: Style): MathBox {
        val isIntegral = node.symbol in setOf("∫", "∬", "∮")
        val symbolBox = if (node.large) {
            val scale = when {
                s.display && isIntegral -> 2.0f
                s.display -> 1.55f
                else -> 1.15f
            }
            val m = glyph(node.symbol, MathFont.ROMAN, s.size * scale)
            // Centre the symbol on the math axis.
            val dy = -axis(s) - (m.descent - m.ascent) / 2
            val ic = if (isIntegral) 0.25f * s.size * scale else 0f
            MathBox(m.width, m.ascent - dy, m.descent + dy, m.shifted(0f, dy), ic)
        } else {
            glyph(node.symbol, MathFont.ROMAN, s.size)
        }
        if (node.sub == null && node.sup == null) return symbolBox
        if (!(node.limits && s.display)) {
            if (isIntegral) {
                // Integral limits sit next to the slanted symbol: the upper one further right.
                val ss = s.script()
                val sup = node.sup?.let { layout(it, ss) }
                val sub = node.sub?.let { layout(it, ss) }
                val ops = symbolBox.ops.toMutableList()
                var width = symbolBox.width
                var ascent = symbolBox.ascent
                var descent = symbolBox.descent
                if (sup != null) {
                    val y = -symbolBox.ascent + sup.ascent * 0.9f
                    ops += sup.shifted(symbolBox.width + symbolBox.italicCorrection * 0.6f, y)
                    width = max(width, symbolBox.width + symbolBox.italicCorrection * 0.6f + sup.width)
                    ascent = max(ascent, -y + sup.ascent)
                }
                if (sub != null) {
                    val y = symbolBox.descent - sub.descent * 0.6f
                    ops += sub.shifted(symbolBox.width - symbolBox.italicCorrection * 0.3f, y)
                    width = max(width, symbolBox.width - symbolBox.italicCorrection * 0.3f + sub.width)
                    descent = max(descent, y + sub.descent)
                }
                return MathBox(width + 0.05f * s.size, ascent, descent, ops)
            }
            return scripts(symbolBox, node.sub, node.sup, s)
        }
        // Limits centred above and below.
        val ss = s.script()
        val sup = node.sup?.let { layout(it, ss) }
        val sub = node.sub?.let { layout(it, ss) }
        val width = maxOf(symbolBox.width, sup?.width ?: 0f, sub?.width ?: 0f)
        val gap = 0.12f * s.size
        val ops = mutableListOf<DrawOp>()
        ops += symbolBox.shifted((width - symbolBox.width) / 2, 0f)
        var ascent = symbolBox.ascent
        var descent = symbolBox.descent
        if (sup != null) {
            val y = -(symbolBox.ascent + gap + sup.descent)
            ops += sup.shifted((width - sup.width) / 2, y)
            ascent = -y + sup.ascent
        }
        if (sub != null) {
            val y = symbolBox.descent + gap + sub.ascent
            ops += sub.shifted((width - sub.width) / 2, y)
            descent = y + sub.descent
        }
        return MathBox(width, ascent, descent, ops)
    }

    // ---- Delimiters ----

    private fun delimited(node: MathNode.Delimited, s: Style): MathBox {
        val body = layout(node.body, s)
        val axis = axis(s)
        // Half height around the axis that covers the body (TeX: 90 % of it, at least the font's own).
        val half = max(max(body.ascent - axis, body.descent + axis) * 0.95f, 0.5f * s.size)
        val left = delimiter(node.left, half, s)
        val right = delimiter(node.right, half, s)
        val ops = mutableListOf<DrawOp>()
        ops += left.ops
        ops += body.shifted(left.width, 0f)
        ops += right.shifted(left.width + body.width, 0f)
        return MathBox(
            left.width + body.width + right.width,
            maxOf(body.ascent, left.ascent, right.ascent),
            maxOf(body.descent, left.descent, right.descent),
            ops,
        )
    }

    /** A delimiter reaching [half] above and below the math axis, drawn as a path so it can grow. */
    private fun delimiter(d: String, half: Float, s: Style): MathBox {
        if (d == "." || d.isEmpty()) return MathBox(0.1f * s.size, 0f, 0f, emptyList())
        // Up to about the font's own size, the font's glyph looks best.
        if (half <= 0.62f * s.size && d in setOf("(", ")", "[", "]", "{", "}", "|", "‖")) {
            val g = glyph(d, MathFont.ROMAN, s.size)
            return g
        }
        val axis = axis(s)
        val top = -axis - half
        val bottom = -axis + half
        val mid = -axis
        val stroke = rule(s) * 1.15f
        val w = (0.32f * s.size + 0.06f * half).coerceAtMost(0.6f * s.size)
        val ops = mutableListOf<DrawOp>()
        fun line(vararg p: Float) {
            ops += DrawOp.Shape(p, stroke)
        }
        when (d) {
            "(", ")" -> {
                // A crescent: two quadratic curves, thicker in the middle.
                val flip = d == ")"
                val thick = stroke * 2.2f
                val outer = quadratic(0.85f * w, top, 0.05f * w - 0.06f * half, mid, 0.85f * w, bottom)
                val inner = quadratic(0.85f * w, bottom, 0.05f * w - 0.06f * half + thick * 2, mid, 0.85f * w, top)
                val pts = outer + inner
                if (flip) for (i in pts.indices step 2) pts[i] = w - pts[i]
                ops += DrawOp.Shape(pts, stroke * 0.6f, fill = true)
            }
            "[" -> line(0.85f * w, top, 0.3f * w, top, 0.3f * w, bottom, 0.85f * w, bottom)
            "]" -> line(0.15f * w, top, 0.7f * w, top, 0.7f * w, bottom, 0.15f * w, bottom)
            "⌊" -> line(0.3f * w, top, 0.3f * w, bottom, 0.85f * w, bottom)
            "⌋" -> line(0.7f * w, top, 0.7f * w, bottom, 0.15f * w, bottom)
            "⌈" -> line(0.85f * w, top, 0.3f * w, top, 0.3f * w, bottom)
            "⌉" -> line(0.15f * w, top, 0.7f * w, top, 0.7f * w, bottom)
            "|" -> line(0.5f * w, top, 0.5f * w, bottom)
            "‖" -> {
                line(0.35f * w, top, 0.35f * w, bottom)
                line(0.75f * w, top, 0.75f * w, bottom)
            }
            "⟨" -> line(0.85f * w, top, 0.2f * w, mid, 0.85f * w, bottom)
            "⟩" -> line(0.15f * w, top, 0.8f * w, mid, 0.15f * w, bottom)
            "{", "}" -> {
                val flip = d == "}"
                val c = 0.5f * w
                val r = min(0.22f * s.size, half * 0.3f)
                val pts = quadratic(0.9f * w, top, c, top, c, top + r) +
                    floatArrayOf(c, mid - r) +
                    quadratic(c, mid - r, c, mid, 0.1f * w, mid).drop(2).toFloatArray() +
                    quadratic(0.1f * w, mid, c, mid, c, mid + r).drop(2).toFloatArray() +
                    floatArrayOf(c, bottom - r) +
                    quadratic(c, bottom - r, c, bottom, 0.9f * w, bottom).drop(2).toFloatArray()
                if (flip) for (i in pts.indices step 2) pts[i] = w - pts[i]
                ops += DrawOp.Shape(pts, stroke)
            }
            else -> return glyph(d, MathFont.ROMAN, s.size)
        }
        return MathBox(w, -top + stroke, bottom + stroke, ops)
    }

    private fun quadratic(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, steps: Int = 14): FloatArray {
        val out = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val u = 1 - t
            out[2 * i] = u * u * x0 + 2 * u * t * cx + t * t * x1
            out[2 * i + 1] = u * u * y0 + 2 * u * t * cy + t * t * y1
        }
        return out
    }

    // ---- Accents ----

    private fun accent(node: MathNode.Accent, s: Style): MathBox {
        val body = layout(node.body, s)
        val rule = rule(s)
        val skew = if (isItalicLetter(node.body)) 0.08f * s.size else 0f
        val w = max(body.width, 0.45f * s.size)
        val x0 = (body.width - w) / 2 + skew
        val base = -max(body.ascent, 0.45f * s.size) - 0.1f * s.size
        val ops = body.ops.toMutableList()
        var top = base
        when (node.kind) {
            AccentKind.HAT -> {
                val h = 0.18f * s.size
                ops += DrawOp.Shape(floatArrayOf(x0 + 0.12f * w, base, x0 + 0.5f * w, base - h, x0 + 0.88f * w, base), rule)
                top = base - h
            }
            AccentKind.BAR -> {
                val inset = if (node.body is MathNode.Glyph && body.width < 0.8f * s.size) 0.08f * w else 0f
                ops += DrawOp.Shape(floatArrayOf(x0 + inset, base, x0 + w - inset, base), rule)
            }
            AccentKind.TILDE -> {
                val pts = FloatArray(26)
                for (i in 0..12) {
                    val t = i / 12f
                    pts[2 * i] = x0 + 0.1f * w + 0.8f * w * t
                    pts[2 * i + 1] = base - 0.06f * s.size - 0.06f * s.size * sin(2 * PI * t).toFloat()
                }
                ops += DrawOp.Shape(pts, rule)
                top = base - 0.12f * s.size
            }
            AccentKind.VEC -> {
                val head = 0.12f * s.size
                ops += DrawOp.Shape(floatArrayOf(x0 + 0.05f * w, base, x0 + 0.95f * w, base), rule)
                ops += DrawOp.Shape(floatArrayOf(x0 + 0.95f * w - head, base - head * 0.7f, x0 + 0.95f * w, base, x0 + 0.95f * w - head, base + head * 0.7f), rule)
                top = base - head
            }
            AccentKind.DOT, AccentKind.DDOT -> {
                val r = 0.05f * s.size
                val centres = if (node.kind == AccentKind.DOT) listOf(0.5f) else listOf(0.32f, 0.68f)
                for (c in centres) ops += circle(x0 + c * w, base - r, r)
                top = base - 2 * r
            }
        }
        return MathBox(body.width, max(body.ascent, -top + rule), body.descent, ops, body.italicCorrection)
    }

    private fun isItalicLetter(node: MathNode): Boolean = when (node) {
        is MathNode.Glyph -> node.font == MathFont.ITALIC && node.text.length == 1
        is MathNode.Row -> node.items.size == 1 && isItalicLetter(node.items[0])
        else -> false
    }

    private fun circle(cx: Float, cy: Float, r: Float): DrawOp.Shape {
        val pts = FloatArray(24)
        for (i in 0 until 12) {
            val a = 2 * PI * i / 12
            pts[2 * i] = cx + r * kotlin.math.cos(a).toFloat()
            pts[2 * i + 1] = cy + r * sin(a).toFloat()
        }
        return DrawOp.Shape(pts, 0f, fill = true)
    }

    // ---- Tables (aligned, gathered, cases, matrices) ----

    private fun table(node: MathNode.Table, s: Style): MathBox {
        if (node.rows.isEmpty()) return MathBox.EMPTY
        val cellStyle = if (node.left == "{") s.text() else s
        val aligned = node.align == "rl"
        val boxes = node.rows.map { row ->
            row.mapIndexed { c, cell ->
                // In aligned equations the right half starts with the relation: give it its space.
                if (aligned && c % 2 == 1 && startsWithRelation(cell)) {
                    MathNode.Row(listOf(MathNode.Glyph("", AtomClass.ORD, MathFont.ROMAN), cell))
                } else {
                    cell
                }
            }.map { layout(it, cellStyle) }
        }
        val columns = boxes.maxOf { it.size }
        val widths = FloatArray(columns) { c -> boxes.maxOf { it.getOrNull(c)?.width ?: 0f } }
        val gap = node.columnGap * s.size
        val rowGap = if (s.display) 0.32f * s.size else 0.2f * s.size
        val heights = boxes.map { r -> Pair(r.maxOfOrNull { it.ascent }?.coerceAtLeast(0.7f * s.size) ?: 0f, r.maxOfOrNull { it.descent }?.coerceAtLeast(0.25f * s.size) ?: 0f) }
        val total = heights.sumOf { (a, d) -> (a + d).toDouble() }.toFloat() + rowGap * (boxes.size - 1)
        val axis = axis(s)
        var y = -axis - total / 2
        val ops = mutableListOf<DrawOp>()
        val bodyWidth = widths.sum() + gap * (columns - 1).coerceAtLeast(0)
        val left = delimiter(node.left, total / 2 + 0.1f * s.size, s)
        val right = delimiter(node.right, total / 2 + 0.1f * s.size, s)
        val x0 = left.width + if (node.left != ".") 0.15f * s.size else 0f
        for ((r, row) in boxes.withIndex()) {
            val (a, d) = heights[r]
            val baseline = y + a
            var x = x0
            for (c in 0 until columns) {
                val box = row.getOrNull(c)
                if (box != null) {
                    val align = node.align[c % node.align.length]
                    val dx = when (align) {
                        'l' -> 0f
                        'r' -> widths[c] - box.width
                        else -> (widths[c] - box.width) / 2
                    }
                    ops += box.shifted(x + dx, baseline)
                }
                x += widths[c] + gap
            }
            y += a + d + rowGap
        }
        ops += left.ops
        val rightX = x0 + bodyWidth + if (node.right != ".") 0.15f * s.size else 0f
        ops += right.shifted(rightX, 0f)
        val width = rightX + right.width
        val ascent = max(axis + total / 2, left.ascent)
        val descent = max(total / 2 - axis, left.descent)
        return MathBox(width, ascent, descent, ops)
    }

    private fun startsWithRelation(node: MathNode): Boolean = when (node) {
        is MathNode.Row -> node.items.firstOrNull()?.let { atomOf(it) == AtomClass.REL || (it is MathNode.Row && startsWithRelation(it)) } ?: false
        is MathNode.Glyph -> node.atom == AtomClass.REL
        else -> false
    }

    private companion object {
        val BIN_BREAKERS_BEFORE = setOf(AtomClass.BIN, AtomClass.OP, AtomClass.REL, AtomClass.OPEN, AtomClass.PUNCT)
        val BIN_BREAKERS_AFTER = setOf(AtomClass.REL, AtomClass.CLOSE, AtomClass.PUNCT)
    }
}
