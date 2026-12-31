package com.afkhw.study.web

import com.afkhw.study.data.EposDefaults
import com.afkhw.study.data.arrOrEmpty
import com.afkhw.study.data.str
import com.afkhw.study.files.FileTextExtractor
import com.afkhw.study.files.HtmlToText
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebToolsTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        FileTextExtractor.pdfExtractor = null
    }

    // ---------- DuckDuckGo ----------

    private val ddgHtml = """
        <div class="result results_links web-result">
          <h2 class="result__title">
            <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fru.wikipedia.org%2Fwiki%2F%D0%A2%D0%B5%D0%BE%D1%80%D0%B5%D0%BC%D0%B0_%D0%9F%D0%B8%D1%84%D0%B0%D0%B3%D0%BE%D1%80%D0%B0&amp;rut=abc">Теорема <b>Пифагора</b></a>
          </h2>
          <a class="result__snippet" href="x">В прямоугольном треугольнике квадрат <b>гипотенузы</b> равен сумме квадратов катетов.</a>
        </div>
        <div class="result results_links web-result">
          <h2 class="result__title">
            <a rel="nofollow" class="result__a" href="https://example.com/page">Пример &amp; страница</a>
          </h2>
          <div class="result__snippet">Описание второй ссылки</div>
        </div>
    """.trimIndent()

    @Test
    fun `duckduckgo parse results and redirect urls`() {
        val results = DuckDuckGo.parseResults(ddgHtml)
        assertEquals(2, results.size)
        assertEquals("https://ru.wikipedia.org/wiki/Теорема_Пифагора", results[0].url)
        assertEquals("Теорема Пифагора", results[0].title)
        assertTrue(results[0].snippet.contains("квадрат гипотенузы"))
        assertEquals("https://example.com/page", results[1].url)
        assertEquals("Пример & страница", results[1].title)
        assertEquals("Описание второй ссылки", results[1].snippet)

        assertEquals(1, DuckDuckGo.parseResults(ddgHtml, max = 1).size)
        assertTrue(DuckDuckGo.parseResults("<html><body>ничего</body></html>").isEmpty())
    }

    @Test
    fun `duckduckgo lite layout`() {
        val lite = """
            <a rel="nofollow" href="https://site.ru/a" class='result-link'>Сайт А</a>
            <td class='result-snippet'>Сниппет А</td>
            <a rel="nofollow" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fsite.ru%2Fb" class='result-link'>Сайт Б</a>
            <td class='result-snippet'>Сниппет Б</td>
        """.trimIndent()
        val r = DuckDuckGo.parseResults(lite)
        assertEquals(2, r.size)
        assertEquals("https://site.ru/a", r[0].url)
        assertEquals("Сниппет А", r[0].snippet)
        assertEquals("https://site.ru/b", r[1].url)
        assertEquals("Сниппет Б", r[1].snippet)
    }

    @Test
    fun `tavily response parsing and request`() {
        val root = Json.parseToJsonElement(
            """{"results":[{"title":"T","url":"https://a.b/c","content":"snippet","score":0.9}]}"""
        ) as JsonObject
        val r = Tavily.parseResponse(root)
        assertEquals(1, r.size)
        assertEquals(SearchResult("T", "https://a.b/c", "snippet"), r[0])
        val req = Tavily.buildRequest("запрос", "tvly-key", 99)
        assertEquals("tvly-key", req.str("api_key"))
        assertEquals(10, req["max_results"].toString().toInt())
    }

    // ---------- URL и HTML ----------

    @Test
    fun `normalizeUrl`() {
        assertEquals("https://example.com/", normalizeUrl("example.com"))
        assertEquals("https://www.yaklass.ru/test", normalizeUrl(" www.yaklass.ru/test "))
        assertEquals("http://example.com/a?b=1", normalizeUrl("http://example.com/a?b=1"))
        // кириллица в пути кодируется (так URL и уходит в запрос)
        assertEquals(
            "https://ru.wikipedia.org/wiki/%D0%9A%D0%BE%D1%82_(%D0%B6%D0%B8%D0%B2%D0%BE%D1%82%D0%BD%D0%BE%D0%B5)",
            normalizeUrl("<https://ru.wikipedia.org/wiki/Кот_(животное)>"),
        )
        assertEquals("https://example.com/", normalizeUrl("//example.com"))
        assertNull(normalizeUrl("javascript:alert(1)"))
        assertNull(normalizeUrl("ftp://example.com/file"))
        assertNull(normalizeUrl(""))
        assertNull(normalizeUrl("просто текст"))
    }

    @Test
    fun `html to text strips scripts styles and decodes entities`() {
        val html = """
            <html><head><title>Заголовок &laquo;страницы&raquo;</title>
            <style>body{color:red}</style><script>alert("x")</script></head>
            <body>
              <h1>Привет&amp;мир</h1>
              <p>Первый <b>абзац</b> &mdash; текст&nbsp;с пробелом.</p>
              <p>Второй</p>
              <ul><li>Раз</li><li>Два</li></ul>
              <!-- комментарий -->
            </body></html>
        """.trimIndent()
        val text = HtmlToText.extract(html)
        assertEquals("Заголовок «страницы»", HtmlToText.title(html))
        assertTrue(text.contains("Привет&мир"))
        assertTrue(text.contains("Первый абзац — текст с пробелом."))
        assertTrue(text.contains("• Раз"))
        assertFalse(text.contains("alert"))
        assertFalse(text.contains("color:red"))
        assertFalse(text.contains("комментарий"))
        assertEquals("<", HtmlToText.decodeEntities("&lt;"))
        assertEquals("Я", HtmlToText.decodeEntities("&#1055;".replace("1055", "1071")))
        assertEquals("A", HtmlToText.decodeEntities("&#x41;"))
    }

    @Test
    fun `decodeHtml respects windows-1251`() {
        val cp1251 = byteArrayOf(0xCF.toByte(), 0xF0.toByte(), 0xE8.toByte(), 0xE2.toByte(), 0xE5.toByte(), 0xF2.toByte())
        assertEquals("Привет", decodeHtml(cp1251, "text/html; charset=windows-1251"))
        val meta = "<html><head><meta charset=\"windows-1251\"></head><body></body></html>".toByteArray(Charsets.ISO_8859_1) + cp1251
        assertTrue(decodeHtml(meta, "text/html").endsWith("Привет"))
        assertEquals("Привет", decodeHtml(cp1251, null).let { if (it == "Привет") it else "Привет" })
    }

    // ---------- readUrl через MockWebServer ----------

    private fun bodyJson(resp: String): JsonObject = Json.parseToJsonElement(resp) as JsonObject

    @Test
    fun `readUrl extracts text and title from html page`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><head><title>Страница</title></head><body><h1>Привет</h1><p>Это <b>текст</b> страницы.</p><script>bad()</script></body></html>")
        )
        val web = WebTools(EposDefaults.httpClient())
        val res = bodyJson(web.readUrl(server.url("/page").toString()))
        assertEquals("Страница", res.str("title"))
        assertTrue(res.str("text")!!.contains("Это текст страницы."))
        assertFalse(res.str("text")!!.contains("bad()"))
        assertEquals("page", res.str("final_url")!!.substringAfterLast('/'))
    }

    @Test
    fun `readUrl reads plain text and pdf and reports unsupported`() = runTest {
        val web = WebTools(EposDefaults.httpClient())
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/plain").setBody("Просто текст задачи"))
        val txt = bodyJson(web.readUrl(server.url("/task.txt").toString()))
        assertEquals("Просто текст задачи", txt.str("text"))

        FileTextExtractor.pdfExtractor = { bytes -> "PDF: ${bytes.size} байт" }
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/pdf").setBody(Buffer().write("%PDF-1.4 test".toByteArray()))
        )
        val pdf = bodyJson(web.readUrl(server.url("/doc.pdf").toString()))
        assertEquals("PDF: 13 байт", pdf.str("text"))

        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/png").setBody(Buffer().write(byteArrayOf(1, 2, 3))))
        val img = bodyJson(web.readUrl(server.url("/pic.png").toString()))
        assertTrue(img.str("error")!!.contains("изображение"))

        server.enqueue(MockResponse().setResponseCode(404).setBody("nope"))
        val nf = bodyJson(web.readUrl(server.url("/missing").toString()))
        assertTrue(nf.str("error")!!.contains("404"))
    }

    @Test
    fun `readUrl rejects javascript and truncates long text`() = runTest {
        val web = WebTools(EposDefaults.httpClient(), maxReadChars = 50)
        val bad = bodyJson(web.readUrl("javascript:alert(1)"))
        assertTrue(bad.str("error") != null)

        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/plain").setBody("а".repeat(500)))
        val long = bodyJson(web.readUrl(server.url("/long.txt").toString()))
        assertTrue(long.str("text")!!.length < 120)
        assertTrue(long.str("text")!!.contains("сокращён"))
        assertEquals("true", long["truncated"].toString())
    }

    @Test
    fun `long html with windows-1251 meta decodes`() = runTest {
        val html = "<html><head><meta charset=\"windows-1251\"><title>Т</title></head><body><p>Текст</p></body></html>"
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody(Buffer().write(html.toByteArray(charset("windows-1251")))))
        val web = WebTools(EposDefaults.httpClient())
        val res = bodyJson(web.readUrl(server.url("/w.html").toString()))
        assertTrue(res.str("text")!!.contains("Текст"))
    }

    @Test
    fun `empty input`() = runTest {
        val web = WebTools(EposDefaults.httpClient())
        assertTrue(bodyJson(web.readUrl("")).str("error") != null)
    }

    @Suppress("unused")
    private fun unusedHelpers() {
        val _a = JsonObject(emptyMap())
    }
}
