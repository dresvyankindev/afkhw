package com.afkhw.study.markdown

/** Блок разметки Markdown. */
sealed interface MdBlock {
    data class Paragraph(val inlines: List<MdInline>) : MdBlock
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    /** Пункт списка; checked != null — пункт-задача «- [ ]» / «- [x]». */
    data class ListItem(val marker: String, val inlines: List<MdInline>, val depth: Int = 0, val checked: Boolean? = null) : MdBlock
    data class CodeBlock(val code: String, val lang: String? = null) : MdBlock
    data class Quote(val inlines: List<MdInline>) : MdBlock
    /** Таблица GFM: строка заголовка, строки данных и выравнивание по колонкам. */
    data class Table(
        val header: List<List<MdInline>>,
        val rows: List<List<List<MdInline>>>,
        val aligns: List<MdAlign> = emptyList(),
    ) : MdBlock {
        /** Число колонок (не меньше, чем реально встречается в строках). */
        val columns: Int get() = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)

        fun alignAt(column: Int): MdAlign = aligns.getOrNull(column) ?: MdAlign.LEFT
    }
    data object Divider : MdBlock
}

/** Выравнивание колонки таблицы. */
enum class MdAlign { LEFT, CENTER, RIGHT }

/** Фрагмент строчной разметки. */
sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Bold(val children: List<MdInline>) : MdInline
    data class Italic(val children: List<MdInline>) : MdInline
    data class Strike(val children: List<MdInline>) : MdInline
    data class Code(val text: String) : MdInline
    data class Link(val url: String, val children: List<MdInline>) : MdInline
}

/**
 * Небольшой парсер Markdown: заголовки, списки, цитаты, код, разделители,
 * жирный, курсив, зачёркнутый, `код`, ссылки [текст](url) и «голые» ссылки https://…
 * Без зависимостей от Android — тестируется на JVM.
 */
object MarkdownParser {
    private val headingRe = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    private val listRe = Regex("^(\\s*)([-*+•]|\\d{1,3}[.)])\\s+(.*)$")
    private val dividerRe = Regex("^(?:-\\s*){3,}$|^(?:\\*\\s*){3,}$|^(?:_\\s*){3,}$")
    private val urlSchemeRe = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")

    fun parse(src: String): List<MdBlock> {
        val lines = src.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ").split("\n")
        val blocks = mutableListOf<MdBlock>()
        val para = mutableListOf<String>()

        fun flushPara() {
            if (para.isNotEmpty()) {
                val joined = para.joinToString("\n").trim()
                if (joined.isNotEmpty()) blocks += MdBlock.Paragraph(parseInline(joined))
                para.clear()
            }
        }

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                flushPara()
                idx++
                continue
            }

