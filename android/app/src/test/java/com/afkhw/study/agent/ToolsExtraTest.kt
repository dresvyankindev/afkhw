package com.afkhw.study.agent

import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.Homework
import com.afkhw.study.data.HomeworkAttachment
import com.afkhw.study.data.TaskItem
import com.afkhw.study.docs.SlideSpec
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsExtraTest {

    private class FakeWeb : WebHost {
        var lastQuery: String? = null
        var lastMax: Int? = null
        var lastUrl: String? = null
        override suspend fun search(query: String, maxResults: Int): String {
            lastQuery = query; lastMax = maxResults
            return """{"query":"$query","results":[{"title":"T","url":"https://example.com"}]}"""
        }
        override suspend fun readUrl(url: String): String {
            lastUrl = url
            return """{"url":"$url","text":"Страница прочитана"}"""
        }
    }

    private class FakeFiles : HomeworkFileHost {
        var gotId: Long? = null
        var gotUrl: String? = null
        var gotName: String? = null
        override suspend fun readAttachment(id: Long?, url: String?, name: String?): String {
            gotId = id; gotUrl = url; gotName = name
            return """{"ok":true,"text":"текст вложения"}"""
        }
    }

    private class FakeDocs : DocHost {
        var lastDoc: Triple<String, String, String>? = null
        var lastSlides: Pair<String, List<SlideSpec>>? = null
        var lastSheet: Triple<String, String, List<List<String>>>? = null
        override fun createDocument(title: String, format: String, content: String): String {
            lastDoc = Triple(title, format, content)
            return """{"ok":true,"markdown":"[$title.$format](afkhw-file://x.$format)"}"""
        }
        override fun createPresentation(title: String, slides: List<SlideSpec>): String {
            lastSlides = title to slides
            return """{"ok":true,"open_url":"afkhw-file://p.pptx"}"""
        }
        override fun createSpreadsheet(title: String, format: String, rows: List<List<String>>): String {
            lastSheet = Triple(title, format, rows)
            return """{"ok":true,"open_url":"afkhw-file://t.xlsx"}"""
        }
    }

    private fun host(web: WebHost? = null, files: HomeworkFileHost? = null, docs: DocHost? = null, snapshot: EposSnapshot? = null) =
        LocalToolHost(
            snapshot = { snapshot },
            tasks = { emptyList() },
            addTask = { title, date, subject -> TaskItem(id = "t1", title = title, date = date, subject = subject) },
            setTaskDone = { _, _ -> true },
            web = web,
            homeworkFiles = files,
            docs = docs,
        )

    private fun err(res: String): String? = (Json.parseToJsonElement(res) as? JsonObject)?.get("error")?.jsonPrimitive?.content

    @Test
    fun `defs include new tools only when hosts present`() {
        val names6 = host().defs().map { it.name }.toSet()
        assertEquals(setOf("get_schedule", "get_homework", "get_grades", "get_tasks", "add_task", "complete_task"), names6)

        val namesAll = host(FakeWeb(), FakeFiles(), FakeDocs()).defs().map { it.name }.toSet()
        assertTrue(namesAll.containsAll(setOf("web_search", "read_url", "read_homework_file", "create_document", "create_presentation", "create_spreadsheet")))
        assertEquals(12, namesAll.size)
    }

    @Test
    fun `web tools call hosts and validate args`() = runTest {
        val web = FakeWeb()
        val h = host(web = web)
        val r = h.call("web_search", """{"query":"теорема пифагора","max_results":3}""")
        assertTrue(r.contains("example.com"))
        assertEquals("теорема пифагора", web.lastQuery)
        assertEquals(3, web.lastMax)

        h.call("web_search", """{"query":"x","max_results":999}""")
        assertEquals(10, web.lastMax)

        assertNotNull(err(h.call("web_search", """{"query":"  "}""")))
        assertNotNull(err(h.call("read_url", """{"url":""}""")))

        val read = h.call("read_url", """{"url":"https://example.com/page"}""")
        assertTrue(read.contains("Страница прочитана"))
        assertEquals("https://example.com/page", web.lastUrl)
    }

    @Test
    fun `web tools unavailable without host`() = runTest {
        val h = host()
        assertNotNull(err(h.call("web_search", """{"query":"x"}""")))
        assertNotNull(err(h.call("read_url", """{"url":"https://a.b"}""")))
        assertNotNull(err(h.call("create_document", """{"title":"a","format":"docx","content":"b"}""")))
        assertNotNull(err(h.call("read_homework_file", """{"id":1}""")))
    }

    @Test
    fun `read homework file passes id url name`() = runTest {
        val files = FakeFiles()
        val h = host(files = files)
        val r = h.call("read_homework_file", """{"id":42,"url":"https://x.y/f.pdf","name":"f.pdf"}""")
        assertTrue(r.contains("текст вложения"))
        assertEquals(42L, files.gotId)
        assertEquals("https://x.y/f.pdf", files.gotUrl)
        assertEquals("f.pdf", files.gotName)

        assertNotNull(err(h.call("read_homework_file", """{"id":"abc"}""")))
        assertNotNull(err(h.call("read_homework_file", """{}""")))
    }

    @Test
    fun `create document passes args`() = runTest {
        val docs = FakeDocs()
        val h = host(docs = docs)
        val r = h.call("create_document", """{"title":"Реферат","format":"docx","content":"# Тема\n\nТекст"}""")
        assertTrue(r.contains("afkhw-file://"))
        assertEquals(Triple("Реферат", "docx", "# Тема\n\nТекст"), docs.lastDoc)

        assertNotNull(err(h.call("create_document", """{"title":"","format":"docx","content":"x"}""")))
        assertNotNull(err(h.call("create_document", """{"title":"a","format":"docx","content":""}""")))
        assertNotNull(err(h.call("create_document", """{"title":"a","content":"x"}""")))
    }

    @Test
    fun `create presentation parses slides with string and object bullets`() = runTest {
        val docs = FakeDocs()
        val h = host(docs = docs)
        val args = """
            {"title":"Пифагор","slides":[
              {"title":"Введение","bullets":["Первый","Второй"]},
              {"title":"Факты","bullets":[{"text":"Объект"}]},
              {"title":"Пусто"}
            ]}
        """.trimIndent()
        val r = h.call("create_presentation", args)
        assertTrue(r.contains("p.pptx"))
        val (title, slides) = docs.lastSlides!!
        assertEquals("Пифагор", title)
        assertEquals(3, slides.size)
        assertEquals(listOf("Первый", "Второй"), slides[0].bullets)
        assertEquals(listOf("Объект"), slides[1].bullets)
        assertTrue(slides[2].bullets.isEmpty())

        assertNotNull(err(h.call("create_presentation", """{"title":"x","slides":[]}""")))
        assertNotNull(err(h.call("create_presentation", """{"title":"x"}""")))
    }

    @Test
    fun `create spreadsheet parses rows with numbers and defaults to xlsx`() = runTest {
        val docs = FakeDocs()
        val h = host(docs = docs)
        val args = """{"title":"Оценки","rows":[["Предмет","Балл"],["Алгебра",5],["Физика","4"]]}"""
        val r = h.call("create_spreadsheet", args)
        assertTrue(r.contains("t.xlsx"))
        val (title, format, rows) = docs.lastSheet!!
        assertEquals("Оценки", title)
        assertEquals("xlsx", format)
        assertEquals(listOf(listOf("Предмет", "Балл"), listOf("Алгебра", "5"), listOf("Физика", "4")), rows)

        h.call("create_spreadsheet", """{"title":"x","format":"CSV","rows":[["a"]]}""")
        assertEquals("csv", docs.lastSheet!!.second)

        assertNotNull(err(h.call("create_spreadsheet", """{"title":"x","rows":[]}""")))
        assertNotNull(err(h.call("create_spreadsheet", """{"title":"x"}""")))
    }

    @Test
    fun `get_homework includes attachment files`() = runTest {
        val snap = EposSnapshot(
            from = "2026-12-29", to = "2027-01-10",
            days = mapOf(
                "2026-12-30" to com.afkhw.study.data.DayData(
                    date = "2026-12-30",
                    homeworks = listOf(
                        Homework(
                            id = 1, subject = "Алгебра", text = "№12",
                            attachments = 2,
                            files = listOf(
                                HomeworkAttachment(id = 555, name = "задача.pdf", size = 1024),
                                HomeworkAttachment(name = "Лекция", url = "https://uchi.ru/lesson/1", remote = true),
                            ),
                        )
                    ),
                )
            ),
        )
        val h = host(snapshot = snap)
        val r = h.call("get_homework", """{"from":"2026-12-30","to":"2026-12-30"}""")
        val root = Json.parseToJsonElement(r).jsonObject
        val item = root["days"]!!.jsonArray[0].jsonObject["items"]!!.jsonArray[0].jsonObject
        val files = item["files"]!!.jsonArray
        assertEquals(2, files.size)
        assertEquals(555, files[0].jsonObject["id"]!!.jsonPrimitive.int)
        assertEquals("задача.pdf", files[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("https://uchi.ru/lesson/1", files[1].jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals("true", files[1].jsonObject["remote"].toString())
    }

    @Test
    fun `describeCall covers new tools`() {
        assertTrue(LocalToolHost.describeCall("web_search", """{"query":"коты"}""").contains("коты"))
        assertTrue(LocalToolHost.describeCall("read_url", """{"url":"https://example.com"}""").contains("example.com"))
        assertTrue(LocalToolHost.describeCall("read_homework_file", """{"name":"a.pdf"}""").contains("a.pdf"))
        assertTrue(LocalToolHost.describeCall("create_document", """{"format":"pdf"}""").contains("pdf"))
        assertTrue(LocalToolHost.describeCall("create_presentation", "{}").contains("презентацию"))
        assertTrue(LocalToolHost.describeCall("create_spreadsheet", "{}").contains("таблицу"))
        assertFalse(LocalToolHost.describeCall("unknown_tool", "{}").isBlank())
    }

    @Test
    fun `invalid json args returns error`() = runTest {
        val h = host(web = FakeWeb())
        assertNotNull(err(h.call("web_search", "not json")))
    }

    @Suppress("unused")
    private fun keepImport(p: JsonPrimitive) = p
}
