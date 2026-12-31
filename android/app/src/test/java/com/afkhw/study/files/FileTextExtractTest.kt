package com.afkhw.study.files

import com.afkhw.study.docs.CsvWriter
import com.afkhw.study.docs.DocxWriter
import com.afkhw.study.docs.PptxWriter
import com.afkhw.study.docs.SlideSpec
import com.afkhw.study.docs.XlsxWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTextExtractTest {

    @After
    fun tearDown() {
        FileTextExtractor.pdfExtractor = null
    }

    @Test
    fun `kindOf and imageMime`() {
        assertEquals(FileKind.IMAGE, FileTextExtractor.kindOf("фото.JPG"))
        assertEquals(FileKind.IMAGE, FileTextExtractor.kindOf("скан", "image/png"))
        assertEquals(FileKind.PDF, FileTextExtractor.kindOf("задача.pdf"))
        assertEquals(FileKind.DOCX, FileTextExtractor.kindOf("реферат.docx"))
        assertEquals(FileKind.PPTX, FileTextExtractor.kindOf("проект.pptx"))
        assertEquals(FileKind.XLSX, FileTextExtractor.kindOf("таблица.xlsx"))
        assertEquals(FileKind.TEXT, FileTextExtractor.kindOf("заметки.txt"))
        assertEquals(FileKind.TEXT, FileTextExtractor.kindOf("данные", "text/csv"))
        assertEquals(FileKind.OTHER, FileTextExtractor.kindOf("archive.zip"))
        assertEquals(FileKind.OTHER, FileTextExtractor.kindOf("файл"))

        assertEquals("image/jpeg", FileTextExtractor.imageMime("a.jpeg"))
        assertEquals("image/png", FileTextExtractor.imageMime("b", "image/png"))
        assertNull(FileTextExtractor.imageMime("c.bmp"))
        assertNull(FileTextExtractor.imageMime("d.heic"))
    }

    @Test
    fun `extract plain text with BOM and html`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Привет, мир".toByteArray()
        assertEquals("Привет, мир", FileTextExtractor.extractText(bom, "a.txt"))
        assertEquals("Задача 1", FileTextExtractor.extractText("<html><body><p>Задача 1</p></body></html>".toByteArray(), "page.html"))
        assertNull(FileTextExtractor.extractText(byteArrayOf(0, 1, 2, 0, 5, 0, 7, 0), "bin.txt"))
        assertNull(FileTextExtractor.extractText("   ".toByteArray(), "empty.txt"))
    }

    @Test
    fun `extract docx pptx xlsx produced by writers`() {
        val docx = DocxWriter.build("# Реферат\n\nТема: **экология**.\n\n- введение\n- выводы")
        val docxText = FileTextExtractor.extractText(docx, "реферат.docx")!!
        assertTrue(docxText.contains("Реферат"))
        assertTrue(docxText.contains("Тема: экология."))
        assertTrue(docxText.contains("выводы"))

        val pptx = PptxWriter.build("Проект", listOf(SlideSpec("Вступление", listOf("Первый тезис")), SlideSpec("Итог", listOf("Второй тезис"))))
        val pptxText = FileTextExtractor.extractText(pptx, "проект.pptx")!!
        assertTrue(pptxText.contains("Вступление"))
        assertTrue(pptxText.contains("Второй тезис"))

        val xlsx = XlsxWriter.build(listOf(listOf("Предмет", "Балл"), listOf("Физика", "5")))
        val xlsxText = FileTextExtractor.extractText(xlsx, "баллы.xlsx")!!
        assertEquals("Предмет\tБалл\nФизика\t5", xlsxText)
    }

    @Test
    fun `pdf uses injected extractor`() {
        val pdf = "%PDF-1.4 fake".toByteArray()
        assertNull(FileTextExtractor.extractText(pdf, "a.pdf"))
        FileTextExtractor.pdfExtractor = { "Извлечённый текст" }
        assertEquals("Извлечённый текст", FileTextExtractor.extractText(pdf, "a.pdf"))
        FileTextExtractor.pdfExtractor = { throw RuntimeException("broken") }
        assertNull(FileTextExtractor.extractText(pdf, "a.pdf"))
    }

    @Test
    fun `images and unknown files return null`() {
        assertNull(FileTextExtractor.extractText(byteArrayOf(1, 2, 3), "photo.png"))
        assertNull(FileTextExtractor.extractText(byteArrayOf(1, 2, 3), "archive.zip"))
    }

    @Test
    fun `long text truncated`() {
        val text = "я".repeat(100)
        val res = FileTextExtractor.extractText(text.toByteArray(), "a.txt", maxChars = 20)!!
        assertEquals(20 + "\n…(текст сокращён)".length, res.length)
        assertTrue(res.endsWith("(текст сокращён)"))
    }

    @Test
    fun `human size`() {
        assertEquals("", FileTextExtractor.humanSize(0))
        assertEquals("512 Б", FileTextExtractor.humanSize(512))
        assertEquals("2 КБ", FileTextExtractor.humanSize(2048))
        assertEquals("1.5 МБ", FileTextExtractor.humanSize(1572864))
    }

    @Test
    fun `csv text passthrough`() {
        val csv = CsvWriter.build(listOf(listOf("a", "b"), listOf("1", "2")))
        // переводы строк нормализуются к \n
        assertEquals(csv.replace("\r\n", "\n"), FileTextExtractor.extractText(csv.toByteArray(), "table.csv"))
        assertNotNull(FileTextExtractor.kindLabel(FileKind.PDF))
        assertFalse(FileTextExtractor.kindLabel(FileKind.IMAGE).isEmpty())
    }
}