            // ---- Блок кода ``` или ~~~ ----
            val fence = when {
                trimmed.startsWith("```") -> "```"
                trimmed.startsWith("~~~") -> "~~~"
                else -> null
            }
            if (fence != null) {
                flushPara()
                val lang = trimmed.substring(fence.length).trim().ifEmpty { null }
                val code = StringBuilder()
                idx++
                while (idx < lines.size) {
                    val t = lines[idx].trim()
                    if (t.startsWith(fence) && t.drop(fence.length).isBlank()) {
                        idx++
                        break
                    }
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[idx])
                    idx++
                }
                blocks += MdBlock.CodeBlock(code.toString(), lang)
                continue
            }

            // ---- Заголовок ----
            val h = headingRe.matchEntire(trimmed)
            if (h != null) {
                flushPara()
                blocks += MdBlock.Heading(h.groupValues[1].length.coerceAtMost(3), parseInline(h.groupValues[2].trim()))
                idx++
                continue
            }

            // ---- Разделитель ----
            if (dividerRe.matches(trimmed)) {
                flushPara()
                blocks += MdBlock.Divider
                idx++
                continue
            }

            // ---- Таблица GFM: строка заголовка + строка-разделитель |---|---| ----
            if (trimmed.contains('|') && idx + 1 < lines.size && isTableDelimiter(lines[idx + 1])) {
                val table = tryParseTable(lines, idx)
                if (table != null) {
                    flushPara()
                    blocks += table.first
                    idx = table.second
                    continue
                }
            }

            // ---- Цитата ----
            if (line.trimStart().startsWith(">")) {
                flushPara()
                val quoteLines = mutableListOf<String>()
                while (idx < lines.size && lines[idx].trimStart().startsWith(">")) {
                    val q = lines[idx].trimStart().removePrefix(">")
                    quoteLines += q.removePrefix(" ")
                    idx++
                }
                val joined = quoteLines.joinToString("\n").trim()
                if (joined.isNotEmpty()) blocks += MdBlock.Quote(parseInline(joined))
                continue
            }

            // ---- Пункт списка ----
            val li = listRe.matchEntire(line)
            if (li != null) {
                flushPara()
                val indent = li.groupValues[1].length
                val rawMarker = li.groupValues[2]
                val marker = if (rawMarker.first().isDigit()) rawMarker else "•"
                var first = li.groupValues[3].trim()
                // пункт-задача: «- [ ] сделать» / «- [x] сделано»
                var checked: Boolean? = null
                val task = taskRe.find(first)
                if (task != null) {
                    checked = task.groupValues[1] != " "
                    first = first.substring(task.range.last + 1)
                }
                val text = StringBuilder(first)
                idx++
                // строки-продолжения (с отступом, не новый пункт/блок)
                while (idx < lines.size) {
                    val next = lines[idx]
                    if (next.isBlank()) break
                    if (listRe.matches(next)) break
                    val nt = next.trim()
                    if (nt.startsWith("#") || nt.startsWith("```") || nt.startsWith(">") || nt.startsWith("~~~")) break
                    // начало таблицы после списка не должно «съедаться» как продолжение пункта
                    if (nt.contains('|') && idx + 1 < lines.size && isTableDelimiter(lines[idx + 1])) break
                    text.append(' ').append(nt)
                    idx++
                }
                blocks += MdBlock.ListItem(marker, parseInline(text.toString()), (indent / 2).coerceIn(0, 5), checked)
                continue
            }

            // ---- Обычная строка абзаца ----
            para += line
            idx++
        }
        flushPara()
        return blocks
    }

    fun parseInline(src: String): List<MdInline> = InlineParser(src, 0).parse()

    private val taskRe = Regex("^\\[([ xX])]\\s+")
    private val delimCellRe = Regex("^:?-+:?$")

    /** Строка-разделитель таблицы: только |, -, :, пробелы; содержит | и -; ячейки вида --- / :---: */
    private fun isTableDelimiter(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('|') || !t.contains('-')) return false
        if (t.any { it != '|' && it != '-' && it != ':' && !it.isWhitespace() }) return false
        val cells = splitTableRow(t)
        return cells.isNotEmpty() && cells.all { delimCellRe.matches(it) }
    }

    /** Делит строку таблицы на ячейки: учитывает \| и «|» внутри `кода`. */
    internal fun splitTableRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        val cells = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] == '|') {
                cur.append('|'); i += 2; continue
            }
            if (c == '\\' && i + 1 < s.length) {
                cur.append(c).append(s[i + 1]); i += 2; continue
            }
            if (c == '`') {
                var run = 0
                while (i + run < s.length && s[i + run] == '`') run++
                var j = i + run
                var close = -1
                while (j < s.length) {
                    if (s[j] == '`') {
                        var r = 0
                        while (j + r < s.length && s[j + r] == '`') r++
                        if (r == run) { close = j + r; break }
                        j += r
                    } else j++
                }
                if (close > 0) {
                    cur.append(s, i, close); i = close; continue
                }
                cur.append(s, i, i + run); i += run; continue
            }
            if (c == '|') {
                cells.add(cur.toString().trim()); cur.setLength(0); i++; continue
            }
            cur.append(c); i++
        }
        cells.add(cur.toString().trim())
        return cells
    }

    private fun alignOf(cell: String): MdAlign {
        val c = cell.trim()
        val left = c.startsWith(":")
        val right = c.endsWith(":")
        return when {
            left && right -> MdAlign.CENTER
            right -> MdAlign.RIGHT
            else -> MdAlign.LEFT
        }
    }

    /** Пытается разобрать таблицу с позиции start (строка заголовка, затем разделитель). Возвращает блок и индекс после таблицы. */
    private fun tryParseTable(lines: List<String>, start: Int): Pair<MdBlock.Table, Int>? {
        val headerCells = splitTableRow(lines[start])
        if (headerCells.isEmpty() || headerCells.all { it.isEmpty() }) return null
        val delimCells = splitTableRow(lines[start + 1])
        val cols = headerCells.size
        val aligns = List(cols) { c -> alignOf(delimCells.getOrNull(c).orEmpty()) }
        val rows = ArrayList<List<List<MdInline>>>()
        var idx = start + 2
        while (idx < lines.size) {
            val raw = lines[idx]
            val t = raw.trim()
            if (t.isEmpty() || !t.contains('|')) break
            if (t.startsWith("```") || t.startsWith("~~~") || t.startsWith(">")) break
            if (headingRe.matchEntire(t) != null) break
            if (listRe.matchEntire(raw) != null) break
            val cells = splitTableRow(raw)
            // лишние ячейки отбрасываем, недостающие — пустые
            rows.add(List(cols) { c -> parseInline(cells.getOrNull(c).orEmpty()) })
            idx++
        }
        val header = headerCells.map { parseInline(it) }
        return MdBlock.Table(header, rows, aligns) to idx
    }

    internal fun normalizeUrl(raw: String): String? {
        val u = raw.trim()
        if (u.isEmpty() || u.any { it.isWhitespace() }) return null
        if (u.startsWith("www.")) {
            return if (u.length > 4) "https://$u" else null
        }
        val m = urlSchemeRe.find(u) ?: return null
        val scheme = m.groupValues[1].lowercase()
        return when (scheme) {
            // afkhw-file:// — созданный агентом документ, afkhw-book:// — страница учебника (открываются приложением)
            "http", "https", "mailto", "tel", "afkhw-file", "afkhw-book" -> u
            else -> null
        }
    }
}

