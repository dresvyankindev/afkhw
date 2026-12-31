package com.afkhw.study.docs

import com.afkhw.study.files.OoxmlText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class OoxmlWritersTest {

    private fun parseXml(xml: String, name: String) {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        val db = f.newDocumentBuilder()
        try {
            db.parse(InputSource(StringReader(xml)))
        } catch (e: Exception) {
            throw AssertionError("Некорректный XML в $name: ${e.message}\n${xml.take(500)}", e)
        }
    }

    private fun assertAllXmlValid(entries: Map<String, ByteArray>) {
        assertTrue("нет [Content_Types].xml", entries.containsKey("[Content_Types].xml"))
        for ((name, bytes) in entries) {
            if (name.endsWith(".xml") || name.endsWith(".rels")) {
                parseXml(bytes.toString(Charsets.UTF_8), name)
            }
        }
    }

    // ---------- DOCX ----------

    @Test
    fun `docx contains valid xml and text`() {
        val md = """
            # Титул

            Привет, **мир** и *курсив*! Ссылка: [сайт](https://example.com/a?b=1&c=2).

            - пункт один
            - пункт два

            > цитата

            ```
            val x = 1 < 2
            ```
        """.trimIndent()
        val bytes = DocxWriter.build(md, "Мой документ")
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        val doc = entries["word/document.xml"]!!.toString(Charsets.UTF_8)
        assertTrue(doc.contains("Титул"))
        assertTrue(doc.contains("Привет, "))
        assertTrue(doc.contains("<w:b/>"))
        assertTrue(doc.contains("<w:i/>"))
        assertTrue(doc.contains("<w:hyperlink"))
        assertTrue(doc.contains("сайт"))
        assertTrue(doc.contains("пункт один"))
        assertTrue(doc.contains("val x = 1 &lt; 2"))
        assertTrue(entries.containsKey("word/styles.xml"))
        val rels = entries["word/_rels/document.xml.rels"]!!.toString(Charsets.UTF_8)
        assertTrue(rels.contains("TargetMode=\"External\""))
        assertTrue(rels.contains("https://example.com/a?b=1&amp;c=2"))
        assertTrue(rels.contains("styles.xml"))

        // обратное извлечение текста
        val text = OoxmlText.docxFromEntries(entries)!!
        assertTrue(text.contains("Титул"))
        assertTrue(text.contains("Привет, мир и курсив!"))
        assertTrue(text.contains("пункт два"))
        assertTrue(text.contains("цитата"))
    }

    @Test
    fun `docx without title heading adds title and escapes special chars`() {
        val bytes = DocxWriter.build("Текст с <тегами> & \"кавычками\"", "Заголовок")
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        val text = OoxmlText.docxFromEntries(entries)!!
        assertTrue(text.startsWith("Заголовок"))
        assertTrue(text.contains("Текст с <тегами> & \"кавычками\""))
    }

    // ---------- PPTX ----------

    @Test
    fun `pptx builds valid package with slides`() {
        val slides = listOf(
            SlideSpec("Титульный слайд", listOf("Автор: ученик 10А")),
            SlideSpec("Теорема Пифагора", listOf("a² + b² = c²", "Гипотенуза — самая длинная сторона")),
            SlideSpec("Пример", listOf("3² + 4² = 5²")),
        )
        val bytes = PptxWriter.build("Пифагор", slides)
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        assertTrue(entries.containsKey("ppt/presentation.xml"))
        assertTrue(entries.containsKey("ppt/slides/slide1.xml"))
        assertTrue(entries.containsKey("ppt/slides/slide3.xml"))
        assertFalse(entries.containsKey("ppt/slides/slide4.xml"))
        assertTrue(entries.containsKey("ppt/slideMasters/slideMaster1.xml"))
        assertTrue(entries.containsKey("ppt/slideLayouts/slideLayout1.xml"))
        assertTrue(entries.containsKey("ppt/theme/theme1.xml"))
        assertTrue(entries.containsKey("ppt/slides/_rels/slide2.xml.rels"))

        val pres = entries["ppt/presentation.xml"]!!.toString(Charsets.UTF_8)
        assertEquals(3, Regex("<p:sldId ").findAll(pres).count())

        val slide2 = entries["ppt/slides/slide2.xml"]!!.toString(Charsets.UTF_8)
        assertTrue(slide2.contains("Теорема Пифагора"))
        assertTrue(slide2.contains("a² + b² = c²"))
        assertTrue(slide2.contains("<a:buChar"))

        val ct = entries["[Content_Types].xml"]!!.toString(Charsets.UTF_8)
        assertTrue(ct.contains("/ppt/slides/slide3.xml"))
        assertFalse(ct.contains("/ppt/slides/slide4.xml"))

        // обратное извлечение текста
        val text = OoxmlText.pptxFromEntries(entries)!!
        assertTrue(text.contains("Слайд 1"))
        assertTrue(text.contains("Теорема Пифагора"))
        assertTrue(text.contains("Гипотенуза — самая длинная сторона"))
    }

    @Test
    fun `pptx escapes xml and handles empty slides`() {
        val bytes = PptxWriter.build("", listOf(SlideSpec("A < B & C", emptyList()), SlideSpec("", listOf("x"))))
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        assertTrue(entries["ppt/slides/slide1.xml"]!!.toString(Charsets.UTF_8).contains("A &lt; B &amp; C"))

        val empty = PptxWriter.build("Один", emptyList())
        val e2 = OoxmlText.zipEntries(empty)
        assertAllXmlValid(e2)
        assertTrue(e2.containsKey("ppt/slides/slide1.xml"))
        assertTrue(e2["ppt/slides/slide1.xml"]!!.toString(Charsets.UTF_8).contains("Один"))
    }

    // ---------- XLSX ----------

    @Test
    fun `xlsx builds valid package and roundtrips`() {
        val rows = listOf(listOf("Имя", "Оценка", "Комментарий"), listOf("Иван", "5", "Отлично <3"), listOf("", "4", ""))
        val bytes = XlsxWriter.build(rows, "Оценки")
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        val sheet = entries["xl/worksheets/sheet1.xml"]!!.toString(Charsets.UTF_8)
        assertTrue(sheet.contains("r=\"A1\""))
        assertTrue(sheet.contains("r=\"C2\""))
        assertFalse(sheet.contains("r=\"A3\""))
        val text = OoxmlText.xlsxFromEntries(entries)!!
        assertEquals("Имя\tОценка\tКомментарий\nИван\t5\tОтлично <3\n\t4", text)
    }

    @Test
    fun `xlsx column names`() {
        assertEquals("A", XlsxWriter.colName(0))
        assertEquals("Z", XlsxWriter.colName(25))
        assertEquals("AA", XlsxWriter.colName(26))
        assertEquals("AB", XlsxWriter.colName(27))
        assertEquals("AZ", XlsxWriter.colName(51))
        assertEquals("BA", XlsxWriter.colName(52))
    }

    @Test
    fun `xlsx reads shared strings and sheet name sanitized`() {
        val bytes = XlsxWriter.build(listOf(listOf("a")), "Лист[1]:*?/\\")
        val entries = OoxmlText.zipEntries(bytes)
        assertAllXmlValid(entries)
        val wb = entries["xl/workbook.xml"]!!.toString(Charsets.UTF_8)
        assertFalse(wb.contains("[1]"))
        val strings = OoxmlText.parseSharedStrings("<sst><si><t>Привет</t></si><si><r><t>Мир</t></r></si></sst>")
        assertEquals(listOf("Привет", "Мир"), strings)
    }

    // ---------- CSV / текст / HTML / экранирование ----------

    @Test
    fun `csv quotes cells with delimiters and quotes`() {
        val csv = CsvWriter.build(listOf(listOf("a;b", "c\"d", "e"), listOf("1", "2", "3")))
        assertEquals("\"a;b\";\"c\"\"d\";e\r\n1;2;3", csv)
        assertEquals("a,b", CsvWriter.build(listOf(listOf("a", "b")), ','))
    }

    @Test
    fun `markdown to plain and html`() {
        val md = "# Заголовок\n\nТекст **жирный** и *курсив* и [ссылка](https://example.com).\n\n- один\n- два\n\n> цитата\n\n```\ncode <1>\n```"
        val plain = TextFormat.toPlain(md)
        assertTrue(plain.contains("Заголовок"))
        assertTrue(plain.contains("Текст жирный и курсив и ссылка."))
        assertFalse(plain.contains("**"))
        assertTrue(plain.contains("• один"))
        assertTrue(plain.contains("> цитата"))

        val html = TextFormat.toHtml(md, "Заголовок <1>")
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("<title>Заголовок &lt;1&gt;</title>"))
        assertTrue(html.contains("<h1>Заголовок</h1>"))
        assertTrue(html.contains("<strong>жирный</strong>"))
        assertTrue(html.contains("<em>курсив</em>"))
        assertTrue(html.contains("<a href=\"https://example.com\""))
        assertTrue(html.contains("<code>code &lt;1&gt;</code>"))
        assertTrue(html.contains("<blockquote>цитата</blockquote>"))
    }

    @Test
    fun `xml escape handles quotes and control chars`() {
        assertEquals("&lt;a&amp;b&gt; &quot;x&quot; &apos;y&apos;", xmlEsc("<a&b> \"x\" 'y'"))
        assertEquals("ab", xmlEsc("a\u0001b"))
        assertNotNull(xmlEsc(""))
    }

    @Suppress("unused")
    private fun ensureDomAvailable(entries: Map<String, ByteArray>) {
        val f = DocumentBuilderFactory.newInstance()
        val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(entries.values.first()))
        val el: Element = doc.documentElement
        assertNotNull(el)
    }
}
