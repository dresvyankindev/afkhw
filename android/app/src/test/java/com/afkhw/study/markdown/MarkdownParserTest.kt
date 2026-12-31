package com.afkhw.study.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    private fun inline(src: String) = MarkdownParser.parseInline(src)
    private fun text(t: String) = MdInline.Text(t)

    @Test
    fun plainText() {
        assertEquals(listOf(text("Привет, мир!")), inline("Привет, мир!"))
    }

    @Test
    fun boldAndItalic() {
        assertEquals(
            listOf(MdInline.Bold(listOf(text("жирный"))), text(" и "), MdInline.Italic(listOf(text("курсив")))),
            inline("**жирный** и *курсив*"),
        )
        assertEquals(listOf(MdInline.Bold(listOf(text("B")))), inline("__B__"))
        assertEquals(listOf(MdInline.Italic(listOf(text("I")))), inline("_I_"))
    }

    @Test
    fun boldItalicAndNested() {
        assertEquals(
            listOf(MdInline.Bold(listOf(MdInline.Italic(listOf(text("оба")))))),
            inline("***оба***"),
        )
        assertEquals(
            listOf(MdInline.Bold(listOf(text("a "), MdInline.Italic(listOf(text("b"))), text(" c")))),
            inline("**a *b* c**"),
        )
        assertEquals(
            listOf(MdInline.Italic(listOf(text("a "), MdInline.Bold(listOf(text("b"))), text(" c")))),
            inline("*a **b** c*"),
        )
    }

    @Test
    fun strikeAndCode() {
        assertEquals(listOf(MdInline.Strike(listOf(text("старое")))), inline("~~старое~~"))
        assertEquals(listOf(MdInline.Code("val x = 1")), inline("`val x = 1`"))
        assertEquals(listOf(text("a "), MdInline.Code("**не жирный**")), inline("a `**не жирный**`"))
    }

    @Test
    fun multiplyAsterisksStayText() {
        assertEquals(listOf(text("2 * 3 * 4 = 24")), inline("2 * 3 * 4 = 24"))
        assertEquals(listOf(text("5*5=25")), inline("5*5=25"))
    }

    @Test
    fun snakeCaseUnderscoresStayText() {
        assertEquals(listOf(text("get_homework и get_tasks")), inline("get_homework и get_tasks"))
    }

    @Test
    fun unclosedMarkersStayText() {
        assertEquals(listOf(text("**не закрыт")), inline("**не закрыт"))
        assertEquals(listOf(text("звёздочка * тут")), inline("звёздочка * тут"))
    }

    @Test
    fun markdownLink() {
        assertEquals(
            listOf(text("Смотри "), MdInline.Link("https://example.com/a?b=1", listOf(text("ссылку")))),
            inline("Смотри [ссылку](https://example.com/a?b=1)"),
        )
        assertEquals(
            listOf(MdInline.Link("https://example.com", listOf(MdInline.Bold(listOf(text("жирная ссылка")))))),
            inline("[**жирная ссылка**](https://example.com)"),
        )
    }

    @Test
    fun bareUrls() {
        assertEquals(
            listOf(text("Открой "), MdInline.Link("https://uchi.ru/task/1", listOf(text("https://uchi.ru/task/1"))), text(".")),
            inline("Открой https://uchi.ru/task/1."),
        )
        assertEquals(
            listOf(MdInline.Link("https://www.yaklass.ru/test", listOf(text("www.yaklass.ru/test")))),
            inline("www.yaklass.ru/test"),
        )
        assertEquals(
            listOf(text("("), MdInline.Link("https://ru.wikipedia.org/wiki/Кот_(животное)", listOf(text("https://ru.wikipedia.org/wiki/Кот_(животное)"))), text(")")),
            inline("(https://ru.wikipedia.org/wiki/Кот_(животное))"),
        )
        // обрезаем лишнюю закрывающую скобку, сама скобка остаётся текстом
        assertEquals(
            listOf(MdInline.Link("https://example.com/x", listOf(text("https://example.com/x"))), text(")")),
            inline("https://example.com/x)"),
        )
    }

    @Test
    fun angleAutolink() {
        assertEquals(
            listOf(MdInline.Link("https://example.com", listOf(text("https://example.com")))),
            inline("<https://example.com>"),
        )
    }

    @Test
    fun unsafeSchemesAreNotLinks() {
        assertEquals(listOf(text("[x](javascript:alert(1))")), inline("[x](javascript:alert(1))"))
    }

    @Test
    fun appCustomSchemesAreLinks() {
        assertEquals(
            listOf(MdInline.Link("afkhw-file://abc123.pdf", listOf(text("Файл.pdf")))),
            inline("[Файл.pdf](afkhw-file://abc123.pdf)"),
        )
        assertEquals(
            listOf(MdInline.Link("afkhw-book://12ab/5", listOf(text("Учебник, стр. 3")))),
            inline("[Учебник, стр. 3](afkhw-book://12ab/5)"),
        )
    }

    @Test
    fun backslashEscapes() {
        assertEquals(listOf(text("*не курсив*")), inline("\\*не курсив\\*"))
        assertEquals(listOf(text("[не ссылка](x)")), inline("\\[не ссылка\\](x)"))
    }

    @Test
    fun headings() {
        val blocks = MarkdownParser.parse("# Заголовок\n## Подзаголовок\nобычный текст")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Heading(1, listOf(text("Заголовок"))), blocks[0])
        assertEquals(MdBlock.Heading(2, listOf(text("Подзаголовок"))), blocks[1])
        assertEquals(MdBlock.Paragraph(listOf(text("обычный текст"))), blocks[2])
    }

    @Test
    fun paragraphsSeparatedByBlankLine() {
        val blocks = MarkdownParser.parse("Первый\nабзац\n\nВторой")
        assertEquals(2, blocks.size)
        assertEquals(listOf(text("Первый\nабзац")), (blocks[0] as MdBlock.Paragraph).inlines)
        assertEquals(listOf(text("Второй")), (blocks[1] as MdBlock.Paragraph).inlines)
    }

    @Test
    fun bulletAndNumberedLists() {
        val blocks = MarkdownParser.parse("- один\n- два\n  - вложенный\n1. раз\n2) два")
        assertEquals(5, blocks.size)
        assertEquals(MdBlock.ListItem("•", listOf(text("один")), 0), blocks[0])
        assertEquals(MdBlock.ListItem("•", listOf(text("два")), 0), blocks[1])
        assertEquals(MdBlock.ListItem("•", listOf(text("вложенный")), 1), blocks[2])
        assertEquals(MdBlock.ListItem("1.", listOf(text("раз")), 0), blocks[3])
        assertEquals(MdBlock.ListItem("2)", listOf(text("два")), 0), blocks[4])
    }

    @Test
    fun listItemWithLinkAndBold() {
        val blocks = MarkdownParser.parse("- **Алгебра**: [задание](https://edu.example/1)")
        assertEquals(1, blocks.size)
        val item = blocks[0] as MdBlock.ListItem
        assertEquals(
            listOf(
                MdInline.Bold(listOf(text("Алгебра"))),
                text(": "),
                MdInline.Link("https://edu.example/1", listOf(text("задание"))),
            ),
            item.inlines,
        )
    }

    @Test
    fun fencedCodeBlock() {
        val src = "До\n```kotlin\nval a = 1\nval b = 2\n```\nПосле"
        val blocks = MarkdownParser.parse(src)
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.CodeBlock("val a = 1\nval b = 2", "kotlin"), blocks[1])
        assertEquals(MdBlock.Paragraph(listOf(text("До"))), blocks[0])
        assertEquals(MdBlock.Paragraph(listOf(text("После"))), blocks[2])
    }

    @Test
    fun unclosedCodeBlockStillRenders() {
        val blocks = MarkdownParser.parse("```\nline1\nline2")
        assertEquals(1, blocks.size)
        assertEquals(MdBlock.CodeBlock("line1\nline2", null), blocks[0])
    }

    @Test
    fun codeBlockKeepsMarkdownLiteral() {
        val blocks = MarkdownParser.parse("```\n**not bold** [not](link)\n```")
        assertEquals(MdBlock.CodeBlock("**not bold** [not](link)", null), blocks[0])
    }

    @Test
    fun quoteAndDivider() {
        val blocks = MarkdownParser.parse("> Цитата **важная**\n> вторая строка\n\n---\n\n***")
        assertEquals(3, blocks.size)
        assertEquals(
            MdBlock.Quote(listOf(text("Цитата "), MdInline.Bold(listOf(text("важная"))), text("\nвторая строка"))),
            blocks[0],
        )
        assertEquals(MdBlock.Divider, blocks[1])
        assertEquals(MdBlock.Divider, blocks[2])
    }

    @Test
    fun realisticAgentReply() {
        val src = """
            ## Что задали на завтра (30 декабря)

            **Алгебра** — №12, №13. Учебник: https://uchi.ru/math/12

            - **Русский язык**: [упражнение 5](https://example.org/ru/5)
            - *Литература*: прочитать главу

            > Не забудь про консультацию в 14:00
        """.trimIndent()
        val blocks = MarkdownParser.parse(src)
        assertEquals(5, blocks.size)
        assertTrue(blocks[0] is MdBlock.Heading)
        assertTrue(blocks[1] is MdBlock.Paragraph)
        assertTrue(blocks[2] is MdBlock.ListItem)
        assertTrue(blocks[3] is MdBlock.ListItem)
        assertTrue(blocks[4] is MdBlock.Quote)

        val hw = blocks[1] as MdBlock.Paragraph
        assertEquals(
            listOf(
                MdInline.Bold(listOf(text("Алгебра"))),
                text(" — №12, №13. Учебник: "),
                MdInline.Link("https://uchi.ru/math/12", listOf(text("https://uchi.ru/math/12"))),
            ),
            hw.inlines,
        )
    }

    @Test
    fun emptyInput() {
        assertEquals(emptyList<MdBlock>(), MarkdownParser.parse(""))
        assertEquals(emptyList<MdBlock>(), MarkdownParser.parse("   \n\n  "))
        assertEquals(emptyList<MdInline>(), inline(""))
    }

    @Test
    fun windowsLineEndings() {
        val blocks = MarkdownParser.parse("# A\r\n\r\nB\r\nC")
        assertEquals(2, blocks.size)
        assertEquals(MdBlock.Paragraph(listOf(text("B\nC"))), blocks[1])
    }
}