private val ESCAPABLE = "\\`*_{}[]()#+-.!~>|".toSet()
private const val MAX_DEPTH = 8

private class InlineParser(private val s: String, private val depth: Int) {
    private var i = 0
    private val out = ArrayList<MdInline>()
    private val buf = StringBuilder()

    private fun flush() {
        if (buf.isNotEmpty()) {
            out.add(MdInline.Text(buf.toString()))
            buf.setLength(0)
        }
    }

    private fun inner(text: String): List<MdInline> =
        if (depth < MAX_DEPTH) InlineParser(text, depth + 1).parse() else listOf(MdInline.Text(text))

    fun parse(): List<MdInline> {
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE) {
                buf.append(s[i + 1])
                i += 2
                continue
            }
            if (c == '`' && codeSpan()) continue
            if (c == '[' && markdownLink()) continue
            if (c == '<' && angleLink()) continue
            if ((c == 'h' || c == 'w') && canStartUrl() && bareUrl()) continue
            if ((c == '*' || c == '_' || c == '~') && depth < MAX_DEPTH && emphasis(c)) continue
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    // ---------- `код` ----------

    private fun codeSpan(): Boolean {
        var ticks = 0
        while (i + ticks < s.length && s[i + ticks] == '`') ticks++
        val start = i + ticks
        var j = start
        while (j < s.length) {
            if (s[j] == '`') {
                var run = 0
                while (j + run < s.length && s[j + run] == '`') run++
                if (run == ticks) {
                    flush()
                    var code = s.substring(start, j).replace('\n', ' ')
                    if (code.length >= 2 && code.first() == ' ' && code.last() == ' ' && code.any { it != ' ' }) {
                        code = code.substring(1, code.length - 1)
                    }
                    out.add(MdInline.Code(code))
                    i = j + run
                    return true
                }
                j += run
            } else {
                j++
            }
        }
        // нет закрывающего — оставляем как текст
        buf.append(s, i, start)
        i = start
        return false
    }

    // ---------- [текст](url) ----------

    private fun markdownLink(): Boolean {
        var j = i + 1
        var level = 1
        while (j < s.length) {
            val ch = s[j]
            if (ch == '\\') { j += 2; continue }
            if (ch == '[') level++
            else if (ch == ']') {
                level--
                if (level == 0) break
            }
            j++
        }
        if (j >= s.length || s[j] != ']') return false
        val labelEnd = j
        if (labelEnd + 1 >= s.length || s[labelEnd + 1] != '(') return false
        var k = labelEnd + 2
        var paren = 1
        while (k < s.length) {
            val ch = s[k]
            if (ch == '\\') { k += 2; continue }
            if (ch == '\n') return false
            if (ch == '(') paren++
            else if (ch == ')') {
                paren--
                if (paren == 0) break
            }
            k++
        }
        if (k >= s.length) return false
        val raw = s.substring(labelEnd + 2, k).trim()
        val urlPart = when {
            raw.startsWith("<") && raw.contains(">") -> raw.substringAfter("<").substringBefore(">")
            else -> raw.substringBefore(' ')
        }
        val url = MarkdownParser.normalizeUrl(urlPart) ?: return false
        val label = s.substring(i + 1, labelEnd)
        var children = inner(label)
        if (children.isEmpty()) children = listOf(MdInline.Text(urlPart))
        flush()
        out.add(MdInline.Link(url, children))
        i = k + 1
        return true
    }

    // ---------- <https://…> ----------

    private fun angleLink(): Boolean {
        val close = s.indexOf('>', i + 1)
        if (close < 0 || close - i > 400) return false
        val raw = s.substring(i + 1, close).trim()
        val url = MarkdownParser.normalizeUrl(raw) ?: return false
        flush()
        out.add(MdInline.Link(url, listOf(MdInline.Text(raw))))
        i = close + 1
        return true
    }

    // ---------- «Голые» ссылки ----------

