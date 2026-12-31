package com.afkhw.study.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTableTest {

    private fun text(t: String) = MdInline.Text(t)

    @Test
    fun `basic table with alignments`() {
        val src = """
            | Предмет | Оценка | Комментарий |
            |:--------|:------:|------------:|
            | Алгебра | 5 | отлично |
            | Физика | 4 | **норм** |
        """.trimIndent()
        val blocks = MarkdownParser.parse(src)
        assertEquals(1, blocks.size)
        val t = blocks[0] as MdBlock.Table
        assertEquals(listOf(listOf(text("Предмет")), listOf(text("Оценка")), listOf(text("Комментарий"))), t.header)
        assertEquals(listOf(MdAlign.LEFT, MdAlign.CENTER, MdAlign.RIGHT), t.aligns)
        assertEquals(2, t.rows.size)
        assertEquals(listOf(listOf(text("Алгебра")), listOf(text("5")), listOf(text("отлично"))), t.rows[0])
        assertEquals(listOf(MdInline.Bold(listOf(text("норм")))), t.rows[1][2])
        assertEquals(3, t.columns)
        assertEquals(MdAlign.CENTER, t.alignAt(1))
    }

    @Test
    fun `table without outer pipes`() {
        val blocks = MarkdownParser.parse("Имя | Возраст\n--- | ---\nАня | 14\nБоря | 15")
        assertEquals(1, blocks.size)
        val t = blocks[0] as MdBlock.Table
        assertEquals(2, t.columns)
        assertEquals(listOf(MdAlign.LEFT, MdAlign.LEFT), t.aligns)
        assertEquals(2, t.rows.size)
        assertEquals(listOf(text("Аня")), t.rows[0][0])
    }

    @Test
    fun `short delimiter and default alignment`() {
        val t = MarkdownParser.parse("| a | b |\n|-|-|\n| 1 | 2 |").single() as MdBlock.Table
        assertEquals(listOf(MdAlign.LEFT, MdAlign.LEFT), t.aligns)
        assertEquals(1, t.rows.size)
    }

    @Test
    fun `escaped pipe and pipe inside code stay in cell`() {
        val src = "| expr | result |\n|---|---|\n| `a|b` | x \\| y |"
        val t = MarkdownParser.parse(src).single() as MdBlock.Table
        assertEquals(2, t.columns)
        assertEquals(listOf(MdInline.Code("a|b")), t.rows[0][0])
        assertEquals(listOf(text("x | y")), t.rows[0][1])
    }

    @Test
    fun `missing cells are padded and extra cells ignored`() {
        val t = MarkdownParser.parse("| a | b | c |\n|---|---|---|\n| 1 |\n| 1 | 2 | 3 | 4 |").single() as MdBlock.Table
        assertEquals(3, t.columns)
        assertEquals(listOf(listOf(text("1")), emptyList(), emptyList()), t.rows[0])
        assertEquals(3, t.rows[1].size)
        assertEquals(listOf(text("3")), t.rows[1][2])
    }

    @Test
    fun `table starts right after paragraph line`() {
        val blocks = MarkdownParser.parse("Сравнение:\n| A | B |\n|---|---|\n| 1 | 2 |\n\nПосле")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Paragraph(listOf(text("Сравнение:"))), blocks[0])
        assertTrue(blocks[1] is MdBlock.Table)
        assertEquals(MdBlock.Paragraph(listOf(text("После"))), blocks[2])
    }

    @Test
    fun `table rows stop at blank line heading and list`() {
        val blocks = MarkdownParser.parse("| a | b |\n|---|---|\n| 1 | 2 |\n## Итог\n- пункт")
        assertEquals(3, blocks.size)
        assertEquals(1, (blocks[0] as MdBlock.Table).rows.size)
        assertTrue(blocks[1] is MdBlock.Heading)
        assertTrue(blocks[2] is MdBlock.ListItem)

        val blocks2 = MarkdownParser.parse("| a | b |\n|---|---|\n| 1 | 2 |\n| 3 | 4 |\n\nТекст")
        assertEquals(2, blocks2.size)
        assertEquals(2, (blocks2[0] as MdBlock.Table).rows.size)
    }

    @Test
    fun `table after list item is not swallowed by list`() {
        val blocks = MarkdownParser.parse("1. Сравни:\n| A | B |\n|---|---|\n| 1 | 2 |")
        assertEquals(2, blocks.size)
        assertEquals(MdBlock.ListItem("1.", listOf(text("Сравни:")), 0), blocks[0])
        assertTrue(blocks[1] is MdBlock.Table)
    }

    @Test
    fun `lines that only look like tables stay paragraphs`() {
        // без строки-разделителя с «|» таблицы нет
        val a = MarkdownParser.parse("a | b\nc | d")
        assertEquals(listOf(MdBlock.Paragraph(listOf(text("a | b\nc | d")))), a)
        // разделитель без «|» — тоже не таблица
        val b = MarkdownParser.parse("a | b\n---")
        assertTrue(b.none { it is MdBlock.Table })
        // в разделителе посторонние символы
        val c = MarkdownParser.parse("a | b\n--- | x")
        assertTrue(c.none { it is MdBlock.Table })
        // одна труба без ячеек — не таблица (строка «---» становится разделителем)
        val d = MarkdownParser.parse("| a |\n---")
        assertEquals(2, d.size)
        assertTrue(d[0] is MdBlock.Paragraph)
        assertEquals(MdBlock.Divider, d[1])
    }

    @Test
    fun `formula placeholders do not break table columns`() {
        val p = MathText.protect("| x | y |\n|---|---|\n| \$a_1 + b\$ | \$|x|\$ |")
        val t = MarkdownParser.parse(p.text).single() as MdBlock.Table
        assertEquals(2, t.columns)
        val cell = (t.rows[0][0].single() as MdInline.Text).text
        assertTrue(cell.contains(MathText.placeholder(0)))
        val cell2 = (t.rows[0][1].single() as MdInline.Text).text
        assertTrue(cell2.contains(MathText.placeholder(1)))
        assertEquals("|x|", p.formulas[1].tex)
    }

    @Test
    fun `task list items`() {
        val blocks = MarkdownParser.parse("- [ ] сделать уроки\n- [x] прочитать главу\n- [X] повторить\n- обычный пункт\n1. [ ] нумерованный")
        assertEquals(5, blocks.size)
        assertEquals(MdBlock.ListItem("•", listOf(text("сделать уроки")), 0, false), blocks[0])
        assertEquals(MdBlock.ListItem("•", listOf(text("прочитать главу")), 0, true), blocks[1])
        assertEquals(MdBlock.ListItem("•", listOf(text("повторить")), 0, true), blocks[2])
        assertEquals(MdBlock.ListItem("•", listOf(text("обычный пункт")), 0, null), blocks[3])
        assertEquals(MdBlock.ListItem("1.", listOf(text("нумерованный")), 0, false), blocks[4])
    }

    @Test
    fun `task item with bold and continuation`() {
        val blocks = MarkdownParser.parse("- [x] **Алгебра** — № 12\n  и ещё параграф 5")
        val item = blocks.single() as MdBlock.ListItem
        assertEquals(true, item.checked)
        assertEquals(
            listOf(MdInline.Bold(listOf(text("Алгебра"))), text(" — № 12 и ещё параграф 5")),
            item.inlines,
        )
    }

    @Test
    fun `brackets without checkbox are not tasks`() {
        val item = MarkdownParser.parse("- [важно] текст").single() as MdBlock.ListItem
        assertNull(item.checked)
        assertEquals(listOf(text("[важно] текст")), item.inlines)
        val item2 = MarkdownParser.parse("- [ ]без пробела").single() as MdBlock.ListItem
        assertNull(item2.checked)
    }

    @Test
    fun `splitTableRow handles trailing escaped pipe`() {
        assertEquals(listOf("a", "b |"), MarkdownParser.splitTableRow("| a | b \\|"))
        assertEquals(listOf("a", ""), MarkdownParser.splitTableRow("| a | |"))
    }
}
