package com.afkhw.study.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathTextTest {

    private fun tex(src: String): List<Pair<String, Boolean>> =
        MathText.protect(src).formulas.map { it.tex to it.display }

    // ---------- MathText.protect ----------

    @Test
    fun `inline dollar formula is replaced by placeholder`() {
        val p = MathText.protect("Реши \$x^2 + 2x + 1 = 0\$ пожалуйста")
        assertEquals(listOf("x^2 + 2x + 1 = 0" to false), tex("Реши \$x^2 + 2x + 1 = 0\$ пожалуйста"))
        assertEquals("Реши ${MathText.placeholder(0)} пожалуйста", p.text)
        assertTrue(MathText.hasMarker(p.text))
        assertFalse(p.text.contains("$"))
    }

    @Test
    fun `markdown parser does not mangle formulas`() {
        val p = MathText.protect("Площадь: \$a*b*c\$ и \$x_1 + y__2\$")
        assertEquals(2, p.formulas.size)
        val blocks = MarkdownParser.parse(p.text)
        assertEquals(1, blocks.size)
        val para = blocks[0] as MdBlock.Paragraph
        val joined = para.inlines.joinToString("") { (it as MdInline.Text).text }
        assertEquals("Площадь: ${MathText.placeholder(0)} и ${MathText.placeholder(1)}", joined)
        assertTrue(para.inlines.all { it is MdInline.Text })
    }

    @Test
    fun `display dollar formula supports newlines`() {
        val src = "Формула:\n\$\$\na^2 + b^2 = c^2\n\$\$\nГотово"
        val p = MathText.protect(src)
        assertEquals(listOf("a^2 + b^2 = c^2" to true), p.formulas.map { it.tex to it.display })
        assertTrue(p.text.startsWith("Формула:\n"))
        assertTrue(p.text.endsWith("\nГотово"))
    }

    @Test
    fun `latex parenthesis and bracket delimiters`() {
        assertEquals(listOf("x+1" to false), tex("Сумма \\(x+1\\) равна"))
        assertEquals(listOf("\\frac{a}{b}" to true), tex("\\[\\frac{a}{b}\\]"))
        val p = MathText.protect("Дано \\(x\\) и \\[y\\]")
        assertEquals("Дано ${MathText.placeholder(0)} и ${MathText.placeholder(1)}", p.text)
    }

    @Test
    fun `currency amounts are not math`() {
        assertTrue(MathText.protect("Билет стоит \$5, а другой \$10 и всё").formulas.isEmpty())
        assertTrue(MathText.protect("5\$ и 10\$").formulas.isEmpty())
        assertTrue(MathText.protect("Цена: 100\$.").formulas.isEmpty())
    }

    @Test
    fun `escaped dollar is not math`() {
        val p = MathText.protect("Цена \\\$5 и \\\$10")
        assertTrue(p.formulas.isEmpty())
        assertEquals("Цена \\\$5 и \\\$10", p.text)
    }

    @Test
    fun `unclosed formula stays text`() {
        assertTrue(MathText.protect("Если \$x + 1 больше нуля").formulas.isEmpty())
        assertTrue(MathText.protect("Если \\(x + 1 больше").formulas.isEmpty())
        assertTrue(MathText.protect("Если \$\$x + 1 больше").formulas.isEmpty())
    }

    @Test
    fun `code spans and fenced blocks are untouched`() {
        assertTrue(MathText.protect("Команда `\$x\$` в коде").formulas.isEmpty())
        val fenced = "```tex\n\$x^2\$\n\$\$y\$\$\n```\nпосле \$z\$"
        val p = MathText.protect(fenced)
        assertEquals(listOf("z" to false), p.formulas.map { it.tex to it.display })
        assertTrue(p.text.contains("```tex\n\$x^2\$\n\$\$y\$\$\n```"))
        val tilde = "~~~\n\$a\$\n~~~\n\$b\$"
        assertEquals(listOf("b" to false), tex(tilde))
    }

    @Test
    fun `escaped dollar inside inline formula`() {
        assertEquals(listOf("a \\\$ b" to false), tex("Цена \$a \\\$ b\$ внутри"))
    }

    @Test
    fun `formula inside bold and link label`() {
        val p = MathText.protect("**\$x\$** и [\$y\$](https://example.com)")
        assertEquals(2, p.formulas.size)
        val blocks = MarkdownParser.parse(p.text)
        val para = blocks.single() as MdBlock.Paragraph
        val bold = para.inlines.filterIsInstance<MdInline.Bold>().single()
        assertEquals(MathText.placeholder(0), (bold.children.single() as MdInline.Text).text)
        val link = para.inlines.filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com", link.url)
        assertEquals(MathText.placeholder(1), (link.children.single() as MdInline.Text).text)
    }

    @Test
    fun `text without formulas is unchanged`() {
        val src = "Обычный текст с **жирным** и \$5 ценой\n```\ncode\n```"
        val p = MathText.protect(src)
        assertFalse(p.hasFormulas)
        assertEquals(src, p.text)
    }

    @Test
    fun `placeholder regex finds indices`() {
        val p = MathText.protect("\$a\$ + \$b\$")
        val idx = MathText.placeholderRegex.findAll(p.text).map { it.groupValues[1].toInt() }.toList()
        assertEquals(listOf(0, 1), idx)
    }

    // ---------- MathHtml ----------

    private fun paragraph(src: String): Pair<MdBlock, List<MathText.Formula>> {
        val p = MathText.protect(src)
        return MarkdownParser.parse(p.text).first { it is MdBlock.Paragraph } to p.formulas
    }

    @Test
    fun `blockFragment renders math span and escapes html`() {
        val (block, formulas) = paragraph("Площадь \$S = \\pi r^2\$ <b>жирно</b>")
        val html = MathHtml.blockFragment(block, formulas)!!
        assertTrue(html.startsWith("<p>"))
        assertTrue(html.contains("data-display=\"0\""))
        assertTrue(html.contains("data-tex=\"S = \\pi r^2\""))
        assertTrue(html.contains("&lt;b&gt;жирно&lt;/b&gt;"))
        assertFalse(html.contains("<b>"))
        assertFalse(html.contains("\uE000"))
    }

    @Test
    fun `blockFragment escapes tex attribute and keeps display flag`() {
        val (block, formulas) = paragraph("\$\$a < b & \"c\"\$\$")
        val html = MathHtml.blockFragment(block, formulas)!!
        assertTrue(html.contains("data-display=\"1\""))
        assertTrue(html.contains("data-tex=\"a &lt; b &amp; &quot;c&quot;\""))
    }

    @Test
    fun `blockFragment converts bold italic link and heading`() {
        val p = MathText.protect("## Итог: **\$x\$** и [ссылка](https://example.com)")
        val heading = MarkdownParser.parse(p.text).first { it is MdBlock.Heading } as MdBlock.Heading
        val html = MathHtml.blockFragment(heading, p.formulas)!!
        assertTrue(html.startsWith("<h2>"))
        assertTrue(html.endsWith("</h2>"))
        assertTrue(html.contains("<strong><span class=\"math\" data-display=\"0\" data-tex=\"x\"></span></strong>"))
        assertTrue(html.contains("<a href=\"https://example.com\">ссылка</a>"))
    }

    @Test
    fun `blockFragment for list item quote and code`() {
        val p = MathText.protect("- пункт \$a_1\$\n\n> цитата \$b\$")
        val blocks = MarkdownParser.parse(p.text)
        val li = blocks.first { it is MdBlock.ListItem } as MdBlock.ListItem
        val liHtml = MathHtml.blockFragment(li, p.formulas)!!
        assertTrue(liHtml.contains("class=\"li\""))
        assertTrue(liHtml.contains("data-tex=\"a_1\""))
        val quote = blocks.first { it is MdBlock.Quote } as MdBlock.Quote
        val qHtml = MathHtml.blockFragment(quote, p.formulas)!!
        assertTrue(qHtml.startsWith("<blockquote>"))

        val code = block("```\n\$x\$\n```")
        assertNull(MathHtml.blockFragment(code, emptyList()))
        assertEquals(MdBlock.Divider, MarkdownParser.parse("---").single())
        assertNull(MathHtml.blockFragment(MdBlock.Divider, p.formulas))
    }

    private fun block(src: String): MdBlock = MarkdownParser.parse(src).first()

    @Test
    fun `blockFragment returns null when there is no math`() {
        val (block, formulas) = paragraph("Просто текст без формул")
        assertNull(MathHtml.blockFragment(block, formulas))
    }

    @Test
    fun `page contains katex assets and script`() {
        val html = MathHtml.page("<p><span class=\"math\" data-display=\"0\" data-tex=\"x^2\"></span></p>", "#E7EBF3", "#9DB1FF")
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("href=\"katex.min.css\""))
        assertTrue(html.contains("src=\"katex.min.js\""))
        assertTrue(html.contains("katex.render("))
        assertTrue(html.contains("window.Afkhw.height"))
        assertTrue(html.contains("window.Afkhw.link"))
        assertTrue(html.contains("color:#E7EBF3"))
        assertTrue(html.contains("data-tex=\"x^2\""))
        assertEquals("file:///android_asset/katex/", MathHtml.KATEX_BASE_URL)
    }

    @Test
    fun `blockFragment renders table with formula`() {
        val p = MathText.protect("| Величина | Формула |\n|:---|---:|\n| Сила | \$F = ma\$ |\n| Путь | s |")
        val table = MarkdownParser.parse(p.text).first { it is MdBlock.Table } as MdBlock.Table
        val html = MathHtml.blockFragment(table, p.formulas)!!
        assertTrue(html.startsWith("<div class=\"tbl\"><table><thead><tr>"))
        assertTrue(html.contains("<th style=\"text-align:left\">Величина</th>"))
        assertTrue(html.contains("<th style=\"text-align:right\">Формула</th>"))
        assertTrue(html.contains("<td style=\"text-align:left\">Сила</td>"))
        assertTrue(html.contains("<td style=\"text-align:right\"><span class=\"math\" data-display=\"0\" data-tex=\"F = ma\"></span></td>"))
        assertTrue(html.contains("<td style=\"text-align:right\">s</td>"))
        assertTrue(html.endsWith("</tbody></table></div>"))
        assertFalse(html.contains("\uE000"))
    }

    @Test
    fun `blockFragment returns null for table without math`() {
        val table = MarkdownParser.parse("| a | b |\n|---|---|\n| 1 | 2 |").single() as MdBlock.Table
        assertNull(MathHtml.blockFragment(table, emptyList()))
    }

    @Test
    fun `blockFragment list item with checkbox`() {
        val p = MathText.protect("- [x] сделано \$a\$\n- [ ] не сделано \$b\$")
        val items = MarkdownParser.parse(p.text).filterIsInstance<MdBlock.ListItem>()
        assertEquals(2, items.size)
        val done = MathHtml.blockFragment(items[0], p.formulas)!!
        assertTrue(done.contains("<span class=\"mk\">☑</span>"))
        assertTrue(done.contains("data-tex=\"a\""))
        val todo = MathHtml.blockFragment(items[1], p.formulas)!!
        assertTrue(todo.contains("<span class=\"mk\">☐</span>"))
        assertEquals("☑", MathHtml.listMarker(items[0]))
        assertEquals("•", MathHtml.listMarker(MdBlock.ListItem("•", emptyList())))
    }

    @Test
    fun `page css makes strong bold and styles tables`() {
        val html = MathHtml.page("<p>x</p>", "#FFFFFF", "#7F8FFF")
        assertTrue(html.contains("strong,b{font-weight:800}"))
        assertTrue(html.contains("table{border-collapse:collapse"))
        assertTrue(html.contains("th{font-weight:800;"))
    }

    @Test
    fun `page escapes closing script inside data attribute`() {
        val span = MathHtml.mathSpan(MathText.Formula("</script><script>alert(1)</script>", false))
        val html = MathHtml.page("<p>$span</p>", "#FFFFFF", "#0000FF")
        assertFalse(html.contains("<script>alert(1)"))
        assertTrue(html.contains("&lt;/script&gt;"))
        assertNotNull(html)
    }
}
