package com.afkhw.study.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EposAttachmentsTest {
    private lateinit var server: MockWebServer
    private lateinit var external: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        external = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        external.shutdown()
    }

    private fun client() = EposClient(
        baseUrl = server.url("/").toString().trimEnd('/'),
        cookieHeader = "profile_id=1; auth_token=abc; user_id=2",
        http = EposDefaults.httpClient(),
    )

    private fun parse(s: String) = Json.parseToJsonElement(s)

    @Test
    fun `parseAttachments reads objects strings and dedupes`() {
        val arr = parse(
            """[
              {"id": 77, "name": "file.pdf", "size": 1024, "url": "/files/77"},
              {"id": 77, "name": "file.pdf", "size": 1024, "url": "/files/77"},
              {"file_name": "photo.jpg", "download_url": "/dl/photo.jpg"},
              {"title": "Лекция", "link": "https://uchi.ru/lesson/1"},
              "https://example.com/page",
              "Просто имя.txt",
              {"foo": "bar"},
              42
            ]"""
        ) as JsonArray
        val out = EposNormalize.parseAttachments(arr.toList())
        // пустой объект и число пропускаются, дубль id=77 — тоже
        assertEquals(listOf("file.pdf", "photo.jpg", "Лекция", "page", "Просто имя.txt"), out.map { it.name })

        val pdf = out[0]
        assertEquals(77L, pdf.id)
        assertEquals("/files/77", pdf.url)
        assertEquals(1024L, pdf.size)
        assertFalse(pdf.remote)

        // относительная ссылка без id — не внешний ресурс
        assertNull(out[1].id)
        assertEquals("/dl/photo.jpg", out[1].url)
        assertFalse(out[1].remote)

        // внешняя ссылка — remote, имя из title
        assertEquals("https://uchi.ru/lesson/1", out[2].url)
        assertNull(out[2].id)
        assertTrue(out[2].remote)

        // строка-URL без имени получает имя из последнего сегмента
        assertEquals("https://example.com/page", out[3].url)
        assertTrue(out[3].remote)

        // строка без схемы — просто имя
        assertNull(out[4].url)
        assertFalse(out[4].remote)
    }

    @Test
    fun `parseAttachments names blank unknown object as file`() {
        val out = EposNormalize.parseAttachments(listOf(parse("""{"file_id": 5}""")))
        assertEquals(1, out.size)
        assertEquals(5L, out.first().id)
        assertEquals("Файл", out.first().name)
    }

    @Test
    fun `parseAttachments handles remote flag and epos absolute url`() {
        val out = EposNormalize.parseAttachments(
            listOf(
                parse("""{"id": 3, "name": "a", "url": "https://edu-epos.permkrai.ru/files/a"}"""),
                parse("""{"name": "b", "url": "https://example.org/b", "is_remote": true}"""),
                JsonPrimitive("/files/c"),
            )
        )
        assertEquals(3, out.size)
        assertFalse(out[0].remote)
        assertTrue(out[1].remote)
        assertEquals("/files/c", out[2].url)
        assertFalse(out[2].remote)
    }

    @Test
    fun `buildSnapshot stores homework files from entry and remote attachments`() {
        val homeworks = parse(
            """[{
              "id": 10,
              "attachments": [{"id": 55, "name": "top-level.pdf"}],
              "remote_attachments": [{"name": "Учи.ру", "url": "https://uchi.ru/task/1"}],
              "homework_entry": {
                "description": "№5",
                "attachments": [{"file_name": "photo.jpg", "url": "/files/photo.jpg", "file_size": 2048}],
                "homework": {"date_prepared_for": "30.12.2026", "subject_id": 1, "subject": {"name": "Алгебра"}}
              }
            }]"""
        )
        val snap = EposNormalize.buildSnapshot(null, homeworks, null, null, null, "2026-12-29", "2027-01-10", "now")
        val hw = snap.days["2026-12-30"]!!.homeworks.single()
        assertEquals("Алгебра", hw.subject)
        assertEquals("№5", hw.text)
        assertEquals(listOf("photo.jpg", "top-level.pdf", "Учи.ру"), hw.files.map { it.name })
        assertEquals(2048L, hw.files.first { it.name == "photo.jpg" }.size)
        assertEquals("https://uchi.ru/task/1", hw.files.first { it.name == "Учи.ру" }.url)
        assertTrue(hw.files.first { it.name == "Учи.ру" }.remote)
        // счётчик вложений оставлен для совместимости со старым форматом
        assertEquals(2, hw.attachments)
    }

    @Test
    fun `old snapshot json without files field still loads`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val old = json.decodeFromString(EposSnapshot.serializer(), """{"fetchedAt":"x","days":{"2026-12-30":{"date":"2026-12-30","homeworks":[{"subject":"Физика","text":"§1","attachments":1}]}}}""")
        val hw = old.days["2026-12-30"]!!.homeworks.single()
        assertEquals(1, hw.attachments)
        assertTrue(hw.files.isEmpty())
    }

    @Test
    fun `downloadAttachment falls back to candidate endpoints`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/pdf")
                .setHeader("Content-Disposition", "attachment; filename=\"real.pdf\"")
                .setBody(Buffer().write("PDFDATA".toByteArray()))
        )
        val dl = client().downloadAttachment(HomeworkAttachment(id = 42, name = "a.pdf"))
        assertArrayEquals("PDFDATA".toByteArray(), dl.bytes)
        assertEquals("real.pdf", dl.fileName)
        assertEquals("application/pdf", dl.contentType)

        val r1 = server.takeRequest()
        val r2 = server.takeRequest()
        assertEquals("/core/api/attachments/42", r1.path)
        assertEquals("/core/api/attachments/42/download", r2.path)
        assertEquals("abc", r2.getHeader("auth-token"))
        assertEquals("1", r2.getHeader("profile-id"))
        assertTrue(r2.getHeader("Cookie")!!.contains("auth_token=abc"))
    }

    @Test
    fun `downloadAttachment skips json error body and uses direct url`() {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"error":"no"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/plain; charset=utf-8")
                .setHeader("Content-Disposition", "attachment; filename*=UTF-8''%D1%84%D0%B0%D0%B9%D0%BB.txt")
                .setBody("Текст по ссылке")
        )
        val dl = client().downloadAttachment(HomeworkAttachment(id = 7, name = "x.txt", url = "/files/x.txt"))
        assertEquals("Текст по ссылке", String(dl.bytes, Charsets.UTF_8))
        assertEquals("файл.txt", dl.fileName)
        assertEquals("text/plain", dl.contentType)
        assertEquals("/files/x.txt", server.takeRequest().path)
        assertEquals("/core/api/attachments/7", server.takeRequest().path)
    }

    @Test
    fun `downloadAttachment without disposition keeps attachment name`() {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/octet-stream").setBody("abc"))
        val dl = client().downloadAttachment(HomeworkAttachment(id = 9, name = "моё.txt"))
        assertEquals("моё.txt", dl.fileName)
    }

    @Test
    fun `downloadAttachment maps 401 to auth error`() {
        server.enqueue(MockResponse().setResponseCode(401).setBody(""))
        val ex = runCatching { client().downloadAttachment(HomeworkAttachment(id = 1, name = "a.bin")) }.exceptionOrNull()
        assertTrue(ex is EposException)
        assertTrue((ex as EposException).isAuth)
        assertEquals(401, ex.status)
    }

    @Test
    fun `external attachment url is fetched without epos cookies`() {
        external.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<p>ok</p>"))
        val dl = client().downloadAttachment(HomeworkAttachment(name = "сайт", url = external.url("/page").toString(), remote = true))
        assertEquals("<p>ok</p>", String(dl.bytes, Charsets.UTF_8))
        val req = external.takeRequest()
        assertEquals("/page", req.path)
        assertNull(req.getHeader("Cookie"))
        assertNull(req.getHeader("auth-token"))
        assertNull(req.getHeader("profile-id"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `downloadAttachment tries only direct url when there is no id`() {
        external.enqueue(MockResponse().setResponseCode(404).setBody(""))
        val ex = runCatching {
            client().downloadAttachment(HomeworkAttachment(name = "сайт", url = external.url("/missing").toString(), remote = true))
        }.exceptionOrNull()
        assertTrue(ex is EposException)
        assertFalse(ex!!.message.isNullOrBlank())
        assertEquals(1, external.requestCount)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `downloadAttachment throws when nothing works`() {
        repeat(8) { server.enqueue(MockResponse().setResponseCode(404).setBody("")) }
        val ex = runCatching { client().downloadAttachment(HomeworkAttachment(id = 1, name = "a.bin")) }.exceptionOrNull()
        assertTrue(ex is EposException)
        assertFalse(ex!!.message.isNullOrBlank())
        assertTrue(ex.message!!.contains("a.bin"))
    }

    @Test
    fun `downloadAttachment without url and id fails fast`() {
        val ex = runCatching { client().downloadAttachment(HomeworkAttachment(name = "ничего")) }.exceptionOrNull()
        assertTrue(ex is EposException)
        assertEquals(0, server.requestCount)
    }
}
