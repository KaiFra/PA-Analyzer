package de.flkaiser.audioanalyzer.wiki

/** Atom classes as in TeX: they decide the space between neighbouring parts of a formula. */
enum class AtomClass { ORD, OP, BIN, REL, OPEN, CLOSE, PUNCT, INNER }

/** ITALIC for variables, ROMAN for numbers and names, TEXT for words (keeps spaces). */
enum class MathFont { ITALIC, ROMAN, BOLD, TEXT }

enum class AccentKind { HAT, BAR, TILDE, VEC, DOT, DDOT }

/** A parsed formula. */
sealed interface MathNode {
    /** A sequence; a braced group is a row too. */
    data class Row(val items: List<MathNode>) : MathNode

    data class Glyph(val text: String, val atom: AtomClass, val font: MathFont) : MathNode

    data class Scripts(val base: MathNode, val sub: MathNode?, val sup: MathNode?) : MathNode

    data class Fraction(val numerator: MathNode, val denominator: MathNode) : MathNode

    data class Radical(val body: MathNode, val index: MathNode?) : MathNode

    /**
     * A large operator (sum, integral) or an operator name (log, max). With [limits] its
     * scripts go above and below in display formulas; [large] symbols are drawn bigger there.
     */
    data class BigOp(val symbol: String, val large: Boolean, val limits: Boolean, val sub: MathNode? = null, val sup: MathNode? = null) : MathNode

    /** `\left( … \right)`: delimiters that grow with [body]; "." is an invisible delimiter. */
    data class Delimited(val left: String, val body: MathNode, val right: String) : MathNode

    /** `\big(` and friends: a delimiter of fixed size ([scale] times the font size). */
    data class Sized(val delimiter: String, val scale: Float, val atom: AtomClass) : MathNode

    data class Accent(val body: MathNode, val kind: AccentKind) : MathNode

    data class Space(val em: Float) : MathNode

    /**
     * Rows of cells (environments aligned, gathered, cases, matrix). [align] holds 'l', 'c' or
     * 'r' per column (repeated when a row has more cells); [columnGap] is in em.
     */
    data class Table(
        val rows: List<List<MathNode>>,
        val align: String,
        val columnGap: Float,
        val left: String = ".",
        val right: String = ".",
    ) : MathNode
}

/**
 * Parses the subset of LaTeX math used by the wiki articles (the same source GitHub renders):
 * fractions, roots, scripts, large operators, `\left…\right`, accents, `\text`, Greek letters,
 * common symbols and the environments aligned, gathered, cases and (p/b)matrix.
 *
 * Unknown commands don't fail: they are shown as their name and listed in [unknownCommands],
 * which the content tests check.
 */
class MathParser private constructor(private val src: String) {
    private var pos = 0
    private val unknown = mutableListOf<String>()