    private fun canStartUrl(): Boolean {
        if (i > 0) {
            val p = s[i - 1]
            if (p.isLetterOrDigit() || p == '_' || p == '/' || p == '.' || p == '@') return false
        }
        return true
    }

    private fun bareUrl(): Boolean {
        val start = i
        val isWww = s.startsWith("www.", i)
        val isHttps = s.startsWith("https://", i)
        val isHttp = s.startsWith("http://", i)
        if (!isWww && !isHttps && !isHttp) return false
        var j = i
        while (j < s.length) {
            val ch = s[j]
            if (ch.isWhitespace() || ch in "<>\"'«»`") break
            j++
        }
        var end = j
        while (end > start) {
            val ch = s[end - 1]
            if (ch in ".,;:!?…»”\"'") { end--; continue }
            if (ch == ')' && s.substring(start, end).count { it == '(' } < s.substring(start, end).count { it == ')' }) { end--; continue }
            if (ch == ']' && s.substring(start, end).count { it == '[' } < s.substring(start, end).count { it == ']' }) { end--; continue }
            break
        }
        if (end <= start) return false
        val text = s.substring(start, end)
        val minLen = when {
            isHttps -> 9
            isHttp -> 8
            else -> 5
        }
        if (text.length < minLen) return false
        val url = if (isWww) "https://$text" else text
        flush()
        out.add(MdInline.Link(url, listOf(MdInline.Text(text))))
        i = end
        return true
    }

    // ---------- *курсив* **жирный** ***оба*** ~~зачёркнутый~~ _курсив_ ----------

    private fun emphasis(c: Char): Boolean {
        if (c == '~') {
            if (s.startsWith("~~", i)) {
                val close = findClose(i + 2, "~~")
                if (close > i + 2) {
                    flush()
                    out.add(MdInline.Strike(inner(s.substring(i + 2, close))))
                    i = close + 2
                    return true
                }
            }
            return false
        }

        val prevIsWord = i > 0 && s[i - 1].isLetterOrDigit()

        if (c == '_') {
            // подчёркивание внутри слова (snake_case) не трогаем
            if (prevIsWord) return false
            if (s.startsWith("__", i)) {
                val close = findClose(i + 2, "__")
                if (close > i + 2 && (close + 2 >= s.length || !s[close + 2].isLetterOrDigit())) {
                    flush()
                    out.add(MdInline.Bold(inner(s.substring(i + 2, close))))
                    i = close + 2
                    return true
                }
                return false
            }
            val close = findSingleClose(i + 1, '_')
            if (close > i + 1) {
                flush()
                out.add(MdInline.Italic(inner(s.substring(i + 1, close))))
                i = close + 1
                return true
            }
            return false
        }

        // c == '*'
        if (s.startsWith("***", i)) {
            val close = findClose(i + 3, "***")
            if (close > i + 3) {
                flush()
                out.add(MdInline.Bold(listOf(MdInline.Italic(inner(s.substring(i + 3, close))))))
                i = close + 3
                return true
            }
        }
        if (s.startsWith("**", i)) {
            val close = findClose(i + 2, "**")
            if (close > i + 2) {
                flush()
                out.add(MdInline.Bold(inner(s.substring(i + 2, close))))
                i = close + 2
                return true
            }
            // непарный «**» — пробуем как одиночную «*»
        }
        val close = findSingleClose(i + 1, '*')
        if (close > i + 1) {
            flush()
            out.add(MdInline.Italic(inner(s.substring(i + 1, close))))
            i = close + 1
            return true
        }
        return false
    }

    /** Закрывающий делимитер фиксированной длины; перед ним не должно быть пробела. */
    private fun findClose(start: Int, delim: String): Int {
        if (start >= s.length || s[start].isWhitespace()) return -1
        var k = start
        while (true) {
            k = s.indexOf(delim, k)
            if (k < 0) return -1
            if (k > start && s[k - 1] == '\\') { k += 1; continue }
            if (k > start && !s[k - 1].isWhitespace()) return k
            k += 1
        }
    }

    /** Закрывающая одиночная «*» или «_»; парные «**» внутри пропускаем. */
    private fun findSingleClose(start: Int, ch: Char): Int {
        if (start >= s.length || s[start].isWhitespace() || s[start] == ch) return -1
        var j = start
        while (j < s.length) {
            val x = s[j]
            if (x == '\\') { j += 2; continue }
            if (x == ch) {
                val nextSame = j + 1 < s.length && s[j + 1] == ch
                if (nextSame) { j += 2; continue }
                if (j > start && !s[j - 1].isWhitespace()) {
                    if (ch == '_' && j + 1 < s.length && s[j + 1].isLetterOrDigit()) { j++; continue }
                    return j
                }
            }
            j++
        }
        return -1
    }
}
