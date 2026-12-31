package com.afkhw.study.agent

import com.afkhw.study.data.DayData
import com.afkhw.study.data.EposDefaults
import com.afkhw.study.data.EposSnapshot
import com.afkhw.study.data.Homework
import com.afkhw.study.data.Lesson
import com.afkhw.study.data.Mark
import com.afkhw.study.data.TaskItem
import com.afkhw.study.data.arrOrEmpty
import com.afkhw.study.data.dbl
import com.afkhw.study.data.obj
import com.afkhw.study.data.asIntOrNull
import com.afkhw.study.data.asStr
import com.afkhw.study.data.objOrNull
import com.afkhw.study.data.str
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AgentTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun base(path: String = "/v1") = server.url(path).toString().trimEnd('/')

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun toolDef(name: String = "get_schedule") = ToolDef(name, "desc", buildJsonObject { put("type", "object") })

    // ---------- OpenAI-compatible ----------

    @Test
    fun `openai client sends tools and parses tool calls`() = runTest {
        server.enqueue(
            json(
                """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[
                   {"id":"call_1","type":"function","function":{"name":"get_schedule","arguments":"{\"date\":\"2026-12-30\"}"}}]}}]}"""
            )
        )
        val client = OpenAiClient(base(), "sk-test", "gpt-4o-mini", EposDefaults.httpClient())
        val reply = client.chat(listOf(SystemMsg("sys"), UserMsg("Что завтра?")), listOf(toolDef()))

        assertEquals("", reply.text)
        assertEquals(1, reply.toolCalls.size)
        assertEquals("call_1", reply.toolCalls[0].id)
        assertEquals("get_schedule", reply.toolCalls[0].name)
        assertEquals("""{"date":"2026-12-30"}""", reply.toolCalls[0].arguments)

        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.requestUrl?.encodedPath)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()) as JsonObject
        assertEquals("gpt-4o-mini", body.str("model"))
        val messages = body["messages"].arrOrEmpty()
        assertEquals("system", (messages[0] as JsonObject).str("role"))
        assertEquals("sys", (messages[0] as JsonObject).str("content"))
        assertEquals("user", (messages[1] as JsonObject).str("role"))
        val tool = (body["tools"].arrOrEmpty()[0] as JsonObject)
        assertEquals("function", tool.str("type"))
        assertEquals("get_schedule", tool.obj("function")?.str("name"))
    }

    @Test
    fun `openai client sends assistant tool calls and tool results`() = runTest {
        server.enqueue(json("""{"choices":[{"message":{"role":"assistant","content":"Завтра 6 уроков."}}]}"""))
        val client = OpenAiClient(base(), "sk-test", "gpt-4o-mini", EposDefaults.httpClient())
        val history = listOf<AgentMsg>(
            UserMsg("Что завтра?"),
            AssistantMsg("", listOf(ToolCall("call_1", "get_schedule", """{"date":"2026-12-30"}"""))),
            ToolResultMsg("call_1", "get_schedule", """{"days":[]}"""),
        )
        val reply = client.chat(history, emptyList())
        assertEquals("Завтра 6 уроков.", reply.text)
        assertTrue(reply.toolCalls.isEmpty())

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val messages = body["messages"].arrOrEmpty()
        assertEquals(3, messages.size)
        val assistant = messages[1] as JsonObject
        assertEquals("assistant", assistant.str("role"))
        val call = assistant["tool_calls"].arrOrEmpty()[0] as JsonObject
        assertEquals("call_1", call.str("id"))
        assertEquals("get_schedule", call.obj("function")?.str("name"))
        assertEquals("""{"date":"2026-12-30"}""", call.obj("function")?.str("arguments"))
        val toolMsg = messages[2] as JsonObject
        assertEquals("tool", toolMsg.str("role"))
        assertEquals("call_1", toolMsg.str("tool_call_id"))
        assertEquals("""{"days":[]}""", toolMsg.str("content"))
        assertFalse(body.containsKey("tools"))
    }

    @Test
    fun `openai listModels returns sorted ids`() = runTest {
        server.enqueue(json("""{"object":"list","data":[{"id":"gpt-b"},{"id":"gpt-a"},{"id":"gpt-a"}]}"""))
        val client = OpenAiClient(base(), "sk-test", "gpt-4o-mini", EposDefaults.httpClient())
        assertEquals(listOf("gpt-a", "gpt-b"), client.listModels())
        assertEquals("/v1/models", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun `openai error message is surfaced`() = runTest {
        server.enqueue(json("""{"error":{"message":"Incorrect API key provided"}}""", 401))
        val client = OpenAiClient(base(), "sk-test", "gpt-4o-mini", EposDefaults.httpClient())
        var error: LlmException? = null
        try {
            client.chat(listOf(UserMsg("hi")), emptyList())
        } catch (e: LlmException) {
            error = e
        }
        assertNotNull(error)
        assertEquals(401, error!!.status)
        assertTrue(error.message!!.contains("Incorrect API key provided"))
    }

    @Test
    fun `openai client requires key and model`() = runTest {
        val noKey = OpenAiClient(base(), "", "gpt-4o-mini", EposDefaults.httpClient())
        var e1: LlmException? = null
        try { noKey.chat(listOf(UserMsg("hi")), emptyList()) } catch (e: LlmException) { e1 = e }
        assertNotNull(e1)
        assertTrue(e1!!.message!!.contains("API-ключ"))

        val noModel = OpenAiClient(base(), "sk-test", "", EposDefaults.httpClient())
        var e2: LlmException? = null
        try { noModel.chat(listOf(UserMsg("hi")), emptyList()) } catch (e: LlmException) { e2 = e }
        assertNotNull(e2)
        assertTrue(e2!!.message!!.contains("модель"))
    }

    @Test
    fun `openai base url without v1 is used as is and chat suffix stripped`() = runTest {
        server.enqueue(json("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val client = OpenAiClient(base("/custom/v1"), "k", "m", EposDefaults.httpClient())
        assertEquals("ok", client.chat(listOf(UserMsg("hi")), emptyList()).text)
        assertEquals("/custom/v1/chat/completions", server.takeRequest().requestUrl?.encodedPath)

        server.enqueue(json("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val full = OpenAiClient(base("/custom/v1/chat/completions"), "k", "m", EposDefaults.httpClient())
        full.chat(listOf(UserMsg("hi")), emptyList())
        assertEquals("/custom/v1/chat/completions", server.takeRequest().requestUrl?.encodedPath)
    }

    // ---------- Anthropic ----------

    @Test
    fun `anthropic request and response with tool use`() = runTest {
        server.enqueue(
            json(
                """{"content":[{"type":"text","text":"Сейчас посмотрю."},
                   {"type":"tool_use","id":"toolu_1","name":"get_schedule","input":{"date":"2026-12-30"}}],"stop_reason":"tool_use"}"""
            )
        )
        val client = AnthropicClient(base(""), "sk-ant", "claude-sonnet-5-6", EposDefaults.httpClient())
        val reply = client.chat(listOf(SystemMsg("sys"), UserMsg("Что завтра?")), listOf(toolDef()))

        assertEquals("Сейчас посмотрю.", reply.text)
        assertEquals(1, reply.toolCalls.size)
        assertEquals("toolu_1", reply.toolCalls[0].id)
        assertEquals("get_schedule", reply.toolCalls[0].name)
        assertEquals("""{"date":"2026-12-30"}""", reply.toolCalls[0].arguments)

        val req = server.takeRequest()
        assertEquals("/v1/messages", req.requestUrl?.encodedPath)
        assertEquals("sk-ant", req.getHeader("x-api-key"))
        assertEquals("2023-06-01", req.getHeader("anthropic-version"))
        val body = Json.parseToJsonElement(req.body.readUtf8()) as JsonObject
        assertEquals("claude-sonnet-5-6", body.str("model"))
        assertEquals("sys", body.str("system"))
        assertEquals(4096, body["max_tokens"].asIntOrNull())
        val msgs = body["messages"].arrOrEmpty()
        assertEquals(1, msgs.size)
        assertEquals("user", (msgs[0] as JsonObject).str("role"))
        val tool = body["tools"].arrOrEmpty()[0] as JsonObject
        assertEquals("get_schedule", tool.str("name"))
        assertNotNull(tool["input_schema"])
    }

    @Test
    fun `anthropic merges consecutive same-role turns and sends tool results`() = runTest {
        server.enqueue(json("""{"content":[{"type":"text","text":"Завтра 6 уроков."}]}"""))
        val client = AnthropicClient(base(""), "sk-ant", "claude-sonnet-5-6", EposDefaults.httpClient())
        val history = listOf<AgentMsg>(
            SystemMsg("sys"),
            UserMsg("Что завтра?"),
            AssistantMsg("", listOf(ToolCall("toolu_1", "get_schedule", """{"date":"2026-12-30"}"""))),
            ToolResultMsg("toolu_1", "get_schedule", """{"days":[]}"""),
            ToolResultMsg("toolu_2", "get_homework", """{"days":[]}"""),
            UserMsg("А домашка?"),
        )
        val reply = client.chat(history, emptyList())
        assertEquals("Завтра 6 уроков.", reply.text)

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val msgs = body["messages"].arrOrEmpty()
        assertEquals(3, msgs.size)
        val assistant = msgs[1] as JsonObject
        assertEquals("assistant", assistant.str("role"))
        val aBlocks = assistant["content"].arrOrEmpty()
        assertEquals(1, aBlocks.size)
        assertEquals("tool_use", (aBlocks[0] as JsonObject).str("type"))
        assertEquals("toolu_1", (aBlocks[0] as JsonObject).str("id"))
        assertEquals("2026-12-30", (aBlocks[0] as JsonObject).obj("input")?.str("date"))

        val last = msgs[2] as JsonObject
        assertEquals("user", last.str("role"))
        val blocks = last["content"].arrOrEmpty()
        assertEquals(3, blocks.size)
        assertEquals("tool_result", (blocks[0] as JsonObject).str("type"))
        assertEquals("toolu_1", (blocks[0] as JsonObject).str("tool_use_id"))
        assertEquals("""{"days":[]}""", (blocks[0] as JsonObject).str("content"))
        assertEquals("tool_result", (blocks[1] as JsonObject).str("type"))
        assertEquals("toolu_2", (blocks[1] as JsonObject).str("tool_use_id"))
        assertEquals("text", (blocks[2] as JsonObject).str("type"))
        assertEquals("А домашка?", (blocks[2] as JsonObject).str("text"))
    }

    @Test
    fun `anthropic listModels returns sorted ids`() = runTest {
        server.enqueue(json("""{"data":[{"id":"claude-sonnet-5-6"},{"id":"claude-haiku-5-5"}]}"""))
        val client = AnthropicClient(base(""), "sk-ant", "claude-sonnet-5-6", EposDefaults.httpClient())
        assertEquals(listOf("claude-haiku-5-5", "claude-sonnet-5-6"), client.listModels())
        val req = server.takeRequest()
        assertEquals("/v1/models", req.requestUrl?.encodedPath)
        assertEquals("sk-ant", req.getHeader("x-api-key"))
    }

    @Test
    fun `anthropic error message is surfaced`() = runTest {
        server.enqueue(json("""{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""", 401))
        val client = AnthropicClient(base(""), "sk-ant", "claude-sonnet-5-6", EposDefaults.httpClient())
        var error: LlmException? = null
        try {
            client.chat(listOf(UserMsg("hi")), emptyList())
        } catch (e: LlmException) {
            error = e
        }
        assertNotNull(error)
        assertEquals(401, error!!.status)
        assertTrue(error.message!!.contains("invalid x-api-key"))
    }

    // ---------- AgentLoop ----------

    private class FakeLlm(private val replies: MutableList<AssistantMsg>) : LlmClient {
        val seen = ArrayList<List<AgentMsg>>()
        override suspend fun chat(messages: List<AgentMsg>, tools: List<ToolDef>): AssistantMsg {
            seen.add(messages.toList())
            return replies.removeAt(0)
        }

        override suspend fun listModels(): List<String> = emptyList()
    }

    private class FakeTools(private val result: String = """{"days":[{"date":"2026-12-30"}]}""") : ToolHost {
        val calls = ArrayList<Pair<String, String>>()
        override fun defs(): List<ToolDef> = listOf(ToolDef("get_schedule", "d", buildJsonObject { put("type", "object") }))
        override suspend fun call(name: String, arguments: String): String {
            calls.add(name to arguments)
            return result
        }
    }

    @Test
    fun `agent loop executes tools and returns final answer`() = runTest {
        val llm = FakeLlm(
            mutableListOf(
                AssistantMsg("", listOf(ToolCall("c1", "get_schedule", """{"date":"2026-12-30"}"""))),
                AssistantMsg("Завтра 6 уроков."),
            )
        )
        val tools = FakeTools()
        val history = mutableListOf<AgentMsg>(SystemMsg("sys"), UserMsg("Что завтра?"))
        var toolCallbacks = 0
        var resultCallbacks = 0
        val reply = AgentLoop(llm, tools).run(history, onToolCall = { toolCallbacks++ }, onToolResult = { _, _ -> resultCallbacks++ })

        assertEquals("Завтра 6 уроков.", reply.text)
        assertEquals(1, tools.calls.size)
        assertEquals("get_schedule", tools.calls[0].first)
        assertEquals("""{"date":"2026-12-30"}""", tools.calls[0].second)
        assertEquals(1, toolCallbacks)
        assertEquals(1, resultCallbacks)
        assertEquals(5, history.size)
        assertTrue(history[2] is AssistantMsg)
        val tr = history[3] as ToolResultMsg
        assertEquals("c1", tr.callId)
        assertEquals("""{"days":[{"date":"2026-12-30"}]}""", tr.content)
        assertTrue(history[4] is AssistantMsg)
        // на втором шаге модель видит system, user, свой tool-call и результат инструмента (4 сообщения)
        assertEquals(1, llm.seen.last().count { it is ToolResultMsg })
        assertEquals(4, llm.seen.last().size)
    }

    @Test
    fun `agent loop stops after max steps without corrupting history`() = runTest {
        val replies = MutableList(10) { AssistantMsg("", listOf(ToolCall("c$it", "get_schedule", "{}"))) }
        val llm = FakeLlm(replies)
        val tools = FakeTools()
        val history = mutableListOf<AgentMsg>(SystemMsg("sys"), UserMsg("q"))
        val reply = AgentLoop(llm, tools, maxSteps = 2).run(history)

        assertTrue(reply.text.contains("не получилось"))
        assertEquals(2, tools.calls.size)
        // system, user + 2 шага (assistant + tool result)
        assertEquals(6, history.size)
        assertTrue(history.last() is ToolResultMsg)
    }

    // ---------- LocalToolHost ----------

    private fun sampleSnapshot(): EposSnapshot = EposSnapshot(
        fetchedAt = "2026-12-29T10:00:00Z",
        from = "2026-12-22",
        to = "2027-01-12",
        days = mapOf(
            "2026-12-30" to DayData(
                date = "2026-12-30",
                lessons = listOf(Lesson(number = 1, start = "08:30", end = "09:15", subject = "Алгебра", room = "204")),
                homeworks = listOf(Homework(id = 1, subjectId = 3, subject = "Алгебра", text = "№ 12")),
                marks = listOf(
                    Mark(id = 1, subjectId = 3, subject = "Алгебра", value = "5", date = "28.12.2026"),
                    Mark(id = 2, subjectId = 3, subject = "Алгебра", value = "4", date = "20.12.2026"),
                ),
            )
        ),
    )

    private fun sampleHost(tasks: MutableList<TaskItem>): LocalToolHost = LocalToolHost(
        snapshot = { sampleSnapshot() },
        tasks = { tasks },
        addTask = { title, date, subject ->
            val t = TaskItem(id = "t${tasks.size + 1}", title = title, date = date, subject = subject)
            tasks.add(t)
            t
        },
        setTaskDone = { id, done ->
            val i = tasks.indexOfFirst { it.id == id }
            if (i < 0) false else {
                tasks[i] = tasks[i].copy(done = done)
                true
            }
        },
    )

    @Test
    fun `tool defs expose all tools with json schemas`() {
        val defs = sampleHost(mutableListOf()).defs()
        assertEquals(
            listOf("get_schedule", "get_homework", "get_grades", "get_tasks", "add_task", "complete_task"),
            defs.map { it.name },
        )
        for (d in defs) {
            assertEquals("object", d.parameters.str("type"))
            assertNotNull(d.parameters["properties"])
            assertTrue(d.description.isNotBlank())
        }
        assertEquals("title", (defs.first { it.name == "add_task" }.parameters["required"] as JsonArray)[0].asStr())
    }

    @Test
    fun `get_schedule returns lessons for the date`() = runTest {
        val host = sampleHost(mutableListOf())
        val out = Json.parseToJsonElement(host.call("get_schedule", """{"date":"2026-12-30"}""")) as JsonObject
        val day = out["days"].arrOrEmpty()[0] as JsonObject
        assertEquals("2026-12-30", day.str("date"))
        assertEquals("Среда", day.str("weekday"))
        val lesson = day["lessons"].arrOrEmpty()[0] as JsonObject
        assertEquals("Алгебра", lesson.str("subject"))
        assertEquals("08:30", lesson.str("start"))
        assertEquals("204", lesson.str("room"))
        assertEquals(1, lesson["number"].asIntOrNull())

        val empty = Json.parseToJsonElement(host.call("get_schedule", """{"date":"2027-01-05","days":2}""")) as JsonObject
        val days = empty["days"].arrOrEmpty()
        assertEquals(2, days.size)
        assertNotNull((days[0] as JsonObject).str("note"))
    }

    @Test
    fun `get_schedule validates date`() = runTest {
        val host = sampleHost(mutableListOf())
        val out = Json.parseToJsonElement(host.call("get_schedule", """{"date":"30.12.2026"}""")) as JsonObject
        assertTrue(out.str("error")!!.contains("YYYY-MM-DD"))
    }

    @Test
    fun `get_homework returns homework text`() = runTest {
        val host = sampleHost(mutableListOf())
        val out = Json.parseToJsonElement(host.call("get_homework", """{"from":"2026-12-30","to":"2026-12-31"}""")) as JsonObject
        val days = out["days"].arrOrEmpty()
        assertEquals(1, days.size)
        val item = ((days[0] as JsonObject)["items"].arrOrEmpty()[0]) as JsonObject
        assertEquals("Алгебра", item.str("subject"))
        assertEquals("№ 12", item.str("text"))
    }

    @Test
    fun `get_grades computes average and filters by subject`() = runTest {
        val host = sampleHost(mutableListOf())
        val out = Json.parseToJsonElement(host.call("get_grades", """{"subject":"алгеб"}""")) as JsonObject
        val subject = out["subjects"].arrOrEmpty()[0] as JsonObject
        assertEquals("Алгебра", subject.str("subject"))
        assertEquals(4.5, subject.dbl("average")!!, 0.0001)
        assertEquals(2, subject["count"].asIntOrNull())

        val none = Json.parseToJsonElement(host.call("get_grades", """{"subject":"физика"}""")) as JsonObject
        assertTrue(none["subjects"].arrOrEmpty().isEmpty())
    }

    @Test
    fun `add_task and complete_task change the task list`() = runTest {
        val tasks = mutableListOf<TaskItem>()
        val host = sampleHost(tasks)

        val added = Json.parseToJsonElement(host.call("add_task", """{"title":"Проект по биологии","date":"2027-01-09","subject":"Биология"}""")) as JsonObject
        assertTrue(added["ok"].asStr()!!.toBoolean())
        assertEquals(1, tasks.size)
        assertEquals("2027-01-09", tasks[0].date)
        assertEquals("Биология", tasks[0].subject)

        val list = Json.parseToJsonElement(host.call("get_tasks", "{}")) as JsonObject
        assertEquals(1, list["tasks"].arrOrEmpty().size)

        val done = Json.parseToJsonElement(host.call("complete_task", """{"id":"${tasks[0].id}"}""")) as JsonObject
        assertTrue(done.str("ok")!!.toBoolean())
        assertTrue(tasks[0].done)

        val missing = Json.parseToJsonElement(host.call("complete_task", """{"id":"nope"}""")) as JsonObject
        assertNotNull(missing.str("error"))

        val badTitle = Json.parseToJsonElement(host.call("add_task", """{"title":"  "}""")) as JsonObject
        assertNotNull(badTitle.str("error"))
    }

    @Test
    fun `invalid arguments and unknown tools return error json`() = runTest {
        val host = sampleHost(mutableListOf())
        assertNotNull((Json.parseToJsonElement(host.call("get_schedule", "not json")) as JsonObject).str("error"))
        assertNotNull((Json.parseToJsonElement(host.call("nope", "{}")) as JsonObject).str("error"))
        assertNotNull((Json.parseToJsonElement(host.call("add_task", """{"title":"x","date":"bad"}""")) as JsonObject).str("error"))
    }

    @Test
    fun `tool host without snapshot reports missing data`() = runTest {
        val host = LocalToolHost(snapshot = { null }, tasks = { emptyList() }, addTask = { t, d, s -> TaskItem("1", t, d, s) }, setTaskDone = { _, _ -> false })
        val out = Json.parseToJsonElement(host.call("get_schedule", "{}")) as JsonObject
        assertTrue(out.str("error")!!.contains("не загружены"))
    }

    @Test
    fun `describeCall builds human readable activity`() {
        assertEquals("Смотрит расписание на 2026-12-30", LocalToolHost.describeCall("get_schedule", """{"date":"2026-12-30"}"""))
        assertEquals("Смотрит оценки", LocalToolHost.describeCall("get_grades", "{}"))
    }
}
