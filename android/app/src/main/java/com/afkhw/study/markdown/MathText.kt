package com.afkhw.study.markdown

/**
 * Защита формул LaTeX перед разбором Markdown: каждая формула заменяется на невидимый
 * маркер-заполнитель ([MARK_START]индекс[MARK_END]), который не ломается парсером Markdown.
 * Поддерживаются: $$…$$ и \[…\] (выносные), \(…\) и $…$ (строчные).
 * Код в `…` и блоках ``` / ~~~ не трогается; «денежные» $5 и экранированный \$ остаются текстом.
 */
object MathText {
    data class Formula(val tex: String, val display: Boolean)

    data class Protected(val text: String, val formulas: List<Formula>) {
        val hasFormulas: Boolean get() = formulas.isNotEmpty()
    }

    const val MARK_START: Char = '\uE000'
    const val MARK_END: Char = '\uE001'
    private const val MAX_INLINE = 600

    val placeholderRegex = Regex("\uE000(\\d+)\uE001")

    fun placeholder(index: Int): String = "$MARK_START$index$MARK_END"

    /** Содержит ли строка хоть один маркер формулы. */
    fun hasMarker(text: String): Boolean = text.indexOf(MARK_START) >= 0

    fun protect(src: String): Protected {
        val formulas = ArrayList<Formula>()
        val out = StringBuilder(src.length)
        val n = src.length
        var i = 0
        var atLineStart = true
        var fence: String? = null

        fun emitFormula(tex: String, display: Boolean) {
            out.append(MARK_START).append(formulas.size).append(MARK_END)
            formulas.add(Formula(tex, display))
        }

        while (i < n) {
            // ----- строки блоков кода ``` / ~~~ копируем без изменений -----
            if (atLineStart) {
                val lineEnd = src.indexOf('\n', i).let { if (it < 0) n else it }
                val trimmed = src.substring(i, lineEnd).trimStart()
                val fenceMark = when {
                    trimmed.startsWith("```") -> "```"
                    trimmed.startsWith("~~~") -> "~~~"
                    else -> null
                }
                if (fence != null) {
                    if (fenceMark != null) fence = null
                    out.append(src, i, lineEnd)
                    i = lineEnd
                    atLineStart = false
                    continue
                }
                if (fenceMark != null) {
                    fence = fenceMark
                    out.append(src, i, lineEnd)
                    i = lineEnd
                    atLineStart = false
                    continue
                }
            }

            val c = src[i]
            if (c == '\n') {
                out.append(c)
                i++
                atLineStart = true
                continue
            }
            atLineStart = false

            // ----- обратный слэш: \( \) \[ \] и экранирование -----
            if (c == '\\' && i + 1 < n) {
                val d = src[i + 1]
                if (d == '(' || d == '[') {
                    val closer = if (d == '(') "\\)" else "\\]"
                    val close = src.indexOf(closer, i + 2)
                    if (close > i + 2) {
                        val tex = src.substring(i + 2, close).trim()
                        if (tex.isNotEmpty()) {
                            emitFormula(tex, display = d == '[')
                            i = close + 2
                            continue
                        }
                    }
                    // незакрытая формула — оставляем как текст
                    out.append(c).append(d)
                    i += 2
                    continue
                }
                // \$ \* \\ и т. п. — копируем как есть, чтобы Markdown-парсер сам обработал экранирование
                out.append(c).append(d)
                i += 2
                continue
            }

            // ----- `код` не трогаем -----
            if (c == '`') {
                var run = 0
                while (i + run < n && src[i + run] == '`') run++
                val ticks = "`".repeat(run)
                var j = i + run
                var close = -1
                while (j < n) {
                    if (src[j] == '`') {
                        var r2 = 0
                        while (j + r2 < n && src[j + r2] == '`') r2++
                        if (r2 == run) { close = j; break }
                        j += r2
                    } else {
                        j++
                    }
                }
                if (close > 0) {
                    val end = close + run
                    out.append(src, i, end)
                    i = end
                    atLineStart = false
                    continue
                }
                out.append(ticks)
                i += run
                continue
            }

            // ----- $$…$$ (выносная, может быть в несколько строк) -----
            if (c == '$' && i + 1 < n && src[i + 1] == '$') {
                val close = src.indexOf("$$", i + 2)
                if (close > i + 2) {
                    val tex = src.substring(i + 2, close).trim()
                    if (tex.isNotEmpty()) {
                        emitFormula(tex, display = true)
                        i = close + 2
                        continue
                    }
                }
                out.append("$$")
                i += 2
                continue
            }

            // ----- $…$ (строчная, в пределах одной строки) -----
            if (c == '$' && inlineMathEnd(src, i) > 0) {
                val close = inlineMathEnd(src, i)
                val tex = src.substring(i + 1, close).trim()
                emitFormula(tex, display = false)
                i = close + 1
                continue
            }

            out.append(c)
            i++
        }
        return Protected(out.toString(), formulas)
    }

    /** Возвращает индекс закрывающего $ для строчной формулы, начинающейся в [start], или -1. */
    private fun inlineMathEnd(s: String, start: Int): Int {
        val n = s.length
        if (start + 1 >= n) return -1
        val next = s[start + 1]
        if (next.isWhitespace() || next == '$') return -1
        if (start > 0) {
            val prev = s[start - 1]
            if (prev.isLetterOrDigit() || prev == '\\' || prev == '$') return -1
        }
        var j = start + 1
        while (j < n && j - start <= MAX_INLINE) {
            val ch = s[j]
            if (ch == '\n') return -1
            if (ch == '\\') { j += 2; continue }
            if (ch == '$') {
                val before = s[j - 1]
                val after = if (j + 1 < n) s[j + 1] else ' '
                if (!before.isWhitespace() && !after.isDigit()) {
                    return if (j > start + 1) j else -1
                }
            }
            j++
        }
        return -1
    }
}