    companion object {
        /** Parses [tex]; lines separated by `\\` outside an environment are stacked and centred. */
        fun parse(tex: String): MathNode = parseWithDiagnostics(tex).first

        /** The formula and the commands that were not understood. */
        fun parseWithDiagnostics(tex: String): Pair<MathNode, List<String>> {
            val parser = MathParser(tex)
            val node = parser.parseTop()
            if (parser.pos < parser.src.length) parser.unknown += "unexpected '${parser.src[parser.pos]}'"
            return node to parser.unknown
        }

        private val GREEK_LOWER = mapOf(
            "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ", "varepsilon" to "ε",
            "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
            "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ",
            "varrho" to "ϱ", "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ",
            "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        )
        private val GREEK_UPPER = mapOf(
            "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π",
            "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        )
        private val SYMBOLS: Map<String, Pair<String, AtomClass>> = buildMap {
            fun put(cls: AtomClass, vararg pairs: Pair<String, String>) = pairs.forEach { (name, s) -> put(name, s to cls) }
            put(
                AtomClass.ORD,
                "infty" to "∞", "partial" to "∂", "nabla" to "∇", "ell" to "ℓ", "hbar" to "ℏ", "prime" to "′",
                "degree" to "°", "angle" to "∠", "emptyset" to "∅", "forall" to "∀", "exists" to "∃", "neg" to "¬",
                "ldots" to "…", "cdots" to "⋯", "dots" to "…", "vdots" to "⋮", "ddots" to "⋱", "triangle" to "△",
                "Re" to "ℜ", "Im" to "ℑ", "vert" to "|", "Vert" to "‖", "|" to "‖", "%" to "%", "#" to "#",
                "&" to "&", "_" to "_", "$" to "$", "checkmark" to "✓", "approxident" to "≋",
            )
            put(
                AtomClass.BIN,
                "pm" to "±", "mp" to "∓", "cdot" to "·", "times" to "×", "div" to "÷", "ast" to "∗", "star" to "⋆",
                "circ" to "∘", "bullet" to "•", "oplus" to "⊕", "otimes" to "⊗", "cup" to "∪", "cap" to "∩",
                "setminus" to "∖", "wedge" to "∧", "vee" to "∨", "ominus" to "⊖",
            )
            put(
                AtomClass.REL,
                "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠", "approx" to "≈",
                "sim" to "∼", "simeq" to "≃", "cong" to "≅", "equiv" to "≡", "propto" to "∝", "ll" to "≪", "gg" to "≫",
                "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "gets" to "←", "Rightarrow" to "⇒",
                "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "leftrightarrow" to "↔", "mapsto" to "↦",
                "iff" to "⟺", "implies" to "⟹", "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂",
                "subseteq" to "⊆", "supset" to "⊃", "perp" to "⊥", "parallel" to "∥", "coloneqq" to "≔",
                "doteq" to "≐", "longrightarrow" to "⟶", "uparrow" to "↑", "downarrow" to "↓", "mid" to "∣",
                "lessapprox" to "⪅", "gtrapprox" to "⪆", "lesssim" to "≲", "gtrsim" to "≳",
            )
            put(AtomClass.OPEN, "lfloor" to "⌊", "lceil" to "⌈", "langle" to "⟨", "lvert" to "|", "lVert" to "‖", "{" to "{")
            put(AtomClass.CLOSE, "rfloor" to "⌋", "rceil" to "⌉", "rangle" to "⟩", "rvert" to "|", "rVert" to "‖", "}" to "}")
            put(AtomClass.PUNCT, "colon" to ":")
        }
        private val FUNCTIONS = setOf(
            "log", "ln", "lg", "exp", "sin", "cos", "tan", "cot", "sec", "csc", "sinh", "cosh", "tanh", "coth",
            "arcsin", "arccos", "arctan", "arg", "det", "dim", "ker", "gcd", "deg", "hom",
        )
        private val LIMIT_FUNCTIONS = setOf("lim", "max", "min", "sup", "inf", "limsup", "liminf", "Pr", "argmax", "argmin")
        private val LARGE = mapOf(
            "sum" to ("∑" to true), "prod" to ("∏" to true), "coprod" to ("∐" to true), "bigcup" to ("⋃" to true),
            "bigcap" to ("⋂" to true), "int" to ("∫" to false), "iint" to ("∬" to false), "oint" to ("∮" to false),
        )
        private val SPACES = mapOf(
            "," to 3f / 18, ":" to 4f / 18, ">" to 4f / 18, ";" to 5f / 18, "!" to -3f / 18, " " to 0.33f,
            "quad" to 1f, "qquad" to 2f, "enspace" to 0.5f, "thinspace" to 3f / 18,
        )
        private val ACCENTS = mapOf(
            "hat" to AccentKind.HAT, "widehat" to AccentKind.HAT, "bar" to AccentKind.BAR, "overline" to AccentKind.BAR,
            "tilde" to AccentKind.TILDE, "widetilde" to AccentKind.TILDE, "vec" to AccentKind.VEC,
            "overrightarrow" to AccentKind.VEC, "dot" to AccentKind.DOT, "ddot" to AccentKind.DDOT,
        )
        private val BIG = mapOf(
            "big" to 1.2f, "Big" to 1.8f, "bigg" to 2.4f, "Bigg" to 3.0f,
        )
        private val SCRIPT_CAPITALS = mapOf(
            "B" to "ℬ", "E" to "ℰ", "F" to "ℱ", "H" to "ℋ", "I" to "ℐ", "L" to "ℒ", "M" to "ℳ", "R" to "ℛ",
        )
        private val IGNORED = setOf("displaystyle", "textstyle", "scriptstyle", "nonumber", "notag", "limits", "nolimits", "middle")

        /** Characters that delimiters may be made of, after `\left`, `\right` or `\big`. */
        fun delimiterText(name: String): String = when (name) {
            "lbrace", "{" -> "{"
            "rbrace", "}" -> "}"
            "lvert", "rvert", "vert" -> "|"
            "lVert", "rVert", "Vert", "|" -> "‖"
            "langle" -> "⟨"
            "rangle" -> "⟩"
            "lfloor" -> "⌊"
            "rfloor" -> "⌋"
            "lceil" -> "⌈"
            "rceil" -> "⌉"
            else -> name
        }
    }

    // ---- Top level and rows ----

    private fun parseTop(): MathNode {
        val lines = mutableListOf(parseRow())
        while (pos < src.length && src.startsWith("\\\\", pos)) {
            pos += 2
            lines += parseRow()
        }
        return if (lines.size == 1) lines[0] else MathNode.Table(lines.map { listOf(it) }, "c", 0f)
    }

    /** Atoms up to the end, a closing brace, `&`, `\\`, `\right` or `\end`. */
    private fun parseRow(): MathNode.Row {
        val items = mutableListOf<MathNode>()
        while (true) {
            skipSpace()
            if (pos >= src.length || atTerminator()) break
            val atom = parseAtom() ?: continue
            items += parseScripts(atom, items)
        }
        return MathNode.Row(items)
    }

    private fun atTerminator(): Boolean {
        val c = src[pos]
        if (c == '}' || c == '&') return true
        if (c == ']' && bracketDepth > 0) return true
        if (c != '\\') return false
        if (src.startsWith("\\\\", pos)) return true
        val name = peekCommand()
        return name == "right" || name == "end"
    }

    /** Inside `\sqrt[…]` a closing bracket ends the row. */
    private var bracketDepth = 0

    private fun skipSpace() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun peekCommand(): String {
        var p = pos + 1
        if (p >= src.length) return ""
        if (!src[p].isLetter()) return src[p].toString()
        val start = p
        while (p < src.length && src[p].isLetter()) p++
        return src.substring(start, p)
    }

    private fun readCommand(): String {
        val name = peekCommand()
        pos += 1 + name.length
        // A starred variant such as \operatorname*.
        if (name.isNotEmpty() && name[0].isLetter() && pos < src.length && src[pos] == '*') {
            pos++
            return "$name*"
        }
        return name
    }

    // ---- Atoms ----

    private fun parseAtom(): MathNode? {
        val c = src[pos]
        return when {
            c == '{' -> parseGroup()
            c == '\\' -> parseCommand()
            c == '^' || c == '_' -> MathNode.Row(emptyList()) // a script without base: attach to an empty one
            c.isLetter() -> {
                pos++
                MathNode.Glyph(c.toString(), AtomClass.ORD, MathFont.ITALIC)
            }
            c.isDigit() || (c == '.' && pos + 1 < src.length && src[pos + 1].isDigit()) -> parseNumber()
            else -> {
                pos++
                charAtom(c)
            }
        }
    }

    private fun parseNumber(): MathNode {
        val start = pos
        while (pos < src.length && (src[pos].isDigit() || (src[pos] == '.' && pos + 1 < src.length && src[pos + 1].isDigit()))) pos++
        return MathNode.Glyph(src.substring(start, pos), AtomClass.ORD, MathFont.ROMAN)
    }

    private fun charAtom(c: Char): MathNode = when (c) {
        '+' -> MathNode.Glyph("+", AtomClass.BIN, MathFont.ROMAN)
        '-' -> MathNode.Glyph("−", AtomClass.BIN, MathFont.ROMAN)
        '*' -> MathNode.Glyph("∗", AtomClass.BIN, MathFont.ROMAN)
        '=', '<', '>' -> MathNode.Glyph(c.toString(), AtomClass.REL, MathFont.ROMAN)
        ':' -> MathNode.Glyph(":", AtomClass.REL, MathFont.ROMAN)
        ',', ';' -> MathNode.Glyph(c.toString(), AtomClass.PUNCT, MathFont.ROMAN)
        '(', '[' -> MathNode.Glyph(c.toString(), AtomClass.OPEN, MathFont.ROMAN)
        ')', ']', '!', '?' -> MathNode.Glyph(c.toString(), AtomClass.CLOSE, MathFont.ROMAN)
        '~' -> MathNode.Space(0.33f)
        '\'' -> MathNode.Glyph("′", AtomClass.ORD, MathFont.ROMAN)
        else -> MathNode.Glyph(c.toString(), AtomClass.ORD, MathFont.ROMAN)
    }

    private fun parseGroup(): MathNode.Row {
        pos++ // {
        val row = parseRow()
        if (pos < src.length && src[pos] == '}') pos++ else unknown += "missing }"
        return row
    }

    /** One argument of a command: a braced group, a command or a single character. */
    private fun parseArgument(): MathNode {
        skipSpace()
        if (pos >= src.length) {
            unknown += "missing argument"
            return MathNode.Row(emptyList())
        }
        return when (src[pos]) {
            '{' -> parseGroup()
            '\\' -> parseCommand() ?: MathNode.Row(emptyList())
            else -> {
                val c = src[pos++]
                when {
                    c.isLetter() -> MathNode.Glyph(c.toString(), AtomClass.ORD, MathFont.ITALIC)
                    c.isDigit() -> MathNode.Glyph(c.toString(), AtomClass.ORD, MathFont.ROMAN)
                    else -> charAtom(c)
                }
            }
        }
    }

    /** The raw text of a braced argument (for `\text`), with nested braces kept balanced. */
    private fun rawArgument(): String {
        skipSpace()
        if (pos >= src.length || src[pos] != '{') {
            unknown += "missing { after text command"
            return ""
        }
        pos++
        val start = pos
        var depth = 1
        while (pos < src.length) {
            when (src[pos]) {
                '{' -> depth++
                '}' -> if (--depth == 0) break
            }
            pos++
        }
        val text = src.substring(start, pos)
        if (pos < src.length) pos++
        return text
    }

    private fun parseScripts(base: MathNode, previous: MutableList<MathNode>): MathNode {
        var sub: MathNode? = null
        var sup: MathNode? = null
        var primes = 0
        var limits: Boolean? = null
        while (true) {
            skipSpace()
            if (pos >= src.length) break
            when {
                src[pos] == '_' -> {
                    pos++
                    sub = parseArgument()
                }
                src[pos] == '^' -> {
                    pos++
                    sup = parseArgument()
                }
                src[pos] == '\'' -> {
                    pos++
                    primes++
                }
                src.startsWith("\\limits", pos) && !src.startsWith("\\limitsx", pos) -> {
                    pos += 7
                    limits = true
                }
                src.startsWith("\\nolimits", pos) -> {
                    pos += 9
                    limits = false
                }
                else -> break
            }
        }
        if (primes > 0) {
            val p = MathNode.Glyph("′".repeat(primes), AtomClass.ORD, MathFont.ROMAN)
            sup = if (sup == null) p else MathNode.Row(listOf(p, sup))
        }
        if (base is MathNode.BigOp) {
            return base.copy(sub = sub ?: base.sub, sup = sup ?: base.sup, limits = limits ?: base.limits)
        }
        if (sub == null && sup == null) return base
        return MathNode.Scripts(base, sub, sup)
    }

    // ---- Commands ----

    private fun parseCommand(): MathNode? {
        if (src.startsWith("\\\\", pos)) return null
        val name = readCommand()
        GREEK_LOWER[name]?.let { return MathNode.Glyph(it, AtomClass.ORD, MathFont.ITALIC) }
        GREEK_UPPER[name]?.let { return MathNode.Glyph(it, AtomClass.ORD, MathFont.ROMAN) }
        SYMBOLS[name]?.let { (text, cls) -> return MathNode.Glyph(text, cls, MathFont.ROMAN) }
        SPACES[name]?.let { return MathNode.Space(it) }
        ACCENTS[name]?.let { return MathNode.Accent(parseArgument(), it) }
        BIG[name.removeSuffix("l").removeSuffix("r").removeSuffix("m")]?.let { scale ->
            val atom = when {
                name.endsWith("l") -> AtomClass.OPEN
                name.endsWith("r") -> AtomClass.CLOSE
                else -> AtomClass.ORD
            }
            return MathNode.Sized(readDelimiter(), scale, atom)
        }
        LARGE[name]?.let { (symbol, limits) -> return MathNode.BigOp(symbol, large = true, limits = limits) }
        if (name in FUNCTIONS) return MathNode.BigOp(name, large = false, limits = false)
        if (name in LIMIT_FUNCTIONS) {
            val text = when (name) {
                "argmax" -> "arg max"
                "argmin" -> "arg min"
                "limsup" -> "lim sup"
                "liminf" -> "lim inf"
                else -> name
            }
            return MathNode.BigOp(text, large = false, limits = true)
        }
        if (name in IGNORED) return MathNode.Row(emptyList())
        return when (name) {
            "frac", "dfrac", "tfrac", "cfrac" -> MathNode.Fraction(parseArgument(), parseArgument())
            "sqrt" -> {
                skipSpace()
                var index: MathNode? = null
                if (pos < src.length && src[pos] == '[') {
                    pos++
                    bracketDepth++
                    index = parseRow()
                    bracketDepth--
                    if (pos < src.length && src[pos] == ']') pos++
                }
                MathNode.Radical(parseArgument(), index)
            }
            "left" -> {
                val left = readDelimiter()
                val body = parseRow()
                var right = "."
                if (pos < src.length && peekCommand() == "right") {
                    readCommand()
                    right = readDelimiter()
                } else {
                    unknown += "\\left without \\right"
                }
                MathNode.Delimited(left, body, right)
            }
            "text", "textrm", "mbox", "textnormal", "textup" -> MathNode.Glyph(rawArgument().replace("~", " "), AtomClass.ORD, MathFont.TEXT)
            "textit", "emph" -> MathNode.Glyph(rawArgument(), AtomClass.ORD, MathFont.ITALIC)
            "textbf" -> MathNode.Glyph(rawArgument(), AtomClass.ORD, MathFont.BOLD)
            "mathrm", "mathsf", "mathtt", "rm" -> restyle(parseArgument(), MathFont.ROMAN)
            "mathbf", "boldsymbol", "bm" -> restyle(parseArgument(), MathFont.BOLD)
            "mathit" -> restyle(parseArgument(), MathFont.ITALIC)
            "mathcal", "mathscr" -> script(parseArgument())
            "operatorname", "operatorname*" -> MathNode.BigOp(plainText(parseArgument()), large = false, limits = name.endsWith("*"))
            "begin" -> parseEnvironment()
            else -> {
                unknown += "\\$name"
                MathNode.Glyph("\\$name", AtomClass.ORD, MathFont.ROMAN)
            }
        }
    }

    private fun readDelimiter(): String {
        skipSpace()
        if (pos >= src.length) return "."
        if (src[pos] == '\\') {
            val name = readCommand()
            return delimiterText(name)
        }
        return src[pos++].toString()
    }

    private fun restyle(node: MathNode, font: MathFont): MathNode = when (node) {
        is MathNode.Glyph -> if (node.font == MathFont.TEXT) node else node.copy(font = font)
        is MathNode.Row -> MathNode.Row(node.items.map { restyle(it, font) })
        is MathNode.Scripts -> node.copy(base = restyle(node.base, font))
        else -> node
    }

    /** Script capitals where Unicode has them in the basic plane (fonts lack the rest), roman otherwise. */
    private fun script(node: MathNode): MathNode = when (node) {
        is MathNode.Glyph -> SCRIPT_CAPITALS[node.text]?.let { MathNode.Glyph(it, node.atom, MathFont.ROMAN) } ?: node.copy(font = MathFont.ROMAN)
        is MathNode.Row -> MathNode.Row(node.items.map { script(it) })
        else -> node
    }

    private fun plainText(node: MathNode): String = when (node) {
        is MathNode.Glyph -> node.text
        is MathNode.Row -> node.items.joinToString("") { plainText(it) }
        is MathNode.Space -> if (node.em > 0) " " else ""
        else -> ""
    }

    private fun parseEnvironment(): MathNode {
        val env = rawArgument()
        val rows = mutableListOf<List<MathNode>>()
        var cells = mutableListOf<MathNode>()
        while (true) {
            cells += parseRow()
            if (pos >= src.length) {
                unknown += "missing \\end{$env}"
                break
            }
            when {
                src[pos] == '&' -> pos++
                src.startsWith("\\\\", pos) -> {
                    pos += 2
                    rows += cells
                    cells = mutableListOf()
                }
                peekCommand() == "end" -> {
                    readCommand()
                    val end = rawArgument()
                    if (end != env) unknown += "\\end{$end} for \\begin{$env}"
                    break
                }
                else -> {
                    // A stray closing brace or \right inside the environment.
                    unknown += "unexpected '${src[pos]}' in $env"
                    pos++
                }
            }
        }
        if (cells.any { it !is MathNode.Row || it.items.isNotEmpty() } || rows.isEmpty()) rows += cells
        return when (env.removeSuffix("*")) {
            "aligned", "align", "split", "alignat", "alignedat", "eqnarray" -> MathNode.Table(rows, "rl", 0f)
            "gathered", "gather" -> MathNode.Table(rows, "c", 0f)
            "cases" -> MathNode.Table(rows, "l", 1f, left = "{")
            "matrix" -> MathNode.Table(rows, "c", 1f)
            "pmatrix" -> MathNode.Table(rows, "c", 1f, left = "(", right = ")")
            "bmatrix" -> MathNode.Table(rows, "c", 1f, left = "[", right = "]")
            "vmatrix" -> MathNode.Table(rows, "c", 1f, left = "|", right = "|")
            else -> {
                unknown += "environment $env"
                MathNode.Table(rows, "c", 1f)
            }
        }
    }
}
