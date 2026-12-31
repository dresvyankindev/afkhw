package com.afkhw.study.books

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TextbookTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun book(
        id: String = "b1",
        title: String = "Алгебра 8 класс",
        subject: String = "Алгебра",
        pageCount: Int = 200,
        offset: Int = 4,
        textPages: Int = 180,
    ) = Textbook(id = id, title = title, subject = subject, pageCount = pageCount, textPages = textPages, offset = offset)

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    // ---------- Textbook ----------

    @Test
    fun `page mapping with positive offset`() {
        val b = book(offset = 4)
        assertEquals(5, b.pdfPageFor(1))
        assertEquals(200, b.pdfPageFor(196))
        assertNull(b.pdfPageFor(197))
        assertNull(b.pdfPageFor(-5))
        assertEquals(1, b.printedFor(5))
        assertEquals(1..196, b.printedRange)
    }

    @Test
    fun `page mapping with zero and negative offset`() {
        val zero = book(offset = 0)
        assertEquals(7, zero.pdfPageFor(7))
        assertEquals(1..200, zero.printedRange)

        val neg = book(offset = -2)
        assertEquals(1, neg.pdfPageFor(3))
        assertNull(neg.pdfPageFor(2))
        assertEquals(3, neg.printedFor(1))
        assertEquals(3..202, neg.printedRange)

        assertNull(book(pageCount = 0).pdfPageFor(1))
    }

    // ---------- TextbookText ----------

    @Test
    fun `truncate keeps short text and cuts long`() {
        assertEquals("abc" to false, TextbookText.truncate("abc", 3))
        val (text, cut) = TextbookText.truncate("abcdef", 3)
        assertTrue(cut)
        assertEquals("abc\n…(текст сокращён)", text)
    }

    @Test
    fun `findHits matches all words ignoring case and maps pages`() {
        val pages = listOf(
            "Второй закон Ньютона. Сила равна произведению массы на ускорение.",
            "",
            "Задачи на второй закон ньютона и третий закон.",
            "Яблоко упало на Ньютона.",
        )
        val hits = TextbookText.findHits(pages, "ЗАКОН ньютона", offset = 2)
        assertEquals(2, hits.size)
        assertEquals(PageHit(1, -1, pages[0]), hits[0])
        assertEquals(3, hits[1].pdfPage)
        assertEquals(1, hits[1].printedPage)
        assertTrue(hits[1].snippet.contains("закон"))
    }

    @Test
    fun `findHits respects maxHits and handles no match and empty query`() {
        val pages = listOf("кот", "кот", "кот")
        assertEquals(2, TextbookText.findHits(pages, "кот", maxHits = 2).size)
        assertTrue(TextbookText.findHits(pages, "собака").isEmpty())
        assertTrue(TextbookText.findHits(pages, "   ").isEmpty())
        assertTrue(TextbookText.findHits(emptyList(), "кот").isEmpty())
    }

    @Test
    fun `findHits falls back to exact substring for single letter queries`() {
        val pages = listOf("Формула: F = ma", "Просто текст")
        val hits = TextbookText.findHits(pages, "F =")
        assertEquals(1, hits.size)
        assertEquals(1, hits[0].pdfPage)
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun leShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    @Test
    fun `snippet adds ellipsis around long text`() {
        val text = "слово ".repeat(20) + "цель " + "слово ".repeat(30)
        val pos = text.indexOf("цель")
        val sn = TextbookText.snippet(text, pos, 4)
        assertTrue(sn.startsWith("…"))
        assertTrue(sn.endsWith("…"))
        assertTrue(sn.contains("цель"))
        assertTrue(sn.length < text.length)
        // короткий текст возвращается целиком
        assertEquals("короткий текст", TextbookText.snippet("короткий   текст", 0, 5))
    }

    // ---------- TextbookStore ----------

    @Test
    fun `store roundtrip index pages and delete`() {
        val dir = File(tmp.root, "books")
        val store = TextbookStore(dir)
        assertTrue(store.load().isEmpty())
        assertTrue(store.loadPages("b1").isEmpty())

        val books = listOf(book(id = "b1"), book(id = "b2", title = "Геометрия"))
        store.save(books)
        assertEquals(books, store.load())

        store.savePages("b1", listOf("стр 1", "стр 2"))
        val file = store.pdfFile("b1")
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals("b1.pdf", file.name)
        assertEquals(listOf("стр 1", "стр 2"), store.loadPages("b1"))

        store.delete("b1")
        assertFalse(file.exists())
        assertTrue(store.loadPages("b1").isEmpty())
        assertTrue(File(dir, "b1.pages.json").let { !it.exists() } || !store.loadPages("b1").contains("стр 1"))
        // индекс store.delete не трогает — его сохраняет вызывающий код
        assertEquals(2, store.load().size)
    }

    @Test
    fun `store ignores corrupt index and bad ids`() {
        val dir = File(tmp.root, "books2")
        val store = TextbookStore(dir)
        dir.mkdirs()
        File(dir, "books.json").writeText("{не json")
        assertTrue(store.load().isEmpty())

        store.save(listOf(book(id = "ok_1"), book(id = "bad/id"), book(id = "../x")))
        val loaded = store.load()
        assertEquals(listOf("ok_1"), loaded.map { it.id })
    }

    // ---------- TextbookFormat ----------

    @Test
    fun `listResult empty and with books`() {
        val empty = json(TextbookFormat.listResult(emptyList()))
        assertEquals(0, empty["books"]!!.jsonArray.size)
        assertTrue(empty["note"]!!.jsonPrimitive.content.contains("пуста"))

        val res = json(TextbookFormat.listResult(listOf(book(), book(id = "b2", title = "Физика", subject = "", offset = 0))))
        val arr = res["books"]!!.jsonArray
        assertEquals(2, arr.size)
        val first = arr[0].jsonObject
        assertEquals("b1", first["id"]!!.jsonPrimitive.content)
        assertEquals("Алгебра", first["subject"]!!.jsonPrimitive.content)
        assertEquals(200, first["pages"]!!.jsonPrimitive.int)
        assertEquals(180, first["text_pages"]!!.jsonPrimitive.int)
        assertEquals(4, first["offset"]!!.jsonPrimitive.int)
        assertEquals("1–196", first["printed_range"]!!.jsonPrimitive.content)
        assertTrue(first["offset_note"]!!.jsonPrimitive.content.contains("Печатная страница = страница PDF − 4"))
        val second = arr[1].jsonObject
        assertNull(second["subject"])
        assertNull(second["offset_note"])
        assertTrue(res["note"]!!.jsonPrimitive.content.contains("read_textbook"))
    }

    @Test
    fun `readResult returns pages with pdf page and link`() {
        val b = book()
        val res = json(TextbookFormat.readResult(b, listOf(1 to "  Текст первой страницы  ", 2 to "Вторая")))
        assertEquals("true", res["ok"].toString())
        assertEquals("b1", res["book_id"]!!.jsonPrimitive.content)
        assertEquals("Алгебра 8 класс", res["title"]!!.jsonPrimitive.content)
        assertEquals("Алгебра", res["subject"]!!.jsonPrimitive.content)
        val pages = res["pages"]!!.jsonArray
        assertEquals(2, pages.size)
        assertEquals(1, pages[0].jsonObject["page"]!!.jsonPrimitive.int)
        assertEquals(5, pages[0].jsonObject["pdf_page"]!!.jsonPrimitive.int)
        assertEquals("Текст первой страницы", pages[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("afkhw-book://b1/5", pages[0].jsonObject["link"]!!.jsonPrimitive.content)
        assertEquals(2, pages[1].jsonObject["page"]!!.jsonPrimitive.int)
        assertEquals(6, pages[1].jsonObject["pdf_page"]!!.jsonPrimitive.int)
        assertNull(res["truncated"])
        assertNull(res["scan_pages"])
        assertTrue(res["note"]!!.jsonPrimitive.content.contains("Алгебра 8 класс"))
    }

    @Test
    fun `readResult truncates long pages and skips out of range pages`() {
        val b = book()
        val long = "а".repeat(5000)
        val res = json(TextbookFormat.readResult(b, listOf(1 to long), maxChars = 200))
        assertTrue(res["truncated"]!!.jsonPrimitive.boolean)
        val text = res["pages"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(text.endsWith("…(текст сокращён)"))
        assertEquals(1500 + "\n…(текст сокращён)".length, text.length)

        val skipped = json(TextbookFormat.readResult(b, listOf(500 to "нет такой страницы", 10 to "есть")))
        val pages = skipped["pages"]!!.jsonArray
        assertEquals(1, pages.size)
        assertEquals(10, pages[0].jsonObject["page"]!!.jsonPrimitive.int)
    }

    @Test
    fun `readResult with scan pages notes images`() {
        val b = book()
        val withImg = json(TextbookFormat.readResult(b, listOf(1 to "текст"), scanPages = listOf(2), imagesAttached = true))
        assertEquals(JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(2))), withImg["scan_pages"])
        assertTrue(withImg["scan_note"]!!.jsonPrimitive.content.contains("приложены"))

        val noImg = json(TextbookFormat.readResult(b, emptyList(), scanPages = listOf(2), imagesAttached = false))
        assertTrue(noImg["scan_note"]!!.jsonPrimitive.content.contains("не видит изображения"))
        assertEquals(0, noImg["pages"]!!.jsonArray.size)
    }

    @Test
    fun `scanResult notes`() {
        val b = book()
        val yes = json(TextbookFormat.scanResult(b, listOf(3, 4), imagesAttached = true))
        assertTrue(yes["scan"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("3", "4"), yes["pages"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(yes["note"]!!.jsonPrimitive.content.contains("приложены"))
        val no = json(TextbookFormat.scanResult(b, listOf(3), imagesAttached = false))
        assertTrue(no["note"]!!.jsonPrimitive.content.contains("не поддерживает изображения"))
    }

    @Test
    fun `searchResult hits and empty`() {
        val b = book()
        val res = json(TextbookFormat.searchResult(b, "ньютон", listOf(PageHit(5, 1, "…закон Ньютона…"))))
        assertEquals("ньютон", res["query"]!!.jsonPrimitive.content)
        val hit = res["hits"]!!.jsonArray[0].jsonObject
        assertEquals(1, hit["page"]!!.jsonPrimitive.int)
        assertEquals(5, hit["pdf_page"]!!.jsonPrimitive.int)
        assertEquals("…закон Ньютона…", hit["snippet"]!!.jsonPrimitive.content)
        assertEquals("afkhw-book://b1/5", hit["link"]!!.jsonPrimitive.content)
        assertNull(res["note"])

        val none = json(TextbookFormat.searchResult(b, "zzz", emptyList()))
        assertEquals(0, none["hits"]!!.jsonArray.size)
        assertTrue(none["note"]!!.jsonPrimitive.content.contains("Совпадений не найдено"))
        assertTrue(none["note"]!!.jsonPrimitive.content.contains("180"))
    }

    @Test
    fun `error returns error field`() {
        assertEquals("boom", json(TextbookFormat.error("boom"))["error"]!!.jsonPrimitive.content)
    }

    @Test
    fun `findBook by id title partial and subject`() {
        val a = book(id = "a1", title = "Алгебра 8 класс", subject = "Алгебра")
        val b = book(id = "b1", title = "Геометрия 8 класс", subject = "Геометрия")
        val c = book(id = "c1", title = "Сборник задач", subject = "Химия")
        val list = listOf(a, b, c)
        assertEquals(a, TextbookFormat.findBook(list, "A1"))
        assertEquals(a, TextbookFormat.findBook(list, "алгебра 8 класс"))
        assertEquals(b, TextbookFormat.findBook(list, "Геометрия"))
        assertEquals(c, TextbookFormat.findBook(list, "химия"))
        assertNull(TextbookFormat.findBook(list, "8 класс"))
        assertNull(TextbookFormat.findBook(list, "неизвестно"))
        assertNull(TextbookFormat.findBook(list, "  "))
        assertNull(TextbookFormat.findBook(emptyList(), "a1"))
    }

    @Test
    fun `notFoundMessage empty and with books`() {
        assertTrue(TextbookFormat.notFoundMessage(emptyList(), "x").contains("пуста"))
        val msg = TextbookFormat.notFoundMessage(listOf(book(), book(id = "b2", title = "Физика", subject = "")), "Атлас")
        assertTrue(msg.contains("«Атлас»"))
        assertTrue(msg.contains("«Алгебра 8 класс» (id b1, Алгебра)"))
        assertTrue(msg.contains("«Физика» (id b2)"))
        assertNotNull(TextbookFormat.link("b1", 5))
    }
}
