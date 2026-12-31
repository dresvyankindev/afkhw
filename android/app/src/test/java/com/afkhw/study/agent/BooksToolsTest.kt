package com.afkhw.study.agent

import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.TaskItem
import com.afkhw.study.docs.SlideSpec
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BooksToolsTest {

    private class FakeBooks : BooksHost {
        var listCalls = 0
        var readArgs: Triple<String, Int, Int>? = null
        var visionFlag: Boolean? = null
        var searchArgs: Triple<String, String, Int>? = null
        var result = ToolResult("""{"ok":true}""", listOf(ImagePart("image/jpeg", "AAAA")))

        override suspend fun listTextbooks(): String {
            listCalls++
            return """{"books":[{"id":"b1","title":"Алгебра"}],"note":"n"}"""
        }

        override suspend fun readTextbook(book: String, page: Int, count: Int, vision: Boolean): ToolResult {
            readArgs = Triple(book, page, count)
            visionFlag = vision
            return result
        }

        override suspend fun searchTextbook(book: String, query: String, maxHits: Int): String {
            searchArgs = Triple(book, query, maxHits)
            return """{"ok":true,"hits":[]}"""
        }
    }

    private object StubWeb : WebHost {
        override suspend fun search(query: String, maxResults: Int) = "{}"
        override suspend fun readUrl(url: String) = "{}"
    }

    private object StubFiles : HomeworkFileHost {
        override suspend fun readAttachment(id: Long?, url: String?, name: String?) = "{}"
    }

    private object StubDocs : DocHost {
        override fun createDocument(title: String, format: String, content: String) = "{}"
        override fun createPresentation(title: String, slides: List<SlideSpec>) = "{}"
        override fun createSpreadsheet(title: String, format: String, rows: List<List<String>>) = "{}"
    }

    private fun host(
        books: BooksHost? = null,
        vision: Boolean = false,
        web: WebHost? = null,
        files: HomeworkFileHost? = null,
        docs: DocHost? = null,
    ) = LocalToolHost(
        snapshot = { null as EposSnapshot? },
        tasks = { emptyList<TaskItem>() },
        addTask = { title, date, subject -> TaskItem(id = "t", title = title, date = date, subject = subject) },
        setTaskDone = { _, _ -> true },
        web = web,
        homeworkFiles = files,
        docs = docs,
        books = books,
        vision = vision,
    )

    private fun err(res: String): String? =
        (Json.parseToJsonElement(res) as? JsonObject)?.get("error")?.jsonPrimitive?.content

    @Test
    fun `defs include textbook tools only when books host present`() {
        val without = host().defs().map { it.name }.toSet()
        assertEquals(6, without.size)
        assertTrue(without.none { it.contains("textbook") })

        val withBooks = host(books = FakeBooks()).defs().map { it.name }.toSet()
        assertEquals(9, withBooks.size)
        assertTrue(withBooks.containsAll(setOf("list_textbooks", "read_textbook", "search_textbook")))

        val all = host(books = FakeBooks(), web = StubWeb, files = StubFiles, docs = StubDocs).defs().map { it.name }.toSet()
        assertEquals(15, all.size)
    }

    @Test
    fun `read_textbook schema requires book and page`() {
        val def = host(books = FakeBooks()).defs().single { it.name == "read_textbook" }
        val params = def.parameters
        assertEquals("object", params["type"]?.jsonPrimitive?.content)
        val required = params["required"].toString()
        assertTrue(required.contains("book"))
        assertTrue(required.contains("page"))
        val props = params["properties"] as JsonObject
        assertTrue(props.containsKey("count"))
        val search = host(books = FakeBooks()).defs().single { it.name == "search_textbook" }.parameters
        assertTrue(search["required"].toString().contains("query"))
        assertTrue((search["properties"] as JsonObject).containsKey("max_hits"))
    }

    @Test
    fun `list_textbooks calls host`() = runTest {
        val books = FakeBooks()
        val h = host(books = books)
        val r = h.call("list_textbooks", "{}")
        assertTrue(r.contains("b1"))
        assertEquals(1, books.listCalls)
    }

    @Test
    fun `read_textbook clamps count and passes vision`() = runTest {
        val books = FakeBooks()
        val h = host(books = books, vision = true)
        val res = h.callRich("read_textbook", """{"book":" b1 ","page":5}""")
        assertEquals("""{"ok":true}""", res.content)
        assertEquals(1, res.images.size)
        assertEquals("image/jpeg", res.images[0].mime)
        assertEquals("AAAA", res.images[0].base64)
        assertEquals(Triple("b1", 5, 1), books.readArgs)
        assertEquals(true, books.visionFlag)

        h.callRich("read_textbook", """{"book":"b1","page":5,"count":99}""")
        assertEquals(5, books.readArgs!!.third)
        h.callRich("read_textbook", """{"book":"b1","page":5,"count":0}""")
        assertEquals(1, books.readArgs!!.third)
        h.callRich("read_textbook", """{"book":"b1","page":5,"count":3}""")
        assertEquals(3, books.readArgs!!.third)

        val plain = host(books = books).callRich("read_textbook", """{"book":"Алгебра","page":1}""")
        assertEquals(false, books.visionFlag)
        assertEquals("Алгебра", books.readArgs!!.first)
        assertNotNull(plain.images)
    }

    @Test
    fun `call read_textbook returns only content without images`() = runTest {
        val books = FakeBooks()
        val h = host(books = books, vision = true)
        val content = h.call("read_textbook", """{"book":"b1","page":2}""")
        assertEquals("""{"ok":true}""", content)
        assertEquals(2, books.readArgs!!.second)
    }

    @Test
    fun `read_textbook validates args`() = runTest {
        val books = FakeBooks()
        val h = host(books = books)
        assertTrue(err(h.callRich("read_textbook", """{"page":5}""").content)!!.contains("Не указан учебник"))
        assertTrue(err(h.callRich("read_textbook", """{"book":"  ","page":5}""").content)!!.contains("Не указан учебник"))
        assertTrue(err(h.callRich("read_textbook", """{"book":"b1"}""").content)!!.contains("Не указана страница"))
        assertTrue(err(h.callRich("read_textbook", """{"book":"b1","page":"abc"}""").content)!!.contains("Не указана страница"))
        assertTrue(err(h.callRich("read_textbook", "not json").content)!!.contains("Некорректные аргументы"))
        assertEquals(null, books.readArgs)
        // call() тоже возвращает ошибку текстом
        assertTrue(err(h.call("read_textbook", """{"book":"b1"}"""))!!.contains("Не указана страница"))
    }

    @Test
    fun `read_textbook propagates host exception as error`() = runTest {
        val books = object : BooksHost {
            override suspend fun listTextbooks() = "{}"
            override suspend fun readTextbook(book: String, page: Int, count: Int, vision: Boolean): ToolResult =
                throw IllegalStateException("диск занят")
            override suspend fun searchTextbook(book: String, query: String, maxHits: Int) = "{}"
        }
        val res = host(books = books).callRich("read_textbook", """{"book":"b1","page":1}""")
        assertTrue(res.images.isEmpty())
        assertTrue(err(res.content)!!.contains("диск занят"))
    }

    @Test
    fun `search_textbook clamps max_hits and validates`() = runTest {
        val books = FakeBooks()
        val h = host(books = books)
        val r = h.call("search_textbook", """{"book":"b1","query":" Ньютон "}""")
        assertTrue(r.contains("hits"))
        assertEquals(Triple("b1", "Ньютон", 6), books.searchArgs)

        h.call("search_textbook", """{"book":"b1","query":"x","max_hits":100}""")
        assertEquals(15, books.searchArgs!!.third)
        h.call("search_textbook", """{"book":"b1","query":"x","max_hits":0}""")
        assertEquals(1, books.searchArgs!!.third)
        h.call("search_textbook", """{"book":"b1","query":"x","max_hits":4}""")
        assertEquals(4, books.searchArgs!!.third)

        assertTrue(err(h.call("search_textbook", """{"book":"b1"}"""))!!.contains("query"))
        assertTrue(err(h.call("search_textbook", """{"book":"b1","query":"  "}"""))!!.contains("query"))
        assertTrue(err(h.call("search_textbook", """{"query":"x"}"""))!!.contains("Не указан учебник"))
    }

    @Test
    fun `textbook tools unavailable without host`() = runTest {
        val h = host()
        assertTrue(err(h.call("list_textbooks", "{}"))!!.contains("недоступна"))
        assertTrue(err(h.call("read_textbook", """{"book":"b1","page":1}"""))!!.contains("недоступна"))
        assertTrue(err(h.call("search_textbook", """{"book":"b1","query":"x"}"""))!!.contains("недоступна"))
        val rich = h.callRich("read_textbook", """{"book":"b1","page":1}""")
        assertTrue(err(rich.content)!!.contains("недоступна"))
        assertTrue(rich.images.isEmpty())
    }

    @Test
    fun `describeCall covers textbook tools`() {
        assertEquals("Смотрит список учебников", LocalToolHost.describeCall("list_textbooks", "{}"))
        assertEquals("Читает учебник (стр. 12)", LocalToolHost.describeCall("read_textbook", """{"page":12}"""))
        assertEquals("Читает учебник", LocalToolHost.describeCall("read_textbook", "{}"))
        assertTrue(LocalToolHost.describeCall("search_textbook", """{"query":"теорема Пифагора"}""").contains("теорема Пифагора"))
        assertEquals("Ищет в учебнике", LocalToolHost.describeCall("search_textbook", "{}"))
    }

    @Test
    fun `agent loop stores tool images in history`() = runTest {
        val books = FakeBooks()
        val h = host(books = books, vision = true)
        val replies = ArrayDeque(
            listOf(
                AssistantMsg(toolCalls = listOf(ToolCall("c1", "read_textbook", """{"book":"b1","page":5}"""))),
                AssistantMsg("Вот решение."),
            )
        )
        val llm = object : LlmClient {
            override suspend fun chat(messages: List<AgentMsg>, tools: List<ToolDef>): AssistantMsg = replies.removeFirst()
            override suspend fun listModels(): List<String> = emptyList()
        }
        val history = mutableListOf<AgentMsg>(UserMsg("Реши №5"))
        val seen = ArrayList<String>()
        val loop = AgentLoop(llm, h)
        val final = loop.run(history, onToolResult = { _, content -> seen.add(content) })

        assertEquals("Вот решение.", final.text)
        assertEquals(4, history.size)
        val toolMsg = history[2] as ToolResultMsg
        assertEquals("c1", toolMsg.callId)
        assertEquals("read_textbook", toolMsg.name)
        assertEquals("""{"ok":true}""", toolMsg.content)
        assertEquals(1, toolMsg.images.size)
        assertEquals("AAAA", toolMsg.images[0].base64)
        assertEquals(listOf("""{"ok":true}"""), seen)
        assertTrue(history[3] is AssistantMsg)
    }
}
